package app.aeri.mobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aeri.mobile.Card
import app.aeri.mobile.Track
import app.aeri.mobile.data.FollowedArtist
import app.aeri.mobile.data.PlaylistSummary
import app.aeri.mobile.data.SavedAlbum
import app.aeri.mobile.state.Route
import app.aeri.mobile.state.Tab
import app.aeri.mobile.ui.LocalActions
import app.aeri.mobile.ui.components.Artwork
import app.aeri.mobile.ui.components.GlassPanel
import app.aeri.mobile.ui.components.MixIconButton
import app.aeri.mobile.ui.components.PagePadding
import app.aeri.mobile.ui.components.PlayingBars
import app.aeri.mobile.ui.components.pressable
import app.aeri.mobile.ui.theme.Mix
import app.aeri.mobile.ui.theme.Radius
import app.aeri.mobile.ui.theme.glassRim

/** One of the shortcuts at the top of Home. */
sealed interface QuickPick {
    data object Liked : QuickPick
    data class Playlist(val value: PlaylistSummary) : QuickPick
    data class Album(val value: SavedAlbum) : QuickPick
    data class Song(val value: Track) : QuickPick
}

/** Up to eight shortcuts: the listener's own things first, then the songs they played last. */
fun quickPicks(hasLiked: Boolean, playlists: List<PlaylistSummary>, albums: List<SavedAlbum>, recent: List<Track>): List<QuickPick> {
    val own = buildList {
        if (hasLiked) add(QuickPick.Liked)
        playlists.take(3).forEach { add(QuickPick.Playlist(it)) }
        albums.take(3).forEach { add(QuickPick.Album(it)) }
    }
    val all = (own + recent.distinctBy { it.id }.map { QuickPick.Song(it) }).take(8)
    // Whole rows only, unless there is just one shortcut.
    return if (all.size > 1) all.take(all.size / 2 * 2) else all
}

