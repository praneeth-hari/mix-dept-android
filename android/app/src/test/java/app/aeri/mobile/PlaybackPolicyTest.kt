package app.aeri.mobile

import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackPolicyTest {

    @Test
    fun `hls cached stream triggers switch to HLS when not already HLS`() {
        val action = PlaybackPolicy.classifyPlaybackError(
            isHlsCached = true,
            alreadyHls = false,
            httpStatusCode = null,
            isNetworkIo = false,
            attempt = 0
        )
        assertEquals(PlaybackFailureAction.SWITCH_TO_HLS, action)
        assertEquals(MimeTypes.APPLICATION_M3U8, PlaybackPolicy.resolveTargetMimeType(true))
        assertNull(PlaybackPolicy.resolveTargetMimeType(false))
    }

    @Test
    fun `already HLS stream falls back to retry or fatal instead of looping`() {
        val action = PlaybackPolicy.classifyPlaybackError(
            isHlsCached = true,
            alreadyHls = true,
            httpStatusCode = 503,
            isNetworkIo = true,
            attempt = 0
        )
        assertEquals(PlaybackFailureAction.RETRY_TRANSIENT, action)
    }

    @Test
    fun `http 403 and 410 invalidate stream cache and retry`() {
        for (code in listOf(403, 410, 404)) {
            val action = PlaybackPolicy.classifyPlaybackError(
                isHlsCached = false,
                alreadyHls = false,
                httpStatusCode = code,
                isNetworkIo = true,
                attempt = 1
            )
            assertEquals(PlaybackFailureAction.RETRY_WITH_INVALIDATION, action)
        }
    }

    @Test
    fun `max retries exceeded returns fatal`() {
        val action = PlaybackPolicy.classifyPlaybackError(
            isHlsCached = false,
            alreadyHls = false,
            httpStatusCode = 500,
            isNetworkIo = true,
            attempt = PlaybackPolicy.DEFAULT_MAX_RETRIES
        )
        assertEquals(PlaybackFailureAction.FATAL, action)
    }

    @Test
    fun `backoffDelayMs is exponential and bounded`() {
        assertEquals(500L, PlaybackPolicy.backoffDelayMs(0))
        assertEquals(1000L, PlaybackPolicy.backoffDelayMs(1))
        assertEquals(2000L, PlaybackPolicy.backoffDelayMs(2))
        assertEquals(4000L, PlaybackPolicy.backoffDelayMs(3))
        assertEquals(4000L, PlaybackPolicy.backoffDelayMs(10))
    }
}
