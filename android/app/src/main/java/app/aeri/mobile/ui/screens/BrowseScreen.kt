package app.aeri.mobile.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aeri.mobile.ArtistRef
import app.aeri.mobile.BrowseData
import app.aeri.mobile.Track
import app.aeri.mobile.playback.PlayingFrom
import app.aeri.mobile.state.Loadable
import app.aeri.mobile.state.Route
import app.aeri.mobile.state.dataOrNull
import app.aeri.mobile.ui.LocalActions
import app.aeri.mobile.ui.LocalHiddenSongs
import app.aeri.mobile.ui.components.Artwork
import app.aeri.mobile.ui.components.ErrorState
import app.aeri.mobile.ui.components.MessageState
import app.aeri.mobile.ui.components.MixIconButton
import app.aeri.mobile.ui.components.MixSheet
import app.aeri.mobile.ui.components.MixTextField
import app.aeri.mobile.ui.components.PageHeader
import app.aeri.mobile.ui.components.PagePadding
import app.aeri.mobile.ui.components.PillButton
import app.aeri.mobile.ui.components.RowSkeleton
import app.aeri.mobile.ui.components.SectionHeader
import app.aeri.mobile.ui.components.SheetAction
import app.aeri.mobile.ui.components.ShelfSection
import app.aeri.mobile.ui.components.TrackRow
import app.aeri.mobile.ui.components.cardFallback
import app.aeri.mobile.ui.components.pressable
import app.aeri.mobile.ui.theme.ArtworkBackdrop
import app.aeri.mobile.ui.theme.Mix
import app.aeri.mobile.ui.theme.Radius
import app.aeri.mobile.ui.theme.rememberArtworkMood

private fun titleFor(route: Route.Browse, data: BrowseData?): String = when {
    !data?.title.isNullOrBlank() -> data!!.title
    route.id == "FEmusic_moods_and_genres" -> "Moods & genres"
    route.id == "FEmusic_new_releases" -> "New releases"
    route.id == "FEmusic_charts" -> "Charts"
    else -> ""
}

