package app.aeri.mobile.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aeri.mobile.Track
import app.aeri.mobile.domain.ListeningStats
import app.aeri.mobile.domain.RankedItem
import app.aeri.mobile.ui.LocalActions
import app.aeri.mobile.ui.components.Artwork
import app.aeri.mobile.ui.components.CardRow
import app.aeri.mobile.ui.components.ChipRow
import app.aeri.mobile.ui.components.GlassPanel
import app.aeri.mobile.ui.components.MessageState
import app.aeri.mobile.ui.components.MixChip
import app.aeri.mobile.ui.components.MixIconButton
import app.aeri.mobile.ui.components.MusicCard
import app.aeri.mobile.ui.components.PageHeader
import app.aeri.mobile.ui.components.PagePadding
import app.aeri.mobile.ui.components.RowSkeleton
import app.aeri.mobile.ui.components.SectionHeader
import app.aeri.mobile.ui.components.SliderRow
import app.aeri.mobile.ui.components.TrackRow
import app.aeri.mobile.ui.components.songCount
import app.aeri.mobile.ui.theme.Mix
import kotlinx.coroutines.launch

fun listeningTime(ms: Long): String {
    val minutes = ms / 60_000L
    return if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"
}

fun plays(n: Int) = if (n == 1) "1 play" else "$n plays"

private fun days(n: Int) = if (n == 1) "1 day" else "$n days"

fun statsText(stats: ListeningStats): String = buildString {
    append("My listening on MIX DEPT\n${listeningTime(stats.totalListeningMs)}, ${plays(stats.totalPlays)}")
    stats.topArtists.firstOrNull()?.let { append("\nTop artist: ${it.name}") }
    stats.topTracks.firstOrNull()?.let { append("\nTop song: ${it.name}") }
    if (stats.longestStreakDays > 1) append("\nLongest streak: ${days(stats.longestStreakDays)}")
}

@Composable
fun InsightsScreen() {
    val actions = LocalActions.current
    val insights by actions.library.insights.collectAsStateWithLifecycle()
    val mixes by actions.library.mixes.collectAsStateWithLifecycle()
    val bias by actions.library.discoveryBias.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
        val stats = insights?.stats
        PageHeader("Insights", actions.nav::back) {
            if (stats != null && stats.totalPlays > 0) MixIconButton(Icons.Rounded.Share, "Share your stats", { actions.share(statsText(stats)) }, size = 22.dp)
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = pagePadding(LocalBottomSpace.current)) {
            when {
                stats == null -> item { RowSkeleton() }
                stats.totalPlays == 0 -> item {
                    MessageState(
                        Icons.Rounded.BarChart, "No insights yet",
                        "Play some music first. A song counts once you hear half of it, or 4 minutes of a long one."
                    )
                }
                else -> {
                    item(key = "tiles") { Tiles(stats) }
                    val periods = insights?.periods.orEmpty()
                    if (periods.isNotEmpty()) item(key = "recaps") {
                        SectionHeader("Recaps")
                        ChipRow { periods.forEach { p -> MixChip(p.label(), false, { scope.launch { actions.library.recap(p)?.let(actions.showRecap) } }) } }
                    }
                    ranking("Top songs", stats.topTracks, actions.player::playAll)
                    ranking("Top artists", stats.topArtists, null)
                    ranking("Top albums", stats.topAlbums, null)
                }
            }
            if (mixes.isNotEmpty()) item(key = "mixes") {
                SectionHeader("Your mixes")
                CardRow { items(mixes, key = { it.id }) { m -> MusicCard(m.title, songCount(m.tracks.size), m.tracks.firstOrNull()?.thumbUrl, "playlist", { actions.player.playAll(m.tracks) }) } }
                SliderRow("Mix style", bias, 0f..1f, { if (it < 0.35f) "Familiar" else if (it > 0.65f) "Discovery" else "Balanced" }, { actions.library.discoveryBias.value = it }, detail = "Favor songs you play a lot, or ones you rarely play")
            }
        }
    }
}

@Composable
private fun Tiles(stats: ListeningStats) {
    Column(Modifier.fillMaxWidth().padding(horizontal = PagePadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile(listeningTime(stats.totalListeningMs), "Listening time", Modifier.weight(1f))
            Tile(listeningTime(stats.last30DaysMs), "Last 30 days", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile("${stats.totalPlays}", "Plays of ${songCount(stats.uniqueTracks)}", Modifier.weight(1f))
            Tile(days(stats.currentStreakDays), "Streak • best ${days(stats.longestStreakDays)}", Modifier.weight(1f))
        }
    }
}

@Composable
private fun Tile(value: String, label: String, modifier: Modifier) = GlassPanel(modifier) {
    Column(Modifier.padding(16.dp)) {
        Text(value, style = Mix.type.titleLarge, color = Mix.colors.text)
        Text(label, style = Mix.type.bodySmall, color = Mix.colors.secondary)
    }
}

private fun LazyListScope.ranking(title: String, rows: List<RankedItem>, playAll: ((List<Track>, Boolean) -> Unit)?) {
    if (rows.isEmpty()) return
    val tracks = rows.mapNotNull { it.track }
    item(key = title) { SectionHeader(title, action = if (playAll != null) "Play all" else null) { playAll?.invoke(tracks, false) } }
    itemsIndexed(rows.take(5), key = { i, _ -> "$title-$i" }) { i, row ->
        val actions = LocalActions.current
        if (row.track != null) TrackRow(row.track, { actions.player.play(row.track, tracks) }, detail = "${row.subtitle} • ${plays(row.playCount)}")
        else Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = PagePadding), verticalAlignment = Alignment.CenterVertically) {
            if (row.thumbUrl.isNotEmpty()) Artwork(row.thumbUrl, Modifier.size(48.dp))
            else Text("${i + 1}", style = Mix.type.titleLarge, color = Mix.colors.muted, modifier = Modifier.width(48.dp))
            Spacer(Modifier.width(12.dp))
            Text(row.name, style = Mix.type.titleSmall, color = Mix.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text("${plays(row.playCount)} • ${listeningTime(row.totalMs)}", style = Mix.type.bodySmall, color = Mix.colors.secondary)
        }
    }
}
