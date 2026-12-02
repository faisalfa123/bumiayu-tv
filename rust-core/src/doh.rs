use std::io::{Read, Write};
use std::net::{IpAddr, Ipv4Addr, SocketAddr, TcpStream, ToSocketAddrs};
use std::str::FromStr;
use std::time::Duration;

use rustls::pki_types::ServerName;
use rustls::{ClientConnection, StreamOwned};
use serde::Deserialize;

use crate::http_client::build_strict_tls_config;

#[derive(Deserialize)]
struct DohResponse {
    #[serde(rename = "Answer", default)]
    answer: Vec<DohAnswer>,
}

#[derive(Deserialize)]
struct DohAnswer {
    #[serde(rename = "type", default)]
    rr_type: u16,
    #[serde(default)]
    data: String,
}

pub fn parse_doh_json_response(json_bytes: &[u8]) -> Result<Vec<IpAddr>, String> {
    let parsed: DohResponse =
        serde_json::from_slice(json_bytes).map_err(|e| format!("invalid DoH JSON: {}", e))?;
    let mut ips = Vec::new();
    for ans in parsed.answer {
        if ans.rr_type == 1 || ans.rr_type == 28 || ans.rr_type == 0 {
            if let Ok(ip) = IpAddr::from_str(ans.data.trim()) {
                ips.push(ip);
            }
        }
    }
    if ips.is_empty() {
        Err("no IP addresses in DoH answer".to_string())
    } else {
        Ok(ips)
    }
}

pub fn resolve_via_doh(host: &str) -> Result<Vec<IpAddr>, String> {
    let endpoints: [(IpAddr, &str, &str); 2] = [
        (
            IpAddr::V4(Ipv4Addr::new(1, 1, 1, 1)),
            "cloudflare-dns.com",
            "/dns-query",
        ),
        (
            IpAddr::V4(Ipv4Addr::new(8, 8, 8, 8)),
            "dns.google",
            "/resolve",
        ),
    ];

    let mut last_err = String::from("DoH resolution failed");
    for (ip, sni_host, path) in endpoints {
        let addr = SocketAddr::new(ip, 443);
        let stream = match TcpStream::connect_timeout(&addr, Duration::from_secs(2)) {
            Ok(s) => s,
            Err(e) => {
                last_err = e.to_string();
                continue;
            }
        };
        let _ = stream.set_read_timeout(Some(Duration::from_secs(2)));
        let _ = stream.set_write_timeout(Some(Duration::from_secs(2)));

        let server_name = match ServerName::try_from(sni_host.to_string()) {
            Ok(s) => s,
            Err(_) => continue,
        };
        let conn = match ClientConnection::new(build_strict_tls_config(), server_name) {
            Ok(c) => c,
            Err(e) => {
                last_err = e.to_string();
                continue;
            }
        };
        let mut tls = StreamOwned::new(conn, stream);
        let req = format!(
            "GET {}?name={}&type=A HTTP/1.1\r\nHost: {}\r\nAccept: application/dns-json\r\nConnection: close\r\n\r\n",
            path, host, sni_host
        );
        if tls.write_all(req.as_bytes()).is_err() {
            continue;
        }
        let mut resp = Vec::new();
        let _ = tls.read_to_end(&mut resp);
        if let Some(sep) = resp.windows(4).position(|w| w == b"\r\n\r\n") {
            if let Ok(ips) = parse_doh_json_response(&resp[sep + 4..]) {
                return Ok(ips);
            }
        }
    }
    Err(last_err)
}

pub fn resolve_host_with_fallback(host: &str, port: u16) -> Result<Vec<SocketAddr>, String> {
    if let Ok(ip) = IpAddr::from_str(host) {
        return Ok(vec![SocketAddr::new(ip, port)]);
    }

    if let Ok(iter) = (host, port).to_socket_addrs() {
        let mut addrs: Vec<SocketAddr> = iter.collect();
        if !addrs.is_empty() {
            addrs.sort_by_key(|a| if a.is_ipv4() { 0 } else { 1 });
            return Ok(addrs);
        }
    }

    let doh_ips = resolve_via_doh(host)?;
    Ok(doh_ips
        .into_iter()
        .map(|ip| SocketAddr::new(ip, port))
        .collect())
}
