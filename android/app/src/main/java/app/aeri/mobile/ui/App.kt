package app.aeri.mobile.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.aeri.mobile.DeepLinkParser
import app.aeri.mobile.DeepLinkTarget
import app.aeri.mobile.Messages
import app.aeri.mobile.MixDeptApp
import app.aeri.mobile.Track
import app.aeri.mobile.data.AppSettings
import app.aeri.mobile.domain.Recap
import app.aeri.mobile.state.CatalogViewModel
import app.aeri.mobile.state.LibraryViewModel
import app.aeri.mobile.state.Navigator
import app.aeri.mobile.state.PlayerViewModel
import app.aeri.mobile.state.Route
import app.aeri.mobile.state.Tab
import app.aeri.mobile.surface.NowPlayingHub
import app.aeri.mobile.ui.components.AddToPlaylistSheet
import app.aeri.mobile.ui.components.LocalCompactRows
import app.aeri.mobile.ui.components.LocalCurrentTrackId
import app.aeri.mobile.ui.components.LocalMusicMoving
import app.aeri.mobile.ui.components.TrackMenuSheet
import app.aeri.mobile.ui.components.pressable
import app.aeri.mobile.ui.player.CastSheet
import app.aeri.mobile.ui.player.MiniPlayer
import app.aeri.mobile.ui.player.MiniPlayerHeight
import app.aeri.mobile.ui.player.PlayerScreen
import app.aeri.mobile.ui.player.SongInfoSheet
import app.aeri.mobile.ui.screens.AiSheet
import app.aeri.mobile.ui.screens.BrowseScreen
import app.aeri.mobile.ui.screens.ExploreScreen
import app.aeri.mobile.ui.screens.HomeScreen
import app.aeri.mobile.ui.screens.InsightsScreen
import app.aeri.mobile.ui.screens.LibraryScreen
import app.aeri.mobile.ui.screens.LocalBottomSpace
import app.aeri.mobile.ui.screens.PlaylistScreen
import app.aeri.mobile.ui.screens.RecapStory
import app.aeri.mobile.ui.screens.SearchScreen
import app.aeri.mobile.ui.screens.SettingsGroupScreen
import app.aeri.mobile.ui.screens.SettingsScreen
import app.aeri.mobile.ui.screens.SmartPlaylistScreen
import app.aeri.mobile.ui.theme.ArtworkBackdrop
import app.aeri.mobile.ui.theme.LocalGlassScene
import app.aeri.mobile.ui.theme.Mix
import app.aeri.mobile.ui.theme.MixTheme
import app.aeri.mobile.ui.theme.Motion
import app.aeri.mobile.ui.theme.Radius
import app.aeri.mobile.ui.theme.glassScene
import app.aeri.mobile.ui.theme.liquidGlass
import app.aeri.mobile.ui.theme.rememberArtworkMood
import app.aeri.mobile.ui.theme.rememberGlassScene
import kotlinx.coroutines.launch

@Composable
fun rememberMessages(): Messages {
    val context = LocalContext.current
    return remember { (context.applicationContext as MixDeptApp).messages }
}

private val NavHeight = 64.dp
private val NavGap = 8.dp

