package app.aeri.mobile.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aeri.mobile.state.Loadable
import app.aeri.mobile.ui.theme.Mix
import app.aeri.mobile.ui.theme.Motion
import app.aeri.mobile.ui.theme.Radius
import app.aeri.mobile.ui.theme.artworkUrl
import app.aeri.mobile.ui.theme.glassRim
import coil.compose.AsyncImage
import coil.request.ImageRequest

val PagePadding = 16.dp

/** Clickable that shrinks slightly while held. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.pressable(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    shape: Shape = Radius.art,
    enabled: Boolean = true,
    scale: Float = 0.97f,
    role: Role = Role.Button
): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val current by animateFloatAsState(
        if (pressed && !Mix.reducedMotion) scale else 1f,
        tween(Motion.QUICK),
        label = "press"
    )
    graphicsLayer {
        scaleX = current
        scaleY = current
    }
        .clip(shape)
        .combinedClickable(
            interactionSource = source,
            indication = ripple(),
            enabled = enabled,
            role = role,
            onLongClickLabel = onLongClickLabel,
            onLongClick = onLongClick,
            onClick = onClick
        )
}

/** Cover art. Always paints something: a tinted tile with [fallback] shows until (or unless) it loads. */
@Composable
fun Artwork(
    url: String?,
    modifier: Modifier = Modifier,
    px: Int = 226,
    shape: Shape = Radius.art,
    fallback: ImageVector = Icons.Rounded.MusicNote,
    description: String? = null
) {
    val colors = Mix.colors
    var loaded by remember(url) { mutableStateOf(false) }
    Box(
        modifier.clip(shape).background(Brush.linearGradient(listOf(colors.menu, colors.outline))),
        contentAlignment = Alignment.Center
    ) {
        if (!loaded) Icon(fallback, contentDescription = null, tint = colors.muted, modifier = Modifier.fillMaxSize(0.38f))
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(remember(url, px) { artworkUrl(url, px) })
                    .crossfade(Motion.STANDARD)
                    .build(),
                contentDescription = description,
                contentScale = ContentScale.Crop,
                onSuccess = { loaded = true },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    shape: Shape = Radius.panel,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = Mix.colors
    Box(
        modifier.clip(shape).background(colors.glass).border(glassRim(), shape),
        content = content
    )
}

@Composable
fun MixChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    val colors = Mix.colors
    // The visible pill is 36 dp; the padding around it brings the touch target to 48 dp.
    Box(
        modifier
            .semantics { this.selected = selected }
            .pressable(onClick, shape = Radius.pill, scale = 0.96f)
            .padding(vertical = 6.dp)
    ) {
        Row(
            Modifier
                .height(36.dp)
                .clip(Radius.pill)
                .background(if (selected) colors.accent else colors.fill)
                .then(if (selected) Modifier else Modifier.border(glassRim(), Radius.pill))
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val tint = if (selected) colors.onAccent else colors.text
            if (icon != null) Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
            Text(text, style = Mix.type.titleSmall, color = tint, maxLines = 1)
        }
    }
}

@Composable
fun ChipRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = PagePadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

enum class PillStyle { ACCENT, NEUTRAL }

