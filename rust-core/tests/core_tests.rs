use bumiayu_core::cache::CACHE_FILE_NAME;
use bumiayu_core::crypto::{
    catalog_key_bytes, decrypt_catalog, encrypt_catalog, CATALOG_KEY_HEX, CATALOG_MAGIC,
};
use bumiayu_core::doh::parse_doh_json_response;
use bumiayu_core::m3u::parse_and_classify;
use bumiayu_core::models::{CatalogPayload, Channel, StreamSource};
use bumiayu_core::prober::probe_channels;
use bumiayu_core::relay::{start_header_relay, stop_header_relay};
use bumiayu_core::CoreEngine;
use std::io::{Read, Write};
use std::net::{IpAddr, TcpListener, TcpStream};
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

fn make_sample_channel(
    id: &str,
    number: u32,
    name: &str,
    category: &str,
    fixed_top10: bool,
    is_adult: bool,
    urls: &[&str],
) -> Channel {
    Channel {
        id: id.to_string(),
        number,
        name: name.to_string(),
        category: category.to_string(),
        group_title: category.to_uppercase(),
        logo_key: id.to_string(),
        is_fixed_top10: fixed_top10,
        is_adult,
        sources: urls
            .iter()
            .map(|u| StreamSource {
                url: (*u).to_string(),
                format: if u.ends_with(".mpd") {
                    "dash".to_string()
                } else {
                    "hls".to_string()
                },
                user_agent: None,
                referer: None,
                origin: None,
                clear_key_id: None,
                clear_key_value: None,
                use_local_relay: None,
            })
            .collect(),
        status: "GREY".to_string(),
        active_server_idx: 0,
    }
}

fn read_http_request_head(stream: &mut TcpStream) -> String {
    let _ = stream.set_read_timeout(Some(Duration::from_secs(3)));
    let mut buf = Vec::with_capacity(2048);
    let mut chunk = [0u8; 512];
    loop {
        match stream.read(&mut chunk) {
            Ok(0) => break,
            Ok(n) => {
                buf.extend_from_slice(&chunk[..n]);
                if buf.windows(4).any(|w| w == b"\r\n\r\n") || buf.len() > 16_384 {
                    break;
                }
            }
            Err(_) => break,
        }
    }
    String::from_utf8_lossy(&buf).into_owned()
}

fn simple_http_get(url: &str) -> Result<(u16, Vec<u8>), String> {
    let parsed = url::Url::parse(url).map_err(|e| e.to_string())?;
    let host = parsed.host_str().ok_or("missing host")?;
    let port = parsed.port_or_known_default().ok_or("missing port")?;
    let mut path_and_query = parsed.path().to_string();
    if let Some(q) = parsed.query() {
        path_and_query.push('?');
        path_and_query.push_str(q);
    }
    let mut stream =
        TcpStream::connect((host, port)).map_err(|e| format!("connect failed: {}", e))?;
    stream
        .set_read_timeout(Some(Duration::from_secs(4)))
        .map_err(|e| e.to_string())?;
    let req = format!(
        "GET {} HTTP/1.1\r\nHost: {}:{}\r\nConnection: close\r\n\r\n",
        path_and_query, host, port
    );
    stream
        .write_all(req.as_bytes())
        .map_err(|e| e.to_string())?;
    let mut resp = Vec::new();
    stream.read_to_end(&mut resp).map_err(|e| e.to_string())?;
    let sep = resp
        .windows(4)
        .position(|w| w == b"\r\n\r\n")
        .ok_or("invalid http response")?;
    let head = String::from_utf8_lossy(&resp[..sep]);
    let first_line = head.lines().next().ok_or("missing status line")?;
    let status: u16 = first_line
        .split_whitespace()
        .nth(1)
        .ok_or("missing status code")?
        .parse()
        .map_err(|_| "bad status code")?;
    Ok((status, resp[sep + 4..].to_vec()))
}