@Composable
fun QuickPicks(picks: List<QuickPick>) {
    val actions = LocalActions.current
    val playing by actions.player.state.collectAsStateWithLifecycle()
    Column(Modifier.padding(horizontal = PagePadding, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        picks.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { pick ->
                    val from = playing.from?.id
                    val here = when (pick) {
                        QuickPick.Liked -> from == LIKED_SOURCE
                        is QuickPick.Playlist -> from == "playlist:${pick.value.id}"
                        is QuickPick.Album -> from == pick.value.id
                        is QuickPick.Song -> playing.track?.id == pick.value.id
                    }
                    QuickTile(pick, here, Modifier.weight(1f)) {
                        when (pick) {
                            QuickPick.Liked -> { LibraryTabs.wanted = LibraryTab.LIKED; actions.nav.jumpTo(Tab.LIBRARY) }
                            is QuickPick.Playlist -> actions.nav.open(Route.Playlist(pick.value.id))
                            is QuickPick.Album -> actions.nav.open(Route.Browse(pick.value.id))
                            is QuickPick.Song -> actions.player.play(pick.value)
                        }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun QuickTile(pick: QuickPick, playing: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val actions = LocalActions.current
    val menu: (() -> Unit)? = (pick as? QuickPick.Song)?.let { { actions.showTrackMenu(it.value, null) } }
    Row(
        modifier.height(56.dp).semantics { if (playing) stateDescription = "Now playing" }
            .pressable(onClick, onLongClick = menu, onLongClickLabel = "Song options", shape = Radius.panel)
            .background(Mix.colors.glass).border(glassRim(), Radius.panel),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val art = Modifier.size(56.dp)
        when (pick) {
            QuickPick.Liked -> Box(
                art.clip(Radius.panel).background(Brush.linearGradient(listOf(Mix.colors.accent, Mix.colors.accent.copy(alpha = 0.45f)))),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.Favorite, null, tint = Mix.colors.onAccent) }
            is QuickPick.Playlist -> Artwork(pick.value.customArtUri ?: pick.value.coverThumb, art, shape = Radius.panel)
            is QuickPick.Album -> Artwork(pick.value.thumbUrl, art, shape = Radius.panel)
            is QuickPick.Song -> Artwork(pick.value.thumbUrl, art, shape = Radius.panel)
        }
        Text(
            when (pick) {
                QuickPick.Liked -> "Liked songs"
                is QuickPick.Playlist -> pick.value.name
                is QuickPick.Album -> pick.value.title
                is QuickPick.Song -> pick.value.title
            },
            style = Mix.type.labelLarge.copy(fontSize = Mix.type.bodySmall.fontSize, lineHeight = Mix.type.bodySmall.lineHeight),
            color = Mix.colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
        )
        if (playing) PlayingBars(Mix.colors.accent, Modifier.padding(end = 10.dp))
    }
}

/** The release to show, with the followed artist it is from. Without one it is simply the newest. */
fun pickRelease(cards: List<Card>, artists: List<FollowedArtist>): Pair<Card, FollowedArtist?>? {
    val albums = cards.filter { it.kind == "album" }
    albums.forEach { card ->
        val names = releaseText(card).second.split(",", "&").map { it.trim().lowercase() }
        artists.firstOrNull { it.name.trim().lowercase() in names }?.let { return card to it }
    }
    return albums.firstOrNull()?.let { it to null }
}

/** Splits "Single • Artist" into its two parts. */
internal fun releaseText(card: Card): Pair<String, String> {
    val parts = card.subtitle.split("•").map { it.trim() }.filter { it.isNotEmpty() }
    return if (parts.size > 1) parts.first() to parts.drop(1).joinToString(" • ") else "New release" to card.subtitle.trim()
}

@Composable
fun ReleaseCard(card: Card, artist: FollowedArtist?) {
    val actions = LocalActions.current
    val (kind, by) = releaseText(card)
    val saved = actions.library.albums.collectAsStateWithLifecycle().value.any { it.id == card.id }
    val state by actions.player.state.collectAsStateWithLifecycle()
    val opening by actions.player.openingPage.collectAsStateWithLifecycle()
    val here = state.from?.id == card.id
    val pause = here && state.isPlaying
    Column(Modifier.padding(horizontal = PagePadding).padding(top = 18.dp)) {
        Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (artist != null) {
                Artwork(artist.thumbUrl, Modifier.size(44.dp), shape = CircleShape)
                Spacer(Modifier.width(12.dp))
            }
            Column {
                Text(if (artist != null) "New release from" else "From YouTube Music", style = Mix.type.bodySmall, color = Mix.colors.secondary)
                Text(artist?.name ?: "New release", style = Mix.type.titleLarge, color = Mix.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
            }
        }
        GlassPanel(Modifier.fillMaxWidth().height(144.dp)) {
            Row(Modifier.pressable({ actions.openCard(card) }, shape = Radius.panel, scale = 0.985f)) {
                Artwork(card.thumbUrl, Modifier.size(144.dp), px = 400, shape = Radius.panel)
                Column(Modifier.weight(1f).padding(start = 14.dp, end = 14.dp, top = 14.dp)) {
                    Text(kind, style = Mix.type.bodySmall, color = Mix.colors.secondary, maxLines = 1)
                    Text(card.title, style = Mix.type.titleSmall, color = Mix.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(by, style = Mix.type.bodySmall, color = Mix.colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(Modifier.align(Alignment.BottomEnd).padding(start = 148.dp, end = 8.dp, bottom = 8.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MixIconButton(
                    if (saved) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline,
                    if (saved) "Remove ${card.title} from library" else "Save ${card.title} to library",
                    { actions.library.toggleAlbum(card.id, card.title, by, card.thumbUrl) }, active = saved
                )
                Box(
                    Modifier.size(48.dp).semantics { contentDescription = if (pause) "Pause ${card.title}" else "Play ${card.title}" }
                        .pressable({ if (here) actions.player.togglePlay() else actions.player.playPage(card) }, shape = CircleShape, scale = 0.94f),
                    contentAlignment = Alignment.Center
                ) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(Mix.colors.text), contentAlignment = Alignment.Center) {
                        Icon(if (pause) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = Mix.colors.background)
                    }
                    if (opening == card.id) CircularProgressIndicator(Modifier.size(48.dp), color = Mix.colors.accent, strokeWidth = 2.dp)
                }
            }
        }
    }
}
