package app.aeri.mobile

import app.aeri.mobile.data.FollowedArtist
import app.aeri.mobile.data.PlaylistSummary
import app.aeri.mobile.data.SavedAlbum
import app.aeri.mobile.ui.screens.QuickPick
import app.aeri.mobile.ui.screens.pickRelease
import app.aeri.mobile.ui.screens.quickPicks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeTopTest {
    private fun playlist(id: Long) = PlaylistSummary(id, "P$id", "", null, 1, null, 0L)
    private fun album(id: String) = SavedAlbum(id, id, "", "", 0L)
    private fun song(id: String) = Track(id, id, "")
    private fun release(id: String, subtitle: String, kind: String = "album") = Card(id, id, subtitle, kind, "")

    @Test
    fun shortcutsStartWithTheListenersOwnThings() {
        val picks = quickPicks(true, (1L..5L).map(::playlist), listOf(album("a")), (1..9).map { song("s$it") })
        assertEquals(8, picks.size)
        assertEquals(QuickPick.Liked, picks.first())
        assertEquals("only three playlists", 3, picks.count { it is QuickPick.Playlist })
        assertEquals(listOf("s1", "s2", "s3"), picks.filterIsInstance<QuickPick.Song>().map { it.value.id })
    }

    @Test
    fun shortcutsFillWholeRows() {
        assertTrue(quickPicks(false, emptyList(), emptyList(), emptyList()).isEmpty())
        assertEquals(1, quickPicks(true, emptyList(), emptyList(), emptyList()).size)
        assertEquals("a song played twice counts once", 2, quickPicks(true, emptyList(), emptyList(), listOf(song("a"), song("a"))).size)
        assertEquals(2, quickPicks(true, emptyList(), emptyList(), listOf(song("a"), song("b"))).size)
    }

    @Test
    fun aFollowedArtistsReleaseComesFirst() {
        val cards = listOf(release("v", "Artist", "track"), release("a", "Album • Someone"), release("b", "Single • Pritam, KK"))
        val (card, artist) = pickRelease(cards, listOf(FollowedArtist("UC", "kk", "", 0L)))!!
        assertEquals("b", card.id)
        assertEquals("kk", artist?.name)
        assertEquals("a", pickRelease(cards, emptyList())?.first?.id)
        assertNull("part of a name is another artist", pickRelease(cards, listOf(FollowedArtist("UC", "Some", "", 0L)))?.second)
        assertNull(pickRelease(emptyList(), emptyList()))
    }
}