#[test]
fn test_malformed_and_large_m3u_with_adult_isolation() {
    let mut raw = String::with_capacity(1_400_000);
    raw.push_str("#EXTM3U url-tvg=\"https://epg.example.com/guide.xml\"\n");
    raw.push_str("   \n");
    raw.push_str("#BROKEN_COMMENT_WITHOUT_URL\n");
    raw.push_str("#EXTINF:-1 malformed_line_without_comma_at_all\n");
    raw.push_str("not_a_valid_http_url_at_all\n");
    raw.push_str("#EXTINF:-1 group-title=\"Nasional\",Orphaned Entry Replaced By Next\n");

    for i in 1..=10_000 {
        raw.push_str(&format!(
            "#EXTINF:-1 tvg-id=\"ch{i}\" group-title=\"Public Group {}\",Saluran Publik Nusantara {i}\nhttps://stream.example.id/live/ch{i}/index.m3u8\n",
            i % 10
        ));
    }

    let adult_entries = [
        (
            "#EXTINF:-1 group-title=\"18+ VIP\",Cinema Malam\n",
            "https://cdn.example.net/live/malam1.m3u8\n",
        ),
        (
            "#EXTINF:-1 group-title=\"Movies\",Redlight HD\n",
            "https://cdn.example.net/live/rl.m3u8\n",
        ),
        (
            "#EXTINF:-1 group-title=\"General\",Channel Biasa Nama Tapi URL XXX\n",
            "https://cdn.example.net/xxx/live.m3u8\n",
        ),
        (
            "#EXTINF:-1 group-title=\"Hiburan\",Playboy TV International\n",
            "https://cdn.example.net/live/pb.m3u8\n",
        ),
        (
            "#EXTINF:-1 group-title=\"Dewasa\",Bioskop Tengah Malam\n",
            "https://cdn.example.net/live/btm.m3u8\n",
        ),
        (
            "#EXTINF:-1 group-title=\"Anime\",Hentai Stream 24\n",
            "https://cdn.example.net/live/hs24.m3u8\n",
        ),
        (
            "#EXTINF:-1 group-title=\"Adult\",Venus Club TV\n",
            "https://cdn.example.net/live/venus.mpd\n",
        ),
        (
            "#EXTINF:-1 group-title=\"International\",Brazzers Europe\n",
            "https://cdn.example.net/live/bz.m3u8\n",
        ),
    ];

    for (inf, url) in &adult_entries {
        raw.push_str(inf);
        raw.push_str(url);
    }

    // Trailing truncated EXTINF at EOF without URL must not panic or produce empty channel
    raw.push_str("#EXTINF:-1 group-title=\"Nasional\",Truncated At EOF");

    let start = Instant::now();
    let parsed = parse_and_classify(&raw);
    let elapsed = start.elapsed();

    assert!(
        elapsed < Duration::from_millis(200),
        "Expected 10k+ M3U parse in < 200ms, took {:?}",
        elapsed
    );
    assert_eq!(parsed.public_channels.len(), 10_000);
    assert_eq!(parsed.adult_vault_channels.len(), adult_entries.len());

    assert!(
        parsed.public_channels.iter().all(|c| !c.is_adult),
        "Public channels must never contain adult-flagged items"
    );
    assert!(
        parsed
            .public_channels
            .iter()
            .all(|c| !c.name.contains("Redlight") && !c.name.contains("Playboy")),
        "Adult channels leaked into public_channels"
    );
    assert!(
        parsed.adult_vault_channels.iter().all(|c| c.is_adult),
        "All adult vault channels must have is_adult = true"
    );
    let venus = parsed
        .adult_vault_channels
        .iter()
        .find(|c| c.name.contains("Venus"))
        .expect("Venus adult DASH channel missing");
    assert_eq!(venus.sources[0].format, "dash");
}

