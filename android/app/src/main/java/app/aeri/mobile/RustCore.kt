package app.aeri.mobile

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class ArtistRef(
    val name: String,
    val id: String? = null
)

data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val durationSec: Int? = null,
    val thumbUrl: String = "",
    val isLocal: Boolean = false,
    val localUri: String? = null,
    val artists: List<ArtistRef> = emptyList(),
    val albumId: String? = null
)

/** Another page that a shelf or mood tile leads to. */
data class BrowseTarget(
    val id: String,
    val params: String? = null
)

data class Card(
    val id: String,
    val title: String,
    val subtitle: String,
    val kind: String,
    val thumbUrl: String,
    val params: String? = null,
    val color: Long? = null
)

data class Shelf(
    val title: String,
    val tracks: List<Track>,
    val cards: List<Card>,
    val rows: Boolean = false,
    val more: BrowseTarget? = null
)

data class Chip(
    val title: String,
    val params: String
)

data class HomeData(
    val chips: List<Chip>,
    val shelves: List<Shelf>
)

data class BrowseData(
    val title: String,
    val subtitle: String,
    val thumbUrl: String,
    val tracks: List<Track>,
    val shelves: List<Shelf> = emptyList(),
    val radioPlaylistId: String? = null,
    val meta: String = "",
    val detail: String = "",
    val description: String = "",
    val artists: List<ArtistRef> = emptyList(),
    val tracksMore: BrowseTarget? = null
)

data class ChartsData(
    val countries: List<String>,
    val selected: String?,
    val shelves: List<Shelf>
)

data class StreamInfo(
    val url: String,
    val mimeType: String,
    val itag: Int,
    val bitrate: Long?,
    val durationMs: Long,
    val loudnessDb: Float? = null,
    val isHls: Boolean,
    val userAgent: String,
    /** Number of the visitor session the address was issued to. */
    val session: Long = 0L
)

data class LyricWord(
    val timeMs: Long,
    val text: String
)

data class LyricLine(
    val timeMs: Long,
    val text: String,
    /** Present only when the source gave real word times. */
    val words: List<LyricWord> = emptyList()
)

data class LyricsData(
    val synced: Boolean,
    val source: String,
    val lines: List<LyricLine>
)

/** Text that may be missing. Android's optString turns a JSON null into the word "null". */
internal fun JSONObject.textOrNull(key: String): String? =
    if (isNull(key)) null else optString(key, "").ifEmpty { null }

internal object RustJsonParser {
    fun unwrap(raw: String): JSONObject {
        val root = JSONObject(raw)
        if (!root.optBoolean("ok", false)) {
            throw RuntimeException(root.optString("error", "Unknown Rust error"))
        }
        return root
    }

    fun parseStreamInfo(d: JSONObject): StreamInfo = StreamInfo(
        url = d.getString("url"),
        mimeType = d.optString("mime_type", "audio/mp4"),
        itag = d.optInt("itag", 140),
        bitrate = if (d.isNull("bitrate")) null else d.optLong("bitrate"),
        durationMs = d.optLong("duration_ms", 0L),
        loudnessDb = if (d.isNull("loudness_db")) null else d.optDouble("loudness_db").toFloat(),
        isHls = d.optBoolean("is_hls", false),
        userAgent = d.optString("user_agent", ""),
        session = d.optLong("session", 0L)
    )

    inline fun <T> JSONArray?.mapObjects(transform: (JSONObject) -> T): List<T> {
        val source = this ?: return emptyList()
        return List(source.length()) { transform(source.getJSONObject(it)) }
    }

    fun parseArtists(array: JSONArray?): List<ArtistRef> =
        array.mapObjects { ArtistRef(it.getString("name"), it.textOrNull("id")) }

    fun parseTarget(obj: JSONObject?): BrowseTarget? =
        obj?.let { BrowseTarget(it.getString("id"), it.textOrNull("params")) }

    fun parseTrack(obj: JSONObject): Track = Track(
        id = obj.getString("id"),
        title = obj.getString("title"),
        artist = obj.optString("artist", ""),
        album = obj.textOrNull("album"),
        durationSec = if (obj.isNull("duration_sec")) null else obj.optInt("duration_sec"),
        thumbUrl = obj.optString("thumb_url", ""),
        artists = parseArtists(obj.optJSONArray("artists")),
        albumId = obj.textOrNull("album_id")
    )

    fun parseCard(obj: JSONObject): Card = Card(
        id = obj.getString("id"),
        title = obj.getString("title"),
        subtitle = obj.optString("subtitle", ""),
        kind = obj.optString("kind", "playlist"),
        thumbUrl = obj.optString("thumb_url", ""),
        params = obj.textOrNull("params"),
        color = if (obj.isNull("color")) null else obj.optLong("color")
    )

    fun parseShelf(obj: JSONObject): Shelf = Shelf(
        title = obj.optString("title", ""),
        tracks = obj.optJSONArray("tracks").mapObjects(::parseTrack),
        cards = obj.optJSONArray("cards").mapObjects(::parseCard),
        rows = obj.optBoolean("rows", false),
        more = parseTarget(obj.optJSONObject("more"))
    )

    fun parseHome(data: JSONObject): HomeData = HomeData(
        chips = data.optJSONArray("chips").mapObjects { Chip(it.getString("title"), it.getString("params")) },
        shelves = data.optJSONArray("shelves").mapObjects(::parseShelf)
    )

