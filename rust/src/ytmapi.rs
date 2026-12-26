use serde::Serialize;
use serde_json::{json, Value};
use sha1::{Digest, Sha1};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::RwLock;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use crate::innertube::{self, ResolvedStream};

const ORIGIN: &str = "https://music.youtube.com";
const FALLBACK_VERSION: &str = "1.20261006.10.00";
const CONSENT: &str = "SOCS=CAISAiAD";
const WEB_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36";

/// How long a visitor id is used before a new one is fetched.
const VISITOR_SECS: u64 = 3600 * 12;
/// After a failed fetch there is no id; try again soon, but not on every call.
const NO_VISITOR_SECS: u64 = 30;

#[derive(Clone)]
struct WebState {
    /// Counts up with every fetch, so a session can be named without exposing its visitor id.
    session: u64,
    version: String,
    visitor_data: String,
    fetched_at: u64,
}

/// A resolved stream and the session it was issued to.
#[derive(Serialize)]
pub struct IssuedStream {
    #[serde(flatten)]
    pub stream: ResolvedStream,
    pub session: u64,
}

pub struct YtmApi {
    web: tokio::sync::Mutex<Option<WebState>>,
    cookie: RwLock<Option<String>>,
    region: RwLock<String>,
    /// Sessions up to and including this one are not used again.
    rejected: AtomicU64,
    origin: String,
    player_origin: String,
}

impl YtmApi {
    pub fn new() -> Self {
        Self::at(ORIGIN, innertube::ORIGIN)
    }

    fn at(origin: &str, player_origin: &str) -> Self {
        Self {
            web: tokio::sync::Mutex::new(None),
            cookie: RwLock::new(None),
            region: RwLock::new("US".to_owned()),
            rejected: AtomicU64::new(0),
            origin: origin.to_owned(),
            player_origin: player_origin.to_owned(),
        }
    }

    pub fn set_cookie(&self, cookie: Option<String>) {
        let mut guard = self.cookie.write().unwrap_or_else(|e| e.into_inner());
        *guard = cookie.filter(|c| !c.trim().is_empty());
    }

    /// Two-letter country used for recommendations; anything else is ignored.
    pub fn set_region(&self, code: &str) {
        if code.len() == 2 && code.bytes().all(|b| b.is_ascii_uppercase()) {
            *self.region.write().unwrap_or_else(|e| e.into_inner()) = code.to_owned();
        }
    }

    /// Resolves a track's audio, or its picture for the "video" qualities, as the current session.
    pub async fn stream(
        &self,
        http: &reqwest::Client,
        video_id: &str,
        quality: &str,
    ) -> anyhow::Result<IssuedStream> {
        let web = self.ensure_web(http).await;
        let stream = innertube::resolve_with_quality(
            http,
            &self.player_origin,
            video_id,
            &web.visitor_data,
            quality,
        )
        .await?;
        Ok(IssuedStream { stream, session: web.session })
    }

    /// YouTube refuses every stream issued to some visitor ids. This makes the next call fetch a new one.
    /// Rejecting a session that was already replaced does nothing, and this never waits.
    pub fn reject_session(&self, session: u64) {
        self.rejected.fetch_max(session, Ordering::SeqCst);
    }

    async fn ensure_web(&self, http: &reqwest::Client) -> WebState {
        let now = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default()
            .as_secs();

        // Held while fetching, so callers that need a new session share one fetch.
        let mut guard = self.web.lock().await;
        if let Some(st) = guard.as_ref() {
            let lifetime = if st.visitor_data.is_empty() { NO_VISITOR_SECS } else { VISITOR_SECS };
            if st.session > self.rejected.load(Ordering::SeqCst)
                && now.saturating_sub(st.fetched_at) < lifetime
            {
                return st.clone();
            }
        }

        let session = guard.as_ref().map_or(1, |st| st.session + 1);
        let (version, visitor_data) = self
            .scrape_web(http)
            .await
            .unwrap_or_else(|_| (FALLBACK_VERSION.to_owned(), String::new()));
        let fresh = WebState { session, version, visitor_data, fetched_at: now };
        *guard = Some(fresh.clone());
        fresh
    }

    async fn scrape_web(&self, http: &reqwest::Client) -> anyhow::Result<(String, String)> {
        let html = http
            .get(&self.origin)
            .header("User-Agent", WEB_UA)
            .header("Cookie", CONSENT)
            .timeout(Duration::from_secs(10))
            .send()
            .await?
            .error_for_status()?
            .text()
            .await?;

        let version = extract_json_str(&html, "INNERTUBE_CLIENT_VERSION")
            .unwrap_or_else(|| FALLBACK_VERSION.to_owned());
        let visitor_data = extract_json_str(&html, "VISITOR_DATA").unwrap_or_default();
        Ok((version, visitor_data))
    }

    pub async fn call(
        &self,
        http: &reqwest::Client,
        endpoint: &str,
        body: Value,
    ) -> anyhow::Result<Value> {
        self.post(http, endpoint, "", body).await
    }