#[test]
fn test_crypto_encrypt_decrypt_roundtrip_and_magic_header() {
    assert_eq!(CATALOG_MAGIC, b"BMYV3\x01");
    assert_eq!(
        CATALOG_KEY_HEX,
        "42756d6961797554565f76335f4e65787447656e5f5365637265744b65793236"
    );
    assert_eq!(&catalog_key_bytes(), b"BumiayuTV_v3_NextGen_SecretKey26");

    let payload = CatalogPayload {
        version: 300,
        updated_at: "2026-12-02T00:00:00Z".to_string(),
        public_channels: vec![make_sample_channel(
            "tvri_nasional",
            1,
            "TVRI Nasional",
            "nasional",
            true,
            false,
            &["https://ott-balancer.tvri.go.id/live/eds/Nasional/hls/Nasional.m3u8"],
        )],
        adult_vault_channels: vec![make_sample_channel(
            "vault_1",
            9001,
            "Redlight Vault",
            "internasional",
            false,
            true,
            &["https://vault.example.com/rl.m3u8"],
        )],
    };

    let json_bytes = serde_json::to_vec(&payload).expect("serialize payload");
    let nonce: [u8; 12] = [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12];
    let encrypted = encrypt_catalog(&json_bytes, &nonce);

    assert_eq!(encrypted.len(), 6 + 12 + json_bytes.len() + 16);
    assert_eq!(&encrypted[..6], CATALOG_MAGIC);
    assert_eq!(&encrypted[6..18], &nonce);

    let decrypted = decrypt_catalog(&encrypted).expect("decrypt valid catalog");
    assert_eq!(decrypted, json_bytes);
    let decoded: CatalogPayload = serde_json::from_slice(&decrypted).expect("deserialize payload");
    assert_eq!(decoded, payload);

    // Tampered ciphertext must fail authentication
    let mut tampered = encrypted.clone();
    let last_idx = tampered.len() - 1;
    tampered[last_idx] ^= 0xFF;
    assert!(decrypt_catalog(&tampered).is_err());

    // Plain UTF-8 JSON starting with '{' must be accepted cleanly as dev/test fallback
    let fallback_plain = decrypt_catalog(&json_bytes).expect("plain JSON fallback");
    assert_eq!(fallback_plain, json_bytes);
}