    fun parseBrowse(data: JSONObject): BrowseData = BrowseData(
        title = data.optString("title", ""),
        subtitle = data.optString("subtitle", ""),
        thumbUrl = data.optString("thumb_url", ""),
        tracks = data.optJSONArray("tracks").mapObjects(::parseTrack),
        shelves = data.optJSONArray("shelves").mapObjects(::parseShelf),
        radioPlaylistId = data.textOrNull("radio_playlist_id"),
        meta = data.optString("meta", ""),
        detail = data.optString("detail", ""),
        description = data.optString("description", ""),
        artists = parseArtists(data.optJSONArray("artists")),
        tracksMore = parseTarget(data.optJSONObject("tracks_more"))
    )

    fun parseCharts(data: JSONObject): ChartsData {
        val codes = data.optJSONArray("countries")
        return ChartsData(
            countries = List(codes?.length() ?: 0) { codes!!.getString(it) },
            selected = data.textOrNull("selected"),
            shelves = data.optJSONArray("shelves").mapObjects(::parseShelf)
        )
    }
}

object RustCore {
    init {
        System.loadLibrary("aeri_core")
        nativeInit()
    }

    external fun nativeInit()
    external fun nativeSetCookie(cookie: String)
    external fun nativeHome(params: String): String
    external fun nativeExplore(): String
    external fun nativeSearch(query: String, filter: String): String
    external fun nativeSearchSuggestions(query: String): String
    external fun nativeBrowse(browseId: String, params: String): String
    external fun nativeCharts(country: String): String
    external fun nativeRelated(videoId: String): String
    external fun nativeSetRegion(region: String)
    external fun nativeRadio(videoId: String, playlistId: String): String
    external fun nativeStreamUrl(videoId: String): String
    external fun nativeStreamUrlWithQuality(videoId: String, quality: String): String
    external fun nativeRejectSession(session: Long)
    external fun nativeLyrics(title: String, artist: String, album: String, durationSec: Int): String

    private fun unwrap(raw: String): JSONObject = RustJsonParser.unwrap(raw)

    fun setRegion(country: String) {
        nativeSetRegion(country)
    }

    suspend fun home(params: String = ""): HomeData = withContext(Dispatchers.IO) {
        RustJsonParser.parseHome(unwrap(nativeHome(params)).getJSONObject("data"))
    }

    suspend fun explore(): HomeData = withContext(Dispatchers.IO) {
        RustJsonParser.parseHome(unwrap(nativeExplore()).getJSONObject("data"))
    }

    suspend fun charts(country: String = ""): ChartsData = withContext(Dispatchers.IO) {
        RustJsonParser.parseCharts(unwrap(nativeCharts(country)).getJSONObject("data"))
    }

    suspend fun related(videoId: String): List<Shelf> = withContext(Dispatchers.IO) {
        shelves(unwrap(nativeRelated(videoId)).getJSONArray("data"))
    }

    suspend fun searchSuggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val arr = unwrap(nativeSearchSuggestions(query)).getJSONArray("data")
        List(arr.length()) { arr.optString(it, "") }.filter { it.isNotBlank() }
    }

    suspend fun search(query: String, filter: String = ""): List<Shelf> = withContext(Dispatchers.IO) {
        shelves(unwrap(nativeSearch(query, filter)).getJSONArray("data"))
    }

    suspend fun browse(browseId: String, params: String? = null): BrowseData = withContext(Dispatchers.IO) {
        RustJsonParser.parseBrowse(unwrap(nativeBrowse(browseId, params.orEmpty())).getJSONObject("data"))
    }

    suspend fun radio(videoId: String, playlistId: String = ""): List<Track> = withContext(Dispatchers.IO) {
        val arr = unwrap(nativeRadio(videoId, playlistId)).getJSONArray("data")
        List(arr.length()) { RustJsonParser.parseTrack(arr.getJSONObject(it)) }
    }

    private fun shelves(arr: JSONArray): List<Shelf> =
        List(arr.length()) { RustJsonParser.parseShelf(arr.getJSONObject(it)) }

    private val streams = StreamSource(
        resolve = { videoId, quality ->
            val raw = if (quality == "auto") nativeStreamUrl(videoId) else nativeStreamUrlWithQuality(videoId, quality)
            parseStreamInfo(unwrap(raw).getJSONObject("data"))
        },
        rejectSession = ::nativeRejectSession
    )

    fun invalidateStreamCache(videoId: String) = streams.forget(videoId)

    /** Call when YouTube answered a stream request with 403. */
    fun onStreamRefused(url: String?, playingId: String) = streams.refused(url, playingId)

    /** The most recently resolved stream of a track, whatever its quality. */
    fun getCachedStream(videoId: String): StreamInfo? = streams.latest(videoId)

    internal fun parseStreamInfo(d: JSONObject): StreamInfo = RustJsonParser.parseStreamInfo(d)

    @Volatile
    var preferredQuality: String = "auto"

    fun streamUrlBlocking(videoId: String, quality: String = preferredQuality): StreamInfo =
        streams.get(videoId, quality)

    suspend fun streamUrl(videoId: String): StreamInfo = withContext(Dispatchers.IO) {
        streamUrlBlocking(videoId)
    }

    /** The picture of a music video. Fails when the song has none. */
    fun videoStreamBlocking(videoId: String): StreamInfo =
        streams.get(videoId, if (preferredQuality == "low") "${StreamSource.VIDEO}-low" else StreamSource.VIDEO)

    suspend fun lyrics(track: Track): LyricsData = withContext(Dispatchers.IO) {
        val d = unwrap(
            nativeLyrics(
                track.title,
                track.artist,
                track.album ?: "",
                track.durationSec ?: 0
            )
        ).getJSONObject("data")
        val arr = d.optJSONArray("lines")
        val lines = buildList {
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val l = arr.getJSONObject(i)
                    add(LyricLine(l.optLong("time_ms", 0L), l.optString("text", "")))
                }
            }
        }
        LyricsData(
            synced = d.optBoolean("synced", false),
            source = d.optString("source", "LRCLib"),
            lines = lines
        )
    }
}
