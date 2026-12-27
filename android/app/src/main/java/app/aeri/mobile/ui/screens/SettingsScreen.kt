package app.aeri.mobile.ui.screens

import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aeri.mobile.BuildConfig
import app.aeri.mobile.R
import app.aeri.mobile.audio.EqPreset
import app.aeri.mobile.audio.MediaCacheProvider
import app.aeri.mobile.audio.dsp.EqBands
import app.aeri.mobile.audio.dsp.ReverbPreset
import app.aeri.mobile.data.AccentMode
import app.aeri.mobile.data.AppSettings
import app.aeri.mobile.data.AudioQuality
import app.aeri.mobile.data.BlockedSong
import app.aeri.mobile.data.LyricsSize
import app.aeri.mobile.data.MotionPreference
import app.aeri.mobile.data.PlayerLayout
import app.aeri.mobile.data.ThemeMode
import app.aeri.mobile.lyrics.Romanizer
import app.aeri.mobile.state.Route
import app.aeri.mobile.state.backupFacts
import app.aeri.mobile.state.dataOrNull
import app.aeri.mobile.system.AeriQuickSettingsTile
import app.aeri.mobile.system.AeriWidgetProvider
import app.aeri.mobile.ui.LocalActions
import app.aeri.mobile.ui.components.ChipRow
import app.aeri.mobile.ui.components.ChoiceRow
import app.aeri.mobile.ui.components.MixChip
import app.aeri.mobile.ui.components.MixDialog
import app.aeri.mobile.ui.components.MixSheet
import app.aeri.mobile.ui.components.MixTextField
import app.aeri.mobile.ui.components.PageHeader
import app.aeri.mobile.ui.components.PagePadding
import app.aeri.mobile.ui.components.PillButton
import app.aeri.mobile.ui.components.PillStyle
import app.aeri.mobile.ui.components.SettingRow
import app.aeri.mobile.ui.components.SliderRow
import app.aeri.mobile.ui.components.SwitchRow
import app.aeri.mobile.ui.components.pressable
import app.aeri.mobile.ui.player.gainLabel
import app.aeri.mobile.ui.player.speedLabel
import app.aeri.mobile.ui.rememberMessages
import app.aeri.mobile.ui.theme.Accent
import app.aeri.mobile.ui.theme.Mix
import app.aeri.mobile.ui.theme.Radius
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.abs
import kotlin.math.roundToInt

enum class SettingsGroup(val label: String, val detail: String, val icon: ImageVector) {
    GENERAL("General", "Row size, widget, quick tile, music links", Icons.Rounded.Smartphone),
    APPEARANCE("Appearance", "Theme, accent color, motion", Icons.Rounded.Palette),
    PLAYER("Player", "Now Playing layout and backdrop", Icons.Rounded.PlayCircle),
    PLAYBACK("Playback", "Autoplay, speed, crossfade, long tracks", Icons.Rounded.Tune),
    SOUND("Sound", "Volume leveling, balance, reverb", Icons.Rounded.GraphicEq),
    EQUALIZER("Equalizer", "10 bands, presets, bass", Icons.Rounded.Equalizer),
    LYRICS("Lyrics", "Text size, romanizing, translation", Icons.Rounded.Lyrics),
    CONTENT("Content", "Country, Home sections, hidden songs", Icons.Rounded.Public),
    NETWORK("Network", "Streaming quality, Wi-Fi only", Icons.Rounded.Wifi),
    LIBRARY("Library", "Backup, restore, music on this phone", Icons.Rounded.LibraryMusic),
    NOTIFICATIONS("Notification & lock screen", "Media controls, lock screen player, music island", Icons.Rounded.Notifications),
    PRIVACY("Privacy", "History and searches", Icons.Rounded.PrivacyTip),
    STORAGE("Storage", "Streaming cache", Icons.Rounded.SdStorage),
    ACCOUNT("Account", "YouTube Music sign-in", Icons.Rounded.AccountCircle),
    ADVANCED("AI service", "Your own key for song ideas and translation", Icons.Rounded.AutoAwesome),
    ABOUT("About", "Version and licenses", Icons.Rounded.Info)
}

