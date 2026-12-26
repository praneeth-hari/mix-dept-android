package app.aeri.mobile.data

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Everything the listener made or collected in the app. Accounts and keys are never part of it. */
data class LibraryBackup(
    val createdAtMs: Long,
    val tracks: List<TrackEntity> = emptyList(),
    val favorites: List<FavoriteEntity> = emptyList(),
    val playlists: List<PlaylistBackup> = emptyList(),
    val history: List<ListeningHistoryEntity> = emptyList(),
    val preferences: List<TrackPreferenceEntity> = emptyList(),
    val albums: List<SavedAlbumEntity> = emptyList(),
    val artists: List<FollowedArtistEntity> = emptyList(),
    /** File name to text, for lyrics the listener added. */
    val lyrics: Map<String, String> = emptyMap(),
    /** Setting name to a Boolean, Int, Long, Float, String or Set of String. */
    val settings: Map<String, Any> = emptyMap()
)

/** [refs] carry no useful playlist id: the playlist gets a new one when it is restored. */
data class PlaylistBackup(val playlist: PlaylistEntity, val refs: List<PlaylistTrackCrossRef>)

class BackupException(message: String) : Exception(message)

/** Reads and writes the backup file, which is plain JSON so it stays readable without the app. */
object BackupCodec {
    const val VERSION = 1
    private const val APP = "MIX DEPT"
    private val LyricsName = Regex("[A-Za-z0-9_-]{1,120}\\.lrc")

    fun encode(b: LibraryBackup): String = JSONObject()
        .put("app", APP)
        .put("version", VERSION)
        .put("createdAt", b.createdAtMs)
        .put("tracks", b.tracks.array { t ->
            JSONObject().put("id", t.id).put("title", t.title).put("artist", t.artist).put("updatedAt", t.updatedAtMs)
                .putOpt("album", t.album).putOpt("durationSec", t.durationSec).putOpt("artistsJson", t.artistsJson).putOpt("albumId", t.albumId)
                .apply {
                    if (t.thumbUrl.isNotEmpty()) put("thumbUrl", t.thumbUrl)
                    if (t.isLocal) put("isLocal", true).putOpt("localUri", t.localUri)
                }
        })
        .put("liked", b.favorites.array { JSONObject().put("id", it.trackId).put("at", it.addedAtMs) })
        .put("playlists", b.playlists.array { p ->
            JSONObject().put("name", p.playlist.name).put("description", p.playlist.description).putOpt("art", p.playlist.customArtUri)
                .put("createdAt", p.playlist.createdAtMs).put("updatedAt", p.playlist.updatedAtMs)
                .put("tracks", p.refs.sortedBy { it.position }.array { JSONObject().put("id", it.trackId).put("at", it.addedAtMs) })
        })
        .put("history", b.history.array {
            JSONObject().put("id", it.trackId).put("at", it.playedAtMs).put("ms", it.durationPlayedMs).put("counted", it.counted).put("skipped", it.skipped)
        })
        .put("trackSettings", b.preferences.array {
            JSONObject().put("id", it.trackId).putOpt("speed", it.speed?.toDouble()).putOpt("gainDb", it.gainDb?.toDouble())
                .putOpt("eqPreset", it.eqPreset).putOpt("lyricsOffsetMs", it.lyricsOffsetMs).putOpt("resumeMs", it.resumePositionMs)
        })
        .put("albums", b.albums.array { JSONObject().put("id", it.id).put("title", it.title).put("artist", it.artist).put("thumbUrl", it.thumbUrl).put("at", it.savedAtMs) })
        .put("artists", b.artists.array { JSONObject().put("id", it.id).put("name", it.name).put("thumbUrl", it.thumbUrl).put("at", it.followedAtMs) })
        .put("lyrics", JSONObject(b.lyrics))
        .put("settings", b.settings.entries.toList().array { (name, value) ->
            JSONObject().put("name", name).apply {
                when (value) {
                    is Boolean -> put("type", "bool").put("value", value)
                    is Int -> put("type", "int").put("value", value)
                    is Long -> put("type", "long").put("value", value)
                    is Float -> put("type", "float").put("value", value.toDouble())
                    is Set<*> -> put("type", "set").put("value", JSONArray(value.toList()))
                    else -> put("type", "text").put("value", value.toString())
                }
            }
        })
        .toString()