@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    style: PillStyle = PillStyle.NEUTRAL,
    enabled: Boolean = true
) {
    val colors = Mix.colors
    val background = if (style == PillStyle.ACCENT) colors.accent else colors.fill
    val tint = if (style == PillStyle.ACCENT) colors.onAccent else colors.text
    Row(
        modifier
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .pressable(onClick, shape = Radius.pill, enabled = enabled, scale = 0.96f)
            .background(background)
            .then(if (style == PillStyle.ACCENT) Modifier else Modifier.border(glassRim(), Radius.pill))
            .heightIn(min = 48.dp)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
    ) {
        if (icon != null) Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Text(text, style = Mix.type.labelLarge, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun MixIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    enabled: Boolean = true,
    size: Dp = 24.dp,
    /** For buttons on top of a picture, where the theme's colors can't be read. */
    tint: Color? = null
) {
    val colors = Mix.colors
    IconButton(onClick, modifier.size(48.dp), enabled = enabled) {
        Icon(
            icon,
            description,
            tint = when {
                tint != null -> tint
                active -> colors.accent
                enabled -> colors.text
                else -> colors.text.copy(alpha = 0.3f)
            },
            modifier = Modifier.size(size)
        )
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, subtitle: String? = null, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(start = PagePadding, end = 8.dp, top = 20.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            if (subtitle != null) Text(subtitle, style = Mix.type.labelMedium, color = Mix.colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                title,
                // Fades like light falling across it, but stays readable to the last letter.
                style = Mix.type.titleLarge.copy(brush = Brush.horizontalGradient(0.4f to Mix.colors.text, 1f to Mix.colors.secondary)),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() }
            )
        }
        if (action != null && onAction != null) {
            Text(
                action,
                style = Mix.type.titleSmall,
                color = Mix.colors.secondary,
                modifier = Modifier.pressable(onAction, shape = Radius.pill).heightIn(min = 40.dp).padding(horizontal = 12.dp, vertical = 10.dp)
            )
        }
    }
}

@Composable
fun PageHeader(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MixIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
        Text(
            title,
            style = Mix.type.titleLarge,
            color = Mix.colors.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() }
        )
        actions()
    }
}

@Composable
fun MessageState(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: () -> Unit = {}
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(Mix.colors.fill), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Mix.colors.secondary, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = Mix.type.titleMedium, color = Mix.colors.text, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(body, style = Mix.type.bodyMedium, color = Mix.colors.secondary, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 320.dp))
        if (action != null) {
            Spacer(Modifier.height(20.dp))
            PillButton(action, onAction, style = PillStyle.ACCENT)
        }
    }
}

@Composable
fun ErrorState(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) =
    MessageState(Icons.Rounded.CloudOff, "Couldn't load this", message, modifier, "Try again", onRetry)

/** Shows a skeleton, an error with retry, or the content; a screen using it can never be blank. */
@Composable
fun <T> LoadableContent(
    state: Loadable<T>,
    onRetry: () -> Unit,
    loading: @Composable () -> Unit = { ShelfSkeleton() },
    content: @Composable (T) -> Unit
) = when (state) {
    is Loadable.Loading -> loading()
    is Loadable.Failed -> ErrorState(state.message, onRetry)
    is Loadable.Ready -> content(state.data)
}

@Composable
private fun shimmer(): Color {
    val base = Mix.colors.text
    if (Mix.reducedMotion) return base.copy(alpha = 0.08f)
    val alpha by rememberInfiniteTransition(label = "skeleton").animateFloat(
        0.05f, 0.11f, infiniteRepeatable(tween(850, easing = LinearEasing), RepeatMode.Reverse), label = "alpha"
    )
    return base.copy(alpha = alpha)
}

@Composable
fun ShelfSkeleton(modifier: Modifier = Modifier, shelves: Int = 2) {
    val color = shimmer()
    Column(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "Loading" }) {
        repeat(shelves) {
            Box(Modifier.padding(start = PagePadding, top = 24.dp, bottom = 14.dp).size(150.dp, 20.dp).clip(Radius.art).background(color))
            Row(
                Modifier.horizontalScroll(rememberScrollState(), enabled = false).padding(horizontal = PagePadding),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                repeat(4) {
                    Column {
                        Box(Modifier.size(148.dp).clip(Radius.art).background(color))
                        Box(Modifier.padding(top = 10.dp).size(110.dp, 13.dp).clip(Radius.art).background(color))
                        Box(Modifier.padding(top = 6.dp).size(76.dp, 11.dp).clip(Radius.art).background(color))
                    }
                }
            }
        }
    }
}

@Composable
fun RowSkeleton(modifier: Modifier = Modifier, rows: Int = 8) {
    val color = shimmer()
    Column(modifier.fillMaxWidth().padding(horizontal = PagePadding).clearAndSetSemantics { contentDescription = "Loading" }) {
        repeat(rows) {
            Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(Radius.art).background(color))
                Spacer(Modifier.width(12.dp))
                Column {
                    Box(Modifier.size(180.dp, 14.dp).clip(Radius.art).background(color))
                    Box(Modifier.padding(top = 7.dp).size(110.dp, 11.dp).clip(Radius.art).background(color))
                }
            }
        }
    }
}
