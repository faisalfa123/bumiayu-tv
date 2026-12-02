use crate::http_client::http_request;
use crate::models::{Channel, StreamSource};
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Mutex;
use std::thread;
use std::time::{Duration, Instant};

const MAX_WORKERS: usize = 12;
const PROBE_TIMEOUT: Duration = Duration::from_millis(3500);
const FAST_THRESHOLD_MS: u128 = 2500;

fn probe_single_source(src: &StreamSource) -> Option<u128> {
    let mut headers: Vec<(&str, &str)> = Vec::new();
    if let Some(ref ua) = src.user_agent {
        headers.push(("User-Agent", ua.as_str()));
    }
    if let Some(ref rf) = src.referer {
        headers.push(("Referer", rf.as_str()));
    }
    if let Some(ref org) = src.origin {
        headers.push(("Origin", org.as_str()));
    }

    let start = Instant::now();
    let head_res = http_request(
        "HEAD",
        &src.url,
        &headers,
        PROBE_TIMEOUT,
        PROBE_TIMEOUT,
        true,
    );

    let ok_status = |code: u16| matches!(code, 200 | 206 | 302);

    match head_res {
        Ok(resp) if ok_status(resp.status) => return Some(start.elapsed().as_millis()),
        Ok(resp) if resp.status == 405 || resp.status == 501 => {}
        Ok(_) => return None,
        Err(_) => {}
    }

    let mut get_headers = headers;
    get_headers.push(("Range", "bytes=0-2047"));
    let get_start = Instant::now();
    match http_request(
        "GET",
        &src.url,
        &get_headers,
        PROBE_TIMEOUT,
        PROBE_TIMEOUT,
        true,
    ) {
        Ok(resp) if ok_status(resp.status) => Some(get_start.elapsed().as_millis()),
        _ => None,
    }
}

fn evaluate_channel(ch: &Channel) -> (String, usize) {
    if ch.sources.is_empty() {
        return ("RED".to_string(), 0);
    }

    if let Some(ms) = probe_single_source(&ch.sources[0]) {
        if ms <= FAST_THRESHOLD_MS {
            return ("GREEN".to_string(), 0);
        }
        return ("YELLOW".to_string(), 0);
    }

    for (idx, src) in ch.sources.iter().enumerate().skip(1) {
        if probe_single_source(src).is_some() {
            return ("YELLOW".to_string(), idx);
        }
    }

    ("RED".to_string(), 0)
}

pub fn probe_channels(channels: &mut [Channel], is_network_online: bool) {
    if !is_network_online {
        for ch in channels.iter_mut() {
            ch.status = "GREY".to_string();
        }
        return;
    }

    if channels.is_empty() {
        return;
    }

    let total = channels.len();
    let worker_count = total.min(MAX_WORKERS);
    let next_idx = AtomicUsize::new(0);
    let results: Vec<Mutex<Option<(String, usize)>>> =
        (0..total).map(|_| Mutex::new(None)).collect();

    thread::scope(|s| {
        for _ in 0..worker_count {
            s.spawn(|| loop {
                let idx = next_idx.fetch_add(1, Ordering::Relaxed);
                if idx >= total {
                    break;
                }
                let eval = evaluate_channel(&channels[idx]);
                if let Ok(mut slot) = results[idx].lock() {
                    *slot = Some(eval);
                }
            });
        }
    });

    for (idx, ch) in channels.iter_mut().enumerate() {
        if let Ok(mut slot) = results[idx].lock() {
            if let Some((status, server_idx)) = slot.take() {
                ch.status = status;
                ch.active_server_idx = server_idx;
            }
        }
    }
}
