package app.aeri.mobile.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.aeri.mobile.Card
import app.aeri.mobile.Shelf
import app.aeri.mobile.Track
import app.aeri.mobile.playback.PlayingFrom
import app.aeri.mobile.ui.LocalActions
import app.aeri.mobile.ui.LocalHiddenSongs
import app.aeri.mobile.ui.TrackMenuContext
import app.aeri.mobile.ui.theme.Mix
import app.aeri.mobile.ui.theme.Radius
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The playing track, so any list can mark it without every screen passing it down. */
val LocalCurrentTrackId = staticCompositionLocalOf<String?> { null }
/** Whether the bars on the playing track move. */
val LocalMusicMoving = compositionLocalOf { false }
val LocalCompactRows = staticCompositionLocalOf { false }

/** "6 hr 17 min" for a whole list. */
fun formatLength(seconds: Int): String {
    val minutes = (seconds + 30) / 60
    return if (minutes >= 60) "${minutes / 60} hr ${minutes % 60} min" else "$minutes min"
}

/** Bars that dance on the song that is playing and rest when it is paused. */
@Composable
internal fun PlayingBars(color: Color, modifier: Modifier = Modifier) {
    val moving = LocalMusicMoving.current && !Mix.reducedMotion
    val heights: List<State<Float>> = if (moving) {
        val beat = rememberInfiniteTransition(label = "bars")
        listOf(420, 560, 490).map { time ->
            beat.animateFloat(0.3f, 1f, infiniteRepeatable(tween(time), RepeatMode.Reverse), label = "bar")
        }
    } else remember { listOf(0.45f, 0.8f, 0.6f).map { mutableFloatStateOf(it) } }
    Canvas(modifier.size(18.dp)) {
        val bar = size.width / 5
        heights.forEachIndexed { i, h ->
            val tall = size.height * h.value
            drawRoundRect(color, Offset(i * bar * 2, size.height - tall), Size(bar, tall), CornerRadius(bar / 2))
        }
    }
}