@Composable
fun SettingsScreen() {
    val actions = LocalActions.current
    Column(Modifier.fillMaxSize()) {
        PageHeader("Settings", actions.nav::back)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = pagePadding(LocalBottomSpace.current)) {
            item { SettingRow("Insights & recap", "Play counts, streaks and a shareable recap", { actions.nav.open(Route.Insights) }, Icons.Rounded.BarChart) }
            item { SettingRow("Ask AI", "Describe a mood and get songs", actions.showAi, Icons.Rounded.AutoAwesome) }
            items(SettingsGroup.entries, key = { it.name }) { g ->
                SettingRow(g.label, g.detail, { actions.nav.open(Route.SettingsGroup(g.name)) }, g.icon)
            }
            item(key = "developer") {
                Text(
                    stringResource(R.string.developed_by, stringResource(R.string.developer_name)), style = Mix.type.bodySmall, color = Mix.colors.secondary,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp)
                )
            }
        }
    }
}

@Composable
fun SettingsGroupScreen(name: String, s: AppSettings) {
    val actions = LocalActions.current
    val group = SettingsGroup.entries.firstOrNull { it.name == name } ?: SettingsGroup.GENERAL
    Column(Modifier.fillMaxSize()) {
        PageHeader(group.label, actions.nav::back)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = LocalBottomSpace.current + 24.dp)) {
            when (group) {
                SettingsGroup.GENERAL -> General(s)
                SettingsGroup.APPEARANCE -> Appearance(s)
                SettingsGroup.PLAYER -> PlayerSettings(s)
                SettingsGroup.PLAYBACK -> Playback(s)
                SettingsGroup.SOUND -> Sound(s)
                SettingsGroup.EQUALIZER -> Equalizer(s)
                SettingsGroup.LYRICS -> LyricsSettings(s)
                SettingsGroup.CONTENT -> Content(s)
                SettingsGroup.NETWORK -> Network(s)
                SettingsGroup.LIBRARY -> LibrarySettings()
                SettingsGroup.NOTIFICATIONS -> Notifications(s)
                SettingsGroup.PRIVACY -> Privacy(s)
                SettingsGroup.STORAGE -> Storage(s)
                SettingsGroup.ACCOUNT -> Account()
                SettingsGroup.ADVANCED -> AiService(s)
                SettingsGroup.ABOUT -> About()
            }
        }
    }
}

private fun Context.openSystemPage(action: String, onMissing: () -> Unit, build: Intent.() -> Unit = {}) {
    try {
        startActivity(Intent(action).apply(build).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        onMissing()
    }
}

private fun Context.requestWidget(tell: (String) -> Unit) {
    val manager = AppWidgetManager.getInstance(this)
    val asked = manager.isRequestPinAppWidgetSupported &&
        manager.requestPinAppWidget(ComponentName(this, AeriWidgetProvider::class.java), null, null)
    if (!asked) tell("Long-press your home screen, choose Widgets, then MIX DEPT.")
}

private fun Context.requestTile(tell: (String) -> Unit) {
    val statusBar = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) getSystemService(StatusBarManager::class.java) else null
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || statusBar == null) {
        return tell("Open Quick Settings, tap edit, then drag in the MIX DEPT tile.")
    }
    statusBar.requestAddTileService(
        ComponentName(this, AeriQuickSettingsTile::class.java),
        getString(R.string.app_name),
        android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_launcher_foreground),
        mainExecutor
    ) { result ->
        if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) tell("The tile is already added.")
    }
}

