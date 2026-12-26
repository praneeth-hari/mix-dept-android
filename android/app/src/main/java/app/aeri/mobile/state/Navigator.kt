package app.aeri.mobile.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import app.aeri.mobile.domain.SmartPlaylist

enum class Tab(val label: String) { HOME("Home"), EXPLORE("Explore"), SEARCH("Search"), LIBRARY("Library") }

/** A screen opened on top of a tab. */
sealed interface Route {
    data class Browse(val id: String, val params: String? = null) : Route
    data class Playlist(val id: Long) : Route
    data class Smart(val kind: SmartPlaylist) : Route
    data object Insights : Route
    data object Settings : Route
    data class SettingsGroup(val name: String) : Route
}

/** Each tab keeps its own stack of screens, so switching tabs never loses your place. */
data class NavState(
    val tab: Tab = Tab.HOME,
    val stacks: Map<Tab, List<Route>> = emptyMap(),
    /** Bumped when the current tab is tapped again at its root, which scrolls it to the top. */
    val reselected: Int = 0
) {
    val stack: List<Route> get() = stacks[tab].orEmpty()
    val top: Route? get() = stack.lastOrNull()
    val canGoBack: Boolean get() = stack.isNotEmpty() || tab != Tab.HOME

    fun open(route: Route): NavState =
        if (top == route) this else copy(stacks = stacks + (tab to stack + route))

    fun select(next: Tab): NavState = when {
        next != tab -> copy(tab = next)
        stack.isNotEmpty() -> copy(stacks = stacks - tab)
        else -> copy(reselected = reselected + 1)
    }

    /** Closes the top screen; at a tab's root goes to Home. */
    fun back(): NavState =
        if (stack.isNotEmpty()) copy(stacks = stacks + (tab to stack.dropLast(1))) else copy(tab = Tab.HOME)
}

class Navigator(initial: NavState = NavState()) {
    var state by mutableStateOf(initial)
        private set

    fun open(route: Route) { state = state.open(route) }
    fun select(tab: Tab) { state = state.select(tab) }
    fun back() { state = state.back() }

    /** Opens [tab] at its root. */
    fun jumpTo(tab: Tab) { state = state.copy(tab = tab, stacks = state.stacks - tab) }

    companion object {
        val Saver: Saver<Navigator, Any> = Saver(
            save = { nav -> ArrayList(NavCodec.encode(nav.state)) },
            restore = { saved -> Navigator(NavCodec.decode((saved as List<*>).filterIsInstance<String>())) }
        )
    }
}

/** Flat strings survive process death without making every route Parcelable. */
internal object NavCodec {
    private const val SEP = "\u001F"

    fun encode(state: NavState): List<String> =
        listOf(state.tab.name) + state.stacks.flatMap { (tab, routes) ->
            routes.map { route ->
                when (route) {
                    is Route.Browse -> listOf(tab.name, "browse", route.id, route.params.orEmpty())
                    is Route.Playlist -> listOf(tab.name, "playlist", route.id.toString())
                    is Route.Smart -> listOf(tab.name, "smart", route.kind.name)
                    is Route.Insights -> listOf(tab.name, "insights")
                    is Route.Settings -> listOf(tab.name, "settings")
                    is Route.SettingsGroup -> listOf(tab.name, "group", route.name)
                }.joinToString(SEP)
            }
        }

    fun decode(saved: List<String>): NavState {
        val tab = Tab.entries.firstOrNull { it.name == saved.firstOrNull() } ?: Tab.HOME
        val stacks = mutableMapOf<Tab, List<Route>>()
        for (line in saved.drop(1)) {
            val parts = line.split(SEP)
            val owner = Tab.entries.firstOrNull { it.name == parts[0] } ?: continue
            val route = when (parts.getOrNull(1)) {
                "browse" -> Route.Browse(parts[2], parts.getOrNull(3)?.ifEmpty { null })
                "playlist" -> parts[2].toLongOrNull()?.let { Route.Playlist(it) }
                "smart" -> SmartPlaylist.entries.firstOrNull { it.name == parts[2] }?.let { Route.Smart(it) }
                "insights" -> Route.Insights
                "settings" -> Route.Settings
                "group" -> Route.SettingsGroup(parts[2])
                else -> null
            } ?: continue
            stacks[owner] = stacks[owner].orEmpty() + route
        }
        return NavState(tab, stacks)
    }
}
