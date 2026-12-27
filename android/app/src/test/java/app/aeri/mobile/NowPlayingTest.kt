package app.aeri.mobile

import app.aeri.mobile.surface.NowPlaying
import app.aeri.mobile.surface.clock
import org.junit.Assert.assertEquals
import org.junit.Test

class NowPlayingTest {
    private val track = Track(id = "a", title = "Song", artist = "Singer", album = null, durationSec = 200, thumbUrl = "")

    private fun now(playing: Boolean) = NowPlaying(track, playing, isActive = playing, liked = false, hasNext = true, positionMs = 10_000, durationMs = 200_000, takenAt = 1_000)

    @Test fun theClockRunsWhilePlaying() = assertEquals(15_000, now(true).positionAt(6_000))
    @Test fun theClockStandsWhilePaused() = assertEquals(10_000, now(false).positionAt(6_000))
    @Test fun theClockStopsAtTheEnd() = assertEquals(200_000, now(true).positionAt(900_000))

    @Test fun timesReadLikeAClock() {
        assertEquals("0:07", clock(7_900))
        assertEquals("3:05", clock(185_000))
        assertEquals("1:02:03", clock(3_723_000))
    }
}
