use serde::{Deserialize, Serialize};

fn default_format() -> String {
    "hls".to_string()
}

fn default_status() -> String {
    "GREY".to_string()
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct StreamSource {
    pub url: String,
    #[serde(default = "default_format")]
    pub format: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub user_agent: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub referer: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub origin: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub clear_key_id: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub clear_key_value: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub use_local_relay: Option<bool>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Channel {
    pub id: String,
    pub number: u32,
    pub name: String,
    pub category: String,
    #[serde(default)]
    pub group_title: String,
    #[serde(default)]
    pub logo_key: String,
    #[serde(rename = "isFixedTop10", default)]
    pub is_fixed_top10: bool,
    #[serde(default)]
    pub is_adult: bool,
    #[serde(default)]
    pub sources: Vec<StreamSource>,
    #[serde(default = "default_status")]
    pub status: String,
    #[serde(default)]
    pub active_server_idx: usize,
}

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CatalogPayload {
    pub version: u32,
    #[serde(default)]
    pub updated_at: String,
    #[serde(default)]
    pub public_channels: Vec<Channel>,
    #[serde(default)]
    pub adult_vault_channels: Vec<Channel>,
}