    /// Loads the next page of a section list from its continuation token.
    pub async fn call_continuation(
        &self,
        http: &reqwest::Client,
        endpoint: &str,
        token: &str,
    ) -> anyhow::Result<Value> {
        let token: String = url::form_urlencoded::byte_serialize(
            // Tokens arrive percent-encoded; decode first so they are not encoded twice.
            token.replace("%3D", "=").as_bytes(),
        )
        .collect();
        let query = format!("&ctoken={token}&continuation={token}&type=next");
        self.post(http, endpoint, &query, json!({})).await
    }

    async fn post(
        &self,
        http: &reqwest::Client,
        endpoint: &str,
        query: &str,
        mut body: Value,
    ) -> anyhow::Result<Value> {
        let region = self.region.read().unwrap_or_else(|e| e.into_inner()).clone();
        let web = self.ensure_web(http).await;
        let cookie = self.cookie.read().unwrap_or_else(|e| e.into_inner()).clone();

        body["context"] = json!({
            "client": {
                "clientName": "WEB_REMIX",
                "clientVersion": web.version,
                "hl": "en",
                "gl": region,
            }
        });

        let url = format!("{ORIGIN}/youtubei/v1/{endpoint}?prettyPrint=false{query}");
        let mut req = http
            .post(&url)
            .header("User-Agent", WEB_UA)
            .header("Origin", ORIGIN)
            .header("Referer", format!("{ORIGIN}/"))
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", &web.version)
            .timeout(Duration::from_secs(12))
            .json(&body);

        if !web.visitor_data.is_empty() {
            req = req.header("X-Goog-Visitor-Id", &web.visitor_data);
        }

        if let Some(ref c) = cookie {
            req = req.header("Cookie", c);
            if let Some(sapisid) = extract_cookie(c, "SAPISID")
                .or_else(|| extract_cookie(c, "__Secure-3PAPISID"))
            {
                let ts = SystemTime::now()
                    .duration_since(UNIX_EPOCH)
                    .unwrap_or_default()
                    .as_secs();
                let mut hasher = Sha1::new();
                hasher.update(format!("{ts} {sapisid} {ORIGIN}").as_bytes());
                let hash = format!("{:x}", hasher.finalize());
                req = req
                    .header("Authorization", format!("SAPISIDHASH {ts}_{hash}"))
                    .header("X-Origin", ORIGIN)
                    .header("X-Goog-AuthUser", "0");
            }
        } else {
            req = req.header("Cookie", CONSENT);
        }

        let resp: Value = req.send().await?.error_for_status()?.json().await?;
        Ok(resp)
    }
}

fn extract_json_str(html: &str, key: &str) -> Option<String> {
    let needle = format!("\"{key}\":\"");
    let start = html.find(&needle)? + needle.len();
    let end = html[start..].find('"')?;
    Some(html[start..start + end].to_owned())
}