#[test]
fn test_prober_grey_green_yellow_red_transitions() {
    let hit_counter = Arc::new(AtomicUsize::new(0));

    // 1. Fast 200 OK mock server
    let fast_listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let fast_port = fast_listener.local_addr().unwrap().port();
    let hits_fast = Arc::clone(&hit_counter);
    thread::spawn(move || {
        for stream in fast_listener.incoming().flatten() {
            let mut s = stream;
            hits_fast.fetch_add(1, Ordering::SeqCst);
            let _ = read_http_request_head(&mut s);
            let body = b"#EXTM3U\n#EXT-X-VERSION:3\n#EXTINF:6.0,\nseg0.ts\n";
            let resp = format!(
                "HTTP/1.1 200 OK\r\nContent-Type: application/vnd.apple.mpegurl\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                body.len()
            );
            let _ = s.write_all(resp.as_bytes());
            let _ = s.write_all(body);
        }
    });

    // 2. Dead 404 mock server
    let dead_listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let dead_port = dead_listener.local_addr().unwrap().port();
    let hits_dead = Arc::clone(&hit_counter);
    thread::spawn(move || {
        for stream in dead_listener.incoming().flatten() {
            let mut s = stream;
            hits_dead.fetch_add(1, Ordering::SeqCst);
            let _ = read_http_request_head(&mut s);
            let resp = "HTTP/1.1 404 Not Found\r\nContent-Length: 9\r\nConnection: close\r\n\r\nNot Found";
            let _ = s.write_all(resp.as_bytes());
        }
    });

    // 3. Slow primary (> 2500ms) mock server -> must classify as YELLOW on server 0
    let slow_listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let slow_port = slow_listener.local_addr().unwrap().port();
    thread::spawn(move || {
        if let Some(Ok(mut s)) = slow_listener.incoming().next() {
            let _ = read_http_request_head(&mut s);
            thread::sleep(Duration::from_millis(2650));
            let body = b"#EXTM3U\n#EXTINF:6.0,\nslow.ts\n";
            let resp = format!(
                "HTTP/1.1 200 OK\r\nContent-Type: application/vnd.apple.mpegurl\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                body.len()
            );
            let _ = s.write_all(resp.as_bytes());
            let _ = s.write_all(body);
        }
    });

    let fast_url = format!("http://127.0.0.1:{}/live.m3u8", fast_port);
    let dead_url = format!("http://127.0.0.1:{}/dead.m3u8", dead_port);
    let slow_url = format!("http://127.0.0.1:{}/slow.m3u8", slow_port);

    let mut channels = vec![
        make_sample_channel("ch_green", 1, "Fast Primary", "nasional", true, false, &[&fast_url]),
        make_sample_channel(
            "ch_yellow_fallback",
            2,
            "Fallback Secondary",
            "nasional",
            true,
            false,
            &[&dead_url, &fast_url],
        ),
        make_sample_channel("ch_yellow_slow", 3, "Slow Primary", "daerah", false, false, &[&slow_url]),
        make_sample_channel("ch_red", 4, "All Dead", "daerah", false, false, &[&dead_url]),
    ];

    // Offline check first: must return GREY immediately with zero network hits
    for ch in &mut channels {
        ch.status = "GREEN".to_string();
    }
    probe_channels(&mut channels, false);
    assert_eq!(
        hit_counter.load(Ordering::SeqCst),
        0,
        "Offline probe must make zero network requests"
    );
    for ch in &channels {
        assert_eq!(ch.status, "GREY");
    }

    // Online check: concurrent worker pool transitions to GREEN, YELLOW, YELLOW, RED
    probe_channels(&mut channels, true);

    assert_eq!(channels[0].status, "GREEN");
    assert_eq!(channels[0].active_server_idx, 0);

    assert_eq!(channels[1].status, "YELLOW");
    assert_eq!(channels[1].active_server_idx, 1);

    assert_eq!(channels[2].status, "YELLOW");
    assert_eq!(channels[2].active_server_idx, 0);

    assert_eq!(channels[3].status, "RED");
    assert_eq!(channels[3].active_server_idx, 0);
}

