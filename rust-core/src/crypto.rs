use chacha20poly1305::aead::{Aead, KeyInit};
use chacha20poly1305::{ChaCha20Poly1305, Key, Nonce};
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};

pub const CATALOG_MAGIC: &[u8; 6] = b"BMYV3\x01";
pub const CATALOG_KEY_HEX: &str =
    "42756d6961797554565f76335f4e65787447656e5f5365637265744b65793236";

static NONCE_COUNTER: AtomicU64 = AtomicU64::new(1);

fn decode_hex_nibble(b: u8) -> Result<u8, String> {
    match b {
        b'0'..=b'9' => Ok(b - b'0'),
        b'a'..=b'f' => Ok(b - b'a' + 10),
        b'A'..=b'F' => Ok(b - b'A' + 10),
        _ => Err(format!("invalid hex byte: 0x{:02x}", b)),
    }
}

pub fn catalog_key_bytes() -> [u8; 32] {
    let hex = CATALOG_KEY_HEX.as_bytes();
    assert_eq!(hex.len(), 64, "CATALOG_KEY_HEX must be 64 hex chars");
    let mut out = [0u8; 32];
    for i in 0..32 {
        let hi = decode_hex_nibble(hex[i * 2]).expect("valid hex high nibble");
        let lo = decode_hex_nibble(hex[i * 2 + 1]).expect("valid hex low nibble");
        out[i] = (hi << 4) | lo;
    }
    out
}

pub fn generate_nonce() -> [u8; 12] {
    let nanos = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_nanos() as u64)
        .unwrap_or(0);
    let seq = NONCE_COUNTER.fetch_add(1, Ordering::Relaxed);
    let mut nonce = [0u8; 12];
    nonce[..8].copy_from_slice(&nanos.to_le_bytes());
    nonce[8..12].copy_from_slice(&(seq as u32).to_le_bytes());
    nonce
}

pub fn encrypt_catalog(json_bytes: &[u8], nonce: &[u8; 12]) -> Vec<u8> {
    let key = catalog_key_bytes();
    let cipher = ChaCha20Poly1305::new(Key::from_slice(&key));
    let ciphertext = cipher
        .encrypt(Nonce::from_slice(nonce), json_bytes)
        .expect("ChaCha20-Poly1305 encryption should not fail");

    let mut out = Vec::with_capacity(CATALOG_MAGIC.len() + nonce.len() + ciphertext.len());
    out.extend_from_slice(CATALOG_MAGIC);
    out.extend_from_slice(nonce);
    out.extend_from_slice(&ciphertext);
    out
}

pub fn decrypt_catalog(blob: &[u8]) -> Result<Vec<u8>, String> {
    if blob.is_empty() {
        return Err("catalog payload is empty".to_string());
    }

    if blob.len() >= CATALOG_MAGIC.len() && &blob[..CATALOG_MAGIC.len()] == CATALOG_MAGIC {
        const MIN_ENCRYPTED_LEN: usize = 6 + 12 + 16;
        if blob.len() < MIN_ENCRYPTED_LEN {
            return Err("encrypted catalog frame is truncated".to_string());
        }
        let nonce = &blob[6..18];
        let ciphertext = &blob[18..];
        let key = catalog_key_bytes();
        let cipher = ChaCha20Poly1305::new(Key::from_slice(&key));
        return cipher
            .decrypt(Nonce::from_slice(nonce), ciphertext)
            .map_err(|_| "catalog decryption failed: authentication tag mismatch".to_string());
    }

    let without_bom = blob.strip_prefix(&[0xEF, 0xBB, 0xBF]).unwrap_or(blob);
    let trimmed = trim_ascii_start(without_bom);
    if trimmed.first() == Some(&b'{') {
        std::str::from_utf8(trimmed)
            .map_err(|e| format!("plain JSON fallback is not valid UTF-8: {}", e))?;
        return Ok(trimmed.to_vec());
    }

    Err("unrecognized catalog magic header".to_string())
}

fn trim_ascii_start(mut bytes: &[u8]) -> &[u8] {
    while let Some((&first, rest)) = bytes.split_first() {
        if first.is_ascii_whitespace() {
            bytes = rest;
        } else {
            break;
        }
    }
    bytes
}
