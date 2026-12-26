package app.aeri.mobile.cast

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

/**
 * Short plain HTTP requests to a TV on the same network. DLNA has no encryption, and the app
 * forbids unencrypted requests everywhere else, so this is kept apart from its normal networking.
 */
internal object LanHttp {
    class Response(val status: Int, val body: String, val localAddress: InetAddress)

    private const val TIMEOUT_MS = 5_000
    private const val MAX_BODY = 1 shl 20

    fun request(url: URL, method: String = "GET", headers: Map<String, String> = emptyMap(), body: String? = null): Response {
        if (url.protocol != "http") throw IOException("Not an http address")
        val port = if (url.port == -1) 80 else url.port
        Socket().use { socket ->
            socket.connect(InetSocketAddress(url.host, port), TIMEOUT_MS)
            socket.soTimeout = TIMEOUT_MS
            val bytes = body?.toByteArray()
            val head = buildString {
                append("$method ${url.file.ifEmpty { "/" }} HTTP/1.1\r\nHost: ${url.host}:$port\r\nConnection: close\r\nUser-Agent: Android UPnP/1.0\r\n")
                headers.forEach { (name, value) -> append("$name: $value\r\n") }
                if (bytes != null) append("Content-Length: ${bytes.size}\r\n")
                append("\r\n")
            }
            socket.getOutputStream().apply { write(head.toByteArray() + (bytes ?: ByteArray(0))); flush() }
            val input = socket.getInputStream().buffered()
            val status = line(input).split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("Not an HTTP answer")
            var length = -1
            var chunked = false
            while (true) {
                val header = line(input)
                if (header.isEmpty()) break
                val value = header.substringAfter(':', "").trim()
                when (header.substringBefore(':').lowercase()) {
                    "content-length" -> length = value.toIntOrNull() ?: -1
                    "transfer-encoding" -> chunked = value.contains("chunked", ignoreCase = true)
                }
            }
            return Response(status, String(if (chunked) chunks(input) else rest(input, length)), socket.localAddress)
        }
    }

    private fun line(input: InputStream): String {
        val out = ByteArrayOutputStream()
        while (out.size() < 8_192) {
            when (val b = input.read()) {
                -1 -> throw EOFException()
                '\n'.code -> return out.toString("ISO-8859-1").trimEnd('\r')
                else -> out.write(b)
            }
        }
        throw IOException("Line too long")
    }

    private fun rest(input: InputStream, length: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8_192)
        while (length < 0 || out.size() < length) {
            val n = input.read(buffer, 0, if (length < 0) buffer.size else minOf(buffer.size, length - out.size()))
            if (n == -1) break
            out.write(buffer, 0, n)
            if (out.size() > MAX_BODY) throw IOException("Answer too long")
        }
        return out.toByteArray()
    }

    private fun chunks(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val size = line(input).substringBefore(';').trim().toIntOrNull(16) ?: throw IOException("Bad chunk")
            if (size == 0) return out.toByteArray()
            if (size < 0 || out.size() + size > MAX_BODY) throw IOException("Answer too long")
            out.write(rest(input, size))
            line(input)
        }
    }
}
