package app.aeri.mobile

import android.content.Context
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import androidx.media3.datasource.FileDataSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.aeri.mobile.cast.MediaRelay
import app.aeri.mobile.cast.findCastDevices
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.InetAddress
import java.net.Socket

@RunWith(AndroidJUnit4::class)
class CastOnDeviceTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun ask(url: String, vararg headers: String, method: String = "GET", path: String? = null): Pair<String, ByteArray> {
        val uri = Uri.parse(url)
        Socket(uri.host, uri.port).use { s ->
            s.getOutputStream().write("$method ${path ?: uri.path} HTTP/1.1\r\n${headers.joinToString("") { "$it\r\n" }}\r\n".toByteArray())
            val all = s.getInputStream().readBytes()
            val end = String(all, Charsets.ISO_8859_1).indexOf("\r\n\r\n")
            return String(all, 0, end) to all.copyOfRange(end + 4, all.size)
        }
    }

    @Test
    fun theRelayServesWholeSongsAndPartsButNothingElse() {
        val bytes = ByteArray(100_000) { (it * 7).toByte() }
        val file = File(context.cacheDir, "relay-test.bin").apply { writeBytes(bytes) }
        val relay = MediaRelay(InetAddress.getLoopbackAddress(), FileDataSource.Factory())
        try {
            val url = relay.offer("song", Uri.fromFile(file), "audio/webm")
            val (head, body) = ask(url)
            assertTrue(head, head.startsWith("HTTP/1.1 200") && "Content-Type: audio/webm" in head && "Content-Length: 100000" in head)
            assertArrayEquals(bytes, body)

            val (partHead, part) = ask(url, "Range: bytes=500-1499")
            assertTrue(partHead, partHead.startsWith("HTTP/1.1 206") && "Content-Range: bytes 500-1499/100000" in partHead)
            assertArrayEquals(bytes.copyOfRange(500, 1500), part)
            assertArrayEquals(bytes.copyOfRange(99_990, 100_000), ask(url, "Range: bytes=99990-").second)

            assertEquals(0, ask(url, method = "HEAD").second.size)
            assertTrue(ask(url, "Range: bytes=200000-").first.startsWith("HTTP/1.1 416"))
            assertTrue(ask(url, path = "/wrong/song").first.startsWith("HTTP/1.1 404"))
            assertTrue(ask(url, path = Uri.parse(url).path + "/../x").first.startsWith("HTTP/1.1 404"))
            assertTrue(ask(url, method = "POST").first.startsWith("HTTP/1.1 405"))
        } finally {
            relay.close()
            file.delete()
        }
    }

    /** Fails after every 20,000 bytes, and sometimes does not even open. */
    private class Shaky(private val real: FileDataSource = FileDataSource()) : androidx.media3.datasource.DataSource by real {
        private var left = 20_000

        override fun open(dataSpec: androidx.media3.datasource.DataSpec): Long {
            if (++opened % 3 == 0) throw java.io.IOException("No network")
            return real.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (left <= 0) throw java.io.IOException("Dropped")
            return real.read(buffer, offset, minOf(length, left)).also { left -= it }
        }

        companion object { var opened = 0 }
    }

    @Test
    fun aDroppedConnectionDoesNotCutTheSong() {
        val bytes = ByteArray(90_000) { (it * 11).toByte() }
        val file = File(context.cacheDir, "relay-shaky.bin").apply { writeBytes(bytes) }
        val relay = MediaRelay(InetAddress.getLoopbackAddress(), { Shaky() })
        try {
            val url = relay.offer("song", Uri.fromFile(file), "audio/mp4")
            assertArrayEquals(bytes, ask(url).second)
            assertArrayEquals(bytes.copyOfRange(1_000, 90_000), ask(url, "Range: bytes=1000-").second)
        } finally {
            relay.close()
            file.delete()
        }
    }

    @Test
    fun aDeviceOnTheNetworkIsFoundByItsName() = runBlocking {
        val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
        val info = NsdServiceInfo().apply {
            serviceName = "Chromecast-test"
            serviceType = "_googlecast._tcp"
            port = 8009
            setAttribute("fn", "Living room")
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Unit
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) = Unit
        }
        nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        try {
            val found = withTimeout(20_000) { findCastDevices(context).first { list -> list.any { it.name == "Living room" } } }
            assertEquals(8009, found.first { it.name == "Living room" }.port)
        } finally {
            nsd.unregisterService(listener)
        }
    }

    /** Other apps on the network ask the same question, so the pretend TV only answers on this device. */
    @Test
    fun aDlnaTvIsFoundByAskingTheWholeNetwork() = runBlocking {
        val group = InetAddress.getByName("239.255.255.250")
        val nets = java.net.NetworkInterface.getNetworkInterfaces().toList().filter { n -> n.isUp && !n.isLoopback && n.supportsMulticast() && n.inetAddresses.toList().any { it is java.net.Inet4Address } }
        val http = java.net.ServerSocket(0)
        val udp = java.net.MulticastSocket(1900)
        nets.forEach { udp.joinGroup(java.net.InetSocketAddress(group, 1900), it) }
        val http1 = kotlin.concurrent.thread {
            runCatching {
                while (true) http.accept().use { s ->
                    s.getInputStream().read(ByteArray(2_000))
                    val xml = "<root><device><friendlyName>Test LG TV</friendlyName><serviceList><service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>" +
                        "<controlURL>/c</controlURL></service></serviceList></device></root>"
                    s.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${xml.length}\r\n\r\n$xml".toByteArray())
                }
            }
        }
        val udp1 = kotlin.concurrent.thread {
            runCatching {
                while (true) {
                    val p = java.net.DatagramPacket(ByteArray(2_000), 2_000)
                    udp.receive(p)
                    if (!String(p.data, 0, p.length).startsWith("M-SEARCH")) continue
                    val answer = "HTTP/1.1 200 OK\r\nLOCATION: http://${p.address.hostAddress}:${http.localPort}/d.xml\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n".toByteArray()
                    udp.send(java.net.DatagramPacket(answer, answer.size, p.socketAddress))
                }
            }
        }
        try {
            val found = withTimeout(20_000) { app.aeri.mobile.cast.findDevices(context).first { list -> list.any { it.name == "Test LG TV" } } }
            assertTrue(found.first { it.name == "Test LG TV" }.description!!.endsWith("/d.xml"))
        } finally {
            udp.close(); http.close(); http1.join(1_000); udp1.join(1_000)
        }
    }
}
