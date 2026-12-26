package app.aeri.mobile.cast

import android.annotation.SuppressLint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/** What the TV should play. */
data class CastMedia(val url: String, val contentType: String, val title: String, val artist: String, val album: String?, val coverUrl: String?, val durationMs: Long)

/** What the TV says it is doing. */
data class CastPlayback(val session: Int, val state: String, val idleReason: String?, val positionMs: Long, val durationMs: Long?)

/** Everything the TV can tell the app. */
sealed interface CastEvent {
    data class Playback(val value: CastPlayback) : CastEvent
    data class Volume(val level: Float) : CastEvent
    data class LoadFailed(val requestId: Int) : CastEvent

    /** The connection broke, or something else is on the TV now. */
    data object Ended : CastEvent
}

/**
 * Talks to one Chromecast: starts Google's standard media player on it and controls that player.
 * Written from the protocol itself, so the app needs no Google services.
 */
class CastConnection(private val device: CastDevice, private val scope: CoroutineScope, private val onEvent: (CastEvent) -> Unit) {
    private val requests = AtomicInteger(1)
    private val outbox = Channel<CastMessage>(Channel.UNLIMITED)
    private val launched = CompletableDeferred<Unit>()
    private var socket: SSLSocket? = null
    @Volatile private var transport: String? = null
    @Volatile private var session: String? = null
    @Volatile private var ended = false
    @Volatile private var lastHeardMs = 0L

    /** The phone's own address on the network it shares with the TV. */
    val localAddress: InetAddress? get() = socket?.localAddress

    /** Connects and starts the media player on the TV. Throws when that does not work. */
    suspend fun open() {
        try {
            withContext(Dispatchers.IO) {
                socket = newSocket().apply {
                    connect(InetSocketAddress(device.host, device.port), CONNECT_TIMEOUT_MS)
                    soTimeout = CONNECT_TIMEOUT_MS
                    startHandshake()
                    soTimeout = 0
                    tcpNoDelay = true
                }
            }
            lastHeardMs = now()
            scope.launch(Dispatchers.IO) { readLoop() }
            scope.launch(Dispatchers.IO) { writeLoop() }
            scope.launch { heartbeat() }
            send(RECEIVER, NS_CONNECTION, JSONObject().put("type", "CONNECT"))
            request(RECEIVER, NS_RECEIVER, JSONObject().put("type", "LAUNCH").put("appId", MEDIA_PLAYER))
            withTimeout(LAUNCH_TIMEOUT_MS) { launched.await() }
        } catch (e: Exception) {
            end(tell = false)
            throw if (e is CancellationException && e !is TimeoutCancellationException) e else IOException("Can't connect to ${device.name}", e)
        }
    }

    /** Returns the number that a failure of this request is reported with. */
    fun load(media: CastMedia, positionMs: Long, play: Boolean): Int {
        val metadata = JSONObject().put("metadataType", 3).put("title", media.title).put("artist", media.artist).putOpt("albumName", media.album)
        media.coverUrl?.let { metadata.put("images", JSONArray().put(JSONObject().put("url", it))) }
        val item = JSONObject().put("contentId", media.url).put("streamType", "BUFFERED").put("contentType", media.contentType).put("metadata", metadata)
        if (media.durationMs > 0) item.put("duration", media.durationMs / 1000.0)
        return player(JSONObject().put("type", "LOAD").put("sessionId", session).put("media", item).put("autoplay", play).put("currentTime", positionMs / 1000.0))
    }

    fun play(mediaSession: Int) = player(command("PLAY", mediaSession))
    fun pause(mediaSession: Int) = player(command("PAUSE", mediaSession))
    fun stop(mediaSession: Int) = player(command("STOP", mediaSession))
    fun seek(mediaSession: Int, positionMs: Long) = player(command("SEEK", mediaSession).put("currentTime", positionMs / 1000.0))
    fun askStatus() = player(JSONObject().put("type", "GET_STATUS"))

    fun setVolume(level: Float) = request(RECEIVER, NS_RECEIVER, JSONObject().put("type", "SET_VOLUME").put("volume", JSONObject().put("level", level.toDouble())))

    /** Closes the media player on the TV and hangs up. */
    fun close() {
        if (ended) return
        session?.let { request(RECEIVER, NS_RECEIVER, JSONObject().put("type", "STOP").put("sessionId", it)) }
        send(RECEIVER, NS_CONNECTION, JSONObject().put("type", "CLOSE"))
        end(tell = false)
    }

    private fun command(type: String, mediaSession: Int) = JSONObject().put("type", type).put("mediaSessionId", mediaSession)

    private fun player(message: JSONObject): Int = transport?.let { request(it, NS_MEDIA, message) } ?: 0

    private fun request(to: String, namespace: String, message: JSONObject): Int {
        val id = requests.getAndIncrement()
        send(to, namespace, message.put("requestId", id))
        return id
    }