@Composable
fun MixDeptRoot(deepLink: Uri?, onDeepLinkHandled: () -> Unit) {
    val player: PlayerViewModel = viewModel()
    val library: LibraryViewModel = viewModel()
    val catalog: CatalogViewModel = viewModel()
    val settings = library.settings.collectAsStateWithLifecycle().value ?: return
    val playing by player.state.collectAsStateWithLifecycle()
    val mood = rememberArtworkMood(playing.track?.thumbUrl)

    MixTheme(settings, mood?.accent) {
        val nav = rememberSaveable(saver = Navigator.Saver) { Navigator() }
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var playerOpen by rememberSaveable { mutableStateOf(false) }
        var menu by remember { mutableStateOf<Pair<Track, TrackMenuContext?>?>(null) }
        var adding by remember { mutableStateOf<List<Track>?>(null) }
        var recap by remember { mutableStateOf<Recap?>(null) }
        var asking by remember { mutableStateOf(false) }
        var info by remember { mutableStateOf<Track?>(null) }
        var signingIn by rememberSaveable { mutableStateOf(false) }
        val localPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            library.scanLocal()
            if (!granted) (context.applicationContext as MixDeptApp).messages.show("Allow audio access in Android settings to see music on this phone.")
        }
        val actions = remember(nav) {
            AppActions(
                player, library, catalog, nav,
                showTrackMenu = { t, c -> menu = t to c },
                showAddToPlaylist = { adding = it },
                showAi = { asking = true },
                showRecap = { recap = it },
                signIn = { signingIn = true },
                requestLocalMusic = { localPermission.launch(library.localPermission()) },
                closePlayer = { playerOpen = false },
                share = { text ->
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
                },
                copy = { text ->
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Link", text))
                    // Newer Android versions confirm a copy themselves.
                    if (Build.VERSION.SDK_INT < 33) (context.applicationContext as MixDeptApp).messages.show("Link copied")
                },
                showSongInfo = { info = it }
            )
        }
        AskForNotifications()
        LaunchedEffect(deepLink) {
            when (val target = DeepLinkParser.parse(deepLink?.toString())) {
                is DeepLinkTarget.OpenSearch -> { playerOpen = false; nav.jumpTo(Tab.SEARCH) }
                is DeepLinkTarget.OpenLibrary -> { playerOpen = false; nav.jumpTo(Tab.LIBRARY) }
                is DeepLinkTarget.PlayTrack -> { player.playShared(target.videoId); playerOpen = true }
                is DeepLinkTarget.OpenBrowse -> actions.open(Route.Browse(target.browseId))
                null -> Unit
            }
            if (deepLink != null) onDeepLinkHandled()
        }

        CompositionLocalProvider(
            LocalActions provides actions,
            LocalCurrentTrackId provides playing.track?.id,
            LocalMusicMoving provides playing.isPlaying,
            LocalHiddenSongs provides remember(settings.hiddenSongs) { settings.hiddenSongs.mapTo(HashSet()) { it.id } },
            LocalCompactRows provides settings.compactMode
        ) {
            val systemBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val hasTrack = playing.track != null
            val bottomSpace = NavHeight + NavGap + systemBar + if (hasTrack) MiniPlayerHeight + 8.dp else 0.dp
            val snackbars = remember { SnackbarHostState() }
            val messages = rememberMessages()
            val focus = LocalFocusManager.current
            LaunchedEffect(Unit) {
                messages.flow.collect { m ->
                    // A newer note replaces the old one instead of queueing behind it.
                    snackbars.currentSnackbarData?.dismiss()
                    scope.launch {
                        val result = snackbars.showSnackbar(m.text, m.actionLabel, duration = if (m.onAction != null) SnackbarDuration.Long else SnackbarDuration.Short)
                        if (result == SnackbarResult.ActionPerformed) m.onAction?.invoke()
                    }
                }
            }

            // How far the player is open, from 0 (hidden) to 1 (full screen).
            val open = remember { Animatable(if (playerOpen) 1f else 0f) }
            var height by remember { mutableStateOf(1) }
            val reduced = Mix.reducedMotion
            LaunchedEffect(playerOpen, hasTrack) {
                if (playerOpen && hasTrack) focus.clearFocus()
                val target = if (playerOpen && hasTrack) 1f else 0f
                if (reduced) open.snapTo(target) else open.animateTo(target, tween(320))
            }

            Box(Modifier.fillMaxSize().background(Mix.colors.background).onSizeChanged { height = it.height.coerceAtLeast(1) }) {
                BackHandler(nav.state.canGoBack && !playerOpen) { nav.back() }
                BackHandler(playerOpen && hasTrack) { playerOpen = false }

                val covered = open.value >= 1f
                Box(
                    // While something covers the app, screen readers must not wander behind it.
                    if (covered || recap != null || signingIn) Modifier.fillMaxSize().graphicsLayer { alpha = 0f }.clearAndSetSemantics {} else Modifier.fillMaxSize()
                ) {
                    val scene = rememberGlassScene(settings.glassEffects)
                    Box(Modifier.fillMaxSize().glassScene(scene)) {
                        // The whole app takes on a little of the current cover's color.
                        if (settings.artworkBackdrop) ArtworkBackdrop(mood, strength = 0.8f, alive = false)
                        else Box(Modifier.fillMaxSize().background(Mix.colors.background))
                        CompositionLocalProvider(LocalBottomSpace provides bottomSpace) { Screens(nav, settings.hiddenHomeSections, settings) }
                    }
                    CompositionLocalProvider(LocalGlassScene provides scene) {
                        Column(
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                                .background(Brush.verticalGradient(0f to Color.Transparent, 1f to Mix.colors.background.copy(alpha = 0.85f)))
                                .navigationBarsPadding().displayCutoutPadding().padding(horizontal = 12.dp).padding(bottom = NavGap),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (hasTrack) MiniPlayer(playing, player, { playerOpen = true }, Modifier.widthIn(max = 480.dp).padding(horizontal = 14.dp).padding(bottom = 8.dp))
                            BottomNav(nav)
                        }
                    }
                }

                if (open.value > 0f && hasTrack) {
                    val drag = Modifier.draggable(
                        rememberDraggableState { delta -> scope.launch { open.snapTo((open.value - delta / height).coerceIn(0f, 1f)) } },
                        Orientation.Vertical,
                        onDragStopped = { velocity ->
                            if (open.value < 0.8f || velocity > 1_400f) playerOpen = false
                            else open.animateTo(1f, tween(Motion.STANDARD))
                        }
                    )
                    Box(
                        Modifier.fillMaxSize().graphicsLayer { translationY = (1f - open.value) * size.height }
                            // Stops taps from reaching the screen underneath.
                            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
                    ) { PlayerScreen(playing, settings, mood, covered, { playerOpen = false }, drag) }
                }

                recap?.let { RecapStory(it) { recap = null } }

                // In the player the buttons are at the bottom, so notes appear at the top there.
                SnackbarHost(snackbars, if (covered) Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 52.dp) else Modifier.align(Alignment.BottomCenter).padding(bottom = bottomSpace)) {
                    Snackbar(it, shape = Radius.panel, containerColor = Mix.colors.text, contentColor = Mix.colors.background, actionColor = if (Mix.colors.isDark) Color(0xFFC4122B) else Color(0xFFFF8A97))
                }
            }

            menu?.let { (track, extra) -> TrackMenuSheet(track, extra) { menu = null } }
            adding?.let { AddToPlaylistSheet(it) { adding = null } }
            info?.let { SongInfoSheet(it, playing) { info = null } }
            if (asking) AiSheet { asking = false }
            val castAsked by NowPlayingHub.castAsked.collectAsStateWithLifecycle()
            if (castAsked) CastSheet { NowPlayingHub.castAsked.value = false }
            if (signingIn) SignInScreen({ signingIn = false }) { cookie ->
                signingIn = false
                library.signIn(cookie)
                catalog.loadHome("")
            }
        }
    }
}

