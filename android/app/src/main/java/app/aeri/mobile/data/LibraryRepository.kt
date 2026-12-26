package app.aeri.mobile.data

import android.content.Context
import android.webkit.CookieManager
import app.aeri.mobile.Track
import app.aeri.mobile.textOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray

data class PlaylistSummary(
    val id: Long,
    val name: String,
    val description: String,
    val customArtUri: String?,
    val trackCount: Int,
    val coverThumb: String?,
    val updatedAtMs: Long
)

data class HistoryEntry(
    val track: Track,
    val playedAtMs: Long,
    val durationPlayedMs: Long
)

data class TrackFrequency(
    val track: Track,
    val playCount: Int,
    val totalMs: Long
)

data class SavedAlbum(
    val id: String,
    val title: String,
    val artist: String,
    val thumbUrl: String,
    val savedAtMs: Long
)

data class FollowedArtist(
    val id: String,
    val name: String,
    val thumbUrl: String,
    val followedAtMs: Long
)

internal fun TrackEntity.toTrack() = Track(
    id = id,
    title = title,
    artist = artist,
    // Versions up to 0.1.2 saved a missing album as the word "null".
    album = album.takeUnless { it == "null" },
    durationSec = durationSec,
    thumbUrl = thumbUrl,
    isLocal = isLocal,
    localUri = localUri
)

internal val Track.isUnnamed get() = title == SHARED_TRACK_TITLE && artist.isBlank()

/** A shared song's real details. YouTube's radio for a song lists the song itself too. */
internal fun Track.namedFrom(radio: List<Track>): Track =
    if (isUnnamed) radio.find { it.id == id && it.title.isNotBlank() } ?: this else this

class LibraryRepository(context: Context) {
    private val appContext = context.applicationContext
    private val dao = AeriDatabase.getInstance(appContext).libraryDao()
    private val cookieStore = SecureCookieStore(appContext)
    private val legacyPrefs = appContext.getSharedPreferences("aeri_prefs", Context.MODE_PRIVATE)

    val favorites: Flow<List<Track>> = dao.observeFavorites().map { list -> list.map { it.toTrack() } }

    val playlists: Flow<List<PlaylistSummary>> = dao.observePlaylists().map { list ->
        list.map { p ->
            PlaylistSummary(
                id = p.playlist.id,
                name = p.playlist.name,
                description = p.playlist.description,
                customArtUri = p.playlist.customArtUri,
                trackCount = p.trackCount,
                coverThumb = p.coverThumb,
                updatedAtMs = p.playlist.updatedAtMs
            )
        }
    }

    val recentlyPlayed: Flow<List<HistoryEntry>> = dao.observeRecentlyPlayed(50).map { list ->
        list.map { HistoryEntry(it.track.toTrack(), it.playedAtMs, it.durationPlayedMs) }
    }

    val historyTimeline: Flow<List<HistoryEntry>> = dao.observeHistoryTimeline(200).map { list ->
        list.map { HistoryEntry(it.track.toTrack(), it.playedAtMs, it.durationPlayedMs) }
    }

    val frequentlyPlayed: Flow<List<TrackFrequency>> = dao.observeFrequentlyPlayed(50).map { list ->
        list.map { TrackFrequency(it.track.toTrack(), it.playCount, it.totalMs) }
    }

    val searchHistory: Flow<List<String>> = dao.observeSearchHistory().map { list ->
        list.map { it.query }
    }

    val savedAlbums: Flow<List<SavedAlbum>> = dao.observeSavedAlbums().map { list ->
        list.map { SavedAlbum(it.id, it.title, it.artist, it.thumbUrl, it.savedAtMs) }
    }

    val followedArtists: Flow<List<FollowedArtist>> = dao.observeFollowedArtists().map { list ->
        list.map { FollowedArtist(it.id, it.name, it.thumbUrl, it.followedAtMs) }
    }

    fun observePlaylist(playlistId: Long): Flow<PlaylistEntity?> = dao.observePlaylist(playlistId)