fn extract_cookie<'a>(cookie: &'a str, name: &str) -> Option<&'a str> {
    for part in cookie.split(';') {
        let part = part.trim();
        if let Some((k, v)) = part.split_once('=') {
            if k.trim() == name {
                return Some(v.trim());
            }
        }
    }
    None
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::{Read, Write};
    use std::net::TcpListener;
    use std::sync::atomic::AtomicUsize;
    use std::sync::Arc;

    /// A local stand-in for YouTube. The n-th page it serves carries visitor id "visitor-n", and each
    /// stream address names the visitor id it was requested with.
    struct FakeYoutube {
        api: YtmApi,
        http: reqwest::Client,
        pages: Arc<AtomicUsize>,
    }

    impl FakeYoutube {
        fn start(serves_pages: bool) -> Self {
            let listener = TcpListener::bind("127.0.0.1:0").unwrap();
            let origin = format!("http://{}", listener.local_addr().unwrap());
            let pages = Arc::new(AtomicUsize::new(0));
            let served = pages.clone();
            std::thread::spawn(move || {
                for socket in listener.incoming() {
                    let served = served.clone();
                    std::thread::spawn(move || answer(socket.unwrap(), &served, serves_pages));
                }
            });
            Self {
                api: YtmApi::at(&origin, &origin),
                http: reqwest::Client::builder().no_proxy().build().unwrap(),
                pages,
            }
        }

        async fn stream(&self) -> IssuedStream {
            self.api.stream(&self.http, "song", "auto").await.unwrap()
        }

        fn pages(&self) -> usize {
            self.pages.load(Ordering::SeqCst)
        }
    }

    fn answer(mut socket: std::net::TcpStream, pages: &AtomicUsize, serves_pages: bool) {
        let mut head = Vec::new();
        let mut byte = [0u8; 1];
        while !head.ends_with(b"\r\n\r\n") {
            if socket.read(&mut byte).unwrap_or(0) == 0 {
                return;
            }
            head.push(byte[0]);
        }
        let head = String::from_utf8_lossy(&head).to_lowercase();
        let header = |name: &str| {
            head.lines()
                .find_map(|l| l.strip_prefix(name)?.strip_prefix(':'))
                .map(|v| v.trim().to_owned())
                .unwrap_or_default()
        };
        let mut body = vec![0u8; header("content-length").parse().unwrap_or(0)];
        socket.read_exact(&mut body).unwrap();

        let (status, reply) = if head.starts_with("get ") {
            let page = pages.fetch_add(1, Ordering::SeqCst) + 1;
            // Long enough for concurrent callers to pile up.
            std::thread::sleep(Duration::from_millis(100));
            if serves_pages {
                ("200 OK", format!(r#"{{"VISITOR_DATA":"visitor-{page}"}}"#))
            } else {
                ("503 Service Unavailable", String::new())
            }
        } else {
            let url = format!("https://stream.test/{}", header("x-goog-visitor-id"));
            let reply = json!({
                "playabilityStatus": { "status": "OK" },
                "streamingData": { "adaptiveFormats": [{ "itag": 251, "url": url }] },
            });
            ("200 OK", reply.to_string())
        };
        let _ = write!(
            socket,
            "HTTP/1.1 {status}\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{reply}",
            reply.len()
        );
    }

    #[tokio::test]
    async fn a_session_is_kept_until_it_is_rejected() {
        let yt = FakeYoutube::start(true);
        let (first, second) = (yt.stream().await, yt.stream().await);
        assert_eq!(first.stream.url, "https://stream.test/visitor-1");
        assert_eq!(second.session, first.session);
        assert_eq!(yt.pages(), 1);
    }

    #[tokio::test]
    async fn streams_are_resolved_with_the_replacement_visitor() {
        let yt = FakeYoutube::start(true);
        let refused = yt.stream().await;
        yt.api.reject_session(refused.session);
        let fresh = yt.stream().await;
        assert_eq!(fresh.stream.url, "https://stream.test/visitor-2");
        assert!(fresh.session > refused.session);
        assert_eq!(yt.pages(), 2);
    }

    #[tokio::test]
    async fn late_reports_about_an_old_session_keep_the_new_one() {
        let yt = FakeYoutube::start(true);
        let refused = yt.stream().await;
        yt.api.reject_session(refused.session);
        yt.stream().await;
        for _ in 0..5 {
            yt.api.reject_session(refused.session);
            assert_eq!(yt.stream().await.stream.url, "https://stream.test/visitor-2");
        }
        assert_eq!(yt.pages(), 2);
    }

    #[tokio::test]
    async fn concurrent_requests_share_one_refresh() {
        let yt = FakeYoutube::start(true);
        let refused = yt.stream().await;
        let request = || async {
            yt.api.reject_session(refused.session);
            yt.stream().await.stream.url
        };
        let urls = tokio::join!(request(), request(), request(), request(), request(), request());
        for url in [urls.0, urls.1, urls.2, urls.3, urls.4, urls.5] {
            assert_eq!(url, "https://stream.test/visitor-2");
        }
        assert_eq!(yt.pages(), 2);
    }

    #[tokio::test]
    async fn a_failed_fetch_is_neither_repeated_at_once_nor_kept_for_long() {
        let yt = FakeYoutube::start(false);
        yt.stream().await;
        yt.stream().await;
        assert_eq!(yt.pages(), 1);
        yt.api.web.lock().await.as_mut().unwrap().fetched_at -= NO_VISITOR_SECS;
        yt.stream().await;
        assert_eq!(yt.pages(), 2);
    }

    #[test]
    fn the_app_receives_the_session_but_not_the_visitor_id() {
        let stream = ResolvedStream {
            url: "u".into(),
            mime_type: "audio/webm".into(),
            itag: 251,
            bitrate: None,
            duration_ms: 0,
            loudness_db: None,
            is_hls: false,
            user_agent: "ua".into(),
        };
        let sent = serde_json::to_value(IssuedStream { stream, session: 7 }).unwrap();
        assert_eq!(sent["session"], 7);
        assert_eq!(sent["url"], "u");
        assert!(sent.get("visitor_data").is_none());
    }

    /// Needs YouTube, so it only runs on request: `cargo test -- --ignored`.
    #[tokio::test]
    #[ignore]
    async fn live_streams_play_after_at_most_three_new_sessions() {
        let (api, http) = (YtmApi::new(), reqwest::Client::new());
        let found = crate::ytm::search(&api, &http, "telugu", "songs").await.unwrap();
        for track in found.iter().flat_map(|s| &s.tracks).take(3) {
            let mut statuses = Vec::new();
            for _ in 0..4 {
                let issued = api.stream(&http, &track.id, "auto").await.unwrap();
                let reply = http
                    .get(&issued.stream.url)
                    .header("User-Agent", &issued.stream.user_agent)
                    .header("Range", "bytes=0-65535")
                    .send()
                    .await
                    .unwrap();
                statuses.push(reply.status().as_u16());
                if reply.status().is_success() {
                    break;
                }
                api.reject_session(issued.session);
            }
            println!("{}: {statuses:?}", track.id);
            assert_eq!(statuses.last(), Some(&206));
        }
    }
}
