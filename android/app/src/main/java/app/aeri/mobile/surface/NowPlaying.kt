package app.aeri.mobile.surface

import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import app.aeri.mobile.Track
import app.aeri.mobile.ui.theme.artworkUrl
import kotlinx.coroutines.flow.MutableStateFlow

/** What the lock screen player and the island show. */
data class NowPlaying(
    val track: Track,
    val isPlaying: Boolean,
    /** Playing, or about to as soon as enough has loaded. */
    val isActive: Boolean,
    val liked: Boolean,
    val hasNext: Boolean,
    /** Position when this was made. The clock runs on from there while [isPlaying]. */
    val positionMs: Long,
    val durationMs: Long,
    val takenAt: Long = SystemClock.elapsedRealtime()
) {
    fun positionAt(now: Long): Long = (positionMs + if (isPlaying) (now - takenAt).coerceAtLeast(0) else 0L).coerceIn(0L, durationMs.coerceAtLeast(0L))
}

interface PlaybackCommands {
    fun togglePlay()
    fun next()
    fun previous()
    fun seekTo(ms: Long)
    fun toggleLike()
}

/** The playback service tells here what plays, for everything the app shows outside of its own screens. */
object NowPlayingHub {
    val state = MutableStateFlow<NowPlaying?>(null)

    /** Null while the service is not running. */
    @Volatile var commands: PlaybackCommands? = null

    /** The cast button on the lock screen was tapped: the app opens its list of TVs and speakers. */
    val castAsked = MutableStateFlow(false)

    /** How many of the app's own screens are visible. The island only shows over other apps. */
    val visibleScreens = MutableStateFlow(0)
}

/** Loads covers large enough to fill the whole media card of the notification. */
@OptIn(UnstableApi::class)
class LargeCoverLoader(private val loader: BitmapLoader) : BitmapLoader by loader {
    override fun loadBitmap(uri: Uri) = loader.loadBitmap(if (uri.scheme == "https") Uri.parse(artworkUrl(uri.toString(), 720)) else uri)
}