    fun observePlaylistTracks(playlistId: Long): Flow<List<Track>> =
        dao.observePlaylistTracks(playlistId).map { list -> list.map { it.toTrack() } }

    suspend fun migrateLegacyFavoritesIfNeeded() = withContext(Dispatchers.IO) {
        val raw = legacyPrefs.getString("favorites_json", null) ?: return@withContext
        val parsed = try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        Track(
                            id = o.getString("id"),
                            title = o.getString("title"),
                            artist = o.optString("artist", ""),
                            album = o.textOrNull("album"),
                            durationSec = if (o.has("durationSec") && !o.isNull("durationSec")) {
                                o.optInt("durationSec")
                            } else {
                                null
                            },
                            thumbUrl = o.optString("thumbUrl", "")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }

        if (parsed.isNotEmpty()) {
            val now = System.currentTimeMillis()
            dao.upsertTracks(parsed.map { it.toEntity(now) })
            dao.insertFavorites(
                parsed.mapIndexed { index, track ->
                    FavoriteEntity(trackId = track.id, addedAtMs = now - index)
                }
            )
        }
        legacyPrefs.edit().remove("favorites_json").apply()
    }

    suspend fun findTrack(trackId: String): Track? = withContext(Dispatchers.IO) {
        dao.findTrack(trackId)?.toTrack()
    }

    suspend fun toggleFavorite(track: Track) = withContext(Dispatchers.IO) {
        dao.toggleFavorite(track.toEntity(System.currentTimeMillis()))
    }

