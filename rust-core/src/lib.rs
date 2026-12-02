pub mod cache;
pub mod crypto;
pub mod doh;
pub mod http_client;
pub mod jni_bridge;
pub mod m3u;
pub mod models;
pub mod prober;
pub mod relay;

use crate::cache::{load_cache, save_cache_atomic};
use crate::crypto::decrypt_catalog;
use crate::m3u::parse_and_classify;
use crate::models::{CatalogPayload, Channel};
use crate::prober::probe_channels;
use std::collections::HashSet;
use std::path::PathBuf;
use std::sync::RwLock;

#[derive(Default)]
struct EngineState {
    cache_dir: Option<PathBuf>,
    catalog: CatalogPayload,
}

#[derive(Default)]
pub struct CoreEngine {
    state: RwLock<EngineState>,
}

fn sanitize_catalog(mut payload: CatalogPayload) -> CatalogPayload {
    let mut misclassified = Vec::new();
    let mut clean_public = Vec::with_capacity(payload.public_channels.len());

    for mut ch in payload.public_channels.drain(..) {
        if ch.is_adult {
            misclassified.push(ch);
        } else {
            ch.is_adult = false;
            clean_public.push(ch);
        }
    }

    for mut ch in misclassified {
        ch.is_adult = true;
        payload.adult_vault_channels.push(ch);
    }
    for ch in &mut payload.adult_vault_channels {
        ch.is_adult = true;
    }

    payload.public_channels = clean_public;
    payload
}

impl CoreEngine {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn init_core(&self, cache_dir: &str, encrypted_catalog_bytes: &[u8]) -> Result<(), String> {
        let dir = PathBuf::from(cache_dir);
        let base_json = decrypt_catalog(encrypted_catalog_bytes)?;
        let base_payload: CatalogPayload = serde_json::from_slice(&base_json)
            .map_err(|e| format!("parse embedded catalog failed: {}", e))?;
        let base_payload = sanitize_catalog(base_payload);

        let merged = if let Ok(cached) = load_cache(&dir) {
            let cached = sanitize_catalog(cached);
            if cached.version >= base_payload.version {
                cached
            } else {
                let mut next = base_payload;
                let existing_pub: HashSet<String> =
                    next.public_channels.iter().map(|c| c.id.clone()).collect();
                for ch in cached.public_channels {
                    if ch.category == "m3u" && !existing_pub.contains(&ch.id) {
                        next.public_channels.push(ch);
                    }
                }
                let existing_adult: HashSet<String> =
                    next.adult_vault_channels.iter().map(|c| c.id.clone()).collect();
                for ch in cached.adult_vault_channels {
                    if !existing_adult.contains(&ch.id) {
                        next.adult_vault_channels.push(ch);
                    }
                }
                next
            }
        } else {
            base_payload
        };

        save_cache_atomic(&dir, &merged)?;

        let mut guard = self.state.write().map_err(|_| "lock poisoned".to_string())?;
        guard.cache_dir = Some(dir);
        guard.catalog = merged;
        Ok(())
    }

    pub fn update_cloud_catalog(&self, encrypted_or_json_bytes: &[u8]) -> Result<(), String> {
        let raw_json = decrypt_catalog(encrypted_or_json_bytes)?;
        let cloud_payload: CatalogPayload = serde_json::from_slice(&raw_json)
            .map_err(|e| format!("parse cloud catalog failed: {}", e))?;
        let mut next = sanitize_catalog(cloud_payload);

        let mut guard = self.state.write().map_err(|_| "lock poisoned".to_string())?;
        let existing_pub: HashSet<String> =
            next.public_channels.iter().map(|c| c.id.clone()).collect();
        for ch in &guard.catalog.public_channels {
            if ch.category == "m3u" && !existing_pub.contains(&ch.id) {
                next.public_channels.push(ch.clone());
            }
        }
        let existing_adult: HashSet<String> =
            next.adult_vault_channels.iter().map(|c| c.id.clone()).collect();
        for ch in &guard.catalog.adult_vault_channels {
            if !existing_adult.contains(&ch.id) {
                next.adult_vault_channels.push(ch.clone());
            }
        }

        if let Some(ref dir) = guard.cache_dir {
            save_cache_atomic(dir, &next)?;
        }
        guard.catalog = next;
        Ok(())
    }

