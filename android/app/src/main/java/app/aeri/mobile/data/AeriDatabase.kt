package app.aeri.mobile.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/** A shared link carries only the song's ID, so an unknown song gets this name until its real one is saved. */
const val SHARED_TRACK_TITLE = "Shared Track"

@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    @ColumnInfo(name = "duration_sec") val durationSec: Int? = null,
    @ColumnInfo(name = "thumb_url") val thumbUrl: String = "",
    @ColumnInfo(name = "is_local", defaultValue = "0") val isLocal: Boolean = false,
    @ColumnInfo(name = "local_uri") val localUri: String? = null,
    @ColumnInfo(name = "updated_at_ms") val updatedAtMs: Long = System.currentTimeMillis(),
    /** JSON list of {name, id}, so artist names stay tappable for saved tracks. */
    @ColumnInfo(name = "artists_json") val artistsJson: String? = null,
    @ColumnInfo(name = "album_id") val albumId: String? = null
) {
    /**
     * Keeps details already known when a newer copy of the track arrives without them. An unnamed
     * shared track adds nothing to a known one.
     */
    fun filledFrom(old: TrackEntity?): TrackEntity = when {
        old == null -> this
        title == SHARED_TRACK_TITLE && artist.isBlank() -> old
        else -> copy(
            artist = artist.ifBlank { old.artist },
            // Versions up to 0.1.2 saved a missing album as the word "null".
            album = album ?: old.album.takeUnless { it == "null" },
            durationSec = durationSec ?: old.durationSec,
            thumbUrl = thumbUrl.ifBlank { old.thumbUrl },
            localUri = localUri ?: old.localUri,
            artistsJson = artistsJson ?: old.artistsJson,
            albumId = albumId ?: old.albumId
        )
    }
}

@Entity(
    tableName = "favorites",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["track_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["added_at_ms"])]
)
data class FavoriteEntity(
    @PrimaryKey @ColumnInfo(name = "track_id") val trackId: String,
    @ColumnInfo(name = "added_at_ms") val addedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String = "",
    @ColumnInfo(name = "custom_art_uri") val customArtUri: String? = null,
    @ColumnInfo(name = "created_at_ms") val createdAtMs: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at_ms") val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlist_id", "track_id"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlist_id"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["track_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["playlist_id", "position"]),
        Index(value = ["track_id"])
    ]
)
data class PlaylistTrackCrossRef(
    @ColumnInfo(name = "playlist_id") val playlistId: Long,
    @ColumnInfo(name = "track_id") val trackId: String,
    val position: Int,
    @ColumnInfo(name = "added_at_ms") val addedAtMs: Long = System.currentTimeMillis()
)

data class PlaylistWithCount(
    @Embedded val playlist: PlaylistEntity,
    @ColumnInfo(name = "track_count") val trackCount: Int,
    @ColumnInfo(name = "cover_thumb") val coverThumb: String?
)

@Entity(
    tableName = "listening_history",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["track_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["track_id"]),
        Index(value = ["played_at_ms"])
    ]
)
data class ListeningHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "track_id") val trackId: String,
    @ColumnInfo(name = "played_at_ms") val playedAtMs: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "duration_played_ms") val durationPlayedMs: Long = 0L,
    /** Heard long enough to count as a play. Rows from before version 3 all count. */
    @ColumnInfo(defaultValue = "1") val counted: Boolean = true,
    @ColumnInfo(defaultValue = "0") val skipped: Boolean = false
)

/** Playback choices remembered for one track. Null means "use the app-wide setting". */
@Entity(
    tableName = "track_preferences",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["track_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class TrackPreferenceEntity(
    @PrimaryKey @ColumnInfo(name = "track_id") val trackId: String,
    val speed: Float? = null,
    @ColumnInfo(name = "gain_db") val gainDb: Float? = null,
    @ColumnInfo(name = "eq_preset") val eqPreset: Int? = null,
    @ColumnInfo(name = "lyrics_offset_ms") val lyricsOffsetMs: Long? = null,
    @ColumnInfo(name = "resume_position_ms") val resumePositionMs: Long? = null
)

data class HistoryTrackItem(
    @Embedded val track: TrackEntity,
    @ColumnInfo(name = "played_at_ms") val playedAtMs: Long,
    @ColumnInfo(name = "duration_played_ms") val durationPlayedMs: Long
)

data class TrackPlayCount(
    @Embedded val track: TrackEntity,
    @ColumnInfo(name = "play_count") val playCount: Int,
    @ColumnInfo(name = "total_ms") val totalMs: Long
)

@Entity(tableName = "search_history")
data class SearchHistoryEntity(
    @PrimaryKey val query: String,
    @ColumnInfo(name = "searched_at_ms") val searchedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "saved_albums")
data class SavedAlbumEntity(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    @ColumnInfo(name = "thumb_url") val thumbUrl: String = "",
    @ColumnInfo(name = "saved_at_ms") val savedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "followed_artists")
data class FollowedArtistEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "thumb_url") val thumbUrl: String = "",
    @ColumnInfo(name = "followed_at_ms") val followedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "playback_queue")
