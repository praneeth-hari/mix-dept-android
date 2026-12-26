mod innertube;
mod lyrics;
mod ytm;
mod ytmapi;

use jni::objects::{JClass, JString};
use jni::sys::jstring;
use jni::JNIEnv;
use once_cell::sync::Lazy;
use serde::Serialize;
use tokio::runtime::Runtime;
use ytmapi::YtmApi;

static RUNTIME: Lazy<Runtime> = Lazy::new(|| {
    tokio::runtime::Builder::new_multi_thread()
        .enable_all()
        .build()
        .expect("Failed to build Tokio runtime")
});

static HTTP: Lazy<reqwest::Client> = Lazy::new(|| {
    reqwest::Client::builder()
        .pool_max_idle_per_host(8)
        .build()
        .expect("Failed to build reqwest client")
});

static API: Lazy<YtmApi> = Lazy::new(YtmApi::new);

#[derive(Serialize)]
struct ApiResponse<T: Serialize> {
    ok: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    data: Option<T>,
    #[serde(skip_serializing_if = "Option::is_none")]
    error: Option<String>,
}

fn to_json_response<T: Serialize>(res: anyhow::Result<T>) -> String {
    match res {
        Ok(data) => serde_json::to_string(&ApiResponse {
            ok: true,
            data: Some(data),
            error: None,
        })
        .unwrap_or_else(|e| format!(r#"{{"ok":false,"error":"Serialization error: {e}"}}"#)),
        Err(e) => serde_json::to_string(&ApiResponse::<()> {
            ok: false,
            data: None,
            error: Some(format!("{e:#}")),
        })
        .unwrap_or_else(|_| r#"{"ok":false,"error":"Unknown error"}"#.to_owned()),
    }
}

fn get_str(env: &mut JNIEnv, s: JString) -> String {
    env.get_string(&s)
        .map(|js| js.to_string_lossy().into_owned())
        .unwrap_or_default()
}

fn make_jstring(env: &mut JNIEnv, s: String) -> jstring {
    env.new_string(s)
        .or_else(|_| env.new_string(r#"{"ok":false,"error":"JNI string allocation failed"}"#))
        .map(|js| js.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_app_aeri_mobile_RustCore_nativeInit(
    _env: JNIEnv,
    _class: JClass,
) {
    android_logger::init_once(
        android_logger::Config::default()
            .with_max_level(log::LevelFilter::Info)
            .with_tag("MixDeptCore"),
    );
    log::info!("MixDeptCore Rust library initialized");
}

#[no_mangle]
pub extern "system" fn Java_app_aeri_mobile_RustCore_nativeSetCookie(
    mut env: JNIEnv,
    _class: JClass,
    cookie: JString,
) {
    let c = get_str(&mut env, cookie);
    API.set_cookie(Some(c));
}

#[no_mangle]
pub extern "system" fn Java_app_aeri_mobile_RustCore_nativeHome(
    mut env: JNIEnv,
    _class: JClass,
    params: JString,
) -> jstring {
    let p = get_str(&mut env, params);
    let res = RUNTIME.block_on(async {
        let opt = if p.is_empty() { None } else { Some(p.as_str()) };
        ytm::home(&API, &HTTP, opt).await
    });
    make_jstring(&mut env, to_json_response(res))
}

#[no_mangle]
pub extern "system" fn Java_app_aeri_mobile_RustCore_nativeSearch(
    mut env: JNIEnv,
    _class: JClass,
    query: JString,
    filter: JString,
) -> jstring {
    let q = get_str(&mut env, query);
    let f = get_str(&mut env, filter);
    let res = RUNTIME.block_on(async { ytm::search(&API, &HTTP, &q, &f).await });
    make_jstring(&mut env, to_json_response(res))
}

#[no_mangle]
pub extern "system" fn Java_app_aeri_mobile_RustCore_nativeBrowse(
    mut env: JNIEnv,
    _class: JClass,
    browse_id: JString,
    params: JString,
) -> jstring {
    let id = get_str(&mut env, browse_id);
    let p = get_str(&mut env, params);
    let res = RUNTIME.block_on(async { ytm::browse(&API, &HTTP, &id, Some(p.as_str())).await });
    make_jstring(&mut env, to_json_response(res))
}

#[no_mangle]
pub extern "system" fn Java_app_aeri_mobile_RustCore_nativeRadio(
    mut env: JNIEnv,
    _class: JClass,
    video_id: JString,
    playlist_id: JString,
) -> jstring {
    let vid = get_str(&mut env, video_id);
    let pid = get_str(&mut env, playlist_id);
    let res = RUNTIME.block_on(async {
        let opt = if pid.is_empty() { None } else { Some(pid.as_str()) };
        ytm::radio(&API, &HTTP, &vid, opt).await
    });
    make_jstring(&mut env, to_json_response(res))
}

#[no_mangle]
pub extern "system" fn Java_app_aeri_mobile_RustCore_nativeStreamUrl(
    mut env: JNIEnv,
    _class: JClass,
    video_id: JString,
) -> jstring {
    let vid = get_str(&mut env, video_id);
    let res = RUNTIME.block_on(async {
        let visitor = API.visitor_data(&HTTP).await;
        innertube::resolve_audio(&HTTP, &vid, &visitor).await
    });
    make_jstring(&mut env, to_json_response(res))
}

#[no_mangle]
pub extern "system" fn Java_app_aeri_mobile_RustCore_nativeStreamUrlWithQuality(
    mut env: JNIEnv,
    _class: JClass,
    video_id: JString,
    quality: JString,
) -> jstring {
    let vid = get_str(&mut env, video_id);
    let q = get_str(&mut env, quality);
    let res = RUNTIME.block_on(async {
        let visitor = API.visitor_data(&HTTP).await;
        innertube::resolve_audio_with_quality(&HTTP, &vid, &visitor, &q).await
    });
    make_jstring(&mut env, to_json_response(res))
}

#[no_mangle]
pub extern "system" fn Java_app_aeri_mobile_RustCore_nativeExplore(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let res = RUNTIME.block_on(async { ytm::explore(&API, &HTTP).await });
    make_jstring(&mut env, to_json_response(res))
}

#[no_mangle]
pub extern "system" fn Java_app_aeri_mobile_RustCore_nativeSearchSuggestions(
    mut env: JNIEnv,
    _class: JClass,
    query: JString,
) -> jstring {
    let q = get_str(&mut env, query);
    let res = RUNTIME.block_on(async { ytm::search_suggestions(&API, &HTTP, &q).await });
    make_jstring(&mut env, to_json_response(res))
}

#[no_mangle]
pub extern "system" fn Java_app_aeri_mobile_RustCore_nativeLyrics(
    mut env: JNIEnv,
    _class: JClass,
    title: JString,
    artist: JString,
    album: JString,
    duration_sec: jni::sys::jint,
) -> jstring {
    let t = get_str(&mut env, title);
    let a = get_str(&mut env, artist);
    let alb = get_str(&mut env, album);
    let dur = if duration_sec > 0 {
        Some(duration_sec as u32)
    } else {
        None
    };
    let res = RUNTIME.block_on(async {
        let opt_alb = if alb.is_empty() { None } else { Some(alb.as_str()) };
        lyrics::fetch_lyrics(&HTTP, &t, &a, opt_alb, dur).await
    });
    make_jstring(&mut env, to_json_response(res))
}

#[no_mangle]
pub extern "system" fn Java_app_aeri_mobile_RustCore_nativeSetRegion(
    mut env: JNIEnv,
    _class: JClass,
    region: JString,
) {
    let r = get_str(&mut env, region);
    API.set_region(&r);
}

#[no_mangle]
pub extern "system" fn Java_app_aeri_mobile_RustCore_nativeForgetVisitor(_env: JNIEnv, _class: JClass) {
    API.forget_visitor();
}

#[no_mangle]
pub extern "system" fn Java_app_aeri_mobile_RustCore_nativeCharts(
    mut env: JNIEnv,
    _class: JClass,
    country: JString,
) -> jstring {
    let c = get_str(&mut env, country);
    let res = RUNTIME.block_on(async { ytm::charts(&API, &HTTP, &c).await });
    make_jstring(&mut env, to_json_response(res))
}

#[no_mangle]
pub extern "system" fn Java_app_aeri_mobile_RustCore_nativeRelated(
    mut env: JNIEnv,
    _class: JClass,
    video_id: JString,
) -> jstring {
    let vid = get_str(&mut env, video_id);
    let res = RUNTIME.block_on(async { ytm::related(&API, &HTTP, &vid).await });
    make_jstring(&mut env, to_json_response(res))
}