    pub fn get_channels_json(&self, category: &str, search_query: &str) -> String {
        let Ok(guard) = self.state.read() else {
            return "[]".to_string();
        };
        let cat = category.trim().to_ascii_lowercase();
        let query = search_query.trim().to_ascii_lowercase();

        let filtered: Vec<&Channel> = guard
            .catalog
            .public_channels
            .iter()
            .filter(|ch| !ch.is_adult)
            .filter(|ch| match cat.as_str() {
                "" | "all" => true,
                "fixed_top10" => ch.is_fixed_top10,
                other => ch.category.eq_ignore_ascii_case(other),
            })
            .filter(|ch| {
                if query.is_empty() {
                    true
                } else {
                    ch.name.to_ascii_lowercase().contains(&query)
                        || ch.group_title.to_ascii_lowercase().contains(&query)
                        || ch.number.to_string().contains(&query)
                }
            })
            .collect();

        serde_json::to_string(&filtered).unwrap_or_else(|_| "[]".to_string())
    }

    pub fn get_adult_vault_channels_json(&self) -> String {
        let Ok(guard) = self.state.read() else {
            return "[]".to_string();
        };
        serde_json::to_string(&guard.catalog.adult_vault_channels)
            .unwrap_or_else(|_| "[]".to_string())
    }

    pub fn import_m3u_and_persist(&self, raw_m3u: &str) -> Result<String, String> {
        let parsed = parse_and_classify(raw_m3u);
        let mut guard = self.state.write().map_err(|_| "lock poisoned".to_string())?;

        let mut max_pub_num = guard
            .catalog
            .public_channels
            .iter()
            .map(|c| c.number)
            .max()
            .unwrap_or(0);
        let mut max_adult_num = guard
            .catalog
            .adult_vault_channels
            .iter()
            .map(|c| c.number)
            .max()
            .unwrap_or(9000);

        let mut added_public = 0usize;
        for mut ch in parsed.public_channels {
            max_pub_num += 1;
            ch.number = max_pub_num;
            ch.id = format!("m3u_imp_{}", max_pub_num);
            ch.is_adult = false;
            guard.catalog.public_channels.push(ch);
            added_public += 1;
        }

        let mut added_adult = 0usize;
        for mut ch in parsed.adult_vault_channels {
            max_adult_num += 1;
            ch.number = max_adult_num;
            ch.id = format!("m3u_adult_imp_{}", max_adult_num);
            ch.is_adult = true;
            guard.catalog.adult_vault_channels.push(ch);
            added_adult += 1;
        }

        if let Some(ref dir) = guard.cache_dir {
            save_cache_atomic(dir, &guard.catalog)?;
        }

        Ok(format!(
            "{{\"addedPublic\":{},\"addedAdult\":{}}}",
            added_public, added_adult
        ))
    }

    pub fn probe_batch_json(&self, channel_ids_json: &str, is_network_online: bool) -> String {
        let target_ids: Vec<String> = serde_json::from_str(channel_ids_json).unwrap_or_default();
        let target_set: HashSet<String> = target_ids.into_iter().collect();

        let mut to_probe: Vec<Channel> = {
            let Ok(guard) = self.state.read() else {
                return "[]".to_string();
            };
            guard
                .catalog
                .public_channels
                .iter()
                .filter(|c| target_set.is_empty() || target_set.contains(&c.id))
                .cloned()
                .collect()
        };

        probe_channels(&mut to_probe, is_network_online);

        #[derive(serde::Serialize)]
        #[serde(rename_all = "camelCase")]
        struct ProbeResult {
            id: String,
            status: String,
            active_server_idx: usize,
        }

        let mut results = Vec::with_capacity(to_probe.len());
        if let Ok(mut guard) = self.state.write() {
            for probed in &to_probe {
                if let Some(ch) = guard
                    .catalog
                    .public_channels
                    .iter_mut()
                    .find(|c| c.id == probed.id)
                {
                    ch.status = probed.status.clone();
                    ch.active_server_idx = probed.active_server_idx;
                }
                results.push(ProbeResult {
                    id: probed.id.clone(),
                    status: probed.status.clone(),
                    active_server_idx: probed.active_server_idx,
                });
            }
            if is_network_online {
                if let Some(ref dir) = guard.cache_dir {
                    let _ = save_cache_atomic(dir, &guard.catalog);
                }
            }
        }

        serde_json::to_string(&results).unwrap_or_else(|_| "[]".to_string())
    }
}