data class PlaybackQueueEntity(
    @PrimaryKey val position: Int,
    @ColumnInfo(name = "track_id") val trackId: String,
    @ColumnInfo(name = "is_current") val isCurrent: Boolean = false,
    @ColumnInfo(name = "last_position_ms") val lastPositionMs: Long = 0L
)

data class QueuedTrackItem(
    @Embedded val track: TrackEntity,
    val position: Int,
    @ColumnInfo(name = "is_current") val isCurrent: Boolean,
    @ColumnInfo(name = "last_position_ms") val lastPositionMs: Long
)

@Dao
interface LibraryDao {
    // --- Tracks & Favorites ---
    @Query(
        """
        SELECT t.* FROM tracks t
        INNER JOIN favorites f ON t.id = f.track_id
        ORDER BY f.added_at_ms DESC
        """
    )
    fun observeFavorites(): Flow<List<TrackEntity>>

    @Query("SELECT track_id FROM favorites WHERE track_id = :trackId LIMIT 1")
    suspend fun findFavoriteId(trackId: String): String?

    // Must stay an upsert: REPLACE deletes the old row first, and the cascading foreign keys
    // then take the track's likes, playlist entries and history with it.
    @Upsert
    suspend fun writeTracks(tracks: List<TrackEntity>)

    @Query("SELECT * FROM tracks WHERE id IN (:ids)")
    suspend fun getTracks(ids: List<String>): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE id = :trackId")
    suspend fun findTrack(trackId: String): TrackEntity?

    /** Saves each track without losing details that are already saved. */
    @Transaction
    suspend fun upsertTracks(tracks: List<TrackEntity>) {
        // In parts, because older Android versions allow only 999 values in one query.
        for (part in tracks.chunked(500)) {
            val merged = getTracks(part.map { it.id }.distinct()).associateByTo(LinkedHashMap()) { it.id }
            for (track in part) merged[track.id] = track.filledFrom(merged[track.id])
            writeTracks(merged.values.toList())
        }
    }