@Composable
private fun General(s: AppSettings) {
    val set = LocalActions.current.library::updateSettings
    val context = LocalContext.current
    val messages = rememberMessages()
    SwitchRow("Compact rows", "Fit more songs on screen", s.compactMode, { v -> set { it.setCompactMode(v) } })
    SwitchRow("Vibrate on player buttons", null, s.hapticFeedback, { v -> set { it.setHapticFeedback(v) } })
    SettingRow("Add player widget", "Play, pause and skip from your home screen", { context.requestWidget(messages::show) })
    SettingRow("Add Quick Settings tile", "Play or pause from the notification shade", { context.requestTile(messages::show) })
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        SettingRow("Open music links here", "Choose which music.youtube.com links open in MIX DEPT", {
            context.openSystemPage(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, { messages.show("This phone has no link settings page.") }) {
                data = Uri.parse("package:${context.packageName}")
            }
        })
    }
}

private val AccentChoices = listOf(0xFFFF3048, 0xFFFF7A1A, 0xFFFFC233, 0xFF3DD68C, 0xFF22C3E6, 0xFF4F8CFF, 0xFFA573FF, 0xFFFF6FB5).map { it.toInt() }

@Composable
private fun Appearance(s: AppSettings) {
    val set = LocalActions.current.library::updateSettings
    var typing by remember { mutableStateOf(false) }
    ChoiceRow("Theme", ThemeMode.entries, s.themeMode, { it.label }) { v -> set { it.setThemeMode(v) } }
    val modes = AccentMode.entries.filter { it != AccentMode.SYSTEM || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S }
    ChoiceRow("Accent color", modes, s.accentMode, { it.label }, s.accentMode.description) { v -> set { it.setAccentMode(v) } }
    if (s.accentMode == AccentMode.CUSTOM) {
        ChipRow(Modifier.padding(vertical = 4.dp)) {
            AccentChoices.forEach { c ->
                val picked = c == s.customAccent
                Box(
                    Modifier.semantics { contentDescription = "Accent #%06X".format(c and 0xFFFFFF); stateDescription = if (picked) "Selected" else "" }
                        .pressable({ set { it.setCustomAccent(c) } }, shape = CircleShape, scale = 0.94f)
                        .size(48.dp).padding(4.dp).clip(CircleShape).background(Color(c)),
                    contentAlignment = Alignment.Center
                ) { if (picked) Icon(Icons.Rounded.Check, null, tint = Color(Accent.onColor(c))) }
            }
        }
        SettingRow("Enter a color code", "#%06X".format(s.customAccent and 0xFFFFFF), { typing = true })
    }
    val canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    SwitchRow(
        "Glass effects", if (canBlur) "See-through bottom bar and mini player. Turn off if scrolling is not smooth." else "Needs Android 12 or later",
        s.glassEffects && canBlur, { v -> set { it.setGlassEffects(v) } }, enabled = canBlur
    )
    ChoiceRow("Motion", MotionPreference.entries, s.motion, { it.label }, "Reduced turns off moving backgrounds and most animation") { v -> set { it.setMotion(v) } }
    if (typing) {
        var text by remember { mutableStateOf("") }
        val color = text.trim().removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16)?.let { it or (0xFF shl 24) }
        MixDialog("Accent color", "Use color", { set { it.setCustomAccent(color!!) }; typing = false }, { typing = false }, enabled = color != null) {
            MixTextField(text, { text = it }, "Six-digit code, like #FF3048")
            if (color != null) Box(Modifier.fillMaxWidth().height(40.dp).clip(Radius.art).background(Color(color)))
        }
    }
}

@Composable
private fun PlayerSettings(s: AppSettings) {
    val set = LocalActions.current.library::updateSettings
    ChoiceRow("Now Playing layout", PlayerLayout.entries, s.playerLayout, { it.label }, "Immersive uses edge-to-edge cover art") { v -> set { it.setPlayerLayout(v) } }
    SwitchRow("Artwork backdrop", "Colors the app and the player with the current cover", s.artworkBackdrop, { v -> set { it.setArtworkBackdrop(v) } })
    val canAnimate = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    SwitchRow(
        "Moving light", if (canAnimate) "Slow color behind the cover while music plays. Uses more battery." else "Needs Android 13 or later",
        s.animatedBackdrop && canAnimate, { v -> set { it.setAnimatedBackdrop(v) } }, enabled = canAnimate && s.artworkBackdrop
    )
}

