package app.aeri.mobile.cast

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import org.w3c.dom.Element
import java.io.IOException
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URL
import javax.xml.parsers.DocumentBuilderFactory

/** The parts of a TV's own description that are needed to play music on it. */
internal data class DlnaRenderer(val name: String, val transport: URL, val transportType: String, val volume: URL?, val volumeType: String?)

/**
 * DLNA, the older standard that LG, Samsung, Sony and many other TVs and speakers speak.
 * Written from the published UPnP standards.
 */
internal object Dlna {
    const val SEARCH_PORT = 1900
    private const val RENDERER = "urn:schemas-upnp-org:device:MediaRenderer:1"
    private const val GROUP = "239.255.255.250"

    private fun question(host: String, port: Int) =
        "M-SEARCH * HTTP/1.1\r\nHOST: $host:$port\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $RENDERER\r\n\r\n".toByteArray()

    /** TVs on this network, searched for again and again while the flow is collected. */
    fun devices(): Flow<List<CastDevice>> = flow {
        val found = LinkedHashMap<String, CastDevice?>()
        emit(emptyList())
        while (currentCoroutineContext().isActive) {
            for (network in networks()) {
                val answers = try {
                    MulticastSocket().use { socket ->
                        socket.networkInterface = network
                        socket.timeToLive = 2
                        ask(socket, InetAddress.getByName(GROUP), SEARCH_PORT, waitMs = 3_000)
                    }
                } catch (_: IOException) {
                    emptyList()
                }
                for (location in answers) {
                    if (location in found) continue
                    // Remembered even without a result, so that a broken device is asked only once.
                    found[location] = device(location)
                    emit(found.values.filterNotNull())
                }
            }
            kotlinx.coroutines.delay(1_500)
        }
    }.flowOn(Dispatchers.IO)

    /** Asks one address directly. Returns null when no TV answers there. */
    fun deviceAt(host: String, port: Int = SEARCH_PORT): CastDevice? = try {
        MulticastSocket().use { ask(it, InetAddress.getByName(host), port, waitMs = 2_500, onlyOne = true) }.firstNotNullOfOrNull(::device)
    } catch (_: IOException) {
        null
    }

    private fun networks(): List<NetworkInterface> = try {
        NetworkInterface.getNetworkInterfaces().toList().filter { n ->
            n.isUp && !n.isLoopback && !n.isPointToPoint && n.supportsMulticast() && n.inetAddresses.toList().any { it.address.size == 4 }
        }
    } catch (_: IOException) {
        emptyList()
    }

    private fun ask(socket: MulticastSocket, address: InetAddress, port: Int, waitMs: Int, onlyOne: Boolean = false): List<String> {
        val question = question(address.hostAddress.orEmpty(), port)
        // Sent twice because the network may lose one.
        repeat(2) { socket.send(DatagramPacket(question, question.size, address, port)) }
        val locations = LinkedHashSet<String>()
        val end = System.nanoTime() / 1_000_000 + waitMs
        val buffer = ByteArray(4_096)
        while (true) {
            val left = end - System.nanoTime() / 1_000_000
            if (left <= 0) break
            socket.soTimeout = left.toInt().coerceAtLeast(1)
            val packet = DatagramPacket(buffer, buffer.size)
            try {
                socket.receive(packet)
            } catch (_: SocketTimeoutException) {
                break
            }
            location(String(packet.data, 0, packet.length), packet.address.hostAddress.orEmpty())?.let(locations::add)
            if (onlyOne && locations.isNotEmpty()) break
        }
        return locations.toList()
    }

