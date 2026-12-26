package app.aeri.mobile.domain

import app.aeri.mobile.Track

/** One finished listen of one track. */
data class FinishedPlay(
    val track: Track,
    val startedAtMs: Long,
    val listenedMs: Long,
    val counted: Boolean,
    val skipped: Boolean
) {
    /** Accidental taps of a second or two are not history. */
    val isWorthKeeping: Boolean get() = listenedMs >= PlayRules.MIN_KEPT_MS || (skipped && listenedMs >= 1_000L)
}

/**
 * What counts as a play:
 * - the track is at least 30 seconds long (or its length is unknown), and
 * - it was heard for half its length or 4 minutes, whichever is shorter (30 seconds if unknown).
 *
 * A skip is moving to another track by hand after hearing less than 30 seconds, unless that
 * already made it a play.
 */
object PlayRules {
    const val MIN_KEPT_MS = 5_000L
    const val MIN_TRACK_MS = 30_000L
    const val MAX_NEEDED_MS = 240_000L
    const val SKIP_BEFORE_MS = 30_000L

    fun isCounted(listenedMs: Long, durationMs: Long): Boolean = when {
        durationMs <= 0L -> listenedMs >= MIN_TRACK_MS
        durationMs < MIN_TRACK_MS -> false
        else -> listenedMs >= minOf(durationMs / 2, MAX_NEEDED_MS)
    }

    fun isSkipped(listenedMs: Long, durationMs: Long, movedOnByHand: Boolean): Boolean =
        movedOnByHand && listenedMs < SKIP_BEFORE_MS && !isCounted(listenedMs, durationMs)
}

/** Measures time actually heard, so seeking forward or pausing never inflates history. */
class PlayTracker(
    private val monotonicMs: () -> Long,
    private val wallClockMs: () -> Long
) {
    private var track: Track? = null
    private var startedAtMs = 0L
    private var listenedMs = 0L
    private var playingSinceMs: Long? = null
    private var durationMs = 0L

    val isIdle: Boolean get() = track == null

    fun setDuration(ms: Long) {
        if (ms > 0L) durationMs = ms
    }

    fun setPlaying(playing: Boolean) {
        val now = monotonicMs()
        playingSinceMs?.let { listenedMs += (now - it).coerceAtLeast(0L) }
        playingSinceMs = if (playing && track != null) now else null
    }

    /** Ends the current listen and starts one for [next], which may be the same track on repeat. */
    fun moveTo(next: Track?, movedOnByHand: Boolean): FinishedPlay? {
        val wasPlaying = playingSinceMs != null
        setPlaying(false)
        val finished = track?.let {
            FinishedPlay(
                track = it,
                startedAtMs = startedAtMs,
                listenedMs = listenedMs,
                counted = PlayRules.isCounted(listenedMs, durationMs),
                skipped = PlayRules.isSkipped(listenedMs, durationMs, movedOnByHand)
            )
        }
        track = next
        startedAtMs = wallClockMs()
        listenedMs = 0L
        durationMs = (next?.durationSec ?: 0) * 1000L
        setPlaying(wasPlaying && next != null)
        return finished
    }
}
