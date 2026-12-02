use crate::crypto::{decrypt_catalog, encrypt_catalog, generate_nonce};
use crate::models::CatalogPayload;
use std::fs;
use std::path::Path;

pub const CACHE_FILE_NAME: &str = "channels_cache.bin";

pub fn save_cache_atomic(cache_dir: &Path, payload: &CatalogPayload) -> Result<(), String> {
    fs::create_dir_all(cache_dir).map_err(|e| format!("create cache dir failed: {}", e))?;
    let json_bytes =
        serde_json::to_vec(payload).map_err(|e| format!("serialize cache failed: {}", e))?;
    let nonce = generate_nonce();
    let encrypted = encrypt_catalog(&json_bytes, &nonce);

    let tmp_path = cache_dir.join(format!("{}.tmp", CACHE_FILE_NAME));
    let final_path = cache_dir.join(CACHE_FILE_NAME);

    fs::write(&tmp_path, &encrypted).map_err(|e| format!("write tmp cache failed: {}", e))?;
    if final_path.exists() {
        let _ = fs::remove_file(&final_path);
    }
    fs::rename(&tmp_path, &final_path).map_err(|e| format!("rename cache failed: {}", e))?;
    Ok(())
}

pub fn load_cache(cache_dir: &Path) -> Result<CatalogPayload, String> {
    let final_path = cache_dir.join(CACHE_FILE_NAME);
    let blob = fs::read(&final_path).map_err(|e| format!("read cache failed: {}", e))?;
    let decrypted = decrypt_catalog(&blob)?;
    serde_json::from_slice(&decrypted).map_err(|e| format!("parse cache failed: {}", e))
}
