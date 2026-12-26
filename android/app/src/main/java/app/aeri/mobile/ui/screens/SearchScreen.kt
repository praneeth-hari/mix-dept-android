package app.aeri.mobile.ui.screens

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aeri.mobile.Card
import app.aeri.mobile.HomeData
import app.aeri.mobile.Shelf
import app.aeri.mobile.Track
import app.aeri.mobile.state.Loadable
import app.aeri.mobile.state.SearchFilter
import app.aeri.mobile.ui.LocalActions
import app.aeri.mobile.ui.rememberMessages
import app.aeri.mobile.ui.components.Artwork
import app.aeri.mobile.ui.components.CardListRow
import app.aeri.mobile.ui.components.ChipRow
import app.aeri.mobile.ui.components.ErrorState
import app.aeri.mobile.ui.components.GlassPanel
import app.aeri.mobile.ui.components.MessageState
import app.aeri.mobile.ui.components.MixChip
import app.aeri.mobile.ui.components.MixIconButton
import app.aeri.mobile.ui.components.PagePadding
import app.aeri.mobile.ui.components.RowSkeleton
import app.aeri.mobile.ui.components.SectionHeader
import app.aeri.mobile.ui.components.ShelfSection
import app.aeri.mobile.ui.components.TrackRow
import app.aeri.mobile.ui.components.cardFallback
import app.aeri.mobile.ui.components.pressable
import app.aeri.mobile.ui.theme.Mix
import app.aeri.mobile.ui.theme.Radius

@Composable
fun SearchScreen(reselected: Int) {
    val actions = LocalActions.current
    val catalog = actions.catalog
    val state by catalog.search.collectAsStateWithLifecycle()
    val history by actions.library.searches.collectAsStateWithLifecycle()
    val explore by catalog.explore.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val list = rememberLazyListState()

    fun submit(query: String = state.input, filter: SearchFilter = state.filter) {
        keyboard?.hide()
        focusManager.clearFocus()
        catalog.submitSearch(query, filter)
    }

    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val heard = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (result.resultCode == Activity.RESULT_OK && !heard.isNullOrBlank()) submit(heard)
    }
    val messages = rememberMessages()

    // Tapping the Search tab again is a request to type.
    LaunchedEffect(reselected) { if (reselected > 0) focus.requestFocus() }
    // Scrolling through results means the person is done typing.
    LaunchedEffect(list.isScrollInProgress) { if (list.isScrollInProgress) keyboard?.hide() }
    LaunchedEffect(state.submitted, state.filter) { list.scrollToItem(0) }

    Column(Modifier.fillMaxSize()) {
        SearchField(
            state.input,
            catalog::editSearch,
            onSubmit = { submit() },
            onClear = { catalog.clearSearch(); focus.requestFocus() },
            onVoice = {
                try {
                    voice.launch(
                        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            .putExtra(RecognizerIntent.EXTRA_PROMPT, "What do you want to hear?")
                    )
                } catch (_: ActivityNotFoundException) {
                    messages.show("This phone has no voice input app.")
                }
            },
            modifier = Modifier.focusRequester(focus)
        )
        if (!state.isEditing) ChipRow {
            SearchFilter.entries.forEach { f -> MixChip(f.label, f == state.filter, { submit(filter = f) }) }
        }
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = pagePadding(LocalBottomSpace.current)) {
            when {
                state.input.isBlank() -> idle(history, explore, ::submit, catalog::editSearch, actions.library::deleteSearch, actions.library::clearSearches)
                state.isEditing -> {
                    item(key = "typed") { QueryRow(Icons.Rounded.Search, "Search for “${state.input.trim()}”", { submit() }) }
                    items(state.suggestions, key = { "s-$it" }) { s ->
                        QueryRow(Icons.Rounded.Search, s, { submit(s) }) {
                            MixIconButton(Icons.Rounded.NorthWest, "Edit $s", { catalog.editSearch("$s ") }, size = 18.dp)
                        }
                    }
                }
                else -> when (val r = state.results) {
                    is Loadable.Loading -> item { RowSkeleton(Modifier.padding(top = 8.dp)) }
                    is Loadable.Failed -> item { ErrorState(r.message, { submit() }) }
                    is Loadable.Ready -> if (r.data.isEmpty()) item {
                        MessageState(
                            Icons.Rounded.SearchOff,
                            "No results for “${state.submitted}”",
                            if (state.filter == SearchFilter.ALL) "Check the spelling or try fewer words." else "Nothing matches in ${state.filter.label}.",
                            action = if (state.filter == SearchFilter.ALL) null else "Search everything",
                            onAction = { submit(filter = SearchFilter.ALL) }
                        )
                    } else results(r.data)
                }
            }
        }
    }
}

