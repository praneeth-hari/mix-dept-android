package app.aeri.mobile.playback

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import app.aeri.mobile.audio.SoundProcessor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

val MusicAudio: AudioAttributes = AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).setUsage(C.USAGE_MEDIA).build()

/** A player with its own sound chain. */
@OptIn(UnstableApi::class)
class Deck(val player: ExoPlayer, val sound: SoundProcessor)

/**
 * Lets two songs overlap, like a DJ with two decks. The next song starts on the second deck, which
 * then takes over the whole queue, while the first deck only plays its own song to the end.
 */
@OptIn(UnstableApi::class)
class Crossfader(private val createDeck: () -> Deck, private val takeOver: (Deck) -> Unit) {
    private var spare: Deck? = null
    private var prepared: MediaItem? = null
    private var outgoing: Deck? = null
    private var startedAt = 0L
    private var lengthMs = 1L

    val isOverlapping: Boolean get() = outgoing != null

    /** Call often while music plays. Returns the volume the playing deck should have, from 0 to 1. */
    fun tick(deck: Deck, seconds: Int, allowed: Boolean, outgoingLimit: Float): Float {
        outgoing?.let { old ->
            val done = (SystemClock.elapsedRealtime() - startedAt).toFloat() / lengthMs
            if (done >= 1f || old.player.playbackState == Player.STATE_ENDED) {
                finish()
                return 1f
            }
            // This pair of curves keeps the loudness even while both songs are heard.
            old.player.volume = cos(done * PI / 2).toFloat() * outgoingLimit
            return sin(done * PI / 2).toFloat()
        }
        val player = deck.player
        val next = if (allowed && seconds > 0) nextItem(player) else null
        if (next == null || player.duration <= 0) {
            forget()
            return 1f
        }
        val left = ((player.duration - player.currentPosition) / player.playbackParameters.speed).toLong()
        val length = PlaybackRules.crossfadeMs(seconds, player.duration, next.toTrack()?.durationSec)
        if (left > length + PREPARE_AHEAD_MS) {
            forget()
            return 1f
        }
        if (prepared != next) prepare(next)
        if (left in MIN_OVERLAP_MS..length && spare?.player?.playbackState == Player.STATE_READY) {
            overlap(deck, left)
            return 0f
        }
        return 1f
    }

    /** Ends an overlap at once: the listener paused, skipped or moved within the song. */
    fun finish() {
        val old = outgoing ?: return
        outgoing = null
        empty(old)
        spare = old
    }

    /** Drops a next song that was prepared but will not be needed. */
    fun forget() {
        if (prepared == null) return
        prepared = null
        spare?.let(::empty)
    }

    fun release() {
        outgoing?.player?.release()
        spare?.player?.release()
        outgoing = null
        spare = null
    }

    private fun nextItem(player: ExoPlayer): MediaItem? {
        val index = player.nextMediaItemIndex
        if (index == C.INDEX_UNSET || index == player.currentMediaItemIndex || player.repeatMode == Player.REPEAT_MODE_ONE) return null
        val next = player.getMediaItemAt(index)
        // A long track may continue where it was left, which cannot be known yet.
        val long = (next.toTrack()?.durationSec ?: 0) * 1000L >= PlaybackRules.LONG_TRACK_MS
        return next.takeIf { it.videoId == null && player.currentMediaItem?.videoId == null && !long }
    }

    private fun prepare(item: MediaItem) {
        val deck = spare ?: createDeck().also { spare = it }
        prepared = item
        deck.player.run {
            volume = 0f
            playWhenReady = false
            setMediaItem(item)
            prepare()
        }
    }

    private fun overlap(old: Deck, left: Long) {
        val new = spare ?: return
        val from = old.player
        val to = new.player
        val index = from.nextMediaItemIndex
        val items = (0 until from.mediaItemCount).map(from::getMediaItemAt)
        val order = playOrder(from)
        to.addMediaItems(0, items.take(index))
        to.addMediaItems(items.drop(index + 1))
        to.repeatMode = from.repeatMode
        to.setShuffleOrder(DefaultShuffleOrder(order, order.size.toLong()))
        to.shuffleModeEnabled = from.shuffleModeEnabled
        to.trackSelectionParameters = from.trackSelectionParameters

        // Only one player may hold the phone's audio focus, or they would pause each other.
        from.setAudioAttributes(MusicAudio, false)
        to.setAudioAttributes(MusicAudio, true)
        to.play()

        spare = null
        prepared = null
        outgoing = old
        startedAt = SystemClock.elapsedRealtime()
        lengthMs = left.coerceAtLeast(1L)
        takeOver(new)
        // Without followers the old deck simply ends.
        from.repeatMode = Player.REPEAT_MODE_OFF
        val current = from.currentMediaItemIndex
        from.removeMediaItems(current + 1, from.mediaItemCount)
        from.removeMediaItems(0, current)
    }

    /** The songs' places in the order they play while shuffled. */
    fun playOrder(player: Player): IntArray {
        val timeline = player.currentTimeline
        val order = ArrayList<Int>()
        var i = timeline.getFirstWindowIndex(true)
        while (i != C.INDEX_UNSET && order.size < timeline.windowCount) {
            order += i
            i = timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, true)
        }
        return order.toIntArray()
    }

    private fun empty(deck: Deck) = deck.player.run {
        stop()
        clearMediaItems()
        playWhenReady = false
        setAudioAttributes(MusicAudio, false)
    }

    private companion object {
        const val PREPARE_AHEAD_MS = 12_000L
        const val MIN_OVERLAP_MS = 400L
    }
}
