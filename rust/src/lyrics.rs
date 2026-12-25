use serde::Serialize;
use serde_json::Value;
use std::time::Duration;

#[derive(Debug, Clone, Serialize)]
pub struct LyricLine {
    pub time_ms: u64,
    pub text: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct LyricsResult {
    pub synced: bool,
    pub source: String,
    pub lines: Vec<LyricLine>,
}

pub async fn fetch_lyrics(
    http: &reqwest::Client,
    title: &str,
    artist: &str,
    album: Option<&str>,
    duration_sec: Option<u32>,
) -> anyhow::Result<LyricsResult> {
    let mut url = reqwest::Url::parse("https://lrclib.net/api/get")?;
    {
        let mut q = url.query_pairs_mut();
        q.append_pair("track_name", title);
        q.append_pair("artist_name", artist);
        if let Some(alb) = album.filter(|s| !s.is_empty()) {
            q.append_pair("album_name", alb);
        }
        if let Some(dur) = duration_sec.filter(|&d| d > 0) {
            q.append_pair("duration", &dur.to_string());
        }
    }

    let resp = http
        .get(url)
        .header("User-Agent", "MixDeptMobile/0.1 (https://github.com/praneeth-hari/mix-dept-android)")
        .timeout(Duration::from_secs(8))
        .send()
        .await?;

    if resp.status().is_success() {
        let data: Value = resp.json().await?;
        if let Some(synced) = data["syncedLyrics"].as_str().filter(|s| !s.trim().is_empty()) {
            let lines = parse_lrc(synced);
            if !lines.is_empty() {
                return Ok(LyricsResult {
                    synced: true,
                    source: "LRCLib".to_owned(),
                    lines,
                });
            }
        }
        if let Some(plain) = data["plainLyrics"].as_str().filter(|s| !s.trim().is_empty()) {
            let lines = plain
                .lines()
                .map(|l| LyricLine {
                    time_ms: 0,
                    text: l.trim().to_owned(),
                })
                .collect();
            return Ok(LyricsResult {
                synced: false,
                source: "LRCLib".to_owned(),
                lines,
            });
        }
    }

    // Fallback to LRCLib search if exact match didn't hit.
    let mut search_url = reqwest::Url::parse("https://lrclib.net/api/search")?;
    search_url
        .query_pairs_mut()
        .append_pair("track_name", title)
        .append_pair("artist_name", artist);

    let list: Vec<Value> = http
        .get(search_url)
        .header("User-Agent", "MixDeptMobile/0.1 (https://github.com/praneeth-hari/mix-dept-android)")
        .timeout(Duration::from_secs(8))
        .send()
        .await?
        .error_for_status()?
        .json()
        .await?;

    for item in &list {
        if let Some(synced) = item["syncedLyrics"].as_str().filter(|s| !s.trim().is_empty()) {
            let lines = parse_lrc(synced);
            if !lines.is_empty() {
                return Ok(LyricsResult {
                    synced: true,
                    source: "LRCLib".to_owned(),
                    lines,
                });
            }
        }
    }

    for item in &list {
        if let Some(plain) = item["plainLyrics"].as_str().filter(|s| !s.trim().is_empty()) {
            let lines = plain
                .lines()
                .map(|l| LyricLine {
                    time_ms: 0,
                    text: l.trim().to_owned(),
                })
                .collect();
            return Ok(LyricsResult {
                synced: false,
                source: "LRCLib".to_owned(),
                lines,
            });
        }
    }

    anyhow::bail!("No lyrics found")
}

fn parse_lrc(lrc: &str) -> Vec<LyricLine> {
    let mut out = Vec::new();
    for line in lrc.lines() {
        let line = line.trim();
        let Some(rest) = line.strip_prefix('[') else { continue };
        let Some((tag, text)) = rest.split_once(']') else { continue };
        if let Some((min_s, sec_s)) = tag.split_once(':') {
            let Ok(min) = min_s.parse::<u64>() else { continue };
            let Ok(sec) = sec_s.parse::<f64>() else { continue };
            let time_ms = min * 60_000 + (sec * 1000.0).round() as u64;
            out.push(LyricLine {
                time_ms,
                text: text.trim().to_owned(),
            });
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_valid_and_malformed_lrc() {
        let input = "\
[ar:Artist]
[00:12.50] First line
[01:05] Second line
[bad:tag] Ignored
Plain text without bracket
[02:00.00]
";
        let lines = parse_lrc(input);
        assert_eq!(lines.len(), 3);
        assert_eq!(lines[0].time_ms, 12_500);
        assert_eq!(lines[0].text, "First line");
        assert_eq!(lines[1].time_ms, 65_000);
        assert_eq!(lines[1].text, "Second line");
        assert_eq!(lines[2].time_ms, 120_000);
        assert_eq!(lines[2].text, "");
    }
}
