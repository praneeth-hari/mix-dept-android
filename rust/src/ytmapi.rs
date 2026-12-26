use serde_json::{json, Value};
use sha1::{Digest, Sha1};
use std::sync::RwLock;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

const ORIGIN: &str = "https://music.youtube.com";
const FALLBACK_VERSION: &str = "1.20261006.10.00";
const CONSENT: &str = "SOCS=CAISAiAD";
const WEB_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36";

struct WebState {
    version: String,
    visitor_data: String,
    fetched_at: u64,
}

pub struct YtmApi {
    web: tokio::sync::Mutex<Option<WebState>>,
    cookie: RwLock<Option<String>>,
    region: RwLock<String>,
}

impl YtmApi {
    pub fn new() -> Self {
        Self {
            web: tokio::sync::Mutex::new(None),
            cookie: RwLock::new(None),
            region: RwLock::new("US".to_owned()),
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

    pub async fn visitor_data(&self, http: &reqwest::Client) -> String {
        self.ensure_web(http).await.visitor_data
    }

    /// YouTube refuses every stream asked for under some visitor ids, so the next call fetches a new one.
    /// Must not be called from async code.
    pub fn forget_visitor(&self) {
        *self.web.blocking_lock() = None;
    }

    async fn ensure_web(&self, http: &reqwest::Client) -> WebState {
        let now = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default()
            .as_secs();

        {
            let guard = self.web.lock().await;
            if let Some(ref st) = *guard {
                if now.saturating_sub(st.fetched_at) < 3600 * 12 {
                    return WebState {
                        version: st.version.clone(),
                        visitor_data: st.visitor_data.clone(),
                        fetched_at: st.fetched_at,
                    };
                }
            }
        }

        let fetched = self.scrape_web(http).await.unwrap_or(WebState {
            version: FALLBACK_VERSION.to_owned(),
            visitor_data: String::new(),
            fetched_at: now,
        });

        let mut guard = self.web.lock().await;
        let out = WebState {
            version: fetched.version.clone(),
            visitor_data: fetched.visitor_data.clone(),
            fetched_at: fetched.fetched_at,
        };
        *guard = Some(fetched);
        out
    }

    async fn scrape_web(&self, http: &reqwest::Client) -> anyhow::Result<WebState> {
        let html = http
            .get(ORIGIN)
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
        let now = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default()
            .as_secs();

        Ok(WebState {
            version,
            visitor_data,
            fetched_at: now,
        })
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

    #[test]
    fn forgetting_the_visitor_drops_the_kept_one() {
        let api = YtmApi::new();
        *api.web.blocking_lock() = Some(WebState { version: "1".into(), visitor_data: "refused".into(), fetched_at: u64::MAX });
        api.forget_visitor();
        assert!(api.web.blocking_lock().is_none());
    }
}
