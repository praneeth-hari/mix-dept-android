package app.aeri.mobile

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.Player
import coil.compose.AsyncImage

private val AeriRed = Color(0xFFFF4E45)
private val DarkBg = Color(0xFF0D0D0F)
private val SurfaceCard = Color(0xFF1A1A1F)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = AeriRed,
                    background = DarkBg,
                    surface = SurfaceCard,
                    onBackground = Color.White,
                    onSurface = Color.White
                )
            ) {
                AeriApp()
            }
        }
    }
}

@Composable
fun AeriApp(vm: MainViewModel = viewModel()) {
    val state by vm.ui.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    var showNowPlaying by remember { mutableStateOf(false) }
    var showSignInWebView by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    Scaffold(
        containerColor = DarkBg,
        bottomBar = {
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
                        onClick = { showNowPlaying = true }
                    )
                }
                NavigationBar(containerColor = Color(0xFF141418)) {
                    NavigationBarItem(
                        selected = tab == 0,
                        onClick = { tab = 0; vm.closeBrowse() },
                        icon = { Icon(Icons.Default.Home, contentDescription = "Home") },
                        label = { Text("Home") }
                    )
                    NavigationBarItem(
                        selected = tab == 1,
                        onClick = { tab = 1; vm.closeBrowse() },
                        icon = { Icon(Icons.Default.Search, contentDescription = "Search") },
                        label = { Text("Search") }
                    )
                    NavigationBarItem(
                        selected = tab == 2,
                        onClick = { tab = 2; vm.closeBrowse() },
                        icon = { Icon(Icons.Default.Favorite, contentDescription = "Favorites") },
                        label = { Text("Favorites") }
                    )
                    NavigationBarItem(
                        selected = tab == 3,
                        onClick = { tab = 3; vm.closeBrowse() },
                        icon = { Icon(Icons.Default.Person, contentDescription = "Account") },
                        label = { Text("Account") }
                    )
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when {
                state.browseData != null -> BrowseScreen(
                    data = state.browseData!!,
                    onBack = { vm.closeBrowse() },
                    onPlayTrack = { t -> vm.playTrack(t, state.browseData!!.tracks) }
                )
                tab == 0 -> HomeScreen(
                    state = state,
                    onSelectChip = { vm.loadHome(it) },
                    onPlayTrack = { t -> vm.playTrack(t) },
                    onOpenCard = { c -> vm.openBrowse(c.id) },
                    onRefresh = { vm.loadHome(state.selectedChipParams) }
                )
                tab == 1 -> SearchScreen(
                    state = state,
                    onSearch = { q, f -> vm.search(q, f) },
                    onPlayTrack = { t -> vm.playTrack(t) },
                    onOpenCard = { c -> vm.openBrowse(c.id) }
                )
                tab == 2 -> FavoritesScreen(
                    favorites = state.favorites,
                    currentTrackId = state.currentTrack?.id,
                    onPlayTrack = { t -> vm.playTrack(t, state.favorites) },
                    onRemoveFavorite = { t -> vm.toggleFavorite(t) }
                )
                else -> AccountScreen(
                    isSignedIn = state.signedInCookie != null,
                    onSignIn = { showSignInWebView = true },
                    onSignOut = { vm.signOut() }
                )
            }

            if (state.isLoadingBrowse) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = AeriRed
                )
            }

            state.errorMessage?.let { err ->
                Snackbar(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(12.dp),
                    action = {
                        TextButton(onClick = { vm.clearError() }) {
                            Text("Dismiss", color = AeriRed)
                        }
                    }
                ) {
                    Text(err, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    if (showNowPlaying && state.currentTrack != null) {
        val current = state.currentTrack!!
        NowPlayingDialog(
            state = state,
            isFavorite = vm.isFavorite(current.id),
            onDismiss = { showNowPlaying = false },
            onTogglePlay = { vm.togglePlayPause() },
            onNext = { vm.skipNext() },
            onPrev = { vm.skipPrevious() },
            onSeek = { vm.seekTo(it) },
            onToggleShuffle = { vm.toggleShuffle() },
            onCycleRepeat = { vm.cycleRepeat() },
            onToggleFavorite = { vm.toggleFavorite(current) },
            onPlayQueueTrack = { t -> vm.playTrack(t, state.queue) }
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
    onPlayTrack: (Track) -> Unit,
    onOpenCard: (Card) -> Unit,
    onRefresh: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Aeri", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            IconButton(onClick = onRefresh) {
                Icon(Icons.Default.Refresh, contentDescription = "Refresh")
            }
        }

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
                CircularProgressIndicator(color = AeriRed)
            }
        } else if (home == null) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Default.WifiOff, contentDescription = null, tint = Color.Gray, modifier = Modifier.size(48.dp))
                Spacer(Modifier.height(12.dp))
                Text("Could not load music feed", color = Color.Gray)
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onRefresh,
                    colors = ButtonDefaults.buttonColors(containerColor = AeriRed)
                ) {
                    Text("Retry")
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                items(home.shelves) { shelf ->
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
            }
        }
    }
}

