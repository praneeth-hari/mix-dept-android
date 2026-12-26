package app.aeri.mobile.ui

import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.aeri.mobile.MainViewModel
import app.aeri.mobile.R
import app.aeri.mobile.UiState
import app.aeri.mobile.audio.EqPreset
import app.aeri.mobile.audio.MediaCacheProvider
import app.aeri.mobile.data.AudioQuality
import app.aeri.mobile.data.PlayerLayout
import app.aeri.mobile.data.ThemeMode
import app.aeri.mobile.system.AeriQuickSettingsTile
import app.aeri.mobile.system.AeriWidgetProvider

@Composable
fun SettingsScreen(
    state: UiState,
    vm: MainViewModel,
    onSignIn: () -> Unit,
    onBack: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenAi: () -> Unit
) {
    val s = state.settings
    var showAiDialog by remember { mutableStateOf(false) }
    var showLicenses by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.refreshCacheUsage() }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Text("Settings", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }

        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            item { SectionHeader("Features") }
            item { LinkSetting("Listening Stats & Recap", "Play counts, streaks, mixes and a shareable recap", onOpenStats) }
            item { LinkSetting("AI Music Assistant", "Describe a mood and get song suggestions", onOpenAi) }

            item { SectionHeader("Home Screen & Shortcuts") }
            item {
                val context = LocalContext.current
                LinkSetting("Add player widget", "Play, pause and skip from your home screen") { requestWidget(context) }
                LinkSetting("Add Quick Settings tile", "Play or pause from the notification shade") { requestTile(context) }
            }

            item { SectionHeader("Playback & Audio") }
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Text("Streaming Quality", fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AudioQuality.entries.forEach { q ->
                            FilterChip(
                                selected = s.audioQuality == q,
                                onClick = { vm.updateSettings { it.setAudioQuality(q) } },
                                label = { Text(q.label) }
                            )
                        }
                    }
                }
            }
            item {
                SwitchSetting("Wi-Fi Only Streaming", "Avoid cellular data usage", s.wifiOnlyStreaming) { v ->
                    vm.updateSettings { it.setWifiOnly(v) }
                }
            }
            item {
                SwitchSetting("Volume Normalization", "Apply YouTube loudness target", s.normalizeVolume) { v ->
                    vm.updateSettings { it.setNormalizeVolume(v) }
                }
            }
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Text("Playback Speed (${"%.2fx".format(s.playbackSpeed)})", fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0.75f, 1.0f, 1.25f, 1.5f).forEach { spd ->
                            FilterChip(
                                selected = s.playbackSpeed == spd,
                                onClick = { vm.updateSettings { it.setPlaybackSpeed(spd) } },
                                label = { Text("${spd}x") }
                            )
                        }
                    }
                }
            }
            item {
                SwitchSetting("Hardware Equalizer & Bass Boost", "Uses Android AudioEffect DSP", s.equalizerEnabled) { v ->
                    vm.updateSettings { it.setEqualizerEnabled(v) }
                }
            }
            if (s.equalizerEnabled) {
                item {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Text("Equalizer Preset", fontWeight = FontWeight.Medium)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(EqPreset.entries) { preset ->
                                FilterChip(
                                    selected = s.equalizerPreset == preset.id,
                                    onClick = { vm.updateSettings { it.setEqualizerPreset(preset.id) } },
                                    label = { Text(preset.label) }
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("Bass Boost (${s.bassBoostStrength / 10}%)")
                        Slider(
                            value = s.bassBoostStrength.toFloat(),
                            onValueChange = { v -> vm.updateSettings { it.setBassBoost(v.toInt()) } },
                            valueRange = 0f..1000f
                        )
                    }
                }
            }

            item { SectionHeader("Sleep Timer") }
            item {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(15, 30, 60).forEach { mins ->
                        OutlinedButton(onClick = { vm.startSleepTimer(mins) }) { Text("${mins}m") }
                    }
                    FilterChip(
                        selected = state.sleepAtEndOfTrack,
                        onClick = { vm.toggleEndOfTrackSleepTimer() },
                        label = { Text("End of track") }
                    )
                    if (state.sleepTimerRemainingSec != null || state.sleepAtEndOfTrack) {
                        TextButton(onClick = { vm.cancelSleepTimer() }) { Text("Off") }
                    }
                }
            }

            item { SectionHeader("Appearance") }
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Text("Theme", fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { m ->
                            FilterChip(
                                selected = s.themeMode == m,
                                onClick = { vm.updateSettings { it.setThemeMode(m) } },
                                label = { Text(m.label) }
                            )
                        }
                    }
                }
            }
            item {
                SwitchSetting("Material You Dynamic Colors", "Android 12+ wallpaper palette", s.dynamicColors) { v ->
                    vm.updateSettings { it.setDynamicColors(v) }
                }
            }
            item {
                SwitchSetting("Album-Art Dynamic Tint", "Tint player accent from cover art", s.albumArtTint) { v ->
                    vm.updateSettings { it.setAlbumArtTint(v) }
                }
            }
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Text("Now Playing Layout", fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PlayerLayout.entries.forEach { l ->
                            FilterChip(
                                selected = s.playerLayout == l,
                                onClick = { vm.updateSettings { it.setPlayerLayout(l) } },
                                label = { Text(l.label) }
                            )
                        }
                    }
                }
            }
            item {
                SwitchSetting("Compact Track Rows", "Fit more songs on screen", s.compactMode) { v ->
                    vm.updateSettings { it.setCompactMode(v) }
                }
            }
            item {
                SwitchSetting("Haptic Feedback", "Vibrate on key player actions", s.hapticFeedback) { v ->
                    vm.updateSettings { it.setHapticFeedback(v) }
                }
            }

            item { SectionHeader("Storage & Cache") }
            item {
                val mb = state.cacheUsageBytes / (1024f * 1024f)
                val activeLimit = MediaCacheProvider.getActiveLimitMb()
                Column {
                    ListItem(
                        headlineContent = { Text("Streaming Audio Cache") },
                        supportingContent = { Text("%.1f MB used • Active limit %d MB".format(mb, activeLimit)) },
                        trailingContent = {
                            TextButton(onClick = { vm.clearMediaCache() }) { Text("Clear") }
                        }
                    )
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Text("Cache Size Limit (applies after app restart)", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(128, 256, 512, 1024).forEach { limit ->
                                FilterChip(
                                    selected = s.cacheLimitMb == limit,
                                    onClick = { vm.updateSettings { it.setCacheLimitMb(limit) } },
                                    label = { Text("${limit} MB") }
                                )
                            }
                        }
                    }
                }
            }

            item { SectionHeader("AI Assistant (Optional)") }
            item {
                ListItem(
                    headlineContent = { Text("Bring Your Own AI Key") },
                    supportingContent = {
                        Text(if (state.aiKeyConfigured) "Configured (${s.aiModel})" else "Not configured (optional)")
                    },
                    modifier = Modifier.clickable { showAiDialog = true }
                )
            }

            item { SectionHeader("Account & Privacy") }
            item {
                ListItem(
                    headlineContent = { Text(if (state.signedInCookie != null) "YouTube Music Signed In" else "Sign in to YouTube Music") },
                    supportingContent = { Text(if (state.signedInCookie != null) "Tap to sign out" else "Optional for personalized feed") },
                    modifier = Modifier.clickable {
                        if (state.signedInCookie != null) vm.signOut() else onSignIn()
                    }
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Clear Listening History") },
                    modifier = Modifier.clickable { vm.clearListeningHistory() }
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Clear Search History") },
                    modifier = Modifier.clickable { vm.clearSearchHistory() }
                )
            }

            item { SectionHeader("About") }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.brand_full_name)) },
                    supportingContent = { Text("Version 0.1.2.1 • Jetpack Compose + Media3 + Rust") }
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Open-Source Licenses") },
                    modifier = Modifier.clickable { showLicenses = true }
                )
            }
        }
    }

    if (showAiDialog) {
        var endpoint by remember { mutableStateOf(s.aiEndpoint) }
        var model by remember { mutableStateOf(s.aiModel) }
        var apiKey by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAiDialog = false },
            title = { Text("AI Service Configuration") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = endpoint, onValueChange = { endpoint = it }, label = { Text("Chat Completions URL") }, singleLine = true)
                    OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("Model") }, singleLine = true)
                    OutlinedTextField(value = apiKey, onValueChange = { apiKey = it }, label = { Text("API Key (stored encrypted)") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.saveAiConfig(endpoint, model, apiKey)
                    showAiDialog = false
                }) { Text("Save") }
            },
            dismissButton = {
                Row {
                    if (state.aiKeyConfigured) {
                        TextButton(onClick = { vm.clearAiKey(); showAiDialog = false }) { Text("Clear Key") }
                    }
                    TextButton(onClick = { showAiDialog = false }) { Text("Cancel") }
                }
            }
        )
    }

    if (showLicenses) {
        AlertDialog(
            onDismissRequest = { showLicenses = false },
            title = { Text("Open-Source Licenses") },
            text = {
                Text(
                    "• AndroidX Media3 (Apache 2.0)\n" +
                    "• Jetpack Compose & Room & DataStore (Apache 2.0)\n" +
                    "• Coil Image Loader (Apache 2.0)\n" +
                    "• Rust reqwest, tokio, serde, jni (MIT / Apache 2.0)\n" +
                    "• Lyrics powered by LRCLib"
                )
            },
            confirmButton = { TextButton(onClick = { showLicenses = false }) { Text("Close") } }
        )
    }
}

