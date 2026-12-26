package app.aeri.mobile

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.aeri.mobile.audio.MediaCacheProvider
import app.aeri.mobile.data.AppSettings
import app.aeri.mobile.data.FollowedArtist
import app.aeri.mobile.data.HistoryEntry
import app.aeri.mobile.data.LibraryRepository
import app.aeri.mobile.data.LocalMusicRepository
import app.aeri.mobile.data.PlaylistCodec
import app.aeri.mobile.data.PlaylistSummary
import app.aeri.mobile.data.SHARED_TRACK_TITLE
import app.aeri.mobile.data.SavedAlbum
import app.aeri.mobile.data.SecureCookieStore
import app.aeri.mobile.data.SettingsDataStore
import app.aeri.mobile.data.TrackFrequency
import app.aeri.mobile.data.isUnnamed
import app.aeri.mobile.data.namedFrom
import app.aeri.mobile.domain.AiTrackSuggestion
import app.aeri.mobile.domain.ListeningStats
import app.aeri.mobile.domain.OpenAiCompatibleProvider
import app.aeri.mobile.domain.PersonalizedMix
import app.aeri.mobile.domain.RecommendationEngine
import app.aeri.mobile.domain.StatsCalculator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class AiResolvedSuggestion(
    val suggestion: AiTrackSuggestion,
    val resolvedTrack: Track?
)

data class UiState(
    val home: HomeData? = null,
    val explore: HomeData? = null,
    val selectedChipParams: String = "",
    val isLoadingHome: Boolean = false,
    val searchQuery: String = "",
    val searchFilter: String = "",
    val searchSuggestions: List<String> = emptyList(),
    val searchHistory: List<String> = emptyList(),
    val searchResults: List<Shelf> = emptyList(),
    val isSearching: Boolean = false,
    val submittedQuery: String = "",
    val searchError: String? = null,
    val isLoadingExplore: Boolean = false,
    val browseData: BrowseData? = null,
    val currentBrowseId: String? = null,
    val isLoadingBrowse: Boolean = false,
    val currentTrack: Track? = null,
    val queue: List<Track> = emptyList(),
    val queueIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val sleepTimerRemainingSec: Int? = null,
    val sleepAtEndOfTrack: Boolean = false,
    val lyrics: LyricsData? = null,
    val translatedLyrics: List<String>? = null,
    val isLoadingLyrics: Boolean = false,
    val favorites: List<Track> = emptyList(),
    val playlists: List<PlaylistSummary> = emptyList(),
    val recentlyPlayed: List<HistoryEntry> = emptyList(),
    val historyTimeline: List<HistoryEntry> = emptyList(),
    val frequentlyPlayed: List<TrackFrequency> = emptyList(),
    val savedAlbums: List<SavedAlbum> = emptyList(),
    val followedArtists: List<FollowedArtist> = emptyList(),
    val localTracks: List<Track> = emptyList(),
    val hasLocalPermission: Boolean = false,
    val stats: ListeningStats = ListeningStats(),
    val personalizedMixes: List<PersonalizedMix> = emptyList(),
    val discoveryBias: Float = 0.5f,
    val settings: AppSettings = AppSettings(),
    val aiKeyConfigured: Boolean = false,
    val isAiLoading: Boolean = false,
    val aiResults: List<AiResolvedSuggestion> = emptyList(),
    val cacheUsageBytes: Long = 0L,
    val signedInCookie: String? = null,
    val errorMessage: String? = null
)

