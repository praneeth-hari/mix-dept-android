package app.aeri.mobile.playback

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Playback state that Media3 has no command for. The service and the UI share a process, and the
 * service enforces these, so they keep working after the app is closed.
 */
object PlaybackControls {
    val abLoop = MutableStateFlow<AbLoop?>(null)

    /** [SystemClock.elapsedRealtime] at which playback should stop. */
    val sleepDeadline = MutableStateFlow<Long?>(null)
    val sleepAtTrackEnd = MutableStateFlow(false)

    fun sleepIn(minutes: Int) {
        sleepAtTrackEnd.value = false
        sleepDeadline.value = SystemClock.elapsedRealtime() + minutes * 60_000L
    }

    fun sleepAfterTrack() {
        sleepDeadline.value = null
        sleepAtTrackEnd.value = true
    }

    fun cancelSleep() {
        sleepDeadline.value = null
        sleepAtTrackEnd.value = false
    }
}
