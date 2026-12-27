package app.aeri.mobile.ui.theme

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A recording of what lies behind the glass, so the glass can show it blurred. */
@Stable
class GlassScene internal constructor(internal val layer: GraphicsLayer) {
    internal var origin by mutableStateOf(Offset.Zero)
}

/** Null where glass has nothing to look through: on older phones, or when the effect is off. */
val LocalGlassScene = staticCompositionLocalOf<GlassScene?> { null }

/** Blurring what is on screen needs Android 12. Older phones get a tinted panel instead. */
@Composable
fun rememberGlassScene(enabled: Boolean): GlassScene? {
    val layer = rememberGraphicsLayer()
    val scene = remember(layer) { GlassScene(layer) }
    return scene.takeIf { enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S }
}

/** Marks the content that [liquidGlass] looks through. The glass itself must be outside of it. */
fun Modifier.glassScene(scene: GlassScene?): Modifier = if (scene == null) this else
    onGloballyPositioned { scene.origin = it.positionInRoot() }.drawWithContent {
        scene.layer.record { this@drawWithContent.drawContent() }
        drawLayer(scene.layer)
    }

/** The bright edge that makes a flat panel look like a piece of glass. */
@Composable
fun glassRim(): BorderStroke {
    val light = if (Mix.colors.isDark) Color.White else Color.Black
    val strength = if (Mix.colors.isDark) 1f else 0.5f
    return BorderStroke(
        1.dp,
        Brush.linearGradient(
            0f to light.copy(alpha = 0.30f * strength),
            0.45f to light.copy(alpha = 0.06f * strength),
            1f to light.copy(alpha = 0.20f * strength)
        )
    )
}

/**
 * A piece of glass, by default a pill: what is behind it shows through blurred, and bends at the
 * edges on Android 13+. Other shapes also need their [corner]. [tint] is how solid the glass is.
 */
fun Modifier.liquidGlass(scene: GlassScene?, shape: Shape = Radius.pill, corner: Dp? = null, tint: Float? = null): Modifier = composed {
    val colors = Mix.colors
    val pane = rememberGraphicsLayer()
    val lens = remember { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) RuntimeShader(LENS_SHADER) else null }
    var position by remember { mutableStateOf(Offset.Zero) }
    val color = colors.surface.copy(
        alpha = when {
            scene == null -> if (tint == null) 0.96f else 0.8f
            tint != null -> tint
            colors.isDark -> 0.58f
            else -> 0.68f
        }
    )
    val sheen = Brush.verticalGradient(listOf(Color.White.copy(alpha = if (colors.isDark) 0.10f else 0.35f), Color.Transparent))
    this
        // Its own layer, so scrolling content does not redraw the text on the glass.
        .graphicsLayer()
        .onGloballyPositioned { position = it.positionInRoot() }
        .clip(shape)
        .drawBehind {
            if (scene != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && size.minDimension >= 1f) {
                pane.renderEffect = paneEffect(12.dp.toPx(), lens, size.width, size.height, 18.dp.toPx(), corner?.toPx() ?: (size.minDimension / 2))
                val shift = scene.origin - position
                pane.record { translate(shift.x, shift.y) { drawLayer(scene.layer) } }
                drawLayer(pane)
            }
            drawRect(color)
            drawRect(sheen)
        }
        .border(glassRim(), shape)
}

@RequiresApi(Build.VERSION_CODES.S)
private fun paneEffect(blur: Float, lens: RuntimeShader?, width: Float, height: Float, edge: Float, corner: Float): androidx.compose.ui.graphics.RenderEffect {
    val soft = RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)
    val effect = if (lens != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        lens.setFloatUniform("size", width, height)
        lens.setFloatUniform("edge", edge)
        lens.setFloatUniform("radius", corner)
        RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(lens, "scene"), soft)
    } else soft
    return effect.asComposeRenderEffect()
}

/** Near the rim the scene is pulled inwards, the way a thick edge of glass bends light. */
private const val LENS_SHADER = """
    uniform shader scene;
    uniform float2 size;
    uniform float edge;
    uniform float radius;

    half4 main(float2 at) {
        // The nearest point that is a corner radius away from every side.
        float2 spine = clamp(at, float2(radius), size - float2(radius));
        float2 out_ = at - spine;
        float reach = length(out_);
        float bend = clamp((reach - (radius - edge)) / edge, 0.0, 1.0);
        float2 from = reach > 0.001 ? at - out_ / reach * bend * bend * edge : at;
        return scene.eval(from);
    }
"""
