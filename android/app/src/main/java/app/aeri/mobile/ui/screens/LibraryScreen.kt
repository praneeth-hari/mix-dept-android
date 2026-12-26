package app.aeri.mobile.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aeri.mobile.Card
import app.aeri.mobile.Track
import app.aeri.mobile.data.PlaylistSummary
import app.aeri.mobile.domain.SmartPlaylist
import app.aeri.mobile.playback.PlayingFrom
import app.aeri.mobile.state.Route
import app.aeri.mobile.ui.LocalActions
import app.aeri.mobile.ui.LocalHiddenSongs
import app.aeri.mobile.ui.TrackMenuContext
import app.aeri.mobile.ui.components.Artwork
import app.aeri.mobile.ui.components.CardListRow
import app.aeri.mobile.ui.components.ChipRow
import app.aeri.mobile.ui.components.DragHandle
import app.aeri.mobile.ui.components.MessageState
import app.aeri.mobile.ui.components.MixChip
import app.aeri.mobile.ui.components.MixDialog
import app.aeri.mobile.ui.components.MixIconButton
import app.aeri.mobile.ui.components.MixSheet
import app.aeri.mobile.ui.components.MixTextField
import app.aeri.mobile.ui.components.PageHeader
import app.aeri.mobile.ui.components.PagePadding
import app.aeri.mobile.ui.components.PillButton
import app.aeri.mobile.ui.components.PillStyle
import app.aeri.mobile.ui.components.PlaylistDialog
import app.aeri.mobile.ui.components.RowSkeleton
import app.aeri.mobile.ui.components.SectionHeader
import app.aeri.mobile.ui.components.SheetAction
import app.aeri.mobile.ui.components.TrackRow
import app.aeri.mobile.ui.components.cardFallback
import app.aeri.mobile.ui.components.formatLength
import app.aeri.mobile.ui.components.pressable
import app.aeri.mobile.ui.components.rememberReorderState
import app.aeri.mobile.ui.components.reorderRow
import app.aeri.mobile.ui.components.songCount
import app.aeri.mobile.ui.rememberMessages
import app.aeri.mobile.ui.theme.Mix
import app.aeri.mobile.ui.theme.Radius
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

enum class LibraryTab(val label: String) {
    PLAYLISTS("Playlists"), LIKED("Liked"), HISTORY("History"), ALBUMS("Albums"), ARTISTS("Artists"), LOCAL("On this phone")
}

/** Marks a queue that was started from the liked songs. */
const val LIKED_SOURCE = "liked"

/** Lets another screen choose which part of the library opens next. */
object LibraryTabs {
    var wanted: LibraryTab? by mutableStateOf(null)
}

enum class TrackSort(val label: String) { ADDED("Recently added"), TITLE("Title"), ARTIST("Artist"), LENGTH("Length") }

fun List<Track>.arranged(query: String, sort: TrackSort): List<Track> {
    val q = query.trim()
    val found = if (q.isEmpty()) this else filter {
        it.title.contains(q, true) || it.artist.contains(q, true) || it.album?.contains(q, true) == true
    }
    return when (sort) {
        TrackSort.ADDED -> found
        TrackSort.TITLE -> found.sortedBy { it.title.lowercase() }
        TrackSort.ARTIST -> found.sortedWith(compareBy({ it.artist.lowercase() }, { it.title.lowercase() }))
        TrackSort.LENGTH -> found.sortedBy { it.durationSec ?: Int.MAX_VALUE }
    }
}