@Composable
private fun Playback(s: AppSettings) {
    val set = LocalActions.current.library::updateSettings
    SwitchRow("Autoplay similar songs", "Keeps music going when the queue runs out", s.autoplay, { v -> set { it.setAutoplay(v) } })
    SliderRow("Speed", s.playbackSpeed, 0.5f..2f, ::speedLabel, { v -> set { it.setPlaybackSpeed((v * 20).roundToInt() / 20f) } }, detail = "Songs with their own speed keep it")
    SliderRow("Crossfade", s.crossfadeSeconds.toFloat(), 0f..12f, { if (it.roundToInt() == 0) "Off" else "${it.roundToInt()} s" }, { v -> set { it.setCrossfadeSeconds(v.roundToInt()) } }, steps = 11,
        detail = "The end of a song blends into the start of the next one. Not for videos.")
    SliderRow("Fade in and out", s.fadeSeconds.toFloat(), 0f..8f, { if (it.roundToInt() == 0) "Off" else "${it.roundToInt()} s" }, { v -> set { it.setFadeSeconds(v.roundToInt()) } }, steps = 7,
        detail = "Softens the start and end of each song. Songs don't overlap.")
    SwitchRow("Skip silence", "Cuts quiet gaps inside songs", s.skipSilence, { v -> set { it.setSkipSilence(v) } })
    SwitchRow("Resume long tracks", "Continues tracks over 20 minutes where you stopped", s.resumeLongTracks, { v -> set { it.setResumeLongTracks(v) } })
}

@Composable
private fun Sound(s: AppSettings) {
    val set = LocalActions.current.library::updateSettings
    SwitchRow("Level volume between songs", "Uses the loudness YouTube Music reports. Music on this phone isn't changed.", s.normalizeVolume, { v -> set { it.setNormalizeVolume(v) } })
    SwitchRow("Prevent distortion", "Limits peaks when boosts would clip", s.limiter, { v -> set { it.setLimiter(v) } })
    SliderRow("Balance", s.balance, -1f..1f, { b ->
        val percent = (abs(b) * 100).roundToInt()
        if (percent < 5) "Center" else if (b < 0) "Left $percent%" else "Right $percent%"
    }, { v -> set { it.setBalance(if (abs(v) < 0.05f) 0f else v) } })
    SwitchRow("Mono", "Plays the same sound in both ears", s.monoAudio, { v -> set { it.setMonoAudio(v) } })
    SliderRow("Crossfeed", s.crossfeed, 0f..1f, { if (it < 0.03f) "Off" else "${(it * 100).roundToInt()}%" }, { v -> set { it.setCrossfeed(if (v < 0.03f) 0f else v) } },
        detail = "Blends the channels a little, for headphones" + if (s.monoAudio) ". Has no effect in mono." else "")
    ChoiceRow("Reverb", ReverbPreset.entries, s.reverb, { it.label }) { v -> set { it.setReverb(v) } }
}

@Composable
private fun Equalizer(s: AppSettings) {
    val set = LocalActions.current.library::updateSettings
    val preset = EqPreset.fromId(s.equalizerPreset)
    val gains = if (preset == EqPreset.CUSTOM) s.customEqGains else preset.gainsDb
    SwitchRow("Equalizer", "Works on every phone; it doesn't use the phone's own effects", s.equalizerEnabled, { v -> set { it.setEqualizerEnabled(v) } })
    if (!s.equalizerEnabled) return
    ChipRow { EqPreset.selectable.forEach { p -> MixChip(p.label, p == preset || (p == EqPreset.NORMAL && preset == EqPreset.FLAT), { set { it.setEqualizerPreset(p.id) } }) } }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        EqBands.FREQUENCIES.forEachIndexed { i, hz ->
            EqBand(hz, gains.getOrElse(i) { 0f }, Modifier.weight(1f)) { db ->
                // Moving a band turns the current preset into a custom curve that starts from it.
                val next = gains.toMutableList().also { it[i] = db }
                set { it.setCustomEqGains(next); it.setEqualizerPreset(EqPreset.CUSTOM.id) }
            }
        }
    }
    SliderRow("Extra bass", s.bassBoostStrength / 1000f, 0f..1f, { "${(it * 100).roundToInt()}%" }, { v -> set { it.setBassBoost((v * 1000).roundToInt()) } })
}

