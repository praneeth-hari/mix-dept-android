package app.aeri.mobile

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RustCoreParsingTest {

    @Test
    fun `parses progressive opus stream info`() {
        val json = JSONObject(
            """
            {
              "url": "https://example.com/audio.webm",
              "mime_type": "audio/webm; codecs=\"opus\"",
              "itag": 251,
              "bitrate": 132000,
              "duration_ms": 215000,
              "is_hls": false,
              "user_agent": "Mozilla/5.0"
            }
            """.trimIndent()
        )
        val info = RustJsonParser.parseStreamInfo(json)
        assertEquals("https://example.com/audio.webm", info.url)
        assertEquals(251, info.itag)
        assertEquals(132000L, info.bitrate)
        assertEquals(215000L, info.durationMs)
        assertFalse(info.isHls)
        assertEquals("Mozilla/5.0", info.userAgent)
    }

    @Test
    fun `parses hls fallback stream info`() {
        val json = JSONObject(
            """
            {
              "url": "https://example.com/manifest.m3u8",
              "mime_type": "application/x-mpegURL",
              "itag": 234,
              "bitrate": null,
              "duration_ms": 0,
              "is_hls": true,
              "user_agent": "com.google.ios.youtubeproducer"
            }
            """.trimIndent()
        )
        val info = RustJsonParser.parseStreamInfo(json)
        assertTrue(info.isHls)
        assertEquals(234, info.itag)
        assertEquals(null, info.bitrate)
    }

    @Test(expected = RuntimeException::class)
    fun `unwrap throws on rust error envelope`() {
        RustJsonParser.unwrap("""{"ok":false,"error":"LOGIN_REQUIRED: Sign in"}""")
    }
}
