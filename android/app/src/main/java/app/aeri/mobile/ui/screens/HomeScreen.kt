package app.aeri.mobile.ui.screens

import app.aeri.mobile.playback.PlayingFrom
import app.aeri.mobile.ui.LocalHiddenSongs
import kotlinx.coroutines.launch
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aeri.mobile.R
import app.aeri.mobile.state.Loadable
import app.aeri.mobile.state.Route
import app.aeri.mobile.state.Tab
import app.aeri.mobile.state.dataOrNull
import app.aeri.mobile.ui.LocalActions
import app.aeri.mobile.ui.components.CardRow
import app.aeri.mobile.ui.components.ChipRow
import app.aeri.mobile.ui.components.ErrorState
import app.aeri.mobile.ui.components.MessageState
import app.aeri.mobile.ui.components.MixChip
import app.aeri.mobile.ui.components.MixIconButton
import app.aeri.mobile.ui.components.MusicCard
import app.aeri.mobile.ui.components.PagePadding
import app.aeri.mobile.ui.components.SectionHeader
import app.aeri.mobile.ui.components.ShelfSection
import app.aeri.mobile.ui.components.ShelfSkeleton
import app.aeri.mobile.ui.components.TrackPager
import app.aeri.mobile.ui.components.songCount
import app.aeri.mobile.ui.theme.Mix

/** Space the mini-player and navigation bar cover at the bottom of every screen. */
val LocalBottomSpace = staticCompositionLocalOf { 0.dp }

/** Sections the listener can hide in Settings, in the order they appear. */
enum class HomeSection(val id: String, val label: String) {
    QUICK("quick", "Shortcuts"),
    RELEASE("release", "New release card"),
    RECENT("recent", "Recently played"),
    LISTEN_AGAIN("listen_again", "Listen again"),
    MIXES("mixes", "Your mixes"),
    FOR_YOU("for_you", "Because you played"),
    ARTISTS("artists", "Artists you follow"),
    ONLINE("online", "Recommended by YouTube Music"),
    NEW("new_releases", "New releases"),
    TRENDING("trending", "Trending")
}

fun pagePadding(bottom: Dp) = PaddingValues(bottom = bottom + 24.dp)

/**
 * Sections arrive one by one, some above those already shown. A list normally holds on to the first
 * visible item, so without this Home would open scrolled past its newest sections.
 */
