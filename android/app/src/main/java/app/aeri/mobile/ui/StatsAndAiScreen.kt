package app.aeri.mobile.ui

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.aeri.mobile.MainViewModel
import app.aeri.mobile.UiState

@Composable
fun StatsScreen(
    state: UiState,
    vm: MainViewModel,
    onBack: () -> Unit
) {
    val stats = state.stats
    val context = LocalContext.current

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Text("Listening Stats & Mixes", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = {
                val mins = stats.totalListeningMs / 60_000L
                val topArtist = stats.topArtists.firstOrNull()?.name ?: "N/A"
                val topTrack = stats.topTracks.firstOrNull()?.name ?: "N/A"
                val summary = "My MIX DEPT Listening Recap:\n• Total time: ${mins}m (${stats.totalPlays} plays)\n• Current streak: ${stats.currentStreakDays} days\n• Top artist: $topArtist\n• Top track: $topTrack"
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, summary)
                }, "Share Listening Recap"))
            }) { Icon(Icons.Default.Share, contentDescription = "Share Recap") }
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Overview", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("Total Listening Time: ${stats.totalListeningMs / 60_000L} min")
                        Text("Last 30 Days: ${stats.last30DaysMs / 60_000L} min")
                        Text("Total Plays: ${stats.totalPlays} (${stats.uniqueTracks} unique tracks)")
                        Text("Streaks: ${stats.currentStreakDays}d current • ${stats.longestStreakDays}d longest")
                    }
                }
            }

            item {
                Column {
                    Text("Discovery vs. Familiar Mix", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Slider(
                        value = state.discoveryBias,
                        onValueChange = { vm.setDiscoveryBias(it) }
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Familiar", style = MaterialTheme.typography.bodySmall)
                        Text("Discovery", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            if (state.personalizedMixes.isNotEmpty()) {
                item {
                    Text("Personalized Mixes", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                items(state.personalizedMixes, key = { it.id }) { mix ->
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable {
                            if (mix.tracks.isNotEmpty()) vm.playTrack(mix.tracks.first(), mix.tracks)
                        }
                    ) {
                        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(mix.title, fontWeight = FontWeight.SemiBold)
                                Text(mix.explanation, style = MaterialTheme.typography.bodySmall)
                            }
                            Text("${mix.tracks.size}", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }

            if (stats.topTracks.isNotEmpty()) {
                item { Text("Most Played Tracks", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                items(stats.topTracks) { item ->
                    ListItem(
                        headlineContent = { Text(item.name) },
                        supportingContent = { Text(item.subtitle) },
                        trailingContent = { Text("${item.playCount}x") }
                    )
                }
            }

            if (stats.topArtists.isNotEmpty()) {
                item { Text("Top Artists", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                items(stats.topArtists) { item ->
                    ListItem(
                        headlineContent = { Text(item.name) },
                        trailingContent = { Text("${item.playCount} plays") }
                    )
                }
            }
        }
    }
}

@Composable
fun AiAssistantSheet(
    state: UiState,
    vm: MainViewModel,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit
) {
    var prompt by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("AI Music Assistant") },
        text = {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!state.aiKeyConfigured) {
                    Text(
                        "Optional BYO API key not configured. Add an OpenAI-compatible API key in Settings to use AI playlist curation.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(onClick = { onDismiss(); onOpenSettings() }) { Text("Open Settings") }
                } else {
                    OutlinedTextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        placeholder = { Text("e.g. Late night synthwave for coding") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { if (prompt.isNotBlank()) vm.askAiAssistant(prompt) },
                        enabled = !state.isAiLoading && prompt.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (state.isAiLoading) "Curating..." else "Generate Suggestions")
                    }
                    if (state.aiResults.isNotEmpty()) {
                        val resolvedTracks = state.aiResults.mapNotNull { it.resolvedTrack }
                        if (resolvedTracks.isNotEmpty()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = {
                                    vm.playTrack(resolvedTracks.first(), resolvedTracks)
                                    onDismiss()
                                }) { Text("Play All") }
                                OutlinedButton(onClick = {
                                    vm.createPlaylist(prompt.take(32), "AI curated", resolvedTracks)
                                    onDismiss()
                                }) { Text("Save Playlist") }
                            }
                        }
                        LazyColumn(modifier = Modifier.heightIn(max = 240.dp)) {
                            items(state.aiResults) { item ->
                                ListItem(
                                    headlineContent = { Text("${item.suggestion.title} — ${item.suggestion.artist}") },
                                    supportingContent = {
                                        Text(
                                            if (item.resolvedTrack != null) item.suggestion.reason
                                            else "${item.suggestion.reason} (Not found in catalog)"
                                        )
                                    },
                                    modifier = Modifier.clickable(enabled = item.resolvedTrack != null) {
                                        item.resolvedTrack?.let { vm.playTrack(it) }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