@Composable
fun SearchScreen(
    state: UiState,
    onSearch: (String, String) -> Unit,
    onPlayTrack: (Track) -> Unit,
    onOpenCard: (Card) -> Unit
) {
    var query by remember { mutableStateOf(state.searchQuery) }
    val filters = listOf("" to "All", "songs" to "Songs", "albums" to "Albums", "playlists" to "Playlists", "artists" to "Artists")

    Column(modifier = Modifier.fillMaxSize().padding(top = 12.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search songs, albums, artists...") },
            singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = ""; onSearch("", state.searchFilter) }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear")
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch(query, state.searchFilter) }),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filters) { (key, label) ->
                FilterChip(
                    selected = state.searchFilter == key,
                    onClick = { onSearch(query, key) },
                    label = { Text(label) }
                )
            }
        }

        if (state.isSearching) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AeriRed)
            }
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
                        TrackRowItem(track = track, onClick = { onPlayTrack(track) })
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
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(SurfaceCard)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(card.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                Text(card.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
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
    data: BrowseData,
    onBack: () -> Unit,
    onPlayTrack: (Track) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(data.title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsyncImage(
                        model = data.thumbUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(110.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(SurfaceCard)
                    )
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text(data.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text(data.subtitle, style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
                        Spacer(Modifier.height(10.dp))
                        if (data.tracks.isNotEmpty()) {
                            Button(
                                onClick = { onPlayTrack(data.tracks.first()) },
                                colors = ButtonDefaults.buttonColors(containerColor = AeriRed)
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("Play All")
                            }
                        }
                    }
                }
            }
            items(data.tracks) { track ->
                TrackRowItem(track = track, onClick = { onPlayTrack(track) })
            }
        }
    }
}

@Composable
fun FavoritesScreen(
    favorites: List<Track>,
    currentTrackId: String?,
    onPlayTrack: (Track) -> Unit,
    onRemoveFavorite: (Track) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Favorites", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            if (favorites.isNotEmpty()) {
                Button(
                    onClick = { onPlayTrack(favorites.first()) },
                    colors = ButtonDefaults.buttonColors(containerColor = AeriRed)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Play All")
                }
            }
        }
        if (favorites.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.FavoriteBorder, contentDescription = null, tint = Color.Gray, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("No favorite tracks yet", color = Color.Gray)
                    Text("Tap the heart icon while playing a song", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                }
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                items(favorites, key = { it.id }) { track ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            TrackRowItem(
                                track = track,
                                isCurrent = track.id == currentTrackId,
                                onClick = { onPlayTrack(track) }
                            )
                        }
                        IconButton(onClick = { onRemoveFavorite(track) }) {
                            Icon(Icons.Default.Favorite, contentDescription = "Remove favorite", tint = AeriRed)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AccountScreen(
    isSignedIn: Boolean,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Default.MusicNote, contentDescription = null, tint = AeriRed, modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(16.dp))
        Text("Aeri for Android", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            if (isSignedIn) "Signed in to YouTube Music" else "Browsing anonymously (ad-free)",
            color = Color.Gray
        )
        Spacer(Modifier.height(24.dp))
        if (isSignedIn) {
            OutlinedButton(onClick = onSignOut) { Text("Sign Out") }
        } else {
            Button(
                onClick = onSignIn,
                colors = ButtonDefaults.buttonColors(containerColor = AeriRed)
            ) {
                Text("Sign in with Google")
            }
        }
    }
}

@Composable
fun MediaCardItem(
    title: String,
    subtitle: String,
    thumbUrl: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(140.dp)
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = thumbUrl,
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(140.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(SurfaceCard)
        )
        Spacer(Modifier.height(6.dp))
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
        Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
    }
}

