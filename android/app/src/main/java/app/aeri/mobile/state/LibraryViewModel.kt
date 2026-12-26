package app.aeri.mobile.state

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.aeri.mobile.RustCore
import app.aeri.mobile.Track
import app.aeri.mobile.audio.MediaCacheProvider
import app.aeri.mobile.data.AppSettings
import app.aeri.mobile.data.BackupCodec
import app.aeri.mobile.data.BackupException
import app.aeri.mobile.data.BlockedSong
import app.aeri.mobile.data.FollowedArtist
import app.aeri.mobile.data.HistoryEntry
import app.aeri.mobile.data.LibraryBackup
import app.aeri.mobile.data.ListeningHistoryEntity
import app.aeri.mobile.data.LocalMusicRepository
import app.aeri.mobile.data.PlaylistCodec
import app.aeri.mobile.data.PlaylistSummary
import app.aeri.mobile.data.SavedAlbum
import app.aeri.mobile.data.SecureCookieStore
import app.aeri.mobile.data.SettingsDataStore
import app.aeri.mobile.data.TrackFrequency
import app.aeri.mobile.domain.AiTrackSuggestion
import app.aeri.mobile.domain.ListeningStats
import app.aeri.mobile.domain.OpenAiCompatibleProvider
import app.aeri.mobile.domain.PersonalizedMix
import app.aeri.mobile.domain.Recap
import app.aeri.mobile.domain.RecapBuilder
import app.aeri.mobile.domain.RecapPeriod
import app.aeri.mobile.domain.RecommendationEngine
import app.aeri.mobile.domain.SmartPlaylist
import app.aeri.mobile.domain.StatsCalculator
import app.aeri.mobile.mixDept
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AiResolvedSuggestion(val suggestion: AiTrackSuggestion, val track: Track?)

data class AiState(
    val configured: Boolean = false,
    val loading: Boolean = false,
    val results: List<AiResolvedSuggestion> = emptyList(),
    val error: String? = null
)

data class LocalMusic(val permitted: Boolean = false, val scanning: Boolean = false, val tracks: List<Track> = emptyList())

data class Insights(val stats: ListeningStats, val periods: List<RecapPeriod>)

/** "120 liked, 8 playlists, 950 plays" */
fun backupFacts(b: LibraryBackup): String =
    "${b.favorites.size} liked, ${b.playlists.size} ${if (b.playlists.size == 1) "playlist" else "playlists"}, ${b.history.size} ${if (b.history.size == 1) "play" else "plays"}"

