use std::sync::OnceLock;

use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jboolean, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;

use crate::m3u::parse_and_classify;
use crate::relay::{start_header_relay, stop_header_relay};
use crate::CoreEngine;

static ENGINE: OnceLock<CoreEngine> = OnceLock::new();

fn engine() -> &'static CoreEngine {
    ENGINE.get_or_init(CoreEngine::new)
}

fn jstr_to_string(env: &mut JNIEnv, input: JString) -> String {
    env.get_string(&input)
        .map(|s| s.to_string_lossy().into_owned())
        .unwrap_or_default()
}

fn string_to_jstr(env: &mut JNIEnv, value: &str) -> jstring {
    env.new_string(value)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_bumiayu_tvlauncher_core_NativeCore_initCore<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    cache_dir: JString<'local>,
    encrypted_catalog_bytes: JByteArray<'local>,
) -> jboolean {
    let dir = jstr_to_string(&mut env, cache_dir);
    let Ok(bytes) = env.convert_byte_array(encrypted_catalog_bytes) else {
        return JNI_FALSE;
    };
    if engine().init_core(&dir, &bytes).is_ok() {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bumiayu_tvlauncher_core_NativeCore_updateCloudCatalog<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    encrypted_or_json_bytes: JByteArray<'local>,
) -> jboolean {
    let Ok(bytes) = env.convert_byte_array(encrypted_or_json_bytes) else {
        return JNI_FALSE;
    };
    if engine().update_cloud_catalog(&bytes).is_ok() {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bumiayu_tvlauncher_core_NativeCore_getChannelsJson<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    category: JString<'local>,
    search_query: JString<'local>,
) -> jstring {
    let cat = jstr_to_string(&mut env, category);
    let query = jstr_to_string(&mut env, search_query);
    let json = engine().get_channels_json(&cat, &query);
    string_to_jstr(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_bumiayu_tvlauncher_core_NativeCore_getAdultVaultChannelsJson<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
) -> jstring {
    let json = engine().get_adult_vault_channels_json();
    string_to_jstr(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_bumiayu_tvlauncher_core_NativeCore_importM3uAndPersist<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    raw_m3u: JString<'local>,
) -> jstring {
    let raw = jstr_to_string(&mut env, raw_m3u);
    let json = engine()
        .import_m3u_and_persist(&raw)
        .unwrap_or_else(|_| "{\"addedPublic\":0,\"addedAdult\":0}".to_string());
    string_to_jstr(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_bumiayu_tvlauncher_core_NativeCore_parseM3uPlaylist<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    raw_m3u: JString<'local>,
) -> jstring {
    let raw = jstr_to_string(&mut env, raw_m3u);
    let parsed = parse_and_classify(&raw);
    let json = serde_json::to_string(&parsed)
        .unwrap_or_else(|_| "{\"publicChannels\":[],\"adultVaultChannels\":[]}".to_string());
    string_to_jstr(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_bumiayu_tvlauncher_core_NativeCore_probeBatchJson<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    channel_ids_json: JString<'local>,
    is_network_online: jboolean,
) -> jstring {
    let ids = jstr_to_string(&mut env, channel_ids_json);
    let online = is_network_online != JNI_FALSE;
    let json = engine().probe_batch_json(&ids, online);
    string_to_jstr(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_bumiayu_tvlauncher_core_NativeCore_startHeaderRelay<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    target_url: JString<'local>,
    user_agent: JString<'local>,
    referer: JString<'local>,
) -> jstring {
    let url = jstr_to_string(&mut env, target_url);
    let ua = jstr_to_string(&mut env, user_agent);
    let rf = jstr_to_string(&mut env, referer);
    let res = start_header_relay(&url, &ua, &rf).unwrap_or_default();
    string_to_jstr(&mut env, &res)
}

#[no_mangle]
pub extern "system" fn Java_com_bumiayu_tvlauncher_core_NativeCore_stopHeaderRelay<'local>(
    _env: JNIEnv<'local>,
    _class: JClass<'local>,
) {
    stop_header_relay();
}
