package app.aeri.mobile

import androidx.media3.common.Player
import app.aeri.mobile.domain.PlayRules
import app.aeri.mobile.domain.PlayTracker
import app.aeri.mobile.domain.SmartShuffle
import app.aeri.mobile.playback.AbLoop
import app.aeri.mobile.playback.PlaybackRules
import app.aeri.mobile.playback.StreamDns
import app.aeri.mobile.playback.next
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PlaybackLogicTest {
    private fun track(id: String, artist: String = "A", sec: Int? = 200) = Track(id, id, artist, durationSec = sec)

    @Test
    fun aPlayCountsAtHalfTheSongOrFourMinutes() {
        assertFalse(PlayRules.isCounted(99_000, 200_000))
        assertTrue(PlayRules.isCounted(100_000, 200_000))
        assertTrue("long tracks need four minutes", PlayRules.isCounted(240_000, 3_600_000))
        assertFalse(PlayRules.isCounted(239_000, 3_600_000))
        assertFalse("under 30 seconds never counts", PlayRules.isCounted(29_000, 29_000))
        assertTrue("unknown length", PlayRules.isCounted(30_000, 0))
    }

    @Test
    fun aSkipIsMovingOnByHandWithinThirtySeconds() {
        assertTrue(PlayRules.isSkipped(29_999, 200_000, true))
        assertFalse(PlayRules.isSkipped(30_000, 200_000, true))
        assertFalse(PlayRules.isSkipped(10_000, 200_000, false))
        assertFalse("already a play", PlayRules.isSkipped(20_000, 35_000, true))
    }

    @Test
    fun trackerCountsTimeHeardNotTimePassed() {
        var now = 0L
        val tracker = PlayTracker({ now }, { 1_000_000L + now })
        assertNull(tracker.moveTo(track("one"), false))
        tracker.setPlaying(true)
        now += 60_000
        tracker.setPlaying(false)
        now += 600_000 // paused
        tracker.setPlaying(true)
        now += 50_000
        val first = tracker.moveTo(track("two"), false)!!
        assertEquals(110_000L, first.listenedMs)
        assertTrue(first.counted)
        now += 5_000 // still playing into the next track
        val second = tracker.moveTo(null, true)!!
        assertEquals("two", second.track.id)
        assertEquals(5_000L, second.listenedMs)
        assertTrue(second.skipped)
        assertTrue(tracker.isIdle)
    }

    @Test
    fun repeatingASongIsTwoPlays() {
        var now = 0L
        val tracker = PlayTracker({ now }, { now })
        tracker.moveTo(track("x"), false)
        tracker.setPlaying(true)
        now += 200_000
        assertTrue(tracker.moveTo(track("x"), false)!!.counted)
        now += 200_000
        assertTrue(tracker.moveTo(null, false)!!.counted)
    }

    @Test
    fun smartShuffleKeepsEverySongAndSpreadsArtists() {
        val songs = (1..6).map { track("a$it", "Alpha") } + (1..6).map { track("b$it", "Beta") }
        repeat(20) { seed ->
            val order = SmartShuffle.order(songs, track("now", "Alpha"), emptyMap(), emptyMap(), Random(seed))
            assertEquals(songs.map { it.id }.toSet(), order.map { it.id }.toSet())
            assertEquals(songs.size, order.size)
            assertEquals("Beta", order.first().artist)
        }
    }

    @Test
    fun smartShuffleFavoursFinishedOverSkipped() {
        assertTrue(SmartShuffle.weight(10, 0) > SmartShuffle.weight(0, 0))
        assertTrue(SmartShuffle.weight(0, 0) > SmartShuffle.weight(0, 3))
        val songs = listOf(track("loved", "A"), track("skipped", "B"))
        val lovedFirst = (0 until 500).count {
            SmartShuffle.order(songs, null, mapOf("loved" to 20), mapOf("skipped" to 4), Random(it)).first().id == "loved"
        }
        assertTrue("loved came first $lovedFirst times", lovedFirst > 400)
    }

    @Test
    fun abLoopGoesStartEndOff() {
        val start = null.next("t", 10_000)
        assertEquals(AbLoop("t", 10_000), start)
        assertFalse(start!!.shouldJumpBack(99_000))
        val whole = start.next("t", 20_000)!!
        assertTrue(whole.shouldJumpBack(20_000))
        assertFalse(whole.shouldJumpBack(19_999))
        assertNull(whole.next("t", 15_000))
        assertEquals("an end before the start restarts", AbLoop("t", 5_000), start.next("t", 5_000))
        assertEquals("another song starts over", AbLoop("u", 1L), whole.next("u", 1L))
    }

    @Test
    fun fadesAndSleepStayInRange() {
        assertEquals(1f, PlaybackRules.fadeVolume(0, 200_000, 0))
        assertEquals(0f, PlaybackRules.fadeVolume(0, 200_000, 4_000))
        assertEquals(0.5f, PlaybackRules.fadeVolume(2_000, 200_000, 4_000), 0.001f)
        assertEquals(1f, PlaybackRules.fadeVolume(100_000, 200_000, 4_000))
        assertEquals(0.25f, PlaybackRules.fadeVolume(199_000, 200_000, 4_000), 0.001f)
        assertEquals(0.5f, PlaybackRules.sleepVolume(5_000), 0.001f)
        assertEquals(0f, PlaybackRules.sleepVolume(-1))
    }

    @Test
    fun onlyLongTracksResume() {
        assertEquals(600_000L, PlaybackRules.resumePosition(600_000, 3_600_000))
        assertNull(PlaybackRules.resumePosition(100_000, 200_000))
        assertNull("barely started", PlaybackRules.resumePosition(10_000, 3_600_000))
        assertNull("almost finished", PlaybackRules.resumePosition(3_590_000, 3_600_000))
        assertNull(PlaybackRules.resumePosition(null, 3_600_000))
    }

    @Test
    fun aRefusedStreamAddressIsForgottenInEveryQuality() {
        var now = 0L
        val cache = StreamCache(1_000) { now }
        fun info(url: String) = StreamInfo(url, "audio/webm", 251, null, 1L, isHls = false, userAgent = "")
        cache.put("a", "auto", info("one"))
        cache.put("a", "low", info("two"))
        assertEquals("one", cache.get("a", "auto")?.url)
        assertEquals("two", cache.latest("a")?.url)
        cache.forget("a")
        assertNull(cache.get("a", "auto"))
        assertNull(cache.get("a", "low"))
        cache.put("a", "auto", info("three"))
        now = 1_000
        assertNull("addresses expire", cache.get("a", "auto"))
    }

    @Test
    fun streamsUseTheKindOfAddressTheyWereIssuedTo() {
        val v6 = java.net.InetAddress.getByName("2001:db8::1")
        val v4 = java.net.InetAddress.getByName("192.0.2.1")
        val dns = StreamDns(object : okhttp3.Dns { override fun lookup(hostname: String) = listOf(v6, v4) })
        assertEquals("unknown host keeps the system order", listOf(v6, v4), dns.lookup("a"))
        dns.expect("a", "198.51.100.7")
        assertEquals(listOf(v4, v6), dns.lookup("a"))
        dns.expect("a", "2001:db8::9")
        assertEquals(listOf(v6, v4), dns.lookup("a"))
        dns.expect("a", null)
        assertEquals("no address named", listOf(v6, v4), dns.lookup("a"))
    }

    @Test
    fun queueExtendsOnlyWhenItWouldRunOut() {
        fun extend(enabled: Boolean = true, local: Boolean = false, repeat: Int = Player.REPEAT_MODE_OFF, shuffled: Boolean = false, hasNext: Boolean = false, index: Int = 0, count: Int = 1) =
            PlaybackRules.shouldExtendQueue(enabled, local, repeat, shuffled, hasNext, index, count)
        assertTrue(extend())
        assertTrue("one song left", extend(hasNext = true, count = 2))
        assertFalse(extend(hasNext = true, count = 5))
        assertFalse(extend(enabled = false))
        assertFalse(extend(local = true))
        assertFalse(extend(repeat = Player.REPEAT_MODE_ALL))
        assertFalse("shuffled with songs left", extend(shuffled = true, hasNext = true, index = 4, count = 5))
        assertTrue(extend(shuffled = true, index = 2, count = 5))
    }
}