private const val PLAYBACK_FAILED = "Playback failed"

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = LibraryRepository(application)
    private val settingsStore = SettingsDataStore(application)
    private val secureStore = SecureCookieStore(application)
    val localMusicRepo = LocalMusicRepository(application)
    private val aiProvider = OpenAiCompatibleProvider()

    private val _ui = MutableStateFlow(
        UiState(
            signedInCookie = repository.getSessionCookie(),
            aiKeyConfigured = !secureStore.getAiApiKey().isNullOrBlank(),
            hasLocalPermission = localMusicRepo.hasPermission(),
            cacheUsageBytes = MediaCacheProvider.getCacheUsageBytes(application)
        )
    )
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private var controller: MediaController? = null

    /** Set when something was played before the player connected; holds the shuffle choice. */
    private var shuffleOnConnect: Boolean? = null
    private var sleepJob: Job? = null
    private var suggestionJob: Job? = null
    private var searchJob: Job? = null
    private var lastLoggedTrack: Track? = null
    private var lastLoggedPosMs: Long = 0L

    init {
        _ui.value.signedInCookie?.let { RustCore.nativeSetCookie(it) }
        observeFlows()
        connectMediaController()
        loadHome()
        loadExplore()
        if (localMusicRepo.hasPermission()) {
            scanLocalMusic()
        }
        startProgressTicker()
    }

    private fun observeFlows() {
        viewModelScope.launch {
            repository.migrateLegacyFavoritesIfNeeded()
        }
        viewModelScope.launch {
            repository.favorites.collect { favs ->
                _ui.value = _ui.value.copy(favorites = favs)
                recomputeMixes()
            }
        }
        viewModelScope.launch {
            repository.playlists.collect { pls ->
                _ui.value = _ui.value.copy(playlists = pls)
            }
        }
        viewModelScope.launch {
            repository.recentlyPlayed.collect { rec ->
                _ui.value = _ui.value.copy(recentlyPlayed = rec)
                recomputeMixes()
                refreshStats()
            }
        }
        viewModelScope.launch {
            repository.historyTimeline.collect { tl ->
                _ui.value = _ui.value.copy(historyTimeline = tl)
            }
        }
        viewModelScope.launch {
            repository.frequentlyPlayed.collect { freq ->
                _ui.value = _ui.value.copy(frequentlyPlayed = freq)
                recomputeMixes()
            }
        }
        viewModelScope.launch {
            repository.searchHistory.collect { sh ->
                _ui.value = _ui.value.copy(searchHistory = sh)
            }
        }
        viewModelScope.launch {
            repository.savedAlbums.collect { al ->
                _ui.value = _ui.value.copy(savedAlbums = al)
            }
        }
        viewModelScope.launch {
            repository.followedArtists.collect { ar ->
                _ui.value = _ui.value.copy(followedArtists = ar)
            }
        }
        viewModelScope.launch {
            settingsStore.settings.collect { s ->
                _ui.value = _ui.value.copy(settings = s)
            }
        }
    }

    private fun recomputeMixes() {
        val st = _ui.value
        val mixes = RecommendationEngine.buildPersonalizedMixes(
            favorites = st.favorites,
            frequentlyPlayed = st.frequentlyPlayed,
            recentlyPlayed = st.recentlyPlayed.map { it.track },
            discoveryBias = st.discoveryBias
        )
        _ui.value = _ui.value.copy(personalizedMixes = mixes)
    }

    fun refreshStats() {
        viewModelScope.launch {
            val hist = repository.getAllHistoryOnce()
            val tracks = repository.getAllTracksOnce().associateBy { it.id }
            val computed = StatsCalculator.computeStats(hist, tracks)
            _ui.value = _ui.value.copy(stats = computed)
        }
    }

    fun setDiscoveryBias(bias: Float) {
        _ui.value = _ui.value.copy(discoveryBias = bias.coerceIn(0f, 1f))
        recomputeMixes()
    }

    private fun connectMediaController() {
        val ctx = getApplication<Application>()
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val future = MediaController.Builder(ctx, token).buildAsync()
        future.addListener({
            val mc = try {
                future.get()
            } catch (e: Exception) {
                _ui.value = _ui.value.copy(errorMessage = "Audio service connection failed: ${e.message}")
                return@addListener
            }
            controller = mc
            val shuffle = shuffleOnConnect
            if (shuffle == null) syncFromController(mc) else startQueue(mc, shuffle)
            shuffleOnConnect = null

            mc.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    _ui.value = _ui.value.copy(isPlaying = isPlaying)
                    // A retry worked, so the failure message no longer holds.
                    if (isPlaying && _ui.value.errorMessage?.startsWith(PLAYBACK_FAILED) == true) clearError()
                    if (!isPlaying) {
                        flushCurrentPlayTime(mc.currentPosition)
                    }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    _ui.value = _ui.value.copy(
                        isBuffering = playbackState == Player.STATE_BUFFERING,
                        durationMs = mc.duration.coerceAtLeast(0L)
                    )
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    flushCurrentPlayTime(_ui.value.positionMs)

                    if (_ui.value.sleepAtEndOfTrack && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                        mc.pause()
                        _ui.value = _ui.value.copy(sleepAtEndOfTrack = false)
                    }

                    val idx = mc.currentMediaItemIndex
                    val queue = _ui.value.queue
                    val track = queue.getOrNull(idx) ?: mediaItem?.toTrack()
                    _ui.value = _ui.value.copy(
                        currentTrack = track,
                        queueIndex = idx,
                        positionMs = 0L,
                        durationMs = mc.duration.coerceAtLeast(0L),
                        lyrics = null,
                        translatedLyrics = null
                    )
                    lastLoggedTrack = track
                    lastLoggedPosMs = 0L
                    if (track != null) {
                        fetchLyrics(track)
                    }
                    persistQueueSnapshot()
                }

                override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                    _ui.value = _ui.value.copy(shuffleEnabled = shuffleModeEnabled)
                }

                override fun onRepeatModeChanged(repeatMode: Int) {
                    _ui.value = _ui.value.copy(repeatMode = repeatMode)
                }

                override fun onPlayerError(error: PlaybackException) {
                    _ui.value = _ui.value.copy(
                        isBuffering = false,
                        errorMessage = "$PLAYBACK_FAILED: ${error.cause?.message ?: error.message}"
                    )
                }
            })
        }, ctx.mainExecutor)
    }

    private fun flushCurrentPlayTime(currentPosMs: Long) {
        val track = lastLoggedTrack ?: return
        val delta = (currentPosMs - lastLoggedPosMs).coerceAtLeast(0L)
        if (delta >= 5_000L) {
            lastLoggedPosMs = currentPosMs
            viewModelScope.launch {
                repository.recordPlay(track, delta)
            }
        }
    }

    private fun syncFromController(mc: MediaController) {
        if (mc.mediaItemCount == 0) {
            viewModelScope.launch {
                val restored = repository.restoreQueueSnapshot()
                // A shared link may have started playing while the old queue was loading.
                if (restored != null && mc.mediaItemCount == 0) {
                    val (tracks, idx, posMs) = restored
                    _ui.value = _ui.value.copy(
                        queue = tracks,
                        queueIndex = idx,
                        currentTrack = tracks.getOrNull(idx),
                        positionMs = posMs
                    )
                    mc.setMediaItems(tracks.map { it.toMediaItem() }, idx, posMs)
                    mc.prepare()
                    tracks.getOrNull(idx)?.let { fetchLyrics(it) }
                }
            }
            return
        }
        val restoredQueue = (0 until mc.mediaItemCount).mapNotNull { i ->
            mc.getMediaItemAt(i).toTrack()
        }
        val idx = mc.currentMediaItemIndex.coerceIn(0, (restoredQueue.size - 1).coerceAtLeast(0))
        val current = restoredQueue.getOrNull(idx)
        lastLoggedTrack = current
        _ui.value = _ui.value.copy(
            queue = restoredQueue,
            queueIndex = idx,
            currentTrack = current,
            isPlaying = mc.isPlaying,
            isBuffering = mc.playbackState == Player.STATE_BUFFERING,
            positionMs = mc.currentPosition.coerceAtLeast(0L),
            durationMs = mc.duration.coerceAtLeast(0L),
            shuffleEnabled = mc.shuffleModeEnabled,
            repeatMode = mc.repeatMode
        )
        if (current != null && _ui.value.lyrics == null) {
            fetchLyrics(current)
        }
    }

    private fun persistQueueSnapshot() {
        val st = _ui.value
        val tracks = st.queue
        val idx = st.queueIndex
        val pos = st.positionMs
        viewModelScope.launch {
            repository.saveQueueSnapshot(tracks, idx, pos)
        }
    }

    private fun startProgressTicker() {
        viewModelScope.launch {
            var tickCount = 0
            while (true) {
                val mc = controller
                if (mc != null && (mc.isPlaying || mc.playbackState == Player.STATE_BUFFERING)) {
                    val pos = mc.currentPosition.coerceAtLeast(0L)
                    _ui.value = _ui.value.copy(
                        positionMs = pos,
                        durationMs = mc.duration.coerceAtLeast(0L)
                    )
                    if (tickCount % 20 == 0 && mc.isPlaying) {
                        repository.updateCurrentQueuePosition(pos)
                    }
                }
                tickCount += 1
                delay(250)
            }
        }
    }

    // --- Discovery ---
    fun loadHome(params: String = "") {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isLoadingHome = true, selectedChipParams = params, errorMessage = null)
            try {
                val data = RustCore.home(params)
                _ui.value = _ui.value.copy(home = data, isLoadingHome = false)
            } catch (e: Exception) {
                _ui.value = _ui.value.copy(isLoadingHome = false, errorMessage = e.message)
            }
        }
    }

    fun loadExplore() {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isLoadingExplore = true)
            try {
                val data = RustCore.explore()
                _ui.value = _ui.value.copy(explore = data, isLoadingExplore = false)
            } catch (_: Exception) {
                _ui.value = _ui.value.copy(isLoadingExplore = false)
            }
        }
    }

    fun updateSearchInput(query: String) {
        _ui.value = _ui.value.copy(searchQuery = query)
        suggestionJob?.cancel()
        if (query.isBlank()) {
            searchJob?.cancel()
            _ui.value = _ui.value.copy(
                searchSuggestions = emptyList(),
                searchResults = emptyList(),
                submittedQuery = "",
                searchError = null,
                isSearching = false
            )
            return
        }
        suggestionJob = viewModelScope.launch {
            delay(280)
            try {
                val sugs = RustCore.searchSuggestions(query)
                _ui.value = _ui.value.copy(searchSuggestions = sugs)
            } catch (_: Exception) {
            }
        }
    }

    fun search(query: String, filter: String = _ui.value.searchFilter) {
        // Drop any in-flight work so a slow older response cannot replace this one.
        suggestionJob?.cancel()
        searchJob?.cancel()
        _ui.value = _ui.value.copy(
            searchQuery = query,
            searchFilter = filter,
            searchSuggestions = emptyList(),
            searchError = null
        )
        if (query.isBlank()) {
            _ui.value = _ui.value.copy(searchResults = emptyList(), submittedQuery = "", isSearching = false)
            return
        }
        searchJob = viewModelScope.launch {
            _ui.value = _ui.value.copy(isSearching = true, submittedQuery = query, searchResults = emptyList())
            repository.recordSearch(query)
            try {
                val res = RustCore.search(query, filter)
                _ui.value = _ui.value.copy(searchResults = res, isSearching = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.value = _ui.value.copy(isSearching = false, searchError = e.message ?: "Unknown error")
            }
        }
    }

    fun deleteSearchQuery(query: String) {
        viewModelScope.launch { repository.deleteSearchQuery(query) }
    }

    fun clearSearchHistory() {
        viewModelScope.launch { repository.clearSearchHistory() }
    }

    fun openBrowse(browseId: String) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isLoadingBrowse = true, currentBrowseId = browseId, errorMessage = null)
            try {
                val data = RustCore.browse(browseId)
                _ui.value = _ui.value.copy(browseData = data, isLoadingBrowse = false)
            } catch (e: Exception) {
                _ui.value = _ui.value.copy(isLoadingBrowse = false, errorMessage = e.message)
            }
        }
    }

    fun closeBrowse() {
        _ui.value = _ui.value.copy(browseData = null, currentBrowseId = null)
    }

    fun startPlaylistRadio(playlistId: String, seedTrack: Track? = null) {
        val vid = seedTrack?.id ?: ""
        viewModelScope.launch {
            try {
                val tracks = RustCore.radio(vid, playlistId)
                if (tracks.isNotEmpty()) {
                    playTrack(tracks.first(), tracks)
                }
            } catch (e: Exception) {
                _ui.value = _ui.value.copy(errorMessage = "Radio failed: ${e.message}")
            }
        }
    }

    // --- Playback & Queue ---
    fun playTrack(track: Track, contextQueue: List<Track>? = null, shuffle: Boolean = false) {
        flushCurrentPlayTime(_ui.value.positionMs)
        val queue = contextQueue?.takeIf { it.isNotEmpty() } ?: listOf(track)
        val idx = queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        val mc = controller

        val sameQueue = _ui.value.queue.size == queue.size &&
            _ui.value.queue.zip(queue).all { (a, b) -> a.id == b.id }

        _ui.value = _ui.value.copy(
            currentTrack = track,
            queue = queue,
            queueIndex = idx,
            isBuffering = true,
            positionMs = 0L,
            lyrics = null,
            translatedLyrics = null,
            errorMessage = null
        )
        lastLoggedTrack = track
        lastLoggedPosMs = 0L

        if (mc == null) {
            shuffleOnConnect = shuffle
        } else if (sameQueue && mc.mediaItemCount == queue.size) {
            mc.shuffleModeEnabled = shuffle
            mc.seekTo(idx, 0L)
            mc.prepare()
            mc.play()
        } else {
            startQueue(mc, shuffle)
        }

        fetchLyrics(track)
        persistQueueSnapshot()

        if (queue.size == 1 && !track.isLocal) {
            viewModelScope.launch {
                try {
                    val radio = RustCore.radio(track.id)
                    if (_ui.value.currentTrack?.id == track.id && radio.isNotEmpty()) {
                        val named = track.namedFrom(radio)
                        val radioTracks = radio.filter { it.id != track.id }
                        _ui.value = _ui.value.copy(currentTrack = named, queue = listOf(named) + radioTracks, queueIndex = 0)
                        if (named != track) {
                            lastLoggedTrack = named
                            controller?.takeIf { it.currentMediaItem?.mediaId == named.id }
                                ?.let { it.replaceMediaItem(it.currentMediaItemIndex, named.toMediaItem()) }
                            fetchLyrics(named)
                        }
                        controller?.addMediaItems(radioTracks.map { it.toMediaItem() })
                        persistQueueSnapshot()
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun startQueue(mc: MediaController, shuffle: Boolean) {
        mc.shuffleModeEnabled = shuffle
        mc.setMediaItems(_ui.value.queue.map { it.toMediaItem() }, _ui.value.queueIndex, 0L)
        mc.prepare()
        mc.play()
    }

    /** Plays a shared link, using the song's saved details when the library has them. */
    fun playShared(videoId: String) {
        viewModelScope.launch {
            playTrack(repository.findTrack(videoId) ?: Track(id = videoId, title = SHARED_TRACK_TITLE, artist = ""))
        }
    }

    fun playNext(track: Track) {
        val mc = controller
        val cur = _ui.value.queue.toMutableList()
        if (cur.isEmpty()) {
            playTrack(track)
            return
        }
        val insertIdx = (_ui.value.queueIndex + 1).coerceIn(0, cur.size)
        cur.add(insertIdx, track)
        _ui.value = _ui.value.copy(queue = cur)
        mc?.addMediaItem(insertIdx, track.toMediaItem())
        persistQueueSnapshot()
    }

    fun addToQueue(track: Track) {
        val mc = controller
        val cur = _ui.value.queue.toMutableList()
        if (cur.isEmpty()) {
            playTrack(track)
            return
        }
        cur.add(track)
        _ui.value = _ui.value.copy(queue = cur)
        mc?.addMediaItem(track.toMediaItem())
        persistQueueSnapshot()
    }

    fun addAllToQueue(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val mc = controller
        val cur = _ui.value.queue.toMutableList()
        if (cur.isEmpty()) {
            playTrack(tracks.first(), tracks)
            return
        }
        cur.addAll(tracks)
        _ui.value = _ui.value.copy(queue = cur)
        mc?.addMediaItems(tracks.map { it.toMediaItem() })
        persistQueueSnapshot()
    }

    fun removeFromQueue(index: Int) {
        val cur = _ui.value.queue.toMutableList()
        if (index !in cur.indices || index == _ui.value.queueIndex) return
        cur.removeAt(index)
        val newIdx = if (index < _ui.value.queueIndex) _ui.value.queueIndex - 1 else _ui.value.queueIndex
        _ui.value = _ui.value.copy(queue = cur, queueIndex = newIdx)
        controller?.removeMediaItem(index)
        persistQueueSnapshot()
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val cur = _ui.value.queue.toMutableList()
        if (fromIndex !in cur.indices || toIndex !in cur.indices || fromIndex == toIndex) return
        val item = cur.removeAt(fromIndex)
        cur.add(toIndex, item)
        val curIdx = _ui.value.queueIndex
        val newIdx = when {
            curIdx == fromIndex -> toIndex
            fromIndex < curIdx && toIndex >= curIdx -> curIdx - 1
            fromIndex > curIdx && toIndex <= curIdx -> curIdx + 1
            else -> curIdx
        }
        _ui.value = _ui.value.copy(queue = cur, queueIndex = newIdx)
        controller?.moveMediaItem(fromIndex, toIndex)
        persistQueueSnapshot()
    }

    fun clearQueue() {
        val cur = _ui.value.currentTrack ?: return
        _ui.value = _ui.value.copy(queue = listOf(cur), queueIndex = 0)
        val mc = controller
        if (mc != null && mc.mediaItemCount > 1) {
            val idx = mc.currentMediaItemIndex
            for (i in mc.mediaItemCount - 1 downTo 0) {
                if (i != idx) mc.removeMediaItem(i)
            }
        }
        persistQueueSnapshot()
    }

    private fun fetchLyrics(track: Track) {
        if (track.isUnnamed) return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isLoadingLyrics = true)
            try {
                val lyr = RustCore.lyrics(track)
                if (_ui.value.currentTrack?.id == track.id) {
                    _ui.value = _ui.value.copy(lyrics = lyr, isLoadingLyrics = false)
                }
            } catch (_: Exception) {
                _ui.value = _ui.value.copy(isLoadingLyrics = false)
            }
        }
    }

    fun manualSearchLyrics(title: String, artist: String) {
        val cur = _ui.value.currentTrack ?: return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isLoadingLyrics = true, translatedLyrics = null)
            try {
                val lyr = RustCore.lyrics(cur.copy(title = title, artist = artist, album = null))
                _ui.value = _ui.value.copy(lyrics = lyr, isLoadingLyrics = false)
            } catch (e: Exception) {
                _ui.value = _ui.value.copy(isLoadingLyrics = false, errorMessage = "Lyrics not found: ${e.message}")
            }
        }
    }

    fun translateCurrentLyrics(targetLanguage: String = "English") {
        val lyr = _ui.value.lyrics ?: return
        val key = secureStore.getAiApiKey().orEmpty()
        if (key.isBlank()) {
            _ui.value = _ui.value.copy(errorMessage = "Configure an AI API key in Settings to translate lyrics")
            return
        }
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isAiLoading = true)
            val s = _ui.value.settings
            aiProvider.translateLyrics(
                lines = lyr.lines.map { it.text },
                targetLanguage = targetLanguage,
                endpoint = s.aiEndpoint,
                apiKey = key,
                model = s.aiModel
            ).onSuccess { translated ->
                _ui.value = _ui.value.copy(translatedLyrics = translated, isAiLoading = false)
            }.onFailure { err ->
                _ui.value = _ui.value.copy(isAiLoading = false, errorMessage = err.message)
            }
        }
    }

    fun togglePlayPause() {
        val mc = controller ?: return
        if (mc.isPlaying) mc.pause() else mc.play()
    }

    fun seekTo(ms: Long) {
        controller?.seekTo(ms)
        _ui.value = _ui.value.copy(positionMs = ms)
    }

    fun skipNext() {
        val mc = controller ?: return
        if (mc.hasNextMediaItem()) {
            mc.seekToNextMediaItem()
        }
    }

    fun skipPrevious() {
        val mc = controller ?: return
        if (mc.currentPosition > 3000L) {
            seekTo(0L)
        } else if (mc.hasPreviousMediaItem()) {
            mc.seekToPreviousMediaItem()
        } else {
            seekTo(0L)
        }
    }

    fun toggleShuffle() {
        val mc = controller ?: return
        mc.shuffleModeEnabled = !mc.shuffleModeEnabled
    }

    fun cycleRepeat() {
        val mc = controller ?: return
        mc.repeatMode = when (mc.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    // --- Sleep Timer ---
    fun startSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        _ui.value = _ui.value.copy(sleepAtEndOfTrack = false, sleepTimerRemainingSec = minutes * 60)
        sleepJob = viewModelScope.launch {
            var rem = minutes * 60
            while (rem > 0) {
                delay(1000)
                rem -= 1
                _ui.value = _ui.value.copy(sleepTimerRemainingSec = rem)
            }
            controller?.pause()
            _ui.value = _ui.value.copy(sleepTimerRemainingSec = null)
        }
    }

    fun toggleEndOfTrackSleepTimer() {
        sleepJob?.cancel()
        _ui.value = _ui.value.copy(
            sleepTimerRemainingSec = null,
            sleepAtEndOfTrack = !_ui.value.sleepAtEndOfTrack
        )
    }

    fun cancelSleepTimer() {
        sleepJob?.cancel()
        _ui.value = _ui.value.copy(sleepTimerRemainingSec = null, sleepAtEndOfTrack = false)
    }

    // --- Library & Playlists ---
    fun isFavorite(trackId: String): Boolean = _ui.value.favorites.any { it.id == trackId }

    fun toggleFavorite(track: Track) {
        viewModelScope.launch { repository.toggleFavorite(track) }
    }

    fun bulkRemoveFavorites(trackIds: List<String>) {
        viewModelScope.launch { repository.bulkRemoveFavorites(trackIds) }
    }

    fun observePlaylist(id: Long) = repository.observePlaylist(id)
    fun observePlaylistTracks(id: Long): Flow<List<Track>> = repository.observePlaylistTracks(id)

    fun createPlaylist(name: String, description: String = "", initialTracks: List<Track> = emptyList()) {
        viewModelScope.launch {
            val id = repository.createPlaylist(name, description)
            if (initialTracks.isNotEmpty()) {
                repository.addTracksToPlaylist(id, initialTracks)
            }
        }
    }

    fun updatePlaylist(id: Long, name: String, description: String, customArtUri: String?) {
        viewModelScope.launch { repository.updatePlaylist(id, name, description, customArtUri) }
    }

    fun deletePlaylist(id: Long) {
        viewModelScope.launch { repository.deletePlaylist(id) }
    }

    fun addTrackToPlaylist(playlistId: Long, track: Track) {
        viewModelScope.launch { repository.addTrackToPlaylist(playlistId, track) }
    }

    fun removeTrackFromPlaylist(playlistId: Long, trackId: String) {
        viewModelScope.launch { repository.removeTrackFromPlaylist(playlistId, trackId) }
    }

    fun movePlaylistTrack(playlistId: Long, tracks: List<Track>, fromIndex: Int, toIndex: Int) {
        if (fromIndex !in tracks.indices || toIndex !in tracks.indices) return
        val mutable = tracks.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        viewModelScope.launch {
            repository.reorderPlaylist(playlistId, mutable.map { it.id })
        }
    }

    fun duplicatePlaylist(playlistId: Long, newName: String) {
        viewModelScope.launch { repository.duplicatePlaylist(playlistId, newName) }
    }

    fun importPlaylist(raw: String) {
        viewModelScope.launch {
            try {
                repository.importPlaylist(raw)
            } catch (e: Exception) {
                _ui.value = _ui.value.copy(errorMessage = "Import failed: ${e.message}")
            }
        }
    }

    fun exportPlaylistM3u8(name: String, tracks: List<Track>): String =
        PlaylistCodec.exportM3u8(name, tracks)

    fun toggleSaveAlbum(id: String, title: String, artist: String, thumbUrl: String) {
        val saved = _ui.value.savedAlbums.any { it.id == id }
        viewModelScope.launch { repository.toggleSaveAlbum(id, title, artist, thumbUrl, saved) }
    }

    fun toggleFollowArtist(id: String, name: String, thumbUrl: String) {
        val followed = _ui.value.followedArtists.any { it.id == id }
        viewModelScope.launch { repository.toggleFollowArtist(id, name, thumbUrl, followed) }
    }

    fun clearListeningHistory() {
        viewModelScope.launch { repository.clearListeningHistory() }
    }

    // --- Local Music ---
    fun scanLocalMusic() {
        viewModelScope.launch {
            val perm = localMusicRepo.hasPermission()
            val tracks = if (perm) localMusicRepo.scanLocalTracks() else emptyList()
            _ui.value = _ui.value.copy(hasLocalPermission = perm, localTracks = tracks)
        }
    }

    // --- AI Assistant ---
    fun saveAiConfig(endpoint: String, model: String, apiKey: String) {
        if (apiKey.isNotBlank()) {
            secureStore.saveAiApiKey(apiKey)
        }
        viewModelScope.launch {
            settingsStore.update {
                it.setAiEndpoint(endpoint)
                it.setAiModel(model)
            }
            _ui.value = _ui.value.copy(aiKeyConfigured = !secureStore.getAiApiKey().isNullOrBlank())
        }
    }

    fun clearAiKey() {
        secureStore.saveAiApiKey("")
        _ui.value = _ui.value.copy(aiKeyConfigured = false, aiResults = emptyList())
    }

    fun askAiAssistant(prompt: String) {
        val key = secureStore.getAiApiKey().orEmpty()
        if (key.isBlank()) {
            _ui.value = _ui.value.copy(errorMessage = "Configure an AI API key in Settings first")
            return
        }
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isAiLoading = true, errorMessage = null)
            val recentArtists = _ui.value.recentlyPlayed.map { it.track.artist }.distinct()
            val s = _ui.value.settings
            aiProvider.suggestTracks(prompt, recentArtists, s.aiEndpoint, key, s.aiModel)
                .onSuccess { suggestions ->
                    val resolved = suggestions.map { sug ->
                        val track = try {
                            RustCore.search("${sug.title} ${sug.artist}", "songs")
                                .firstOrNull()?.tracks?.firstOrNull()
                        } catch (_: Exception) {
                            null
                        }
                        AiResolvedSuggestion(sug, track)
                    }
                    _ui.value = _ui.value.copy(aiResults = resolved, isAiLoading = false)
                }
                .onFailure { err ->
                    _ui.value = _ui.value.copy(isAiLoading = false, errorMessage = "AI error: ${err.message}")
                }
        }
    }

    // --- Settings & Cache ---
    fun updateSettings(block: suspend (SettingsDataStore.MutableSettings) -> Unit) {
        viewModelScope.launch { settingsStore.update(block) }
    }

    fun clearMediaCache() {
        MediaCacheProvider.clearCache(getApplication())
        _ui.value = _ui.value.copy(cacheUsageBytes = 0L)
    }

    fun refreshCacheUsage() {
        _ui.value = _ui.value.copy(
            cacheUsageBytes = MediaCacheProvider.getCacheUsageBytes(getApplication())
        )
    }

    // --- Account ---
    fun saveCookie(cookie: String) {
        repository.saveSessionCookie(cookie)
        RustCore.nativeSetCookie(cookie)
        _ui.value = _ui.value.copy(signedInCookie = cookie)
        loadHome(_ui.value.selectedChipParams)
    }

    fun signOut() {
        repository.clearSessionCookie()
        RustCore.nativeSetCookie("")
        _ui.value = _ui.value.copy(signedInCookie = null)
        loadHome("")
    }

    fun clearError() {
        _ui.value = _ui.value.copy(errorMessage = null)
    }

    override fun onCleared() {
        flushCurrentPlayTime(_ui.value.positionMs)
        sleepJob?.cancel()
        suggestionJob?.cancel()
        controller?.release()
        super.onCleared()
    }

    private fun Track.toMediaItem(): MediaItem {
        val uri = if (isLocal && !localUri.isNullOrBlank()) Uri.parse(localUri) else PlaybackService.trackUri(id)
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .apply {
                if (thumbUrl.isNotEmpty()) {
                    setArtworkUri(Uri.parse(thumbUrl))
                }
            }
            .build()

        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(uri)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun MediaItem.toTrack(): Track? {
        val id = mediaId.ifEmpty { return null }
        val md = mediaMetadata
        val uri = localConfiguration?.uri
        val isLocal = uri != null && uri.scheme == "content"
        return Track(
            id = id,
            title = md.title?.toString() ?: "Unknown",
            artist = md.artist?.toString() ?: "",
            album = md.albumTitle?.toString(),
            thumbUrl = md.artworkUri?.toString() ?: "",
            isLocal = isLocal,
            localUri = if (isLocal) uri.toString() else null
        )
    }
}
