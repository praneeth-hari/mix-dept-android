package app.aeri.mobile

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val durationSec: Int? = null,
    val thumbUrl: String = "",
    val isLocal: Boolean = false,
    val localUri: String? = null
)

data class Card(
    val id: String,
    val title: String,
    val subtitle: String,
    val kind: String,
    val thumbUrl: String
)

data class Shelf(
    val title: String,
    val tracks: List<Track>,
    val cards: List<Card>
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
    val radioPlaylistId: String? = null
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

data class LyricLine(
    val timeMs: Long,
    val text: String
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
    external fun nativeBrowse(browseId: String): String
    external fun nativeRadio(videoId: String, playlistId: String): String
    external fun nativeStreamUrl(videoId: String): String
    external fun nativeStreamUrlWithQuality(videoId: String, quality: String): String
    external fun nativeRejectSession(session: Long)
    external fun nativeLyrics(title: String, artist: String, album: String, durationSec: Int): String

    private fun unwrap(raw: String): JSONObject = RustJsonParser.unwrap(raw)

    internal fun parseTrack(obj: JSONObject): Track = Track(
        id = obj.getString("id"),
        title = obj.getString("title"),
        artist = obj.optString("artist", ""),
        album = obj.textOrNull("album"),
        durationSec = if (obj.isNull("duration_sec")) null else obj.optInt("duration_sec"),
        thumbUrl = obj.optString("thumb_url", "")
    )

    private fun parseCard(obj: JSONObject): Card = Card(
        id = obj.getString("id"),
        title = obj.getString("title"),
        subtitle = obj.optString("subtitle", ""),
        kind = obj.optString("kind", "playlist"),
        thumbUrl = obj.optString("thumb_url", "")
    )

    private fun parseShelf(obj: JSONObject): Shelf {
        val tracksArr = obj.optJSONArray("tracks")
        val tracks = buildList {
            if (tracksArr != null) {
                for (i in 0 until tracksArr.length()) {
                    add(parseTrack(tracksArr.getJSONObject(i)))
                }
            }
        }
        val cardsArr = obj.optJSONArray("cards")
        val cards = buildList {
            if (cardsArr != null) {
                for (i in 0 until cardsArr.length()) {
                    add(parseCard(cardsArr.getJSONObject(i)))
                }
            }
        }
        return Shelf(
            title = obj.optString("title", ""),
            tracks = tracks,
            cards = cards
        )
    }

    suspend fun home(params: String = ""): HomeData = withContext(Dispatchers.IO) {
        val data = unwrap(nativeHome(params)).getJSONObject("data")
        val chipsArr = data.optJSONArray("chips")
        val chips = buildList {
            if (chipsArr != null) {
                for (i in 0 until chipsArr.length()) {
                    val c = chipsArr.getJSONObject(i)
                    add(Chip(c.getString("title"), c.getString("params")))
                }
            }
        }
        val shelvesArr = data.optJSONArray("shelves")
        val shelves = buildList {
            if (shelvesArr != null) {
                for (i in 0 until shelvesArr.length()) {
                    add(parseShelf(shelvesArr.getJSONObject(i)))
                }
            }
        }
        HomeData(chips, shelves)
    }

    suspend fun explore(): HomeData = withContext(Dispatchers.IO) {
        val data = unwrap(nativeExplore()).getJSONObject("data")
        val chipsArr = data.optJSONArray("chips")
        val chips = buildList {
            if (chipsArr != null) {
                for (i in 0 until chipsArr.length()) {
                    val c = chipsArr.getJSONObject(i)
                    add(Chip(c.getString("title"), c.getString("params")))
                }
            }
        }
        val shelvesArr = data.optJSONArray("shelves")
        val shelves = buildList {
            if (shelvesArr != null) {
                for (i in 0 until shelvesArr.length()) {
                    add(parseShelf(shelvesArr.getJSONObject(i)))
                }
            }
        }
        HomeData(chips, shelves)
    }

    suspend fun searchSuggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val arr = unwrap(nativeSearchSuggestions(query)).getJSONArray("data")
        buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i, "")
                if (s.isNotBlank()) add(s)
            }
        }
    }

    suspend fun search(query: String, filter: String = ""): List<Shelf> = withContext(Dispatchers.IO) {
        val arr = unwrap(nativeSearch(query, filter)).getJSONArray("data")
        buildList {
            for (i in 0 until arr.length()) {
                add(parseShelf(arr.getJSONObject(i)))
            }
        }
    }

    suspend fun browse(browseId: String): BrowseData = withContext(Dispatchers.IO) {
        parseBrowse(unwrap(nativeBrowse(browseId)).getJSONObject("data"))
    }

    internal fun parseBrowse(data: JSONObject): BrowseData {
        val arr = data.optJSONArray("tracks")
        val tracks = buildList {
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    add(parseTrack(arr.getJSONObject(i)))
                }
            }
        }
        val shelvesArr = data.optJSONArray("shelves")
        val shelves = buildList {
            if (shelvesArr != null) {
                for (i in 0 until shelvesArr.length()) {
                    add(parseShelf(shelvesArr.getJSONObject(i)))
                }
            }
        }
        return BrowseData(
            title = data.optString("title", ""),
            subtitle = data.optString("subtitle", ""),
            thumbUrl = data.optString("thumb_url", ""),
            tracks = tracks,
            shelves = shelves,
            radioPlaylistId = data.textOrNull("radio_playlist_id")
        )
    }

    suspend fun radio(videoId: String, playlistId: String = ""): List<Track> = withContext(Dispatchers.IO) {
        val arr = unwrap(nativeRadio(videoId, playlistId)).getJSONArray("data")
        buildList {
            for (i in 0 until arr.length()) {
                add(parseTrack(arr.getJSONObject(i)))
            }
        }
    }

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

    fun getCachedStream(videoId: String): StreamInfo? = streams.latest(videoId)

    internal fun parseStreamInfo(d: JSONObject): StreamInfo = RustJsonParser.parseStreamInfo(d)

    @Volatile
    var preferredQuality: String = "auto"

    fun streamUrlBlocking(videoId: String, quality: String = preferredQuality): StreamInfo =
        streams.get(videoId, quality)

    suspend fun streamUrl(videoId: String): StreamInfo = withContext(Dispatchers.IO) {
        streamUrlBlocking(videoId)
    }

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
