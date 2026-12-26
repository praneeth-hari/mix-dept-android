package app.aeri.mobile

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import app.aeri.mobile.ui.*
import coil.compose.AsyncImage

class MainActivity : ComponentActivity() {
    private var pendingDeepLink by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Android hands over the same link again after a rotation or from the recent apps list; open it only once.
        val fromRecents = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !fromRecents) pendingDeepLink = intent.data
        setContent {
            val vm: MainViewModel = viewModel()
            val state by vm.ui.collectAsState()
            val accent = rememberDominantColor(
                state.currentTrack?.thumbUrl,
                state.settings.albumArtTint,
                AeriRed
            )
            AeriTheme(settings = state.settings, accentOverride = accent) {
                AeriApp(vm = vm, deepLink = pendingDeepLink, onConsumeDeepLink = { pendingDeepLink = null })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pendingDeepLink = intent.data
    }
}

@Composable
fun AeriApp(
    vm: MainViewModel,
    deepLink: Uri? = null,
    onConsumeDeepLink: () -> Unit = {}
) {
    val state by vm.ui.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) } // 0=Home, 1=Explore, 2=Search, 3=Library
    // Held here so the Library keeps its place while an album or artist page is open.
    var librarySubTab by rememberSaveable { mutableIntStateOf(0) }
    var libraryPlaylistId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showNowPlaying by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showStats by remember { mutableStateOf(false) }
    var showAiAssistant by remember { mutableStateOf(false) }
    var showSignInWebView by remember { mutableStateOf(false) }
    var contextMenuTrack by remember { mutableStateOf<Track?>(null) }
    var addToPlaylistTrack by remember { mutableStateOf<Track?>(null) }

    val context = LocalContext.current
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val localPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.scanLocalMusic()
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(deepLink) {
        val uri = deepLink ?: return@LaunchedEffect
        showSettings = false
        showStats = false
        showNowPlaying = false
        when (val target = DeepLinkParser.parse(uri.toString())) {
            is DeepLinkTarget.OpenSearch -> { tab = 2; vm.closeBrowse() }
            is DeepLinkTarget.OpenLibrary -> { tab = 3; vm.closeBrowse() }
            is DeepLinkTarget.PlayTrack -> {
                vm.playShared(target.videoId)
            }
            is DeepLinkTarget.OpenBrowse -> {
                vm.openBrowse(target.browseId)
            }
            null -> {}
        }
        onConsumeDeepLink()
    }

    // System Back steps out one level instead of leaving the app. Later handlers win.
    BackHandler(enabled = tab != 0) { tab = 0 }
    BackHandler(enabled = libraryPlaylistId != null && tab == 3) { libraryPlaylistId = null }
    BackHandler(enabled = state.browseData != null) { vm.closeBrowse() }
    BackHandler(enabled = showStats) { showStats = false }
    BackHandler(enabled = showSettings) { showSettings = false }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (!showSettings && !showStats) {
                Column {
                    state.currentTrack?.let { track ->
                        MiniPlayerBar(
                            track = track,
                            isPlaying = state.isPlaying,
                            isBuffering = state.isBuffering,
                            positionMs = state.positionMs,
                            durationMs = state.durationMs,
                            onTogglePlay = { vm.togglePlayPause() },
                            onNext = { vm.skipNext() },
                            onPrev = { vm.skipPrevious() },
                            onClick = { showNowPlaying = true }
                        )
                    }
                    NavigationBar {
                        NavigationBarItem(
                            selected = tab == 0,
                            onClick = { tab = 0; vm.closeBrowse() },
                            icon = { Icon(Icons.Default.Home, contentDescription = "Home") },
                            label = { Text("Home") }
                        )
                        NavigationBarItem(
                            selected = tab == 1,
                            onClick = { tab = 1; vm.closeBrowse() },
                            icon = { Icon(Icons.Default.Explore, contentDescription = "Explore") },
                            label = { Text("Explore") }
                        )
                        NavigationBarItem(
                            selected = tab == 2,
                            onClick = { tab = 2; vm.closeBrowse() },
                            icon = { Icon(Icons.Default.Search, contentDescription = "Search") },
                            label = { Text("Search") }
                        )
                        NavigationBarItem(
                            selected = tab == 3,
                            onClick = { tab = 3; vm.closeBrowse() },
                            icon = { Icon(Icons.Default.LibraryMusic, contentDescription = "Library") },
                            label = { Text("Library") }
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                showSettings -> SettingsScreen(
                    state = state,
                    vm = vm,
                    onSignIn = { showSignInWebView = true },
                    onBack = { showSettings = false },
                    onOpenStats = { showSettings = false; showStats = true },
                    onOpenAi = { showAiAssistant = true }
                )
                showStats -> StatsScreen(
                    state = state,
                    vm = vm,
                    onBack = { showStats = false }
                )
                state.browseData != null -> BrowseScreen(
                    browseId = state.currentBrowseId ?: "",
                    data = state.browseData!!,
                    state = state,
                    vm = vm,
                    onBack = { vm.closeBrowse() },
                    onTrackMore = { contextMenuTrack = it }
                )
                tab == 0 -> HomeScreen(
                    state = state,
                    onSelectChip = { vm.loadHome(it) },
                    onPlayTrack = { t, q -> vm.playTrack(t, q) },
                    onOpenCard = { c -> vm.openBrowse(c.id) },
                    onRefresh = { vm.loadHome(state.selectedChipParams) },
                    onOpenAi = { showAiAssistant = true },
                    onOpenSettings = { showSettings = true },
                    onOpenStats = { showStats = true },
                    onTrackMore = { contextMenuTrack = it }
                )
                tab == 1 -> ExploreScreen(
                    explore = state.explore,
                    isLoading = state.isLoadingExplore,
                    onRefresh = { vm.loadExplore() },
                    onPlayTrack = { t -> vm.playTrack(t) },
                    onOpenCard = { c -> vm.openBrowse(c.id) },
                    onTrackMore = { contextMenuTrack = it }
                )
                tab == 2 -> SearchScreen(
                    state = state,
                    onQueryChange = { vm.updateSearchInput(it) },
                    onSearch = { q, f -> vm.search(q, f) },
                    onDeleteHistory = { vm.deleteSearchQuery(it) },
                    onClearHistory = { vm.clearSearchHistory() },
                    onPlayTrack = { t -> vm.playTrack(t) },
                    onOpenCard = { c -> vm.openBrowse(c.id) },
                    onTrackMore = { contextMenuTrack = it }
                )
                else -> LibraryScreen(
                    state = state,
                    vm = vm,
                    subTab = librarySubTab,
                    onSubTabChange = { librarySubTab = it },
                    selectedPlaylistId = libraryPlaylistId,
                    onSelectPlaylist = { libraryPlaylistId = it },
                    onOpenAi = { showAiAssistant = true },
                    onOpenSettings = { showSettings = true },
                    onOpenAlbum = { vm.openBrowse(it) },
                    onOpenArtist = { vm.openBrowse(it) },
                    onOpenStats = { showStats = true },
                    onRequestLocalPermission = { localPermLauncher.launch(vm.localMusicRepo.requiredPermission()) },
                    onTrackMore = { contextMenuTrack = it }
                )
            }

            if (state.isLoadingBrowse) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            }

            state.errorMessage?.let { err ->
                Snackbar(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
                    action = { TextButton(onClick = { vm.clearError() }) { Text("Dismiss") } }
                ) {
                    Text(err, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    if (showNowPlaying && state.currentTrack != null) {
        NowPlayingDialog(
            state = state,
            vm = vm,
            onDismiss = { showNowPlaying = false },
            onAddToPlaylist = { addToPlaylistTrack = it },
            onOpenSettings = { showNowPlaying = false; showSettings = true }
        )
    }

    contextMenuTrack?.let { t ->
        TrackContextMenuSheet(
            track = t,
            isFavorite = vm.isFavorite(t.id),
            onDismiss = { contextMenuTrack = null },
            onPlayNext = { vm.playNext(t) },
            onAddToQueue = { vm.addToQueue(t) },
            onToggleFavorite = { vm.toggleFavorite(t) },
            onAddToPlaylist = { addToPlaylistTrack = t },
            onStartRadio = { vm.playTrack(t) }
        )
    }

    addToPlaylistTrack?.let { t ->
        AddToPlaylistDialog(
            track = t,
            playlists = state.playlists,
            onDismiss = { addToPlaylistTrack = null },
            onSelectPlaylist = { pid -> vm.addTrackToPlaylist(pid, t) },
            onCreateNew = { name -> vm.createPlaylist(name, initialTracks = listOf(t)) }
        )
    }

    if (showAiAssistant) {
        AiAssistantSheet(
            state = state,
            vm = vm,
            onDismiss = { showAiAssistant = false },
            onOpenSettings = { showSettings = true }
        )
    }

    if (showSignInWebView) {
        GoogleSignInDialog(
            onDismiss = { showSignInWebView = false },
            onSignedIn = { cookie ->
                showSignInWebView = false
                vm.saveCookie(cookie)
            }
        )
    }
}

@Composable
fun HomeScreen(
    state: UiState,
    onSelectChip: (String) -> Unit,
    onPlayTrack: (Track, List<Track>?) -> Unit,
    onOpenCard: (Card) -> Unit,
    onRefresh: () -> Unit,
    onOpenAi: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenStats: () -> Unit,
    onTrackMore: (Track) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Row {
                IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, contentDescription = "Refresh") }
                IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, contentDescription = "Settings") }
            }
        }

        FeatureShortcuts(onOpenAi = onOpenAi, onOpenStats = onOpenStats)

        val home = state.home
        if (home != null && home.chips.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                items(home.chips) { chip ->
                    val selected = state.selectedChipParams == chip.params
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectChip(if (selected) "" else chip.params) },
                        label = { Text(chip.title) }
                    )
                }
            }
        }

        if (state.isLoadingHome && home == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (home == null) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Default.WifiOff, contentDescription = null, modifier = Modifier.size(48.dp))
                Spacer(Modifier.height(12.dp))
                Text("Could not load music feed")
                Spacer(Modifier.height(12.dp))
                Button(onClick = onRefresh) { Text("Retry") }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                if (state.recentlyPlayed.isNotEmpty() && state.selectedChipParams.isEmpty()) {
                    item {
                        Column {
                            Text(
                                "Recently Played",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(state.recentlyPlayed.take(15)) { h ->
                                    MediaCardItem(
                                        title = h.track.title,
                                        subtitle = h.track.artist,
                                        thumbUrl = h.track.thumbUrl,
                                        onMoreClick = { onTrackMore(h.track) },
                                        onClick = { onPlayTrack(h.track, null) }
                                    )
                                }
                            }
                        }
                    }
                }

                if (state.personalizedMixes.isNotEmpty() && state.selectedChipParams.isEmpty()) {
                    item {
                        Column {
                            Text(
                                "Made for You",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(state.personalizedMixes) { mix ->
                                    MediaCardItem(
                                        title = mix.title,
                                        subtitle = mix.subtitle,
                                        thumbUrl = mix.tracks.firstOrNull()?.thumbUrl ?: "",
                                        onClick = { if (mix.tracks.isNotEmpty()) onPlayTrack(mix.tracks.first(), mix.tracks) }
                                    )
                                }
                            }
                        }
                    }
                }

                items(home.shelves) { shelf ->
                    ShelfSection(
                        shelf = shelf,
                        onPlayTrack = { t -> onPlayTrack(t, null) },
                        onOpenCard = onOpenCard,
                        onTrackMore = onTrackMore
                    )
                }
            }
        }
    }
}

