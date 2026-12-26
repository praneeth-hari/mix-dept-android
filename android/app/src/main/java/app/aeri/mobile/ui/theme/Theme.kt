package app.aeri.mobile.ui.theme

import android.app.Activity
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import app.aeri.mobile.R
import app.aeri.mobile.data.AccentMode
import app.aeri.mobile.data.AppSettings
import app.aeri.mobile.data.MotionPreference
import app.aeri.mobile.data.ThemeMode

@Immutable
data class MixColors(
    val background: Color,
    val surface: Color,
    val menu: Color,
    val text: Color,
    val secondary: Color,
    val muted: Color,
    val outline: Color,
    val accent: Color,
    val onAccent: Color,
    val isDark: Boolean
) {
    /** Translucent panel that lets artwork show through without hurting legibility. */
    val glass: Color get() = surface.copy(alpha = if (isDark) 0.72f else 0.80f)
    val hairline: Color get() = text.copy(alpha = 0.08f)
    val fill: Color get() = text.copy(alpha = 0.07f)
}

private val Dark = MixColors(
    background = Color(0xFF0C0A0E),
    surface = Color(0xFF1C1820),
    menu = Color(0xFF26222A),
    text = Color(0xFFF2F0F5),
    secondary = Color(0xFFB2ACBA),
    muted = Color(0xFF8E8798),
    outline = Color(0xFF3A343F),
    accent = Color(0xFFFF3048),
    onAccent = Color.White,
    isDark = true
)

private val Light = MixColors(
    background = Color(0xFFF6F4F8),
    surface = Color(0xFFFCFBFD),
    menu = Color(0xFFFFFFFF),
    text = Color(0xFF16141A),
    secondary = Color(0xFF56525E),
    muted = Color(0xFF6B6673),
    outline = Color(0xFFD6D1DB),
    accent = Color(0xFFD8142F),
    onAccent = Color.White,
    isDark = false
)

val LocalMixColors = staticCompositionLocalOf { Dark }
val LocalReducedMotion = staticCompositionLocalOf { false }

object Mix {
    val colors: MixColors @Composable get() = LocalMixColors.current
    val reducedMotion: Boolean @Composable get() = LocalReducedMotion.current
    val type: Typography @Composable get() = MaterialTheme.typography
}

object Radius {
    val art = RoundedCornerShape(8.dp)
    val panel = RoundedCornerShape(16.dp)
    val sheet = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    val player = RoundedCornerShape(18.dp)
    val pill = RoundedCornerShape(50)
}

object Motion {
    const val QUICK = 160
    const val STANDARD = 220
}

@OptIn(ExperimentalTextApi::class)
private fun inter(weight: FontWeight) = Font(
    R.font.inter_variable,
    weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight))
)

private val Inter = FontFamily(
    inter(FontWeight.Normal),
    inter(FontWeight.Medium),
    inter(FontWeight.SemiBold),
    inter(FontWeight.Bold)
)

private fun style(size: Int, line: Int, weight: FontWeight, tracking: Double = 0.0) = TextStyle(
    fontFamily = Inter,
    fontSize = size.sp,
    lineHeight = line.sp,
    fontWeight = weight,
    letterSpacing = tracking.sp
)

private val MixTypography = Typography(
    displaySmall = style(34, 40, FontWeight.Bold, -0.8),
    headlineLarge = style(30, 36, FontWeight.Bold, -0.6),
    headlineMedium = style(26, 32, FontWeight.Bold, -0.5),
    headlineSmall = style(22, 28, FontWeight.Bold, -0.4),
    titleLarge = style(20, 26, FontWeight.Bold, -0.3),
    titleMedium = style(16, 22, FontWeight.SemiBold, -0.1),
    titleSmall = style(14, 20, FontWeight.SemiBold),
    bodyLarge = style(16, 24, FontWeight.Normal),
    bodyMedium = style(14, 20, FontWeight.Normal),
    bodySmall = style(13, 18, FontWeight.Normal),
    labelLarge = style(14, 20, FontWeight.SemiBold),
    labelMedium = style(12, 16, FontWeight.Medium),
    labelSmall = style(11, 14, FontWeight.Medium)
)

private val MixShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun MixTheme(settings: AppSettings, artworkAccent: Color?, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = when (settings.themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val base = if (dark) Dark else Light

    val wanted = when (settings.accentMode) {
        AccentMode.ALBUM_ART -> artworkAccent
        AccentMode.CUSTOM -> Color(settings.customAccent)
        AccentMode.SYSTEM -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)).primary
        } else null
    }
    val accentTarget = remember(wanted, base) {
        wanted?.let { Color(Accent.readable(it.toArgb(), base.surface.toArgb())) } ?: base.accent
    }
    val accent by animateColorAsState(accentTarget, tween(500), label = "accent")
    val colors = base.copy(accent = accent, onAccent = Color(Accent.onColor(accent.toArgb())))

    val animationsOff = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val reduced = when (settings.motion) {
        MotionPreference.SYSTEM -> animationsOff
        MotionPreference.FULL -> false
        MotionPreference.REDUCED -> true
    }

    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).run {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }

    CompositionLocalProvider(LocalMixColors provides colors, LocalReducedMotion provides reduced) {
        MaterialTheme(colorScheme = colors.toScheme(), typography = MixTypography, shapes = MixShapes, content = content)
    }
}

private fun MixColors.toScheme() = (if (isDark) darkColorScheme() else lightColorScheme()).copy(
    primary = accent,
    onPrimary = onAccent,
    primaryContainer = accent.copy(alpha = 0.18f),
    onPrimaryContainer = text,
    secondary = secondary,
    onSecondary = background,
    secondaryContainer = accent.copy(alpha = 0.18f),
    onSecondaryContainer = text,
    background = background,
    onBackground = text,
    surface = surface,
    onSurface = text,
    surfaceVariant = menu,
    onSurfaceVariant = secondary,
    surfaceContainerLowest = background,
    surfaceContainerLow = surface,
    surfaceContainer = surface,
    surfaceContainerHigh = menu,
    surfaceContainerHighest = menu,
    outline = outline,
    outlineVariant = outline,
    inverseSurface = text,
    inverseOnSurface = background,
    inversePrimary = accent
)
