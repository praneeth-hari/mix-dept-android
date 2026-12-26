package app.aeri.mobile.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aeri.mobile.state.Route
import app.aeri.mobile.ui.LocalActions
import app.aeri.mobile.ui.components.MixSheet
import app.aeri.mobile.ui.components.MixTextField
import app.aeri.mobile.ui.components.PillButton
import app.aeri.mobile.ui.components.PillStyle
import app.aeri.mobile.ui.components.RowSkeleton
import app.aeri.mobile.ui.components.SettingRow
import app.aeri.mobile.ui.components.TrackRow
import app.aeri.mobile.ui.theme.Mix

@Composable
fun AiSheet(onDismiss: () -> Unit) {
    val actions = LocalActions.current
    val ai by actions.library.aiState.collectAsStateWithLifecycle()
    var prompt by remember { mutableStateOf("") }
    MixSheet(onDismiss, "Ask AI for songs") { close ->
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!ai.configured) {
                Text("Describe a mood and get a list of songs. This needs a key from your own AI service.", style = Mix.type.bodyMedium, color = Mix.colors.secondary)
                PillButton("Set up AI service", { close { actions.open(Route.SettingsGroup(SettingsGroup.ADVANCED.name)) } }, style = PillStyle.ACCENT)
            } else {
                val ask = { if (prompt.isNotBlank() && !ai.loading) actions.library.askAi(prompt.trim()) }
                MixTextField(prompt, { prompt = it }, "What do you feel like hearing?", onDone = { ask() })
                PillButton(if (ai.loading) "Finding songs…" else "Find songs", { ask() }, style = PillStyle.ACCENT, enabled = prompt.isNotBlank() && !ai.loading)
                ai.error?.let { Text(it, style = Mix.type.bodyMedium, color = Mix.colors.accent) }
            }
        }
        if (ai.loading) RowSkeleton(rows = 4)
        val found = ai.results.mapNotNull { it.track }
        if (found.isNotEmpty()) Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton("Play all", { close { actions.player.playAll(found) } }, icon = Icons.Rounded.PlayArrow)
            PillButton("Save", { close { actions.showAddToPlaylist(found) } }, icon = Icons.AutoMirrored.Rounded.PlaylistAdd)
        }
        ai.results.forEach { r ->
            if (r.track != null) TrackRow(r.track, { actions.player.play(r.track, found) }, detail = r.suggestion.reason.ifBlank { null })
            else SettingRow(r.suggestion.title, "${r.suggestion.artist} • Not found on YouTube Music")
        }
    }
}
