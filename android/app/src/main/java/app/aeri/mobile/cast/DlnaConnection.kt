package app.aeri.mobile.cast

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

/**
 * Plays on a DLNA TV or speaker. Such a TV does not report anything by itself, so it is asked
 * once a second. Everything runs one after the other in [run], which also keeps the state.
 */
class DlnaConnection(private val device: CastDevice, private val scope: CoroutineScope, private val onEvent: (CastEvent) -> Unit) : TvConnection {
    private class Song(val id: Int, val media: CastMedia, var startAtMs: Long, var playing: Boolean) {
        /** When the TV was told to play, or 0 if it was not yet. */
        var askedAt = 0L
        var heard = false
        var positionMs = startAtMs
        var positionAt = 0L
        var durationMs: Long? = null
    }

    private val ids = AtomicInteger(0)
    private val jobs = Channel<() -> Unit>(Channel.UNLIMITED)
    private lateinit var renderer: DlnaRenderer
    private var song: Song? = null
    private var failures = 0
    private var polls = 0
    private var volume = -1
    @Volatile private var wantedVolume = -1
    @Volatile private var opened = false
    @Volatile private var closed = false

    @Volatile override var localAddress: InetAddress? = null
        private set

    override suspend fun open() {
        withContext(Dispatchers.IO) {
            try {
                val (described, address) = Dlna.describe(URL(device.description))
                renderer = described
                localAddress = address
                transport("GetTransportInfo")
                askVolume()
            } catch (e: DlnaRefusal) {
                throw IOException("Can't use ${device.name}", e)
            }
        }
        opened = true
        scope.launch(Dispatchers.IO) { run() }
    }

    override fun load(media: CastMedia, positionMs: Long, play: Boolean): Int {
        val id = ids.incrementAndGet()
        jobs.trySend { if (ids.get() == id) start(Song(id, media, positionMs, play)) }
        return id
    }

    override fun play(mediaSession: Int) = onSong(mediaSession) {
        it.playing = true
        play(it)
    }

    override fun pause(mediaSession: Int) = onSong(mediaSession) {
        it.playing = false
        if (it.askedAt != 0L) transport("Pause")
    }

    override fun stop(mediaSession: Int) = onSong(mediaSession) {
        song = null
        transport("Stop")
    }

    override fun seek(mediaSession: Int, positionMs: Long) = onSong(mediaSession) {
        it.moveTo(positionMs)
        // TVs can only jump in a song that has started.
        if (it.heard) jump(positionMs) else it.startAtMs = positionMs
    }

    override fun askStatus() = Unit

