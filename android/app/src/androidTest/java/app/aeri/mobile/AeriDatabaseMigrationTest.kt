package app.aeri.mobile

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.aeri.mobile.data.AeriDatabase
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
}