fun formatTime(seconds: Int): String {
    val s = seconds.coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Shown in place of artwork on album pages. */
    number: Int? = null,
    detail: String? = null,
    /** Null outside selection mode. */
    selected: Boolean? = null,
    onLongClick: (() -> Unit)? = null,
    menuContext: TrackMenuContext? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    val colors = Mix.colors
    val actions = LocalActions.current
    val current = track.id == LocalCurrentTrackId.current
    val compact = LocalCompactRows.current
    val art = if (compact) 40.dp else 48.dp
    Row(
        modifier
            .fillMaxWidth()
            .semantics { if (current) stateDescription = "Now playing" }
            .pressable(
                onClick,
                onLongClick = onLongClick ?: { actions.showTrackMenu(track, menuContext) },
                onLongClickLabel = if (onLongClick == null) "Song options" else "Select",
                scale = 0.985f
            )
            .background(
                when {
                    selected == true -> colors.accent.copy(alpha = 0.14f)
                    current -> colors.text.copy(alpha = 0.07f)
                    else -> Color.Transparent
                }
            )
            .heightIn(min = if (compact) 52.dp else 64.dp)
            .padding(start = PagePadding, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        when {
            selected != null -> Box(Modifier.size(art), contentAlignment = Alignment.Center) {
                Icon(
                    if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    if (selected) "Selected" else "Not selected",
                    tint = if (selected) colors.accent else colors.muted
                )
            }
            number != null -> Box(Modifier.width(32.dp), contentAlignment = Alignment.Center) {
                if (current) PlayingBars(colors.accent)
                else Text("$number", style = Mix.type.bodyMedium, color = colors.secondary, textAlign = TextAlign.Center)
            }
            else -> Box(contentAlignment = Alignment.Center) {
                Artwork(track.thumbUrl, Modifier.size(art), px = 160)
                if (current) {
                    Box(Modifier.size(art).clip(Radius.art).background(Color.Black.copy(alpha = 0.55f)))
                    PlayingBars(Color.White)
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(
                track.title,
                style = Mix.type.titleSmall,
                color = if (current) colors.accent else colors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val line = detail ?: track.artist
            if (line.isNotBlank()) {
                Text(line, style = Mix.type.bodySmall, color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        track.durationSec?.let {
            Text(formatTime(it), style = Mix.type.labelMedium, color = colors.muted, modifier = Modifier.padding(start = 8.dp))
        }
        when {
            trailing != null -> trailing()
            selected == null -> MixIconButton(
                Icons.Rounded.MoreVert, "Options for ${track.title}", { actions.showTrackMenu(track, menuContext) }, size = 20.dp
            )
            else -> Spacer(Modifier.width(12.dp))
        }
    }
}

fun cardFallback(kind: String) = when (kind) {
    "artist" -> Icons.Rounded.Person
    "album" -> Icons.Rounded.Album
    else -> Icons.Rounded.QueueMusic
}

@Composable
fun MusicCard(
    title: String,
    subtitle: String,
    thumbUrl: String?,
    kind: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Opens the item's options, from its button or a long press. */
    onMore: (() -> Unit)? = null
) {
    val artist = kind == "artist"
    Column(
        modifier.width(if (artist) 128.dp else 152.dp).pressable(onClick, onMore, scale = 0.965f).padding(bottom = 6.dp),
        horizontalAlignment = if (artist) Alignment.CenterHorizontally else Alignment.Start
    ) {
        Box {
            Artwork(
                thumbUrl,
                Modifier.size(if (artist) 128.dp else 152.dp),
                px = 400,
                shape = if (artist) CircleShape else Radius.art,
                fallback = cardFallback(kind)
            )
            if (onMore != null) IconButton(onMore, Modifier.align(Alignment.TopEnd).size(48.dp)) {
                Icon(
                    Icons.Rounded.MoreVert, "Options for $title", tint = Color.White,
                    modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).padding(4.dp).size(18.dp)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        val align = if (artist) TextAlign.Center else TextAlign.Start
        Text(title, style = Mix.type.titleSmall, color = Mix.colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = align)
        if (subtitle.isNotBlank()) {
            Text(subtitle, style = Mix.type.bodySmall, color = Mix.colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = align)
        }
    }
}

/** A mood or genre tile, marked with the colour the catalogue gives it. */
@Composable
fun MoodTile(card: Card, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val stripe = card.color?.let { Color(it.toInt() or (0xFF shl 24)) } ?: Mix.colors.accent
    Row(
        modifier.height(52.dp).pressable(onClick, scale = 0.965f).background(Mix.colors.fill),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(5.dp).height(52.dp).background(stripe))
        Text(
            card.title,
            style = Mix.type.titleSmall,
            color = Mix.colors.text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp)
        )
    }
}

@Composable
fun CardRow(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) = LazyRow(
    contentPadding = PaddingValues(horizontal = PagePadding),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    content = content
)

/** Rows of songs that page sideways, four high, so a long list stays on one screen. */
@Composable
fun TrackPager(tracks: List<Track>, onPlay: (Track) -> Unit) {
    val rows = minOf(4, tracks.size)
    val rowHeight = if (LocalCompactRows.current) 54.dp else 64.dp
    val width = (LocalConfiguration.current.screenWidthDp.dp - 40.dp).coerceAtMost(420.dp)
    LazyHorizontalGrid(
        rows = GridCells.Fixed(rows),
        modifier = Modifier.fillMaxWidth().height(rowHeight * rows)
    ) {
        items(tracks) { track -> TrackRow(track, { onPlay(track) }, Modifier.width(width)) }
    }
}

/** One titled section of catalogue content, laid out by what it holds. */
@Composable
fun ShelfSection(shelf: Shelf, subtitle: String? = null, title: String = shelf.title) {
    val actions = LocalActions.current
    val hidden = LocalHiddenSongs.current
    val tracks = remember(shelf, hidden) { shelf.tracks.filterNot { it.id in hidden } }
    if (tracks.isEmpty() && shelf.cards.isEmpty()) return
    Column {
        SectionHeader(title, subtitle = subtitle, action = shelf.more?.let { "More" }) {
            shelf.more?.let(actions::openTarget)
        }
        when {
            shelf.rows && tracks.isNotEmpty() -> TrackPager(tracks) { actions.player.play(it, tracks, from = PlayingFrom("shelf:$title", "section", title)) }
            shelf.cards.firstOrNull()?.kind == "mood" -> LazyHorizontalGrid(
                rows = GridCells.Fixed(3),
                contentPadding = PaddingValues(horizontal = PagePadding),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().height(172.dp)
            ) {
                items(shelf.cards) { card -> MoodTile(card, { actions.openCard(card) }, Modifier.width(168.dp)) }
            }
            else -> CardRow {
                itemsIndexed(tracks) { _, t ->
                    MusicCard(t.title, t.artist, t.thumbUrl, "track", { actions.player.play(t) }, onMore = { actions.showTrackMenu(t, null) })
                }
                itemsIndexed(shelf.cards) { _, c -> MusicCard(c.title, c.subtitle, c.thumbUrl, c.kind, { actions.openCard(c) }) }
            }
        }
    }
}

@Composable
fun CardListRow(card: Card, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().pressable(onClick, scale = 0.985f).heightIn(min = 68.dp).padding(horizontal = PagePadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Artwork(card.thumbUrl, Modifier.size(52.dp), px = 160, shape = if (card.kind == "artist") CircleShape else Radius.art, fallback = cardFallback(card.kind))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(card.title, style = Mix.type.titleSmall, color = Mix.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (card.subtitle.isNotBlank()) {
                Text(card.subtitle, style = Mix.type.bodySmall, color = Mix.colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * Drag-to-reorder for a section of a LazyColumn. The list on screen moves live; [onDrop] gets the
 * start and end positions once, when the finger lifts.
 */
class ReorderState<T>(val list: LazyListState, private val keyOf: (T) -> String) {
    var items by mutableStateOf<List<T>>(emptyList())
    var draggedKey by mutableStateOf<String?>(null)
        private set
    var offset by mutableFloatStateOf(0f)
        private set
    private var from = -1

    fun start(key: String) {
        from = items.indexOfFirst { keyOf(it) == key }
        draggedKey = key
        offset = 0f
    }

    fun drag(delta: Float) {
        offset += delta
        settle()
    }

    /** Swaps with whichever neighbour the dragged row now covers. */
    fun settle() {
        val key = draggedKey ?: return
        val visible = list.layoutInfo.visibleItemsInfo
        val me = visible.firstOrNull { it.key == key } ?: return
        val center = me.offset + me.size / 2 + offset
        val other = visible.firstOrNull { it.key != key && center.toInt() in it.offset..(it.offset + it.size) } ?: return
        val a = items.indexOfFirst { keyOf(it) == key }
        val b = items.indexOfFirst { keyOf(it) == other.key }
        if (a < 0 || b < 0) return
        items = items.toMutableList().apply { add(b, removeAt(a)) }
        offset += me.offset - other.offset
    }

    /** Pixels to scroll this frame when the dragged row is near an edge. */
    fun edgeScroll(): Float {
        val key = draggedKey ?: return 0f
        val info = list.layoutInfo
        val me = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return 0f
        val top = me.offset + offset
        return when {
            top < info.viewportStartOffset + me.size / 2 -> -14f
            top + me.size > info.viewportEndOffset - info.afterContentPadding - me.size / 2 -> 14f
            else -> 0f
        }
    }

    fun finish(onDrop: (Int, Int) -> Unit) {
        val key = draggedKey ?: return
        val to = items.indexOfFirst { keyOf(it) == key }
        draggedKey = null
        offset = 0f
        if (from >= 0 && to >= 0 && from != to) onDrop(from, to)
    }
}

@Composable
fun <T> rememberReorderState(source: List<T>, list: LazyListState = rememberLazyListState(), keyOf: (T) -> String): ReorderState<T> {
    val state = remember(list) { ReorderState(list, keyOf).also { it.items = source } }
    LaunchedEffect(source) { if (state.draggedKey == null) state.items = source }
    LaunchedEffect(state.draggedKey) {
        while (state.draggedKey != null) {
            val step = state.edgeScroll()
            if (step != 0f) {
                state.drag(state.list.scrollBy(step))
            }
            delay(16)
        }
    }
    return state
}

fun Modifier.reorderRow(state: ReorderState<*>, key: String): Modifier =
    if (state.draggedKey == key) zIndex(1f).graphicsLayer {
        translationY = state.offset
        shadowElevation = 12.dp.toPx()
    } else this

@Composable
fun DragHandle(state: ReorderState<*>, key: String, label: String, position: Int, count: Int, onDrop: (Int, Int) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val drop by rememberUpdatedState(onDrop)
    Box(
        Modifier
            .size(48.dp)
            .semantics {
                // Dragging is not possible with a screen reader, so offer the same moves as actions.
                customActions = listOfNotNull(
                    if (position > 0) CustomAccessibilityAction("Move up") { drop(position, position - 1); true } else null,
                    if (position < count - 1) CustomAccessibilityAction("Move down") { drop(position, position + 1); true } else null
                )
            }
            .pointerInput(key) {
                detectDragGestures(
                    onDragStart = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        state.start(key)
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        state.drag(amount.y)
                    },
                    onDragEnd = { state.finish(drop) },
                    onDragCancel = { state.finish(drop) }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Rounded.DragHandle, "Reorder $label", tint = Mix.colors.muted, modifier = Modifier.size(20.dp))
    }
}
