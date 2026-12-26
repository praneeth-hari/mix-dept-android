package app.aeri.mobile.ui.components

import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbDownOffAlt
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aeri.mobile.Track
import app.aeri.mobile.state.Route
import app.aeri.mobile.ui.LocalActions
import app.aeri.mobile.ui.TrackMenuContext
import app.aeri.mobile.ui.theme.Mix
import app.aeri.mobile.ui.theme.Radius
import kotlinx.coroutines.launch

/** The app's bottom sheet. [content] gets a function that slides it away, then runs an action. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MixSheet(onDismiss: () -> Unit, title: String? = null, content: @Composable ColumnScope.(close: (() -> Unit) -> Unit) -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        shape = Radius.sheet,
        containerColor = Mix.colors.menu,
        contentColor = Mix.colors.text
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding().padding(bottom = 12.dp)) {
            if (title != null) {
                Text(title, style = Mix.type.titleLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            }
            content { then ->
                scope.launch { state.hide() }.invokeOnCompletion {
                    onDismiss()
                    then()
                }
            }
        }
    }
}

@Composable
fun SheetAction(icon: ImageVector, label: String, onClick: () -> Unit, detail: String? = null, active: Boolean = false, danger: Boolean = false) {
    val tint = when {
        danger -> Color(0xFFFF6B6B)
        active -> Mix.colors.accent
        else -> Mix.colors.text
    }
    Row(
        Modifier.fillMaxWidth().pressable(onClick, scale = 0.985f).heightIn(min = 52.dp).padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = Mix.type.bodyLarge, color = if (danger) tint else Mix.colors.text)
            if (detail != null) Text(detail, style = Mix.type.bodySmall, color = Mix.colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun TrackSummary(track: Track, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Artwork(track.thumbUrl, Modifier.size(56.dp), px = 226)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(track.title, style = Mix.type.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (track.artist.isNotBlank()) Text(track.artist, style = Mix.type.bodyMedium, color = Mix.colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

fun shareLink(track: Track) = "https://music.youtube.com/watch?v=${track.id}"

@Composable
fun TrackMenuSheet(track: Track, context: TrackMenuContext?, onDismiss: () -> Unit) {
    val actions = LocalActions.current
    val liked = track.id in actions.library.favoriteIds.collectAsStateWithLifecycle().value
    val settings = actions.library.settings.collectAsStateWithLifecycle().value
    val disliked = settings?.dislikedSongs.orEmpty().any { it.id == track.id }
    val hidden = settings?.hiddenSongs.orEmpty().any { it.id == track.id }
    MixSheet(onDismiss) { close ->
        TrackSummary(track)
        Spacer(Modifier.height(4.dp))
        SheetAction(Icons.AutoMirrored.Rounded.PlaylistPlay, "Play next", { close { actions.player.playNext(listOf(track)) } })
        SheetAction(Icons.AutoMirrored.Rounded.QueueMusic, "Add to queue", { close { actions.player.addToQueue(listOf(track)) } })
        if (context != null) SheetAction(Icons.Rounded.Close, context.removeLabel, { close(context.onRemove) }, danger = true)
        SheetAction(
            if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            if (liked) "Remove from Liked" else "Add to Liked",
            { close { actions.library.toggleFavorite(track) } },
            active = liked
        )
        SheetAction(
            if (disliked) Icons.Rounded.ThumbDown else Icons.Rounded.ThumbDownOffAlt, if (disliked) "Remove dislike" else "Dislike", { close { actions.dislike(track, !disliked) } },
            detail = if (disliked) null else "Never suggest or play it by itself", active = disliked
        )
        SheetAction(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add to playlist", { close { actions.showAddToPlaylist(listOf(track)) } })
        if (!track.isLocal) SheetAction(Icons.Rounded.Radio, "Start radio", { close { actions.player.startRadio(track) } })
        track.albumId?.let { id ->
            SheetAction(Icons.Rounded.Album, "Go to album", { close { actions.open(Route.Browse(id)) } }, detail = track.album)
        }
        track.artists.filter { it.id != null }.forEach { artist ->
            SheetAction(Icons.Rounded.Person, "Go to artist", { close { actions.openArtist(artist) } }, detail = artist.name)
        }
        if (!track.isLocal) {
            SheetAction(Icons.Rounded.Share, "Share", { close { actions.share(shareLink(track)) } })
            SheetAction(Icons.Rounded.Link, "Copy link", { close { actions.copy(shareLink(track)) } })
        }
        SheetAction(Icons.Rounded.Info, "Song info", { close { actions.showSongInfo(track) } })
        if (!track.isLocal) SheetAction(
            if (hidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, if (hidden) "Show song again" else "Hide song",
            { close { actions.hide(track, !hidden) } }, detail = if (hidden) null else "Leave it out of Home, suggestions and online lists"
        )
    }
}

@Composable
fun AddToPlaylistSheet(tracks: List<Track>, onDismiss: () -> Unit) {
    val actions = LocalActions.current
    val playlists by actions.library.playlists.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(false) }
    if (creating) {
        PlaylistDialog("New playlist", "Create", onDismiss = onDismiss) { name, description ->
            actions.library.createPlaylist(name, description, tracks)
            onDismiss()
        }
        return
    }
    MixSheet(onDismiss, if (tracks.size == 1) "Add to playlist" else "Add ${tracks.size} songs to playlist") { close ->
        SheetAction(Icons.Rounded.Add, "New playlist", { creating = true }, active = true)
        playlists.forEach { playlist ->
            Row(
                Modifier.fillMaxWidth()
                    .pressable({ close { actions.library.addToPlaylist(playlist, tracks) } }, scale = 0.985f)
                    .heightIn(min = 60.dp).padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Artwork(playlist.customArtUri ?: playlist.coverThumb, Modifier.size(44.dp), fallback = cardFallback("playlist"))
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(playlist.name, style = Mix.type.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(songCount(playlist.trackCount), style = Mix.type.bodySmall, color = Mix.colors.secondary)
                }
            }
        }
    }
}

fun songCount(n: Int) = if (n == 1) "1 song" else "$n songs"

@Composable
fun MixTextField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    secret: Boolean = false,
    minLines: Int = 1,
    onDone: (() -> Unit)? = null
) = OutlinedTextField(
    value,
    onChange,
    modifier.fillMaxWidth(),
    label = { Text(label) },
    singleLine = singleLine,
    minLines = minLines,
    maxLines = if (singleLine) 1 else maxOf(8, minLines),
    visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
    keyboardOptions = KeyboardOptions(
        capitalization = if (secret) KeyboardCapitalization.None else KeyboardCapitalization.Sentences,
        keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text,
        imeAction = if (onDone != null) ImeAction.Done else ImeAction.Default
    ),
    keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Mix.colors.accent, focusedLabelColor = Mix.colors.accent, cursorColor = Mix.colors.accent)
)

@Composable
fun MixDialog(
    title: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    enabled: Boolean = true,
    dismiss: String = "Cancel",
    content: @Composable ColumnScope.() -> Unit
) = AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = Mix.colors.menu,
    titleContentColor = Mix.colors.text,
    textContentColor = Mix.colors.secondary,
    title = { Text(title, style = Mix.type.titleLarge) },
    text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp), content = content) },
    confirmButton = { TextButton(onConfirm, enabled = enabled) { Text(confirm) } },
    dismissButton = { TextButton(onDismiss) { Text(dismiss, color = Mix.colors.secondary) } }
)

@Composable
fun PlaylistDialog(
    title: String,
    confirm: String,
    name: String = "",
    description: String = "",
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    var newName by remember { mutableStateOf(name) }
    var newDescription by remember { mutableStateOf(description) }
    MixDialog(title, confirm, { onConfirm(newName.trim(), newDescription.trim()) }, onDismiss, enabled = newName.isNotBlank()) {
        MixTextField(newName, { newName = it }, "Name")
        MixTextField(newDescription, { newDescription = it }, "Description (optional)", singleLine = false)
    }
}

// --- Settings rows, also used in the player's sound sheets ---
@Composable
fun SettingRow(title: String, detail: String? = null, onClick: (() -> Unit)? = null, icon: ImageVector? = null, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.pressable(onClick, scale = 0.985f) else Modifier)
            .heightIn(min = 60.dp).padding(horizontal = PagePadding, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (icon != null) Icon(icon, null, tint = Mix.colors.secondary, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = Mix.type.titleSmall, color = Mix.colors.text)
            if (detail != null) Text(detail, style = Mix.type.bodySmall, color = Mix.colors.secondary)
        }
        trailing()
    }
}

@Composable
fun SwitchRow(title: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(
        Modifier.fillMaxWidth()
            .semantics { stateDescription = if (checked) "On" else "Off" }
            .pressable({ onChange(!checked) }, enabled = enabled, scale = 0.985f, role = Role.Switch)
            .heightIn(min = 60.dp).padding(horizontal = PagePadding, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Mix.type.titleSmall, color = if (enabled) Mix.colors.text else Mix.colors.muted)
            if (detail != null) Text(detail, style = Mix.type.bodySmall, color = Mix.colors.secondary)
        }
        Switch(checked, null, enabled = enabled, colors = SwitchDefaults.colors(checkedTrackColor = Mix.colors.accent, checkedThumbColor = Mix.colors.onAccent, checkedBorderColor = Mix.colors.accent))
    }
}

/** The slim slider used for seeking and settings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MixSlider(
    value: Float,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true
) {
    val colors = Mix.colors
    val fraction = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
    Slider(
        value, onChange, modifier.height(40.dp), enabled,
        valueRange = range, steps = steps, onValueChangeFinished = onFinished,
        thumb = { Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) { Box(Modifier.size(14.dp).clip(CircleShape).background(colors.text)) } },
        track = {
            Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(colors.text.copy(alpha = 0.18f))) {
                Box(Modifier.fillMaxWidth(fraction).height(4.dp).background(colors.accent))
            }
        }
    )
}

@Composable
fun SliderRow(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    label: (Float) -> String,
    onChange: (Float) -> Unit,
    steps: Int = 0,
    detail: String? = null
) {
    // The thumb follows the finger at once; the setting is saved when it lifts.
    var live by remember(value) { mutableStateOf(value) }
    Column(Modifier.fillMaxWidth().padding(horizontal = PagePadding, vertical = 8.dp)) {
        Row {
            Text(title, style = Mix.type.titleSmall, color = Mix.colors.text, modifier = Modifier.weight(1f))
            Text(label(live), style = Mix.type.bodyMedium, color = Mix.colors.secondary)
        }
        if (detail != null) Text(detail, style = Mix.type.bodySmall, color = Mix.colors.secondary)
        MixSlider(live, { live = it }, { onChange(live) }, Modifier.semantics { contentDescription = title; stateDescription = label(live) }, range, steps)
    }
}

@Composable
fun <T> ChoiceRow(title: String, options: List<T>, selected: T?, label: (T) -> String, detail: String? = null, onSelect: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(title, style = Mix.type.titleSmall, color = Mix.colors.text, modifier = Modifier.padding(horizontal = PagePadding))
        if (detail != null) Text(detail, style = Mix.type.bodySmall, color = Mix.colors.secondary, modifier = Modifier.padding(horizontal = PagePadding))
        ChipRow { options.forEach { option -> MixChip(label(option), option == selected, { onSelect(option) }) } }
    }
}