#[test]
fn test_local_header_relay_rewrites_m3u8_and_injects_headers() {
    let captured_requests: Arc<Mutex<Vec<String>>> = Arc::new(Mutex::new(Vec::new()));
    let upstream_listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let upstream_port = upstream_listener.local_addr().unwrap().port();
    let captured_clone = Arc::clone(&captured_requests);

    let ts_payload: Vec<u8> = vec![0x47, 0x40, 0x00, 0x10, 0x00, 0xAA, 0xBB, 0xCC, 0xDD];
    let ts_payload_clone = ts_payload.clone();

    thread::spawn(move || {
        for stream in upstream_listener.incoming().flatten() {
            let mut s = stream;
            let req = read_http_request_head(&mut s);
            if req.is_empty() {
                continue;
            }
            captured_clone.lock().unwrap().push(req.clone());

            let req_lower = req.to_ascii_lowercase();
            let has_ua = req_lower.contains("user-agent: bumiayucustomua/3.0\r\n");
            let has_ref = req_lower.contains("referer: https://tv.local.id/\r\n");

            if !has_ua || !has_ref {
                let _ = s.write_all(
                    b"HTTP/1.1 403 Forbidden\r\nContent-Length: 9\r\nConnection: close\r\n\r\nForbidden",
                );
                continue;
            }

            let first_line = req.lines().next().unwrap_or("");
            if first_line.contains("GET /live/master.m3u8 ") {
                let m3u8 = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-KEY:METHOD=AES-128,URI=\"keys/enc.key\"\n#EXTINF:6.000,\nsub/seg001.ts?token=xyz\n";
                let resp = format!(
                    "HTTP/1.1 200 OK\r\nContent-Type: application/vnd.apple.mpegurl\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    m3u8.len(),
                    m3u8
                );
                let _ = s.write_all(resp.as_bytes());
            } else if first_line.contains("GET /live/sub/seg001.ts?token=xyz ") {
                let head = format!(
                    "HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                    ts_payload_clone.len()
                );
                let _ = s.write_all(head.as_bytes());
                let _ = s.write_all(&ts_payload_clone);
            } else {
                let _ = s.write_all(
                    b"HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n",
                );
            }
        }
    });

    let target_url = format!("http://127.0.0.1:{}/live/master.m3u8", upstream_port);
    let relay_url = start_header_relay(&target_url, "BumiayuCustomUA/3.0", "https://tv.local.id/")
        .expect("start_header_relay must succeed");

    assert!(
        relay_url.starts_with("http://127.0.0.1:") && relay_url.contains("/proxy?u="),
        "Unexpected relay_url format: {}",
        relay_url
    );

    let (status, manifest_bytes) =
        simple_http_get(&relay_url).expect("fetch rewritten manifest from local relay");
    assert_eq!(status, 200);
    let manifest_str = String::from_utf8(manifest_bytes).expect("utf8 manifest");

    assert!(
        manifest_str.contains("URI=\"http://127.0.0.1:") && manifest_str.contains("/proxy?u="),
        "EXT-X-KEY URI must be rewritten through local proxy: {}",
        manifest_str
    );

    let seg_line = manifest_str
        .lines()
        .find(|l| !l.starts_with('#') && !l.trim().is_empty())
        .expect("rewritten segment line missing");
    assert!(
        seg_line.starts_with("http://127.0.0.1:") && seg_line.contains("/proxy?u="),
        "Relative segment must be rewritten through local proxy: {}",
        seg_line
    );

    // Fetch the rewritten .ts segment URL via local relay (without custom headers on client side)
    let (seg_status, seg_bytes) =
        simple_http_get(seg_line).expect("fetch rewritten segment from local relay");
    assert_eq!(seg_status, 200);
    assert_eq!(seg_bytes, ts_payload);

    assert!(
        captured_requests.lock().unwrap().len() >= 2,
        "Expected both manifest and segment upstream requests"
    );

    stop_header_relay();
    // After stopping relay, connecting to the old relay URL must fail
    thread::sleep(Duration::from_millis(50));
    assert!(simple_http_get(&relay_url).is_err());
}