    private fun send(to: String, namespace: String, message: JSONObject) {
        outbox.trySend(CastMessage(SENDER, to, namespace, message.toString()))
    }

    private suspend fun writeLoop() {
        try {
            val out = socket!!.outputStream
            for (message in outbox) {
                out.write(message.toFrame())
                out.flush()
            }
        } catch (_: IOException) {
        } finally {
            // Also reached after the last words of close().
            runCatching { socket?.close() }
        }
    }

    private fun readLoop() {
        try {
            val input = socket!!.inputStream.buffered()
            while (true) handle(CastMessage.read(input))
        } catch (_: Exception) {
            end(tell = true)
        }
    }

    private suspend fun heartbeat() {
        while (!ended) {
            delay(HEARTBEAT_MS)
            if (now() - lastHeardMs > SILENCE_MS) return end(tell = true)
            send(RECEIVER, NS_HEARTBEAT, JSONObject().put("type", "PING"))
        }
    }

    private fun handle(message: CastMessage) {
        lastHeardMs = now()
        val json = runCatching { JSONObject(message.text) }.getOrNull() ?: return
        when (json.optString("type")) {
            "PING" -> send(message.source, NS_HEARTBEAT, JSONObject().put("type", "PONG"))
            "CLOSE" -> if (message.source == transport || message.source == RECEIVER) end(tell = true)
            "LAUNCH_ERROR" -> launched.completeExceptionally(IOException("Launch refused"))
            "RECEIVER_STATUS" -> json.optJSONObject("status")?.let(::receiverStatus)
            "MEDIA_STATUS" -> json.optJSONArray("status")?.optJSONObject(0)?.let { onEvent(CastEvent.Playback(playback(it))) }
            "LOAD_FAILED", "LOAD_CANCELLED", "INVALID_REQUEST", "INVALID_PLAYER_STATE" ->
                if (json.optString("type") == "LOAD_FAILED") onEvent(CastEvent.LoadFailed(json.optInt("requestId")))
        }
    }

    private fun receiverStatus(status: JSONObject) {
        status.optJSONObject("volume")?.let { v ->
            if (v.has("level")) onEvent(CastEvent.Volume(if (v.optBoolean("muted")) 0f else v.optDouble("level").toFloat()))
        }
        val app = status.optJSONArray("applications")?.optJSONObject(0)
        val known = session
        when {
            known != null -> if (app?.optString("sessionId") != known) end(tell = true)
            app != null && app.optString("appId") == MEDIA_PLAYER && app.optString("transportId").isNotEmpty() -> {
                session = app.optString("sessionId")
                transport = app.optString("transportId")
                send(app.optString("transportId"), NS_CONNECTION, JSONObject().put("type", "CONNECT"))
                launched.complete(Unit)
            }
        }
    }

    private fun end(tell: Boolean) {
        synchronized(this) {
            if (ended) return
            ended = true
        }
        launched.completeExceptionally(IOException("Connection ended"))
        outbox.close()
        // The writer closes the socket once it has sent everything. Without a writer nobody would.
        if (transport == null || tell) runCatching { socket?.close() }
        if (tell) onEvent(CastEvent.Ended)
    }

    private fun now() = System.nanoTime() / 1_000_000

    /**
     * Chromecasts identify themselves with certificates they sign themselves, so there is nothing to check
     * them against. Only song titles and a link that works on this network are sent here.
     */
    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    private fun newSocket(): SSLSocket {
        val anyone = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(anyone), SecureRandom()) }
        return context.socketFactory.createSocket() as SSLSocket
    }

    companion object {
        /** Google's "Default Media Receiver", which every Chromecast has. */
        const val MEDIA_PLAYER = "CC1AD845"
        private const val SENDER = "sender-0"
        private const val RECEIVER = "receiver-0"
        private const val NS_CONNECTION = "urn:x-cast:com.google.cast.tp.connection"
        private const val NS_HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat"
        private const val NS_RECEIVER = "urn:x-cast:com.google.cast.receiver"
        private const val NS_MEDIA = "urn:x-cast:com.google.cast.media"
        private const val CONNECT_TIMEOUT_MS = 6_000
        private const val LAUNCH_TIMEOUT_MS = 20_000L
        private const val HEARTBEAT_MS = 5_000L
        private const val SILENCE_MS = 20_000L

        internal fun playback(o: JSONObject) = CastPlayback(
            session = o.optInt("mediaSessionId"),
            state = o.optString("playerState"),
            idleReason = o.optString("idleReason").ifEmpty { null },
            positionMs = (o.optDouble("currentTime", 0.0) * 1000).toLong(),
            durationMs = o.optJSONObject("media")?.optDouble("duration")?.takeIf { it.isFinite() && it > 0 }?.let { (it * 1000).toLong() }
        )
    }
}
