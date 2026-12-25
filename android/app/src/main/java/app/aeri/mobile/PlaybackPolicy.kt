package app.aeri.mobile

import androidx.media3.common.MimeTypes
import kotlin.math.min

enum class PlaybackFailureAction {
    SWITCH_TO_HLS,
    RETRY_WITH_INVALIDATION,
    RETRY_TRANSIENT,
    FATAL
}

object PlaybackPolicy {
    const val DEFAULT_MAX_RETRIES = 3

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