@Composable
private fun FeatureShortcuts(onOpenAi: () -> Unit, onOpenStats: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AssistChip(
            onClick = onOpenAi,
            label = { Text("AI Assistant") },
            leadingIcon = { Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp)) }
        )
        AssistChip(
            onClick = onOpenStats,
            label = { Text("Stats & Recap") },
            leadingIcon = { Icon(Icons.Default.BarChart, contentDescription = null, modifier = Modifier.size(18.dp)) }
        )
    }
}

@Composable
fun ExploreScreen(
    explore: HomeData?,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    onPlayTrack: (Track) -> Unit,
    onOpenCard: (Card) -> Unit,
    onTrackMore: (Track) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Explore & Charts", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, contentDescription = "Refresh") }
        }
        if (explore == null && isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (explore == null) {
            EmptyState(Icons.Default.WifiOff, "Could not load Explore", "Retry", onRefresh)
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                items(explore.shelves) { shelf ->
                    ShelfSection(shelf = shelf, onPlayTrack = onPlayTrack, onOpenCard = onOpenCard, onTrackMore = onTrackMore)
                }
            }
        }
    }
}

@Composable
private fun ShelfSection(
    shelf: Shelf,
    onPlayTrack: (Track) -> Unit,
    onOpenCard: (Card) -> Unit,
    onTrackMore: (Track) -> Unit
) {
    Column {
        if (shelf.title.isNotEmpty()) {
            Text(
                text = shelf.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }
        if (shelf.tracks.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(shelf.tracks) { track ->
                    MediaCardItem(
                        title = track.title,
                        subtitle = track.artist,
                        thumbUrl = track.thumbUrl,
                        onMoreClick = { onTrackMore(track) },
                        onClick = { onPlayTrack(track) }
                    )
                }
            }
        }
        if (shelf.cards.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(shelf.cards) { card ->
                    MediaCardItem(
                        title = card.title,
                        subtitle = card.subtitle,
                        thumbUrl = card.thumbUrl,
                        onClick = { onOpenCard(card) }
                    )
                }
            }
        }
    }
}

