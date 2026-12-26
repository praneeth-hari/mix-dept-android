use serde::Serialize;
use serde_json::{json, Value};

use crate::ytmapi::YtmApi;

/// Extra home pages fetched after the first one; signed-out users only get two shelves up front.
const HOME_EXTRA_PAGES: usize = 2;
/// Playlist pages hold about 100 tracks each.
const PLAYLIST_EXTRA_PAGES: usize = 9;

#[derive(Debug, Clone, Serialize, PartialEq)]
pub struct ArtistRefDto {
    pub name: String,
    pub id: Option<String>,
}

#[derive(Debug, Clone, Serialize)]
pub struct TrackDto {
    pub id: String,
    pub title: String,
    pub artist: String,
    pub artists: Vec<ArtistRefDto>,
    pub album: Option<String>,
    pub album_id: Option<String>,
    pub duration_sec: Option<u32>,
    pub thumb_url: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct CardDto {
    pub id: String,
    pub title: String,
    pub subtitle: String,
    pub kind: String, // "album", "playlist", "artist", "mood"
    pub thumb_url: String,
    pub params: Option<String>,
    pub color: Option<u32>,
}

#[derive(Debug, Clone, Serialize)]
pub struct MoreDto {
    pub id: String,
    pub params: Option<String>,
}

#[derive(Debug, Clone, Default, Serialize)]
pub struct ShelfDto {
    pub title: String,
    pub tracks: Vec<TrackDto>,
    pub cards: Vec<CardDto>,
    /// True when the service lays the tracks out as compact rows instead of large cards.
    pub rows: bool,
    pub more: Option<MoreDto>,
}

impl ShelfDto {
    fn titled(title: impl Into<String>) -> Self {
        Self { title: title.into(), ..Self::default() }
    }

