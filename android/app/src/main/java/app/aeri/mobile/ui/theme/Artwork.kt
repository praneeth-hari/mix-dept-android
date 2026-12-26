package app.aeri.mobile.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Google's image host serves any size on request; the catalogue only lists small ones. */
fun artworkUrl(url: String, px: Int): String = SIZE_SUFFIX.replace(url) { "=w$px-h$px-l90-rj" }

private val SIZE_SUFFIX = Regex("=w\\d+-h\\d+[^/?]*$")

@Immutable
data class ArtworkMood(val blurred: Bitmap, val accent: Color?, val glow: List<Color>)

/** Colours and a soft backdrop for a cover. Null while loading or when there is no artwork. */
@Composable
fun rememberArtworkMood(url: String?): ArtworkMood? {
    val context = LocalContext.current
    val mood by produceState<ArtworkMood?>(null, url) {
        value = if (url.isNullOrBlank()) null else loadMood(context, url)
    }
    return mood
}

private suspend fun loadMood(context: Context, url: String): ArtworkMood? {
    val request = ImageRequest.Builder(context)
        .data(artworkUrl(url, 226))
        .size(96)
        .allowHardware(false)
        .build()
    val drawable = (context.imageLoader.execute(request) as? SuccessResult)?.drawable ?: return null
    return withContext(Dispatchers.Default) {
        val source = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, 96, 96)
        drawable.draw(android.graphics.Canvas(source))
        val palette = Palette.from(source).generate()
        val swatches = listOfNotNull(
            palette.vibrantSwatch, palette.lightVibrantSwatch, palette.darkVibrantSwatch,
            palette.dominantSwatch, palette.mutedSwatch
        ).map { it.rgb }
        val accent = swatches.firstOrNull(Accent::isColorful)
        val glow = (swatches + swatches).take(3).map { Color(it) }
        ArtworkMood(softBlur(Bitmap.createScaledBitmap(source, 32, 32, true)), accent?.let { Color(it) }, glow)
    }
}

/**
 * Blurs a tiny bitmap that is then stretched over the screen. It costs almost nothing and looks
 * the same on every Android version, unlike RenderEffect, which needs Android 12.
 */
private fun softBlur(bitmap: Bitmap): Bitmap {
    val w = bitmap.width
    val h = bitmap.height
    var pixels = IntArray(w * h).also { bitmap.getPixels(it, 0, w, 0, 0, w, h) }
    repeat(2) {
        for (vertical in listOf(false, true)) {
            val out = IntArray(w * h)
            for (y in 0 until h) for (x in 0 until w) {
                var r = 0
                var g = 0
                var b = 0
                for (d in -3..3) {
                    val sx = if (vertical) x else (x + d).coerceIn(0, w - 1)
                    val sy = if (vertical) (y + d).coerceIn(0, h - 1) else y
                    val p = pixels[sy * w + sx]
                    r += p shr 16 and 0xFF
                    g += p shr 8 and 0xFF
                    b += p and 0xFF
                }
                out[y * w + x] = (0xFF shl 24) or (r / 7 shl 16) or (g / 7 shl 8) or (b / 7)
            }
            pixels = out
        }
    }
    return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
}

/**
 * The scene behind a screen: the current cover, blurred, under a scrim that keeps text readable.
 * [strength] is how much of the cover shows through; [alive] adds slow light on Android 13+.
 */
@Composable
fun ArtworkBackdrop(mood: ArtworkMood?, strength: Float, alive: Boolean, modifier: Modifier = Modifier) {
    val colors = Mix.colors
    Box(modifier.fillMaxSize().background(colors.background)) {
        Crossfade(mood, animationSpec = tween(if (Mix.reducedMotion) 0 else 700), label = "backdrop") { current ->
            if (current != null) Box(Modifier.fillMaxSize()) {
                val image = remember(current) { current.blurred.asImageBitmap() }
                Image(
                    image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.High,
                    // Dark covers turn a light page grey, so light mode uses less of them.
                    alpha = if (colors.isDark) strength else strength * 0.6f,
                    modifier = Modifier.fillMaxSize()
                )
                if (alive && !Mix.reducedMotion && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    DriftingLight(current.glow)
                }
            }
        }
        val scrim = colors.background
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to scrim.copy(alpha = 0.35f),
                    0.45f to scrim.copy(alpha = 0.58f),
                    1f to scrim.copy(alpha = 0.90f)
                )
            )
        )
    }
}

private const val LIGHT_SHADER = """
    uniform float2 size;
    uniform float time;
    layout(color) uniform half4 a;
    layout(color) uniform half4 b;
    layout(color) uniform half4 c;

    half glow(float2 p, float2 center, float reach) {
        return half(exp(-dot(p - center, p - center) / (reach * reach)));
    }

    half4 main(float2 at) {
        float2 p = at / size.x;
        float tall = size.y / size.x;
        half ga = glow(p, float2(0.30 + 0.22 * sin(time * 0.31), tall * (0.22 + 0.08 * cos(time * 0.23))), 0.55);
        half gb = glow(p, float2(0.78 + 0.18 * cos(time * 0.27), tall * (0.42 + 0.10 * sin(time * 0.19))), 0.50);
        half gc = glow(p, float2(0.45 + 0.25 * sin(time * 0.17 + 2.0), tall * (0.70 + 0.07 * cos(time * 0.29))), 0.60);
        half total = ga + gb + gc;
        half3 color = (a.rgb * ga + b.rgb * gb + c.rgb * gc) / max(total, half(0.001));
        half alpha = min(total, half(1.0)) * half(0.42);
        return half4(color * alpha, alpha);
    }
"""

/** Draws about 24 times a second, and not at all while the app is in the background. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun DriftingLight(glow: List<Color>) {
    if (glow.size < 3) return
    val shader = remember { RuntimeShader(LIGHT_SHADER) }
    var time by remember { mutableFloatStateOf(0f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(42)
                time += 0.042f
            }
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("time", time)
        shader.setColorUniform("a", glow[0].toArgb())
        shader.setColorUniform("b", glow[1].toArgb())
        shader.setColorUniform("c", glow[2].toArgb())
        drawRect(ShaderBrush(shader))
    }
}