    /** Throws [BackupException] with a message for the listener when [raw] is not a usable backup. */
    fun decode(raw: String): LibraryBackup {
        val root = try {
            JSONObject(raw)
        } catch (_: JSONException) {
            throw BackupException("That file isn't a MIX DEPT backup.")
        }
        if (root.optString("app") != APP || !root.has("version")) throw BackupException("That file isn't a MIX DEPT backup.")
        if (root.optInt("version") > VERSION) throw BackupException("This backup is from a newer MIX DEPT. Update the app first.")
        return try {
            read(root)
        } catch (_: JSONException) {
            throw BackupException("This backup is damaged and can't be restored.")
        }
    }

    private fun read(root: JSONObject): LibraryBackup {
        val tracks = root.list("tracks") { o ->
            TrackEntity(
                id = o.getString("id"), title = o.getString("title"), artist = o.optString("artist"),
                album = o.text("album"), durationSec = if (o.has("durationSec")) o.getInt("durationSec") else null,
                thumbUrl = o.optString("thumbUrl"), isLocal = o.optBoolean("isLocal"), localUri = o.text("localUri"),
                updatedAtMs = o.optLong("updatedAt"), artistsJson = o.text("artistsJson"), albumId = o.text("albumId")
            )
        }.filter { it.id.isNotBlank() }.distinctBy { it.id }
        // Everything else points at a song, and the database refuses a pointer to nothing.
        val known = tracks.mapTo(HashSet()) { it.id }
        return LibraryBackup(
            createdAtMs = root.optLong("createdAt"),
            tracks = tracks,
            favorites = root.list("liked") { FavoriteEntity(it.getString("id"), it.getLong("at")) }.filter { it.trackId in known },
            playlists = root.list("playlists") { o ->
                PlaylistBackup(
                    PlaylistEntity(
                        name = o.getString("name"), description = o.optString("description"), customArtUri = o.text("art"),
                        createdAtMs = o.getLong("createdAt"), updatedAtMs = o.getLong("updatedAt")
                    ),
                    o.list("tracks") { it.getString("id") to it.getLong("at") }.filter { it.first in known }.distinctBy { it.first }
                        .mapIndexed { i, (id, at) -> PlaylistTrackCrossRef(0, id, i, at) }
                )
            },
            history = root.list("history") {
                ListeningHistoryEntity(
                    trackId = it.getString("id"), playedAtMs = it.getLong("at"), durationPlayedMs = it.getLong("ms"),
                    counted = it.optBoolean("counted", true), skipped = it.optBoolean("skipped")
                )
            }.filter { it.trackId in known },
            preferences = root.list("trackSettings") { o ->
                TrackPreferenceEntity(
                    trackId = o.getString("id"),
                    speed = o.number("speed")?.toFloat()?.coerceIn(0.5f, 2f), gainDb = o.number("gainDb")?.toFloat()?.coerceIn(-12f, 12f),
                    eqPreset = o.number("eqPreset")?.toInt(), lyricsOffsetMs = o.number("lyricsOffsetMs")?.toLong(), resumePositionMs = o.number("resumeMs")?.toLong()
                )
            }.filter { it.trackId in known },
            albums = root.list("albums") { SavedAlbumEntity(it.getString("id"), it.getString("title"), it.optString("artist"), it.optString("thumbUrl"), it.getLong("at")) },
            artists = root.list("artists") { FollowedArtistEntity(it.getString("id"), it.getString("name"), it.optString("thumbUrl"), it.getLong("at")) },
            // The names become file names, so nothing but the app's own pattern may pass.
            lyrics = root.optJSONObject("lyrics")?.let { o -> o.keys().asSequence().filter(LyricsName::matches).associateWith { o.getString(it) } }.orEmpty(),
            settings = root.list("settings") { o ->
                o.getString("name") to when (o.getString("type")) {
                    "bool" -> o.getBoolean("value")
                    "int" -> o.getInt("value")
                    "long" -> o.getLong("value")
                    "float" -> o.getDouble("value").toFloat()
                    "set" -> o.getJSONArray("value").let { a -> (0 until a.length()).mapTo(LinkedHashSet()) { a.getString(it) } }
                    else -> o.getString("value")
                }
            }.toMap()
        )
    }

    private fun <T> List<T>.array(toJson: (T) -> JSONObject): JSONArray = JSONArray().also { a -> forEach { a.put(toJson(it)) } }

    private fun <T> JSONObject.list(key: String, read: (JSONObject) -> T): List<T> {
        val array = optJSONArray(key) ?: return emptyList()
        return (0 until array.length()).map { read(array.getJSONObject(it)) }
    }

    private fun JSONObject.text(key: String): String? = if (has(key) && !isNull(key)) getString(key) else null
    private fun JSONObject.number(key: String): Double? = if (has(key) && !isNull(key)) getDouble(key) else null
}