@Composable
private fun KeepAtTop(list: LazyListState) {
    var atTop by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(list) {
        launch {
            snapshotFlow { list.isScrollInProgress }.collect { moving ->
                if (!moving) atTop = list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0
            }
        }
        snapshotFlow { list.firstVisibleItemIndex }.collect { if (atTop && it > 0 && !list.isScrollInProgress) list.scrollToItem(0) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(hidden: Set<String>, reselected: Int) {
    val actions = LocalActions.current
    val home by actions.catalog.home.collectAsStateWithLifecycle()
    val chip by actions.catalog.homeChip.collectAsStateWithLifecycle()
    val explore by actions.catalog.explore.collectAsStateWithLifecycle()
    val because by actions.catalog.becauseYouPlayed.collectAsStateWithLifecycle()
    val hiddenSongs = LocalHiddenSongs.current
    val recent = actions.library.recent.collectAsStateWithLifecycle().value.filterNot { it.track.id in hiddenSongs }
    val frequent = actions.library.frequent.collectAsStateWithLifecycle().value.filterNot { it.track.id in hiddenSongs }
    val mixes by actions.library.mixes.collectAsStateWithLifecycle()
    val artists by actions.library.artists.collectAsStateWithLifecycle()
    val liked by actions.library.favoriteIds.collectAsStateWithLifecycle()
    val playlists by actions.library.playlists.collectAsStateWithLifecycle()
    val albums by actions.library.albums.collectAsStateWithLifecycle()
    val picks = remember(liked.isEmpty(), playlists, albums, recent) { quickPicks(liked.isNotEmpty(), playlists, albums, recent.map { it.track }) }
    val release = remember(explore, artists) {
        pickRelease(explore.dataOrNull?.shelves.orEmpty().firstOrNull { it.title.startsWith("New albums") }?.cards.orEmpty(), artists)
    }
    val list = rememberLazyListState()
    KeepAtTop(list)
    LaunchedEffect(reselected) { if (reselected > 0) list.animateScrollToItem(0) }

    fun shown(section: HomeSection) = chip.isEmpty() && section.id !in hidden
    val chips = home.dataOrNull?.chips.orEmpty()
    val refreshing = (home as? Loadable.Ready)?.refreshing == true

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = PagePadding, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(R.string.app_name),
                style = Mix.type.headlineMedium,
                color = Mix.colors.text,
                modifier = Modifier.weight(1f).semantics { heading() }
            )
            MixIconButton(Icons.Rounded.AutoAwesome, "Ask AI", actions.showAi)
            MixIconButton(Icons.Rounded.Search, "Search", { actions.nav.jumpTo(Tab.SEARCH) })
            MixIconButton(Icons.Rounded.Settings, "Settings", { actions.nav.open(Route.Settings) })
        }
        PullToRefreshBox(refreshing, { actions.catalog.refreshHome() }, Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = pagePadding(LocalBottomSpace.current)) {
                item(key = "chips") {
                    ChipRow {
                        MixChip("All", chip.isEmpty(), { if (chip.isNotEmpty()) actions.catalog.loadHome("") })
                        chips.forEach { c ->
                            // Tapping the selected mood again returns to the normal Home.
                            val selected = c.params == chip
                            MixChip(c.title, selected, { actions.catalog.loadHome(if (selected) "" else c.params) })
                        }
                    }
                }
                if (shown(HomeSection.QUICK) && picks.isNotEmpty()) item(key = "quick") { QuickPicks(picks) }
                release?.takeIf { shown(HomeSection.RELEASE) }?.let { (card, artist) -> item(key = "release") { ReleaseCard(card, artist) } }
                if (shown(HomeSection.RECENT) && recent.isNotEmpty()) item(key = "recent") {
                    val tracks = recent.map { it.track }.take(16)
                    SectionHeader("Recently played", action = "History", onAction = {
                        LibraryTabs.wanted = LibraryTab.HISTORY
                        actions.nav.jumpTo(Tab.LIBRARY)
                    })
                    CardRow {
                        items(tracks, key = { it.id }) { t ->
                            MusicCard(t.title, t.artist, t.thumbUrl, "track", { actions.player.play(t) }, onMore = { actions.showTrackMenu(t, null) })
                        }
                    }
                }
                if (shown(HomeSection.LISTEN_AGAIN) && frequent.size >= 4) item(key = "again") {
                    val tracks = frequent.map { it.track }.take(20)
                    val again = PlayingFrom("home:again", "Home", "Listen again")
                    SectionHeader("Listen again", action = "Play all", onAction = { actions.player.playAll(tracks, from = again) })
                    TrackPager(tracks) { actions.player.play(it, tracks, from = again) }
                }
                if (shown(HomeSection.MIXES) && mixes.isNotEmpty()) item(key = "mixes") {
                    SectionHeader("Your mixes", action = "Insights", onAction = { actions.nav.open(Route.Insights) })
                    CardRow {
                        items(mixes, key = { it.id }) { mix ->
                            MusicCard(mix.title, songCount(mix.tracks.size), mix.tracks.firstOrNull()?.thumbUrl, "playlist", { actions.player.playAll(mix.tracks, from = PlayingFrom("mix:${mix.id}", "mix", mix.title)) })
                        }
                    }
                }
                because?.takeIf { shown(HomeSection.FOR_YOU) }?.let { (seed, shelves) ->
                    items(shelves.take(3), key = { "because-${it.title}" }) { ShelfSection(it, subtitle = "Because you played ${seed.title}") }
                }
                if (shown(HomeSection.ARTISTS) && artists.isNotEmpty()) item(key = "artists") {
                    SectionHeader("Artists you follow")
                    CardRow {
                        items(artists, key = { it.id }) { a -> MusicCard(a.name, "", a.thumbUrl, "artist", { actions.nav.open(Route.Browse(a.id)) }) }
                    }
                }
                if (chip.isNotEmpty() || shown(HomeSection.ONLINE)) when (val h = home) {
                    is Loadable.Loading -> item(key = "loading") { ShelfSkeleton() }
                    is Loadable.Failed -> item(key = "failed") { ErrorState(h.message, { actions.catalog.loadHome() }) }
                    is Loadable.Ready -> when {
                        h.data.shelves.isNotEmpty() -> items(h.data.shelves) { ShelfSection(it) }
                        h.refreshing -> item(key = "loading") { ShelfSkeleton() }
                        else -> item(key = "empty") {
                            MessageState(Icons.Rounded.AutoAwesome, "Nothing here right now", "YouTube Music returned no recommendations for this.", action = "Try again") {
                                actions.catalog.loadHome()
                            }
                        }
                    }
                }
                val exploreShelves = explore.dataOrNull?.shelves.orEmpty()
                exploreShelves.firstOrNull { it.title.startsWith("New albums") }?.takeIf { shown(HomeSection.NEW) }
                    ?.let { item(key = "new") { ShelfSection(it, title = "New releases") } }
                exploreShelves.firstOrNull { it.title == "Trending" }?.takeIf { shown(HomeSection.TRENDING) }
                    ?.let { item(key = "trending") { ShelfSection(it) } }
            }
        }
    }
}
