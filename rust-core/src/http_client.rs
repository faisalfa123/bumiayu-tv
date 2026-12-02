use std::io::{Read, Write};
use std::net::TcpStream;
use std::sync::{Arc, OnceLock};
use std::time::Duration;

use rustls::client::danger::{HandshakeSignatureValid, ServerCertVerified, ServerCertVerifier};
use rustls::crypto::CryptoProvider;
use rustls::pki_types::{CertificateDer, ServerName, UnixTime};
use rustls::{ClientConfig, ClientConnection, DigitallySignedStruct, RootCertStore, SignatureScheme, StreamOwned};

use crate::doh::resolve_host_with_fallback;

pub fn rustls_provider() -> Arc<CryptoProvider> {
    static PROVIDER: OnceLock<Arc<CryptoProvider>> = OnceLock::new();
    Arc::clone(PROVIDER.get_or_init(|| Arc::new(rustls_rustcrypto::provider())))
}

#[derive(Debug)]
struct TolerantCertVerifier {
    provider: Arc<CryptoProvider>,
}

impl ServerCertVerifier for TolerantCertVerifier {
    fn verify_server_cert(
        &self,
        _end_entity: &CertificateDer<'_>,
        _intermediates: &[CertificateDer<'_>],
        _server_name: &ServerName<'_>,
        _ocsp_response: &[u8],
        _now: UnixTime,
    ) -> Result<ServerCertVerified, rustls::Error> {
        Ok(ServerCertVerified::assertion())
    }

    fn verify_tls12_signature(
        &self,
        message: &[u8],
        cert: &CertificateDer<'_>,
        dss: &DigitallySignedStruct,
    ) -> Result<HandshakeSignatureValid, rustls::Error> {
        rustls::crypto::verify_tls12_signature(
            message,
            cert,
            dss,
            &self.provider.signature_verification_algorithms,
        )
    }

    fn verify_tls13_signature(
        &self,
        message: &[u8],
        cert: &CertificateDer<'_>,
        dss: &DigitallySignedStruct,
    ) -> Result<HandshakeSignatureValid, rustls::Error> {
        rustls::crypto::verify_tls13_signature(
            message,
            cert,
            dss,
            &self.provider.signature_verification_algorithms,
        )
    }

    fn supported_verify_schemes(&self) -> Vec<SignatureScheme> {
        self.provider
            .signature_verification_algorithms
            .supported_schemes()
    }
}

pub fn build_strict_tls_config() -> Arc<ClientConfig> {
    static STRICT: OnceLock<Arc<ClientConfig>> = OnceLock::new();
    Arc::clone(STRICT.get_or_init(|| {
        let mut root_store = RootCertStore::empty();
        root_store.extend(webpki_roots::TLS_SERVER_ROOTS.iter().cloned());
        let cfg = ClientConfig::builder_with_provider(rustls_provider())
            .with_safe_default_protocol_versions()
            .expect("valid TLS versions")
            .with_root_certificates(root_store)
            .with_no_client_auth();
        Arc::new(cfg)
    }))
}

pub fn build_tolerant_tls_config() -> Arc<ClientConfig> {
    static TOLERANT: OnceLock<Arc<ClientConfig>> = OnceLock::new();
    Arc::clone(TOLERANT.get_or_init(|| {
        let provider = rustls_provider();
        let verifier = Arc::new(TolerantCertVerifier {
            provider: Arc::clone(&provider),
        });
        let cfg = ClientConfig::builder_with_provider(provider)
            .with_safe_default_protocol_versions()
            .expect("valid TLS versions")
            .dangerous()
            .with_custom_certificate_verifier(verifier)
            .with_no_client_auth();
        Arc::new(cfg)
    }))
}

pub struct HttpResponse {
    pub status: u16,
    pub content_type: String,
    pub location: Option<String>,
    pub body: Vec<u8>,
}

pub fn http_request(
    method: &str,
    raw_url: &str,
    extra_headers: &[(&str, &str)],
    connect_timeout: Duration,
    read_timeout: Duration,
    follow_redirects: bool,
) -> Result<HttpResponse, String> {
    let mut current_url = raw_url.to_string();
    let max_hops = if follow_redirects { 4 } else { 0 };

    for _hop in 0..=max_hops {
        let resp = http_request_once(
            method,
            &current_url,
            extra_headers,
            connect_timeout,
            read_timeout,
        )?;
        if follow_redirects && matches!(resp.status, 301 | 302 | 303 | 307 | 308) {
            if let Some(ref loc) = resp.location {
                if let Ok(base) = url::Url::parse(&current_url) {
                    if let Ok(next) = base.join(loc.trim()) {
                        current_url = next.to_string();
                        continue;
                    }
                }
            }
        }
        return Ok(resp);
    }
    Err("too many redirects".to_string())
}

fn http_request_once(
    method: &str,
    raw_url: &str,
    extra_headers: &[(&str, &str)],
    connect_timeout: Duration,
    read_timeout: Duration,
) -> Result<HttpResponse, String> {
    let parsed = url::Url::parse(raw_url).map_err(|e| format!("invalid url: {}", e))?;
    let scheme = parsed.scheme();
    if scheme != "http" && scheme != "https" {
        return Err(format!("unsupported scheme: {}", scheme));
    }
    let host = parsed.host_str().ok_or_else(|| "missing host".to_string())?;
    let port = parsed
        .port_or_known_default()
        .ok_or_else(|| "missing port".to_string())?;

    let addrs = resolve_host_with_fallback(host, port)?;
    let mut stream_opt = None;
    let mut last_err = String::from("connection failed");
    for addr in addrs {
        match TcpStream::connect_timeout(&addr, connect_timeout) {
            Ok(s) => {
                stream_opt = Some(s);
                break;
            }
            Err(e) => last_err = e.to_string(),
        }
    }
    let stream = stream_opt.ok_or(last_err)?;
    let _ = stream.set_read_timeout(Some(read_timeout));
    let _ = stream.set_write_timeout(Some(read_timeout));

    let mut path_and_query = if parsed.path().is_empty() {
        "/".to_string()
    } else {
        parsed.path().to_string()
    };
    if let Some(q) = parsed.query() {
        path_and_query.push('?');
        path_and_query.push_str(q);
    }

    let host_header = if parsed.port().is_some() {
        format!("{}:{}", host, port)
    } else {
        host.to_string()
    };

    let mut req = format!(
        "{} {} HTTP/1.1\r\nHost: {}\r\nConnection: close\r\nAccept-Encoding: identity\r\n",
        method, path_and_query, host_header
    );
    let mut has_ua = false;
    for (k, v) in extra_headers {
        if k.eq_ignore_ascii_case("user-agent") {
            has_ua = true;
        }
        req.push_str(k);
        req.push_str(": ");
        req.push_str(v);
        req.push_str("\r\n");
    }
    if !has_ua {
        req.push_str("User-Agent: BumiayuTV/3.0\r\n");
    }
    req.push_str("\r\n");

    let raw_bytes = if scheme == "https" {
        let server_name = ServerName::try_from(host.to_string())
            .map_err(|_| format!("invalid TLS server name: {}", host))?;
        let conn = ClientConnection::new(build_tolerant_tls_config(), server_name)
            .map_err(|e| format!("TLS init error: {}", e))?;
        let mut tls_stream = StreamOwned::new(conn, stream);
        tls_stream
            .write_all(req.as_bytes())
            .map_err(|e| format!("TLS write error: {}", e))?;
        read_http_raw(&mut tls_stream, method == "HEAD")?
    } else {
        let mut plain = stream;
        plain
            .write_all(req.as_bytes())
            .map_err(|e| format!("write error: {}", e))?;
        read_http_raw(&mut plain, method == "HEAD")?
    };

    parse_http_response(&raw_bytes)
}

fn read_http_raw<R: Read>(reader: &mut R, head_only: bool) -> Result<Vec<u8>, String> {
    let mut buf = Vec::with_capacity(4096);
    let mut chunk = [0u8; 4096];
    loop {
        match reader.read(&mut chunk) {
            Ok(0) => break,
            Ok(n) => {
                buf.extend_from_slice(&chunk[..n]);
                if head_only && buf.windows(4).any(|w| w == b"\r\n\r\n") {
                    break;
                }
                if buf.len() > 8 * 1024 * 1024 {
                    break;
                }
            }
            Err(ref e)
                if e.kind() == std::io::ErrorKind::WouldBlock
                    || e.kind() == std::io::ErrorKind::TimedOut =>
            {
                if !buf.is_empty() {
                    break;
                }
                return Err(format!("read timeout: {}", e));
            }
            Err(ref e) if e.kind() == std::io::ErrorKind::UnexpectedEof => {
                break;
            }
            Err(e) => return Err(format!("read error: {}", e)),
        }
    }
    Ok(buf)
}

fn parse_http_response(raw: &[u8]) -> Result<HttpResponse, String> {
    let sep = raw
        .windows(4)
        .position(|w| w == b"\r\n\r\n")
        .ok_or_else(|| "malformed HTTP response".to_string())?;
    let head = String::from_utf8_lossy(&raw[..sep]);
    let mut lines = head.lines();
    let status_line = lines.next().ok_or_else(|| "missing status line".to_string())?;
    let status: u16 = status_line
        .split_whitespace()
        .nth(1)
        .ok_or_else(|| "missing status code".to_string())?
        .parse()
        .map_err(|_| "invalid status code".to_string())?;

    let mut content_type = String::new();
    let mut location = None;
    let mut is_chunked = false;

    for line in lines {
        if let Some((k, v)) = line.split_once(':') {
            let key = k.trim();
            let val = v.trim();
            if key.eq_ignore_ascii_case("content-type") {
                content_type = val.to_string();
            } else if key.eq_ignore_ascii_case("location") {
                location = Some(val.to_string());
            } else if key.eq_ignore_ascii_case("transfer-encoding")
                && val.to_ascii_lowercase().contains("chunked")
            {
                is_chunked = true;
            }
        }
    }

    let raw_body = &raw[sep + 4..];
    let body = if is_chunked {
        decode_chunked(raw_body)
    } else {
        raw_body.to_vec()
    };

    Ok(HttpResponse {
        status,
        content_type,
        location,
        body,
    })
}

fn decode_chunked(mut data: &[u8]) -> Vec<u8> {
    let mut out = Vec::with_capacity(data.len());
    while !data.is_empty() {
        let Some(crlf) = data.windows(2).position(|w| w == b"\r\n") else {
            break;
        };
        let size_line = String::from_utf8_lossy(&data[..crlf]);
        let size_hex = size_line.split(';').next().unwrap_or("").trim();
        let Ok(chunk_size) = usize::from_str_radix(size_hex, 16) else {
            break;
        };
        if chunk_size == 0 {
            break;
        }
        let rest = &data[crlf + 2..];
        if rest.len() < chunk_size {
            out.extend_from_slice(rest);
            break;
        }
        out.extend_from_slice(&rest[..chunk_size]);
        let after = &rest[chunk_size..];
        data = if after.starts_with(b"\r\n") {
            &after[2..]
        } else {
            after
        };
    }
    out
}
