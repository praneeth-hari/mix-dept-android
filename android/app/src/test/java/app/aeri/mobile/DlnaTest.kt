package app.aeri.mobile

import app.aeri.mobile.cast.CastEvent
import app.aeri.mobile.cast.CastMedia
import app.aeri.mobile.cast.Dlna
import app.aeri.mobile.cast.DlnaConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class DlnaTest {
    private val home = URL("http://192.168.1.9:1424/desc.xml")

    private fun description(control: String = "/AVTransport/control.xml", before: String = "") = """<?xml version="1.0"?>$before
        <root xmlns="urn:schemas-upnp-org:device-1-0"><device><friendlyName>[LG] webOS TV &amp; more</friendlyName><serviceList>
        <service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType><controlURL>/RenderingControl/control.xml</controlURL></service>
        <service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><controlURL>$control</controlURL></service>
        </serviceList></device></root>"""

    @Test
    fun aTvsDescriptionIsRead() {
        val tv = Dlna.parse(description(), home)
        assertEquals("[LG] webOS TV & more", tv.name)
        assertEquals("http://192.168.1.9:1424/AVTransport/control.xml", tv.transport.toString())
        assertEquals("http://192.168.1.9:1424/RenderingControl/control.xml", tv.volume.toString())
    }

    @Test
    fun descriptionsThatPointElsewhereAreRefused() {
        assertThrows(IOException::class.java) { Dlna.parse(description("http://example.com/x"), home) }
        assertThrows(IOException::class.java) { Dlna.parse(description(before = "<!DOCTYPE a [<!ENTITY b SYSTEM \"file:///etc/hosts\">]>"), home) }
        assertThrows(IOException::class.java) { Dlna.parse("not xml", home) }
    }

    @Test
    fun onlyAnswersFromTheTvItselfCount() {
        val answer = "HTTP/1.1 200 OK\r\nLocation: http://192.168.1.9:1424/desc.xml\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n"
        assertEquals("http://192.168.1.9:1424/desc.xml", Dlna.location(answer, "192.168.1.9"))
        assertNull(Dlna.location(answer, "192.168.1.10"))
        assertNull(Dlna.location(answer.replace("MediaRenderer", "MediaServer"), "192.168.1.9"))
        assertNull(Dlna.location("NOTIFY * HTTP/1.1\r\n\r\n", "192.168.1.9"))
    }

    @Test
    fun times() {
        assertEquals(205_000L, Dlna.millis("0:03:25"))
        assertEquals(3_605_500L, Dlna.millis("01:00:05.5"))
        listOf(null, "", "NOT_IMPLEMENTED", "3:25").forEach { assertNull(Dlna.millis(it)) }
        assertEquals("1:00:05", Dlna.time(3_605_900))
    }

    @Test
    fun songDetailsSurviveSpecialCharacters() {
        val details = Dlna.details(CastMedia("http://p/a?b&c", "audio/mp4", "Rock & \"Roll\" <3 నాటు", "A'B", null, null, 65_000))
        assertTrue(details, "Rock &amp; &quot;Roll&quot; &lt;3 నాటు" in details && "duration=\"0:01:05\"" in details && "http://p/a?b&amp;c" in details)
        assertEquals("Rock & \"Roll\" <3 నాటు", Dlna.value(details, "title"))
    }

    /** A TV with just enough behind its front to play one song. */
    private class FakeTv : AutoCloseable {
        val server = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
        val search = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
        val commands = CopyOnWriteArrayList<String>()
        @Volatile var state = "STOPPED"
        @Volatile var position = "0:00:00"
        @Volatile var uri = ""

        init {
            thread(isDaemon = true) {
                runCatching {
                    while (true) {
                        val packet = DatagramPacket(ByteArray(2_000), 2_000)
                        search.receive(packet)
                        val answer = "HTTP/1.1 200 OK\r\nLOCATION: http://127.0.0.1:${server.localPort}/\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n".toByteArray()
                        search.send(DatagramPacket(answer, answer.size, packet.socketAddress))
                    }
                }
            }
            thread(isDaemon = true) {
                runCatching {
                    while (true) server.accept().use { s ->
                        val input = s.getInputStream().bufferedReader()
                        val first = input.readLine()
                        var length = 0
                        var action = ""
                        while (true) {
                            val line = input.readLine()
                            if (line.isEmpty()) break
                            if (line.startsWith("Content-Length")) length = line.substringAfter(": ").toInt()
                            if (line.startsWith("SOAPACTION")) action = line.substringAfter('#').trim('"')
                        }
                        val body = CharArray(length).also { if (length > 0) input.read(it) }.concatToString()
                        val answer = if (first.startsWith("GET")) DlnaTest().description() else act(action, body)
                        // In pieces, as many TVs answer.
                        val bytes = answer.toByteArray()
                        s.getOutputStream().write("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n${bytes.size.toString(16)}\r\n".toByteArray() + bytes + "\r\n0\r\n\r\n".toByteArray())
                    }
                }
            }
        }

        private fun act(action: String, body: String): String {
            if (!action.startsWith("Get")) commands += action + (Dlna.value(body, "Target") ?: Dlna.value(body, "DesiredVolume") ?: "")
            when (action) {
                "SetAVTransportURI" -> uri = Dlna.value(body, "CurrentURI").orEmpty()
                "Play" -> state = "PLAYING"
                "Pause" -> state = "PAUSED_PLAYBACK"
                "Stop" -> state = "STOPPED"
                "Seek" -> position = Dlna.value(body, "Target").orEmpty()
            }
            return "<s:Envelope><s:Body><u:R><CurrentTransportState>$state</CurrentTransportState><RelTime>$position</RelTime>" +
                "<TrackDuration>0:03:00</TrackDuration><TrackURI>$uri</TrackURI><CurrentVolume>30</CurrentVolume></u:R></s:Body></s:Envelope>"
        }

        override fun close() { server.close(); search.close() }
    }

    @Test
    fun aSongIsFoundStartedMovedPausedAndFinished() = FakeTv().use { tv ->
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val events = LinkedBlockingQueue<CastEvent>()
        fun await(what: String, match: (CastEvent) -> Boolean) {
            val end = System.currentTimeMillis() + 8_000
            while (true) if (match(events.poll(end - System.currentTimeMillis(), TimeUnit.MILLISECONDS) ?: throw AssertionError("$what: ${tv.commands}"))) return
        }
        fun playback(state: String, reason: String? = null, from: Long = 0) = { e: CastEvent ->
            e is CastEvent.Playback && e.value.state == state && e.value.idleReason == reason && e.value.positionMs >= from
        }
        val device = Dlna.deviceAt("127.0.0.1", tv.search.localPort)
        assertNotNull(device)
        val connection = DlnaConnection(device!!, scope, events::add)
        try {
            runBlocking { connection.open() }
            await("volume") { it == CastEvent.Volume(0.3f) }
            val song = connection.load(CastMedia("http://127.0.0.1:9/t/one", "audio/mp4", "One", "A", null, null, 180_000), 60_000, true)
            await("starts at the old place", playback("PLAYING", from = 60_000))
            connection.pause(song)
            await("pauses", playback("PAUSED"))
            connection.seek(song, 175_000)
            connection.play(song)
            await("goes on", playback("PLAYING", from = 175_000))
            (1..9).forEach { connection.setVolume(it / 10f) }
            tv.state = "STOPPED"
            await("ends", playback("IDLE", "FINISHED"))

            val second = connection.load(CastMedia("http://127.0.0.1:9/t/two", "audio/mp4", "Two", "A", null, null, 180_000), 0, true)
            tv.position = "0:01:00"
            await("second", playback("PLAYING"))
            await("second", playback("PLAYING", from = 60_000))
            assertEquals(song + 1, second)
            tv.state = "NO_MEDIA_PRESENT"
            await("stopped by hand", playback("IDLE", "CANCELLED"))
            assertTrue(tv.commands.toString(), tv.commands.containsAll(listOf("Seek0:01:00", "Seek0:02:55", "Pause", "SetVolume90")))
            assertTrue("the slider sends few", tv.commands.count { it.startsWith("SetVolume") } < 9)

            tv.close()
            await("lost") { it == CastEvent.Ended }
        } finally {
            connection.close()
            scope.cancel()
        }
    }
}