    /** The address of the description in a TV's answer. It has to be on the TV that answered. */
    fun location(answer: String, sender: String): String? {
        if (!answer.startsWith("HTTP/1.1 200")) return null
        val headers = answer.lines().associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':', "").trim() }
        if (headers["st"]?.contains(":MediaRenderer:") != true) return null
        val location = headers["location"] ?: return null
        val url = runCatching { URL(location) }.getOrNull() ?: return null
        return location.takeIf { url.protocol == "http" && url.host == sender }
    }

    private fun device(location: String): CastDevice? = try {
        val url = URL(location)
        CastDevice(describe(url).first.name, url.host, if (url.port == -1) 80 else url.port, description = location)
    } catch (_: IOException) {
        null
    }

    /** Reads what the TV is and where to send commands, and returns the phone's address too. */
    fun describe(location: URL): Pair<DlnaRenderer, InetAddress> {
        val response = LanHttp.request(location)
        if (response.status != 200) throw IOException("No description")
        return parse(response.body, location) to response.localAddress
    }

    fun parse(xml: String, location: URL): DlnaRenderer {
        // Descriptions never need one, and it could make the reader open other files.
        if (xml.contains("<!DOCTYPE", ignoreCase = true)) throw IOException("Unexpected document type")
        val root = try {
            DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.trim().trimStart('\uFEFF').byteInputStream()).documentElement
        } catch (e: Exception) {
            throw IOException("Unreadable description", e)
        }
        fun Element.text(tag: String): String? = getElementsByTagName(tag).item(0)?.textContent?.trim()?.ifEmpty { null }
        val base = root.text("URLBase")?.let { runCatching { URL(it) }.getOrNull() } ?: location
        val services = root.getElementsByTagName("service").let { list -> (0 until list.length).map { list.item(it) as Element } }
        fun service(kind: String): Pair<URL, String>? = services.firstNotNullOfOrNull { s ->
            val type = s.text("serviceType")?.takeIf { ":service:$kind:" in it } ?: return@firstNotNullOfOrNull null
            val control = s.text("controlURL")?.let { runCatching { URL(base, it) }.getOrNull() }
            // Commands only ever go to the device that was chosen.
            control?.takeIf { it.protocol == "http" && it.host == location.host }?.let { it to type }
        }
        val transport = service("AVTransport") ?: throw IOException("Can't play media")
        val volume = service("RenderingControl")
        return DlnaRenderer(root.text("friendlyName") ?: location.host, transport.first, transport.second, volume?.first, volume?.second)
    }

    /** Runs one command. Throws [DlnaRefusal] when the TV understood it but says no. */
    fun command(url: URL, service: String, action: String, vararg arguments: Pair<String, String>): String {
        val inner = (listOf("InstanceID" to "0") + arguments).joinToString("") { (name, value) -> "<$name>${escape(value)}</$name>" }
        val body = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\r\n" +
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">" +
            "<s:Body><u:$action xmlns:u=\"$service\">$inner</u:$action></s:Body></s:Envelope>"
        val response = LanHttp.request(url, "POST", mapOf("Content-Type" to "text/xml; charset=\"utf-8\"", "SOAPACTION" to "\"$service#$action\""), body)
        if (response.status != 200) throw DlnaRefusal(action, value(response.body, "errorCode")?.toIntOrNull() ?: response.status)
        return response.body
    }

    fun value(xml: String, name: String): String? =
        Regex("<(?:\\w+:)?$name(?:\\s[^>]*)?>(.*?)</(?:\\w+:)?$name>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)?.let(::unescape)?.trim()

    fun escape(text: String): String = buildString {
        for (c in text) when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&apos;")
            // XML has no way to write these.
            in '\u0000'..'\u001F' -> append(' ')
            else -> append(c)
        }
    }

    private fun unescape(text: String) =
        text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")

    /** "0:03:25" or "00:03:25.500" in milliseconds, or null for "NOT_IMPLEMENTED" and the like. */
    fun millis(time: String?): Long? {
        val m = Regex("(\\d{1,4}):(\\d{1,2}):(\\d{1,2})(?:\\.(\\d{1,3}).*)?").matchEntire(time?.trim().orEmpty()) ?: return null
        val (h, min, s, part) = m.destructured
        return (h.toLong() * 3600 + min.toLong() * 60 + s.toLong()) * 1000 + part.padEnd(3, '0').toLong()
    }

    fun time(ms: Long): String {
        val s = ms.coerceAtLeast(0) / 1000
        return "%d:%02d:%02d".format(java.util.Locale.ROOT, s / 3600, s / 60 % 60, s % 60)
    }

    /** The song's details in the form TVs show on their screen. */
    fun details(media: CastMedia): String = buildString {
        append("<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">")
        append("<item id=\"1\" parentID=\"0\" restricted=\"1\"><dc:title>${escape(media.title.ifBlank { "Music" })}</dc:title>")
        append("<dc:creator>${escape(media.artist)}</dc:creator><upnp:artist>${escape(media.artist)}</upnp:artist>")
        media.album?.let { append("<upnp:album>${escape(it)}</upnp:album>") }
        media.coverUrl?.let { append("<upnp:albumArtURI>${escape(it)}</upnp:albumArtURI>") }
        append("<upnp:class>object.item.audioItem.musicTrack</upnp:class><res protocolInfo=\"http-get:*:${escape(media.contentType)}:${features(media.contentType)}\"")
        if (media.durationMs > 0) append(" duration=\"${time(media.durationMs)}\"")
        append(">${escape(media.url)}</res></item></DIDL-Lite>")
    }

    /** The standard's own name for a format. Some TVs, LG's among them, only list formats by it. */
    private fun profile(contentType: String) = when (contentType) {
        "audio/mp4" -> "DLNA.ORG_PN=AAC_ISO_320;"
        "audio/mpeg" -> "DLNA.ORG_PN=MP3;"
        else -> ""
    }

    fun features(contentType: String) = profile(contentType) + FEATURES

    /** "You can jump to any byte, and this is a stream to play as it arrives." */
    private const val FEATURES = "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"
}

internal class DlnaRefusal(action: String, val code: Int) : Exception("$action refused with $code")
