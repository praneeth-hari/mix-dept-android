package app.aeri.mobile.ui.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aeri.mobile.Track
import app.aeri.mobile.data.AppSettings
import app.aeri.mobile.state.Loadable
import app.aeri.mobile.state.PlayerState
import app.aeri.mobile.ui.LocalActions
import app.aeri.mobile.ui.TrackMenuContext
import app.aeri.mobile.ui.components.DragHandle
import app.aeri.mobile.ui.components.LoadableContent
import app.aeri.mobile.ui.components.MessageState
import app.aeri.mobile.ui.components.MixIconButton
import app.aeri.mobile.ui.components.ShelfSection
import app.aeri.mobile.ui.components.SwitchRow
import app.aeri.mobile.ui.components.TrackRow
import app.aeri.mobile.ui.components.rememberReorderState
import app.aeri.mobile.ui.components.reorderRow
import app.aeri.mobile.ui.components.songCount
import app.aeri.mobile.ui.theme.Mix

@Composable
fun UpNextPage(state: PlayerState, settings: AppSettings) {
    val actions = LocalActions.current
    val player = actions.player
    val reorder = rememberReorderState(state.upcoming) { it.key }
    LazyColumn(Modifier.fillMaxSize(), state = reorder.list, contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "from") {
            val from = state.from
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    when {
                        from != null -> "Playing from ${from.kind}"
                        state.addedByAutoplay -> "Playing from"
                        else -> "Now playing"
                    },
                    style = Mix.type.bodySmall, color = Mix.colors.secondary
                )
                val name = from?.name ?: if (state.addedByAutoplay) "Similar songs" else ""
                if (name.isNotBlank()) Text(name, style = Mix.type.titleMedium, color = Mix.colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        item(key = "autoplay") {
            SwitchRow("Autoplay similar songs", "Keeps music going when the queue runs out", settings.autoplay, { on ->
                actions.library.updateSettings { it.setAutoplay(on) }
            })
        }
        state.track?.let { track -> item(key = "current") { TrackRow(track, player::togglePlay) } }
        item(key = "bar") {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(songCount(state.upcoming.size) + " up next", style = Mix.type.bodyMedium, color = Mix.colors.secondary, modifier = Modifier.weight(1f))
                val any = state.upcoming.isNotEmpty()
                MixIconButton(Icons.Rounded.AutoAwesome, "Smart shuffle", player::smartShuffle, enabled = state.upcoming.size > 1, size = 22.dp)
                MixIconButton(Icons.AutoMirrored.Rounded.PlaylistAdd, "Save queue to playlist", {
                    actions.showAddToPlaylist(listOfNotNull(state.track) + state.upcoming.map { it.track })
                }, enabled = state.track != null)
                MixIconButton(Icons.Rounded.DeleteSweep, "Clear queue", player::clearUpcoming, enabled = any)
            }
        }
        if (state.upcoming.isEmpty()) item(key = "empty") {
            MessageState(Icons.AutoMirrored.Rounded.QueueMusic, "Nothing up next", "Open the menu on any song and choose “Add to queue”.")
        }
        itemsIndexed(reorder.items, key = { _, e -> e.key }) { i, entry ->
            val remove = TrackMenuContext("Remove from queue") { player.removeUpcoming(entry) }
            TrackRow(
                entry.track,
                { player.playUpcoming(entry) },
                Modifier.reorderRow(reorder, entry.key),
                detail = if (entry.addedByAutoplay) "Autoplay • ${entry.track.artist}" else null,
                menuContext = remove,
                trailing = {
                    MixIconButton(Icons.Rounded.MoreVert, "Options for ${entry.track.title}", { actions.showTrackMenu(entry.track, remove) }, size = 20.dp)
                    DragHandle(reorder, entry.key, entry.track.title, i, reorder.items.size, player::moveUpcoming)
                }
            )
        }
    }
}

@Composable
fun RelatedPage(track: Track) {
    val player = LocalActions.current.player
    LaunchedEffect(track.id) { player.loadRelated() }
    val related by player.related.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        val state = related
        if (state is Loadable.Ready && state.data.isNotEmpty()) {
            items(state.data) { ShelfSection(it) }
        } else item {
            LoadableContent(state, { player.loadRelated(force = true) }) {
                MessageState(
                    Icons.Rounded.LibraryMusic, "Nothing related",
                    if (track.isLocal) "Related music is only available for songs from YouTube Music." else "YouTube Music has no suggestions for this song."
                )
            }
        }
    }
}