#[test]
fn test_cache_persistence_and_public_never_leaks_adult() {
    let unique_nanos = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap()
        .as_nanos();
    let temp_dir = std::env::temp_dir().join(format!("bumiayu_core_test_{}", unique_nanos));
    std::fs::create_dir_all(&temp_dir).unwrap();
    let temp_dir_str = temp_dir.to_string_lossy().to_string();

    let catalog = CatalogPayload {
        version: 10,
        updated_at: "2026-12-02T05:00:00Z".to_string(),
        public_channels: vec![
            make_sample_channel(
                "rcti",
                1,
                "RCTI HD",
                "nasional",
                true,
                false,
                &["https://example.id/rcti.m3u8"],
            ),
            make_sample_channel(
                "jtv",
                15,
                "JTV Surabaya",
                "daerah",
                false,
                false,
                &["https://example.id/jtv.m3u8"],
            ),
            make_sample_channel(
                "cna",
                30,
                "CNA International",
                "internasional",
                false,
                false,
                &["https://example.sg/cna.m3u8"],
            ),
        ],
        adult_vault_channels: vec![make_sample_channel(
            "vault_penthouse",
            9001,
            "Penthouse Gold",
            "internasional",
            false,
            true,
            &["https://vault.example.com/ph.m3u8"],
        )],
    };

    let catalog_json = serde_json::to_vec(&catalog).unwrap();
    let encrypted_catalog = encrypt_catalog(&catalog_json, &[7u8; 12]);

    let engine = CoreEngine::new();
    engine
        .init_core(&temp_dir_str, &encrypted_catalog)
        .expect("init_core must succeed");

    let m3u_import = "\
#EXTM3U
#EXTINF:-1 group-title=\"Lokal\",Bumiayu Community TV
https://stream.bumiayu.id/live.m3u8
#EXTINF:-1 group-title=\"18+ Adult\",Hustler Midnight TV
https://stream.adult.example/hustler.m3u8
";
    let import_summary_json = engine
        .import_m3u_and_persist(m3u_import)
        .expect("import_m3u_and_persist must succeed");
    let summary: serde_json::Value = serde_json::from_str(&import_summary_json).unwrap();
    assert_eq!(summary["addedPublic"], 1);
    assert_eq!(summary["addedAdult"], 1);

    let cache_path = temp_dir.join(CACHE_FILE_NAME);
    assert!(cache_path.exists(), "channels_cache.bin must exist on disk");
    let raw_cache_bytes = std::fs::read(&cache_path).unwrap();
    assert!(
        !String::from_utf8_lossy(&raw_cache_bytes).contains("Penthouse Gold"),
        "Binary cache should encrypt adult channel names on disk"
    );

    // Check category & search filters and guarantee zero adult leaks
    for cat in ["all", "fixed_top10", "nasional", "daerah", "internasional", "m3u"] {
        let public_json = engine.get_channels_json(cat, "");
        let list: Vec<Channel> = serde_json::from_str(&public_json).unwrap();
        assert!(
            list.iter().all(|c| !c.is_adult
                && !c.name.contains("Penthouse")
                && !c.name.contains("Hustler")),
            "Adult channel leaked in category {}",
            cat
        );
    }

    let top10: Vec<Channel> =
        serde_json::from_str(&engine.get_channels_json("fixed_top10", "")).unwrap();
    assert_eq!(top10.len(), 1);
    assert_eq!(top10[0].id, "rcti");

    let search_hit: Vec<Channel> =
        serde_json::from_str(&engine.get_channels_json("all", "surabaya")).unwrap();
    assert_eq!(search_hit.len(), 1);
    assert_eq!(search_hit[0].id, "jtv");

    // Searching explicitly for adult channel names in public query MUST return empty
    let adult_search_attempt: Vec<Channel> =
        serde_json::from_str(&engine.get_channels_json("all", "Penthouse")).unwrap();
    assert!(adult_search_attempt.is_empty());
    let adult_search_attempt2: Vec<Channel> =
        serde_json::from_str(&engine.get_channels_json("all", "Hustler")).unwrap();
    assert!(adult_search_attempt2.is_empty());

    // Adult vault must hold both catalog adult + imported M3U adult
    let vault_list: Vec<Channel> =
        serde_json::from_str(&engine.get_adult_vault_channels_json()).unwrap();
    assert_eq!(vault_list.len(), 2);

    // Simulate cold restart with new CoreEngine reading persisted channels_cache.bin
    let restarted_engine = CoreEngine::new();
    restarted_engine
        .init_core(&temp_dir_str, &encrypted_catalog)
        .expect("restarted init_core must succeed");

    let persisted_m3u: Vec<Channel> =
        serde_json::from_str(&restarted_engine.get_channels_json("m3u", "")).unwrap();
    assert_eq!(persisted_m3u.len(), 1);
    assert_eq!(persisted_m3u[0].name, "Bumiayu Community TV");

    let persisted_vault: Vec<Channel> =
        serde_json::from_str(&restarted_engine.get_adult_vault_channels_json()).unwrap();
    assert_eq!(persisted_vault.len(), 2);

    // Also verify DoH JSON response parser
    let sample_doh_json = br#"{"Status":0,"Answer":[{"name":"rtvstream.rtv.co.id.","type":5,"TTL":300,"data":"alias.rtv.co.id."},{"name":"alias.rtv.co.id.","type":1,"TTL":120,"data":"103.28.148.45"}]}"#;
    let ips = parse_doh_json_response(sample_doh_json).expect("parse DoH JSON");
    assert_eq!(ips, vec!["103.28.148.45".parse::<IpAddr>().unwrap()]);

    let _ = std::fs::remove_dir_all(&temp_dir);
}
