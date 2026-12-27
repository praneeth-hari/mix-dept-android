package app.aeri.mobile.surface

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import app.aeri.mobile.data.AccentMode
import app.aeri.mobile.data.AppSettings
import app.aeri.mobile.data.ThemeMode
import app.aeri.mobile.ui.components.MixSlider
import app.aeri.mobile.ui.theme.ArtworkMood
import app.aeri.mobile.ui.theme.Mix
import app.aeri.mobile.ui.theme.MixTheme
import kotlinx.coroutines.delay
import kotlin.math.sin

/** Always dark, because it lies on a cover, and always in the colors of the song. */
@Composable
internal fun SurfaceTheme(settings: AppSettings, mood: ArtworkMood?, content: @Composable () -> Unit) =
    MixTheme(settings.copy(themeMode = ThemeMode.DARK, accentMode = AccentMode.ALBUM_ART), mood?.accent, content)

/** The cover's main color, made dark enough for white text on it. */
internal fun ArtworkMood?.deepColor(): Color {
    val base = this?.accent ?: this?.glow?.firstOrNull() ?: return Color(0xFF1C1820)
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(base.toArgb(), hsl)
    hsl[1] = hsl[1].coerceAtMost(0.75f)
    hsl[2] = hsl[2].coerceIn(0.16f, 0.30f)
    return Color(ColorUtils.HSLToColor(hsl))
}

internal fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** "0:37 ----o------ -1:12" */
@Composable
internal fun SurfaceSeek(now: NowPlaying, modifier: Modifier = Modifier) {
    var position by remember(now) { mutableLongStateOf(now.positionAt(SystemClock.elapsedRealtime())) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(now) {
        while (now.isPlaying) {
            delay(500)
            position = now.positionAt(SystemClock.elapsedRealtime())
        }
    }
    val length = now.durationMs.coerceAtLeast(1L)
    val fraction = dragging ?: (position.toFloat() / length).coerceIn(0f, 1f)
    val shown = (fraction * length).toLong()
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(clock(shown), Modifier.widthIn(min = 38.dp), color = Color.White.copy(alpha = 0.8f), style = Mix.type.labelMedium)
        MixSlider(
            fraction, { dragging = it },
            { dragging?.let { NowPlayingHub.commands?.seekTo((it * length).toLong()) }; dragging = null },
            Modifier.weight(1f).semantics { contentDescription = "Song position" }, enabled = now.durationMs > 0
        )
        Text("-" + clock(length - shown), Modifier.widthIn(min = 42.dp), color = Color.White.copy(alpha = 0.8f), style = Mix.type.labelMedium, textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}

/** Little moving bars. Drawn only eight times a second, because they may be on screen for hours. */
@Composable
internal fun SoundBars(moving: Boolean, color: Color, modifier: Modifier = Modifier) {
    var step by remember { mutableIntStateOf(0) }
    val still = Mix.reducedMotion || !moving
    LaunchedEffect(still) {
        while (!still) {
            delay(125)
            step++
        }
    }
    Canvas(modifier) {
        val count = 4
        val bar = size.width / (count * 2 - 1)
        repeat(count) { i ->
            val level = if (still) 0.3f else 0.62f + 0.38f * sin(step * (0.55f + i * 0.23f) + i * 1.9f)
            val h = (size.height * level).coerceAtLeast(bar)
            drawRoundRect(color, Offset(i * bar * 2, (size.height - h) / 2), Size(bar, h), CornerRadius(bar / 2))
        }
    }
}
