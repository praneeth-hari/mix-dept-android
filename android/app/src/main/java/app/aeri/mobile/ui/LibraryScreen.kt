package app.aeri.mobile.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.aeri.mobile.MainViewModel
import app.aeri.mobile.Track
import app.aeri.mobile.UiState
import app.aeri.mobile.data.PlaylistSummary
import coil.compose.AsyncImage

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    state: UiState,
    vm: MainViewModel,
    subTab: Int, // 0=Playlists, 1=Liked, 2=History, 3=Albums, 4=Artists, 5=Local
    onSubTabChange: (Int) -> Unit,
    selectedPlaylistId: Long?,
    onSelectPlaylist: (Long?) -> Unit,
    onOpenAi: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenStats: () -> Unit,
    onRequestLocalPermission: () -> Unit,
    onTrackMore: (Track) -> Unit
) {
    var showCreatePlaylist by remember { mutableStateOf(false) }
    var showImportPlaylist by remember { mutableStateOf(false) }
    var libraryQuery by remember { mutableStateOf("") }
    var sortAsc by remember { mutableStateOf(false) }
    var multiSelect by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }

    if (selectedPlaylistId != null) {
        PlaylistDetailScreen(
            playlistId = selectedPlaylistId,
            state = state,
            vm = vm,
            onBack = { onSelectPlaylist(null) },
            onTrackMore = onTrackMore
        )
        return
    }

    val tabs = listOf("Playlists", "Liked", "History", "Albums", "Artists", "Local")

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Library", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Row {
                IconButton(onClick = { showCreatePlaylist = true }) {
                    Icon(Icons.Default.Add, contentDescription = "New Playlist")
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Default.Settings, contentDescription = "Settings")
                }
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item { LibraryAction("Stats & Recap", Icons.Default.BarChart, onOpenStats) }
            item { LibraryAction("Import playlist", Icons.Default.FileOpen) { showImportPlaylist = true } }
            item { LibraryAction("AI Assistant", Icons.Default.AutoAwesome, onOpenAi) }
        }

        OutlinedTextField(
            value = libraryQuery,
            onValueChange = { libraryQuery = it },
            placeholder = { Text("Filter library...") },
            singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (libraryQuery.isNotEmpty()) {
                    IconButton(onClick = { libraryQuery = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear")
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
        )

        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            tabs.forEachIndexed { index, label ->
                FilterChip(
                    selected = subTab == index,
                    onClick = { onSubTabChange(index); multiSelect = false; selectedIds = emptySet() },
                    label = { Text(label) }
                )
            }
        }

        when (subTab) {
            0 -> {
                val filtered = state.playlists.filter {
                    libraryQuery.isBlank() || it.name.contains(libraryQuery, ignoreCase = true)
                }
                if (filtered.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.LibraryMusic, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
                            Spacer(Modifier.height(8.dp))
                            Text("No playlists yet", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = { showCreatePlaylist = true }) { Text("Create Playlist") }
                        }
                    }
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(filtered, key = { it.id }) { pl ->
                            PlaylistRow(pl = pl, onClick = { onSelectPlaylist(pl.id) })
                        }
                    }
                }
            }
            1 -> {
                val base = state.favorites.filter {
                    libraryQuery.isBlank() ||
                        it.title.contains(libraryQuery, ignoreCase = true) ||
                        it.artist.contains(libraryQuery, ignoreCase = true)
                }
                val list = if (sortAsc) base.sortedBy { it.title.lowercase() } else base
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${list.size} liked songs", style = MaterialTheme.typography.bodySmall)
                    Row {
                        TextButton(onClick = { sortAsc = !sortAsc }) {
                            Text(if (sortAsc) "A-Z" else "Recent")
                        }
                        if (multiSelect && selectedIds.isNotEmpty()) {
                            TextButton(onClick = {
                                vm.bulkRemoveFavorites(selectedIds.toList())
                                selectedIds = emptySet()
                                multiSelect = false
                            }) {
                                Text("Remove (${selectedIds.size})", color = MaterialTheme.colorScheme.error)
                            }
                        }
                        TextButton(onClick = { multiSelect = !multiSelect; selectedIds = emptySet() }) {
                            Text(if (multiSelect) "Done" else "Select")
                        }
                    }
                }
                if (list.isEmpty()) {
                    EmptyState(Icons.Default.FavoriteBorder, if (libraryQuery.isBlank()) "Songs you like appear here. Tap the heart in the player or a song's options menu." else "No liked songs match your filter")
                }
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(list, key = { it.id }) { t ->
                        TrackRowItem(
                            track = t,
                            isCurrent = t.id == state.currentTrack?.id,
                            compact = state.settings.compactMode,
                            selectable = multiSelect,
                            selected = t.id in selectedIds,
                            onToggleSelect = {
                                selectedIds = if (t.id in selectedIds) selectedIds - t.id else selectedIds + t.id
                            },
                            onMoreClick = { onTrackMore(t) },
                            onClick = { vm.playTrack(t, list) }
                        )
                    }
                }
            }
            2 -> {
                val list = state.historyTimeline.filter {
                    libraryQuery.isBlank() ||
                        it.track.title.contains(libraryQuery, ignoreCase = true) ||
                        it.track.artist.contains(libraryQuery, ignoreCase = true)
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${list.size} plays logged", style = MaterialTheme.typography.bodySmall)
                    if (list.isNotEmpty()) {
                        TextButton(onClick = { vm.clearListeningHistory() }) { Text("Clear History") }
                    }
                }
                if (list.isEmpty()) {
                    EmptyState(Icons.Default.History, if (libraryQuery.isBlank()) "Songs you play appear here" else "No history matches your filter")
                }
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    itemsIndexed(list) { _, item ->
                        TrackRowItem(
                            track = item.track,
                            isCurrent = item.track.id == state.currentTrack?.id,
                            compact = state.settings.compactMode,
                            onMoreClick = { onTrackMore(item.track) },
                            onClick = { vm.playTrack(item.track) }
                        )
                    }
                }
            }
            3 -> {
                val albums = state.savedAlbums.filter {
                    libraryQuery.isBlank() || it.title.contains(libraryQuery, ignoreCase = true)
                }
                if (albums.isEmpty()) {
                    EmptyState(Icons.Default.Album, if (libraryQuery.isBlank()) "No saved albums yet. Open an album and tap Save." else "No albums match your filter")
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(albums, key = { it.id }) { alb ->
                            ListItem(
                                headlineContent = { Text(alb.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                supportingContent = { Text(alb.artist, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                leadingContent = {
                                    AsyncImage(
                                        model = alb.thumbUrl,
                                        contentDescription = alb.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(52.dp).clip(RoundedCornerShape(8.dp))
                                    )
                                },
                                modifier = Modifier.clickable { onOpenAlbum(alb.id) }
                            )
                        }
                    }
                }
            }
            4 -> {
                val artists = state.followedArtists.filter {
                    libraryQuery.isBlank() || it.name.contains(libraryQuery, ignoreCase = true)
                }
                if (artists.isEmpty()) {
                    EmptyState(Icons.Default.Person, if (libraryQuery.isBlank()) "No followed artists yet. Open an artist and tap Follow." else "No artists match your filter")
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(artists, key = { it.id }) { art ->
                            ListItem(
                                headlineContent = { Text(art.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                leadingContent = {
                                    AsyncImage(
                                        model = art.thumbUrl,
                                        contentDescription = art.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(52.dp).clip(RoundedCornerShape(26.dp))
                                    )
                                },
                                modifier = Modifier.clickable { onOpenArtist(art.id) }
                            )
                        }
                    }
                }
            }
            else -> {
                if (!state.hasLocalPermission) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                            Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(48.dp))
                            Spacer(Modifier.height(8.dp))
                            Text("Grant audio permission to play local music files stored on your device.")
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = onRequestLocalPermission) { Text("Allow Local Audio") }
                        }
                    }
                } else {
                    val local = state.localTracks.filter {
                        libraryQuery.isBlank() ||
                            it.title.contains(libraryQuery, ignoreCase = true) ||
                            it.artist.contains(libraryQuery, ignoreCase = true)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${local.size} local files", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { vm.scanLocalMusic() }) { Text("Rescan") }
                    }
                    if (local.isEmpty()) {
                        EmptyState(Icons.Default.Folder, if (libraryQuery.isBlank()) "No audio files found on this device" else "No local files match your filter")
                    }
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(local, key = { it.id }) { t ->
                            TrackRowItem(
                                track = t,
                                isCurrent = t.id == state.currentTrack?.id,
                                compact = state.settings.compactMode,
                                onMoreClick = { onTrackMore(t) },
                                onClick = { vm.playTrack(t, local) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreatePlaylist) {
        CreatePlaylistDialog(
            onDismiss = { showCreatePlaylist = false },
            onCreate = { name, desc ->
                vm.createPlaylist(name, desc)
                showCreatePlaylist = false
            }
        )
    }

    if (showImportPlaylist) {
        ImportPlaylistDialog(
            onDismiss = { showImportPlaylist = false },
            onImport = { raw ->
                vm.importPlaylist(raw)
                showImportPlaylist = false
            }
        )
    }
}

@Composable
private fun LibraryAction(label: String, icon: ImageVector, onClick: () -> Unit) {
    AssistChip(
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)) }
    )
}