private fun LazyListScope.idle(
    history: List<String>,
    explore: Loadable<HomeData>,
    onSearch: (String) -> Unit,
    onEdit: (String) -> Unit,
    onDelete: (String) -> Unit,
    onClear: () -> Unit
) {
    if (history.isNotEmpty()) {
        item(key = "recent") { SectionHeader("Recent searches", action = "Clear", onAction = onClear) }
        items(history.take(8), key = { "h-$it" }) { q ->
            QueryRow(Icons.Rounded.History, q, { onSearch(q) }) {
                MixIconButton(Icons.Rounded.Close, "Forget $q", { onDelete(q) }, size = 18.dp)
            }
        }
    }
    val moods = (explore as? Loadable.Ready)?.data?.shelves?.firstOrNull { it.cards.firstOrNull()?.kind == "mood" }
    if (moods != null) item(key = "moods") { ShelfSection(moods) }
    else if (history.isEmpty()) item(key = "hint") {
        MessageState(Icons.Rounded.Search, "Find something to play", "Search songs, albums, artists and playlists.")
    }
}

private fun LazyListScope.results(shelves: List<Shelf>) {
    shelves.forEachIndexed { index, shelf ->
        item(key = "title-$index") { SectionHeader(shelf.title) }
        if (shelf.title == "Top result") {
            item(key = "top") { TopResult(shelf.tracks.firstOrNull(), shelf.cards.firstOrNull()) }
        } else {
            items(shelf.tracks, key = { "$index-${it.id}" }) { t ->
                val actions = LocalActions.current
                TrackRow(t, { actions.player.play(t) })
            }
            items(shelf.cards, key = { "$index-${it.id}" }) { c ->
                val actions = LocalActions.current
                CardListRow(c) { actions.openCard(c) }
            }
        }
    }
}

@Composable
private fun TopResult(track: Track?, card: Card?) {
    val actions = LocalActions.current
    val artist = card?.kind == "artist"
    GlassPanel(Modifier.fillMaxWidth().padding(horizontal = PagePadding)) {
        Row(
            Modifier.fillMaxWidth()
                .pressable({ track?.let { actions.player.play(it) } ?: card?.let(actions::openCard) }, shape = Radius.panel)
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Artwork(
                track?.thumbUrl ?: card?.thumbUrl,
                Modifier.size(88.dp),
                px = 300,
                shape = if (artist) CircleShape else Radius.art,
                fallback = cardFallback(card?.kind ?: "playlist")
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(track?.title ?: card?.title.orEmpty(), style = Mix.type.titleLarge, color = Mix.colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(track?.artist ?: card?.subtitle.orEmpty(), style = Mix.type.bodyMedium, color = Mix.colors.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (track != null) Box(Modifier.size(44.dp).clip(CircleShape).background(Mix.colors.accent), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Mix.colors.onAccent)
            }
        }
    }
}

@Composable
private fun QueryRow(icon: ImageVector, text: String, onClick: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().pressable(onClick, scale = 0.985f).heightIn(min = 52.dp).padding(start = PagePadding, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = Mix.colors.muted, modifier = Modifier.size(20.dp))
        Text(text, style = Mix.type.bodyLarge, color = Mix.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 14.dp))
        trailing()
    }
}

@Composable
private fun SearchField(
    value: String,
    onChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onClear: () -> Unit,
    onVoice: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = Mix.colors
    Row(
        Modifier.padding(horizontal = PagePadding, vertical = 8.dp).fillMaxWidth().height(52.dp).clip(Radius.pill).background(colors.surface).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Search, null, tint = colors.secondary, modifier = Modifier.size(20.dp))
        Box(Modifier.weight(1f).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text("Songs, albums, artists", style = Mix.type.bodyLarge, color = colors.muted, maxLines = 1)
            BasicTextField(
                value,
                onChange,
                singleLine = true,
                textStyle = Mix.type.bodyLarge.copy(color = colors.text),
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                modifier = modifier.fillMaxWidth().semantics { contentDescription = "Search" }
            )
        }
        if (value.isNotEmpty()) MixIconButton(Icons.Rounded.Close, "Clear search", onClear, size = 20.dp)
        else MixIconButton(Icons.Rounded.Mic, "Voice search", onVoice, size = 22.dp)
    }
}
