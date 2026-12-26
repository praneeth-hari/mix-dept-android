package app.aeri.mobile.ui.player

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aeri.mobile.LyricLine
import app.aeri.mobile.LyricsData
import app.aeri.mobile.Track
import app.aeri.mobile.data.AppSettings
import app.aeri.mobile.state.Loadable
import app.aeri.mobile.state.LyricsUi
import app.aeri.mobile.state.Route
import app.aeri.mobile.ui.LocalActions
import app.aeri.mobile.ui.components.LoadableContent
import app.aeri.mobile.ui.components.MessageState
import app.aeri.mobile.ui.components.MixDialog
import app.aeri.mobile.ui.components.MixIconButton
import app.aeri.mobile.ui.components.MixSheet
import app.aeri.mobile.ui.components.MixTextField
import app.aeri.mobile.ui.components.PillButton
import app.aeri.mobile.ui.components.RowSkeleton
import app.aeri.mobile.ui.components.SheetAction
import app.aeri.mobile.ui.components.SliderRow
import app.aeri.mobile.ui.components.SwitchRow
import app.aeri.mobile.ui.components.pressable
import app.aeri.mobile.ui.components.shareLink
import app.aeri.mobile.ui.rememberMessages
import app.aeri.mobile.ui.screens.SettingsGroup
import app.aeri.mobile.ui.theme.Mix
import app.aeri.mobile.ui.theme.Motion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Index of the line being sung at [positionMs], or -1 before the first one. */
fun activeLine(lines: List<LyricLine>, positionMs: Long): Int {
    var low = 0
    var high = lines.size
    while (low < high) {
        val mid = (low + high) ushr 1
        if (lines[mid].timeMs <= positionMs) low = mid + 1 else high = mid
    }
    return low - 1
}

@Composable
fun LyricsPage(track: Track, settings: AppSettings, fullScreen: Boolean, onToggleFullScreen: () -> Unit) {
    val actions = LocalActions.current
    val ui by actions.player.lyrics.collectAsStateWithLifecycle()
    val preference by actions.player.trackPreference.collectAsStateWithLifecycle()
    val offset = preference?.lyricsOffsetMs ?: 0L
    var options by remember { mutableStateOf(false) }

    // Someone reading along in full screen is not touching the phone.
    val view = LocalView.current
    DisposableEffect(fullScreen) {
        view.keepScreenOn = fullScreen
        onDispose { view.keepScreenOn = false }
    }

    Column(Modifier.fillMaxSize()) {
        LoadableContentBox(Modifier.weight(1f)) {
            LoadableContent(ui.content, actions.player::loadLyrics, loading = { RowSkeleton(rows = 6) }) { lyrics ->
                if (lyrics == null) MessageState(
                    Icons.Rounded.Lyrics, "No lyrics found", "Search with a different title, or add your own.",
                    action = "Lyrics options", onAction = { options = true }
                ) else LyricsList(track, lyrics, ui, offset, settings)
            }
        }
        val lyrics = (ui.content as? Loadable.Ready)?.data
        if (lyrics != null) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Lyrics: ${lyrics.source}" + if (lyrics.synced) "" else " • not synced",
                style = Mix.type.labelMedium, color = Mix.colors.secondary, modifier = Modifier.weight(1f).padding(start = 12.dp)
            )
            MixIconButton(Icons.Rounded.Tune, "Lyrics options", { options = true }, size = 22.dp)
            MixIconButton(
                if (fullScreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                if (fullScreen) "Leave full screen" else "Full-screen lyrics", onToggleFullScreen
            )
        }
    }
    if (options) LyricsOptions(track, ui, offset, settings) { options = false }
}

@Composable
private fun LoadableContentBox(modifier: Modifier, content: @Composable () -> Unit) =
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) { content() }

@Composable
private fun LyricsList(track: Track, lyrics: LyricsData, ui: LyricsUi, offsetMs: Long, settings: AppSettings) {
    val actions = LocalActions.current
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val progress = actions.player.progress.collectAsStateWithLifecycle()
    // Start each line a touch early so the highlight lands with the voice, not after it.
    val position = remember(offsetMs) { derivedStateOf { progress.value.positionMs + offsetMs + 120L } }
    val active by remember(lyrics, offsetMs) { derivedStateOf { if (lyrics.synced) activeLine(lyrics.lines, position.value) else -1 } }
    val dragged by list.interactionSource.collectIsDraggedAsState()
    var following by remember(lyrics) { mutableStateOf(true) }
    val reduced = Mix.reducedMotion

    LaunchedEffect(dragged) {
        if (dragged) following = false
        else if (!following) {
            delay(4_000)
            following = true
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val anchor = with(LocalDensity.current) { (maxHeight * 0.32f).roundToPx() }
        LaunchedEffect(active, following, lyrics) {
            if (following && active >= 0) {
                // Padding above the list equals the anchor, so offset zero puts a line right on it.
                if (reduced) list.scrollToItem(active) else list.animateScrollToItem(active)
            }
        }
        val top = if (lyrics.synced) with(LocalDensity.current) { anchor.toDp() } else 16.dp
        LazyColumn(
            Modifier.fillMaxSize(),
            state = list,
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = top, bottom = maxHeight * 0.6f)
        ) {
            itemsIndexed(lyrics.lines) { i, line ->
                Line(
                    line = line,
                    isActive = i == active,
                    synced = lyrics.synced,
                    position = { position.value },
                    romanized = ui.romanized?.getOrNull(i)?.takeIf { settings.romanizeLyrics },
                    translated = ui.translated?.getOrNull(i),
                    sizeSp = settings.lyricsSize.sp,
                    onClick = { if (lyrics.synced) actions.player.seekTo((line.timeMs - offsetMs).coerceAtLeast(0L)) },
                    onShare = { actions.share("“${line.text}”\n${track.title} – ${track.artist}\n${shareLink(track)}") }
                )
            }
        }
        if (!following && active >= 0) PillButton(
            "Back to current line",
            { following = true; scope.launch { list.animateScrollToItem(active) } },
            Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)
        )
    }
}

