package app.aeri.mobile.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.palette.graphics.Palette
import app.aeri.mobile.Track
import app.aeri.mobile.data.AppSettings
import app.aeri.mobile.data.ThemeMode
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.SuccessResult

val AeriRed = Color(0xFFFF4E45)
val DarkBg = Color(0xFF0D0D0F)
val DarkSurface = Color(0xFF1A1A1F)
private val DarkSurfaceHigh = Color(0xFF26262D)
private val BrandContainerDark = Color(0xFF5C2320)
private val BrandContainerLight = Color(0xFFFFDAD6)

/** Black or white, whichever contrasts better with an album-art accent. */
private fun readableOn(color: Color): Color = if (color.luminance() > 0.18f) Color.Black else Color.White

@Composable
fun AeriTheme(
    settings: AppSettings,
    accentOverride: Color? = null,
    content: @Composable () -> Unit
) {
    val dark = when (settings.themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    val baseScheme = when {
        settings.dynamicColors && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        dark -> darkColorScheme(
            primary = accentOverride ?: AeriRed,
            onPrimary = readableOn(accentOverride ?: AeriRed),
            secondaryContainer = BrandContainerDark,
            onSecondaryContainer = Color.White,
            surfaceVariant = DarkSurfaceHigh,
            surfaceContainer = DarkSurface,
            surfaceContainerHigh = DarkSurfaceHigh,
            surfaceContainerHighest = DarkSurfaceHigh,
            surfaceContainerLow = DarkSurface,
            background = DarkBg,
            surface = DarkSurface,
            onBackground = Color.White,
            onSurface = Color.White
        )
        else -> lightColorScheme(
            primary = accentOverride ?: AeriRed,
            onPrimary = readableOn(accentOverride ?: AeriRed),
            secondaryContainer = BrandContainerLight,
            onSecondaryContainer = Color(0xFF410002)
        )
    }
    MaterialTheme(colorScheme = baseScheme, content = content)
}

@Composable
fun rememberDominantColor(imageUrl: String?, enabled: Boolean, fallback: Color = AeriRed): Color {
    var color by remember(imageUrl) { mutableStateOf(fallback) }
    val context = LocalContext.current
    LaunchedEffect(imageUrl, enabled) {
        if (!enabled || imageUrl.isNullOrBlank()) {
            color = fallback
            return@LaunchedEffect
        }
        try {
            val loader = ImageLoader(context)
            val req = ImageRequest.Builder(context)
                .data(imageUrl)
                .allowHardware(false)
                .build()
            val res = (loader.execute(req) as? SuccessResult)?.drawable
            val bmp: Bitmap? = (res as? BitmapDrawable)?.bitmap
            if (bmp != null) {
                val palette = Palette.from(bmp).generate()
                val rgb = palette.getVibrantColor(palette.getMutedColor(0))
                if (rgb != 0) color = Color(rgb)
            }
        } catch (_: Exception) {
            color = fallback
        }
    }
    return color
}

@Composable
fun MediaCardItem(
    title: String,
    subtitle: String,
    thumbUrl: String,
    onMoreClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(140.dp)
            .clickable(onClick = onClick)
    ) {
        Box {
        AsyncImage(
            model = thumbUrl,
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(140.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surface)
        )
            if (onMoreClick != null) {
                IconButton(onClick = onMoreClick, modifier = Modifier.align(Alignment.TopEnd)) {
                    Icon(
                        Icons.Default.MoreVert,
                        contentDescription = "Options for $title",
                        tint = Color.White,
                        modifier = Modifier.background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
        Text(
            subtitle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
        )
    }
}

/** Centered icon, message and optional action for screens with nothing to list. */
@Composable
fun EmptyState(
    icon: ImageVector,
    message: String,
    actionLabel: String? = null,
    onAction: () -> Unit = {}
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
        Spacer(Modifier.height(12.dp))
        Text(message, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
        if (actionLabel != null) {
            Spacer(Modifier.height(12.dp))
            Button(onClick = onAction) { Text(actionLabel) }
        }
    }
}

@Composable
fun TrackRowItem(
    track: Track,
    isCurrent: Boolean = false,
    compact: Boolean = false,
    selectable: Boolean = false,
    selected: Boolean = false,
    onToggleSelect: (() -> Unit)? = null,
    onMoreClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val artSize = if (compact) 42.dp else 52.dp
    val vertPad = if (compact) 5.dp else 8.dp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                if (selectable && onToggleSelect != null) onToggleSelect() else onClick()
            }
            .padding(horizontal = 16.dp, vertical = vertPad),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectable) {
            Checkbox(
                checked = selected,
                onCheckedChange = { onToggleSelect?.invoke() }
            )
            Spacer(Modifier.width(4.dp))
        }
        AsyncImage(
            model = track.thumbUrl,
            contentDescription = track.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(artSize)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surface)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    track.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.Medium,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (track.isLocal) {
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            "LOCAL",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
            }
            Text(
                track.artist,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
            )
        }
        if (isCurrent) {
            Icon(
                Icons.Default.GraphicEq,
                contentDescription = "Playing",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(6.dp))
        }
        track.durationSec?.let { d ->
            Text(
                "%d:%02d".format(d / 60, d % 60),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
            )
        }
        if (onMoreClick != null && !selectable) {
            IconButton(onClick = onMoreClick) {
                Icon(Icons.Default.MoreVert, contentDescription = "Track options")
            }
        }
    }
}

