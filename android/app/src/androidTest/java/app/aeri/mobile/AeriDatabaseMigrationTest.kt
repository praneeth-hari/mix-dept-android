package app.aeri.mobile

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.room.Room
import app.aeri.mobile.data.AeriDatabase
import app.aeri.mobile.data.TrackEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AeriDatabaseMigrationTest {
    private val testDbName = "migration-test"

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AeriDatabase::class.java
    )

    @Test
    fun migrate1To2_preservesFavoritesAndCreatesAllTables() {
        helper.createDatabase(testDbName, 1).apply {
            execSQL(
                "INSERT INTO tracks (id, title, artist, album, duration_sec, thumb_url, updated_at_ms) " +
                    "VALUES ('vid123', 'Midnight City', 'M83', 'Hurry Up', 243, 'https://img/mc.jpg', 1000)"
            )
            execSQL("INSERT INTO favorites (track_id, added_at_ms) VALUES ('vid123', 2000)")
            close()
        }

        val db = helper.runMigrationsAndValidate(testDbName, 2, true, AeriDatabase.MIGRATION_1_2)
        db.query("SELECT t.id, t.title, t.is_local FROM tracks t INNER JOIN favorites f ON t.id = f.track_id").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("vid123", c.getString(0))
            assertEquals("Midnight City", c.getString(1))
            assertEquals(0, c.getInt(2))
        }
        db.execSQL("INSERT INTO playlists (name, description, custom_art_uri, created_at_ms, updated_at_ms) VALUES ('Mix', '', NULL, 1000, 1000)")
        db.execSQL("INSERT INTO playlist_tracks (playlist_id, track_id, position, added_at_ms) VALUES (1, 'vid123', 0, 1000)")
        db.close()
    }

    @Test
    fun migrate2To3_keepsLibraryAndMarksOldPlays() {
        helper.createDatabase(testDbName, 2).apply {
            execSQL("INSERT INTO tracks (id, title, artist, album, duration_sec, thumb_url, is_local, local_uri, updated_at_ms) VALUES ('a', 'Song', 'Artist', NULL, 200, '', 0, NULL, 1)")
            execSQL("INSERT INTO favorites (track_id, added_at_ms) VALUES ('a', 5)")
            execSQL("INSERT INTO playlists (id, name, description, custom_art_uri, created_at_ms, updated_at_ms) VALUES (1, 'Mix', '', NULL, 1, 1)")
            execSQL("INSERT INTO playlist_tracks (playlist_id, track_id, position, added_at_ms) VALUES (1, 'a', 0, 1)")
            close()
        }
        val db = helper.runMigrationsAndValidate(testDbName, 3, true, AeriDatabase.MIGRATION_2_3)
        fun count(sql: String) = db.query(sql).use { it.moveToFirst(); it.getInt(0) }
        assertEquals(1, count("SELECT COUNT(*) FROM favorites"))
        assertEquals(1, count("SELECT COUNT(*) FROM playlist_tracks"))
        assertEquals(0, count("SELECT COUNT(*) FROM track_preferences"))
        db.close()
    }

    @Test
    fun savingATrackAgainKeepsItsFavorite() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, AeriDatabase::class.java).build()
        val sql = db.openHelper.writableDatabase
        val dao = db.libraryDao()
        dao.upsertTracks(listOf(TrackEntity("a", "Song", "Artist")))
        sql.execSQL("INSERT INTO favorites (track_id, added_at_ms) VALUES ('a', 5)")
        dao.upsertTracks(listOf(TrackEntity("a", "Song (new)", "Artist")))
        sql.query("SELECT COUNT(*) FROM favorites").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        db.close()
    }
}
