package app.aeri.mobile.playback

import androidx.media3.common.Player

/** Repeats part of a track. [endMs] is null while only the start has been marked. */
data class AbLoop(val trackId: String, val startMs: Long, val endMs: Long? = null) {
    fun shouldJumpBack(positionMs: Long): Boolean = endMs != null && positionMs >= endMs

    companion object {
        const val MIN_LENGTH_MS = 1_000L
    }
}

/** First tap marks the start, second the end, third clears it. */
fun AbLoop?.next(trackId: String, positionMs: Long): AbLoop? = when {
    this == null || this.trackId != trackId -> AbLoop(trackId, positionMs)
    endMs == null && positionMs - startMs >= AbLoop.MIN_LENGTH_MS -> copy(endMs = positionMs)
    endMs == null -> AbLoop(trackId, positionMs)
    else -> null
}

object PlaybackRules {
    const val LONG_TRACK_MS = 20 * 60_000L
    private const val RESUME_AFTER_MS = 30_000L
    private const val RESUME_BEFORE_END_MS = 60_000L
    const val SLEEP_FADE_MS = 10_000L

    /** Volume for a fade in at the start and out at the end. Short tracks fade over less time. */
    fun fadeVolume(positionMs: Long, durationMs: Long, fadeMs: Long): Float {
        if (fadeMs <= 0L || durationMs <= 0L) return 1f
        val length = minOf(fadeMs, durationMs / 4).coerceAtLeast(1L)
        val fadeIn = positionMs.toFloat() / length
        val fadeOut = (durationMs - positionMs).toFloat() / length
        return minOf(fadeIn, fadeOut, 1f).coerceIn(0f, 1f)
    }

    /** How long two songs overlap: never more than a third of either one. */
    fun crossfadeMs(seconds: Int, durationMs: Long, nextSec: Int?): Long =
        minOf(seconds * 1000L, durationMs / 3, nextSec?.takeIf { it > 0 }?.let { it * 1000L / 3 } ?: Long.MAX_VALUE)

    fun sleepVolume(remainingMs: Long): Float = (remainingMs.toFloat() / SLEEP_FADE_MS).coerceIn(0f, 1f)

    /** Where to continue a long track, or null to start from the beginning. */
    fun resumePosition(savedMs: Long?, durationMs: Long): Long? =
        savedMs?.takeIf {
            durationMs >= LONG_TRACK_MS && it >= RESUME_AFTER_MS && it <= durationMs - RESUME_BEFORE_END_MS
        }

    /** True when similar tracks should be added so the music does not stop. */
    fun shouldExtendQueue(
        enabled: Boolean,
        isLocal: Boolean,
        repeatMode: Int,
        shuffled: Boolean,
        hasNext: Boolean,
        index: Int,
        count: Int
    ): Boolean {
        if (!enabled || isLocal || repeatMode != Player.REPEAT_MODE_OFF || count == 0) return false
        return if (shuffled) !hasNext else count - 1 - index <= 1
    }
}
