package app.aeri.mobile.cast

import android.content.Context
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import app.aeri.mobile.playback.PlaybackControls
import app.aeri.mobile.playback.toTrack
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Where the sound of a song comes from, for the relay. */
data class CastSource(val uri: Uri, val contentType: String)

/**
 * A player whose sound comes out of a TV. The queue stays on the phone, which gives the TV one song
 * at a time, so everything the app can do with a queue keeps working.
 */
@OptIn(UnstableApi::class)
class CastPlayer(
    context: Context,
    private val connection: CastConnection,
    private val relay: MediaRelay,
    /** Finds a song's sound. Called in the background; may throw. */
    private val findSource: (MediaItem) -> CastSource,
    /** Called before a song gets its second and last try. */
    private val beforeRetry: (MediaItem) -> Unit,
    private val onTrouble: (String) -> Unit
) : SimpleBasePlayer(Looper.getMainLooper()) {
    private class Entry(val uid: Any, val item: MediaItem)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val cpuLock = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mixdept:cast").apply { setReferenceCounted(false) }

    @Suppress("DEPRECATION") // The newer mode only works while the screen is on.
    private val wifiLock = (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
        .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "mixdept:cast").apply { setReferenceCounted(false) }

    private var entries: List<Entry> = emptyList()
    private var index = 0
    private var wantsToPlay = false
    private var playReason = Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
    private var phase = Player.STATE_IDLE
    private var repeat = Player.REPEAT_MODE_OFF
    private var shuffled = false
    private var volume = 10

    /** Position at [positionAt]; between messages from the TV the clock runs on by itself. */
    private var positionMs = 0L
    private var positionAt = 0L
    private var durationMs: Long? = null
    private var moving = false

    private var loadJob: Job? = null
    private var loadRequest = 0
    private var mediaSession: Int? = null
    private var endedSession = -1
    private var failures = 0
    private var retried: Any? = null
    /** Until then the TV may still report the state from before our last command. */
    private var settlesAt = 0L

    init {
        scope.launch {
            while (true) {
                delay(10_000)
                if (moving || phase == Player.STATE_BUFFERING) connection.askStatus()
            }
        }
    }

    // --- Messages from the TV, on the main thread ---
    fun onVolume(level: Float) {
        volume = (level * MAX_VOLUME).roundToInt().coerceIn(0, MAX_VOLUME)
        invalidateState()
    }

    fun onLoadFailed(request: Int) {
        if (request == loadRequest) songFailed()
    }

    fun onPlayback(p: CastPlayback) {
        // Until a load is answered, news is still about the song before.
        if (loadJob?.isActive == true || p.session <= endedSession) return
        if (mediaSession != p.session) {
            if (p.state == "IDLE") return
            mediaSession = p.session
            // Play or pause may have been pressed while the song was on its way.
            if (p.state == "PLAYING" && !wantsToPlay) connection.pause(p.session)
            if (p.state == "PAUSED" && wantsToPlay) connection.play(p.session)
        }
        val settled = SystemClock.elapsedRealtime() >= settlesAt
        when (p.state) {
            "PLAYING", "PAUSED" -> {
                failures = 0
                phase = Player.STATE_READY
                p.durationMs?.let { durationMs = it }
                // Someone used the TV's remote.
                if (settled && wantsToPlay != (p.state == "PLAYING")) {
                    wantsToPlay = p.state == "PLAYING"
                    playReason = Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE
                }
                setPosition(p.positionMs, moving = p.state == "PLAYING")
            }
            "BUFFERING", "LOADING" -> {
                phase = Player.STATE_BUFFERING
                setPosition(if (p.positionMs > 0) p.positionMs else now(), moving = false)
            }
            "IDLE" -> {
                endedSession = p.session
                mediaSession = null
                when (p.idleReason) {
                    "FINISHED" -> songFinished()
                    "ERROR" -> songFailed()
                    // "CANCELLED": stopped with the TV's remote.
                    "CANCELLED" -> { wantsToPlay = false; phase = Player.STATE_IDLE; setPosition(now(), false) }
                }
            }
        }
        update()
    }

    private fun songFinished() {
        if (PlaybackControls.sleepAtTrackEnd.value) {
            wantsToPlay = false
            playReason = Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM
            advance(load = false)
            return
        }
        advance(load = true)
    }

    private fun songFailed() {
        val failed = entries.getOrNull(index)
        if (failed != null && retried !== failed.uid) {
            retried = failed.uid
            beforeRetry(failed.item)
            start(index, now())
            return update()
        }
        val title = failed?.item?.mediaMetadata?.title
        onTrouble("The TV couldn't play ${title?.let { "“$it”" } ?: "this song"}.")
        // Two in a row point to a bigger problem than one song.
        if (++failures >= 2) {
            wantsToPlay = false
            phase = Player.STATE_IDLE
            setPosition(0, false)
        } else advance(load = true)
        update()
    }

    private fun advance(load: Boolean) {
        val next = when {
            repeat == Player.REPEAT_MODE_ONE -> index
            index + 1 < entries.size -> index + 1
            repeat == Player.REPEAT_MODE_ALL && entries.isNotEmpty() -> 0
            else -> null
        }
        if (next == null) {
            phase = Player.STATE_ENDED
            setPosition(durationMs ?: now(), false)
        } else if (load) start(next, 0L)
        else {
            index = next
            durationMs = null
            phase = Player.STATE_IDLE
            setPosition(0, false)
        }
    }

    // --- Loading ---
    private fun start(at: Int, from: Long) {
        index = at
        durationMs = null
        loadJob?.cancel()
        mediaSession?.let { endedSession = it }
        mediaSession = null
        val entry = entries.getOrNull(at)
        if (entry == null) {
            phase = if (entries.isEmpty()) Player.STATE_IDLE else Player.STATE_ENDED
            return
        }
        phase = Player.STATE_BUFFERING
        setPosition(from, false)
        loadJob = scope.launch {
            val source = try {
                withContext(Dispatchers.IO) { findSource(entry.item) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                loadJob = null
                return@launch songFailed()
            }
            val track = entry.item.toTrack()
            loadRequest = connection.load(
                CastMedia(
                    relay.offer(entry.item.mediaId, source.uri, source.contentType), source.contentType, track?.title.orEmpty(), track?.artist.orEmpty(), track?.album,
                    track?.thumbUrl?.takeIf { it.startsWith("https://") }, (track?.durationSec ?: 0) * 1000L
                ),
                now(), wantsToPlay
            )
            settlesAt = SystemClock.elapsedRealtime() + SETTLE_MS
        }
    }

    private fun setPosition(ms: Long, moving: Boolean) {
        positionMs = ms.coerceAtLeast(0L)
        positionAt = SystemClock.elapsedRealtime()
        this.moving = moving
    }

    private fun now(): Long = positionMs + if (moving) SystemClock.elapsedRealtime() - positionAt else 0L

    private fun update() {
        holdLocks()
        invalidateState()
    }

    private fun holdLocks() {
        // Without these the phone falls asleep and the TV runs out of music.
        if (wantsToPlay && (phase == Player.STATE_READY || phase == Player.STATE_BUFFERING)) {
            @Suppress("WakelockTimeout") cpuLock.acquire()
            wifiLock.acquire()
        } else {
            cpuLock.release()
            wifiLock.release()
        }
    }

    // --- Player ---
    override fun getState(): State {
        val duration = durationMs
        val list = entries.mapIndexed { i, e ->
            val seconds = e.item.toTrack()?.durationSec
            val ms = if (i == index && duration != null) duration else seconds?.let { it * 1000L }
            MediaItemData.Builder(e.uid).setMediaItem(e.item).setIsSeekable(true).setDurationUs(ms?.let { it * 1000L } ?: C.TIME_UNSET).build()
        }
        return State.Builder()
            .setAvailableCommands(Commands)
            .setPlaylist(list)
            .apply { if (list.isNotEmpty()) setCurrentMediaItemIndex(index.coerceIn(list.indices)) }
            .setPlaybackState(if (list.isEmpty()) Player.STATE_IDLE else phase)
            .setPlayWhenReady(wantsToPlay, playReason)
            .setContentPositionMs(if (moving) PositionSupplier.getExtrapolating(now(), 1f) else PositionSupplier.getConstant(positionMs))
            .setRepeatMode(repeat)
            .setShuffleModeEnabled(shuffled)
            .setDeviceInfo(Remote)
            .setDeviceVolume(volume)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        setPosition(now(), moving && playWhenReady)
        wantsToPlay = playWhenReady
        playReason = Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
        settlesAt = SystemClock.elapsedRealtime() + SETTLE_MS
        val session = mediaSession
        when {
            session != null -> if (playWhenReady) connection.play(session) else connection.pause(session)
            // The song is still on its way to the TV with the old wish.
            phase == Player.STATE_BUFFERING -> if (loadJob?.isActive != true) start(index, positionMs)
        }
        return done()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        failures = 0
        if (phase == Player.STATE_IDLE && entries.isNotEmpty()) start(index, positionMs)
        return done()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        if (mediaItemIndex == C.INDEX_UNSET) return done()
        val target = if (positionMs == C.TIME_UNSET) 0L else positionMs
        val session = mediaSession
        failures = 0
        if (mediaItemIndex == index && session != null) {
            connection.seek(session, target)
            settlesAt = SystemClock.elapsedRealtime() + SETTLE_MS
            setPosition(target, moving)
        } else if (phase == Player.STATE_IDLE) {
            index = mediaItemIndex
            durationMs = null
            setPosition(target, false)
        } else start(mediaItemIndex, target)
        return done()
    }

    override fun handleSetMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        entries = mediaItems.map(::entry)
        failures = 0
        val at = if (startIndex == C.INDEX_UNSET) 0 else startIndex
        val from = if (startPositionMs == C.TIME_UNSET) 0L else startPositionMs
        if (phase == Player.STATE_IDLE || entries.isEmpty()) {
            loadJob?.cancel()
            mediaSession?.let { endedSession = it; connection.stop(it) }
            mediaSession = null
            index = at
            durationMs = null
            phase = Player.STATE_IDLE
            setPosition(from, false)
        } else start(at, from)
        return done()
    }

    override fun handleAddMediaItems(index: Int, mediaItems: MutableList<MediaItem>): ListenableFuture<*> =
        edit { it.addAll(index, mediaItems.map(::entry)) }

    override fun handleMoveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int): ListenableFuture<*> = edit {
        val moved = it.subList(fromIndex, toIndex).toList()
        it.subList(fromIndex, toIndex).clear()
        it.addAll(newIndex, moved)
    }

    override fun handleReplaceMediaItems(fromIndex: Int, toIndex: Int, mediaItems: MutableList<MediaItem>): ListenableFuture<*> = edit {
        // A song that only got other details keeps playing.
        val old = it.subList(fromIndex, toIndex).toList()
        it.subList(fromIndex, toIndex).clear()
        it.addAll(fromIndex, mediaItems.mapIndexed { i, item -> old.getOrNull(i)?.takeIf { e -> e.item.mediaId == item.mediaId }?.let { e -> Entry(e.uid, item) } ?: entry(item) })
    }

    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> = edit { it.subList(fromIndex, toIndex).clear() }

    /** Changes the queue. The song that plays goes on unless it was taken out itself. */
    private fun edit(change: (MutableList<Entry>) -> Unit): ListenableFuture<*> {
        val playing = entries.getOrNull(index)?.uid
        entries = entries.toMutableList().also(change)
        val now = entries.indexOfFirst { it.uid == playing }
        when {
            now >= 0 -> index = now
            entries.isEmpty() -> { mediaSession?.let(connection::stop); start(0, 0) }
            else -> index.coerceAtMost(entries.lastIndex).let { if (phase == Player.STATE_IDLE) { index = it; setPosition(0, false) } else start(it, 0) }
        }
        return done()
    }

    override fun handleSetRepeatMode(repeatMode: Int): ListenableFuture<*> {
        repeat = repeatMode
        return done()
    }

    /** There is no hidden second order here: shuffling really mixes the songs that are still to come. */
    override fun handleSetShuffleModeEnabled(shuffleModeEnabled: Boolean): ListenableFuture<*> {
        shuffled = shuffleModeEnabled
        if (shuffleModeEnabled) entries = entries.take(index + 1) + entries.drop(index + 1).shuffled()
        return done()
    }

    override fun handleStop(): ListenableFuture<*> {
        loadJob?.cancel()
        setPosition(now(), false)
        mediaSession?.let { endedSession = it; connection.stop(it) }
        mediaSession = null
        phase = Player.STATE_IDLE
        return done()
    }

    override fun handleSetDeviceVolume(deviceVolume: Int, flags: Int): ListenableFuture<*> {
        volume = deviceVolume.coerceIn(0, MAX_VOLUME)
        connection.setVolume(volume.toFloat() / MAX_VOLUME)
        return done()
    }

    override fun handleIncreaseDeviceVolume(flags: Int): ListenableFuture<*> = handleSetDeviceVolume(volume + 1, flags)
    override fun handleDecreaseDeviceVolume(flags: Int): ListenableFuture<*> = handleSetDeviceVolume(volume - 1, flags)

    override fun handleRelease(): ListenableFuture<*> {
        scope.cancel()
        wantsToPlay = false
        holdLocks()
        connection.close()
        relay.close()
        return Futures.immediateVoidFuture()
    }

    private fun done(): ListenableFuture<*> {
        // The base class reads the new state by itself after a command.
        holdLocks()
        return Futures.immediateVoidFuture()
    }

    private fun entry(item: MediaItem) = Entry(Any(), item)

    companion object {
        const val MAX_VOLUME = 20
        private const val SETTLE_MS = 2_000L
        private val Remote = DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE).setMinVolume(0).setMaxVolume(MAX_VOLUME).build()
        private val Commands = Player.Commands.Builder().addAll(
            Player.COMMAND_PLAY_PAUSE, Player.COMMAND_PREPARE, Player.COMMAND_STOP, Player.COMMAND_RELEASE,
            Player.COMMAND_SEEK_TO_DEFAULT_POSITION, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD, Player.COMMAND_SET_REPEAT_MODE, Player.COMMAND_SET_SHUFFLE_MODE,
            Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_TIMELINE, Player.COMMAND_GET_METADATA,
            Player.COMMAND_SET_MEDIA_ITEM, Player.COMMAND_CHANGE_MEDIA_ITEMS,
            Player.COMMAND_GET_DEVICE_VOLUME, Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS, Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS
        ).build()
    }
}
