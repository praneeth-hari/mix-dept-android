package app.aeri.mobile.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.Player
import app.aeri.mobile.MainViewModel
import app.aeri.mobile.Track
import app.aeri.mobile.UiState
import app.aeri.mobile.data.PlayerLayout
import coil.compose.AsyncImage

@Composable
fun NowPlayingDialog(
    state: UiState,
    vm: MainViewModel,
    onDismiss: () -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onOpenSettings: () -> Unit
) {
    val track = state.currentTrack ?: return
    val isFavorite = vm.isFavorite(track.id)
    var subTab by remember { mutableIntStateOf(0) } // 0=Song, 1=Lyrics, 2=Queue
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var showManualLyrics by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showSleepTimer by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    val accent = rememberDominantColor(track.thumbUrl, state.settings.albumArtTint, MaterialTheme.colorScheme.primary)
    val artSize = if (state.settings.playerLayout == PlayerLayout.IMMERSIVE) 320.dp else 270.dp

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Close")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = subTab == 0, onClick = { subTab = 0 }, label = { Text("Song") })
                        FilterChip(selected = subTab == 1, onClick = { subTab = 1 }, label = { Text("Lyrics") })
                        FilterChip(selected = subTab == 2, onClick = { subTab = 2 }, label = { Text("Queue (${state.queue.size})") })
                    }
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Player options")
                        }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            PlayerMenuItem("Sleep timer", Icons.Default.Bedtime) { showMenu = false; showSleepTimer = true }
                            PlayerMenuItem("Equalizer, speed & quality", Icons.Default.Equalizer) { showMenu = false; onOpenSettings() }
                            if (!track.isLocal) {
                                PlayerMenuItem("Start radio", Icons.Default.Radio) { showMenu = false; vm.playTrack(track) }
                                PlayerMenuItem("Share track", Icons.Default.Share) {
                                    showMenu = false
                                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, "${track.title} - ${track.artist}\nhttps://music.youtube.com/watch?v=${track.id}")
                                    }, "Share Track"))
                                }
                            }
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (subTab) {
                        0 -> Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            AsyncImage(
                                model = track.thumbUrl,
                                contentDescription = track.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(artSize)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(MaterialTheme.colorScheme.surface)
                            )
                            if (state.sleepTimerRemainingSec != null || state.sleepAtEndOfTrack) {
                                Spacer(Modifier.height(12.dp))
                                AssistChip(
                                    onClick = { vm.cancelSleepTimer() },
                                    label = {
                                        Text(
                                            if (state.sleepAtEndOfTrack) "Sleep at end of track (Tap to cancel)"
                                            else "Sleep in ${state.sleepTimerRemainingSec!! / 60}:${"%02d".format(state.sleepTimerRemainingSec % 60)}"
                                        )
                                    },
                                    leadingIcon = { Icon(Icons.Default.Bedtime, contentDescription = null) }
                                )
                            }
                        }
                        1 -> Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Sync: ${state.settings.lyricsOffsetMs}ms", style = MaterialTheme.typography.bodySmall)
                                    IconButton(onClick = {
                                        vm.updateSettings { it.setLyricsOffsetMs(state.settings.lyricsOffsetMs - 500L) }
                                    }) { Icon(Icons.Default.Remove, contentDescription = "Offset -500ms") }
                                    IconButton(onClick = {
                                        vm.updateSettings { it.setLyricsOffsetMs(state.settings.lyricsOffsetMs + 500L) }
                                    }) { Icon(Icons.Default.Add, contentDescription = "Offset +500ms") }
                                }
                                Row {
                                    IconButton(onClick = { showManualLyrics = true }) {
                                        Icon(Icons.Default.Search, contentDescription = "Manual lyrics search")
                                    }
                                    if (state.lyrics != null) {
                                        IconButton(onClick = { vm.translateCurrentLyrics() }) {
                                            Icon(Icons.Default.Translate, contentDescription = "Translate lyrics")
                                        }
                                    }
                                    if (state.lyrics != null && state.lyrics.lines.isNotEmpty()) {
                                        IconButton(onClick = {
                                            val snippet = state.lyrics.lines.take(6).joinToString("\n") { it.text }
                                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, "$snippet\n— ${track.title} (${track.artist})")
                                            }, "Share Lyrics"))
                                        }) {
                                            Icon(Icons.Default.Share, contentDescription = "Share lyrics")
                                        }
                                    }
                                }
                            }
                            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                val lyr = state.lyrics
                                if (state.isLoadingLyrics) {
                                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center), color = accent)
                                } else if (lyr == null || lyr.lines.isEmpty()) {
                                    Column(
                                        modifier = Modifier.align(Alignment.Center),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text("No lyrics found", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                                        Spacer(Modifier.height(8.dp))
                                        OutlinedButton(onClick = { showManualLyrics = true }) { Text("Search Manually") }
                                    }
                                } else {
                                    val effectivePos = (state.positionMs + state.settings.lyricsOffsetMs).coerceAtLeast(0L)
                                    val activeIndex = if (lyr.synced) {
                                        lyr.lines.indexOfLast { it.timeMs <= effectivePos }
                                    } else -1
                                    val listState = rememberLazyListState()
                                    LaunchedEffect(activeIndex) {
                                        if (activeIndex >= 0) {
                                            listState.animateScrollToItem((activeIndex - 2).coerceAtLeast(0))
                                        }
                                    }
                                    LazyColumn(
                                        state = listState,
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(vertical = 16.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        items(lyr.lines.size) { i ->
                                            val line = lyr.lines[i]
                                            val isCurrent = i == activeIndex
                                            val translated = state.translatedLyrics?.getOrNull(i)
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable(enabled = lyr.synced) { vm.seekTo(line.timeMs) }
                                            ) {
                                                Text(
                                                    text = line.text.ifEmpty { "♪" },
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                                    color = if (isCurrent) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f)
                                                )
                                                if (!translated.isNullOrBlank()) {
                                                    Text(
                                                        text = translated,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = accent
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        else -> Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Up Next (${state.queue.size})", fontWeight = FontWeight.SemiBold)
                                TextButton(onClick = { vm.clearQueue() }, enabled = state.queue.size > 1) {
                                    Text("Clear")
                                }
                            }
                            LazyColumn(modifier = Modifier.fillMaxSize()) {
                                itemsIndexed(state.queue) { index, qt ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(modifier = Modifier.weight(1f)) {
                                            TrackRowItem(
                                                track = qt,
                                                isCurrent = index == state.queueIndex,
                                                compact = true,
                                                onClick = { vm.playTrack(qt, state.queue) }
                                            )
                                        }
                                        IconButton(onClick = { vm.moveQueueItem(index, index - 1) }, enabled = index > 0) {
                                            Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Move Up")
                                        }
                                        IconButton(onClick = { vm.moveQueueItem(index, index + 1) }, enabled = index < state.queue.lastIndex) {
                                            Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Move Down")
                                        }
                                        if (index != state.queueIndex) {
                                            IconButton(onClick = { vm.removeFromQueue(index) }) {
                                                Icon(Icons.Default.Close, contentDescription = "Remove")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(track.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(track.artist, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { onAddToPlaylist(track) }) {
                        Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = "Add to Playlist")
                    }
                    IconButton(onClick = {
                        if (state.settings.hapticFeedback) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        vm.toggleFavorite(track)
                    }) {
                        Icon(
                            if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = "Favorite",
                            tint = if (isFavorite) accent else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))

                val dur = state.durationMs.coerceAtLeast(1L)
                val currentFrac = if (isDragging) dragFraction else (state.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                val displayedPosMs = if (isDragging) (dragFraction * dur).toLong() else state.positionMs

                Slider(
                    value = currentFrac,
                    onValueChange = { frac -> isDragging = true; dragFraction = frac },
                    onValueChangeFinished = {
                        vm.seekTo((dragFraction * dur).toLong())
                        isDragging = false
                    },
                    colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatMs(displayedPosMs), style = MaterialTheme.typography.bodySmall)
                    Text(formatMs(state.durationMs), style = MaterialTheme.typography.bodySmall)
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { vm.toggleShuffle() }) {
                        Icon(
                            Icons.Default.Shuffle,
                            contentDescription = "Shuffle",
                            tint = if (state.shuffleEnabled) accent else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                        )
                    }
                    IconButton(onClick = { vm.skipPrevious() }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(36.dp))
                    }
                    FilledIconButton(
                        onClick = {
                            if (state.settings.hapticFeedback) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            vm.togglePlayPause()
                        },
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary),
                        modifier = Modifier.size(64.dp)
                    ) {
                        Icon(
                            if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "Play/Pause",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                    IconButton(onClick = { vm.skipNext() }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.SkipNext, contentDescription = "Next", modifier = Modifier.size(36.dp))
                    }
                    IconButton(onClick = { vm.cycleRepeat() }) {
                        val (icon, tint) = when (state.repeatMode) {
                            Player.REPEAT_MODE_ONE -> Icons.Default.RepeatOne to accent
                            Player.REPEAT_MODE_ALL -> Icons.Default.Repeat to accent
                            else -> Icons.Default.Repeat to MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                        }
                        Icon(icon, contentDescription = "Repeat", tint = tint)
                    }
                }
            }
        }
    }

    if (showManualLyrics) {
        var qTitle by remember { mutableStateOf(track.title) }
        var qArtist by remember { mutableStateOf(track.artist) }
        AlertDialog(
            onDismissRequest = { showManualLyrics = false },
            title = { Text("Manual Lyrics Search") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = qTitle, onValueChange = { qTitle = it }, label = { Text("Title") }, singleLine = true)
                    OutlinedTextField(value = qArtist, onValueChange = { qArtist = it }, label = { Text("Artist") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.manualSearchLyrics(qTitle, qArtist)
                    showManualLyrics = false
                }) { Text("Search") }
            },
            dismissButton = { TextButton(onClick = { showManualLyrics = false }) { Text("Cancel") } }
        )
    }

    if (showSleepTimer) {
        AlertDialog(
            onDismissRequest = { showSleepTimer = false },
            title = { Text("Sleep timer") },
            text = {
                Column {
                    listOf(15, 30, 60).forEach { mins ->
                        TextButton(onClick = { vm.startSleepTimer(mins); showSleepTimer = false }) { Text("$mins minutes") }
                    }
                    TextButton(onClick = {
                        if (!state.sleepAtEndOfTrack) vm.toggleEndOfTrackSleepTimer()
                        showSleepTimer = false
                    }) { Text("End of this track") }
                    if (state.sleepTimerRemainingSec != null || state.sleepAtEndOfTrack) {
                        TextButton(onClick = { vm.cancelSleepTimer(); showSleepTimer = false }) { Text("Turn off timer") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSleepTimer = false }) { Text("Close") } }
        )
    }
}

@Composable
private fun PlayerMenuItem(label: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null) },
        onClick = onClick
    )
}