/** The listener's own things: library, history, settings, account and AI helper. */
class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.mixDept
    private val repo = app.library
    private val store = app.settings
    private val messages = app.messages
    private val secure = SecureCookieStore(application)
    private val localRepo = LocalMusicRepository(application)
    private val ai = OpenAiCompatibleProvider()

    private fun <T> Flow<T>.asState(initial: T): StateFlow<T> =
        stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

    /** Null until the saved settings have been read, so the wrong theme never flashes. */
    val settings: StateFlow<AppSettings?> =
        store.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val favorites = repo.favorites.asState(emptyList())
    val favoriteIds = repo.favorites.map { list -> list.mapTo(HashSet()) { it.id } as Set<String> }.asState(emptySet())
    val playlists: StateFlow<List<PlaylistSummary>> = repo.playlists.asState(emptyList())
    val recent: StateFlow<List<HistoryEntry>> = repo.recentlyPlayed.asState(emptyList())
    val history: StateFlow<List<HistoryEntry>> = repo.historyTimeline.asState(emptyList())
    val frequent: StateFlow<List<TrackFrequency>> = repo.frequentlyPlayed.asState(emptyList())
    val albums: StateFlow<List<SavedAlbum>> = repo.savedAlbums.asState(emptyList())
    val artists: StateFlow<List<FollowedArtist>> = repo.followedArtists.asState(emptyList())
    val searches: StateFlow<List<String>> = repo.searchHistory.asState(emptyList())
    val local = MutableStateFlow(LocalMusic(localRepo.hasPermission()))
    val discoveryBias = MutableStateFlow(0.5f)

    val mixes: StateFlow<List<PersonalizedMix>> =
        combine(repo.favorites, repo.frequentlyPlayed, repo.recentlyPlayed, discoveryBias, store.settings) { fav, freq, rec, bias, s ->
            RecommendationEngine.buildPersonalizedMixes(
                fav.filterNot { s.isBlocked(it.id) }, freq.filterNot { s.isBlocked(it.track.id) }, rec.map { it.track }.filterNot { s.isBlocked(it.id) }, bias
            )
        }.flowOn(Dispatchers.Default).asState(emptyList())

    /** Null while loading. Recomputed when history changes. */
    val insights: StateFlow<Insights?> = repo.recentlyPlayed.map {
        val (rows, tracks) = loadHistory()
        Insights(StatsCalculator.computeStats(rows, tracks), RecapBuilder.availablePeriods(rows))
    }.flowOn(Dispatchers.Default).asState(null)

    val signedIn = MutableStateFlow(false)
    val aiState = MutableStateFlow(AiState())
    val cacheBytes = MutableStateFlow(0L)

    init {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repo.getSessionCookie()?.let {
                    RustCore.nativeSetCookie(it)
                    signedIn.value = true
                }
                aiState.update { it.copy(configured = !secure.getAiApiKey().isNullOrBlank()) }
            }
            repo.migrateLegacyFavoritesIfNeeded()
        }
        if (localRepo.hasPermission()) scanLocal()
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    // --- Liked songs ---
    fun toggleFavorite(track: Track) = launch {
        repo.toggleFavorite(track)
        // Liking a song takes back a dislike.
        if (settings.value?.dislikedSongs.orEmpty().any { it.id == track.id }) store.update { it.setDisliked(BlockedSong(track.id, "", ""), false) }
    }

    fun likeAll(tracks: List<Track>) = launch {
        repo.bulkAddFavorites(tracks)
        messages.show(if (tracks.size == 1) "Added to Liked" else "${tracks.size} songs added to Liked")
    }

    fun unlikeAll(tracks: List<Track>) = launch {
        val before = favorites.value.filter { liked -> tracks.any { it.id == liked.id } }
        repo.bulkRemoveFavorites(tracks.map { it.id })
        messages.undoable(if (tracks.size == 1) "Removed from Liked" else "${tracks.size} songs removed from Liked") {
            launch { repo.bulkAddFavorites(before) }
        }
    }

    // --- Disliked and hidden songs. Both stay on this phone. ---
    fun setDisliked(track: Track, on: Boolean) = launch {
        val song = BlockedSong(track.id, track.title, track.artist)
        val wasLiked = on && favorites.value.any { it.id == track.id }
        if (wasLiked) repo.bulkRemoveFavorites(listOf(track.id))
        store.update { it.setDisliked(song, on) }
        if (on) messages.undoable("Disliked. It won't be suggested or played by itself.") {
            launch {
                store.update { it.setDisliked(song, false) }
                if (wasLiked) repo.bulkAddFavorites(listOf(track))
            }
        } else messages.show("Dislike removed")
    }

    fun setHidden(track: Track, on: Boolean) = launch {
        val song = BlockedSong(track.id, track.title, track.artist)
        store.update { it.setHidden(song, on) }
        if (on) messages.undoable("Song hidden. Find it again in Settings, Content.") { launch { store.update { it.setHidden(song, false) } } }
        else messages.show("Song shown again")
    }

    // --- Playlists ---
    fun playlist(id: Long) = repo.observePlaylist(id)
    fun playlistTracks(id: Long): Flow<List<Track>> = repo.observePlaylistTracks(id)

    fun createPlaylist(name: String, description: String = "", tracks: List<Track> = emptyList()) = launch {
        val id = repo.createPlaylist(name, description)
        if (tracks.isNotEmpty()) repo.addTracksToPlaylist(id, tracks)
        messages.show("Created “${name.trim()}”")
    }

    fun updatePlaylist(id: Long, name: String, description: String, artUri: String?) =
        launch { repo.updatePlaylist(id, name, description, artUri) }

    fun deletePlaylist(id: Long) = launch {
        val deleted = repo.deletePlaylist(id) ?: return@launch
        messages.undoable("Deleted “${deleted.playlist.name}”") { launch { repo.restorePlaylist(deleted) } }
    }

    fun addToPlaylist(playlist: PlaylistSummary, tracks: List<Track>) = launch {
        repo.addTracksToPlaylist(playlist.id, tracks)
        messages.show("Added to “${playlist.name}”")
    }

    fun removeFromPlaylist(id: Long, tracks: List<Track>, all: List<Track>) = launch {
        tracks.forEach { repo.removeTrackFromPlaylist(id, it.id) }
        messages.undoable(if (tracks.size == 1) "Removed from playlist" else "${tracks.size} songs removed") {
            launch {
                repo.addTracksToPlaylist(id, tracks)
                repo.reorderPlaylist(id, all.map { it.id })
            }
        }
    }

    fun reorderPlaylist(id: Long, order: List<Track>) = launch { repo.reorderPlaylist(id, order.map { it.id }) }

    fun duplicatePlaylist(id: Long, name: String) = launch {
        repo.duplicatePlaylist(id, name)
        messages.show("Created “$name”")
    }

    fun importPlaylist(raw: String) = launch {
        try {
            repo.importPlaylist(raw)
            messages.show("Playlist imported")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            messages.show("That isn't a playlist MIX DEPT can read. Use M3U8 or JSON text.")
        }
    }

    fun exportPlaylist(name: String, tracks: List<Track>): String = PlaylistCodec.exportM3u8(name, tracks)

    fun smartPlaylist(kind: SmartPlaylist): Flow<List<Track>> = repo.smartPlaylist(kind)

    // --- Backup ---
    val backupBusy = MutableStateFlow(false)

    /** A backup the listener picked and has not confirmed yet. */
    val pendingBackup = MutableStateFlow<LibraryBackup?>(null)

    // On the app's scope: closing the app must not leave half a file behind.
    private fun backupWork(failure: String, work: suspend () -> Unit) {
        if (!backupBusy.compareAndSet(false, true)) return
        app.appScope.launch(Dispatchers.IO) {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messages.show(if (e is BackupException) e.message.orEmpty() else failure)
            } finally {
                backupBusy.value = false
            }
        }
    }

    fun saveBackup(target: Uri) = backupWork("The backup couldn't be saved. Try another folder.") {
        val backup = repo.readBackup().copy(lyrics = app.savedLyrics.export(), settings = store.export())
        // "wt" also shortens a longer file that was there before.
        val out = app.contentResolver.openOutputStream(target, "wt") ?: throw IOException("No access")
        out.bufferedWriter().use { it.write(BackupCodec.encode(backup)) }
        messages.show("Backup saved: ${backupFacts(backup)}")
    }

    fun openBackup(source: Uri) = backupWork("That file couldn't be read.") {
        val raw = app.contentResolver.openInputStream(source)?.bufferedReader()?.use { it.readText() } ?: throw IOException("No access")
        pendingBackup.value = BackupCodec.decode(raw)
    }

    fun restoreBackup(backup: LibraryBackup, withSettings: Boolean) = backupWork("The backup couldn't be restored. Your library is unchanged.") {
        pendingBackup.value = null
        repo.addBackup(backup)
        app.savedLyrics.import(backup.lyrics)
        if (withSettings) store.import(backup.settings)
        messages.show("Library restored")
    }

    // --- Albums and artists ---
    fun toggleAlbum(id: String, title: String, artist: String, thumb: String) =
        launch { repo.toggleSaveAlbum(id, title, artist, thumb, albums.value.any { it.id == id }) }

    fun toggleArtist(id: String, name: String, thumb: String) =
        launch { repo.toggleFollowArtist(id, name, thumb, artists.value.any { it.id == id }) }

    // --- History ---
    fun clearHistory() = launch {
        repo.clearListeningHistory()
        messages.show("Listening history cleared")
    }

    fun deleteSearch(query: String) = launch { repo.deleteSearchQuery(query) }
    fun clearSearches() = launch {
        repo.clearSearchHistory()
        messages.show("Search history cleared")
    }

    private suspend fun loadHistory(): Pair<List<ListeningHistoryEntity>, Map<String, Track>> =
        repo.getAllHistoryOnce() to repo.getAllTracksOnce().associateBy { it.id }

    suspend fun recap(period: RecapPeriod): Recap? = withContext(Dispatchers.Default) {
        val (rows, tracks) = loadHistory()
        RecapBuilder.build(rows, tracks, period)
    }

    // --- Music on this phone ---
    fun localPermission(): String = localRepo.requiredPermission()

    fun scanLocal() = launch {
        val permitted = localRepo.hasPermission()
        local.update { it.copy(permitted = permitted, scanning = permitted) }
        local.value = LocalMusic(permitted, tracks = if (permitted) localRepo.scanLocalTracks() else emptyList())
    }

    // --- Settings, storage, account ---
    fun updateSettings(block: suspend (SettingsDataStore.MutableSettings) -> Unit) = launch { store.update(block) }

    fun refreshCache() = launch {
        cacheBytes.value = withContext(Dispatchers.IO) { MediaCacheProvider.getCacheUsageBytes(app) }
    }

    fun clearCache() = launch {
        withContext(Dispatchers.IO) { MediaCacheProvider.clearCache(app) }
        refreshCache()
        messages.show("Streaming cache cleared")
    }

    fun signIn(cookie: String) {
        repo.saveSessionCookie(cookie)
        RustCore.nativeSetCookie(cookie)
        signedIn.value = true
    }

    fun signOut() {
        repo.clearSessionCookie()
        RustCore.nativeSetCookie("")
        signedIn.value = false
    }

    // --- AI helper ---
    fun saveAi(endpoint: String, model: String, apiKey: String) = launch {
        if (apiKey.isNotBlank()) withContext(Dispatchers.IO) { secure.saveAiApiKey(apiKey.trim()) }
        store.update {
            it.setAiEndpoint(endpoint.trim())
            it.setAiModel(model.trim())
        }
        aiState.update { it.copy(configured = it.configured || apiKey.isNotBlank()) }
    }

    fun clearAiKey() {
        secure.saveAiApiKey("")
        aiState.value = AiState()
    }

    fun askAi(prompt: String) = launch {
        aiState.update { it.copy(loading = true, error = null, results = emptyList()) }
        val s = store.settings.first()
        val recentArtists = repo.recentlyPlayed.first().map { it.track.artist }.distinct()
        ai.suggestTracks(prompt, recentArtists, s.aiEndpoint, secure.getAiApiKey().orEmpty(), s.aiModel)
            .onSuccess { suggestions ->
                val resolved = suggestions.map { AiResolvedSuggestion(it, findTrack(it)) }
                aiState.update { it.copy(loading = false, results = resolved) }
            }
            .onFailure {
                aiState.update { it.copy(loading = false, error = "Your AI service didn't return songs. Check its address, model and key in Settings.") }
            }
    }

    private suspend fun findTrack(s: AiTrackSuggestion): Track? = try {
        RustCore.search("${s.title} ${s.artist}", "songs").firstOrNull()?.tracks?.firstOrNull()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}