private fun requestWidget(context: Context) {
    val manager = AppWidgetManager.getInstance(context)
    val pinned = manager.isRequestPinAppWidgetSupported &&
        manager.requestPinAppWidget(ComponentName(context, AeriWidgetProvider::class.java), null, null)
    if (!pinned) {
        Toast.makeText(context, "Long-press your home screen, choose Widgets, then MIX DEPT", Toast.LENGTH_LONG).show()
    }
}

private fun requestTile(context: Context) {
    val statusBar = context.getSystemService(StatusBarManager::class.java)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && statusBar != null) {
        statusBar.requestAddTileService(
            ComponentName(context, AeriQuickSettingsTile::class.java),
            context.getString(R.string.app_name),
            Icon.createWithResource(context, R.drawable.ic_launcher_foreground),
            context.mainExecutor
        ) { result ->
            if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                Toast.makeText(context, "The tile is already added", Toast.LENGTH_SHORT).show()
            }
        }
    } else {
        Toast.makeText(context, "Open Quick Settings, tap edit, then drag in the MIX DEPT tile", Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun LinkSetting(title: String, subtitle: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) },
        modifier = Modifier.clickable(onClick = onClick)
    )
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
    )
}

@Composable
private fun SwitchSetting(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onCheckedChange) }
    )
}
