package app.aeri.mobile

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aeri.mobile.data.PlaylistCodec
import app.aeri.mobile.data.TrackEntity
import app.aeri.mobile.data.toTrack
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** Must run on Android: the JSON library used by the unit tests reads null correctly, so it hides this bug. */
@RunWith(AndroidJUnit4::class)
class MissingTextTest {
    private fun album(json: String) = RustJsonParser.parseTrack(JSONObject("""{"id":"a","title":"T"$json}""")).album

    @Test
    fun missingAlbumIsNotTheWordNull() {
        assertNull(album(""","album":null"""))
        assertNull(album(""","album":"""""))
        assertNull(album(""))
        assertEquals("Real album", album(""","album":"Real album""""))
    }

    @Test
    fun pageWithoutRadioOffersNone() {
        assertNull(RustJsonParser.parseBrowse(JSONObject("""{"radio_playlist_id":null}""")).radioPlaylistId)
        assertEquals("RD1", RustJsonParser.parseBrowse(JSONObject("""{"radio_playlist_id":"RD1"}""")).radioPlaylistId)
    }

    @Test
    fun importedPlaylistWithoutAlbumsHasNone() {
        val (_, tracks) = PlaylistCodec.importM3u8OrJson("""{"name":"Mix","tracks":[{"id":"a","title":"T","album":null}]}""")
        assertNull(tracks.single().album)
    }

    @Test
    fun albumAlreadySavedAsNullIsReadAsMissing() {
        assertNull(TrackEntity("a", "T", "Artist", "null").toTrack().album)
        assertEquals("Real album", TrackEntity("a", "T", "Artist", "Real album").toTrack().album)
    }
}
