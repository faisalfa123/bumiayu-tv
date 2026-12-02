use crate::models::{Channel, StreamSource};
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ParsedM3u {
    pub public_channels: Vec<Channel>,
    pub adult_vault_channels: Vec<Channel>,
}

const ADULT_MARKERS: [&str; 14] = [
    "18+",
    "xxx",
    "adult",
    "porn",
    "erotic",
    "hentai",
    "nsfw",
    "dewasa",
    "playboy",
    "brazzers",
    "redlight",
    "penthouse",
    "hustler",
    "venus",
];

fn contains_adult_marker(s: &str) -> bool {
    if s.is_empty() {
        return false;
    }
    let lower = s.to_ascii_lowercase();
    ADULT_MARKERS.iter().any(|m| lower.contains(m))
}

pub fn is_adult_channel(group_title: &str, title: &str, url: &str) -> bool {
    contains_adult_marker(group_title)
        || contains_adult_marker(title)
        || contains_adult_marker(url)
}

fn extract_attr<'a>(meta: &'a str, key: &str) -> &'a str {
    let Some(pos) = meta.find(key) else {
        return "";
    };
    let rest = &meta[pos + key.len()..];
    let Some(rest) = rest.strip_prefix("=\"") else {
        return "";
    };
    match rest.find('"') {
        Some(end) => &rest[..end],
        None => "",
    }
}

pub fn parse_and_classify(raw_m3u: &str) -> ParsedM3u {
    let mut public_channels = Vec::new();
    let mut adult_vault_channels = Vec::new();

    let mut pending_group = String::new();
    let mut pending_name = String::new();
    let mut pending_logo = String::new();
    let mut has_extinf = false;

    let mut pub_counter: u32 = 1;
    let mut adult_counter: u32 = 9001;

    for raw_line in raw_m3u.lines() {
        let line = raw_line.trim();
        if line.is_empty() {
            continue;
        }

        if let Some(meta) = line.strip_prefix("#EXTINF:") {
            has_extinf = false;
            pending_group.clear();
            pending_name.clear();
            pending_logo.clear();

            if let Some((attrs, title)) = meta.rsplit_once(',') {
                let clean_title = title.trim();
                if !clean_title.is_empty() {
                    pending_name.push_str(clean_title);
                    pending_group.push_str(extract_attr(attrs, "group-title").trim());
                    pending_logo.push_str(extract_attr(attrs, "tvg-logo").trim());
                    has_extinf = true;
                }
            }
            continue;
        }

        if line.starts_with('#') {
            continue;
        }

        if !(line.starts_with("http://") || line.starts_with("https://")) {
            has_extinf = false;
            continue;
        }

        let title = if has_extinf && !pending_name.is_empty() {
            pending_name.clone()
        } else {
            format!("Saluran M3U {}", pub_counter)
        };
        let group = if has_extinf && !pending_group.is_empty() {
            pending_group.clone()
        } else {
            "M3U Playlist".to_string()
        };
        let format = if line.to_ascii_lowercase().contains(".mpd") {
            "dash".to_string()
        } else {
            "hls".to_string()
        };
        let adult = is_adult_channel(&group, &title, line);

        let channel = Channel {
            id: if adult {
                format!("m3u_adult_{}", adult_counter)
            } else {
                format!("m3u_{}", pub_counter)
            },
            number: if adult { adult_counter } else { pub_counter },
            name: title,
            category: "m3u".to_string(),
            group_title: group,
            logo_key: pending_logo.clone(),
            is_fixed_top10: false,
            is_adult: adult,
            sources: vec![StreamSource {
                url: line.to_string(),
                format,
                user_agent: None,
                referer: None,
                origin: None,
                clear_key_id: None,
                clear_key_value: None,
                use_local_relay: None,
            }],
            status: "GREY".to_string(),
            active_server_idx: 0,
        };

        if adult {
            adult_counter += 1;
            adult_vault_channels.push(channel);
        } else {
            pub_counter += 1;
            public_channels.push(channel);
        }

        has_extinf = false;
    }

    ParsedM3u {
        public_channels,
        adult_vault_channels,
    }
}
