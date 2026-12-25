package app.aeri.mobile.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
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
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    @ColumnInfo(name = "duration_sec") val durationSec: Int? = null,
    @ColumnInfo(name = "thumb_url") val thumbUrl: String = "",
    @ColumnInfo(name = "updated_at_ms") val updatedAtMs: Long = System.currentTimeMillis()
)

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

@Dao
interface LibraryDao {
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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrack(track: TrackEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTracks(tracks: List<TrackEntity>)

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
}

/**
 * Normalized Room foundation (v1).
 * Future milestones can add PlaylistEntity, PlaylistTrackCrossRef, ListeningHistoryEntity,
 * SearchHistoryEntity, SavedAlbumEntity, and FollowedArtistEntity via non-destructive
 * Migration(1, 2) referencing tracks(id).
 */
@Database(
    entities = [TrackEntity::class, FavoriteEntity::class],
    version = 1,
    exportSchema = false
)
abstract class AeriDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao

    companion object {
        @Volatile
        private var INSTANCE: AeriDatabase? = null

        fun getInstance(context: Context): AeriDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AeriDatabase::class.java,
                    "aeri_library.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