@Composable
private fun EqBand(hz: Float, db: Float, modifier: Modifier, onChange: (Float) -> Unit) {
    var live by remember(db) { mutableStateOf(db) }
    val change by rememberUpdatedState(onChange)
    val max = EqBands.MAX_DB
    val label = if (hz >= 1000) "${(hz / 1000).roundToInt()}k" else "${hz.roundToInt()}"
    val colors = Mix.colors
    val trackHeight = 168.dp
    Column(
        modifier.semantics {
            contentDescription = "$label hertz"
            stateDescription = gainLabel(live)
            progressBarRangeInfo = ProgressBarRangeInfo(live, -max..max, 23)
            setProgress { v -> change(v.roundToInt().toFloat().coerceIn(-max, max)); true }
        },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("%+.0f".format(live), style = Mix.type.labelSmall, color = if (live == 0f) colors.muted else colors.text)
        Box(
            Modifier.padding(vertical = 8.dp).fillMaxWidth().height(trackHeight)
                .pointerInput(Unit) {
                    fun at(y: Float) = ((1f - y / size.height) * 2 * max - max).roundToInt().toFloat().coerceIn(-max, max)
                    detectVerticalDragGestures(onDragEnd = { change(live) }) { c, _ -> c.consume(); live = at(c.position.y) }
                }
                .pointerInput(Unit) {
                    detectTapGestures { p -> change(((1f - p.y / size.height) * 2 * max - max).roundToInt().toFloat().coerceIn(-max, max)) }
                },
            contentAlignment = Alignment.TopCenter
        ) {
            Box(Modifier.width(4.dp).fillMaxHeight().clip(CircleShape).background(colors.text.copy(alpha = 0.14f)))
            Box(Modifier.offset(y = (trackHeight - 18.dp) * ((max - live) / (2 * max))).size(18.dp).clip(CircleShape).background(colors.accent))
        }
        Text(label, style = Mix.type.labelSmall, color = colors.secondary, maxLines = 1)
    }
}

@Composable
private fun LyricsSettings(s: AppSettings) {
    val actions = LocalActions.current
    val set = actions.library::updateSettings
    val ai by actions.library.aiState.collectAsStateWithLifecycle()
    ChoiceRow("Text size", LyricsSize.entries, s.lyricsSize, { it.label }) { v -> set { it.setLyricsSize(v) } }
    val can = Romanizer.isSupported
    SwitchRow("Romanize", if (can) "Shows Telugu, Hindi, Japanese and other scripts in Latin letters" else "Needs Android 10 or later", s.romanizeLyrics && can, { v -> set { it.setRomanizeLyrics(v) } }, enabled = can)
    var language by remember { mutableStateOf(s.lyricsLanguage) }
    Column(Modifier.padding(horizontal = PagePadding, vertical = 8.dp)) {
        MixTextField(language, { language = it; if (it.isNotBlank()) set { p -> p.setLyricsLanguage(language.trim()) } }, "Translate lyrics to")
    }
    SettingRow("Translation service", if (ai.configured) "Using ${s.aiModel}" else "Not set up. Add your own AI service key.", { actions.nav.open(Route.SettingsGroup(SettingsGroup.ADVANCED.name)) })
    SettingRow("Where lyrics come from", "Lyrics you add yourself come first, then LRCLIB.")
}

