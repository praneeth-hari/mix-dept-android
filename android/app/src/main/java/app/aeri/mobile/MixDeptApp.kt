package app.aeri.mobile

import android.app.Application
import app.aeri.mobile.data.LibraryRepository
import app.aeri.mobile.data.SettingsDataStore
import app.aeri.mobile.lyrics.LrcLibProvider
import app.aeri.mobile.lyrics.LyricsRepository
import app.aeri.mobile.lyrics.SavedLyricsProvider
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/** Owns the objects that the view models and the playback service share. */
class MixDeptApp : Application(), ImageLoaderFactory {
    /** For writes that must finish even if a screen or the service goes away. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val library by lazy { LibraryRepository(this) }
    val settings by lazy { SettingsDataStore(this) }
    val messages = Messages()
    val savedLyrics by lazy { SavedLyricsProvider(this) }
    val lyrics by lazy { LyricsRepository(listOf(savedLyrics, LrcLibProvider())) }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.2).build() }
        .diskCache {
            DiskCache.Builder().directory(cacheDir.resolve("artwork")).maxSizeBytes(96L * 1024 * 1024).build()
        }
        .respectCacheHeaders(false)
        .build()
}

val Application.mixDept: MixDeptApp get() = this as MixDeptApp

data class UiMessage(
    val text: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null
)

/** Short notes shown at the bottom of the screen, optionally with an undo. */
class Messages {
    private val _flow = MutableSharedFlow<UiMessage>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val flow: SharedFlow<UiMessage> = _flow

    fun show(text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
        _flow.tryEmit(UiMessage(text, actionLabel, onAction))
    }

    fun undoable(text: String, undo: () -> Unit) = show(text, "Undo", undo)
}

/** Turns core and network errors into something a listener can act on. */
fun friendlyError(error: Throwable): String {
    val raw = error.message.orEmpty()
    return when {
        listOf("dns", "sending request", "connect", "Unable to resolve", "No internet").any { raw.contains(it, true) } ->
            "Can't reach YouTube Music. Check your connection and try again."
        raw.contains("timed out", true) || raw.contains("timeout", true) ->
            "YouTube Music took too long to answer. Try again."
        raw.contains("Wi-Fi-only", true) -> "Wi-Fi only streaming is on, and you're not on Wi-Fi."
        raw.contains("LOGIN_REQUIRED") -> "YouTube asks for a sign-in to play this track."
        raw.contains("UNPLAYABLE") -> "This track isn't available to stream."
        else -> "Something went wrong. Try again."
    }
}
