package app.aeri.mobile

import app.aeri.mobile.data.BackupCodec
import app.aeri.mobile.data.BackupException
import app.aeri.mobile.data.FavoriteEntity
import app.aeri.mobile.data.FollowedArtistEntity
import app.aeri.mobile.data.LibraryBackup
import app.aeri.mobile.data.ListeningHistoryEntity
import app.aeri.mobile.data.PlaylistBackup
import app.aeri.mobile.data.PlaylistEntity
import app.aeri.mobile.data.PlaylistTrackCrossRef
import app.aeri.mobile.data.SavedAlbumEntity
import app.aeri.mobile.data.TrackEntity
import app.aeri.mobile.data.TrackPreferenceEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCodecTest {
    private val full = LibraryBackup(
        createdAtMs = 1_800_000_000_000L,
        tracks = listOf(
            TrackEntity("a", "Naatu \"Naatu\"\n", "Rahul", "RRR", 215, "https://x/a.jpg", updatedAtMs = 5L, artistsJson = "[]", albumId = "MPREb_1"),
            TrackEntity("local:1", "నాటు", "", isLocal = true, localUri = "content://media/1", updatedAtMs = 6L)
        ),
        favorites = listOf(FavoriteEntity("a", 10L)),
        playlists = listOf(PlaylistBackup(PlaylistEntity(0, "Mix", "d", "https://x/art", 1L, 2L), listOf(PlaylistTrackCrossRef(0, "local:1", 0, 3L), PlaylistTrackCrossRef(0, "a", 1, 4L)))),
        history = listOf(ListeningHistoryEntity(0, "a", 11L, 200_000L, counted = false, skipped = true)),
        preferences = listOf(TrackPreferenceEntity("a", 1.25f, -3f, 5, -200L, 90_000L)),
        albums = listOf(SavedAlbumEntity("MPREb_1", "RRR", "MM", "t", 12L)),
        artists = listOf(FollowedArtistEntity("UC1", "KK", "t", 13L)),
        lyrics = mapOf("a.lrc" to "[00:01.00]hi"),
        settings = mapOf("compact_mode" to true, "fade_seconds" to 4, "lyrics_offset_ms" to 5L, "balance" to 0.5f, "theme_mode" to "DARK", "hidden_songs" to setOf("x\u001Fy\u001Fz"))
    )

    @Test
    fun everythingComesBackAsItWas() = assertEquals(full, BackupCodec.decode(BackupCodec.encode(full)))

    @Test
    fun entriesOfUnknownSongsAreLeftOut() {
        val b = BackupCodec.decode(BackupCodec.encode(full.copy(tracks = full.tracks.drop(1))))
        assertTrue(b.favorites.isEmpty() && b.history.isEmpty() && b.preferences.isEmpty())
        assertEquals(listOf("local:1"), b.playlists.single().refs.map { it.trackId })
    }

    @Test
    fun lyricsCannotLeaveTheirFolder() {
        val b = BackupCodec.decode(BackupCodec.encode(full.copy(lyrics = mapOf("../../databases/x.lrc" to "", "ok_1.lrc" to "t", "a/b.lrc" to ""))))
        assertEquals(setOf("ok_1.lrc"), b.lyrics.keys)
    }

    @Test
    fun otherFilesAreRefusedWithAReason() {
        fun reason(raw: String) = assertThrows(BackupException::class.java) { BackupCodec.decode(raw) }.message
        assertEquals("That file isn't a MIX DEPT backup.", reason("not json"))
        assertEquals("That file isn't a MIX DEPT backup.", reason("""{"name":"Mix","tracks":[]}"""))
        assertEquals("This backup is from a newer MIX DEPT. Update the app first.", reason("""{"app":"MIX DEPT","version":99}"""))
        assertEquals("This backup is damaged and can't be restored.", reason("""{"app":"MIX DEPT","version":1,"liked":[{"id":"a"}]}"""))
    }
}
