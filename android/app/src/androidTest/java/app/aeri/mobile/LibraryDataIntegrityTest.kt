package app.aeri.mobile

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.aeri.mobile.data.AeriDatabase
import app.aeri.mobile.data.LibraryDao
import app.aeri.mobile.data.PlaylistEntity
import app.aeri.mobile.data.TrackEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Writing a track must never cost the listener a favorite, a playlist entry or a play. Runs on a real, separate database file. */
@RunWith(AndroidJUnit4::class)
class LibraryDataIntegrityTest {
    private val dbName = "library-integrity-test"
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: AeriDatabase
    private val dao: LibraryDao get() = db.libraryDao()

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AeriDatabase::class.java)

    @Before
    fun setUp() {
        context.deleteDatabase(dbName)
        open()
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(dbName)
    }

    private fun open() {
        db = Room.databaseBuilder(context, AeriDatabase::class.java, dbName)
            .addMigrations(AeriDatabase.MIGRATION_1_2, AeriDatabase.MIGRATION_2_3)
            .build()
    }

    private fun track(id: String, title: String = "Title $id") = TrackEntity(id, title, "Artist", updatedAtMs = 1L)
    private fun tracks(vararg ids: String) = ids.map { track(it) }

    private suspend fun favorites() = dao.observeFavorites().first().map { it.id }.toSet()
    private suspend fun playlist(id: Long) = dao.getPlaylistTracksOnce(id).map { it.id }
    private suspend fun plays() = dao.getAllHistoryOnce().map { Triple(it.id, it.trackId, it.durationPlayedMs) }.toSet()
    private suspend fun newPlaylist(vararg ids: String): Long =
        dao.insertPlaylist(PlaylistEntity(name = "Mix")).also { dao.addTracksToPlaylist(it, tracks(*ids)) }

    private suspend fun play(track: TrackEntity, listenedMs: Long) =
        dao.recordPlay(track, startedAtMs = 1L, listenedMs = listenedMs, counted = true, skipped = false)

    /** Every row of a table, to show that nothing at all changed. */
    private fun rows(table: String): List<String> = db.query("SELECT * FROM $table ORDER BY 1, 2", null).use { c ->
        buildList { while (c.moveToNext()) add((0 until c.columnCount).joinToString("|") { c.getString(it) ?: "NULL" }) }
    }

    @Test
    fun favoriteSurvivesQueueSaves() = runBlocking {
        dao.toggleFavorite(track("a"))
        repeat(3) { dao.saveQueueSnapshot(tracks("a", "b"), 0, 1_000L) }
        assertEquals(setOf("a"), favorites())
    }

    @Test
    fun playlistMembershipAndOrderSurviveQueueSaves() = runBlocking {
        val id = newPlaylist("c", "a", "b")
        val before = rows("playlist_tracks")
        repeat(3) { dao.saveQueueSnapshot(tracks("a", "b", "c"), it, 0L) }
        assertEquals(listOf("c", "a", "b"), playlist(id))
        assertEquals(before, rows("playlist_tracks"))
    }

    @Test
    fun listeningHistorySurvivesQueueSaves() = runBlocking {
        play(track("a"), 9_000L)
        val before = rows("listening_history")
        dao.saveQueueSnapshot(tracks("a"), 0, 0L)
        assertEquals(1, before.size)
        assertEquals(before, rows("listening_history"))
    }

    @Test
    fun updatingMetadataKeepsTheRowAndEverythingLinkedToIt() = runBlocking {
        val id = newPlaylist("a")
        dao.toggleFavorite(track("a"))
        play(track("a"), 9_000L)
        val linked = listOf("favorites", "playlist_tracks", "listening_history")
        val before = linked.map(::rows)
        fun rowId() = db.query("SELECT rowid FROM tracks WHERE id = 'a'", null).use { it.moveToFirst(); it.getLong(0) }
        val rowBefore = rowId()

        val updated = TrackEntity("a", "New title", "New artist", "Album", 200, "thumb", updatedAtMs = 2L)
        dao.upsertTrack(updated)

        assertEquals(listOf(updated), dao.getAllTracksOnce())
        assertEquals(rowBefore, rowId())
        assertEquals(before, linked.map(::rows))
        assertEquals(listOf("a"), playlist(id))
    }

    @Test
    fun savingTheSameQueueAgainChangesNothing() = runBlocking {
        val id = newPlaylist("b", "a")
        dao.toggleFavorite(track("a"))
        play(track("b"), 9_000L)
        val queue = tracks("a", "b", "new", "a")
        dao.saveQueueSnapshot(queue, 1, 5_000L)
        val tables = listOf("tracks", "favorites", "playlists", "playlist_tracks", "listening_history", "playback_queue")
        val before = tables.map(::rows)
        repeat(5) { dao.saveQueueSnapshot(queue, 1, 5_000L) }
        assertEquals(before, tables.map(::rows))
        assertEquals(setOf("a", "b", "new"), dao.getAllTracksOnce().map { it.id }.toSet())
        assertEquals(listOf("b", "a"), playlist(id))
    }

    @Test
    fun queueIsSavedReorderedAndClearedAsBefore() = runBlocking {
        dao.saveQueueSnapshot(tracks("a", "b", "c"), 1, 5_000L)
        dao.saveQueueSnapshot(tracks("c", "a"), 0, 7_000L)
        assertEquals(
            listOf(Triple("c", true, 7_000L), Triple("a", false, 0L)),
            dao.getSavedQueue().map { Triple(it.track.id, it.isCurrent, it.lastPositionMs) }
        )
        dao.saveQueueSnapshot(emptyList(), 0, 0L)
        assertTrue(dao.getSavedQueue().isEmpty())
    }

    @Test
    fun favoritesPlaylistsAndTheQueueDoNotInterfere() = runBlocking {
        val first = newPlaylist("a", "b")
        dao.toggleFavorite(track("b"))
        dao.saveQueueSnapshot(tracks("a", "b", "c"), 0, 0L)
        dao.saveQueueSnapshot(tracks("c", "b", "a"), 2, 0L)
        val second = newPlaylist("b", "a")
        dao.addTrackToPlaylist(second, track("c"))
        dao.toggleFavorite(track("a"))

        assertEquals(listOf("a", "b"), playlist(first))
        assertEquals(listOf("b", "a", "c"), playlist(second))
        assertEquals(setOf("a", "b"), favorites())
        assertEquals(listOf("c", "b", "a"), dao.getSavedQueue().map { it.track.id })
    }

    @Test
    fun copyingAPlaylistLeavesTheOriginalAlone() = runBlocking {
        val original = newPlaylist("b", "a")
        val copy = dao.insertPlaylist(PlaylistEntity(name = "Copy"))
        dao.addTracksToPlaylist(copy, dao.getPlaylistTracksOnce(original))
        assertEquals(listOf("b", "a"), playlist(original))
        assertEquals(listOf("b", "a"), playlist(copy))
    }

    @Test
    fun everyPlayIsKept() = runBlocking {
        val id = newPlaylist("a")
        dao.toggleFavorite(track("a"))
        listOf(6_000L, 7_000L, 8_000L).forEach { play(track("a"), it) }
        assertEquals(listOf(6_000L, 7_000L, 8_000L), plays().map { it.third }.sorted())
        assertEquals(3, dao.observeFrequentlyPlayed().first().single().playCount)
        assertEquals(setOf("a"), favorites())
        assertEquals(listOf("a"), playlist(id))
    }

    @Test
    fun unfavoritingRemovesOnlyTheFavorite() = runBlocking {
        val id = newPlaylist("a")
        play(track("a"), 9_000L)
        assertTrue(dao.toggleFavorite(track("a")))
        assertFalse(dao.toggleFavorite(track("a")))
        assertTrue(favorites().isEmpty())
        assertEquals(listOf("a"), playlist(id))
        assertEquals(1, plays().size)
    }

    /** A shared link carries only the song's ID, so its stand-in name must never replace a saved one. */
    @Test
    fun sharedLinkNeverRenamesASavedSong() = runBlocking {
        val saved = TrackEntity("a", "Real title", "Real artist", "Album", 200, "thumb", updatedAtMs = 1L)
        val shared = TrackEntity("a", "Shared Track", "", updatedAtMs = 2L)
        val id = dao.insertPlaylist(PlaylistEntity(name = "Mix"))
        dao.addTrackToPlaylist(id, saved)

        dao.saveQueueSnapshot(listOf(shared) + tracks("b"), 0, 0L)
        play(shared, 9_000L)
        dao.addTrackToPlaylist(id, shared)
        dao.addTracksToPlaylist(id, listOf(shared))
        dao.toggleFavorite(shared)

        assertEquals(listOf(saved), dao.getPlaylistTracksOnce(id))
        assertEquals(listOf(saved), dao.observeFavorites().first())
        assertEquals(listOf(saved, track("b")), dao.getSavedQueue().map { it.track })
        assertEquals(1, plays().size)
    }

    @Test
    fun unknownSharedSongIsSavedAndLaterGetsItsRealName() = runBlocking {
        val shared = TrackEntity("a", "Shared Track", "", updatedAtMs = 1L)
        dao.saveQueueSnapshot(listOf(shared), 0, 0L)
        assertEquals(listOf(shared), dao.getSavedQueue().map { it.track })
        play(track("a"), 9_000L)
        assertEquals(listOf(track("a")), dao.getAllTracksOnce())
    }

    /** YouTube often leaves out the album, length or cover, and the player's own queue has no lengths. */
    @Test
    fun missingDetailsNeverClearSavedOnes() = runBlocking {
        val saved = TrackEntity("a", "Title", "Artist", "Album", 200, "thumb", updatedAtMs = 1L)
        val bare = TrackEntity("a", "New title", "", updatedAtMs = 2L)
        val merged = saved.copy(title = "New title", updatedAtMs = 2L)
        val writes = listOf<suspend () -> Unit>(
            { dao.saveQueueSnapshot(listOf(bare), 0, 0L) },
            { play(bare, 9_000L) },
            { dao.toggleFavorite(bare) },
            { dao.addTracksToPlaylist(newPlaylist(), listOf(bare)) }
        )
        for (write in writes) {
            dao.upsertTrack(saved)
            write()
            assertEquals(listOf(merged), dao.getAllTracksOnce())
        }

        val full = TrackEntity("a", "Title", "Other artist", "Other album", 300, "other", updatedAtMs = 3L)
        dao.upsertTrack(full)
        assertEquals(listOf(full), dao.getAllTracksOnce())
    }

    @Test
    fun aSongListedTwiceKeepsTheDetailsOfBoth() = runBlocking {
        val full = TrackEntity("a", "Title", "Artist", "Album", updatedAtMs = 1L)
        val other = TrackEntity("a", "Title", "Artist", durationSec = 200, updatedAtMs = 1L)
        dao.saveQueueSnapshot(listOf(full, other), 0, 0L)
        assertEquals(listOf(full.copy(durationSec = 200)), dao.getAllTracksOnce())
        assertEquals(2, dao.getSavedQueue().size)
    }

    @Test
    fun albumSavedAsTheWordNullIsNotKept() = runBlocking {
        db.openHelper.writableDatabase.execSQL("INSERT INTO tracks (id, title, artist, album, thumb_url, updated_at_ms) VALUES ('a', 'Title a', 'Artist', 'null', '', 1)")
        dao.upsertTrack(track("a"))
        assertEquals(listOf(track("a")), dao.getAllTracksOnce())
    }

    /** More songs than one SQLite query can look up. */
    @Test
    fun veryLongQueuesAreSaved() = runBlocking {
        val queue = (1..2_500).map { track("t$it").copy(album = "Album") }
        dao.saveQueueSnapshot(queue, 0, 0L)
        dao.saveQueueSnapshot(queue.map { it.copy(album = null) }, 0, 0L)
        assertEquals(queue, dao.getSavedQueue().map { it.track })
    }

    @Test
    fun deliberateDeletionsStillWork() = runBlocking {
        val kept = newPlaylist("a", "b")
        val gone = newPlaylist("a")
        dao.toggleFavorite(track("a"))
        play(track("a"), 9_000L)
        play(track("b"), 9_000L)

        dao.deletePlaylist(gone)
        assertTrue(playlist(gone).isEmpty())
        assertEquals(listOf("a", "b"), playlist(kept))

        // The app never deletes a track itself; the schema's rule is that its records go with it.
        db.openHelper.writableDatabase.execSQL("DELETE FROM tracks WHERE id = 'a'")
        assertTrue(favorites().isEmpty())
        assertEquals(listOf("b"), playlist(kept))
        assertEquals(listOf("b"), plays().map { it.second })

        dao.deletePlaylistTrack(kept, "b")
        assertTrue(playlist(kept).isEmpty())
        dao.clearListeningHistory()
        assertTrue(plays().isEmpty())
        assertEquals(listOf("b"), dao.getAllTracksOnce().map { it.id })
    }

    /** v0.1.1 and v0.1.2 both ship database version 2; version 1 is the oldest one there is. */
    @Test
    fun existingDatabasesKeepTheirData() = runBlocking {
        for (version in 1..2) {
            db.close()
            context.deleteDatabase(dbName)
            helper.createDatabase(dbName, version).apply {
                execSQL("INSERT INTO tracks (id, title, artist, thumb_url, updated_at_ms) VALUES ('a', 'Old', 'Artist', '', 1), ('b', 'Old', 'Artist', '', 1)")
                execSQL("INSERT INTO favorites VALUES ('a', 10)")
                if (version == 2) {
                    execSQL("INSERT INTO playlists VALUES (7, 'Old mix', '', NULL, 1, 1)")
                    execSQL("INSERT INTO playlist_tracks VALUES (7, 'b', 0, 1), (7, 'a', 1, 1)")
                    execSQL("INSERT INTO listening_history VALUES (3, 'a', 20, 9000), (4, 'a', 30, 8000)")
                    execSQL("INSERT INTO playback_queue VALUES (0, 'a', 1, 4000)")
                }
                close()
            }
            open()
            assertEquals(setOf("a"), favorites())
            val linked = listOf("favorites", "playlists", "playlist_tracks", "listening_history")
            val before = linked.map(::rows)
            repeat(2) { dao.saveQueueSnapshot(tracks("b", "a", "c"), 0, 0L) }
            assertEquals("version $version", before, linked.map(::rows))
            if (version == 2) {
                assertEquals(listOf("b", "a"), playlist(7))
                assertEquals(setOf(Triple(3L, "a", 9_000L), Triple(4L, "a", 8_000L)), plays())
            }
        }
    }
}