    override fun setVolume(level: Float) {
        wantedVolume = (level * 100).roundToInt().coerceIn(0, 100)
        // Moving the slider asks many times; only the newest wish counts.
        jobs.trySend {
            val wish = wantedVolume
            if (wish != volume) {
                volume = wish
                renderer.volume?.let { Dlna.command(it, renderer.volumeType!!, "SetVolume", "Channel" to "Master", "DesiredVolume" to "$wish") }
            }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        if (opened) jobs.trySend { if (song != null) { song = null; transport("Stop") } }
        jobs.close()
    }

    private fun onSong(id: Int, job: (Song) -> Unit) {
        jobs.trySend { song?.takeIf { it.id == id }?.let(job) }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun run() {
        while (true) {
            // Null stands for "a second passed", and a closed channel ends the loop.
            val next = select<Result<(() -> Unit)?>> {
                jobs.onReceiveCatching { r -> if (r.isClosed) Result.failure(CancellationException()) else Result.success(r.getOrNull()) }
                onTimeout(POLL_MS) { Result.success(null) }
            }
            val job = next.getOrElse { return }
            try {
                if (job != null) job() else poll()
                failures = 0
            } catch (_: DlnaRefusal) {
                // The next look at the TV shows what it does instead.
                failures = 0
            } catch (_: IOException) {
                if (closed) return
                if (++failures >= MAX_FAILURES) return end()
            }
            if (closed && job == null) return
        }
    }

    private fun end() {
        closed = true
        jobs.close()
        onEvent(CastEvent.Ended)
    }

    private fun start(next: Song) {
        val before = song
        song = null
        try {
            if (before != null) try { transport("Stop") } catch (_: DlnaRefusal) { }
            transport("SetAVTransportURI", "CurrentURI" to next.media.url, "CurrentURIMetaData" to Dlna.details(next.media))
            song = next
            if (next.playing) play(next)
            tell(next, if (next.playing) "BUFFERING" else "PAUSED")
        } catch (e: Exception) {
            song = null
            onEvent(CastEvent.LoadFailed(next.id))
            if (e is IOException) throw e
        }
    }

    private fun play(song: Song) {
        // Some TVs need a moment before they accept a new song.
        for (attempt in 1..PLAY_ATTEMPTS) {
            try {
                transport("Play", "Speed" to "1")
                if (!song.heard) song.askedAt = now()
                return
            } catch (e: DlnaRefusal) {
                if (attempt == PLAY_ATTEMPTS) throw e
                Thread.sleep(400)
            }
        }
    }

    private fun jump(positionMs: Long) {
        transport("Seek", "Unit" to "REL_TIME", "Target" to Dlna.time(positionMs))
    }

    private fun poll() {
        val state = Dlna.value(transport("GetTransportInfo"), "CurrentTransportState").orEmpty()
        if (polls++ % 3 == 0) askVolume()
        val song = song ?: return
        when (state) {
            "PLAYING", "PAUSED_PLAYBACK" -> {
                val at = transport("GetPositionInfo")
                if (somethingElse(song, Dlna.value(at, "TrackURI"))) return end()
                song.heard = true
                Dlna.millis(Dlna.value(at, "TrackDuration"))?.takeIf { it > 0 }?.let { song.durationMs = it }
                if (song.startAtMs > 0) {
                    val target = song.startAtMs
                    song.startAtMs = 0
                    song.moveTo(target)
                    tell(song, "BUFFERING")
                    return jump(target)
                }
                song.moveTo(Dlna.millis(Dlna.value(at, "RelTime")) ?: song.estimate())
                song.positionAt = if (state == "PLAYING") now() else 0L
                tell(song, if (state == "PLAYING") "PLAYING" else "PAUSED")
            }
            "TRANSITIONING" -> if (song.askedAt != 0L) tell(song, "BUFFERING")
            else -> stopped(song)
        }
    }

    /** DLNA only says that the TV stopped, not why. */
    private fun stopped(song: Song) {
        if (song.askedAt == 0L) return
        val reason = when {
            !song.heard -> if (now() - song.askedAt < START_MS) return else "ERROR"
            else -> {
                val length = song.durationMs ?: song.media.durationMs.takeIf { it > 0 }
                val position = song.estimate()
                when {
                    length != null && position >= length - END_MS -> "FINISHED"
                    position < 1_500 -> "ERROR"
                    length == null -> "FINISHED"
                    else -> "CANCELLED"
                }
            }
        }
        this.song = null
        tell(song, "IDLE", reason)
    }

    /** Somebody started another app's music on the TV. */
    private fun somethingElse(song: Song, uri: String?): Boolean =
        uri != null && uri.startsWith("http") && now() - song.askedAt > SETTLE_MS && uri.substringAfterLast('/') != song.media.url.substringAfterLast('/')

    private fun tell(song: Song, state: String, reason: String? = null) =
        onEvent(CastEvent.Playback(CastPlayback(song.id, state, reason, song.estimate(), song.durationMs)))

    private fun Song.moveTo(ms: Long) {
        positionMs = ms
        positionAt = 0L
    }

    private fun Song.estimate() = positionMs + if (positionAt == 0L) 0L else now() - positionAt

    private fun askVolume() {
        val url = renderer.volume ?: return
        val asked = wantedVolume
        val now = try {
            Dlna.value(Dlna.command(url, renderer.volumeType!!, "GetVolume", "Channel" to "Master"), "CurrentVolume")?.toIntOrNull() ?: return
        } catch (_: DlnaRefusal) {
            return
        }
        if (now != volume && asked == wantedVolume) {
            volume = now
            onEvent(CastEvent.Volume(now / 100f))
        }
    }

    private fun transport(action: String, vararg arguments: Pair<String, String>) = Dlna.command(renderer.transport, renderer.transportType, action, *arguments)

    private fun now() = System.nanoTime() / 1_000_000

    private companion object {
        const val POLL_MS = 1_000L
        const val MAX_FAILURES = 3
        const val PLAY_ATTEMPTS = 5
        /** How long a TV may take before a song that stays silent counts as broken. */
        const val START_MS = 20_000L
        const val SETTLE_MS = 5_000L
        /** A stop this close to the end is the end. */
        const val END_MS = 6_000L
    }
}
