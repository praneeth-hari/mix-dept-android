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
import app.aeri.mobile.data.LibraryRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class UiState(
    val home: HomeData? = null,
    val selectedChipParams: String = "",
    val isLoadingHome: Boolean = false,
    val searchQuery: String = "",
    val searchFilter: String = "",
    val searchResults: List<Shelf> = emptyList(),
    val isSearching: Boolean = false,
    val browseData: BrowseData? = null,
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
    val lyrics: LyricsData? = null,
    val isLoadingLyrics: Boolean = false,
    val favorites: List<Track> = emptyList(),
    val signedInCookie: String? = null,
    val errorMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = LibraryRepository(application)
    private val _ui = MutableStateFlow(
        UiState(signedInCookie = repository.getSessionCookie())
    )
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private var controller: MediaController? = null

    init {
        _ui.value.signedInCookie?.let { RustCore.nativeSetCookie(it) }
        viewModelScope.launch {
            repository.migrateLegacyFavoritesIfNeeded()
            repository.favorites.collect { favs ->
                _ui.value = _ui.value.copy(favorites = favs)
            }
        }
        connectMediaController()
        loadHome()
        startProgressTicker()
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
            syncFromController(mc)

            mc.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    _ui.value = _ui.value.copy(isPlaying = isPlaying)
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    _ui.value = _ui.value.copy(
                        isBuffering = playbackState == Player.STATE_BUFFERING,
                        durationMs = mc.duration.coerceAtLeast(0L)
                    )
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    val idx = mc.currentMediaItemIndex
                    val queue = _ui.value.queue
                    val track = queue.getOrNull(idx) ?: mediaItem?.toTrack()
                    _ui.value = _ui.value.copy(
                        currentTrack = track,
                        queueIndex = idx,
                        positionMs = 0L,
                        durationMs = mc.duration.coerceAtLeast(0L),
                        lyrics = null
                    )
                    if (track != null) {
                        fetchLyrics(track)
                    }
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
                        errorMessage = "Playback failed: ${error.cause?.message ?: error.message}"
                    )
                }
            })
        }, ctx.mainExecutor)
    }

    private fun syncFromController(mc: MediaController) {
        if (mc.mediaItemCount == 0) return
        val restoredQueue = (0 until mc.mediaItemCount).mapNotNull { i ->
            mc.getMediaItemAt(i).toTrack()
        }
        val idx = mc.currentMediaItemIndex.coerceIn(0, (restoredQueue.size - 1).coerceAtLeast(0))
        val current = restoredQueue.getOrNull(idx)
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

    private fun startProgressTicker() {
        viewModelScope.launch {
            while (true) {
                val mc = controller
                if (mc != null && (mc.isPlaying || mc.playbackState == Player.STATE_BUFFERING)) {
                    _ui.value = _ui.value.copy(
                        positionMs = mc.currentPosition.coerceAtLeast(0L),
                        durationMs = mc.duration.coerceAtLeast(0L)
                    )
                }
                delay(250)
            }
        }
    }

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

    fun search(query: String, filter: String = _ui.value.searchFilter) {
        _ui.value = _ui.value.copy(searchQuery = query, searchFilter = filter)
        if (query.isBlank()) {
            _ui.value = _ui.value.copy(searchResults = emptyList(), isSearching = false)
            return
        }
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isSearching = true, errorMessage = null)
            try {
                val res = RustCore.search(query, filter)
                _ui.value = _ui.value.copy(searchResults = res, isSearching = false)
            } catch (e: Exception) {
                _ui.value = _ui.value.copy(isSearching = false, errorMessage = e.message)
            }
        }
    }

    fun openBrowse(browseId: String) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isLoadingBrowse = true, errorMessage = null)
            try {
                val data = RustCore.browse(browseId)
                _ui.value = _ui.value.copy(browseData = data, isLoadingBrowse = false)
            } catch (e: Exception) {
                _ui.value = _ui.value.copy(isLoadingBrowse = false, errorMessage = e.message)
            }
        }
    }

    fun closeBrowse() {
        _ui.value = _ui.value.copy(browseData = null)
    }

    fun playTrack(track: Track, contextQueue: List<Track>? = null) {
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
            errorMessage = null
        )

        if (mc != null) {
            if (sameQueue && mc.mediaItemCount == queue.size) {
                mc.seekTo(idx, 0L)
                mc.prepare()
                mc.play()
            } else {
                mc.setMediaItems(queue.map { it.toMediaItem() }, idx, 0L)
                mc.prepare()
                mc.play()
            }
        }

        fetchLyrics(track)

        // Populate radio if queue only has 1 item
        if (queue.size == 1) {
            viewModelScope.launch {
                try {
                    val radioTracks = RustCore.radio(track.id).filter { it.id != track.id }
                    if (_ui.value.currentTrack?.id == track.id && radioTracks.isNotEmpty()) {
                        val merged = listOf(track) + radioTracks
                        _ui.value = _ui.value.copy(queue = merged, queueIndex = 0)
                        controller?.addMediaItems(radioTracks.map { it.toMediaItem() })
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun fetchLyrics(track: Track) {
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

    fun isFavorite(trackId: String): Boolean = _ui.value.favorites.any { it.id == trackId }

    fun toggleFavorite(track: Track) {
        viewModelScope.launch {
            repository.toggleFavorite(track)
        }
    }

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
        controller?.release()
        super.onCleared()
    }

    private fun Track.toMediaItem(): MediaItem {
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
            .setUri(PlaybackService.trackUri(id))
            .setMediaMetadata(metadata)
            .build()
    }

    private fun MediaItem.toTrack(): Track? {
        val id = mediaId.ifEmpty { return null }
        val md = mediaMetadata
        return Track(
            id = id,
            title = md.title?.toString() ?: "Unknown",
            artist = md.artist?.toString() ?: "",
            album = md.albumTitle?.toString(),
            thumbUrl = md.artworkUri?.toString() ?: ""
        )
    }
}