/** Album, artist, playlist, mood and "see all" pages. */
@Composable
fun BrowseScreen(route: Route.Browse) {
    val actions = LocalActions.current
    val page = remember(route) { actions.catalog.page(route) }
    val state by page.collectAsStateWithLifecycle()
    val loaded = state.dataOrNull
    val hiddenSongs = LocalHiddenSongs.current
    val data = remember(loaded, hiddenSongs) { loaded?.let { d -> d.copy(tracks = d.tracks.filterNot { it.id in hiddenSongs }) } }
    val isArtist = route.id.startsWith("UC")
    val hasArt = !data?.thumbUrl.isNullOrBlank()
    var menu by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf(TrackSort.ADDED) }
    var sorting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>?>(null) }
    val shown = remember(data, query, sort) { data?.tracks.orEmpty().arranged(query, sort) }
    BackHandler(selected != null) { selected = null }

    Box(Modifier.fillMaxSize()) {
        if (hasArt) ArtworkBackdrop(rememberArtworkMood(data?.thumbUrl), strength = 0.55f, alive = false)
        Column(Modifier.fillMaxSize().statusBarsPadding().displayCutoutPadding()) {
            // The large title below names the page, so the bar only repeats it on plain pages.
            val ids = selected
            if (ids != null) SelectionBar(shown.filter { it.id in ids }, null, {}) { selected = null }
            else PageHeader(if (hasArt) "" else titleFor(route, data), actions.nav::back) {
                if (hasArt) MixIconButton(Icons.Rounded.MoreVert, "More options", { menu = true })
            }
            when (val s = state) {
                is Loadable.Loading -> RowSkeleton(Modifier.padding(top = 16.dp))
                is Loadable.Failed -> ErrorState(s.message, { actions.catalog.reloadPage(route) })
                is Loadable.Ready -> if (s.data.tracks.isEmpty() && s.data.shelves.isEmpty()) {
                    MessageState(Icons.Rounded.SearchOff, "Nothing to show", "YouTube Music returned an empty page.", action = "Try again") {
                        actions.catalog.reloadPage(route)
                    }
                } else {
                    if (searching) MixTextField(query, { query = it }, "Find in this list", Modifier.padding(horizontal = PagePadding).padding(bottom = 4.dp))
                    BrowseContent(route, data ?: s.data, shown, isArtist, hasArt, query, sort, selected, { selected = it }) {
                        Row(Modifier.fillMaxWidth().padding(start = PagePadding, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(listFacts(shown), style = Mix.type.bodySmall, color = Mix.colors.secondary, modifier = Modifier.weight(1f))
                            MixIconButton(Icons.Rounded.Search, "Find in this list", { searching = !searching; if (!searching) query = "" }, active = searching)
                            MixIconButton(Icons.Rounded.Sort, "Sort: ${if (sort == TrackSort.ADDED) "Original order" else sort.label}", { sorting = true }, active = sort != TrackSort.ADDED)
                            MixIconButton(Icons.Rounded.Checklist, "Select songs", { selected = emptySet() })
                        }
                    }
                }
            }
        }
    }

    if (sorting) SortSheet(sort, { sort = it }, { sorting = false }, original = "Original order")
    if (menu && data != null) MixSheet({ menu = false }) { close ->
        if (data.tracks.isNotEmpty() && !isArtist) {
            SheetAction(Icons.AutoMirrored.Rounded.PlaylistPlay, "Play next", { close { actions.player.playNext(data.tracks) } })
            SheetAction(Icons.AutoMirrored.Rounded.QueueMusic, "Add to queue", { close { actions.player.addToQueue(data.tracks) } })
            SheetAction(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add to playlist", { close { actions.showAddToPlaylist(data.tracks) } })
            SheetAction(Icons.Rounded.Favorite, "Like all songs", { close { actions.library.likeAll(data.tracks) } })
        }
        SheetAction(Icons.Rounded.Share, "Share", {
            close {
                val path = if (isArtist) "channel/${route.id}" else "browse/${route.id}"
                actions.share("https://music.youtube.com/$path")
            }
        })
    }
}

@Composable
private fun BrowseContent(
    route: Route.Browse,
    data: BrowseData,
    shown: List<Track>,
    isArtist: Boolean,
    hasArt: Boolean,
    query: String,
    sort: TrackSort,
    selected: Set<String>?,
    onSelect: (Set<String>) -> Unit,
    listTools: @Composable () -> Unit
) {
    val actions = LocalActions.current
    val from = PlayingFrom(route.id, if (isArtist) "artist" else if (route.id.startsWith("MPREb_")) "album" else "playlist", titleFor(route, data))
    val isAlbum = route.id.startsWith("MPREb_")
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pagePadding(LocalBottomSpace.current)) {
        if (hasArt) item(key = "hero") { Hero(route, data, shown, from, isArtist) }
        if (data.tracks.isNotEmpty()) {
            if (isArtist) item(key = "top-title") {
                SectionHeader("Popular", action = data.tracksMore?.let { "All songs" }) { data.tracksMore?.let(actions::openTarget) }
            }
            else if (selected == null) item(key = "tools") { listTools() }
            if (shown.isEmpty()) item(key = "no-matches") { NoMatches(query) }
            itemsIndexed(shown, key = { i, t -> "$i-${t.id}" }) { i, t ->
                TrackRow(
                    t,
                    { if (selected == null) actions.player.play(t, shown, from = from) else onSelect(if (t.id in selected) selected - t.id else selected + t.id) },
                    // A track number is only right in the album's own order.
                    number = if (isAlbum && sort == TrackSort.ADDED && query.isBlank()) i + 1 else null,
                    selected = selected?.contains(t.id),
                    detail = if (isArtist) t.album ?: t.artist else null
                )
            }
        }
        items(data.shelves) { ShelfSection(it) }
        if (isArtist && data.description.isNotBlank()) item(key = "about") {
            SectionHeader("About")
            Description(data.description)
        }
    }
}

