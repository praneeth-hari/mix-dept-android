package app.aeri.mobile.ui.player

import android.os.SystemClock
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aeri.mobile.audio.EqPreset
import app.aeri.mobile.data.AppSettings
import app.aeri.mobile.data.TrackPreferenceEntity
import app.aeri.mobile.playback.PlaybackControls
import app.aeri.mobile.state.Route
import app.aeri.mobile.ui.LocalActions
import app.aeri.mobile.ui.components.ChipRow
import app.aeri.mobile.ui.components.MixChip
import app.aeri.mobile.ui.components.MixSheet
import app.aeri.mobile.ui.components.SettingRow
import app.aeri.mobile.ui.components.SheetAction
import app.aeri.mobile.ui.components.SliderRow
import app.aeri.mobile.ui.components.SwitchRow
import app.aeri.mobile.ui.components.formatTime
import app.aeri.mobile.ui.screens.SettingsGroup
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