@Composable
private fun Line(
    line: LyricLine,
    isActive: Boolean,
    synced: Boolean,
    position: () -> Long,
    romanized: String?,
    translated: String?,
    sizeSp: Int,
    onClick: () -> Unit,
    onShare: () -> Unit
) {
    val duration = if (Mix.reducedMotion) 0 else Motion.STANDARD
    val alpha by animateFloatAsState(if (isActive || !synced) 1f else 0.42f, tween(duration), label = "line")
    val scale by animateFloatAsState(if (isActive || !synced) 1f else 0.96f, tween(duration), label = "line-scale")
    val size = if (synced) sizeSp else (sizeSp * 0.75f).roundToInt()
    val style = Mix.type.headlineMedium.copy(fontSize = size.sp, lineHeight = (size * 1.333f).sp, fontWeight = if (synced) FontWeight.Bold else FontWeight.Medium)
    Column(
        Modifier.fillMaxWidth()
            .semantics { selected = isActive }
            .graphicsLayer {
                this.alpha = alpha
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0.5f)
            }
            .pressable(onClick, onLongClick = onShare, onLongClickLabel = "Share this line", scale = 1f)
            .padding(vertical = if (synced) 10.dp else 4.dp)
    ) {
        if (isActive && line.words.isNotEmpty()) {
            val now = position()
            val text = Mix.colors.text
            Text(buildAnnotatedString {
                line.words.forEach { w -> withStyle(SpanStyle(text.copy(alpha = if (w.timeMs <= now) 1f else 0.42f))) { append(w.text) } }
            }, style = style)
        } else Text(line.text.ifBlank { "♪" }, style = style, color = Mix.colors.text)
        romanized?.let { Text(it, style = Mix.type.bodyLarge, color = Mix.colors.secondary, modifier = Modifier.padding(top = 2.dp)) }
        translated?.takeIf { it.isNotBlank() && it != line.text }?.let { Text(it, style = Mix.type.bodyLarge, color = Mix.colors.accent, modifier = Modifier.padding(top = 2.dp)) }
    }
}

@Composable
private fun LyricsOptions(track: Track, ui: LyricsUi, offsetMs: Long, settings: AppSettings, onDismiss: () -> Unit) {
    val actions = LocalActions.current
    val ai by actions.library.aiState.collectAsStateWithLifecycle()
    val lyrics = (ui.content as? Loadable.Ready)?.data
    var searching by remember { mutableStateOf(false) }
    var writing by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val messages = rememberMessages()
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val raw = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
            }
            if (raw == null) messages.show("That file couldn't be read.") else actions.player.saveOwnLyrics(raw)
            onDismiss()
        }
    }

    if (searching) {
        var title by remember { mutableStateOf(track.title) }
        var artist by remember { mutableStateOf(track.artist) }
        MixDialog("Search lyrics", "Search", { actions.player.searchLyrics(title.trim(), artist.trim()); onDismiss() }, onDismiss, enabled = title.isNotBlank()) {
            MixTextField(title, { title = it }, "Title")
            MixTextField(artist, { artist = it }, "Artist")
        }
        return
    }
    if (writing) {
        var raw by remember { mutableStateOf("") }
        MixDialog("Add your own lyrics", "Save", { actions.player.saveOwnLyrics(raw); onDismiss() }, onDismiss, enabled = raw.isNotBlank()) {
            MixTextField(raw, { raw = it }, "Plain text or LRC", singleLine = false, minLines = 6)
        }
        return
    }

    MixSheet(onDismiss, "Lyrics") { close ->
        if (lyrics?.synced == true) SliderRow(
            "Timing", offsetMs / 1000f, -5f..5f, { "%+.1f s".format(it) },
            { v -> actions.player.editPreference { it.copy(lyricsOffsetMs = ((v * 10).roundToInt() * 100L).takeIf { ms -> ms != 0L }) } },
            detail = "Move right if the lyrics are late. Saved for this song."
        )
        if (ui.romanized != null) SwitchRow("Romanize", "Show how each line sounds in Latin letters", settings.romanizeLyrics, { on ->
            actions.library.updateSettings { it.setRomanizeLyrics(on) }
        })
        if (lyrics != null) when {
            ui.translated != null -> SheetAction(Icons.Rounded.Translate, "Hide translation", { close { actions.player.hideTranslation() } }, active = true)
            ai.configured -> SheetAction(
                Icons.Rounded.Translate, if (ui.translating) "Translating…" else "Translate to ${settings.lyricsLanguage}",
                { if (!ui.translating) close { actions.player.translateLyrics() } }, detail = "Uses your AI service"
            )
            else -> SheetAction(
                Icons.Rounded.Translate, "Set up translation",
                { close { actions.open(Route.SettingsGroup(SettingsGroup.LYRICS.name)) } }, detail = "Needs your own AI service key"
            )
        }
        SheetAction(Icons.Rounded.Search, "Search with a different title", { searching = true })
        SheetAction(Icons.Rounded.FileOpen, "Open an LRC file", { picker.launch(arrayOf("*/*")) })
        SheetAction(Icons.Rounded.EditNote, "Paste lyrics", { writing = true })
        if (lyrics?.source == "Your lyrics") SheetAction(Icons.Rounded.Close, "Remove your lyrics", { close { actions.player.deleteOwnLyrics() } }, danger = true)
    }
}