@Composable
private fun Hero(route: Route.Browse, data: BrowseData, shown: List<Track>, from: PlayingFrom, isArtist: Boolean) {
    val actions = LocalActions.current
    val albums by actions.library.albums.collectAsStateWithLifecycle()
    val artists by actions.library.artists.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth().padding(horizontal = PagePadding), horizontalAlignment = Alignment.CenterHorizontally) {
        Artwork(
            data.thumbUrl,
            Modifier.size(if (isArtist) 200.dp else 232.dp),
            px = 720,
            shape = if (isArtist) CircleShape else Radius.panel,
            fallback = cardFallback(if (isArtist) "artist" else "album"),
            description = "Cover of ${data.title}"
        )
        Spacer(Modifier.height(20.dp))
        Text(data.title, style = Mix.type.headlineMedium, color = Mix.colors.text, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        if (data.artists.isNotEmpty()) ArtistLinks(data.artists)
        else if (data.subtitle.isNotBlank()) Text(data.subtitle, style = Mix.type.bodyMedium, color = Mix.colors.secondary, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        val facts = listOf(data.meta.takeIf { it != data.subtitle }.orEmpty(), data.detail).filter { it.isNotBlank() }.joinToString(" • ")
        if (facts.isNotBlank()) Text(facts, style = Mix.type.bodySmall, color = Mix.colors.secondary, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(18.dp))
        if (shown.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PlayPauseButton(from, { actions.player.playAll(shown, from = from) }, Modifier.weight(1f))
            PillButton("Shuffle", { actions.player.playAll(shown, shuffle = true, from = from) }, Modifier.weight(1f), Icons.Rounded.Shuffle)
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (isArtist) {
                val following = artists.any { it.id == route.id }
                PillButton(
                    if (following) "Following" else "Follow",
                    { actions.library.toggleArtist(route.id, data.title, data.thumbUrl) },
                    Modifier.weight(1f),
                    if (following) Icons.Rounded.Check else Icons.Rounded.PersonAdd
                )
            } else {
                val saved = albums.any { it.id == route.id }
                PillButton(
                    if (saved) "Saved" else "Save",
                    { actions.library.toggleAlbum(route.id, data.title, data.subtitle, data.thumbUrl) },
                    Modifier.weight(1f),
                    if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder
                )
            }
            val radio = data.radioPlaylistId
            if (radio != null || data.tracks.isNotEmpty()) PillButton(
                "Radio",
                { if (radio != null) actions.player.startRadio(null, radio, data.title) else actions.player.startRadio(data.tracks.first()) },
                Modifier.weight(1f),
                Icons.Rounded.Radio
            )
        }
        if (!isArtist && data.description.isNotBlank()) Description(data.description, Modifier.padding(top = 16.dp), inset = false)
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
fun ArtistLinks(artists: List<ArtistRef>, modifier: Modifier = Modifier) {
    val actions = LocalActions.current
    Row(modifier, horizontalArrangement = Arrangement.Center) {
        artists.forEachIndexed { i, artist ->
            val link = if (artist.id != null) Modifier.pressable({ actions.openArtist(artist) }) else Modifier
            Text(
                artist.name + if (i < artists.lastIndex) "," else "",
                style = Mix.type.titleMedium,
                color = Mix.colors.secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).then(link).padding(horizontal = 4.dp, vertical = 10.dp)
            )
        }
    }
}

@Composable
private fun Description(text: String, modifier: Modifier = Modifier, inset: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    Text(
        text,
        style = Mix.type.bodyMedium,
        color = Mix.colors.secondary,
        maxLines = if (open) Int.MAX_VALUE else 3,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.fillMaxWidth()
            .pressable({ open = !open }, scale = 1f)
            .padding(horizontal = if (inset) PagePadding else 0.dp, vertical = 4.dp)
    )
}
