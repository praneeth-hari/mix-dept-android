package app.aeri.mobile.surface

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.aeri.mobile.MainActivity
import app.aeri.mobile.data.AppSettings
import app.aeri.mobile.ui.components.Artwork
import app.aeri.mobile.ui.components.MixIconButton
import app.aeri.mobile.ui.components.pressable
import app.aeri.mobile.ui.theme.Mix
import app.aeri.mobile.ui.theme.rememberArtworkMood
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Small around the camera, a line with the title when the song changes, or the whole player. */
enum class IslandMode { SMALL, TITLE, OPEN }

/** Where the island goes on this screen, in dp. */
data class IslandPlace(val screenWidth: Float, val cameraCenterY: Float, val cameraBottom: Float, val statusBar: Float) {
    /** Height of the small pill, whose middle is the camera. */
    val top: Float get() = (cameraCenterY - SMALL_HEIGHT / 2).coerceAtLeast(3f)

    fun size(mode: IslandMode): DpSize = when (mode) {
        IslandMode.SMALL -> DpSize(168.dp, smallHeight.dp)
        IslandMode.TITLE -> DpSize((screenWidth - 96f).coerceAtMost(300f).dp, (contentTop + 40f).dp)
        IslandMode.OPEN -> DpSize((screenWidth - 16f).coerceAtMost(420f).dp, (contentTop + 176f).dp)
    }

    /**
     * Android gives every tap inside the status bar to the status bar, so the pill hangs out a
     * little below it, and [touchHeight] adds some room for the finger.
     */
    val smallHeight: Float get() = maxOf(SMALL_HEIGHT, statusBar + 6f - top)
    val touchHeight: Float get() = maxOf(smallHeight, statusBar + 20f - top)

    /** First row under the camera and the status bar, measured from the top of the island. */
    val contentTop: Float get() = maxOf(cameraBottom - top, statusBar - top, SMALL_HEIGHT - 6f)

    companion object {
        const val SMALL_HEIGHT = 36f

        /** [camera] is the cutout at the top of the screen, if there is one near the middle. */
        fun of(screenWidthPx: Int, statusBarPx: Int, camera: Rect?, density: Float): IslandPlace {
            val middle = camera?.takeIf { it.top <= statusBarPx && it.width() < screenWidthPx / 2 && kotlin.math.abs(it.centerX() - screenWidthPx / 2) < screenWidthPx / 6 }
            val center = middle?.exactCenterY() ?: (statusBarPx / 2f)
            val bottom = middle?.bottom ?: statusBarPx
            return IslandPlace(screenWidthPx / density, center / density, bottom / density, statusBarPx / density)
        }
    }
}