@Composable
fun MiniPlayerBar(
    track: Track,
    isPlaying: Boolean,
    isBuffering: Boolean,
    positionMs: Long,
    durationMs: Long,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onClick: () -> Unit
) {
    var dragAccumulator by remember { mutableFloatStateOf(0f) }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(track.id) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (dragAccumulator < -80f) onNext()
                        else if (dragAccumulator > 80f) onPrev()
                        dragAccumulator = 0f
                    },
                    onHorizontalDrag = { _, dragAmount -> dragAccumulator += dragAmount }
                )
            }
            .clickable(onClick = onClick)
    ) {
        Column {
            val progress = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
            )
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    model = track.thumbUrl,
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surface)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                    Text(
                        track.artist,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                    )
                }
                if (isBuffering) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = onTogglePlay) {
                        Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = "Play/Pause")
                    }
                }
                IconButton(onClick = onNext) {
                    Icon(Icons.Default.SkipNext, contentDescription = "Next")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackContextMenuSheet(
    track: Track,
    isFavorite: Boolean,
    onDismiss: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onStartRadio: () -> Unit
) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.padding(bottom = 24.dp)) {
            Row(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    model = track.thumbUrl,
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp))
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(track.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
                }
            }
            HorizontalDivider()
            ListItem(
                headlineContent = { Text("Play Next") },
                leadingContent = { Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = null) },
                modifier = Modifier.clickable { onPlayNext(); onDismiss() }
            )
            ListItem(
                headlineContent = { Text("Add to Queue") },
                leadingContent = { Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null) },
                modifier = Modifier.clickable { onAddToQueue(); onDismiss() }
            )
            ListItem(
                headlineContent = { Text(if (isFavorite) "Remove from Liked Songs" else "Add to Liked Songs") },
                leadingContent = { Icon(if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, contentDescription = null) },
                modifier = Modifier.clickable { onToggleFavorite(); onDismiss() }
            )
            ListItem(
                headlineContent = { Text("Add to Playlist") },
                leadingContent = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null) },
                modifier = Modifier.clickable { onDismiss(); onAddToPlaylist() }
            )
            if (!track.isLocal) {
                ListItem(
                    headlineContent = { Text("Start Radio") },
                    leadingContent = { Icon(Icons.Default.Radio, contentDescription = null) },
                    modifier = Modifier.clickable { onStartRadio(); onDismiss() }
                )
                ListItem(
                    headlineContent = { Text("Share Track") },
                    leadingContent = { Icon(Icons.Default.Share, contentDescription = null) },
                    modifier = Modifier.clickable {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "${track.title} - ${track.artist}\nhttps://music.youtube.com/watch?v=${track.id}")
                        }
                        context.startActivity(Intent.createChooser(intent, "Share Track"))
                        onDismiss()
                    }
                )
            }
        }
    }
}

fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}