    suspend fun upsertTrack(track: TrackEntity) = upsertTracks(listOf(track))

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertFavorite(favorite: FavoriteEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertFavorites(favorites: List<FavoriteEntity>)

    @Query("DELETE FROM favorites WHERE track_id = :trackId")
    suspend fun deleteFavorite(trackId: String)

    @Transaction
    suspend fun toggleFavorite(track: TrackEntity): Boolean {
        upsertTrack(track)
        val exists = findFavoriteId(track.id) != null
        return if (exists) {
            deleteFavorite(track.id)
            false
        } else {
            insertFavorite(FavoriteEntity(trackId = track.id))
            true
        }
    }

    // --- Playlists ---
    @Query(
        """
        SELECT p.*,
            (SELECT COUNT(*) FROM playlist_tracks pt WHERE pt.playlist_id = p.id) AS track_count,
            COALESCE(
                p.custom_art_uri,
                (SELECT t.thumb_url FROM playlist_tracks pt
                 INNER JOIN tracks t ON t.id = pt.track_id
                 WHERE pt.playlist_id = p.id
                 ORDER BY pt.position ASC LIMIT 1)
            ) AS cover_thumb
        FROM playlists p
        ORDER BY p.updated_at_ms DESC
        """
    )
    fun observePlaylists(): Flow<List<PlaylistWithCount>>

    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    fun observePlaylist(playlistId: Long): Flow<PlaylistEntity?>

    @Query(
        """
        SELECT t.* FROM tracks t
        INNER JOIN playlist_tracks pt ON t.id = pt.track_id
        WHERE pt.playlist_id = :playlistId
        ORDER BY pt.position ASC
        """
    )
    fun observePlaylistTracks(playlistId: Long): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT t.* FROM tracks t
        INNER JOIN playlist_tracks pt ON t.id = pt.track_id
        WHERE pt.playlist_id = :playlistId
        ORDER BY pt.position ASC
        """
    )
    suspend fun getPlaylistTracksOnce(playlistId: Long): List<TrackEntity>

    @Insert
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name, description = :description, custom_art_uri = :customArtUri, updated_at_ms = :now WHERE id = :playlistId")
    suspend fun updatePlaylistMeta(playlistId: Long, name: String, description: String, customArtUri: String?, now: Long)

    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    suspend fun getPlaylistOnce(playlistId: Long): PlaylistEntity?

    @Query("SELECT * FROM playlist_tracks WHERE playlist_id = :playlistId")
    suspend fun getPlaylistRefs(playlistId: Long): List<PlaylistTrackCrossRef>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylistRefs(refs: List<PlaylistTrackCrossRef>)

    /** Puts a deleted playlist back exactly as it was, including its id. */
    @Transaction
    suspend fun restorePlaylist(playlist: PlaylistEntity, refs: List<PlaylistTrackCrossRef>) {
        insertPlaylist(playlist)
        insertPlaylistRefs(refs)
    }

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_tracks WHERE playlist_id = :playlistId")
    suspend fun getMaxPlaylistPosition(playlistId: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylistTrack(crossRef: PlaylistTrackCrossRef)

    @Query("DELETE FROM playlist_tracks WHERE playlist_id = :playlistId AND track_id = :trackId")
    suspend fun deletePlaylistTrack(playlistId: Long, trackId: String)

    @Query("DELETE FROM playlist_tracks WHERE playlist_id = :playlistId")
    suspend fun clearPlaylistTracks(playlistId: Long)

    @Query("UPDATE playlists SET updated_at_ms = :now WHERE id = :playlistId")
    suspend fun touchPlaylist(playlistId: Long, now: Long)

    @Transaction
    suspend fun addTrackToPlaylist(playlistId: Long, track: TrackEntity) {
        upsertTrack(track)
        val nextPos = getMaxPlaylistPosition(playlistId) + 1
        insertPlaylistTrack(PlaylistTrackCrossRef(playlistId, track.id, nextPos))
        touchPlaylist(playlistId, System.currentTimeMillis())
    }

    @Transaction
    suspend fun addTracksToPlaylist(playlistId: Long, tracks: List<TrackEntity>) {
        if (tracks.isEmpty()) return
        upsertTracks(tracks)
        var pos = getMaxPlaylistPosition(playlistId) + 1
        val now = System.currentTimeMillis()
        for (t in tracks) {
            insertPlaylistTrack(PlaylistTrackCrossRef(playlistId, t.id, pos++, now))
        }
        touchPlaylist(playlistId, now)
    }

    @Transaction
    suspend fun replacePlaylistOrder(playlistId: Long, orderedTrackIds: List<String>) {
        // Moving a song is not adding it, so it keeps the date it was added.
        val added = getPlaylistRefs(playlistId).associate { it.trackId to it.addedAtMs }
        clearPlaylistTracks(playlistId)
        val now = System.currentTimeMillis()
        orderedTrackIds.forEachIndexed { idx, trackId ->
            insertPlaylistTrack(PlaylistTrackCrossRef(playlistId, trackId, idx, added[trackId] ?: now))
        }
        touchPlaylist(playlistId, now)
    }

    // --- Listening History & Analytics ---
    @Insert
    suspend fun insertHistory(entry: ListeningHistoryEntity)

    @Transaction
    suspend fun recordPlay(track: TrackEntity, startedAtMs: Long, listenedMs: Long, counted: Boolean, skipped: Boolean) {
        upsertTrack(track)
        insertHistory(
            ListeningHistoryEntity(
                trackId = track.id,
                playedAtMs = startedAtMs,
                durationPlayedMs = listenedMs,
                counted = counted,
                skipped = skipped
            )
        )
    }

    @Query(
        """
        SELECT t.*, MAX(h.played_at_ms) AS played_at_ms, SUM(h.duration_played_ms) AS duration_played_ms
        FROM listening_history h
        INNER JOIN tracks t ON t.id = h.track_id
        GROUP BY h.track_id
        ORDER BY played_at_ms DESC
        LIMIT :limit
        """
    )
    fun observeRecentlyPlayed(limit: Int = 50): Flow<List<HistoryTrackItem>>

    @Query(
        """
        SELECT t.*, h.played_at_ms, h.duration_played_ms
        FROM listening_history h
        INNER JOIN tracks t ON t.id = h.track_id
        ORDER BY h.played_at_ms DESC
        LIMIT :limit
        """
    )
    fun observeHistoryTimeline(limit: Int = 200): Flow<List<HistoryTrackItem>>

    @Query(
        """
        SELECT t.*, COUNT(h.id) AS play_count, SUM(h.duration_played_ms) AS total_ms
        FROM listening_history h
        INNER JOIN tracks t ON t.id = h.track_id
        WHERE h.counted = 1
        GROUP BY h.track_id
        ORDER BY play_count DESC, total_ms DESC
        LIMIT :limit
        """
    )
    fun observeFrequentlyPlayed(limit: Int = 50): Flow<List<TrackPlayCount>>

    // --- Playlists that fill themselves ---
    @Query(
        """
        SELECT t.* FROM tracks t INNER JOIN listening_history h ON h.track_id = t.id
        WHERE h.counted = 1 AND h.played_at_ms >= :sinceMs
        GROUP BY t.id ORDER BY COUNT(h.id) DESC, SUM(h.duration_played_ms) DESC LIMIT :limit
        """
    )
    fun observeTopSince(sinceMs: Long, limit: Int): Flow<List<TrackEntity>>

    /** The ones waiting longest come first. */
    @Query(
        """
        SELECT t.* FROM tracks t INNER JOIN favorites f ON f.track_id = t.id
        WHERE f.added_at_ms < :sinceMs
        AND NOT EXISTS (SELECT 1 FROM listening_history h WHERE h.track_id = t.id AND h.counted = 1 AND h.played_at_ms >= :sinceMs)
        ORDER BY COALESCE((SELECT MAX(h.played_at_ms) FROM listening_history h WHERE h.track_id = t.id AND h.counted = 1), 0), f.added_at_ms
        LIMIT :limit
        """
    )
    fun observeLikedNotPlayedSince(sinceMs: Long, limit: Int): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT t.* FROM tracks t INNER JOIN (
            SELECT track_id, added_at_ms FROM favorites UNION ALL SELECT track_id, added_at_ms FROM playlist_tracks
        ) a ON a.track_id = t.id
        WHERE a.added_at_ms >= :sinceMs
        GROUP BY t.id ORDER BY MAX(a.added_at_ms) DESC LIMIT :limit
        """
    )
    fun observeAddedSince(sinceMs: Long, limit: Int): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT t.* FROM tracks t INNER JOIN listening_history h ON h.track_id = t.id
        WHERE h.counted = 1
        GROUP BY t.id HAVING COUNT(h.id) >= :minPlays AND MAX(h.played_at_ms) < :sinceMs
        ORDER BY COUNT(h.id) DESC LIMIT :limit
        """
    )
    fun observeOftenPlayedButNotSince(sinceMs: Long, minPlays: Int, limit: Int): Flow<List<TrackEntity>>

    // --- Backup ---
    @Query("SELECT * FROM favorites")
    suspend fun getAllFavorites(): List<FavoriteEntity>

    @Query("SELECT * FROM playlists")
    suspend fun getAllPlaylists(): List<PlaylistEntity>

    @Query("SELECT * FROM track_preferences")
    suspend fun getAllTrackPreferences(): List<TrackPreferenceEntity>

    @Query("SELECT * FROM saved_albums")
    suspend fun getAllAlbums(): List<SavedAlbumEntity>

    @Query("SELECT * FROM followed_artists")
    suspend fun getAllArtists(): List<FollowedArtistEntity>

    @Insert
    suspend fun insertHistoryRows(rows: List<ListeningHistoryEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTrackPreferences(rows: List<TrackPreferenceEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAlbums(rows: List<SavedAlbumEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertArtists(rows: List<FollowedArtistEntity>)

    /** Read in one transaction, so a song played meanwhile cannot leave a gap. */
    @Transaction
    suspend fun readBackup(createdAtMs: Long): LibraryBackup {
        val favorites = getAllFavorites()
        val playlists = getAllPlaylists().map { PlaylistBackup(it, getPlaylistRefs(it.id)) }
        val history = getAllHistoryOnce()
        val preferences = getAllTrackPreferences()
        val used = HashSet<String>()
        favorites.mapTo(used) { it.trackId }
        playlists.forEach { p -> p.refs.mapTo(used) { it.trackId } }
        history.mapTo(used) { it.trackId }
        preferences.mapTo(used) { it.trackId }
        return LibraryBackup(
            createdAtMs, getAllTracksOnce().filter { it.id in used }, favorites, playlists, history, preferences, getAllAlbums(), getAllArtists()
        )
    }

    /** Adds a backup to what is already here. Nothing is removed, and restoring twice adds nothing twice. */
    @Transaction
    suspend fun addBackup(backup: LibraryBackup) {
        for (part in backup.tracks.chunked(500)) {
            val here = getTracks(part.map { it.id }).associateBy { it.id }
            // What this phone knows about a song is newer than the backup.
            writeTracks(part.map { old -> here[old.id]?.filledFrom(old) ?: old })
        }
        insertFavorites(backup.favorites)
        insertTrackPreferences(backup.preferences)
        insertAlbums(backup.albums)
        insertArtists(backup.artists)

        val seen = getAllHistoryOnce().mapTo(HashSet()) { it.trackId to it.playedAtMs }
        insertHistoryRows(backup.history.filter { seen.add(it.trackId to it.playedAtMs) })

        val playlists = getAllPlaylists()
        for (saved in backup.playlists) {
            val same = playlists.firstOrNull { it.name == saved.playlist.name && it.createdAtMs == saved.playlist.createdAtMs }
            val id = same?.id ?: insertPlaylist(saved.playlist.copy(id = 0))
            val first = getMaxPlaylistPosition(id) + 1
            val present = getPlaylistRefs(id).mapTo(HashSet()) { it.trackId }
            insertPlaylistRefs(saved.refs.filter { it.trackId !in present }.mapIndexed { i, ref -> ref.copy(playlistId = id, position = first + i) })
        }
    }

    @Query("SELECT * FROM listening_history ORDER BY played_at_ms DESC")
    suspend fun getAllHistoryOnce(): List<ListeningHistoryEntity>

    @Query("SELECT * FROM tracks")
    suspend fun getAllTracksOnce(): List<TrackEntity>

    @Query("DELETE FROM listening_history")
    suspend fun clearListeningHistory()

    @Query("SELECT track_id FROM listening_history WHERE skipped = 1 AND played_at_ms >= :sinceMs")
    suspend fun getSkippedSince(sinceMs: Long): List<String>

    // --- Per-track preferences ---
    @Query("SELECT * FROM track_preferences WHERE track_id = :trackId")
    fun observeTrackPreference(trackId: String): Flow<TrackPreferenceEntity?>

    @Query("SELECT * FROM track_preferences WHERE track_id = :trackId")
    suspend fun getTrackPreference(trackId: String): TrackPreferenceEntity?

    @Upsert
    suspend fun writeTrackPreference(preference: TrackPreferenceEntity)

    @Transaction
    suspend fun editTrackPreference(track: TrackEntity, edit: (TrackPreferenceEntity) -> TrackPreferenceEntity) {
        upsertTrack(track)
        writeTrackPreference(edit(getTrackPreference(track.id) ?: TrackPreferenceEntity(track.id)))
    }

    // --- Search History ---
    @Query("SELECT * FROM search_history ORDER BY searched_at_ms DESC LIMIT 20")
    fun observeSearchHistory(): Flow<List<SearchHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSearchQuery(entry: SearchHistoryEntity)

    @Query("DELETE FROM search_history WHERE `query` = :query")
    suspend fun deleteSearchQuery(query: String)

    @Query("DELETE FROM search_history")
    suspend fun clearSearchHistory()

    // --- Saved Albums & Followed Artists ---
    @Query("SELECT * FROM saved_albums ORDER BY saved_at_ms DESC")
    fun observeSavedAlbums(): Flow<List<SavedAlbumEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveAlbum(album: SavedAlbumEntity)

    @Query("DELETE FROM saved_albums WHERE id = :albumId")
    suspend fun removeSavedAlbum(albumId: String)

    @Query("SELECT * FROM followed_artists ORDER BY followed_at_ms DESC")
    fun observeFollowedArtists(): Flow<List<FollowedArtistEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun followArtist(artist: FollowedArtistEntity)

    @Query("DELETE FROM followed_artists WHERE id = :artistId")
    suspend fun unfollowArtist(artistId: String)

    // --- Playback Queue Persistence ---
    @Query(
        """
        SELECT t.*, q.position, q.is_current, q.last_position_ms
        FROM playback_queue q
        INNER JOIN tracks t ON t.id = q.track_id
        ORDER BY q.position ASC
        """
    )
    suspend fun getSavedQueue(): List<QueuedTrackItem>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQueueItems(items: List<PlaybackQueueEntity>)

    @Query("DELETE FROM playback_queue")
    suspend fun clearSavedQueue()

    @Query("UPDATE playback_queue SET last_position_ms = :positionMs WHERE is_current = 1")
    suspend fun updateCurrentQueuePosition(positionMs: Long)

    @Transaction
    suspend fun saveQueueSnapshot(tracks: List<TrackEntity>, currentIndex: Int, positionMs: Long) {
        clearSavedQueue()
        if (tracks.isEmpty()) return
        upsertTracks(tracks)
        val entries = tracks.mapIndexed { idx, t ->
            PlaybackQueueEntity(
                position = idx,
                trackId = t.id,
                isCurrent = idx == currentIndex,
                lastPositionMs = if (idx == currentIndex) positionMs else 0L
            )
        }
        insertQueueItems(entries)
    }
}

@Database(
    entities = [
        TrackEntity::class,
        FavoriteEntity::class,
        PlaylistEntity::class,
        PlaylistTrackCrossRef::class,
        ListeningHistoryEntity::class,
        SearchHistoryEntity::class,
        SavedAlbumEntity::class,
        FollowedArtistEntity::class,
        PlaybackQueueEntity::class,
        TrackPreferenceEntity::class
    ],
    version = 3,
    exportSchema = true
)
abstract class AeriDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN is_local INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tracks ADD COLUMN local_uri TEXT")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `playlists` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `custom_art_uri` TEXT,
                        `created_at_ms` INTEGER NOT NULL,
                        `updated_at_ms` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `playlist_tracks` (
                        `playlist_id` INTEGER NOT NULL,
                        `track_id` TEXT NOT NULL,
                        `position` INTEGER NOT NULL,
                        `added_at_ms` INTEGER NOT NULL,
                        PRIMARY KEY(`playlist_id`, `track_id`),
                        FOREIGN KEY(`playlist_id`) REFERENCES `playlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`track_id`) REFERENCES `tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_tracks_playlist_id_position` ON `playlist_tracks` (`playlist_id`, `position`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_tracks_track_id` ON `playlist_tracks` (`track_id`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `listening_history` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `track_id` TEXT NOT NULL,
                        `played_at_ms` INTEGER NOT NULL,
                        `duration_played_ms` INTEGER NOT NULL,
                        FOREIGN KEY(`track_id`) REFERENCES `tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_listening_history_track_id` ON `listening_history` (`track_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_listening_history_played_at_ms` ON `listening_history` (`played_at_ms`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `search_history` (
                        `query` TEXT NOT NULL,
                        `searched_at_ms` INTEGER NOT NULL,
                        PRIMARY KEY(`query`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_albums` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `thumb_url` TEXT NOT NULL,
                        `saved_at_ms` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `followed_artists` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `thumb_url` TEXT NOT NULL,
                        `followed_at_ms` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `playback_queue` (
                        `position` INTEGER NOT NULL,
                        `track_id` TEXT NOT NULL,
                        `is_current` INTEGER NOT NULL,
                        `last_position_ms` INTEGER NOT NULL,
                        PRIMARY KEY(`position`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN artists_json TEXT")
                db.execSQL("ALTER TABLE tracks ADD COLUMN album_id TEXT")
                db.execSQL("ALTER TABLE listening_history ADD COLUMN counted INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE listening_history ADD COLUMN skipped INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `track_preferences` (
                        `track_id` TEXT NOT NULL,
                        `speed` REAL,
                        `gain_db` REAL,
                        `eq_preset` INTEGER,
                        `lyrics_offset_ms` INTEGER,
                        `resume_position_ms` INTEGER,
                        PRIMARY KEY(`track_id`),
                        FOREIGN KEY(`track_id`) REFERENCES `tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var INSTANCE: AeriDatabase? = null

        fun getInstance(context: Context): AeriDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AeriDatabase::class.java,
                    "aeri_library.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
