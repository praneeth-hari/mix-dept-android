package app.aeri.mobile.cast

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** A byte range asked for by the TV. [last] is null for "until the end". */
data class ByteRange(val first: Long, val last: Long?) {
    companion object {
        /** Reads "bytes=100-" or "bytes=100-199". Anything else gives null, which means the whole file. */
        fun parse(header: String?): ByteRange? {
            val match = Regex("bytes=(\\d{1,18})-(\\d{0,18})").matchEntire(header?.trim().orEmpty()) ?: return null
            val first = match.groupValues[1].toLong()
            val last = match.groupValues[2].toLongOrNull()
            return if (last != null && last < first) null else ByteRange(first, last)
        }
    }
}

/**
 * Hands songs to the TV over the local network. YouTube's stream addresses only work from the phone,
 * and music stored on the phone has no address at all, so the TV gets both through here.
 *
 * It only runs while casting, only listens on the network of the TV, and only answers to an address
 * with a long random part that changes every time.
 */
@OptIn(UnstableApi::class)
class MediaRelay(private val address: InetAddress, private val source: DataSource.Factory) {
    private class Song(val uri: Uri, val contentType: String)

    private val token = ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
    private val songs = ConcurrentHashMap<String, Song>()
    private val workers = Executors.newCachedThreadPool()
    private val open = ConcurrentHashMap.newKeySet<Socket>()
    private val server = ServerSocket(0, 16, address)

    init {
        workers.execute {
            while (!server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (_: IOException) {
                    break
                }
                open += socket
                workers.execute { socket.use(::answer); open -= socket }
            }
        }
    }

    /** Makes a song available and returns its address. */
    fun offer(key: String, uri: Uri, contentType: String): String {
        val name = key.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(40)
        // Only the last few songs stay available.
        if (songs.size > 4) songs.keys.filter { it != name }.forEach(songs::remove)
        songs[name] = Song(uri, contentType)
        val host = address.hostAddress.orEmpty().substringBefore('%').let { if (':' in it) "[$it]" else it }
        return "http://$host:${server.localPort}/$token/$name"
    }

    fun close() {
        runCatching { server.close() }
        open.forEach { runCatching { it.close() } }
        workers.shutdownNow()
    }

    private fun answer(socket: Socket) {
        try {
            socket.soTimeout = 15_000
            val reader = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
            val request = readLine(reader) ?: return
            val headers = HashMap<String, String>()
            while (headers.size < 60) {
                val line = readLine(reader) ?: return
                if (line.isEmpty()) break
                headers[line.substringBefore(':').lowercase()] = line.substringAfter(':', "").trim()
            }
            val parts = request.split(' ')
            val method = parts[0]
            val path = parts.getOrNull(1).orEmpty().substringBefore('?').split('/')
            val song = if (path.size == 3 && path[1] == token) songs[path[2]] else null
            when {
                song == null -> fail(socket, "404 Not Found")
                method != "GET" && method != "HEAD" -> fail(socket, "405 Method Not Allowed")
                else -> serve(socket, song, ByteRange.parse(headers["range"]), withBody = method == "GET")
            }
        } catch (_: IOException) {
            // The TV hangs up whenever it has enough, for example after a seek.
        }
    }

    private fun readLine(reader: java.io.Reader): String? {
        val line = StringBuilder()
        while (line.length < 8_192) {
            when (val c = reader.read()) {
                -1 -> return null
                '\n'.code -> return line.toString()
                '\r'.code -> Unit
                else -> line.append(c.toChar())
            }
        }
        return null
    }

    private fun serve(socket: Socket, song: Song, range: ByteRange?, withBody: Boolean) {
        val first = range?.first ?: 0L
        var data = source.createDataSource()
        try {
            val rest = try {
                data.open(DataSpec.Builder().setUri(song.uri).setPosition(first).build())
            } catch (_: IOException) {
                return fail(socket, if (first > 0) "416 Range Not Satisfiable" else "502 Bad Gateway")
            }
            val known = rest != C.LENGTH_UNSET.toLong()
            val count = if (known) minOf(rest, range?.last?.let { it - first + 1 } ?: rest) else Long.MAX_VALUE
            val head = buildString {
                append(if (range != null && known) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
                append("Content-Type: ${song.contentType}\r\nAccept-Ranges: bytes\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n")
                append("transferMode.dlna.org: Streaming\r\ncontentFeatures.dlna.org: ${Dlna.features(song.contentType)}\r\n")
                if (known) append("Content-Length: $count\r\n")
                if (range != null && known) append("Content-Range: bytes $first-${first + count - 1}/${first + rest}\r\n")
                append("\r\n")
            }
            val out = socket.getOutputStream()
            out.write(head.toByteArray(Charsets.ISO_8859_1))
            if (!withBody) return
            val buffer = ByteArray(32 * 1024)
            var left = count
            var troubles = 0
            while (left > 0) {
                val n = try {
                    data.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                } catch (_: IOException) {
                    C.RESULT_END_OF_INPUT
                }
                if (n != C.RESULT_END_OF_INPUT) {
                    troubles = 0
                    out.write(buffer, 0, n)
                    left -= n
                    continue
                }
                // Without a length this is simply the end.
                if (!known) break
                // The TV should not notice when the phone's own connection drops for a moment.
                runCatching { data.close() }
                do {
                    if (++troubles > MAX_TROUBLES || server.isClosed) throw IOException("The song broke off")
                    pause()
                    data = source.createDataSource()
                } while (!opens(data, song, first + count - left))
            }
            out.flush()
        } finally {
            runCatching { data.close() }
        }
    }

    private fun opens(data: DataSource, song: Song, position: Long): Boolean = try {
        data.open(DataSpec.Builder().setUri(song.uri).setPosition(position).build())
        true
    } catch (_: IOException) {
        runCatching { data.close() }
        false
    }

    private fun pause() = try {
        Thread.sleep(500)
    } catch (_: InterruptedException) {
        throw IOException("Closed")
    }

    private companion object {
        const val MAX_TROUBLES = 5
    }

    private fun fail(socket: Socket, status: String) =
        socket.getOutputStream().write("HTTP/1.1 $status\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
}