@Composable
private fun Content(s: AppSettings) {
    val actions = LocalActions.current
    val set = actions.library::updateSettings
    val charts by actions.catalog.charts.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf(false) }
    SettingRow("Country", "${countryName(s.contentCountry)}. Changes new releases, trending and recommendations.", { picking = true })
    Text("Show on Home", style = Mix.type.titleMedium, color = Mix.colors.text, modifier = Modifier.padding(start = PagePadding, top = 20.dp, bottom = 4.dp))
    HomeSection.entries.forEach { h ->
        SwitchRow(h.label, null, h.id !in s.hiddenHomeSections, { v -> set { it.setHomeSectionHidden(h.id, !v) } })
    }
    BlockedSongs("Hidden songs", s.hiddenSongs, "Show again") { song -> set { it.setHidden(song, false) } }
    BlockedSongs("Disliked songs", s.dislikedSongs, "Remove dislike") { song -> set { it.setDisliked(song, false) } }
    if (picking) {
        val codes = (charts.dataOrNull?.countries.orEmpty().filter { it != "ZZ" } + "US" + s.contentCountry).distinct().sortedBy(::countryName)
        MixSheet({ picking = false }, "Country") { close ->
            codes.forEach { c -> SettingRow(countryName(c), onClick = { close { set { it.setContentCountry(c) } } }) { if (c == s.contentCountry) Icon(Icons.Rounded.Check, "Selected", tint = Mix.colors.accent) } }
        }
    }
}

@Composable
private fun Network(s: AppSettings) {
    val set = LocalActions.current.library::updateSettings
    ChoiceRow("Streaming quality", AudioQuality.entries, s.audioQuality, { it.label }, "Applies from the next song") { v -> set { it.setAudioQuality(v) } }
    SwitchRow("Stream on Wi-Fi only", "Music on this phone still plays anywhere", s.wifiOnlyStreaming, { v -> set { it.setWifiOnly(v) } })
}

@Composable
private fun LibrarySettings() {
    val actions = LocalActions.current
    val local by actions.library.local.collectAsStateWithLifecycle()
    if (local.permitted) SettingRow("Scan for music", if (local.scanning) "Scanning…" else "${local.tracks.size} songs found on this phone", actions.library::scanLocal)
    else SettingRow("Find music on this phone", "Needs permission to see your audio files", actions.requestLocalMusic)

    val busy by actions.library.backupBusy.collectAsStateWithLifecycle()
    val pending by actions.library.pendingBackup.collectAsStateWithLifecycle()
    val messages = rememberMessages()
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(actions.library::saveBackup) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(actions.library::openBackup) }
    fun pick(start: () -> Unit) = try {
        start()
    } catch (_: ActivityNotFoundException) {
        messages.show("This phone has no app for choosing files.")
    }
    Text("Backup", style = Mix.type.titleMedium, color = Mix.colors.text, modifier = Modifier.padding(start = PagePadding, top = 20.dp, bottom = 4.dp))
    SettingRow(
        "Back up library", if (busy) "Working…" else "Saves likes, playlists, history, albums, artists, your lyrics and settings to one file. Your sign-in and AI key are never in it.",
        { if (!busy) pick { save.launch("mix-dept-backup-${LocalDate.now()}.json") } }
    )
    SettingRow("Restore from a backup", "Adds the backup to your library. Nothing is removed.", { if (!busy) pick { open.launch(arrayOf("*/*")) } })
    pending?.let { backup ->
        var withSettings by remember(backup) { mutableStateOf(true) }
        val cancel = { actions.library.pendingBackup.value = null }
        MixDialog("Restore this backup?", "Restore", { actions.library.restoreBackup(backup, withSettings) }, cancel) {
            val day = Instant.ofEpochMilli(backup.createdAtMs).atZone(ZoneId.systemDefault()).toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
            Text("Saved on $day: ${backupFacts(backup)}.", style = Mix.type.bodyMedium)
            Text("It is added to what you have now. Nothing is removed.", style = Mix.type.bodyMedium)
            SwitchRow("Use its settings too", null, withSettings, { withSettings = it })
        }
    }
}