@Composable
fun LibraryScreen() {
    val actions = LocalActions.current
    var tab by rememberSaveable { mutableStateOf(LibraryTab.PLAYLISTS) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    LaunchedEffect(LibraryTabs.wanted) {
        LibraryTabs.wanted?.let { tab = it; LibraryTabs.wanted = null }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = PagePadding, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Library", style = Mix.type.headlineMedium, color = Mix.colors.text, modifier = Modifier.weight(1f).semantics { heading() })
            MixIconButton(Icons.Rounded.Search, "Search library", { searching = !searching; if (!searching) query = "" }, active = searching)
            MixIconButton(Icons.Rounded.Add, "New playlist", { creating = true })
            MixIconButton(Icons.Rounded.Settings, "Settings", { actions.nav.open(Route.Settings) })
        }
        ChipRow {
            MixChip("Insights & recap", false, { actions.nav.open(Route.Insights) }, icon = Icons.Rounded.BarChart)
            MixChip("Import playlist", false, { importing = true }, icon = Icons.Rounded.FileOpen)
            MixChip("Ask AI", false, actions.showAi, icon = Icons.Rounded.AutoAwesome)
        }
        if (searching) MixTextField(query, { query = it }, "Search ${tab.label.lowercase()}", Modifier.padding(horizontal = PagePadding).padding(bottom = 4.dp))
        ChipRow { LibraryTab.entries.forEach { t -> MixChip(t.label, t == tab, { tab = t }) } }
        when (tab) {
            LibraryTab.PLAYLISTS -> PlaylistList(query) { creating = true }
            LibraryTab.LIKED -> {
                val liked by actions.library.favorites.collectAsStateWithLifecycle()
                TrackCollection(liked, query, Icons.Rounded.FavoriteBorder, "No liked songs yet", "Tap the heart on any song to keep it here.", "Remove from Liked", actions.library::unlikeAll, PlayingFrom(LIKED_SOURCE, "library", "Liked songs"))
            }
            LibraryTab.HISTORY -> HistoryList(query)
            LibraryTab.ALBUMS -> {
                val albums by actions.library.albums.collectAsStateWithLifecycle()
                CardList(
                    albums.map { Card(it.id, it.title, it.artist, if (it.id.startsWith("MPREb_")) "album" else "playlist", it.thumbUrl) },
                    query, Icons.Rounded.Album, "No saved albums yet", "Open an album or playlist and tap Save."
                )
            }
            LibraryTab.ARTISTS -> {
                val artists by actions.library.artists.collectAsStateWithLifecycle()
                CardList(artists.map { Card(it.id, it.name, "", "artist", it.thumbUrl) }, query, Icons.Rounded.Person, "No artists yet", "Open an artist and tap Follow.")
            }
            LibraryTab.LOCAL -> LocalList(query)
        }
    }

    if (creating) PlaylistDialog("New playlist", "Create", onDismiss = { creating = false }) { name, description ->
        actions.library.createPlaylist(name, description)
        creating = false
    }
    if (importing) ImportDialog { importing = false }
}

@Composable
internal fun NoMatches(query: String) = MessageState(Icons.Rounded.SearchOff, "No matches", "Nothing here matches “${query.trim()}”.")