@Composable
fun SearchScreen(
    state: UiState,
    onQueryChange: (String) -> Unit,
    onSearch: (String, String) -> Unit,
    onDeleteHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
    onPlayTrack: (Track) -> Unit,
    onOpenCard: (Card) -> Unit,
    onTrackMore: (Track) -> Unit
) {
    val filters = listOf("" to "All", "songs" to "Songs", "albums" to "Albums", "playlists" to "Playlists", "artists" to "Artists")
    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                onQueryChange(spoken)
                onSearch(spoken, state.searchFilter)
            }
        }
    }

    // Close the keyboard once a search has been submitted, so it does not cover the results.
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(state.submittedQuery) {
        if (state.submittedQuery.isNotEmpty()) {
            keyboard?.hide()
            focusManager.clearFocus()
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(top = 12.dp)) {
        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = onQueryChange,
            placeholder = { Text("Search songs, albums, artists...") },
            singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                Row {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange(""); onSearch("", state.searchFilter) }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear")
                        }
                    } else {
                        IconButton(onClick = {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            }
                            runCatching { voiceLauncher.launch(intent) }
                        }) {
                            Icon(Icons.Default.Mic, contentDescription = "Voice Search")
                        }
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch(state.searchQuery, state.searchFilter) }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filters) { (key, label) ->
                FilterChip(
                    selected = state.searchFilter == key,
                    onClick = { onSearch(state.searchQuery, key) },
                    label = { Text(label) }
                )
            }
        }

        if (state.searchQuery.isBlank()) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                if (state.searchHistory.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Recent Searches", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        TextButton(onClick = onClearHistory) { Text("Clear") }
                    }
                    LazyColumn {
                        items(state.searchHistory) { q ->
                            ListItem(
                                headlineContent = { Text(q) },
                                leadingContent = { Icon(Icons.Default.History, contentDescription = null) },
                                trailingContent = {
                                    IconButton(onClick = { onDeleteHistory(q) }) {
                                        Icon(Icons.Default.Close, contentDescription = "Remove")
                                    }
                                },
                                modifier = Modifier.clickable { onSearch(q, state.searchFilter) }
                            )
                        }
                    }
                } else {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Search for any song, album, or artist", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                    }
                }
            }
        } else if (state.searchQuery != state.submittedQuery) {
            // Still typing: offer the typed text first, then suggestions.
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(listOf(state.searchQuery) + state.searchSuggestions.filter { it != state.searchQuery }) { sug ->
                    ListItem(
                        headlineContent = { Text(if (sug == state.searchQuery) "Search for \"$sug\"" else sug) },
                        leadingContent = { Icon(Icons.Default.Search, contentDescription = null) },
                        modifier = Modifier.clickable { onSearch(sug, state.searchFilter) }
                    )
                }
            }
        } else if (state.isSearching) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (state.searchError != null) {
            EmptyState(Icons.Default.WifiOff, "Search failed. Check your internet connection.", "Retry") {
                onSearch(state.searchQuery, state.searchFilter)
            }
        } else if (state.searchResults.isEmpty()) {
            EmptyState(
                Icons.Default.SearchOff,
                "No results for \"${state.searchQuery}\"",
                if (state.searchFilter.isNotEmpty()) "Search all categories" else null
            ) { onSearch(state.searchQuery, "") }
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                state.searchResults.forEach { shelf ->
                    if (shelf.title.isNotEmpty()) {
                        item {
                            Text(
                                shelf.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                    }
                    items(shelf.tracks) { track ->
                        TrackRowItem(
                            track = track,
                            isCurrent = track.id == state.currentTrack?.id,
                            compact = state.settings.compactMode,
                            onMoreClick = { onTrackMore(track) },
                            onClick = { onPlayTrack(track) }
                        )
                    }
                    items(shelf.cards) { card ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenCard(card) }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsyncImage(
                                model = card.thumbUrl,
                                contentDescription = card.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(52.dp).clip(RoundedCornerShape(8.dp))
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(card.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                Text(card.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BrowseScreen(
    browseId: String,
    data: BrowseData,
    state: UiState,
    vm: MainViewModel,
    onBack: () -> Unit,
    onTrackMore: (Track) -> Unit
) {
    val isArtist = browseId.startsWith("UC")
    val isSavedAlbum = state.savedAlbums.any { it.id == browseId }
    val isFollowed = state.followedArtists.any { it.id == browseId }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(data.title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(
                        model = data.thumbUrl,
                        contentDescription = data.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(110.dp).clip(RoundedCornerShape(if (isArtist) 55.dp else 12.dp))
                    )
                    Spacer(Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(data.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        if (data.subtitle.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(data.subtitle, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
                        }
                        Spacer(Modifier.height(10.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (data.tracks.isNotEmpty()) {
                                item {
                                    Button(onClick = { vm.playTrack(data.tracks.first(), data.tracks) }) {
                                        Text("Play All")
                                    }
                                }
                                item {
                                    OutlinedButton(onClick = { vm.playTrack(data.tracks.random(), data.tracks, shuffle = true) }) {
                                        Text("Shuffle")
                                    }
                                }
                            }
                            if (data.radioPlaylistId != null) {
                                item {
                                    OutlinedButton(onClick = { vm.startPlaylistRadio(data.radioPlaylistId, data.tracks.firstOrNull()) }) {
                                        Text("Radio")
                                    }
                                }
                            }
                            if (isArtist) {
                                item {
                                    OutlinedButton(onClick = { vm.toggleFollowArtist(browseId, data.title, data.thumbUrl) }) {
                                        Text(if (isFollowed) "Following" else "Follow")
                                    }
                                }
                            } else if (browseId.isNotEmpty()) {
                                item {
                                    OutlinedButton(onClick = { vm.toggleSaveAlbum(browseId, data.title, data.subtitle, data.thumbUrl) }) {
                                        Text(if (isSavedAlbum) "Saved" else "Save")
                                    }
                                }
                            }
                        }
                    }
                }
            }
            items(data.tracks) { track ->
                TrackRowItem(
                    track = track,
                    isCurrent = track.id == state.currentTrack?.id,
                    compact = state.settings.compactMode,
                    onMoreClick = { onTrackMore(track) },
                    onClick = { vm.playTrack(track, data.tracks) }
                )
            }
            items(data.shelves) { shelf ->
                Spacer(Modifier.height(12.dp))
                ShelfSection(
                    shelf = shelf,
                    onPlayTrack = { t -> vm.playTrack(t) },
                    onOpenCard = { c -> vm.openBrowse(c.id) },
                    onTrackMore = onTrackMore
                )
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun GoogleSignInDialog(
    onDismiss: () -> Unit,
    onSignedIn: (String) -> Unit
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            topBar = {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = "Close") }
                    Text("Sign in to YouTube Music", fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = {
                        val cookies = CookieManager.getInstance().getCookie("https://music.youtube.com") ?: ""
                        if (cookies.contains("SAPISID") || cookies.contains("__Secure-3PAPISID")) {
                            onSignedIn(cookies)
                        }
                    }) {
                        Text("Done")
                    }
                }
            }
        ) { padding ->
            AndroidView(
                modifier = Modifier.fillMaxSize().padding(padding),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                val cookies = CookieManager.getInstance().getCookie("https://music.youtube.com") ?: ""
                                if (url?.startsWith("https://music.youtube.com") == true &&
                                    (cookies.contains("SAPISID") || cookies.contains("__Secure-3PAPISID"))
                                ) {
                                    onSignedIn(cookies)
                                }
                            }
                        }
                        loadUrl("https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com%2F")
                    }
                }
            )
        }
    }
}
