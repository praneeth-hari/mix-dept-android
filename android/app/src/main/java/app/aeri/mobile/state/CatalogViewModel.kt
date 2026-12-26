package app.aeri.mobile.state

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.aeri.mobile.BrowseData
import app.aeri.mobile.ChartsData
import app.aeri.mobile.HomeData
import app.aeri.mobile.RustCore
import app.aeri.mobile.Shelf
import app.aeri.mobile.Track
import app.aeri.mobile.friendlyError
import app.aeri.mobile.mixDept
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What a screen that depends on the network can be showing. There is no "blank" case. */
sealed interface Loadable<out T> {
    data object Loading : Loadable<Nothing>
    data class Failed(val message: String) : Loadable<Nothing>
    data class Ready<T>(val data: T, val refreshing: Boolean = false) : Loadable<T>
}

val <T> Loadable<T>.dataOrNull: T? get() = (this as? Loadable.Ready)?.data

enum class SearchFilter(val label: String, val key: String) {
    ALL("All", ""),
    SONGS("Songs", "songs"),
    VIDEOS("Videos", "videos"),
    ALBUMS("Albums", "albums"),
    ARTISTS("Artists", "artists"),
    PLAYLISTS("Playlists", "playlists")
}

data class SearchState(
    val input: String = "",
    /** The query the results belong to; null until something has been searched. */
    val submitted: String? = null,
    val filter: SearchFilter = SearchFilter.ALL,
    val suggestions: List<String> = emptyList(),
    val results: Loadable<List<Shelf>> = Loadable.Ready(emptyList())
) {
    /** While editing, suggestions replace the results of the previous query. */
    val isEditing: Boolean get() = submitted == null || input.trim() != submitted
}

/** Everything that comes from the online catalogue. */
class CatalogViewModel(application: Application) : AndroidViewModel(application) {
    private val library = application.mixDept.library
    private val settings = application.mixDept.settings

    val home = MutableStateFlow<Loadable<HomeData>>(Loadable.Loading)
    val homeChip = MutableStateFlow("")
    val explore = MutableStateFlow<Loadable<HomeData>>(Loadable.Loading)
    val charts = MutableStateFlow<Loadable<ChartsData>>(Loadable.Loading)
    val search = MutableStateFlow(SearchState())

    /** Shelves built around the most recently played online track, with that track. */
    val becauseYouPlayed = MutableStateFlow<Pair<Track, List<Shelf>>?>(null)

    private val pages = object : LinkedHashMap<Route.Browse, MutableStateFlow<Loadable<BrowseData>>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Route.Browse, MutableStateFlow<Loadable<BrowseData>>>) =
            size > 24
    }
    private val jobs = mutableMapOf<Any, Job>()

    init {
        viewModelScope.launch {
            settings.settings.map { it.contentCountry }.distinctUntilChanged().collect { country ->
                RustCore.setRegion(country)
                loadHome()
                loadExplore()
                loadCharts("")
            }
        }
        viewModelScope.launch {
            library.recentlyPlayed
                .map { rows -> rows.firstOrNull { !it.track.isLocal }?.track }
                .distinctUntilChanged { a, b -> a?.id == b?.id }
                .collect { seed -> if (becauseYouPlayed.value == null) loadBecauseYouPlayed(seed) }
        }
    }

    /** Runs [block], keeping old content on screen while it refreshes and if the refresh fails. */
    private fun <T> load(key: Any, target: MutableStateFlow<Loadable<T>>, keepOld: Boolean = true, block: suspend () -> T) {
        jobs[key]?.cancel()
        val old = target.value.dataOrNull.takeIf { keepOld }
        target.value = if (old != null) Loadable.Ready(old, refreshing = true) else Loadable.Loading
        jobs[key] = viewModelScope.launch {
            target.value = try {
                Loadable.Ready(block())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (old != null) {
                    getApplication<Application>().mixDept.messages.show(friendlyError(e))
                    Loadable.Ready(old)
                } else {
                    Loadable.Failed(friendlyError(e))
                }
            }
        }
    }

    fun loadHome(chip: String = homeChip.value) {
        val sameChip = chip == homeChip.value
        homeChip.value = chip
        // The chips themselves must stay on screen while another mood loads.
        val chips = home.value.dataOrNull?.chips.orEmpty()
        if (!sameChip) home.update { HomeData(chips, emptyList()).let { d -> Loadable.Ready(d, refreshing = true) } }
        load("home", home) {
            val data = RustCore.home(chip)
            if (data.chips.isEmpty()) data.copy(chips = chips) else data
        }
    }

    fun refreshHome() {
        loadHome()
        viewModelScope.launch { loadBecauseYouPlayed(becauseYouPlayed.value?.first) }
    }

    private suspend fun loadBecauseYouPlayed(seed: Track?) {
        if (seed == null) return
        try {
            val shelves = RustCore.related(seed.id)
            if (shelves.isNotEmpty()) becauseYouPlayed.value = seed to shelves
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // An optional extra: Home still has everything else.
        }
    }

    fun loadExplore() = load("explore", explore) { RustCore.explore() }

    fun loadCharts(country: String) = load("charts", charts) { RustCore.charts(country) }

    // --- Album, artist, playlist, mood and "see all" pages ---
    fun page(route: Route.Browse): StateFlow<Loadable<BrowseData>> = pages.getOrPut(route) {
        MutableStateFlow<Loadable<BrowseData>>(Loadable.Loading).also { loadPage(route, it) }
    }

    fun reloadPage(route: Route.Browse) {
        pages[route]?.let { loadPage(route, it) }
    }

    private fun loadPage(route: Route.Browse, target: MutableStateFlow<Loadable<BrowseData>>) =
        load(route, target) { RustCore.browse(route.id, route.params) }

    // --- Search ---
    private var suggestionJob: Job? = null
    private val searchResults = MutableStateFlow<Loadable<List<Shelf>>>(Loadable.Ready(emptyList()))

    init {
        viewModelScope.launch { searchResults.collect { r -> search.update { it.copy(results = r) } } }
    }

    fun editSearch(input: String) {
        // Emptying the box also drops a search still on its way.
        if (input.isBlank()) return clearSearch()
        search.update { it.copy(input = input) }
        suggestionJob?.cancel()
        suggestionJob = viewModelScope.launch {
            delay(200)
            val found = try {
                RustCore.searchSuggestions(input.trim())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            search.update { if (it.input == input) it.copy(suggestions = found) else it }
        }
    }

    fun submitSearch(query: String = search.value.input, filter: SearchFilter = search.value.filter) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        suggestionJob?.cancel()
        search.update { it.copy(input = clean, submitted = clean, filter = filter, suggestions = emptyList()) }
        viewModelScope.launch { library.recordSearch(clean) }
        load("search", searchResults, keepOld = false) { RustCore.search(clean, filter.key) }
    }

    fun clearSearch() {
        suggestionJob?.cancel()
        jobs["search"]?.cancel()
        searchResults.value = Loadable.Ready(emptyList())
        search.value = SearchState(filter = search.value.filter)
    }
}