    suspend fun bulkAddFavorites(tracks: List<Track>) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        dao.upsertTracks(tracks.map { it.toEntity(now) })
        dao.insertFavorites(tracks.mapIndexed { i, t -> FavoriteEntity(t.id, now - i) })
    }

    suspend fun bulkRemoveFavorites(trackIds: List<String>) = withContext(Dispatchers.IO) {
        trackIds.forEach { dao.deleteFavorite(it) }
    }

    // --- Playlists ---
    suspend fun createPlaylist(name: String, description: String = "", customArtUri: String? = null): Long =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            dao.insertPlaylist(
                PlaylistEntity(
                    name = name.trim(),
                    description = description.trim(),
                    customArtUri = customArtUri,
                    createdAtMs = now,
                    updatedAtMs = now
                )
            )
        }

    suspend fun updatePlaylist(playlistId: Long, name: String, description: String, customArtUri: String?) =
        withContext(Dispatchers.IO) {
            dao.updatePlaylistMeta(playlistId, name.trim(), description.trim(), customArtUri, System.currentTimeMillis())
        }

    suspend fun deletePlaylist(playlistId: Long) = withContext(Dispatchers.IO) {
        dao.deletePlaylist(playlistId)
    }

    suspend fun addTrackToPlaylist(playlistId: Long, track: Track) = withContext(Dispatchers.IO) {
        dao.addTrackToPlaylist(playlistId, track.toEntity(System.currentTimeMillis()))
    }

    suspend fun addTracksToPlaylist(playlistId: Long, tracks: List<Track>) = withContext(Dispatchers.IO) {
        dao.addTracksToPlaylist(playlistId, tracks.map { it.toEntity(System.currentTimeMillis()) })
    }

    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: String) = withContext(Dispatchers.IO) {
        dao.deletePlaylistTrack(playlistId, trackId)
    }

    suspend fun reorderPlaylist(playlistId: Long, orderedTrackIds: List<String>) = withContext(Dispatchers.IO) {
        dao.replacePlaylistOrder(playlistId, orderedTrackIds)
    }

    suspend fun duplicatePlaylist(playlistId: Long, newName: String): Long = withContext(Dispatchers.IO) {
        val tracks = dao.getPlaylistTracksOnce(playlistId)
        val newId = createPlaylist(newName)
        if (tracks.isNotEmpty()) {
            dao.addTracksToPlaylist(newId, tracks)
        }
        newId
    }

    suspend fun importPlaylist(raw: String): Long = withContext(Dispatchers.IO) {
        val (name, tracks) = PlaylistCodec.importM3u8OrJson(raw)
        val id = createPlaylist(name)
        if (tracks.isNotEmpty()) {
            addTracksToPlaylist(id, tracks)
        }
        id
    }

    // --- History & Analytics ---
    suspend fun recordPlay(track: Track, durationPlayedMs: Long) = withContext(Dispatchers.IO) {
        if (durationPlayedMs >= 5_000L) {
            dao.recordPlay(track.toEntity(System.currentTimeMillis()), durationPlayedMs)
        }
    }

    suspend fun getAllHistoryOnce(): List<ListeningHistoryEntity> = withContext(Dispatchers.IO) {
        dao.getAllHistoryOnce()
    }

    suspend fun getAllTracksOnce(): List<Track> = withContext(Dispatchers.IO) {
        dao.getAllTracksOnce().map { it.toTrack() }
    }

    suspend fun clearListeningHistory() = withContext(Dispatchers.IO) {
        dao.clearListeningHistory()
    }

    // --- Search History ---
    suspend fun recordSearch(query: String) = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isNotEmpty()) {
            dao.insertSearchQuery(SearchHistoryEntity(q, System.currentTimeMillis()))
        }
    }

    suspend fun deleteSearchQuery(query: String) = withContext(Dispatchers.IO) {
        dao.deleteSearchQuery(query)
    }

    suspend fun clearSearchHistory() = withContext(Dispatchers.IO) {
        dao.clearSearchHistory()
    }

    // --- Albums & Artists ---
    suspend fun toggleSaveAlbum(id: String, title: String, artist: String, thumbUrl: String, currentlySaved: Boolean) =
        withContext(Dispatchers.IO) {
            if (currentlySaved) dao.removeSavedAlbum(id)
            else dao.saveAlbum(SavedAlbumEntity(id, title, artist, thumbUrl))
        }

    suspend fun toggleFollowArtist(id: String, name: String, thumbUrl: String, currentlyFollowed: Boolean) =
        withContext(Dispatchers.IO) {
            if (currentlyFollowed) dao.unfollowArtist(id)
            else dao.followArtist(FollowedArtistEntity(id, name, thumbUrl))
        }

    // --- Queue Snapshot ---
    suspend fun saveQueueSnapshot(tracks: List<Track>, currentIndex: Int, positionMs: Long) =
        withContext(Dispatchers.IO) {
            dao.saveQueueSnapshot(tracks.map { it.toEntity(System.currentTimeMillis()) }, currentIndex, positionMs)
        }

    suspend fun updateCurrentQueuePosition(positionMs: Long) = withContext(Dispatchers.IO) {
        dao.updateCurrentQueuePosition(positionMs)
    }

    suspend fun restoreQueueSnapshot(): Triple<List<Track>, Int, Long>? = withContext(Dispatchers.IO) {
        val items = dao.getSavedQueue()
        if (items.isEmpty()) return@withContext null
        val tracks = items.map { it.track.toTrack() }
        val currentIdx = items.indexOfFirst { it.isCurrent }.coerceAtLeast(0)
        val posMs = items.getOrNull(currentIdx)?.lastPositionMs ?: 0L
        Triple(tracks, currentIdx, posMs)
    }

    // --- Session Cookies ---
    fun getSessionCookie(): String? = cookieStore.getCookie()

    fun saveSessionCookie(cookie: String) {
        cookieStore.saveCookie(cookie)
    }

    fun clearSessionCookie() {
        cookieStore.clear()
        try {
            CookieManager.getInstance().apply {
                removeAllCookies(null)
                flush()
            }
        } catch (_: Exception) {
        }
    }

    private fun Track.toEntity(now: Long) = TrackEntity(
        id = id,
        title = title,
        artist = artist,
        album = album,
        durationSec = durationSec,
        thumbUrl = thumbUrl,
        isLocal = isLocal,
        localUri = localUri,
        updatedAtMs = now
    )
}
