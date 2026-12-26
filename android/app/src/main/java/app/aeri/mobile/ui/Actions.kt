package app.aeri.mobile.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import app.aeri.mobile.ArtistRef
import app.aeri.mobile.BrowseTarget
import app.aeri.mobile.Card
import app.aeri.mobile.Track
import app.aeri.mobile.domain.Recap
import app.aeri.mobile.state.CatalogViewModel
import app.aeri.mobile.state.LibraryViewModel
import app.aeri.mobile.state.Navigator
import app.aeri.mobile.state.PlayerViewModel
import app.aeri.mobile.state.Route

/** What any screen can do. Screens reach it through [LocalActions] instead of long callback lists. */
@Stable
class AppActions(
    val player: PlayerViewModel,
    val library: LibraryViewModel,
    val catalog: CatalogViewModel,
    val nav: Navigator,
    val showTrackMenu: (Track, TrackMenuContext?) -> Unit,
    val showAddToPlaylist: (List<Track>) -> Unit,
    val showAi: () -> Unit,
    val showRecap: (Recap) -> Unit,
    val signIn: () -> Unit,
    val requestLocalMusic: () -> Unit,
    val closePlayer: () -> Unit,
    val share: (String) -> Unit,
    val copy: (String) -> Unit,
    val showSongInfo: (Track) -> Unit
) {
    /** Opens a page, putting the full-screen player away first if it is covering the app. */
    fun open(route: Route) {
        closePlayer()
        nav.open(route)
    }

    fun dislike(track: Track, on: Boolean) {
        library.setDisliked(track, on)
        if (on) player.dropFromQueue(track)
    }

    fun hide(track: Track, on: Boolean) {
        library.setHidden(track, on)
        if (on) player.dropFromQueue(track)
    }

    fun openCard(card: Card) = open(Route.Browse(card.id, card.params))
    fun openTarget(target: BrowseTarget) = open(Route.Browse(target.id, target.params))
    fun openArtist(artist: ArtistRef) {
        artist.id?.let { open(Route.Browse(it)) }
    }
}

/** An extra action the track menu offers when opened from a list the track can be removed from. */
data class TrackMenuContext(val removeLabel: String, val onRemove: () -> Unit)

/** Songs the listener hid from Home, suggestions and online lists. */
val LocalHiddenSongs = staticCompositionLocalOf<Set<String>> { emptySet() }

val LocalActions = staticCompositionLocalOf<AppActions> { error("AppActions not provided") }
