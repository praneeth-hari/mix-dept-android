use serde::Serialize;
use serde_json::{json, Value};
use std::time::Duration;

pub const ORIGIN: &str = "https://www.youtube.com";
pub const VISIONOS_UA: &str = "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15";
pub const IOS_PRODUCER_UA: &str = "com.google.ios.youtubeproducer/0.147.945 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)";

#[derive(Debug, Clone, Serialize)]
pub struct ResolvedStream {
    pub url: String,
    pub mime_type: String,
    pub itag: u32,
    pub bitrate: Option<u64>,
    pub duration_ms: u64,
    pub loudness_db: Option<f32>,
    pub is_hls: bool,
    pub user_agent: String,
}

struct Client {
    name: &'static str,
    id: &'static str,
    version: &'static str,
    ua: &'static str,
    model: &'static str,
    os: &'static str,
    os_version: &'static str,
}

const VISIONOS: Client = Client {
    name: "VISIONOS",
    id: "101",
    version: "1.02",
    ua: VISIONOS_UA,
    model: "RealityDevice17,1",
    os: "visionOS",
    os_version: "26.5.23O471",
};

const IOS_PRODUCER: Client = Client {
    name: "IOS_PRODUCER",
    id: "92",
    version: "0.147.945",
    ua: IOS_PRODUCER_UA,
    model: "iPhone16,2",
    os: "iPhone",
    os_version: "18.3.2.22D82",
};

fn is_original(xtags: &str) -> bool {
    use base64::Engine;
    const PAIR: &[u8] = b"\x05acont\x12\x08original";
    base64::engine::general_purpose::URL_SAFE_NO_PAD
        .decode(xtags.trim_end_matches('='))
        .is_ok_and(|b| b.windows(PAIR.len()).any(|w| w == PAIR))
}

fn audio_format<'a>(formats: &'a [Value], itag: u64) -> Option<&'a Value> {
    let same = || formats.iter().filter(move |f| f["itag"] == itag);
    same()
        .find(|f| f["xtags"].as_str().is_some_and(is_original))
        .or_else(|| same().find(|f| f["audioTrack"]["audioIsDefault"] == true))
        .or_else(|| same().next())
}

fn loudness(resp: &Value, format: &Value) -> Option<f32> {
    format["loudnessDb"]
        .as_f64()
        .map(|v| v as f32)
        .or_else(|| {
            let a = &resp["playerConfig"]["audioConfig"];
            let track = a["trackAbsoluteLoudnessLkfs"]
                .as_f64()
                .or_else(|| a["perceptualLoudnessDb"].as_f64())?;
            Some((track - a["loudnessTargetLkfs"].as_f64().unwrap_or(-14.0)) as f32)
        })
}

async fn player_with(
    http: &reqwest::Client,
    origin: &str,
    video_id: &str,
    visitor_data: &str,
    client: &Client,
) -> anyhow::Result<Value> {
    let body = json!({
        "context": {
            "client": {
                "clientName": client.name,
                "clientVersion": client.version,
                "deviceMake": "Apple",
                "deviceModel": client.model,
                "userAgent": client.ua,
                "osName": client.os,
                "osVersion": client.os_version,
                "hl": "en",
                "gl": "US",
                "visitorData": visitor_data,
            }
        },
        "videoId": video_id,
        "contentCheckOk": true,
        "racyCheckOk": true,
    });

    let resp: Value = http
        .post(format!("{origin}/youtubei/v1/player?prettyPrint=false"))
        .header("User-Agent", client.ua)
        .header("X-YouTube-Client-Name", client.id)
        .header("X-YouTube-Client-Version", client.version)
        .header("X-Goog-Visitor-Id", visitor_data)
        .header("Origin", ORIGIN)
        .timeout(Duration::from_secs(10))
        .json(&body)
        .send()
        .await?
        .error_for_status()?
        .json()
        .await?;

    let status = &resp["playabilityStatus"];
    if status["status"] != "OK" {
        let st = status["status"].as_str().unwrap_or("UNPLAYABLE");
        let reason = status["reason"].as_str().unwrap_or("no reason given");
        anyhow::bail!("{st}: {reason}");
    }
    Ok(resp)
}

/// The picture of a music video, without sound. Many songs only have a still cover that YouTube
/// sends as a square video; that is not a music video, so it counts as none.
fn pick_video(resp: &Value, client: &Client, low: bool) -> Option<ResolvedStream> {
    let formats = resp["streamingData"]["adaptiveFormats"].as_array()?;
    // H.264 plays on every phone. More than 720 lines is wasted on a phone screen.
    let order: &[u64] = if low { &[134, 133, 160] } else { &[136, 298, 135, 134, 133, 160] };
    let f = order.iter().find_map(|&itag| {
        formats.iter().find(|f| {
            f["itag"] == itag && f["url"].is_string() && f["width"].is_u64() && f["width"] != f["height"]
        })
    })?;
    Some(ResolvedStream {
        url: f["url"].as_str()?.to_owned(),
        mime_type: f["mimeType"].as_str().unwrap_or("video/mp4").to_owned(),
        itag: f["itag"].as_u64()? as u32,
        bitrate: f["averageBitrate"].as_u64().or_else(|| f["bitrate"].as_u64()),
        duration_ms: f["approxDurationMs"].as_str().and_then(|d| d.parse().ok()).unwrap_or(0),
        loudness_db: None,
        is_hls: false,
        user_agent: client.ua.to_owned(),
    })
}

