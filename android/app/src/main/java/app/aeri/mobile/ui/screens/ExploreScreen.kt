package app.aeri.mobile.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aeri.mobile.state.Loadable
import app.aeri.mobile.state.Route
import app.aeri.mobile.state.dataOrNull
import app.aeri.mobile.ui.LocalActions
import app.aeri.mobile.ui.components.ChipRow
import app.aeri.mobile.ui.components.ErrorState
import app.aeri.mobile.ui.components.MixChip
import app.aeri.mobile.ui.components.MixSheet
import app.aeri.mobile.ui.components.PagePadding
import app.aeri.mobile.ui.components.SettingRow
import app.aeri.mobile.ui.components.ShelfSection
import app.aeri.mobile.ui.components.ShelfSkeleton
import app.aeri.mobile.ui.theme.Mix
import java.util.Locale

fun countryName(code: String): String =
    if (code == "ZZ") "Global" else Locale("", code).getDisplayCountry(Locale.getDefault()).ifBlank { code }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExploreScreen(reselected: Int) {
    val actions = LocalActions.current
    val explore by actions.catalog.explore.collectAsStateWithLifecycle()
    val charts by actions.catalog.charts.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    LaunchedEffect(reselected) { if (reselected > 0) list.animateScrollToItem(0) }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = PagePadding), contentAlignment = Alignment.CenterStart) {
            Text("Explore", style = Mix.type.headlineMedium, color = Mix.colors.text, modifier = Modifier.semantics { heading() })
        }
        PullToRefreshBox(
            isRefreshing = (explore as? Loadable.Ready)?.refreshing == true,
            onRefresh = {
                actions.catalog.loadExplore()
                actions.catalog.loadCharts(charts.dataOrNull?.selected.orEmpty())
            },
            modifier = Modifier.weight(1f)
        ) {
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = pagePadding(LocalBottomSpace.current)) {
                item(key = "links") {
                    ChipRow {
                        MixChip("New releases", false, { actions.nav.open(Route.Browse("FEmusic_new_releases")) }, icon = Icons.Rounded.NewReleases)
                        MixChip("Moods & genres", false, { actions.nav.open(Route.Browse("FEmusic_moods_and_genres")) }, icon = Icons.Rounded.Mood)
                        val country = charts.dataOrNull?.selected
                        MixChip(if (country == null) "Charts" else "Charts: ${countryName(country)}", false, { picking = true }, icon = Icons.Rounded.Public)
                    }
                }
                when (val e = explore) {
                    is Loadable.Loading -> item(key = "loading") { ShelfSkeleton(shelves = 3) }
                    is Loadable.Failed -> item(key = "failed") { ErrorState(e.message, actions.catalog::loadExplore) }
                    is Loadable.Ready -> items(e.data.shelves, key = { "explore-${it.title}" }) { ShelfSection(it) }
                }
                when (val c = charts) {
                    is Loadable.Loading -> item(key = "charts-loading") { ShelfSkeleton(shelves = 1) }
                    is Loadable.Failed -> item(key = "charts-failed") { ErrorState(c.message, { actions.catalog.loadCharts("") }) }
                    is Loadable.Ready -> items(c.data.shelves, key = { "charts-${it.title}" }) {
                        ShelfSection(it, subtitle = c.data.selected?.let(::countryName))
                    }
                }
            }
        }
    }

    if (picking) {
        val data = charts.dataOrNull
        val countries = remember(data) {
            data?.countries.orEmpty().map { it to countryName(it) }.sortedWith(compareBy({ it.first != "ZZ" }, { it.second }))
        }
        MixSheet({ picking = false }, "Charts for") { close ->
            if (countries.isEmpty()) SettingRow("Charts aren't available", "Pull down on Explore to try again.")
            countries.forEach { (code, name) ->
                SettingRow(name, onClick = { close { actions.catalog.loadCharts(code) } }) { RadioButton(code == data?.selected, null) }
            }
        }
    }
}