@Composable
private fun Screens(nav: Navigator, hidden: Set<String>, settings: AppSettings) {
    val state = nav.state
    val holder = rememberSaveableStateHolder()
    val reduced = Mix.reducedMotion
    AnimatedContent(
        Triple(state.tab, state.stack.size, state.top),
        Modifier.fillMaxSize(),
        transitionSpec = {
            val time = if (reduced) 0 else Motion.STANDARD
            if (initialState.first != targetState.first || reduced) fadeIn(tween(time)) togetherWith fadeOut(tween(time))
            else {
                val forward = if (targetState.second >= initialState.second) 1 else -1
                (slideInHorizontally(tween(time)) { forward * it / 10 } + fadeIn(tween(time))) togetherWith
                    (slideOutHorizontally(tween(time)) { -forward * it / 10 } + fadeOut(tween(time)))
            }
        },
        label = "screen"
    ) { (tab, depth, route) ->
        // Keeps scroll position and typed text for every screen still on a stack.
        holder.SaveableStateProvider("$tab-$depth-$route") {
            // Pages with a backdrop draw it behind the status bar and pad their own content.
            if (route is Route.Browse) BrowseScreen(route)
            else Box(Modifier.fillMaxSize().statusBarsPadding().displayCutoutPadding()) { when (route) {
                is Route.Browse -> Unit
                is Route.Playlist -> PlaylistScreen(route.id)
                is Route.Smart -> SmartPlaylistScreen(route.kind)
                is Route.Insights -> InsightsScreen()
                is Route.Settings -> SettingsScreen()
                is Route.SettingsGroup -> SettingsGroupScreen(route.name, settings)
                null -> when (tab) {
                    Tab.HOME -> HomeScreen(hidden, state.reselected)
                    Tab.EXPLORE -> ExploreScreen(state.reselected)
                    Tab.SEARCH -> SearchScreen(state.reselected)
                    Tab.LIBRARY -> LibraryScreen()
                }
            } }
        }
    }
}

private fun icon(tab: Tab): ImageVector = when (tab) {
    Tab.HOME -> Icons.Rounded.Home
    Tab.EXPLORE -> Icons.Rounded.Explore
    Tab.SEARCH -> Icons.Rounded.Search
    Tab.LIBRARY -> Icons.Rounded.LibraryMusic
}

@Composable
private fun BottomNav(nav: Navigator) {
    BoxWithConstraints(Modifier.widthIn(max = 520.dp).fillMaxWidth().height(NavHeight).liquidGlass(LocalGlassScene.current)) {
        val width = maxWidth / Tab.entries.size
        val place by animateDpAsState(width * nav.state.tab.ordinal, if (Mix.reducedMotion) snap() else spring(0.8f, 420f), label = "tab")
        Box(Modifier.offset(x = place).size(width, NavHeight).padding(5.dp).clip(Radius.pill).background(Mix.colors.text.copy(alpha = 0.10f)))
        Row(Modifier.fillMaxSize()) {
            Tab.entries.forEach { tab ->
                val on = tab == nav.state.tab
                Column(
                    Modifier.weight(1f).height(NavHeight).semantics { selected = on }.pressable({ nav.select(tab) }, shape = Radius.pill, scale = 0.96f, role = Role.Tab),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
                ) {
                    Icon(icon(tab), null, tint = if (on) Mix.colors.accent else Mix.colors.text, modifier = Modifier.size(24.dp))
                    Text(tab.label, style = Mix.type.labelMedium, color = Mix.colors.text)
                }
            }
        }
    }
}

@Composable
private fun AskForNotifications() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
