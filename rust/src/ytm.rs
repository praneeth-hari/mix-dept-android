use serde::Serialize;
use serde_json::{json, Value};

use crate::ytmapi::YtmApi;

#[derive(Debug, Clone, Serialize)]
pub struct TrackDto {
    pub id: String,
    pub title: String,
    pub artist: String,
    pub album: Option<String>,
    pub duration_sec: Option<u32>,
    pub thumb_url: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct CardDto {
    pub id: String,
    pub title: String,
    pub subtitle: String,
    pub kind: String, // "album", "playlist", "artist", "song"
    pub thumb_url: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct ShelfDto {
    pub title: String,
    pub tracks: Vec<TrackDto>,
    pub cards: Vec<CardDto>,
}

#[derive(Debug, Clone, Serialize)]
pub struct ChipDto {
    pub title: String,
    pub params: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct HomeDto {
    pub chips: Vec<ChipDto>,
    pub shelves: Vec<ShelfDto>,
}

#[derive(Debug, Clone, Serialize)]
pub struct BrowseDto {
    pub title: String,
    pub subtitle: String,
    pub thumb_url: String,
    pub tracks: Vec<TrackDto>,
    pub shelves: Vec<ShelfDto>,
    pub radio_playlist_id: Option<String>,
}

fn runs_text(v: &Value) -> String {
    v["runs"]
        .as_array()
        .map(|arr| {
            arr.iter()
                .filter_map(|r| r["text"].as_str())
                .collect::<String>()
        })
        .or_else(|| v["simpleText"].as_str().map(str::to_owned))
        .unwrap_or_default()
}

fn best_thumb(v: &Value) -> String {
    v["thumbnails"]
        .as_array()
        .and_then(|arr| arr.last())
        .and_then(|t| t["url"].as_str())
        .unwrap_or_default()
        .to_owned()
}

fn parse_duration_sec(text: &str) -> Option<u32> {
    let parts: Vec<u32> = text
        .trim()
        .split(':')
        .map(|p| p.parse::<u32>().ok())
        .collect::<Option<Vec<_>>>()?;
    match parts.as_slice() {
        [m, s] => Some(m * 60 + s),
        [h, m, s] => Some(h * 3600 + m * 60 + s),
        _ => None,
    }
}

fn parse_list_item(item: &Value) -> Option<TrackDto> {
    let mrlir = &item["musicResponsiveListItemRenderer"];
    if mrlir.is_null() {
        return None;
    }

    let video_id = mrlir["playlistItemData"]["videoId"]
        .as_str()
        .or_else(|| {
            mrlir["overlay"]["musicItemThumbnailOverlayRenderer"]["content"]
                ["musicPlayButtonRenderer"]["playNavigationEndpoint"]["watchEndpoint"]
                ["videoId"]
                .as_str()
        })?;

    let cols = mrlir["flexColumns"].as_array()?;
    let title = cols
        .first()
        .map(|c| runs_text(&c["musicResponsiveListItemFlexColumnRenderer"]["text"]))
        .unwrap_or_default();
    if title.is_empty() {
        return None;
    }

    let sub_runs = cols
        .get(1)
        .and_then(|c| c["musicResponsiveListItemFlexColumnRenderer"]["text"]["runs"].as_array());

    let mut artist_parts = Vec::new();
    let mut album = None;
    let mut duration_sec = None;

    if let Some(runs) = sub_runs {
        for r in runs {
            let txt = r["text"].as_str().unwrap_or_default().trim();
            if txt.is_empty() || txt == "•" || txt == "·" || txt == "," || txt == "&" {
                continue;
            }
            if let Some(d) = parse_duration_sec(txt) {
                duration_sec = Some(d);
                continue;
            }
            if matches!(txt, "Song" | "Video" | "Single" | "EP" | "Album") {
                continue;
            }
            if let Some(bid) = r["navigationEndpoint"]["browseEndpoint"]["browseId"].as_str() {
                if bid.starts_with("MPREb_") || bid.starts_with("OLAK5uy_") {
                    album = Some(txt.to_owned());
                    continue;
                }
            }
            artist_parts.push(txt.to_owned());
        }
    }

    let artist = if artist_parts.is_empty() {
        cols.get(1)
            .map(|c| runs_text(&c["musicResponsiveListItemFlexColumnRenderer"]["text"]))
            .unwrap_or_default()
    } else {
        artist_parts.join(", ")
    };

    let thumb_url = best_thumb(&mrlir["thumbnail"]["musicThumbnailRenderer"]["thumbnail"]);

    Some(TrackDto {
        id: video_id.to_owned(),
        title,
        artist,
        album,
        duration_sec,
        thumb_url,
    })
}

fn parse_two_row_card(item: &Value) -> Option<(Option<TrackDto>, Option<CardDto>)> {
    let mtrir = &item["musicTwoRowItemRenderer"];
    if mtrir.is_null() {
        return None;
    }

    let title = runs_text(&mtrir["title"]);
    let subtitle = runs_text(&mtrir["subtitle"]);
    let thumb_url = best_thumb(&mtrir["thumbnailRenderer"]["musicThumbnailRenderer"]["thumbnail"]);

    if let Some(video_id) = mtrir["navigationEndpoint"]["watchEndpoint"]["videoId"].as_str() {
        let track = TrackDto {
            id: video_id.to_owned(),
            title,
            artist: subtitle,
            album: None,
            duration_sec: None,
            thumb_url,
        };
        return Some((Some(track), None));
    }

    if let Some(browse_id) = mtrir["navigationEndpoint"]["browseEndpoint"]["browseId"].as_str() {
        let kind = if browse_id.starts_with("UC") {
            "artist"
        } else if browse_id.starts_with("MPREb_") {
            "album"
        } else {
            "playlist"
        };
        let card = CardDto {
            id: browse_id.to_owned(),
            title,
            subtitle,
            kind: kind.to_owned(),
            thumb_url,
        };
        return Some((None, Some(card)));
    }

    None
}

pub async fn home(api: &YtmApi, http: &reqwest::Client, params: Option<&str>) -> anyhow::Result<HomeDto> {
    let mut body = json!({ "browseId": "FEmusic_home" });
    if let Some(p) = params.filter(|s| !s.is_empty()) {
        body["params"] = json!(p);
    }
    let resp = api.call(http, "browse", body).await?;
    Ok(parse_home_response(&resp))
}

pub(crate) fn parse_home_response(resp: &Value) -> HomeDto {
    let section_list = &resp["contents"]["singleColumnBrowseResultsRenderer"]["tabs"][0]
        ["tabRenderer"]["content"]["sectionListRenderer"];

    let mut chips = Vec::new();
    if let Some(chip_items) = section_list["header"]["chipCloudRenderer"]["chips"].as_array() {
        for c in chip_items {
            let r = &c["chipCloudChipRenderer"];
            let title = runs_text(&r["text"]);
            let p = r["navigationEndpoint"]["browseEndpoint"]["params"]
                .as_str()
                .unwrap_or_default()
                .to_owned();
            if !title.is_empty() && !p.is_empty() {
                chips.push(ChipDto { title, params: p });
            }
        }
    }

    let mut shelves = Vec::new();
    if let Some(contents) = section_list["contents"].as_array() {
        for sec in contents {
            let shelf = &sec["musicCarouselShelfRenderer"];
            if shelf.is_null() {
                continue;
            }
            let title = runs_text(
                &shelf["header"]["musicCarouselShelfBasicHeaderRenderer"]["title"],
            );
            let mut tracks = Vec::new();
            let mut cards = Vec::new();

            if let Some(items) = shelf["contents"].as_array() {
                for it in items {
                    if let Some(t) = parse_list_item(it) {
                        tracks.push(t);
                    } else if let Some((t, c)) = parse_two_row_card(it) {
                        if let Some(t) = t {
                            tracks.push(t);
                        }
                        if let Some(c) = c {
                            cards.push(c);
                        }
                    }
                }
            }

            if !tracks.is_empty() || !cards.is_empty() {
                shelves.push(ShelfDto {
                    title,
                    tracks,
                    cards,
                });
            }
        }
    }

    HomeDto { chips, shelves }
}

pub async fn search(api: &YtmApi, http: &reqwest::Client, query: &str, filter: &str) -> anyhow::Result<Vec<ShelfDto>> {
    let mut body = json!({ "query": query });
    let params = match filter {
        "songs" => Some("EgWKAQIIAWoMEAMQBBAJEAoQBRAV"),
        "albums" => Some("EgWKAQIYAWoMEAMQBBAJEAoQBRAV"),
        "artists" => Some("EgWKAQIgAWoMEAMQBBAJEAoQBRAV"),
        "playlists" => Some("EgWKAQIoAWoMEAMQBBAJEAoQBRAV"),
        _ => None,
    };
    if let Some(p) = params {
        body["params"] = json!(p);
    }

    let resp = api.call(http, "search", body).await?;
    Ok(parse_search_response(&resp))
}

fn push_search_item(it: &Value, tracks: &mut Vec<TrackDto>, cards: &mut Vec<CardDto>) {
    if let Some(t) = parse_list_item(it) {
        tracks.push(t);
        return;
    }
    let item = &it["musicResponsiveListItemRenderer"];
    let Some(bid) = item["navigationEndpoint"]["browseEndpoint"]["browseId"].as_str() else {
        return;
    };
    let cols = item["flexColumns"].as_array();
    let col = |i: usize| {
        cols.and_then(|c| c.get(i))
            .map(|c| runs_text(&c["musicResponsiveListItemFlexColumnRenderer"]["text"]))
            .unwrap_or_default()
    };
    let thumb_url = best_thumb(&item["thumbnail"]["musicThumbnailRenderer"]["thumbnail"]);
    let kind = if bid.starts_with("UC") { "artist" } else if bid.starts_with("MPREb_") { "album" } else { "playlist" };
    cards.push(CardDto { id: bid.to_owned(), title: col(0), subtitle: col(1), kind: kind.to_owned(), thumb_url });
}

pub(crate) fn parse_search_response(resp: &Value) -> Vec<ShelfDto> {
    let tabs = resp["contents"]["tabbedSearchResultsRenderer"]["tabs"]
        .as_array()
        .map(Vec::as_slice)
        .unwrap_or_default();

    let mut shelves = Vec::new();
    for tab in tabs {
        let contents = tab["tabRenderer"]["content"]["sectionListRenderer"]["contents"]
            .as_array()
            .map(Vec::as_slice)
            .unwrap_or_default();
        // The unfiltered search wraps every result in its own itemSectionRenderer,
        // while filtered searches group them in a titled musicShelfRenderer.
        let mut loose = ShelfDto { title: "Top results".to_owned(), tracks: Vec::new(), cards: Vec::new() };
        for sec in contents {
            if let Some(items) = sec["itemSectionRenderer"]["contents"].as_array() {
                for it in items {
                    push_search_item(it, &mut loose.tracks, &mut loose.cards);
                }
                continue;
            }
            let ms = &sec["musicShelfRenderer"];
            if ms.is_null() {
                continue;
            }
            let title = runs_text(&ms["title"]);
            let mut tracks = Vec::new();
            let mut cards = Vec::new();
            if let Some(items) = ms["contents"].as_array() {
                for it in items {
                    push_search_item(it, &mut tracks, &mut cards);
                }
            }
            if !tracks.is_empty() || !cards.is_empty() {
                shelves.push(ShelfDto { title, tracks, cards });
            }
        }
        if !loose.tracks.is_empty() || !loose.cards.is_empty() {
            shelves.push(loose);
        }
    }

    shelves
}

pub async fn explore(api: &YtmApi, http: &reqwest::Client) -> anyhow::Result<HomeDto> {
    let resp = api
        .call(http, "browse", json!({ "browseId": "FEmusic_explore" }))
        .await?;
    Ok(parse_home_response(&resp))
}

pub async fn search_suggestions(
    api: &YtmApi,
    http: &reqwest::Client,
    query: &str,
) -> anyhow::Result<Vec<String>> {
    if query.trim().is_empty() {
        return Ok(Vec::new());
    }
    let resp = api
        .call(
            http,
            "music/get_search_suggestions",
            json!({ "input": query }),
        )
        .await?;
    Ok(parse_search_suggestions(&resp))
}

pub(crate) fn parse_search_suggestions(resp: &Value) -> Vec<String> {
    let mut out = Vec::new();
    let Some(contents) = resp["contents"].as_array() else {
        return out;
    };
    for sec in contents {
        let Some(items) = sec["searchSuggestionsSectionRenderer"]["contents"].as_array() else {
            continue;
        };
        for it in items {
            let txt = runs_text(&it["searchSuggestionRenderer"]["suggestion"]);
            if !txt.is_empty() && !out.contains(&txt) {
                out.push(txt);
            }
        }
    }
    out
}

pub async fn browse(api: &YtmApi, http: &reqwest::Client, browse_id: &str) -> anyhow::Result<BrowseDto> {
    let resp = api.call(http, "browse", json!({ "browseId": browse_id })).await?;
    Ok(parse_browse_response(&resp))
}

pub(crate) fn parse_browse_response(resp: &Value) -> BrowseDto {
    let header = &resp["header"]["musicDetailHeaderRenderer"];
    let immersive = &resp["header"]["musicImmersiveHeaderRenderer"];
    let title = if !header.is_null() {
        runs_text(&header["title"])
    } else {
        runs_text(&immersive["title"])
    };
    let subtitle = if !header.is_null() {
        runs_text(&header["subtitle"])
    } else {
        runs_text(&immersive["description"])
    };
    let thumb_url = if !header.is_null() {
        best_thumb(&header["thumbnail"]["croppedSquareThumbnailRenderer"]["thumbnail"])
    } else {
        best_thumb(&immersive["thumbnail"]["musicThumbnailRenderer"]["thumbnail"])
    };
    let radio_playlist_id = immersive["startRadioButton"]["buttonRenderer"]["navigationEndpoint"]
        ["watchEndpoint"]["playlistId"]
        .as_str()
        .or_else(|| {
            immersive["playButton"]["buttonRenderer"]["navigationEndpoint"]["watchEndpoint"]
                ["playlistId"]
                .as_str()
        })
        .map(str::to_owned);

    let mut tracks = Vec::new();
    let mut shelves = Vec::new();
    let sections = resp["contents"]["singleColumnBrowseResultsRenderer"]["tabs"][0]["tabRenderer"]["content"]["sectionListRenderer"]["contents"]
        .as_array()
        .or_else(|| {
            resp["contents"]["twoColumnBrowseResultsRenderer"]["secondaryContents"]["sectionListRenderer"]["contents"].as_array()
        })
        .map(Vec::as_slice)
        .unwrap_or_default();

    for sec in sections {
        let items = sec["musicShelfRenderer"]["contents"]
            .as_array()
            .or_else(|| sec["musicPlaylistShelfRenderer"]["contents"].as_array())
            .map(Vec::as_slice)
            .unwrap_or_default();
        for it in items {
            if let Some(mut t) = parse_list_item(it) {
                if t.thumb_url.is_empty() {
                    t.thumb_url = thumb_url.clone();
                }
                if t.artist.is_empty() {
                    t.artist = subtitle.clone();
                }
                tracks.push(t);
            }
        }

        let carousel = &sec["musicCarouselShelfRenderer"];
        if !carousel.is_null() {
            let shelf_title = runs_text(
                &carousel["header"]["musicCarouselShelfBasicHeaderRenderer"]["title"],
            );
            let mut shelf_tracks = Vec::new();
            let mut shelf_cards = Vec::new();
            if let Some(citems) = carousel["contents"].as_array() {
                for it in citems {
                    if let Some(t) = parse_list_item(it) {
                        shelf_tracks.push(t);
                    } else if let Some((t, c)) = parse_two_row_card(it) {
                        if let Some(t) = t {
                            shelf_tracks.push(t);
                        }
                        if let Some(c) = c {
                            shelf_cards.push(c);
                        }
                    }
                }
            }
            if !shelf_tracks.is_empty() || !shelf_cards.is_empty() {
                shelves.push(ShelfDto {
                    title: shelf_title,
                    tracks: shelf_tracks,
                    cards: shelf_cards,
                });
            }
        }
    }

    BrowseDto {
        title,
        subtitle,
        thumb_url,
        tracks,
        shelves,
        radio_playlist_id,
    }
}

pub async fn radio(
    api: &YtmApi,
    http: &reqwest::Client,
    video_id: &str,
    playlist_id: Option<&str>,
) -> anyhow::Result<Vec<TrackDto>> {
    let mut body = json!({
        "videoId": video_id,
        "isAudioOnly": true,
    });
    if let Some(pid) = playlist_id.filter(|s| !s.is_empty()) {
        body["playlistId"] = json!(pid);
    } else {
        body["playlistId"] = json!(format!("RDAMVM{video_id}"));
    }

    let resp = api.call(http, "next", body).await?;
    Ok(parse_radio_response(&resp))
}

pub(crate) fn parse_radio_response(resp: &Value) -> Vec<TrackDto> {
    let contents = resp["contents"]["singleColumnMusicWatchNextResultsRenderer"]["tabbedRenderer"]
        ["watchNextTabbedResultsRenderer"]["tabs"][0]["tabRenderer"]["content"]
        ["musicQueueRenderer"]["content"]["playlistPanelRenderer"]["contents"]
        .as_array()
        .map(Vec::as_slice)
        .unwrap_or_default();

    let mut tracks = Vec::new();
    for item in contents {
        let r = &item["playlistPanelVideoRenderer"];
        if r.is_null() {
            continue;
        }
        let Some(vid) = r["videoId"].as_str() else { continue };
        let title = runs_text(&r["title"]);
        let artist = runs_text(&r["shortBylineText"]);
        let duration_sec = parse_duration_sec(&runs_text(&r["lengthText"]));
        let thumb_url = best_thumb(&r["thumbnail"]);
        tracks.push(TrackDto {
            id: vid.to_owned(),
            title,
            artist,
            album: None,
            duration_sec,
            thumb_url,
        });
    }
    tracks
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_home_chips_and_shelves() {
        let fixture = json!({
            "contents": {
                "singleColumnBrowseResultsRenderer": {
                    "tabs": [{
                        "tabRenderer": {
                            "content": {
                                "sectionListRenderer": {
                                    "header": {
                                        "chipCloudRenderer": {
                                            "chips": [{
                                                "chipCloudChipRenderer": {
                                                    "text": { "runs": [{ "text": "Relax" }] },
                                                    "navigationEndpoint": { "browseEndpoint": { "params": "chip_relax" } }
                                                }
                                            }]
                                        }
                                    },
                                    "contents": [{
                                        "musicCarouselShelfRenderer": {
                                            "header": {
                                                "musicCarouselShelfBasicHeaderRenderer": {
                                                    "title": { "runs": [{ "text": "Quick picks" }] }
                                                }
                                            },
                                            "contents": [
                                                {
                                                    "musicTwoRowItemRenderer": {
                                                        "title": { "runs": [{ "text": "Midnight City" }] },
                                                        "subtitle": { "runs": [{ "text": "M83" }] },
                                                        "thumbnailRenderer": {
                                                            "musicThumbnailRenderer": {
                                                                "thumbnail": { "thumbnails": [{ "url": "https://img/small.jpg" }, { "url": "https://img/large.jpg" }] }
                                                            }
                                                        },
                                                        "navigationEndpoint": { "watchEndpoint": { "videoId": "vid123" } }
                                                    }
                                                },
                                                {
                                                    "musicTwoRowItemRenderer": {
                                                        "title": { "runs": [{ "text": "Hurry Up, We're Dreaming" }] },
                                                        "subtitle": { "runs": [{ "text": "Album • M83" }] },
                                                        "thumbnailRenderer": {
                                                            "musicThumbnailRenderer": {
                                                                "thumbnail": { "thumbnails": [{ "url": "https://img/alb.jpg" }] }
                                                            }
                                                        },
                                                        "navigationEndpoint": { "browseEndpoint": { "browseId": "MPREb_123" } }
                                                    }
                                                }
                                            ]
                                        }
                                    }]
                                }
                            }
                        }
                    }]
                }
            }
        });

        let home = parse_home_response(&fixture);
        assert_eq!(home.chips.len(), 1);
        assert_eq!(home.chips[0].title, "Relax");
        assert_eq!(home.chips[0].params, "chip_relax");
        assert_eq!(home.shelves.len(), 1);
        assert_eq!(home.shelves[0].tracks.len(), 1);
        assert_eq!(home.shelves[0].tracks[0].id, "vid123");
        assert_eq!(home.shelves[0].tracks[0].thumb_url, "https://img/large.jpg");
        assert_eq!(home.shelves[0].cards.len(), 1);
        assert_eq!(home.shelves[0].cards[0].kind, "album");
    }

    #[test]
    fn parses_search_songs_and_cards() {
        let fixture = json!({
            "contents": {
                "tabbedSearchResultsRenderer": {
                    "tabs": [{
                        "tabRenderer": {
                            "content": {
                                "sectionListRenderer": {
                                    "contents": [{
                                        "musicShelfRenderer": {
                                            "title": { "runs": [{ "text": "Songs" }] },
                                            "contents": [
                                                {
                                                    "musicResponsiveListItemRenderer": {
                                                        "playlistItemData": { "videoId": "abc999" },
                                                        "thumbnail": { "musicThumbnailRenderer": { "thumbnail": { "thumbnails": [{ "url": "https://img/t.jpg" }] } } },
                                                        "flexColumns": [
                                                            { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Starlight" }] } } },
                                                            {
                                                                "musicResponsiveListItemFlexColumnRenderer": {
                                                                    "text": {
                                                                        "runs": [
                                                                            { "text": "Muse" },
                                                                            { "text": " • " },
                                                                            { "text": "Black Holes", "navigationEndpoint": { "browseEndpoint": { "browseId": "MPREb_bh" } } },
                                                                            { "text": " • " },
                                                                            { "text": "4:00" }
                                                                        ]
                                                                    }
                                                                }
                                                            }
                                                        ]
                                                    }
                                                },
                                                {
                                                    "musicResponsiveListItemRenderer": {
                                                        "navigationEndpoint": { "browseEndpoint": { "browseId": "UC_muse" } },
                                                        "thumbnail": { "musicThumbnailRenderer": { "thumbnail": { "thumbnails": [{ "url": "https://img/art.jpg" }] } } },
                                                        "flexColumns": [
                                                            { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Muse" }] } } },
                                                            { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Artist" }] } } }
                                                        ]
                                                    }
                                                }
                                            ]
                                        }
                                    }]
                                }
                            }
                        }
                    }]
                }
            }
        });

        let shelves = parse_search_response(&fixture);
        assert_eq!(shelves.len(), 1);
        assert_eq!(shelves[0].tracks.len(), 1);
        let t = &shelves[0].tracks[0];
        assert_eq!(t.id, "abc999");
        assert_eq!(t.title, "Starlight");
        assert_eq!(t.artist, "Muse");
        assert_eq!(t.album.as_deref(), Some("Black Holes"));
        assert_eq!(t.duration_sec, Some(240));
        assert_eq!(shelves[0].cards.len(), 1);
        assert_eq!(shelves[0].cards[0].kind, "artist");
    }

    #[test]
    fn parses_unfiltered_search_item_sections() {
        let text = |t: &str| json!({ "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": t }] } } });
        let section = |item: Value| json!({ "itemSectionRenderer": { "contents": [{ "musicResponsiveListItemRenderer": item }] } });
        let fixture = json!({ "contents": { "tabbedSearchResultsRenderer": { "tabs": [{ "tabRenderer": { "content": {
            "sectionListRenderer": { "contents": [
                section(json!({ "playlistItemData": { "videoId": "vid1" }, "flexColumns": [text("Song One"), text("Singer")] })),
                section(json!({ "navigationEndpoint": { "browseEndpoint": { "browseId": "UCabc" } }, "flexColumns": [text("Singer"), text("Artist")] })),
            ] }
        } } }] } } });

        let shelves = parse_search_response(&fixture);

        assert_eq!(shelves.len(), 1);
        assert_eq!(shelves[0].tracks[0].id, "vid1");
        assert_eq!(shelves[0].cards[0].kind, "artist");
    }

    #[test]
    fn parses_browse_and_fills_missing_track_fields() {
        let fixture = json!({
            "header": {
                "musicDetailHeaderRenderer": {
                    "title": { "runs": [{ "text": "Discovery" }] },
                    "subtitle": { "runs": [{ "text": "Daft Punk" }] },
                    "thumbnail": { "croppedSquareThumbnailRenderer": { "thumbnail": { "thumbnails": [{ "url": "https://img/disc.jpg" }] } } }
                }
            },
            "contents": {
                "singleColumnBrowseResultsRenderer": {
                    "tabs": [{
                        "tabRenderer": {
                            "content": {
                                "sectionListRenderer": {
                                    "contents": [{
                                        "musicShelfRenderer": {
                                            "contents": [{
                                                "musicResponsiveListItemRenderer": {
                                                    "playlistItemData": { "videoId": "dp01" },
                                                    "flexColumns": [
                                                        { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "One More Time" }] } } }
                                                    ]
                                                }
                                            }]
                                        }
                                    }]
                                }
                            }
                        }
                    }]
                }
            }
        });

        let browse = parse_browse_response(&fixture);
        assert_eq!(browse.title, "Discovery");
        assert_eq!(browse.tracks.len(), 1);
        assert_eq!(browse.tracks[0].thumb_url, "https://img/disc.jpg");
        assert_eq!(browse.tracks[0].artist, "Daft Punk");
    }

    #[test]
    fn parses_radio_and_handles_empty_json() {
        let radio_fixture = json!({
            "contents": {
                "singleColumnMusicWatchNextResultsRenderer": {
                    "tabbedRenderer": {
                        "watchNextTabbedResultsRenderer": {
                            "tabs": [{
                                "tabRenderer": {
                                    "content": {
                                        "musicQueueRenderer": {
                                            "content": {
                                                "playlistPanelRenderer": {
                                                    "contents": [{
                                                        "playlistPanelVideoRenderer": {
                                                            "videoId": "r1",
                                                            "title": { "runs": [{ "text": "Track 1" }] },
                                                            "shortBylineText": { "runs": [{ "text": "Artist 1" }] },
                                                            "lengthText": { "runs": [{ "text": "1:02:03" }] },
                                                            "thumbnail": { "thumbnails": [{ "url": "https://img/r1.jpg" }] }
                                                        }
                                                    }]
                                                }
                                            }
                                        }
                                    }
                                }
                            }]
                        }
                    }
                }
            }
        });

        let radio = parse_radio_response(&radio_fixture);
        assert_eq!(radio.len(), 1);
        assert_eq!(radio[0].duration_sec, Some(3723));

        let empty = json!({});
        assert!(parse_home_response(&empty).shelves.is_empty());
        assert!(parse_search_response(&empty).is_empty());
        assert!(parse_browse_response(&empty).tracks.is_empty());
        assert!(parse_radio_response(&empty).is_empty());
        assert!(parse_search_suggestions(&empty).is_empty());
    }

    #[test]
    fn parses_search_suggestions_and_artist_shelves() {
        let sug_fixture = json!({
            "contents": [{
                "searchSuggestionsSectionRenderer": {
                    "contents": [
                        { "searchSuggestionRenderer": { "suggestion": { "runs": [{ "text": "daft punk" }] } } },
                        { "searchSuggestionRenderer": { "suggestion": { "runs": [{ "text": "daft punk" }] } } },
                        { "searchSuggestionRenderer": { "suggestion": { "runs": [{ "text": "daft punk discovery" }] } } }
                    ]
                }
            }]
        });
        let sugs = parse_search_suggestions(&sug_fixture);
        assert_eq!(sugs, vec!["daft punk", "daft punk discovery"]);

        let artist_fixture = json!({
            "header": {
                "musicImmersiveHeaderRenderer": {
                    "title": { "runs": [{ "text": "Daft Punk" }] },
                    "description": { "runs": [{ "text": "French electronic duo" }] },
                    "startRadioButton": { "buttonRenderer": { "navigationEndpoint": { "watchEndpoint": { "playlistId": "RDEM_dp" } } } }
                }
            },
            "contents": {
                "singleColumnBrowseResultsRenderer": {
                    "tabs": [{
                        "tabRenderer": {
                            "content": {
                                "sectionListRenderer": {
                                    "contents": [{
                                        "musicCarouselShelfRenderer": {
                                            "header": { "musicCarouselShelfBasicHeaderRenderer": { "title": { "runs": [{ "text": "Albums" }] } } },
                                            "contents": [{
                                                "musicTwoRowItemRenderer": {
                                                    "title": { "runs": [{ "text": "Homework" }] },
                                                    "subtitle": { "runs": [{ "text": "1997" }] },
                                                    "thumbnailRenderer": { "musicThumbnailRenderer": { "thumbnail": { "thumbnails": [{ "url": "https://img/hw.jpg" }] } } },
                                                    "navigationEndpoint": { "browseEndpoint": { "browseId": "MPREb_hw" } }
                                                }
                                            }]
                                        }
                                    }]
                                }
                            }
                        }
                    }]
                }
            }
        });
        let artist = parse_browse_response(&artist_fixture);
        assert_eq!(artist.title, "Daft Punk");
        assert_eq!(artist.radio_playlist_id.as_deref(), Some("RDEM_dp"));
        assert_eq!(artist.shelves.len(), 1);
        assert_eq!(artist.shelves[0].title, "Albums");
        assert_eq!(artist.shelves[0].cards[0].id, "MPREb_hw");
    }
}