@Composable
private fun PlaylistRow(pl: PlaylistSummary, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!pl.coverThumb.isNullOrBlank()) {
            AsyncImage(
                model = pl.coverThumb,
                contentDescription = pl.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp))
            )
        } else {
            Box(
                modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.MusicNote, contentDescription = null)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(pl.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${pl.trackCount} tracks" + if (pl.description.isNotBlank()) " • ${pl.description}" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun PlaylistDetailScreen(
    playlistId: Long,
    state: UiState,
    vm: MainViewModel,
    onBack: () -> Unit,
    onTrackMore: (Track) -> Unit
) {
    val playlist by vm.observePlaylist(playlistId).collectAsState(initial = null)
    val tracks by vm.observePlaylistTracks(playlistId).collectAsState(initial = emptyList())
    var query by remember { mutableStateOf("") }
    var sortByTitle by remember { mutableStateOf(false) }
    var showEdit by remember { mutableStateOf(false) }
    val context = LocalContext.current

    val displayed = remember(tracks, query, sortByTitle) {
        val f = if (query.isBlank()) tracks else tracks.filter {
            it.title.contains(query, ignoreCase = true) || it.artist.contains(query, ignoreCase = true)
        }
        if (sortByTitle) f.sortedBy { it.title.lowercase() } else f
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(playlist?.name ?: "Playlist", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton(onClick = { showEdit = true }) { Icon(Icons.Default.Edit, contentDescription = "Edit") }
            IconButton(onClick = {
                val m3u = vm.exportPlaylistM3u8(playlist?.name ?: "Playlist", tracks)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, m3u)
                }
                context.startActivity(Intent.createChooser(intent, "Share / Export Playlist"))
            }) { Icon(Icons.Default.Share, contentDescription = "Share/Export") }
            IconButton(onClick = {
                vm.duplicatePlaylist(playlistId, "${playlist?.name ?: "Playlist"} (Copy)")
            }) { Icon(Icons.Default.ContentCopy, contentDescription = "Duplicate") }
            IconButton(onClick = {
                vm.deletePlaylist(playlistId)
                onBack()
            }) { Icon(Icons.Default.Delete, contentDescription = "Delete") }
        }

        if (!playlist?.description.isNullOrBlank()) {
            Text(
                playlist!!.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { if (displayed.isNotEmpty()) vm.playTrack(displayed.first(), displayed) },
                enabled = displayed.isNotEmpty()
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("Play All")
            }
            OutlinedButton(
                onClick = { if (displayed.isNotEmpty()) vm.playTrack(displayed.random(), displayed, shuffle = true) },
                enabled = displayed.isNotEmpty()
            ) {
                Icon(Icons.Default.Shuffle, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("Shuffle")
            }
            OutlinedButton(
                onClick = { vm.addAllToQueue(displayed) },
                enabled = displayed.isNotEmpty()
            ) {
                Text("+ Queue")
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search in playlist...") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            FilterChip(selected = sortByTitle, onClick = { sortByTitle = !sortByTitle }, label = { Text("A-Z") })
        }

        LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
            itemsIndexed(displayed, key = { _, t -> t.id }) { idx, track ->
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.weight(1f)) {
                        TrackRowItem(
                            track = track,
                            isCurrent = track.id == state.currentTrack?.id,
                            compact = state.settings.compactMode,
                            onMoreClick = { onTrackMore(track) },
                            onClick = { vm.playTrack(track, displayed) }
                        )
                    }
                    if (!sortByTitle && query.isBlank()) {
                        IconButton(onClick = { vm.movePlaylistTrack(playlistId, tracks, idx, idx - 1) }, enabled = idx > 0) {
                            Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Move Up")
                        }
                        IconButton(onClick = { vm.movePlaylistTrack(playlistId, tracks, idx, idx + 1) }, enabled = idx < tracks.lastIndex) {
                            Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Move Down")
                        }
                    }
                    IconButton(onClick = { vm.removeTrackFromPlaylist(playlistId, track.id) }) {
                        Icon(Icons.Default.Close, contentDescription = "Remove")
                    }
                }
            }
        }
    }

    if (showEdit && playlist != null) {
        var name by remember { mutableStateOf(playlist!!.name) }
        var desc by remember { mutableStateOf(playlist!!.description) }
        var art by remember { mutableStateOf(playlist!!.customArtUri ?: "") }
        AlertDialog(
            onDismissRequest = { showEdit = false },
            title = { Text("Edit Playlist") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description") })
                    OutlinedTextField(value = art, onValueChange = { art = it }, label = { Text("Custom Art URL (optional)") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (name.isNotBlank()) {
                        vm.updatePlaylist(playlistId, name, desc, art.ifBlank { null })
                    }
                    showEdit = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showEdit = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun CreatePlaylistDialog(onDismiss: () -> Unit, onCreate: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Playlist") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Playlist name") }, singleLine = true)
                OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description (optional)") })
            }
        },
        confirmButton = {
            TextButton(onClick = { if (name.isNotBlank()) onCreate(name, desc) }) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ImportPlaylistDialog(onDismiss: () -> Unit, onImport: (String) -> Unit) {
    var raw by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import M3U8 or JSON Playlist") },
        text = {
            OutlinedTextField(
                value = raw,
                onValueChange = { raw = it },
                label = { Text("Paste M3U8 or JSON content") },
                minLines = 5,
                maxLines = 10
            )
        },
        confirmButton = {
            TextButton(onClick = { if (raw.isNotBlank()) onImport(raw) }) { Text("Import") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun AddToPlaylistDialog(
    track: Track,
    playlists: List<PlaylistSummary>,
    onDismiss: () -> Unit,
    onSelectPlaylist: (Long) -> Unit,
    onCreateNew: (String) -> Unit
) {
    var newName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to Playlist") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        placeholder = { Text("New playlist name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        if (newName.isNotBlank()) {
                            onCreateNew(newName)
                            onDismiss()
                        }
                    }) { Text("Add") }
                }
                HorizontalDivider()
                playlists.forEach { pl ->
                    ListItem(
                        headlineContent = { Text(pl.name) },
                        supportingContent = { Text("${pl.trackCount} tracks") },
                        modifier = Modifier.clickable { onSelectPlaylist(pl.id); onDismiss() }
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
