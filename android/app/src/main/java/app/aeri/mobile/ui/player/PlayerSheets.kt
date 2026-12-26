package app.aeri.mobile.ui.player

import android.os.SystemClock
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aeri.mobile.audio.EqPreset
import app.aeri.mobile.cast.CastDevice
import app.aeri.mobile.cast.CastStatus
import app.aeri.mobile.cast.findCastDevices
import app.aeri.mobile.data.AppSettings
import app.aeri.mobile.data.TrackPreferenceEntity
import app.aeri.mobile.playback.PlaybackControls
import app.aeri.mobile.state.Route
import app.aeri.mobile.ui.LocalActions
import app.aeri.mobile.ui.components.ChipRow
import app.aeri.mobile.ui.components.MixChip
import app.aeri.mobile.ui.components.MixDialog
import app.aeri.mobile.ui.components.MixSheet
import app.aeri.mobile.ui.components.MixTextField
import app.aeri.mobile.ui.components.SettingRow
import app.aeri.mobile.ui.components.SheetAction
import app.aeri.mobile.ui.components.SliderRow
import app.aeri.mobile.ui.components.SwitchRow
import app.aeri.mobile.ui.components.formatTime
import app.aeri.mobile.ui.screens.SettingsGroup
import app.aeri.mobile.ui.theme.Mix
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

fun speedLabel(speed: Float): String = "%.2f".format(speed).trimEnd('0').trimEnd('.', ',') + "×"

fun gainLabel(db: Float): String = "%+.0f dB".format(db)

@Composable
fun SpeedSheet(settings: AppSettings, preference: TrackPreferenceEntity?, onDismiss: () -> Unit) {
    val actions = LocalActions.current
    val own = preference?.speed != null
    val speed = preference?.speed ?: settings.playbackSpeed
    fun set(value: Float) {
        val rounded = (value * 20).roundToInt() / 20f
        if (own) actions.player.editPreference { it.copy(speed = rounded) }
        else actions.library.updateSettings { it.setPlaybackSpeed(rounded) }
    }
    MixSheet(onDismiss, "Speed") {
        ChipRow { listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { s -> MixChip(speedLabel(s), s == speed, { set(s) }) } }
        SliderRow("Fine tune", speed, 0.5f..2f, ::speedLabel, ::set)
        SwitchRow("Only for this song", "Other songs keep playing at ${speedLabel(settings.playbackSpeed)}", own, { on ->
            actions.player.editPreference { it.copy(speed = if (on) speed else null) }
        })
    }
}

@Composable
fun SleepSheet(onDismiss: () -> Unit) {
    val deadline by PlaybackControls.sleepDeadline.collectAsStateWithLifecycle()
    val atEnd by PlaybackControls.sleepAtTrackEnd.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(deadline) {
        while (deadline != null) {
            now = SystemClock.elapsedRealtime()
            delay(1000)
        }
    }
    MixSheet(onDismiss, "Sleep timer") { close ->
        val left = deadline?.let { ((it - now) / 1000).toInt().coerceAtLeast(0) }
        SettingRow(
            when {
                left != null -> "Music fades out in ${formatTime(left)}"
                atEnd -> "Music stops after this song"
                else -> "Timer is off"
            }
        )
        listOf(5, 15, 30, 45, 60, 90).forEach { minutes ->
            SheetAction(Icons.Rounded.Bedtime, "$minutes minutes", { close { PlaybackControls.sleepIn(minutes) } })
        }
        SheetAction(Icons.Rounded.MusicOff, "When this song ends", { close { PlaybackControls.sleepAfterTrack() } }, active = atEnd)
        if (left != null || atEnd) SheetAction(Icons.Rounded.Bedtime, "Turn off timer", { close { PlaybackControls.cancelSleep() } }, danger = true)
    }
}

@Composable
fun SoundSheet(settings: AppSettings, preference: TrackPreferenceEntity?, onDismiss: () -> Unit) {
    val actions = LocalActions.current
    MixSheet(onDismiss, "Sound for this song") { close ->
        ChipRow {
            MixChip("Use app sound", preference?.eqPreset == null, { actions.player.editPreference { it.copy(eqPreset = null) } })
            EqPreset.selectable.forEach { p -> MixChip(p.label, preference?.eqPreset == p.id, { actions.player.editPreference { it.copy(eqPreset = p.id) } }) }
        }
        SliderRow("Volume", preference?.gainDb ?: 0f, -12f..12f, ::gainLabel, { v ->
            actions.player.editPreference { it.copy(gainDb = v.roundToInt().toFloat().takeIf { g -> g != 0f }) }
        }, steps = 23, detail = "Fixes a song that is too quiet or too loud")
        SheetAction(
            Icons.Rounded.Tune, "Equalizer for all songs",
            { close { actions.open(Route.SettingsGroup(SettingsGroup.EQUALIZER.name)) } },
            detail = if (settings.equalizerEnabled) EqPreset.fromId(settings.equalizerPreset).label else "Off"
        )
    }
}

/** Chooses where the music plays: here, or on a TV or speaker with Chromecast. */
@Composable
fun CastSheet(onDismiss: () -> Unit) {
    val player = LocalActions.current.player
    val context = LocalContext.current
    val status by player.castStatus.collectAsStateWithLifecycle()
    val state by player.state.collectAsStateWithLifecycle()
    val devices by remember { findCastDevices(context) }.collectAsStateWithLifecycle(emptyList())
    var typing by remember { mutableStateOf(false) }
    val now = status
    MixSheet(onDismiss, "Play on") { close ->
        SheetAction(Icons.Rounded.Smartphone, "This phone", { close { player.castTo(null) } }, active = now is CastStatus.Off)
        val chosen = (now as? CastStatus.On)?.device ?: (now as? CastStatus.Connecting)?.device
        val shown = if (chosen != null && devices.none { it.host == chosen.host && it.port == chosen.port }) devices + chosen else devices
        shown.forEach { d ->
            val here = chosen?.host == d.host && chosen.port == d.port
            SheetAction(
                if (here && now is CastStatus.On) Icons.Rounded.CastConnected else Icons.Rounded.Cast, d.name, { if (!here) player.castTo(d) },
                detail = if (!here) null else if (now is CastStatus.On) "Playing here" else "Connecting…", active = here
            )
        }
        state.tvVolume?.let { SliderRow("TV volume", it, 0f..1f, { v -> "${(v * 100).roundToInt()}%" }, player::setTvVolume) }
        if (shown.isEmpty()) SettingRow("Looking for TVs and speakers…", "They need Chromecast and the same Wi-Fi as this phone.")
        SheetAction(Icons.Rounded.Add, "Enter an address", { typing = true }, detail = "If your TV isn't listed")
    }
    if (typing) {
        var text by remember { mutableStateOf("") }
        val device = CastDevice.fromAddress(text)
        MixDialog("TV address", "Connect", { player.castTo(device); typing = false }, { typing = false }, enabled = device != null) {
            MixTextField(text, { text = it }, "Like 192.168.1.20")
            Text("You find it in the TV's network settings or in the Google Home app.", style = Mix.type.bodySmall)
        }
    }
}