@Composable
private fun Notifications(s: AppSettings) {
    val library = LocalActions.current.library
    val context = LocalContext.current
    // Changes on Android's own page, so look again after coming back.
    var allowed by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    LifecycleResumeEffect(Unit) {
        allowed = Settings.canDrawOverlays(context)
        onPauseOrDispose { }
    }
    val messages = rememberMessages()
    val on = NotificationManagerCompat.from(context).areNotificationsEnabled()
    SettingRow("Playback notification", if (on) "On. Shows controls on your lock screen." else "Off. Turn it on to control music from your lock screen.", {
        context.openSystemPage(Settings.ACTION_APP_NOTIFICATION_SETTINGS, { messages.show("This phone has no notification settings page.") }) {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
    })
    val askPermission = {
        context.openSystemPage(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, { messages.show("This phone has no page for this permission.") }) {
            data = Uri.fromParts("package", context.packageName, null)
        }
    }
    SwitchRow("Lock screen player", "A full-screen player in the colors of the song when you lock the phone while music plays. Swipe up to unlock as usual.", s.lockScreenPlayer, { v ->
        library.updateSettings { it.setLockScreenPlayer(v) }
        if (v && !allowed) askPermission()
    })
    SwitchRow("Music island", "Shows the song around the camera while you use other apps. Tap its lower edge for controls.", s.musicIsland, { v ->
        library.updateSettings { it.setMusicIsland(v) }
        if (v && !allowed) askPermission()
    })
    if ((s.lockScreenPlayer || s.musicIsland) && !allowed) {
        SettingRow("Permission needed", "Tap here and allow MIX DEPT to display over other apps. Until then these two stay hidden.", askPermission, Icons.Rounded.Info)
    }
    if (s.lockScreenPlayer) SettingRow("Doesn't show up?", "Some phones, like Vivo, Xiaomi and Oppo, also need \"Show on lock screen\" and \"Open new windows in the background\" in the app's permissions.", {
        context.openSystemPage(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, { messages.show("This phone has no app info page.") }) { data = Uri.fromParts("package", context.packageName, null) }
    })
}

@Composable
private fun Privacy(s: AppSettings) {
    val library = LocalActions.current.library
    var confirming by remember { mutableStateOf(false) }
    SwitchRow("Pause listening history", "New songs won't affect history, mixes or insights", s.historyPaused, { v -> library.updateSettings { it.setHistoryPaused(v) } })
    SettingRow("Clear listening history", "Also resets mixes, insights and recaps", { confirming = true })
    SettingRow("Clear search history", null, library::clearSearches)
    SettingRow("Where your data lives", "History, playlists and insights stay on this phone. MIX DEPT contacts YouTube Music for songs, LRCLIB for lyrics, and your AI service if you add one.")
    if (confirming) MixDialog("Clear listening history?", "Clear", { library.clearHistory(); confirming = false }, { confirming = false }) {
        Text("This removes every play from this phone and can't be undone.", style = Mix.type.bodyMedium)
    }
}

@Composable
private fun BlockedSongs(title: String, songs: List<BlockedSong>, undo: String, onUndo: (BlockedSong) -> Unit) {
    if (songs.isEmpty()) return
    Text(title, style = Mix.type.titleMedium, color = Mix.colors.text, modifier = Modifier.padding(start = PagePadding, top = 20.dp, bottom = 4.dp))
    songs.forEach { song -> SettingRow(song.title, song.artist) { PillButton(undo, { onUndo(song) }) } }
}

@Composable
private fun Storage(s: AppSettings) {
    val library = LocalActions.current.library
    val bytes by library.cacheBytes.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { library.refreshCache() }
    SettingRow("Streaming cache", "%.0f MB of %d MB used".format(bytes / 1048576.0, MediaCacheProvider.getActiveLimitMb()))
    ChoiceRow("Cache size", listOf(128, 256, 512, 1024), s.cacheLimitMb, { if (it >= 1024) "1 GB" else "$it MB" }, "Applies the next time you open MIX DEPT") { v -> library.updateSettings { it.setCacheLimitMb(v) } }
    SettingRow("Clear streaming cache", "Songs will stream again the next time you play them", library::clearCache)
}

@Composable
private fun Account() {
    val actions = LocalActions.current
    val signedIn by actions.library.signedIn.collectAsStateWithLifecycle()
    if (signedIn) {
        SettingRow("YouTube Music", "Signed in. Home shows your recommendations.")
        SettingRow("Sign out", "Your library on this phone stays", { actions.library.signOut(); actions.catalog.loadHome("") })
    } else SettingRow("Sign in to YouTube Music", "Optional. Gives you your own recommendations.", actions.signIn)
}

@Composable
private fun AiService(s: AppSettings) {
    val library = LocalActions.current.library
    val ai by library.aiState.collectAsStateWithLifecycle()
    var endpoint by remember { mutableStateOf(s.aiEndpoint) }
    var model by remember { mutableStateOf(s.aiModel) }
    var key by remember { mutableStateOf("") }
    val messages = rememberMessages()
    Column(Modifier.padding(horizontal = PagePadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "Optional. Works with any service that accepts OpenAI-style chat requests. Your key is encrypted on this phone, and the service may charge you.",
            style = Mix.type.bodyMedium, color = Mix.colors.secondary
        )
        MixTextField(endpoint, { endpoint = it }, "Service address")
        MixTextField(model, { model = it }, "Model")
        MixTextField(key, { key = it }, if (ai.configured) "Replace saved key" else "Key", secret = true)
    }
    val secure = endpoint.trim().startsWith("https://")
    if (!secure) Text("The address must start with https://", style = Mix.type.bodySmall, color = Mix.colors.accent, modifier = Modifier.padding(horizontal = PagePadding, vertical = 6.dp))
    Row(Modifier.padding(PagePadding), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PillButton("Save", {
            library.saveAi(endpoint, model, key)
            key = ""
            messages.show("AI service saved")
        }, style = PillStyle.ACCENT, enabled = secure && model.isNotBlank())
        if (ai.configured) PillButton("Remove key", library::clearAiKey)
    }
}

private val Notices = listOf(
    "AndroidX, Jetpack Compose, Media3, Room, DataStore, Palette" to "Apache License 2.0",
    "Material Icons" to "Apache License 2.0",
    "Coil, OkHttp" to "Apache License 2.0",
    "Kotlin and kotlinx.coroutines" to "Apache License 2.0",
    "reqwest, tokio, serde, jni" to "MIT or Apache License 2.0"
)

private const val DEVELOPER_PAGE = "https://github.com/praneeth-hari"

@Composable
private fun About() {
    val context = LocalContext.current
    var font by remember { mutableStateOf<String?>(null) }
    SettingRow(stringResource(R.string.brand_full_name), "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
    SettingRow(stringResource(R.string.developed_by, stringResource(R.string.developer_name)), "See more on GitHub", {
        // A phone without a browser simply stays here.
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(DEVELOPER_PAGE))) }
    })
    SettingRow("Lyrics", "Provided by LRCLIB")
    Text("Open-source licenses", style = Mix.type.titleMedium, color = Mix.colors.text, modifier = Modifier.padding(start = PagePadding, top = 20.dp, bottom = 4.dp))
    SettingRow("Inter typeface", "SIL Open Font License 1.1. Tap to read.", {
        font = context.assets.open("licenses/Inter-OFL.txt").bufferedReader().use { it.readText() }
    })
    Notices.forEach { (name, license) -> SettingRow(name, license) }
    font?.let { text -> MixDialog("Inter", "Close", { font = null }, { font = null }, dismiss = "") { Text(text, style = Mix.type.bodySmall) } }
}
