use crate::http_client::http_request;
use std::io::{Read, Write};
use std::net::{TcpListener, TcpStream};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::thread::{self, JoinHandle};
use std::time::Duration;

struct RelayHandle {
    stop_flag: Arc<AtomicBool>,
    join_handle: Option<JoinHandle<()>>,
}

static RELAY_STATE: OnceLock<Mutex<Option<RelayHandle>>> = OnceLock::new();

fn relay_mutex() -> &'static Mutex<Option<RelayHandle>> {
    RELAY_STATE.get_or_init(|| Mutex::new(None))
}

fn percent_encode(input: &str) -> String {
    let mut out = String::with_capacity(input.len() * 2);
    for b in input.as_bytes() {
        match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => {
                out.push(*b as char);
            }
            _ => {
                out.push('%');
                out.push_str(&format!("{:02X}", b));
            }
        }
    }
    out
}

fn percent_decode(input: &str) -> String {
    let bytes = input.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' && i + 2 < bytes.len() {
            if let Ok(hex) = std::str::from_utf8(&bytes[i + 1..i + 3]) {
                if let Ok(val) = u8::from_str_radix(hex, 16) {
                    out.push(val);
                    i += 3;
                    continue;
                }
            }
        } else if bytes[i] == b'+' {
            out.push(b' ');
            i += 1;
            continue;
        }
        out.push(bytes[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}

fn rewrite_m3u8(manifest: &str, base_url: &str, local_port: u16) -> String {
    let Ok(base) = url::Url::parse(base_url) else {
        return manifest.to_string();
    };
    let to_proxy = |raw_ref: &str| -> String {
        let trimmed = raw_ref.trim();
        if trimmed.is_empty() {
            return String::new();
        }
        let resolved = base
            .join(trimmed)
            .map(|u| u.to_string())
            .unwrap_or_else(|_| trimmed.to_string());
        format!(
            "http://127.0.0.1:{}/proxy?u={}",
            local_port,
            percent_encode(&resolved)
        )
    };

    let mut out = String::with_capacity(manifest.len() * 2);
    for line in manifest.lines() {
        let trimmed = line.trim();
        if trimmed.is_empty() {
            out.push('\n');
            continue;
        }
        if trimmed.starts_with('#') {
            if let Some(pos) = trimmed.find("URI=\"") {
                let prefix = &trimmed[..pos + 5];
                let rest = &trimmed[pos + 5..];
                if let Some(end_quote) = rest.find('"') {
                    let uri_val = &rest[..end_quote];
                    let suffix = &rest[end_quote..];
                    out.push_str(prefix);
                    out.push_str(&to_proxy(uri_val));
                    out.push_str(suffix);
                    out.push('\n');
                    continue;
                }
            }
            out.push_str(trimmed);
            out.push('\n');
        } else {
            out.push_str(&to_proxy(trimmed));
            out.push('\n');
        }
    }
    out
}

fn handle_client(mut stream: TcpStream, local_port: u16, user_agent: &str, referer: &str) {
    let _ = stream.set_read_timeout(Some(Duration::from_secs(3)));
    let mut buf = [0u8; 4096];
    let n = match stream.read(&mut buf) {
        Ok(n) if n > 0 => n,
        _ => return,
    };
    let req = String::from_utf8_lossy(&buf[..n]);
    let first_line = req.lines().next().unwrap_or("");
    let path = first_line.split_whitespace().nth(1).unwrap_or("");

    let target_url = path
        .split_once("?u=")
        .map(|(_, enc)| percent_decode(enc))
        .unwrap_or_default();

    if target_url.is_empty() {
        let _ = stream.write_all(b"HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
        return;
    }

    let mut headers: Vec<(&str, &str)> = Vec::new();
    if !user_agent.is_empty() {
        headers.push(("User-Agent", user_agent));
    }
    if !referer.is_empty() {
        headers.push(("Referer", referer));
    }

    match http_request(
        "GET",
        &target_url,
        &headers,
        Duration::from_secs(5),
        Duration::from_secs(8),
        true,
    ) {
        Ok(resp) => {
            let is_m3u8 = target_url.to_ascii_lowercase().contains(".m3u8")
                || resp.content_type.to_ascii_lowercase().contains("mpegurl");
            let final_body = if is_m3u8 && resp.status == 200 {
                let text = String::from_utf8_lossy(&resp.body);
                rewrite_m3u8(&text, &target_url, local_port).into_bytes()
            } else {
                resp.body
            };
            let ct = if resp.content_type.is_empty() {
                if is_m3u8 {
                    "application/vnd.apple.mpegurl"
                } else {
                    "application/octet-stream"
                }
            } else {
                resp.content_type.as_str()
            };
            let head = format!(
                "HTTP/1.1 {} OK\r\nContent-Type: {}\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                resp.status,
                ct,
                final_body.len()
            );
            let _ = stream.write_all(head.as_bytes());
            let _ = stream.write_all(&final_body);
        }
        Err(_) => {
            let _ = stream.write_all(
                b"HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n",
            );
        }
    }
}

pub fn start_header_relay(
    target_url: &str,
    user_agent: &str,
    referer: &str,
) -> Result<String, String> {
    stop_header_relay();

    let listener = TcpListener::bind("127.0.0.1:0")
        .map_err(|e| format!("bind relay failed: {}", e))?;
    let port = listener
        .local_addr()
        .map_err(|e| format!("local_addr failed: {}", e))?
        .port();
    let _ = listener.set_nonblocking(true);

    let stop_flag = Arc::new(AtomicBool::new(false));
    let stop_clone = Arc::clone(&stop_flag);
    let ua = user_agent.to_string();
    let rf = referer.to_string();

    let handle = thread::spawn(move || {
        while !stop_clone.load(Ordering::Relaxed) {
            match listener.accept() {
                Ok((stream, _)) => {
                    let ua_c = ua.clone();
                    let rf_c = rf.clone();
                    thread::spawn(move || {
                        handle_client(stream, port, &ua_c, &rf_c);
                    });
                }
                Err(ref e) if e.kind() == std::io::ErrorKind::WouldBlock => {
                    thread::sleep(Duration::from_millis(15));
                }
                Err(_) => break,
            }
        }
    });

    if let Ok(mut guard) = relay_mutex().lock() {
        *guard = Some(RelayHandle {
            stop_flag,
            join_handle: Some(handle),
        });
    }

    Ok(format!(
        "http://127.0.0.1:{}/proxy?u={}",
        port,
        percent_encode(target_url)
    ))
}

pub fn stop_header_relay() {
    if let Ok(mut guard) = relay_mutex().lock() {
        if let Some(mut handle) = guard.take() {
            handle.stop_flag.store(true, Ordering::Relaxed);
            if let Some(jh) = handle.join_handle.take() {
                let _ = jh.join();
            }
        }
    }
}