fn pick(resp: &Value, client: &Client, quality: &str) -> Option<ResolvedStream> {
    match quality {
        "video" => pick_video(resp, client, false),
        "video-low" => pick_video(resp, client, true),
        _ => pick_audio(resp, client, quality),
    }
}

fn pick_audio(resp: &Value, client: &Client, quality: &str) -> Option<ResolvedStream> {
    let formats = resp["streamingData"]["adaptiveFormats"]
        .as_array()
        .map(Vec::as_slice)
        .unwrap_or_default();

    let order: &[u64] = match quality {
        "low" => &[139u64, 140, 251],
        "standard" => &[140u64, 139, 251],
        _ => &[251u64, 140, 139],
    };

    for &itag in order {
        if let Some(f) = audio_format(formats, itag) {
            if let Some(url) = f["url"].as_str() {
                let bitrate = f["averageBitrate"]
                    .as_u64()
                    .or_else(|| f["bitrate"].as_u64())
                    .filter(|&b| b > 0);
                let duration_ms = f["approxDurationMs"]
                    .as_str()
                    .and_then(|d| d.parse().ok())
                    .unwrap_or(0);
                let mime_type = f["mimeType"]
                    .as_str()
                    .unwrap_or(if itag == 251 { "audio/webm" } else { "audio/mp4" })
                    .to_owned();
                return Some(ResolvedStream {
                    url: url.to_owned(),
                    mime_type,
                    itag: itag as u32,
                    bitrate,
                    duration_ms,
                    loudness_db: loudness(resp, f),
                    is_hls: false,
                    user_agent: client.ua.to_owned(),
                });
            }
        }
    }

    // Fallback to HLS manifest if progressive adaptive formats are missing.
    if let Some(hls_url) = resp["streamingData"]["hlsManifestUrl"].as_str() {
        return Some(ResolvedStream {
            url: hls_url.to_owned(),
            mime_type: "application/x-mpegURL".to_owned(),
            itag: 234,
            bitrate: None,
            duration_ms: 0,
            loudness_db: None,
            is_hls: true,
            user_agent: client.ua.to_owned(),
        });
    }

    None
}

pub async fn resolve_with_quality(
    http: &reqwest::Client,
    origin: &str,
    video_id: &str,
    visitor_data: &str,
    quality: &str,
) -> anyhow::Result<ResolvedStream> {
    match player_with(http, origin, video_id, visitor_data, &VISIONOS).await {
        Ok(resp) => pick(&resp, &VISIONOS, quality)
            .ok_or_else(|| anyhow::anyhow!("YouTube sent no {} for this song", if quality.starts_with("video") { "video" } else { "audio" })),
        Err(vision_err) => {
            // Fallback to iOS Producer (handles Made for Kids tracks).
            if let Ok(resp) = player_with(http, origin, video_id, visitor_data, &IOS_PRODUCER).await {
                if let Some(stream) = pick(&resp, &IOS_PRODUCER, quality) {
                    return Ok(stream);
                }
            }
            Err(vision_err)
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn format(itag: u64, width: u64, height: u64) -> Value {
        json!({ "itag": itag, "url": format!("https://v.test/{itag}"), "mimeType": "video/mp4", "width": width, "height": height })
    }

    fn picked(formats: Vec<Value>, quality: &str) -> Option<u32> {
        let resp = json!({ "streamingData": { "adaptiveFormats": formats, "hlsManifestUrl": "https://v.test/hls" } });
        pick(&resp, &VISIONOS, quality).map(|s| s.itag)
    }

    #[test]
    fn video_is_at_most_720_lines_and_smaller_on_low_data() {
        let all = || vec![format(137, 1920, 1080), format(136, 1280, 720), format(134, 640, 360)];
        assert_eq!(picked(all(), "video"), Some(136));
        assert_eq!(picked(all(), "video-low"), Some(134));
    }

    #[test]
    fn a_still_cover_is_not_a_video() {
        assert_eq!(picked(vec![format(136, 720, 720), format(134, 360, 360)], "video"), None);
        assert_eq!(picked(vec![], "video"), None);
    }

    #[test]
    fn audio_never_picks_a_video_stream() {
        assert_eq!(picked(vec![format(136, 1280, 720), json!({ "itag": 140, "url": "a" })], "auto"), Some(140));
    }
}