@Composable
private fun PlaylistList(query: String, onCreate: () -> Unit) {
    val actions = LocalActions.current
    val all by actions.library.playlists.collectAsStateWithLifecycle()
    val shown = all.filter { it.name.contains(query.trim(), true) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pagePadding(LocalBottomSpace.current)) {
        when {
            all.isEmpty() -> item {
                MessageState(Icons.AutoMirrored.Rounded.QueueMusic, "No playlists yet", "Make one from songs you like, or bring one in from another app.", action = "New playlist", onAction = onCreate)
            }
            shown.isEmpty() && SmartPlaylist.entries.none { it.label.contains(query.trim(), true) } -> item { NoMatches(query) }
        }
        items(shown, key = { it.id }) { p -> PlaylistRow(p) { actions.nav.open(Route.Playlist(p.id)) } }
        val smart = SmartPlaylist.entries.filter { it.label.contains(query.trim(), true) }
        if (smart.isNotEmpty()) item(key = "smart") { SectionHeader("Smart playlists", subtitle = "Fill themselves from what you play") }
        items(smart, key = { it.name }) { kind ->
            Row(
                Modifier.fillMaxWidth().pressable({ actions.nav.open(Route.Smart(kind)) }, scale = 0.985f).heightIn(min = 72.dp).padding(horizontal = PagePadding),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SmartCover(kind, Modifier.size(56.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(kind.label, style = Mix.type.titleSmall, color = Mix.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(kind.detail, style = Mix.type.bodySmall, color = Mix.colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun SmartCover(kind: SmartPlaylist, modifier: Modifier) {
    val icon = when (kind) {
        SmartPlaylist.TOP_MONTH -> Icons.AutoMirrored.Rounded.TrendingUp
        SmartPlaylist.NOT_LATELY -> Icons.Rounded.FavoriteBorder
        SmartPlaylist.ADDED_WEEK -> Icons.Rounded.LibraryAdd
        SmartPlaylist.FORGOTTEN -> Icons.Rounded.History
        SmartPlaylist.TOP_EVER -> Icons.Rounded.EmojiEvents
    }
    val accent = Mix.colors.accent
    Box(modifier.clip(Radius.art).background(Brush.linearGradient(listOf(accent, accent.copy(alpha = 0.45f)))), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = Mix.colors.onAccent)
    }
}

/** A playlist that fills itself. Its songs can be played, or kept as an ordinary playlist. */
@Composable
fun SmartPlaylistScreen(kind: SmartPlaylist) {
    val actions = LocalActions.current
    val loaded by remember(kind) { actions.library.smartPlaylist(kind) }.collectAsStateWithLifecycle(null)
    val hidden = LocalHiddenSongs.current
    val tracks = loaded.orEmpty().filter { it.id !in hidden }
    val from = PlayingFrom("smart:${kind.name}", "playlist", kind.label)
    Column(Modifier.fillMaxSize()) {
        PageHeader("", actions.nav::back) {
            if (tracks.isNotEmpty()) {
                MixIconButton(Icons.AutoMirrored.Rounded.QueueMusic, "Add all to queue", { actions.player.addToQueue(tracks) })
                MixIconButton(Icons.AutoMirrored.Rounded.PlaylistAdd, "Save as a playlist", { actions.library.createPlaylist(kind.label, tracks = tracks) })
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = pagePadding(LocalBottomSpace.current)) {
            item(key = "header") {
                Column(Modifier.fillMaxWidth().padding(PagePadding)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SmartCover(kind, Modifier.size(112.dp))
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text(kind.label, style = Mix.type.headlineSmall, color = Mix.colors.text, modifier = Modifier.semantics { heading() })
                            Text(kind.detail, style = Mix.type.bodySmall, color = Mix.colors.secondary, modifier = Modifier.padding(vertical = 4.dp))
                            if (tracks.isNotEmpty()) Text(listFacts(tracks), style = Mix.type.bodySmall, color = Mix.colors.secondary)
                        }
                    }
                    if (tracks.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PlayPauseButton(from, { actions.player.playAll(tracks, from = from) }, Modifier.weight(1f))
                        PillButton("Shuffle", { actions.player.playAll(tracks, shuffle = true, from = from) }, Modifier.weight(1f), Icons.Rounded.Shuffle)
                    }
                }
            }
            if (loaded == null) item { RowSkeleton() }
            else if (tracks.isEmpty()) item { MessageState(Icons.AutoMirrored.Rounded.QueueMusic, "Nothing here yet", kind.empty) }
            items(tracks, key = { it.id }) { t -> TrackRow(t, { actions.player.play(t, tracks, from = from) }) }
        }
    }
}

@Composable
private fun PlaylistRow(p: PlaylistSummary, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().pressable(onClick, scale = 0.985f).heightIn(min = 72.dp).padding(horizontal = PagePadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Artwork(p.customArtUri ?: p.coverThumb, Modifier.size(56.dp), fallback = cardFallback("playlist"))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.name, style = Mix.type.titleSmall, color = Mix.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(songCount(p.trackCount), p.description).filter { it.isNotBlank() }.joinToString(" • "),
                style = Mix.type.bodySmall, color = Mix.colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CardList(cards: List<Card>, query: String, icon: ImageVector, emptyTitle: String, emptyBody: String) {
    val actions = LocalActions.current
    val shown = cards.filter { it.title.contains(query.trim(), true) || it.subtitle.contains(query.trim(), true) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pagePadding(LocalBottomSpace.current)) {
        if (cards.isEmpty()) item { MessageState(icon, emptyTitle, emptyBody) }
        else if (shown.isEmpty()) item { NoMatches(query) }
        items(shown, key = { it.id }) { CardListRow(it) { actions.openCard(it) } }
    }
}

/** The bar shown while several songs are selected. */
@Composable
internal fun SelectionBar(selected: List<Track>, removeLabel: String?, onRemove: () -> Unit, onDone: () -> Unit) {
    val actions = LocalActions.current
    val any = selected.isNotEmpty()
    Row(Modifier.fillMaxWidth().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        MixIconButton(Icons.Rounded.Close, "Stop selecting", onDone)
        Text("${selected.size} selected", style = Mix.type.titleSmall, color = Mix.colors.text, modifier = Modifier.weight(1f))
        MixIconButton(Icons.AutoMirrored.Rounded.PlaylistPlay, "Play next", { actions.player.playNext(selected); onDone() }, enabled = any)
        MixIconButton(Icons.AutoMirrored.Rounded.QueueMusic, "Add to queue", { actions.player.addToQueue(selected); onDone() }, enabled = any)
        MixIconButton(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add to playlist", { actions.showAddToPlaylist(selected); onDone() }, enabled = any)
        if (removeLabel == null) MixIconButton(Icons.Rounded.Favorite, "Like selected songs", { actions.library.likeAll(selected); onDone() }, enabled = any)
        if (removeLabel != null) MixIconButton(Icons.Rounded.Delete, removeLabel, { onRemove(); onDone() }, enabled = any)
    }
}

@Composable
internal fun SortSheet(current: TrackSort, onPick: (TrackSort) -> Unit, onDismiss: () -> Unit, original: String = TrackSort.ADDED.label) = MixSheet(onDismiss, "Sort by") { close ->
    TrackSort.entries.forEach { s -> SheetAction(Icons.Rounded.Sort, if (s == TrackSort.ADDED) original else s.label, { close { onPick(s) } }, active = s == current) }
}

/** A sortable, searchable, multi-selectable list of songs. */
@Composable
private fun TrackCollection(
    tracks: List<Track>,
    query: String,
    emptyIcon: ImageVector,
    emptyTitle: String,
    emptyBody: String,
    removeLabel: String?,
    onRemove: (List<Track>) -> Unit,
    from: PlayingFrom? = null,
    extraAction: @Composable () -> Unit = {}
) {
    val actions = LocalActions.current
    var sort by rememberSaveable { mutableStateOf(TrackSort.ADDED) }
    var sorting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>?>(null) }
    val shown = remember(tracks, query, sort) { tracks.arranged(query, sort) }
    BackHandler(selected != null) { selected = null }

    selected?.let { ids ->
        val chosen = shown.filter { it.id in ids }
        SelectionBar(chosen, removeLabel, { onRemove(chosen) }) { selected = null }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pagePadding(LocalBottomSpace.current)) {
        if (tracks.isEmpty()) item { MessageState(emptyIcon, emptyTitle, emptyBody) }
        else if (shown.isEmpty()) item { NoMatches(query) }
        else if (selected == null) item(key = "controls") {
            Row(Modifier.fillMaxWidth().padding(start = PagePadding, end = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(songCount(shown.size), style = Mix.type.bodySmall, color = Mix.colors.secondary, modifier = Modifier.weight(1f))
                extraAction()
                MixIconButton(Icons.Rounded.Sort, "Sort: ${sort.label}", { sorting = true })
                MixIconButton(Icons.Rounded.Checklist, "Select songs", { selected = emptySet() })
                MixIconButton(Icons.Rounded.Shuffle, "Shuffle all", { actions.player.playAll(shown, shuffle = true, from = from) })
                MixIconButton(Icons.Rounded.PlayArrow, "Play all", { actions.player.playAll(shown, from = from) }, active = true, size = 28.dp)
            }
        }
        items(shown, key = { it.id }) { t ->
            val ids = selected
            TrackRow(
                t,
                { if (ids == null) actions.player.play(t, shown, from = from) else selected = if (t.id in ids) ids - t.id else ids + t.id },
                selected = ids?.contains(t.id),
                onLongClick = { selected = (ids ?: emptySet()) + t.id },
                menuContext = removeLabel?.let { TrackMenuContext(it) { onRemove(listOf(t)) } }
            )
        }
    }
    if (sorting) SortSheet(sort, { sort = it }, { sorting = false })
}

@Composable
private fun LocalList(query: String) {
    val actions = LocalActions.current
    val local by actions.library.local.collectAsStateWithLifecycle()
    when {
        !local.permitted -> MessageState(
            Icons.Rounded.Folder, "Play music stored on this phone", "MIX DEPT needs permission to find your audio files. They stay on your phone.",
            action = "Allow access", onAction = actions.requestLocalMusic
        )
        local.scanning && local.tracks.isEmpty() -> RowSkeleton()
        else -> TrackCollection(local.tracks, query, Icons.Rounded.Folder, "No music found", "Copy some songs to this phone, then scan again.", null, {}) {
            MixIconButton(Icons.Rounded.Refresh, "Scan again", actions.library::scanLocal)
        }
    }
}

@Composable
private fun HistoryList(query: String) {
    val actions = LocalActions.current
    val rows by actions.library.history.collectAsStateWithLifecycle()
    val q = query.trim()
    val shown = rows.filter { it.track.title.contains(q, true) || it.track.artist.contains(q, true) }
    val zone = ZoneId.systemDefault()
    val days = remember(shown) { shown.groupBy { Instant.ofEpochMilli(it.playedAtMs).atZone(zone).toLocalDate() } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pagePadding(LocalBottomSpace.current)) {
        if (rows.isEmpty()) item { MessageState(Icons.Rounded.History, "No listening history", "Songs you play show up here.") }
        else if (shown.isEmpty()) item { NoMatches(query) }
        days.forEach { (day, plays) ->
            item(key = "day-$day") {
                Text(dayLabel(day), style = Mix.type.titleMedium, color = Mix.colors.text, modifier = Modifier.padding(start = PagePadding, top = 16.dp, bottom = 4.dp).semantics { heading() })
            }
            itemsIndexed(plays, key = { i, p -> "${p.playedAtMs}-${p.track.id}-$i" }) { _, p -> TrackRow(p.track, { actions.player.play(p.track) }) }
        }
    }
}

private fun dayLabel(day: LocalDate): String {
    val today = LocalDate.now()
    return when (day) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    }
}

@Composable
private fun ImportDialog(onDismiss: () -> Unit) {
    val actions = LocalActions.current
    val context = LocalContext.current
    val messages = rememberMessages()
    val scope = rememberCoroutineScope()
    var raw by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
            }
            if (text.isNullOrBlank()) messages.show("That file couldn't be read.") else raw = text
        }
    }
    MixDialog("Import playlist", "Import", { actions.library.importPlaylist(raw); onDismiss() }, onDismiss, enabled = raw.isNotBlank()) {
        PillButton("Choose a file", { picker.launch(arrayOf("*/*")) }, icon = Icons.Rounded.FileOpen)
        MixTextField(raw, { raw = it }, "Or paste M3U8 or JSON", singleLine = false, minLines = 4)
    }
}

/** "101 songs • 6 hr 17 min" */
internal fun listFacts(tracks: List<Track>): String {
    val seconds = tracks.sumOf { it.durationSec ?: 0 }
    return songCount(tracks.size) + if (seconds >= 30) " • ${formatLength(seconds)}" else ""
}

/** Starts a page's songs, or pauses and resumes them when they are the ones playing. */
@Composable
internal fun PlayPauseButton(from: PlayingFrom, onStart: () -> Unit, modifier: Modifier = Modifier) {
    val player = LocalActions.current.player
    val state by player.state.collectAsStateWithLifecycle()
    val here = state.from?.id == from.id
    val pause = here && state.isPlaying
    PillButton(
        if (pause) "Pause" else if (here) "Resume" else "Play", { if (here) player.togglePlay() else onStart() },
        modifier, if (pause) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, PillStyle.ACCENT
    )
}

@Composable
fun PlaylistScreen(id: Long) {
    val actions = LocalActions.current
    val library = actions.library
    val playlist by remember(id) { library.playlist(id) }.collectAsStateWithLifecycle(null)
    val loaded by remember(id) { library.playlistTracks(id) }.collectAsStateWithLifecycle(null)
    val tracks = loaded.orEmpty()
    val name = playlist?.name ?: "Playlist"
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf(TrackSort.ADDED) }
    var selected by remember { mutableStateOf<Set<String>?>(null) }
    var menu by remember { mutableStateOf(false) }
    var sorting by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    BackHandler(selected != null) { selected = null }

    val shown = remember(tracks, query, sort) { tracks.arranged(query, sort) }
    val reorder = rememberReorderState(shown) { it.id }
    val from = PlayingFrom("playlist:$id", "playlist", name)
    // Positions only mean something when the whole playlist is shown in its own order.
    val canReorder = sort == TrackSort.ADDED && query.isBlank() && selected == null

    Column(Modifier.fillMaxSize()) {
        val ids = selected
        if (ids != null) {
            val chosen = shown.filter { it.id in ids }
            SelectionBar(chosen, "Remove from playlist", { library.removeFromPlaylist(id, chosen, tracks) }) { selected = null }
        } else PageHeader("", actions.nav::back) {
            MixIconButton(Icons.Rounded.Search, "Search playlist", { searching = !searching; if (!searching) query = "" }, active = searching)
            MixIconButton(Icons.Rounded.MoreVert, "Playlist options", { menu = true })
        }
        if (searching) MixTextField(query, { query = it }, "Search in playlist", Modifier.padding(horizontal = PagePadding))
        LazyColumn(Modifier.fillMaxSize(), state = reorder.list, contentPadding = pagePadding(LocalBottomSpace.current)) {
            if (selected == null) item(key = "header") {
                Column(Modifier.fillMaxWidth().padding(PagePadding)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Artwork(playlist?.customArtUri ?: tracks.firstOrNull()?.thumbUrl, Modifier.size(112.dp), px = 400, fallback = cardFallback("playlist"))
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text(name, style = Mix.type.headlineSmall, color = Mix.colors.text, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                            Text(listFacts(tracks), style = Mix.type.bodySmall, color = Mix.colors.secondary)
                            playlist?.description?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = Mix.type.bodySmall, color = Mix.colors.secondary, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                    if (tracks.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PlayPauseButton(from, { actions.player.playAll(shown, from = from) }, Modifier.weight(1f))
                        PillButton("Shuffle", { actions.player.playAll(shown, shuffle = true, from = from) }, Modifier.weight(1f), Icons.Rounded.Shuffle)
                    }
                }
            }
            when {
                loaded == null -> item { RowSkeleton() }
                tracks.isEmpty() -> item { MessageState(Icons.AutoMirrored.Rounded.QueueMusic, "This playlist is empty", "Open the menu on any song and choose “Add to playlist”.") }
                shown.isEmpty() -> item { NoMatches(query) }
            }
            itemsIndexed(reorder.items, key = { _, t -> t.id }) { i, t ->
                TrackRow(
                    t,
                    { if (ids == null) actions.player.play(t, shown, from = from) else selected = if (t.id in ids) ids - t.id else ids + t.id },
                    modifier = Modifier.reorderRow(reorder, t.id),
                    selected = ids?.contains(t.id),
                    menuContext = TrackMenuContext("Remove from playlist") { library.removeFromPlaylist(id, listOf(t), tracks) },
                    trailing = if (!canReorder) null else {
                        {
                            MixIconButton(Icons.Rounded.MoreVert, "Options for ${t.title}", {
                                actions.showTrackMenu(t, TrackMenuContext("Remove from playlist") { library.removeFromPlaylist(id, listOf(t), tracks) })
                            }, size = 20.dp)
                            DragHandle(reorder, t.id, t.title, i, reorder.items.size) { from, to ->
                                library.reorderPlaylist(id, tracks.toMutableList().apply { add(to, removeAt(from)) })
                            }
                        }
                    }
                )
            }
        }
    }

    if (menu) MixSheet({ menu = false }) { close ->
        if (tracks.isNotEmpty()) {
            SheetAction(Icons.AutoMirrored.Rounded.QueueMusic, "Add all to queue", { close { actions.player.addToQueue(tracks) } })
            SheetAction(Icons.Rounded.Checklist, "Select songs", { close { selected = emptySet() } })
            SheetAction(Icons.Rounded.Sort, "Sort by", { close { sorting = true } }, detail = sort.label)
            SheetAction(Icons.Rounded.IosShare, "Export as M3U8", { close { actions.share(library.exportPlaylist(name, tracks)) } })
        }
        SheetAction(Icons.Rounded.Edit, "Edit details", { close { editing = true } })
        SheetAction(Icons.Rounded.ContentCopy, "Duplicate", { close { library.duplicatePlaylist(id, "$name (copy)") } })
        SheetAction(Icons.Rounded.Delete, "Delete playlist", { close { library.deletePlaylist(id); actions.nav.back() } }, danger = true)
    }
    if (sorting) SortSheet(sort, { sort = it }, { sorting = false })
    if (editing) EditPlaylistDialog(name, playlist?.description.orEmpty(), playlist?.customArtUri, { editing = false }) { n, d, art ->
        library.updatePlaylist(id, n, d, art)
        editing = false
    }
}

@Composable
private fun EditPlaylistDialog(name: String, description: String, art: String?, onDismiss: () -> Unit, onSave: (String, String, String?) -> Unit) {
    var n by remember { mutableStateOf(name) }
    var d by remember { mutableStateOf(description) }
    var a by remember { mutableStateOf(art.orEmpty()) }
    MixDialog("Edit playlist", "Save", { onSave(n, d, a.trim().ifEmpty { null }) }, onDismiss, enabled = n.isNotBlank()) {
        MixTextField(n, { n = it }, "Name")
        MixTextField(d, { d = it }, "Description", singleLine = false)
        MixTextField(a, { a = it }, "Cover image address (optional)")
    }
}
