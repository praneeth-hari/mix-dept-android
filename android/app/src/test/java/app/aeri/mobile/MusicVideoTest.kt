package app.aeri.mobile

import app.aeri.mobile.data.AppSettings
import app.aeri.mobile.data.BlockedSong
import app.aeri.mobile.playback.MusicVideo
import app.aeri.mobile.state.SoundInfo
import app.aeri.mobile.ui.components.formatLength
import app.aeri.mobile.ui.screens.listFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicVideoTest {
    private val song = Track("song", "Jaiye Sajana (From \"Dhurandhar\")", "Jasmine Sandlas, Satinder Sartaaj", durationSec = 152)

    private fun video(id: String, title: String, artist: String = "T-Series", seconds: Int? = 170) = Track(id, title, artist, durationSec = seconds)

    private fun matched(vararg videos: Track) = MusicVideo.match(song, videos.toList())?.id

    @Test
    fun theOfficialVideoWinsOverLyricVideos() {
        assertEquals("b", matched(video("a", "Lyrical: Jaiye Sajana | Jasmine Sandlas"), video("b", "Jaiye Sajana (Official Video) | Jasmine Sandlas")))
        assertEquals("the first of equals", "a", matched(video("a", "Jaiye Sajana Jasmine Sandlas"), video("b", "Jaiye Sajana Jasmine Sandlas")))
    }

    @Test
    fun otherSongsAndOtherVersionsAreNotUsed() {
        assertNull(matched(video("a", "Tera Mera Rishta | Jasmine Sandlas")))
        assertNull(matched(video("a", "Jaiye Sajana", "Someone Else")))
        assertNull(matched(video("a", "Jaiye Sajana cover | Jasmine Sandlas")))
        assertNull(matched(video("a", "Jaiye Sajana [Slowed] Jasmine Sandlas")))
        assertNull("a one hour loop", matched(video("a", "Jaiye Sajana Jasmine Sandlas", seconds = 3600)))
        assertNull(matched())
    }

    @Test
    fun aWordInsideAnotherWordIsNoMatch() {
        val short = Track("s", "Ae", "KK")
        assertNull(MusicVideo.match(short, listOf(video("a", "Saiyaara Kkrish", "Kkrish"))))
        assertEquals("a", MusicVideo.match(short, listOf(video("a", "Ae | KK")))?.id)
    }

    @Test
    fun otherScriptsMatchToo() {
        val telugu = Track("s", "నాటు నాటు", "Rahul Sipligunj")
        assertEquals("a", MusicVideo.match(telugu, listOf(video("a", "నాటు నాటు Full Video - Rahul Sipligunj")))?.id)
    }

    @Test
    fun aLiveSongMayHaveALiveVideo() {
        val live = Track("s", "Tum Hi Ho (Live)", "Arijit Singh")
        assertEquals("a", MusicVideo.match(live, listOf(video("a", "Tum Hi Ho Live - Arijit Singh")))?.id)
    }

    @Test
    fun wideYouTubePicturesMeanVideo() {
        assertTrue(MusicVideo.isItselfAVideo(song.copy(thumbUrl = "https://i.ytimg.com/vi/abc/hq720.jpg")))
        assertFalse(MusicVideo.isItselfAVideo(song.copy(thumbUrl = "https://lh3.googleusercontent.com/abc")))
    }

    @Test
    fun aVideosPictureIsNeverTakenForItsSound() {
        val source = StreamSource({ id, quality -> StreamInfo("$id/$quality", "x", 1, null, 0L, isHls = false, userAgent = "", session = 1L) }, {})
        source.get("v", "auto")
        source.get("v", StreamSource.VIDEO)
        assertEquals("v/auto", source.latest("v")?.url)
    }

    @Test
    fun hiddenSongsKeepTheirNamesWhenSaved() {
        val songs = listOf(BlockedSong("1", "B, \"side\"", "X"), BlockedSong("2", "a", ""))
        val read = BlockedSong.decodeAll(songs.map { it.encode() }.toSet())
        assertEquals(listOf("2", "1"), read.map { it.id })
        assertEquals("B, \"side\"", read[1].title)
        assertTrue(BlockedSong.decodeAll(setOf("broken")).isEmpty())
        assertTrue(AppSettings(dislikedSongs = songs).isBlocked("1"))
        assertFalse(AppSettings(hiddenSongs = songs).isBlocked("3"))
    }

    @Test
    fun labels() {
        assertEquals("Opus · 134 kbps", SoundInfo(SoundInfo.codecName("audio/opus")!!, 134, 48000).label)
        assertEquals("AAC", SoundInfo("AAC", null, null).label)
        assertEquals("6 hr 17 min", formatLength(6 * 3600 + 17 * 60))
        assertEquals("1 song • 3 min", listFacts(listOf(song)))
        assertEquals("1 song", listFacts(listOf(song.copy(durationSec = null))))
    }
}
