package app.aeri.mobile.ui.player

import android.content.pm.ActivityInfo
import android.view.TextureView
import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aeri.mobile.Track
import app.aeri.mobile.state.PlayerState
import app.aeri.mobile.ui.LocalActions
import app.aeri.mobile.ui.components.MixIconButton
import app.aeri.mobile.ui.components.MixSheet
import app.aeri.mobile.ui.components.SettingRow
import app.aeri.mobile.ui.components.TrackSummary
import app.aeri.mobile.ui.components.formatTime
import app.aeri.mobile.ui.components.pressable
import app.aeri.mobile.ui.theme.Mix
import app.aeri.mobile.ui.theme.Radius

/** Song or video. Only there when the song really has a video. */
@Composable
internal fun VideoSwitch(state: PlayerState) {
    val player = LocalActions.current.player
    val found by player.video.collectAsStateWithLifecycle()
    val opening by player.openingVideo.collectAsStateWithLifecycle()
    if (!state.isVideo && found?.first != state.track?.id) return
    Row(Modifier.clip(Radius.pill).background(Mix.colors.text.copy(alpha = 0.08f)), verticalAlignment = Alignment.CenterVertically) {
        listOf("Song" to false, "Video" to true).forEach { (label, video) ->
            val selected = state.isVideo == video
            Box(
                Modifier.semantics { stateDescription = if (selected) "Selected" else "" }
                    .pressable({ player.showVideo(video) }, shape = Radius.pill)
                    .background(if (selected) Mix.colors.text.copy(alpha = 0.16f) else Color.Transparent)
                    .heightIn(min = 40.dp).padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, style = Mix.type.labelLarge, color = if (selected) Mix.colors.text else Mix.colors.secondary)
                if (video && opening) CircularProgressIndicator(Modifier.size(20.dp), color = Mix.colors.accent, strokeWidth = 2.dp)
            }
        }
    }
}

/** The music video. The picture is only loaded while this is on screen; the sound goes on without it. */
@Composable
internal fun VideoPicture(state: PlayerState, full: Boolean, onToggleFull: () -> Unit) {
    val player = LocalActions.current.player
    val context = LocalContext.current
    val view = remember { TextureView(context) }
    LifecycleStartEffect(view) {
        player.attachVideo(view)
        onStopOrDispose { player.detachVideo(view) }
    }
    val activity = context as? Activity
    val wide = (state.videoShape ?: 1f) > 1f
    DisposableEffect(full, wide) {
        if (full && wide) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose {
            // Turning the phone restarts the screen, and must not turn it back.
            if (full && activity?.isChangingConfigurations == false) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    Box(
        Modifier.padding(horizontal = if (full) 0.dp else 12.dp)
            .aspectRatio((state.videoShape ?: (16f / 9f)).coerceIn(0.5f, 2.5f))
            .clip(if (full) RectangleShape else Radius.panel).background(Color.Black)
    ) {
        AndroidView({ view }, Modifier.matchParentSize().semantics { contentDescription = "Music video" }, update = { it.keepScreenOn = state.isPlaying })
        Box(Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(Radius.pill).background(Color.Black.copy(alpha = 0.45f))) {
            MixIconButton(
                if (full) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                if (full) "Leave full screen" else "Full-screen video", onToggleFull, tint = Color.White
            )
        }
    }
}

/** What is known about a song and, while it plays, about its sound. */
@Composable
fun SongInfoSheet(track: Track, playing: PlayerState, onDismiss: () -> Unit) = MixSheet(onDismiss, "Song info") {
    TrackSummary(track)
    track.album?.takeIf { it.isNotBlank() }?.let { SettingRow("Album", it) }
    track.durationSec?.let { SettingRow("Length", formatTime(it)) }
    SettingRow("Source", if (track.isLocal) "File on this phone" else if (playing.track?.id == track.id && playing.isVideo) "YouTube Music video" else "YouTube Music stream")
    val sound = playing.sound.takeIf { playing.track?.id == track.id }
    if (sound != null) {
        SettingRow("Format", sound.codec)
        sound.kbps?.let { SettingRow("Bitrate", "$it kbps") }
        sound.hz?.let { SettingRow("Sample rate", "%.1f kHz".format(it / 1000f)) }
    } else SettingRow("Sound quality", "Shown while the song plays")
}
