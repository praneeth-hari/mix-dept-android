package app.aeri.mobile

import app.aeri.mobile.cast.ByteRange
import app.aeri.mobile.cast.CastConnection
import app.aeri.mobile.cast.CastDevice
import app.aeri.mobile.cast.CastMessage
import app.aeri.mobile.playback.PlaybackRules
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class CastProtocolTest {
    @Test
    fun aMessageSurvivesTheTrip() {
        val message = CastMessage("sender-0", "receiver-0", "urn:x", "{\"t\":\"${"నాటు ".repeat(100)}\"}")
        assertEquals(message, CastMessage.read(message.toFrame().inputStream()))
    }

    @Test
    fun theBytesAreWhatAChromecastExpects() {
        // Field 1 = 0, fields 2 to 4 are texts, field 5 = 0, field 6 is the text payload.
        val expected = byteArrayOf(0, 0, 0, 16, 8, 0, 0x12, 1, 'a'.code.toByte(), 0x1A, 1, 'b'.code.toByte(), 0x22, 1, 'c'.code.toByte(), 0x28, 0, 0x32, 0)
        assertArrayEquals(expected.also { it[3] = (it.size - 4).toByte() }, CastMessage("a", "b", "c", "").toFrame())
    }

    @Test
    fun brokenMessagesAreRefused() {
        assertThrows(IOException::class.java) { CastMessage.read(byteArrayOf(127, 0, 0, 0).inputStream()) }
        assertThrows(IOException::class.java) { CastMessage.parse(byteArrayOf(0x12, 100, 1)) }
        assertThrows(IOException::class.java) { CastMessage.parse(ByteArray(12) { -1 }) }
    }

    @Test
    fun onlyRealAddressesAreAccepted() {
        assertEquals(CastDevice("192.168.1.20", "192.168.1.20", 8009), CastDevice.fromAddress(" 192.168.1.20 "))
        assertEquals(9000, CastDevice.fromAddress("10.0.0.2:9000")?.port)
        listOf("", "tv", "1.2.3", "1.2.3.256", "1.2.3.4:0", "1.2.3.4:x", "1.2.3.4:99999", "1.2.3.-4").forEach { assertNull(it, CastDevice.fromAddress(it)) }
    }

    @Test
    fun byteRanges() {
        assertEquals(ByteRange(100, null), ByteRange.parse("bytes=100-"))
        assertEquals(ByteRange(0, 1), ByteRange.parse("bytes=0-1"))
        listOf(null, "", "bytes=-5", "bytes=5-1", "bytes=0-1,4-5", "items=0-1").forEach { assertNull(it, ByteRange.parse(it)) }
    }

    @Test
    fun theTvsReportIsRead() {
        val p = CastConnection.playback(JSONObject("""{"mediaSessionId":3,"playerState":"IDLE","idleReason":"FINISHED","currentTime":1.5,"media":{"duration":200.25}}"""))
        assertEquals(listOf(3, "IDLE", "FINISHED", 1_500L, 200_250L), listOf(p.session, p.state, p.idleReason, p.positionMs, p.durationMs))
        assertNull(CastConnection.playback(JSONObject("""{"playerState":"PLAYING"}""")).durationMs)
    }

    @Test
    fun songsOverlapForAThirdAtMost() {
        assertEquals(6_000L, PlaybackRules.crossfadeMs(6, 200_000, 180))
        assertEquals("short song", 3_000L, PlaybackRules.crossfadeMs(6, 9_000, 180))
        assertEquals("short next song", 4_000L, PlaybackRules.crossfadeMs(6, 200_000, 12))
        assertEquals("unknown next length", 6_000L, PlaybackRules.crossfadeMs(6, 200_000, null))
    }
}
