package app.aeri.mobile.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aeri.mobile.cast.CastStatus
import app.aeri.mobile.state.PlayerState
import app.aeri.mobile.state.PlayerViewModel
import app.aeri.mobile.ui.components.Artwork
import app.aeri.mobile.ui.components.MixIconButton
import app.aeri.mobile.ui.components.pressable
import app.aeri.mobile.ui.theme.LocalGlassScene
import app.aeri.mobile.ui.theme.Mix
import app.aeri.mobile.ui.theme.Motion
import app.aeri.mobile.ui.theme.Radius
import app.aeri.mobile.ui.theme.liquidGlass
import kotlinx.coroutines.launch
import kotlin.math.abs

val MiniPlayerHeight = 60.dp

/** Tap or swipe up to open the player; swipe sideways to change track. */
@Composable
fun MiniPlayer(state: PlayerState, player: PlayerViewModel, onExpand: () -> Unit, modifier: Modifier = Modifier) {
    val track = state.track ?: return
    val colors = Mix.colors
    val scope = rememberCoroutineScope()
    val shift = remember { Animatable(0f) }
    Box(modifier.fillMaxWidth().height(MiniPlayerHeight).liquidGlass(LocalGlassScene.current)) {
        Row(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            val moved = shift.value
                            if (abs(moved) > 72.dp.toPx()) if (moved < 0) player.next() else player.previous()
                            scope.launch { shift.animateTo(0f, tween(Motion.STANDARD)) }
                        },
                        onDragCancel = { scope.launch { shift.animateTo(0f) } }
                    ) { change, amount ->
                        change.consume()
                        scope.launch { shift.snapTo(shift.value + amount * 0.7f) }
                    }
                }
                .pointerInput(Unit) {
                    var total = 0f
                    detectVerticalDragGestures(
                        onDragStart = { total = 0f },
                        onDragEnd = { if (total < -24.dp.toPx()) onExpand() }
                    ) { change, amount ->
                        change.consume()
                        total += amount
                    }
                }
                .semantics { contentDescription = "Open player" }
                .pressable(onExpand, shape = Radius.pill, scale = 0.985f)
                .padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                Modifier.weight(1f).graphicsLayer {
                    translationX = shift.value
                    alpha = 1f - (abs(shift.value) / (size.width * 0.7f)).coerceIn(0f, 0.8f)
                },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Artwork(track.thumbUrl, Modifier.size(42.dp), px = 160, shape = Radius.art)
                Column(Modifier.padding(horizontal = 12.dp)) {
                    Text(track.title, style = Mix.type.titleSmall, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val tv = (player.castStatus.collectAsStateWithLifecycle().value as? CastStatus.On)?.device?.name
                    Text(
                        if (tv != null) "Playing on $tv" else track.artist, style = Mix.type.bodySmall,
                        color = if (tv != null) colors.accent else colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            PlayPause(state, player::togglePlay)
            MixIconButton(Icons.Rounded.SkipNext, "Next song", player::next, enabled = state.upcoming.isNotEmpty(), size = 28.dp)
        }
        MiniProgress(player, Modifier.align(Alignment.BottomStart).padding(horizontal = 30.dp))
    }
}

@Composable
private fun PlayPause(state: PlayerState, onClick: () -> Unit) {
    Box(contentAlignment = Alignment.Center) {
        if (state.isBuffering) CircularProgressIndicator(Modifier.size(38.dp), color = Mix.colors.accent, strokeWidth = 2.dp)
        MixIconButton(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (state.isPlaying) "Pause" else "Play", onClick, size = 30.dp)
    }
}

/** Separate so the clock redraws only this line. */
@Composable
private fun MiniProgress(player: PlayerViewModel, modifier: Modifier) {
    val progress by player.progress.collectAsStateWithLifecycle()
    Box(modifier.fillMaxWidth().height(2.dp).background(Mix.colors.fill)) {
        Box(Modifier.fillMaxWidth(progress.fraction).height(2.dp).background(Mix.colors.accent))
    }
}