/** The window around the camera. It lies over other apps, so it needs that permission. */
@SuppressLint("ViewConstructor")
internal class Island(base: Context, private val settings: () -> AppSettings) : LifecycleOwner, SavedStateRegistryOwner {
    private val context: Context = base.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).let { display ->
        val onScreen = base.createDisplayContext(display)
        if (Build.VERSION.SDK_INT >= 30) onScreen.createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null) else onScreen
    }
    private val windows = context.getSystemService(WindowManager::class.java)
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    private var mode by mutableStateOf(IslandMode.SMALL)
    /** Grows with every touch, which starts the time until the island closes again. */
    private var touches by mutableIntStateOf(0)
    private var root: FrameLayout? = null
    private var fullScreen = false
    private lateinit var place: IslandPlace

    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry get() = saved.savedStateRegistry

    init {
        saved.performRestore(null)
    }

    val isShown get() = root != null

    fun show() {
        // There is no room for it beside a sideways camera, and that is how people watch videos.
        if (sideways()) return hide()
        if (root != null) return
        place = findPlace()
        mode = IslandMode.SMALL
        val view = object : FrameLayout(context) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (event.action == MotionEvent.ACTION_OUTSIDE) {
                    mode = IslandMode.SMALL
                    return true
                }
                touches++
                return super.dispatchTouchEvent(event)
            }

            override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
                // Full-screen videos and games hide the status bar, and then want the whole screen.
                if (Build.VERSION.SDK_INT >= 30) {
                    val covered = !insets.isVisible(WindowInsets.Type.statusBars())
                    if (covered != fullScreen) {
                        fullScreen = covered
                        alpha = if (covered) 0f else 1f
                        post { resize(windowSize(mode)) }
                    }
                }
                return super.onApplyWindowInsets(insets)
            }
        }
        fullScreen = false
        view.setViewTreeLifecycleOwner(this)
        view.setViewTreeSavedStateRegistryOwner(this)
        view.addView(ComposeView(context).apply { setContent { IslandContent() } })
        try {
            windows.addView(view, layout(windowSize(IslandMode.SMALL)))
        } catch (_: WindowManager.BadTokenException) {
            // The permission was taken away a moment ago.
            return
        }
        root = view
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun hide() {
        val view = root ?: return
        root = null
        registry.currentState = Lifecycle.State.CREATED
        windows.removeViewImmediate(view)
    }

    private fun sideways(): Boolean =
        if (Build.VERSION.SDK_INT >= 30) windows.maximumWindowMetrics.bounds.let { it.width() > it.height() }
        else context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun windowSize(mode: IslandMode): DpSize =
        place.size(mode).let { if (mode == IslandMode.SMALL) it.copy(height = place.touchHeight.dp) else it }

    private fun resize(size: DpSize) {
        val view = root ?: return
        windows.updateViewLayout(view, layout(size))
    }

    private fun layout(size: DpSize): WindowManager.LayoutParams {
        val density = context.resources.displayMetrics.density
        return WindowManager.LayoutParams(
            (size.width.value * density).roundToInt(), (size.height.value * density).roundToInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                (if (fullScreen) WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0),
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (place.top * density).roundToInt()
            title = "MIX DEPT island"
            if (Build.VERSION.SDK_INT >= 30) {
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    @SuppressLint("InternalInsetResource", "DiscouragedApi")
    private fun findPlace(): IslandPlace {
        val metrics = context.resources.displayMetrics
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        var bar = if (id != 0) context.resources.getDimensionPixelSize(id) else (24 * metrics.density).roundToInt()
        var width = metrics.widthPixels
        var cutouts: List<Rect> = emptyList()
        if (Build.VERSION.SDK_INT >= 30) {
            val window = windows.maximumWindowMetrics
            width = window.bounds.width()
            window.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top.takeIf { it > 0 }?.let { bar = it }
            cutouts = window.windowInsets.displayCutout?.boundingRects.orEmpty()
        } else if (Build.VERSION.SDK_INT == 29) {
            @Suppress("DEPRECATION")
            cutouts = windows.defaultDisplay.cutout?.boundingRects.orEmpty()
        }
        return IslandPlace.of(width, bar, cutouts.firstOrNull { it.top < bar }, metrics.density)
    }

    @Composable
    private fun IslandContent() {
        var last by remember { mutableStateOf(NowPlayingHub.state.value) }
        LaunchedEffect(Unit) { NowPlayingHub.state.collect { if (it != null) last = it } }
        val now = last ?: return
        val mood = rememberArtworkMood(now.track.thumbUrl)
        SurfaceTheme(settings(), mood) {
            var firstSong by remember { mutableStateOf<String?>(now.track.id) }
            LaunchedEffect(now.track.id) {
                if (firstSong == now.track.id) return@LaunchedEffect
                firstSong = null
                if (mode == IslandMode.SMALL) {
                    mode = IslandMode.TITLE
                    delay(4_000)
                    if (mode == IslandMode.TITLE) mode = IslandMode.SMALL
                }
            }
            LaunchedEffect(mode, touches) {
                if (mode == IslandMode.OPEN) {
                    delay(8_000)
                    mode = IslandMode.SMALL
                }
            }

            val target = place.size(mode)
            // The window has the larger size while the island grows or shrinks inside of it.
            LaunchedEffect(mode) {
                if (mode == IslandMode.SMALL) delay(450)
                resize(windowSize(mode))
            }
            val still = Mix.reducedMotion
            val width by animateDpAsState(target.width, if (still) snap() else spring(0.82f, 420f), label = "width")
            val height by animateDpAsState(target.height, if (still) snap() else spring(0.82f, 420f), label = "height")
            val corner by animateDpAsState(if (mode == IslandMode.OPEN) 34.dp else 18.dp, label = "corner")
            val color by animateColorAsState(mood.deepColor(), tween(600), label = "color")
            val opens = if (mode == IslandMode.OPEN) Modifier else Modifier.pointerInput(Unit) { detectTapGestures { mode = IslandMode.OPEN } }
            Box(Modifier.fillMaxSize().then(opens), contentAlignment = Alignment.TopCenter) {
                Box(
                    Modifier.size(width, height).clip(RoundedCornerShape(corner))
                        // Black at the top, so the camera disappears in it.
                        .background(Brush.verticalGradient(0f to Color.Black, (if (mode == IslandMode.OPEN) 0.22f else 0.55f) to Color.Black, 1f to color))
                        .then(if (mode == IslandMode.OPEN) Modifier else Modifier.semantics(mergeDescendants = true) {
                            contentDescription = "Music island"
                            onClick("Open") { mode = IslandMode.OPEN; true }
                        })
                ) {
                    AnimatedContent(mode, transitionSpec = { fadeIn(tween(180, 60)) togetherWith fadeOut(tween(90)) }, label = "island") { shown ->
                        when (shown) {
                            IslandMode.SMALL -> Small(now)
                            IslandMode.TITLE -> Title(now)
                            IslandMode.OPEN -> Open(now)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Small(now: NowPlaying) {
        Row(Modifier.fillMaxWidth().height(IslandPlace.SMALL_HEIGHT.dp).padding(start = 6.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Artwork(now.track.thumbUrl, Modifier.size(24.dp), px = 96, shape = CircleShape)
            SoundBars(now.isPlaying, Mix.colors.accent, Modifier.size(18.dp, 14.dp))
        }
    }

    @Composable
    private fun Title(now: NowPlaying) {
        Column(Modifier.fillMaxWidth()) {
            Small(now)
            Spacer(Modifier.height((place.contentTop - IslandPlace.SMALL_HEIGHT).coerceAtLeast(0f).dp))
            Text(
                "${now.track.title}  ·  ${now.track.artist}", Modifier.fillMaxWidth().padding(horizontal = 18.dp), color = Color.White, style = Mix.type.titleSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }

    @Composable
    private fun Open(now: NowPlaying) {
        val commands = NowPlayingHub.commands
        Column(Modifier.fillMaxSize().padding(start = 18.dp, end = 18.dp, top = (place.contentTop + 2f).dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).semantics { contentDescription = "Open MIX DEPT" }.pressable(::openApp), verticalAlignment = Alignment.CenterVertically) {
                    Artwork(now.track.thumbUrl, Modifier.size(58.dp), px = 226, shape = RoundedCornerShape(14.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(now.track.title, style = Mix.type.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(now.track.artist, style = Mix.type.bodyMedium, color = Color.White.copy(alpha = 0.72f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                MixIconButton(
                    if (now.liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (now.liked) "Remove from Liked" else "Add to Liked",
                    { commands?.toggleLike() }, size = 22.dp, tint = if (now.liked) Mix.colors.accent else Color.White
                )
            }
            SurfaceSeek(now)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Round(Icons.Rounded.SkipPrevious, "Previous song", 48.dp) { commands?.previous() }
                Spacer(Modifier.size(18.dp))
                Round(if (now.isActive) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (now.isActive) "Pause" else "Play", 56.dp) { commands?.togglePlay() }
                Spacer(Modifier.size(18.dp))
                Round(Icons.Rounded.SkipNext, "Next song", 48.dp, now.hasNext) { commands?.next() }
            }
        }
    }

    @Composable
    private fun Round(icon: ImageVector, name: String, size: Dp, enabled: Boolean = true, onClick: () -> Unit) {
        Box(Modifier.size(size).clip(CircleShape).background(Color.White.copy(alpha = if (enabled) 0.18f else 0.07f)), contentAlignment = Alignment.Center) {
            MixIconButton(icon, name, onClick, enabled = enabled, size = size * 0.55f, tint = Color.White.copy(alpha = if (enabled) 1f else 0.4f))
        }
    }

    private fun openApp() {
        mode = IslandMode.SMALL
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }
}
