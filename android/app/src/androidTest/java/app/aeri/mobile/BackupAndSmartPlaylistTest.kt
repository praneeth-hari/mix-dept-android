package app.aeri.mobile

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.aeri.mobile.data.AeriDatabase
import app.aeri.mobile.data.BackupCodec
import app.aeri.mobile.data.FavoriteEntity
import app.aeri.mobile.data.LibraryDao
import app.aeri.mobile.data.PlaylistEntity
import app.aeri.mobile.data.SavedAlbumEntity
import app.aeri.mobile.data.TrackEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Uses databases in memory, never the app's own. */
@RunWith(AndroidJUnit4::class)
class BackupAndSmartPlaylistTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val old = Room.inMemoryDatabaseBuilder(context, AeriDatabase::class.java).build()
    private val new = Room.inMemoryDatabaseBuilder(context, AeriDatabase::class.java).build()
    private val dao: LibraryDao get() = old.libraryDao()

    @After
    fun close() {
        old.close()
        new.close()
    }

    private fun track(id: String) = TrackEntity(id, "Title $id", "Artist", updatedAtMs = 1L)
    private suspend fun plays(id: String, times: Int, at: Long) = repeat(times) { dao.recordPlay(track(id), at + it, 60_000L, counted = true, skipped = false) }

    private suspend fun fill(): Long {
        dao.upsertTracks(listOf(track("a"), track("b"), track("c"), track("unused")))
        dao.insertFavorites(listOf(FavoriteEntity("a", 5L)))
        plays("b", 3, 100L)
        dao.editTrackPreference(track("a")) { it.copy(speed = 1.5f) }
        dao.saveAlbum(SavedAlbumEntity("AL", "Album", "Artist", "", 1L))
        val id = dao.insertPlaylist(PlaylistEntity(name = "Mix", createdAtMs = 7L))
        dao.addTracksToPlaylist(id, listOf(track("c"), track("a")))
        return id
    }

    @Test
    fun aBackupFillsANewPhoneAndRestoringTwiceAddsNothing() = runBlocking {
        fill()
        val backup = BackupCodec.decode(BackupCodec.encode(dao.readBackup(1L)))
        assertEquals("only songs that are used", setOf("a", "b", "c"), backup.tracks.map { it.id }.toSet())
        val target = new.libraryDao()
        repeat(2) { target.addBackup(backup) }
        assertEquals(listOf("a"), target.getAllFavorites().map { it.trackId })
        assertEquals(3, target.getAllHistoryOnce().size)
        val playlist = target.getAllPlaylists().single()
        assertEquals(listOf("c", "a"), target.getPlaylistTracksOnce(playlist.id).map { it.id })
        assertEquals(1.5f, target.getTrackPreference("a")?.speed)
        assertEquals(1, target.getAllAlbums().size)
    }

    @Test
    fun restoringKeepsWhatIsAlreadyThere() = runBlocking {
        fill()
        val backup = dao.readBackup(1L)
        val target = new.libraryDao()
        target.toggleFavorite(track("z"))
        target.upsertTrack(track("a").copy(title = "Newer title"))
        target.insertPlaylist(PlaylistEntity(name = "Mix", createdAtMs = 99L))
        target.addBackup(backup)
        assertEquals(setOf("a", "z"), target.getAllFavorites().map { it.trackId }.toSet())
        assertEquals("Newer title", target.findTrack("a")?.title)
        assertEquals("another playlist with the same name stays its own", 2, target.getAllPlaylists().size)
    }

    @Test
    fun smartPlaylistsPickTheRightSongs() = runBlocking {
        dao.upsertTracks(listOf("new", "old", "never", "fresh").map(::track))
        plays("new", 2, 1_000L)
        plays("old", 5, 100L)
        dao.insertFavorites(listOf(FavoriteEntity("new", 1L), FavoriteEntity("old", 2L), FavoriteEntity("never", 3L), FavoriteEntity("fresh", 900L)))
        suspend fun ids(flow: kotlinx.coroutines.flow.Flow<List<TrackEntity>>) = flow.first().map { it.id }
        assertEquals(listOf("new"), ids(dao.observeTopSince(500L, 10)))
        assertEquals(listOf("old", "new"), ids(dao.observeTopSince(0L, 10)))
        assertEquals("never played comes first", listOf("never", "old"), ids(dao.observeLikedNotPlayedSince(500L, 10)))
        assertEquals(listOf("fresh"), ids(dao.observeAddedSince(500L, 10)))
        assertEquals(listOf("old"), ids(dao.observeOftenPlayedButNotSince(500L, 5, 10)))
    }

    @Test
    fun reorderingAPlaylistKeepsTheDatesSongsWereAdded() = runBlocking {
        val id = fill()
        val before = dao.getPlaylistRefs(id).associate { it.trackId to it.addedAtMs }
        Thread.sleep(5)
        dao.replacePlaylistOrder(id, listOf("a", "c"))
        assertEquals(before, dao.getPlaylistRefs(id).associate { it.trackId to it.addedAtMs })
        assertTrue(dao.getPlaylistTracksOnce(id).map { it.id } == listOf("a", "c"))
    }
}
