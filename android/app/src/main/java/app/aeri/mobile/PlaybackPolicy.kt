package app.aeri.mobile

import androidx.media3.common.MimeTypes
import kotlin.math.abs
import kotlin.math.min

enum class PlaybackFailureAction {
    SWITCH_TO_HLS,
    RETRY_WITH_INVALIDATION,
    RETRY_TRANSIENT,
    FATAL
}

/**
 * Counts refused (403) attempts at a track. Reaching the ready state does not reset it, because the
 * start of a track can come from the cache; only another track or real progress does.
 */
class RefusalCounter {
    private var trackId: String? = null
    private var positionMs = 0L
    private var count = 0

    /** Returns how many attempts at this spot were refused before this one. */
    fun next(trackId: String, positionMs: Long): Int {
        if (trackId != this.trackId || abs(positionMs - this.positionMs) >= PROGRESS_MS) count = 0
        this.trackId = trackId
        this.positionMs = positionMs
        return count++
    }

    /** After giving up, so the listener can try again by hand. */
    fun reset() {
        count = 0
    }

    private companion object {
        const val PROGRESS_MS = 10_000L
    }
}

object PlaybackPolicy {
    const val DEFAULT_MAX_RETRIES = 3

    /** A refused address stays refused, so loading it again only delays getting a new one. */
    fun mayRepeatRequest(httpStatusCode: Int?): Boolean = httpStatusCode != 403

    fun resolveTargetMimeType(isHls: Boolean): String? =
        if (isHls) MimeTypes.APPLICATION_M3U8 else null

    fun backoffDelayMs(
        attempt: Int,
        baseDelayMs: Long = 500L,
        maxDelayMs: Long = 4000L
    ): Long {
        val safeAttempt = attempt.coerceAtLeast(0)
        val factor = 1L shl safeAttempt.coerceAtMost(10)
        return min(baseDelayMs * factor, maxDelayMs)
    }

    fun classifyPlaybackError(
        isHlsCached: Boolean,
        alreadyHls: Boolean,
        httpStatusCode: Int?,
        isNetworkIo: Boolean,
        attempt: Int,
        maxRetries: Int = DEFAULT_MAX_RETRIES,
        isWifiOnlyBlocked: Boolean = false
    ): PlaybackFailureAction {
        if (isWifiOnlyBlocked) {
            return PlaybackFailureAction.FATAL
        }
        if (isHlsCached && !alreadyHls) {
            return PlaybackFailureAction.SWITCH_TO_HLS
        }
        if (attempt >= maxRetries) {
            return PlaybackFailureAction.FATAL
        }
        if (httpStatusCode == 403 || httpStatusCode == 410 || httpStatusCode == 404) {
            return PlaybackFailureAction.RETRY_WITH_INVALIDATION
        }
        if (httpStatusCode != null && httpStatusCode in 500..599) {
            return PlaybackFailureAction.RETRY_TRANSIENT
        }
        if (isNetworkIo) {
            return PlaybackFailureAction.RETRY_TRANSIENT
        }
        return PlaybackFailureAction.FATAL
    }
}