@Composable
fun TrackRowItem(track: Track, isCurrent: Boolean = false, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = track.thumbUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(SurfaceCard)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                track.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Medium,
                color = if (isCurrent) AeriRed else Color.White
            )
            Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        }
        if (isCurrent) {
            Icon(Icons.Default.GraphicEq, contentDescription = "Playing", tint = AeriRed, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        track.durationSec?.let { d ->
            Text("%d:%02d".format(d / 60, d % 60), style = MaterialTheme.typography.bodySmall, color = Color.Gray)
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
    onClick: () -> Unit
) {
    Surface(
        color = Color(0xFF1F1F26),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column {
            val progress = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = AeriRed,
                trackColor = Color(0xFF2C2C35)
            )
            Row(
                modifier = Modifier
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    model = track.thumbUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(SurfaceCard)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                    Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                }
                if (isBuffering) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp, color = AeriRed)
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

@Composable
fun NowPlayingDialog(
    state: UiState,
    isFavorite: Boolean,
    onDismiss: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: () -> Unit,
    onPlayQueueTrack: (Track) -> Unit
) {
    val track = state.currentTrack ?: return
    var subTab by remember { mutableIntStateOf(0) } // 0 = Artwork, 1 = Lyrics, 2 = Up Next
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = DarkBg,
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
                    Spacer(Modifier.width(48.dp))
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
                                    .size(280.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(SurfaceCard)
                            )
                        }
                        1 -> {
                            val lyr = state.lyrics
                            if (state.isLoadingLyrics) {
                                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center), color = AeriRed)
                            } else if (lyr == null || lyr.lines.isEmpty()) {
                                Text("No lyrics available", color = Color.Gray, modifier = Modifier.align(Alignment.Center))
                            } else {
                                val activeIndex = if (lyr.synced) {
                                    lyr.lines.indexOfLast { it.timeMs <= state.positionMs }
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
                                        Text(
                                            text = line.text.ifEmpty { "♪" },
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                            color = if (isCurrent) Color.White else Color.Gray,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable(enabled = lyr.synced) { onSeek(line.timeMs) }
                                        )
                                    }
                                }
                            }
                        }
                        else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                            itemsIndexed(state.queue) { index, qt ->
                                TrackRowItem(
                                    track = qt,
                                    isCurrent = index == state.queueIndex,
                                    onClick = { onPlayQueueTrack(qt) }
                                )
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
                        Text(track.artist, style = MaterialTheme.typography.bodyMedium, color = Color.Gray, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = onToggleFavorite) {
                        Icon(
                            if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = "Favorite",
                            tint = if (isFavorite) AeriRed else Color.Gray
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))

                val dur = state.durationMs.coerceAtLeast(1L)
                val currentFrac = if (isDragging) dragFraction else (state.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                val displayedPosMs = if (isDragging) (dragFraction * dur).toLong() else state.positionMs

                Slider(
                    value = currentFrac,
                    onValueChange = { frac ->
                        isDragging = true
                        dragFraction = frac
                    },
                    onValueChangeFinished = {
                        onSeek((dragFraction * dur).toLong())
                        isDragging = false
                    },
                    colors = SliderDefaults.colors(thumbColor = AeriRed, activeTrackColor = AeriRed)
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatMs(displayedPosMs), style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    Text(formatMs(state.durationMs), style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onToggleShuffle) {
                        Icon(
                            Icons.Default.Shuffle,
                            contentDescription = "Shuffle",
                            tint = if (state.shuffleEnabled) AeriRed else Color.Gray
                        )
                    }
                    IconButton(onClick = onPrev, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(36.dp))
                    }
                    FilledIconButton(
                        onClick = onTogglePlay,
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = AeriRed),
                        modifier = Modifier.size(64.dp)
                    ) {
                        Icon(
                            if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "Play/Pause",
                            modifier = Modifier.size(36.dp)
                        )
                    }
                    IconButton(onClick = onNext, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.SkipNext, contentDescription = "Next", modifier = Modifier.size(36.dp))
                    }
                    IconButton(onClick = onCycleRepeat) {
                        val (icon, tint) = when (state.repeatMode) {
                            Player.REPEAT_MODE_ONE -> Icons.Default.RepeatOne to AeriRed
                            Player.REPEAT_MODE_ALL -> Icons.Default.Repeat to AeriRed
                            else -> Icons.Default.Repeat to Color.Gray
                        }
                        Icon(icon, contentDescription = "Repeat", tint = tint)
                    }
                }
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SurfaceCard)
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                    Text("Sign in to YouTube Music", fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = {
                        val cookies = CookieManager.getInstance().getCookie("https://music.youtube.com") ?: ""
                        if (cookies.contains("SAPISID") || cookies.contains("__Secure-3PAPISID")) {
                            onSignedIn(cookies)
                        }
                    }) {
                        Text("Done", color = AeriRed)
                    }
                }
            }
        ) { padding ->
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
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

private fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}