    fn is_empty(&self) -> bool {
        self.tracks.is_empty() && self.cards.is_empty()
    }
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

#[derive(Debug, Clone, Default, Serialize)]
pub struct BrowseDto {
    pub title: String,
    pub subtitle: String,
    /// "Album • 2013", "Playlist • 2026"
    pub meta: String,
    /// "13 songs • 1 hour, 14 minutes"
    pub detail: String,
    pub description: String,
    pub artists: Vec<ArtistRefDto>,
    pub thumb_url: String,
    pub tracks: Vec<TrackDto>,
    pub tracks_more: Option<MoreDto>,
    pub shelves: Vec<ShelfDto>,
    pub radio_playlist_id: Option<String>,
}

#[derive(Debug, Clone, Serialize)]
pub struct ChartsDto {
    pub countries: Vec<String>,
    pub selected: Option<String>,
    pub shelves: Vec<ShelfDto>,
}

fn arr(v: &Value) -> &[Value] {
    v.as_array().map(Vec::as_slice).unwrap_or_default()
}

fn runs_text(v: &Value) -> String {
    v["runs"]
        .as_array()
        .map(|a| a.iter().filter_map(|r| r["text"].as_str()).collect::<String>())
        .or_else(|| v["simpleText"].as_str().map(str::to_owned))
        .unwrap_or_default()
}

fn best_thumb(v: &Value) -> String {
    arr(&v["thumbnails"])
        .last()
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

fn card_kind(browse_id: &str) -> &'static str {
    if browse_id.starts_with("UC") {
        "artist"
    } else if browse_id.starts_with("MPREb_") {
        "album"
    } else {
        "playlist"
    }
}

/// Podcasts and episodes are not music and cannot be opened as a track list here.
fn is_unsupported_browse(browse_id: &str) -> bool {
    browse_id.starts_with("MPSP") || browse_id.starts_with("MPED") || browse_id == "FEmusic_non_music_audio"
}

fn browse_target(endpoint: &Value) -> Option<MoreDto> {
    let b = &endpoint["browseEndpoint"];
    let id = b["browseId"].as_str()?;
    (!is_unsupported_browse(id)).then(|| MoreDto {
        id: id.to_owned(),
        params: b["params"].as_str().map(str::to_owned),
    })
}

#[derive(Default)]
struct Byline {
    kind: Option<String>,
    artists: Vec<ArtistRefDto>,
    album: Option<String>,
    album_id: Option<String>,
    duration_sec: Option<u32>,
}

impl Byline {
    fn artist_text(&self) -> String {
        self.artists.iter().map(|a| a.name.as_str()).collect::<Vec<_>>().join(", ")
    }
}

fn is_statistic(text: &str) -> bool {
    [" plays", " play", " views", " view", " subscribers", " monthly audience", " songs", " song"]
        .iter()
        .any(|s| text.ends_with(s) && text.starts_with(|c: char| c.is_ascii_digit()))
}

/// Splits a "Song • Artist & Artist • Album • 3:45 • 12M plays" line into its parts.
fn parse_byline(runs: &[Value]) -> Byline {
    let mut out = Byline::default();
    for (i, r) in runs.iter().enumerate() {
        let txt = r["text"].as_str().unwrap_or_default().trim();
        if txt.is_empty() || matches!(txt, "•" | "·" | "," | "&") {
            continue;
        }
        let browse_id = r["navigationEndpoint"]["browseEndpoint"]["browseId"].as_str();
        if browse_id.is_none() {
            if i == 0
                && matches!(
                    txt,
                    "Song" | "Video" | "Single" | "EP" | "Album" | "Artist" | "Playlist" | "Podcast" | "Episode" | "Profile"
                )
            {
                out.kind = Some(txt.to_owned());
                continue;
            }
            if let Some(d) = parse_duration_sec(txt) {
                out.duration_sec = Some(d);
                continue;
            }
            if is_statistic(txt) {
                continue;
            }
        }
        match browse_id {
            Some(id) if id.starts_with("MPREb_") || id.starts_with("OLAK5uy_") => {
                out.album = Some(txt.to_owned());
                out.album_id = Some(id.to_owned());
            }
            _ => out.artists.push(ArtistRefDto {
                name: txt.to_owned(),
                id: browse_id.filter(|id| id.starts_with("UC")).map(str::to_owned),
            }),
        }
    }
    out
}

fn flex_text(row: &Value, index: usize) -> &Value {
    &row["flexColumns"][index]["musicResponsiveListItemFlexColumnRenderer"]["text"]
}

fn parse_list_item(item: &Value) -> Option<TrackDto> {
    let row = &item["musicResponsiveListItemRenderer"];
    let video_id = row["playlistItemData"]["videoId"].as_str().or_else(|| {
        row["overlay"]["musicItemThumbnailOverlayRenderer"]["content"]["musicPlayButtonRenderer"]
            ["playNavigationEndpoint"]["watchEndpoint"]["videoId"]
            .as_str()
    })?;

    let title = runs_text(flex_text(row, 0));
    if title.is_empty() {
        return None;
    }

    let mut byline = parse_byline(arr(&flex_text(row, 1)["runs"]));
    if matches!(byline.kind.as_deref(), Some("Episode" | "Podcast")) {
        return None;
    }
    // Playlists put the album in a third column and the duration in a fixed column.
    for i in 2..arr(&row["flexColumns"]).len() {
        let extra = parse_byline(arr(&flex_text(row, i)["runs"]));
        if byline.album.is_none() {
            byline.album = extra.album;
            byline.album_id = extra.album_id;
        }
    }
    if byline.duration_sec.is_none() {
        byline.duration_sec = arr(&row["fixedColumns"]).iter().find_map(|c| {
            parse_duration_sec(&runs_text(&c["musicResponsiveListItemFixedColumnRenderer"]["text"]))
        });
    }

    Some(TrackDto {
        id: video_id.to_owned(),
        title,
        artist: byline.artist_text(),
        artists: byline.artists,
        album: byline.album,
        album_id: byline.album_id,
        duration_sec: byline.duration_sec,
        thumb_url: best_thumb(&row["thumbnail"]["musicThumbnailRenderer"]["thumbnail"]),
    })
}

/// Artist, album and playlist rows carry a browse target instead of a video.
fn parse_list_card(item: &Value) -> Option<CardDto> {
    let row = &item["musicResponsiveListItemRenderer"];
    let target = browse_target(&row["navigationEndpoint"])?;
    Some(CardDto {
        kind: card_kind(&target.id).to_owned(),
        title: runs_text(flex_text(row, 0)),
        subtitle: runs_text(flex_text(row, 1)),
        thumb_url: best_thumb(&row["thumbnail"]["musicThumbnailRenderer"]["thumbnail"]),
        id: target.id,
        params: target.params,
        color: None,
    })
}

enum Entry {
    Track(TrackDto),
    Card(CardDto),
}

fn parse_two_row(item: &Value) -> Option<Entry> {
    let r = &item["musicTwoRowItemRenderer"];
    let title = runs_text(&r["title"]);
    let thumb_url = best_thumb(&r["thumbnailRenderer"]["musicThumbnailRenderer"]["thumbnail"]);

    if let Some(video_id) = r["navigationEndpoint"]["watchEndpoint"]["videoId"].as_str() {
        let byline = parse_byline(arr(&r["subtitle"]["runs"]));
        return Some(Entry::Track(TrackDto {
            id: video_id.to_owned(),
            title,
            artist: byline.artist_text(),
            artists: byline.artists,
            album: byline.album,
            album_id: byline.album_id,
            duration_sec: byline.duration_sec,
            thumb_url,
        }));
    }

    let target = browse_target(&r["navigationEndpoint"])?;
    Some(Entry::Card(CardDto {
        kind: card_kind(&target.id).to_owned(),
        title,
        subtitle: runs_text(&r["subtitle"]),
        thumb_url,
        id: target.id,
        params: target.params,
        color: None,
    }))
}

fn parse_mood_button(item: &Value) -> Option<CardDto> {
    let r = &item["musicNavigationButtonRenderer"];
    // Buttons without a stripe colour are page shortcuts, which the app has its own tabs for.
    let color = r["solid"]["leftStripeColor"].as_u64()? as u32;
    let target = browse_target(&r["clickCommand"])?;
    Some(CardDto {
        id: target.id,
        title: runs_text(&r["buttonText"]),
        subtitle: String::new(),
        kind: "mood".to_owned(),
        thumb_url: String::new(),
        params: target.params,
        color: Some(color),
    })
}

fn push_items(shelf: &mut ShelfDto, items: &[Value]) {
    for it in items {
        if !it["musicResponsiveListItemRenderer"].is_null() {
            if let Some(t) = parse_list_item(it) {
                shelf.rows = true;
                shelf.tracks.push(t);
            } else if let Some(c) = parse_list_card(it) {
                shelf.cards.push(c);
            }
        } else if !it["musicTwoRowItemRenderer"].is_null() {
            match parse_two_row(it) {
                Some(Entry::Track(t)) => shelf.tracks.push(t),
                Some(Entry::Card(c)) => shelf.cards.push(c),
                None => {}
            }
        } else if let Some(c) = parse_mood_button(it) {
            shelf.cards.push(c);
        }
    }
}

/// Turns carousel and grid sections into shelves; anything else is ignored.
fn parse_shelves(sections: &[Value]) -> Vec<ShelfDto> {
    let mut out = Vec::new();
    for sec in sections {
        let carousel = &sec["musicCarouselShelfRenderer"];
        let grid = &sec["gridRenderer"];
        let shelf = if !carousel.is_null() {
            let header = &carousel["header"]["musicCarouselShelfBasicHeaderRenderer"];
            let mut s = ShelfDto::titled(runs_text(&header["title"]));
            s.more = browse_target(&header["moreContentButton"]["buttonRenderer"]["navigationEndpoint"]);
            push_items(&mut s, arr(&carousel["contents"]));
            s
        } else if !grid.is_null() {
            let mut s = ShelfDto::titled(runs_text(&grid["header"]["gridHeaderRenderer"]["title"]));
            push_items(&mut s, arr(&grid["items"]));
            s
        } else {
            continue;
        };
        if !shelf.is_empty() {
            out.push(shelf);
        }
    }
    out
}

fn single_column_list(resp: &Value) -> &Value {
    &resp["contents"]["singleColumnBrowseResultsRenderer"]["tabs"][0]["tabRenderer"]["content"]["sectionListRenderer"]
}

fn next_page_token(list: &Value) -> Option<String> {
    list["continuations"][0]["nextContinuationData"]["continuation"]
        .as_str()
        .map(str::to_owned)
}

pub async fn home(api: &YtmApi, http: &reqwest::Client, params: Option<&str>) -> anyhow::Result<HomeDto> {
    let mut body = json!({ "browseId": "FEmusic_home" });
    if let Some(p) = params.filter(|s| !s.is_empty()) {
        body["params"] = json!(p);
    }
    let resp = api.call(http, "browse", body).await?;
    let mut home = parse_home_response(&resp);

    let mut token = next_page_token(single_column_list(&resp));
    for _ in 0..HOME_EXTRA_PAGES {
        let Some(t) = token.take() else { break };
        // Later pages are a bonus: keep what already loaded if one fails.
        let Ok(page) = api.call_continuation(http, "browse", &t).await else { break };
        let list = &page["continuationContents"]["sectionListContinuation"];
        home.shelves.extend(parse_shelves(arr(&list["contents"])));
        token = next_page_token(list);
    }
    Ok(home)
}

pub(crate) fn parse_home_response(resp: &Value) -> HomeDto {
    let list = single_column_list(resp);
    let chips = arr(&list["header"]["chipCloudRenderer"]["chips"])
        .iter()
        .filter_map(|c| {
            let r = &c["chipCloudChipRenderer"];
            let title = runs_text(&r["text"]);
            let params = r["navigationEndpoint"]["browseEndpoint"]["params"].as_str().unwrap_or_default();
            (!title.is_empty() && !params.is_empty() && title != "Podcasts").then(|| ChipDto {
                title,
                params: params.to_owned(),
            })
        })
        .collect();
    HomeDto { chips, shelves: parse_shelves(arr(&list["contents"])) }
}

pub async fn search(api: &YtmApi, http: &reqwest::Client, query: &str, filter: &str) -> anyhow::Result<Vec<ShelfDto>> {
    let mut body = json!({ "query": query });
    let params = match filter {
        "songs" => Some("EgWKAQIIAWoMEAMQBBAJEAoQBRAV"),
        "videos" => Some("EgWKAQIQAWoMEAMQBBAJEAoQBRAV"),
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

/// Unfiltered results arrive as one "top result" card plus loose single-item sections,
/// so loose items are regrouped by what they are. Filtered results are one titled shelf.
#[derive(Default)]
struct SearchBuckets {
    songs: Vec<TrackDto>,
    videos: Vec<TrackDto>,
    albums: Vec<CardDto>,
    artists: Vec<CardDto>,
    playlists: Vec<CardDto>,
}

impl SearchBuckets {
    fn add(&mut self, item: &Value) {
        if let Some(t) = parse_list_item(item) {
            let kind = runs_text(flex_text(&item["musicResponsiveListItemRenderer"], 1));
            let bucket = if kind.starts_with("Video") { &mut self.videos } else { &mut self.songs };
            if !bucket.iter().any(|x| x.id == t.id) {
                bucket.push(t);
            }
        } else if let Some(c) = parse_list_card(item) {
            if c.subtitle.starts_with("Profile") || c.subtitle.starts_with("Podcast") {
                return;
            }
            let bucket = match c.kind.as_str() {
                "album" => &mut self.albums,
                "artist" => &mut self.artists,
                _ => &mut self.playlists,
            };
            if !bucket.iter().any(|x| x.id == c.id) {
                bucket.push(c);
            }
        }
    }

    fn into_shelves(self) -> Vec<ShelfDto> {
        let tracks = |title: &str, tracks| ShelfDto { tracks, rows: true, ..ShelfDto::titled(title) };
        let cards = |title: &str, cards| ShelfDto { cards, ..ShelfDto::titled(title) };
        vec![
            tracks("Songs", self.songs),
            cards("Artists", self.artists),
            cards("Albums", self.albums),
            cards("Playlists", self.playlists),
            tracks("Videos", self.videos),
        ]
    }
}

fn parse_top_result(card: &Value) -> Option<ShelfDto> {
    let title = runs_text(&card["title"]);
    if title.is_empty() {
        return None;
    }
    let endpoint = &card["title"]["runs"][0]["navigationEndpoint"];
    let thumb_url = best_thumb(&card["thumbnail"]["musicThumbnailRenderer"]["thumbnail"]);
    let mut shelf = ShelfDto::titled("Top result");
    if let Some(video_id) = endpoint["watchEndpoint"]["videoId"].as_str() {
        let byline = parse_byline(arr(&card["subtitle"]["runs"]));
        shelf.tracks.push(TrackDto {
            id: video_id.to_owned(),
            title,
            artist: byline.artist_text(),
            artists: byline.artists,
            album: byline.album,
            album_id: byline.album_id,
            duration_sec: byline.duration_sec,
            thumb_url,
        });
    } else {
        let target = browse_target(endpoint)?;
        shelf.cards.push(CardDto {
            kind: card_kind(&target.id).to_owned(),
            title,
            subtitle: runs_text(&card["subtitle"]),
            thumb_url,
            id: target.id,
            params: target.params,
            color: None,
        });
    }
    Some(shelf)
}

pub(crate) fn parse_search_response(resp: &Value) -> Vec<ShelfDto> {
    let mut shelves = Vec::new();
    let mut loose = SearchBuckets::default();
    for tab in arr(&resp["contents"]["tabbedSearchResultsRenderer"]["tabs"]) {
        for sec in arr(&tab["tabRenderer"]["content"]["sectionListRenderer"]["contents"]) {
            let card = &sec["musicCardShelfRenderer"];
            let titled = &sec["musicShelfRenderer"];
            if !card.is_null() {
                shelves.extend(parse_top_result(card));
                arr(&card["contents"]).iter().for_each(|it| loose.add(it));
            } else if !titled.is_null() {
                let mut shelf = ShelfDto::titled(runs_text(&titled["title"]));
                push_items(&mut shelf, arr(&titled["contents"]));
                shelves.push(shelf);
            } else {
                arr(&sec["itemSectionRenderer"]["contents"]).iter().for_each(|it| loose.add(it));
            }
        }
    }
    shelves.extend(loose.into_shelves());
    shelves.retain(|s| !s.is_empty());
    shelves
}

pub async fn explore(api: &YtmApi, http: &reqwest::Client) -> anyhow::Result<HomeDto> {
    let resp = api.call(http, "browse", json!({ "browseId": "FEmusic_explore" })).await?;
    Ok(parse_home_response(&resp))
}

pub async fn charts(api: &YtmApi, http: &reqwest::Client, country: &str) -> anyhow::Result<ChartsDto> {
    let mut body = json!({ "browseId": "FEmusic_charts" });
    if !country.is_empty() {
        body["formData"] = json!({ "selectedValues": [country] });
    }
    let resp = api.call(http, "browse", body).await?;
    Ok(parse_charts_response(&resp))
}

pub(crate) fn parse_charts_response(resp: &Value) -> ChartsDto {
    let mut countries = Vec::new();
    let mut selected = None;
    for m in arr(&resp["frameworkUpdates"]["entityBatchUpdate"]["mutations"]) {
        let choice = &m["payload"]["musicFormBooleanChoice"];
        let Some(code) = choice["opaqueToken"].as_str() else { continue };
        if choice["selected"] == true {
            selected = Some(code.to_owned());
        }
        countries.push(code.to_owned());
    }
    ChartsDto { countries, selected, shelves: parse_shelves(arr(&single_column_list(resp)["contents"])) }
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
        .call(http, "music/get_search_suggestions", json!({ "input": query }))
        .await?;
    Ok(parse_search_suggestions(&resp))
}

pub(crate) fn parse_search_suggestions(resp: &Value) -> Vec<String> {
    let mut out = Vec::new();
    for sec in arr(&resp["contents"]) {
        for it in arr(&sec["searchSuggestionsSectionRenderer"]["contents"]) {
            let txt = runs_text(&it["searchSuggestionRenderer"]["suggestion"]);
            if !txt.is_empty() && !out.contains(&txt) {
                out.push(txt);
            }
        }
    }
    out
}

fn appended_items(page: &Value) -> &[Value] {
    arr(&page["onResponseReceivedActions"][0]["appendContinuationItemsAction"]["continuationItems"])
}

fn trailing_token(items: &[Value]) -> Option<String> {
    items.last()?["continuationItemRenderer"]["continuationEndpoint"]["continuationCommand"]["token"]
        .as_str()
        .map(str::to_owned)
}

pub async fn browse(
    api: &YtmApi,
    http: &reqwest::Client,
    browse_id: &str,
    params: Option<&str>,
) -> anyhow::Result<BrowseDto> {
    let mut body = json!({ "browseId": browse_id });
    if let Some(p) = params.filter(|s| !s.is_empty()) {
        body["params"] = json!(p);
    }
    let resp = api.call(http, "browse", body).await?;
    let mut out = parse_browse_response(&resp);

    let mut token = browse_sections(&resp)
        .iter()
        .find_map(|s| trailing_token(arr(&s["musicPlaylistShelfRenderer"]["contents"])));
    for _ in 0..PLAYLIST_EXTRA_PAGES {
        let Some(t) = token.take() else { break };
        let Ok(page) = api.call(http, "browse", json!({ "continuation": t })).await else { break };
        let items = appended_items(&page);
        out.tracks.extend(items.iter().filter_map(parse_list_item));
        token = trailing_token(items);
    }
    Ok(out)
}

fn browse_sections(resp: &Value) -> &[Value] {
    let two_column = &resp["contents"]["twoColumnBrowseResultsRenderer"]["secondaryContents"]["sectionListRenderer"]["contents"];
    if two_column.is_array() {
        return arr(two_column);
    }
    let bare = &resp["contents"]["sectionListRenderer"]["contents"];
    if bare.is_array() {
        return arr(bare);
    }
    arr(&single_column_list(resp)["contents"])
}

fn parse_browse_header(resp: &Value) -> BrowseDto {
    let current = {
        let h = &resp["contents"]["twoColumnBrowseResultsRenderer"]["tabs"][0]["tabRenderer"]["content"]
            ["sectionListRenderer"]["contents"][0];
        let editable = &h["musicEditablePlaylistDetailHeaderRenderer"]["header"]["musicResponsiveHeaderRenderer"];
        if editable.is_null() { &h["musicResponsiveHeaderRenderer"] } else { editable }
    };
    if !current.is_null() {
        let artists = parse_byline(arr(&current["straplineTextOne"]["runs"])).artists;
        let meta = runs_text(&current["subtitle"]);
        let owner = current["facepile"]["avatarStackViewModel"]["text"]["content"].as_str().unwrap_or_default();
        let by = runs_text(&current["straplineTextOne"]);
        let subtitle = [by.as_str(), owner, meta.as_str()]
            .into_iter()
            .find(|s| !s.is_empty())
            .unwrap_or_default()
            .to_owned();
        return BrowseDto {
            title: runs_text(&current["title"]),
            subtitle,
            meta,
            detail: runs_text(&current["secondSubtitle"]),
            description: runs_text(&current["description"]["musicDescriptionShelfRenderer"]["description"]),
            artists,
            thumb_url: best_thumb(&current["thumbnail"]["musicThumbnailRenderer"]["thumbnail"]),
            ..BrowseDto::default()
        };
    }

    let detail = &resp["header"]["musicDetailHeaderRenderer"];
    if !detail.is_null() {
        return BrowseDto {
            title: runs_text(&detail["title"]),
            subtitle: runs_text(&detail["subtitle"]),
            description: runs_text(&detail["description"]),
            thumb_url: best_thumb(&detail["thumbnail"]["croppedSquareThumbnailRenderer"]["thumbnail"]),
            ..BrowseDto::default()
        };
    }

    let header = ["musicImmersiveHeaderRenderer", "musicVisualHeaderRenderer", "musicHeaderRenderer"]
        .into_iter()
        .map(|k| &resp["header"][k])
        .find(|v| !v.is_null())
        .unwrap_or(&Value::Null);
    let playlist_of = |button: &str| {
        let e = &header[button]["buttonRenderer"]["navigationEndpoint"];
        e["watchEndpoint"]["playlistId"]
            .as_str()
            .or_else(|| e["watchPlaylistEndpoint"]["playlistId"].as_str())
            .map(str::to_owned)
    };
    BrowseDto {
        title: runs_text(&header["title"]),
        subtitle: runs_text(&header["subscriptionButton"]["subscribeButtonRenderer"]["longSubscriberCountText"]),
        description: runs_text(&header["description"]),
        thumb_url: best_thumb(&header["thumbnail"]["musicThumbnailRenderer"]["thumbnail"]),
        radio_playlist_id: playlist_of("startRadioButton").or_else(|| playlist_of("playButton")),
        ..BrowseDto::default()
    }
}

pub(crate) fn parse_browse_response(resp: &Value) -> BrowseDto {
    let mut out = parse_browse_header(resp);
    let sections = browse_sections(resp);
    let album_id = resp["microformat"]["microformatDataRenderer"]["urlCanonical"]
        .as_str()
        .filter(|_| out.meta.starts_with("Album") || out.meta.starts_with("Single") || out.meta.starts_with("EP"));

    for sec in sections {
        let shelf = ["musicShelfRenderer", "musicPlaylistShelfRenderer"]
            .into_iter()
            .map(|k| &sec[k])
            .find(|v| !v.is_null())
            .unwrap_or(&Value::Null);
        for mut t in arr(&shelf["contents"]).iter().filter_map(parse_list_item) {
            if t.thumb_url.is_empty() {
                t.thumb_url = out.thumb_url.clone();
            }
            if t.artist.is_empty() {
                t.artist = out.subtitle.clone();
                t.artists = out.artists.clone();
            }
            if album_id.is_some() && t.album.is_none() {
                t.album = Some(out.title.clone());
            }
            out.tracks.push(t);
        }
        if out.tracks_more.is_none() {
            out.tracks_more = browse_target(&shelf["bottomEndpoint"]);
        }
    }
    out.shelves = parse_shelves(sections);
    out
}

/// "You might also like", similar artists and playlists for one track.
pub async fn related(api: &YtmApi, http: &reqwest::Client, video_id: &str) -> anyhow::Result<Vec<ShelfDto>> {
    let resp = api
        .call(http, "next", json!({ "videoId": video_id, "isAudioOnly": true }))
        .await?;
    let Some(id) = related_browse_id(&resp) else { return Ok(Vec::new()) };
    let page = api.call(http, "browse", json!({ "browseId": id })).await?;
    Ok(parse_shelves(browse_sections(&page)))
}

fn watch_tabs(resp: &Value) -> &[Value] {
    arr(&resp["contents"]["singleColumnMusicWatchNextResultsRenderer"]["tabbedRenderer"]
        ["watchNextTabbedResultsRenderer"]["tabs"])
}

pub(crate) fn related_browse_id(resp: &Value) -> Option<String> {
    watch_tabs(resp)
        .iter()
        .filter_map(|t| t["tabRenderer"]["endpoint"]["browseEndpoint"]["browseId"].as_str())
        .find(|id| id.starts_with("MPTR"))
        .map(str::to_owned)
}

pub async fn radio(
    api: &YtmApi,
    http: &reqwest::Client,
    video_id: &str,
    playlist_id: Option<&str>,
) -> anyhow::Result<Vec<TrackDto>> {
    let mut body = json!({ "isAudioOnly": true });
    if !video_id.is_empty() {
        body["videoId"] = json!(video_id);
    }
    body["playlistId"] = match playlist_id.filter(|s| !s.is_empty()) {
        Some(pid) => json!(pid),
        None => json!(format!("RDAMVM{video_id}")),
    };

    let resp = api.call(http, "next", body).await?;
    Ok(parse_radio_response(&resp))
}

pub(crate) fn parse_radio_response(resp: &Value) -> Vec<TrackDto> {
    let Some(tab) = watch_tabs(resp).first() else { return Vec::new() };
    let panel = &tab["tabRenderer"]["content"]["musicQueueRenderer"]["content"]["playlistPanelRenderer"];
    arr(&panel["contents"])
        .iter()
        .filter_map(|item| {
            let direct = &item["playlistPanelVideoRenderer"];
            // Songs that also have a video version are wrapped one level deeper.
            let r = if direct.is_null() {
                &item["playlistPanelVideoWrapperRenderer"]["primaryRenderer"]["playlistPanelVideoRenderer"]
            } else {
                direct
            };
            let id = r["videoId"].as_str()?;
            let long = parse_byline(arr(&r["longBylineText"]["runs"]));
            let short = parse_byline(arr(&r["shortBylineText"]["runs"]));
            let artists = if short.artists.is_empty() { long.artists } else {
                short
                    .artists
                    .into_iter()
                    .map(|a| {
                        let id = a.id.or_else(|| long.artists.iter().find(|l| l.name == a.name).and_then(|l| l.id.clone()));
                        ArtistRefDto { name: a.name, id }
                    })
                    .collect()
            };
            Some(TrackDto {
                id: id.to_owned(),
                title: runs_text(&r["title"]),
                artist: artists.iter().map(|a| a.name.as_str()).collect::<Vec<_>>().join(", "),
                artists,
                album: long.album,
                album_id: long.album_id,
                duration_sec: parse_duration_sec(&runs_text(&r["lengthText"])),
                thumb_url: best_thumb(&r["thumbnail"]),
            })
        })
        .collect()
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

        assert_eq!(shelves.len(), 2);
        assert_eq!(shelves[0].tracks[0].id, "vid1");
        assert_eq!(shelves[1].cards[0].kind, "artist");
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

    fn song_row(id: &str, title: &str, kind: &str) -> Value {
        json!({ "musicResponsiveListItemRenderer": {
            "playlistItemData": { "videoId": id },
            "flexColumns": [
                { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": title }] } } },
                { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [
                    { "text": kind }, { "text": " • " },
                    { "text": "Rahul", "navigationEndpoint": { "browseEndpoint": { "browseId": "UC1" } } },
                    { "text": " & " },
                    { "text": "Kaala", "navigationEndpoint": { "browseEndpoint": { "browseId": "UC2" } } }
                ] } } },
                { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "117M plays" }] } } }
            ]
        } })
    }

    fn browse_row(id: &str, title: &str, subtitle: &str) -> Value {
        json!({ "musicResponsiveListItemRenderer": {
            "navigationEndpoint": { "browseEndpoint": { "browseId": id } },
            "flexColumns": [
                { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": title }] } } },
                { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": subtitle }] } } }
            ]
        } })
    }

    #[test]
    fn unfiltered_search_groups_top_result_and_loose_sections() {
        // Shape served for "telugu" with no filter; it used to produce an empty list.
        let resp = json!({ "contents": { "tabbedSearchResultsRenderer": { "tabs": [{ "tabRenderer": { "content": {
            "sectionListRenderer": { "contents": [
                { "musicCardShelfRenderer": {
                    "title": { "runs": [{ "text": "00s Unwind: Telugu", "navigationEndpoint": { "browseEndpoint": { "browseId": "VLRD1" } } }] },
                    "subtitle": { "runs": [{ "text": "Playlist" }] },
                    "contents": [
                        { "messageRenderer": { "text": { "runs": [{ "text": "you may also be interested in" }] } } },
                        song_row("v1", "Naatu Naatu", "Song")
                    ]
                } },
                { "itemSectionRenderer": { "contents": [browse_row("VLRD2", "Tollywood Party", "Playlist • YouTube Music")] } },
                { "itemSectionRenderer": { "contents": [browse_row("UC9", "Anirudh", "Artist • 603M monthly audience")] } },
                { "itemSectionRenderer": { "contents": [browse_row("MPSP1", "A podcast", "Podcast")] } },
                { "itemSectionRenderer": { "contents": [song_row("v2", "A clip", "Video")] } },
                { "itemSectionRenderer": { "contents": [song_row("v1", "Naatu Naatu", "Song")] } }
            ] }
        } } }] } } });

        let shelves = parse_search_response(&resp);
        let titles: Vec<&str> = shelves.iter().map(|s| s.title.as_str()).collect();
        assert_eq!(titles, ["Top result", "Songs", "Artists", "Playlists", "Videos"]);
        assert_eq!(shelves[0].cards[0].id, "VLRD1");
        assert_eq!(shelves[1].tracks.len(), 1, "duplicates collapse");
        let song = &shelves[1].tracks[0];
        assert_eq!(song.artist, "Rahul, Kaala");
        assert_eq!(song.artists[1].id.as_deref(), Some("UC2"));
        assert_eq!(shelves[4].tracks[0].id, "v2");
    }

    #[test]
    fn parses_two_column_album_page() {
        let resp = json!({
            "contents": { "twoColumnBrowseResultsRenderer": {
                "tabs": [{ "tabRenderer": { "content": { "sectionListRenderer": { "contents": [{ "musicResponsiveHeaderRenderer": {
                    "title": { "runs": [{ "text": "Random Access Memories" }] },
                    "subtitle": { "runs": [{ "text": "Album" }, { "text": " • " }, { "text": "2013" }] },
                    "secondSubtitle": { "runs": [{ "text": "13 songs" }] },
                    "straplineTextOne": { "runs": [{ "text": "Daft Punk", "navigationEndpoint": { "browseEndpoint": { "browseId": "UCdp" } } }] },
                    "thumbnail": { "musicThumbnailRenderer": { "thumbnail": { "thumbnails": [{ "url": "https://img/ram.jpg" }] } } }
                } }] } } } }],
                "secondaryContents": { "sectionListRenderer": { "contents": [{ "musicShelfRenderer": { "contents": [{
                    "musicResponsiveListItemRenderer": {
                        "playlistItemData": { "videoId": "s1" },
                        "flexColumns": [
                            { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Give Life Back to Music" }] } } },
                            { "musicResponsiveListItemFlexColumnRenderer": { "text": {} } }
                        ],
                        "fixedColumns": [{ "musicResponsiveListItemFixedColumnRenderer": { "text": { "runs": [{ "text": "4:36" }] } } }]
                    }
                }] } }] } }
            } },
            "microformat": { "microformatDataRenderer": { "urlCanonical": "https://music.youtube.com/playlist?list=OLAK" } }
        });
        let album = parse_browse_response(&resp);
        assert_eq!(album.title, "Random Access Memories");
        assert_eq!(album.subtitle, "Daft Punk");
        assert_eq!(album.meta, "Album • 2013");
        assert_eq!(album.artists[0].id.as_deref(), Some("UCdp"));
        let t = &album.tracks[0];
        assert_eq!(t.duration_sec, Some(276));
        assert_eq!(t.artist, "Daft Punk");
        assert_eq!(t.album.as_deref(), Some("Random Access Memories"));
        assert_eq!(t.thumb_url, "https://img/ram.jpg");
    }

    #[test]
    fn parses_moods_charts_and_related_target() {
        let resp = json!({
            "contents": { "singleColumnBrowseResultsRenderer": { "tabs": [{ "tabRenderer": { "content": { "sectionListRenderer": { "contents": [
                { "gridRenderer": { "items": [{ "musicNavigationButtonRenderer": {
                    "buttonText": { "runs": [{ "text": "Charts" }] },
                    "clickCommand": { "browseEndpoint": { "browseId": "FEmusic_charts" } }
                } }] } },
                { "gridRenderer": {
                    "header": { "gridHeaderRenderer": { "title": { "runs": [{ "text": "Genres" }] } } },
                    "items": [{ "musicNavigationButtonRenderer": {
                        "buttonText": { "runs": [{ "text": "Telugu" }] },
                        "solid": { "leftStripeColor": 4288988671u32 },
                        "clickCommand": { "browseEndpoint": { "browseId": "FEmusic_moods_and_genres_category", "params": "abc" } }
                    } }]
                } }
            ] } } } }] } },
            "frameworkUpdates": { "entityBatchUpdate": { "mutations": [
                { "payload": { "musicForm": {} } },
                { "payload": { "musicFormBooleanChoice": { "opaqueToken": "IN", "selected": true } } },
                { "payload": { "musicFormBooleanChoice": { "opaqueToken": "GB", "selected": false } } }
            ] } }
        });
        let charts = parse_charts_response(&resp);
        assert_eq!(charts.countries, ["IN", "GB"]);
        assert_eq!(charts.selected.as_deref(), Some("IN"));
        assert_eq!(charts.shelves.len(), 1);
        let mood = &charts.shelves[0].cards[0];
        assert_eq!((mood.kind.as_str(), mood.params.as_deref()), ("mood", Some("abc")));

        let next = json!({ "contents": { "singleColumnMusicWatchNextResultsRenderer": { "tabbedRenderer": { "watchNextTabbedResultsRenderer": { "tabs": [
            { "tabRenderer": {} },
            { "tabRenderer": { "endpoint": { "browseEndpoint": { "browseId": "MPLYt_x" } } } },
            { "tabRenderer": { "endpoint": { "browseEndpoint": { "browseId": "MPTRt_x" } } } }
        ] } } } } });
        assert_eq!(related_browse_id(&next).as_deref(), Some("MPTRt_x"));
    }

    /// Checks the parsers against the live service: `cargo test live -- --ignored --nocapture`.
    #[tokio::test]
    #[ignore = "needs network"]
    async fn live_catalog_pages_parse() {
        let (api, http) = (YtmApi::new(), reqwest::Client::new());
        let show = |label: &str, shelves: &[ShelfDto]| {
            println!("== {label}");
            for s in shelves {
                println!("  {:<28} tracks {:>3} cards {:>3} rows {}", s.title, s.tracks.len(), s.cards.len(), s.rows);
            }
            assert!(!shelves.is_empty(), "{label} is empty");
        };
        for filter in ["", "songs", "videos", "albums", "artists", "playlists"] {
            show(&format!("telugu/{filter}"), &search(&api, &http, "telugu", filter).await.unwrap());
        }
        show("home", &home(&api, &http, None).await.unwrap().shelves);
        show("explore", &explore(&api, &http).await.unwrap().shelves);
        let gb = charts(&api, &http, "GB").await.unwrap();
        assert_eq!(gb.selected.as_deref(), Some("GB"));
        println!("countries {}", gb.countries.len());
        show("charts", &gb.shelves);
        show("related", &related(&api, &http, "dQw4w9WgXcQ").await.unwrap());
        assert!(radio(&api, &http, "dQw4w9WgXcQ", None).await.unwrap().len() > 5);
        for id in ["UC_kRDKYrUlrbtrSiyu5Tflg", "VLRDCLAK5uy_nsyb6h7VXFD5fgkL_-mNupF5kOE5BzeK4"] {
            let b = browse(&api, &http, id, None).await.unwrap();
            println!("== {} | {} | {} | {} | {} tracks, more {:?}, radio {:?}", b.title, b.subtitle, b.meta, b.detail, b.tracks.len(), b.tracks_more, b.radio_playlist_id);
            println!("   first {:?}", b.tracks.first());
            assert!(!b.title.is_empty() && !b.tracks.is_empty());
        }
    }
}
