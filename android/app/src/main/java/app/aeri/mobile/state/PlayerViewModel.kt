package app.aeri.mobile.state

import android.app.Application
import android.content.ComponentName
import androidx.annotation.OptIn
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.aeri.mobile.LyricsData
import app.aeri.mobile.PlaybackService
import app.aeri.mobile.RustCore
import app.aeri.mobile.Shelf
import app.aeri.mobile.Track
import app.aeri.mobile.data.SHARED_TRACK_TITLE
import app.aeri.mobile.data.SecureCookieStore
import app.aeri.mobile.data.TrackPreferenceEntity
import app.aeri.mobile.data.isUnnamed
import app.aeri.mobile.domain.OpenAiCompatibleProvider
import app.aeri.mobile.domain.SmartShuffle
import app.aeri.mobile.friendlyError
import app.aeri.mobile.lyrics.Romanizer
import app.aeri.mobile.mixDept
import app.aeri.mobile.playback.PlaybackControls
import app.aeri.mobile.playback.isAutoplay
import app.aeri.mobile.playback.next
import app.aeri.mobile.playback.toMediaItem
import app.aeri.mobile.playback.toTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class QueueEntry(
    val track: Track,
    /** Position in the player's own list, which differs from play order while shuffling. */
    val index: Int,
    val addedByAutoplay: Boolean,
    val key: String
)

data class PlayerState(
    val track: Track? = null,
    val upcoming: List<QueueEntry> = emptyList(),
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF
)

data class Progress(val positionMs: Long = 0L, val durationMs: Long = 0L) {
    val fraction: Float get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

data class LyricsUi(
    val content: Loadable<LyricsData?> = Loadable.Loading,
    val romanized: List<String?>? = null,
    val translated: List<String>? = null,
    val translating: Boolean = false
)

/**
 * The UI's view of the player. The queue is always read from Media3, never stored here, so it
 * cannot disagree with what is actually playing.
 */
@OptIn(UnstableApi::class)
class PlayerViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.mixDept
    private val messages = app.messages
    private var controller: MediaController? = null
    private var onConnected: ((MediaController) -> Unit)? = null

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    /** Kept apart from [state] so a ticking clock only redraws the seek bar and lyrics. */
    val progress: StateFlow<Progress> = flow {
        while (true) {
            emit(readProgress())
            delay(150)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(1_000), Progress())

    val lyrics = MutableStateFlow(LyricsUi())
    val related = MutableStateFlow<Loadable<List<Shelf>>>(Loadable.Loading)
    private var relatedFor: String? = null
    private var relatedJob: Job? = null
    private var lyricsJob: Job? = null

    private val trackIds = state.map { it.track?.id }.distinctUntilChanged()

    @kotlin.OptIn(ExperimentalCoroutinesApi::class)
    val trackPreference: StateFlow<TrackPreferenceEntity?> = trackIds
        .flatMapLatest { id -> if (id == null) flowOf(null) else app.library.observeTrackPreference(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        val token = SessionToken(application, ComponentName(application, PlaybackService::class.java))
        val future = MediaController.Builder(application, token).buildAsync()
        future.addListener({
            val mc = try {
                future.get()
            } catch (_: Exception) {
                messages.show("The player couldn't start. Close MIX DEPT and open it again.")
                return@addListener
            }
            controller = mc
            mc.addListener(listener)
            sync(mc)
            onConnected?.invoke(mc)
            onConnected = null
        }, application.mainExecutor)

        // A shared song has no name to look lyrics up by until its details arrive.
        viewModelScope.launch {
            state.map { it.track?.id to it.track?.isUnnamed }.distinctUntilChanged().collect { loadLyrics() }
        }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            controller?.let(::sync)
        }

        override fun onPlayerError(error: PlaybackException) {
            messages.show(if ("Response code" in error.cause?.message.orEmpty()) "YouTube refused this song. Try again, or play another." else friendlyError(error.cause ?: error), "Retry") {
                controller?.run { prepare(); play() }
            }
        }
    }

    private fun sync(mc: MediaController) {
        _state.value = PlayerState(
            track = mc.currentMediaItem?.toTrack(),
            upcoming = upcomingIndices(mc).mapIndexedNotNull { _, i ->
                val item = mc.getMediaItemAt(i)
                item.toTrack()?.let { it to QueueEntry(it, i, item.isAutoplay, "") }
            }.let { pairs ->
                // The same song can be queued twice, so number repeats to keep list keys unique.
                val seen = HashMap<String, Int>()
                pairs.map { (track, entry) ->
                    val n = seen.merge(track.id, 1, Int::plus)
                    entry.copy(key = "${track.id}#$n")
                }
            },
            isPlaying = mc.isPlaying,
            isBuffering = mc.playbackState == Player.STATE_BUFFERING && mc.playWhenReady,
            shuffle = mc.shuffleModeEnabled,
            repeatMode = mc.repeatMode
        )
    }

    /** Player indices after the current item, in the order they will play. */
    private fun upcomingIndices(mc: Player): List<Int> = orderFrom(mc) { timeline, i ->
        timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, mc.shuffleModeEnabled)
    }

    private fun previousIndices(mc: Player): List<Int> = orderFrom(mc) { timeline, i ->
        timeline.getPreviousWindowIndex(i, Player.REPEAT_MODE_OFF, mc.shuffleModeEnabled)
    }.reversed()

    private fun orderFrom(mc: Player, step: (androidx.media3.common.Timeline, Int) -> Int): List<Int> {
        val timeline = mc.currentTimeline
        if (timeline.isEmpty) return emptyList()
        val out = ArrayList<Int>()
        var i = step(timeline, mc.currentMediaItemIndex)
        while (i != C.INDEX_UNSET && out.size < timeline.windowCount) {
            out += i
            i = step(timeline, i)
        }
        return out
    }

    private fun readProgress(): Progress {
        val mc = controller ?: return Progress()
        val duration = mc.duration.takeIf { it > 0L }
            ?: (state.value.track?.durationSec ?: 0) * 1000L
        return Progress(mc.currentPosition.coerceAtLeast(0L), duration)
    }

    private fun withPlayer(block: (MediaController) -> Unit) {
        // A tap can arrive before the service has connected, for example from a deep link.
        controller?.let(block) ?: run { onConnected = block }
    }

    // --- Starting playback ---
    /** Plays [track] inside [context], or on its own with similar tracks following. */
    fun play(track: Track, context: List<Track> = listOf(track), shuffle: Boolean = false) = withPlayer { mc ->
        val index = context.indexOfFirst { it.id == track.id }
        val queue = if (index < 0) listOf(track) else context
        mc.shuffleModeEnabled = shuffle
        mc.setMediaItems(queue.map { it.toMediaItem() }, index.coerceAtLeast(0), 0L)
        mc.prepare()
        mc.play()
    }

    fun playAll(tracks: List<Track>, shuffle: Boolean = false) {
        if (tracks.isNotEmpty()) play(if (shuffle) tracks.random() else tracks.first(), tracks, shuffle)
    }

    /** Plays a shared link at once. The playback service names an unknown song when it knows more. */
    fun playShared(videoId: String) {
        viewModelScope.launch { play(app.library.findTrack(videoId) ?: Track(videoId, SHARED_TRACK_TITLE, "")) }
    }

    fun startRadio(track: Track?, playlistId: String = "") {
        viewModelScope.launch {
            try {
                val tracks = RustCore.radio(track?.id.orEmpty(), playlistId)
                if (tracks.isEmpty()) messages.show("No radio found for this.") else playAll(tracks)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messages.show(friendlyError(e))
            }
        }
    }

    // --- Transport ---
    fun togglePlay() = withPlayer { Util.handlePlayPauseButtonAction(it) }

    fun seekTo(ms: Long) = withPlayer { it.seekTo(ms) }

    fun next() = withPlayer { it.seekToNextMediaItem() }

    fun previous() = withPlayer {
        if (it.currentPosition > 3_000L || !it.hasPreviousMediaItem()) it.seekTo(0L) else it.seekToPreviousMediaItem()
    }

    fun toggleShuffle() = withPlayer { it.shuffleModeEnabled = !it.shuffleModeEnabled }

    fun cycleRepeat() = withPlayer {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun toggleAbLoop() {
        val track = state.value.track ?: return
        PlaybackControls.abLoop.update { it.next(track.id, readProgress().positionMs) }
    }

    // --- Queue ---
    fun playNext(tracks: List<Track>) = withPlayer { mc ->
        if (mc.mediaItemCount == 0) return@withPlayer playAll(tracks)
        fixPlayOrder(mc)
        mc.addMediaItems(mc.currentMediaItemIndex + 1, tracks.map { it.toMediaItem() })
        messages.show(if (tracks.size == 1) "Playing next" else "${tracks.size} songs play next")
    }

    /** Adds after everything the listener queued, but before tracks autoplay picked. */
    fun addToQueue(tracks: List<Track>) = withPlayer { mc ->
        if (mc.mediaItemCount == 0) return@withPlayer playAll(tracks)
        fixPlayOrder(mc)
        val firstAutoplay = (mc.currentMediaItemIndex + 1 until mc.mediaItemCount)
            .firstOrNull { mc.getMediaItemAt(it).isAutoplay }
        mc.addMediaItems(firstAutoplay ?: mc.mediaItemCount, tracks.map { it.toMediaItem() })
        messages.show(if (tracks.size == 1) "Added to queue" else "${tracks.size} songs added to queue")
    }

    fun playUpcoming(entry: QueueEntry) = withPlayer {
        if (entry.index in 0 until it.mediaItemCount) {
            it.seekToDefaultPosition(entry.index)
            it.prepare()
            it.play()
        }
    }

    fun removeUpcoming(entry: QueueEntry) = withPlayer { mc ->
        if (entry.index !in 0 until mc.mediaItemCount) return@withPlayer
        val before = upcomingItems(mc)
        mc.removeMediaItem(entry.index)
        messages.undoable("Removed from queue") { withPlayer { setUpcoming(it, before) } }
    }

    fun moveUpcoming(from: Int, to: Int) = withPlayer { mc ->
        fixPlayOrder(mc)
        val first = mc.currentMediaItemIndex + 1
        if (first + maxOf(from, to) < mc.mediaItemCount) mc.moveMediaItem(first + from, first + to)
    }

    fun clearUpcoming() = withPlayer { mc ->
        val before = upcomingItems(mc)
        if (before.isEmpty()) return@withPlayer
        setUpcoming(mc, emptyList())
        messages.undoable("Queue cleared") { withPlayer { setUpcoming(it, before) } }
    }

    fun smartShuffle() {
        viewModelScope.launch {
            val plays = app.library.frequentlyPlayed.first().associate { it.track.id to it.playCount }
            val skips = app.library.getSkipCounts(System.currentTimeMillis() - 30L * 24 * 3600 * 1000)
            withPlayer { mc ->
                val before = upcomingItems(mc)
                if (before.size < 2) return@withPlayer messages.show("Add more songs to shuffle them.")
                val order = SmartShuffle.order(before.mapNotNull { it.toTrack() }, state.value.track, plays, skips)
                setUpcoming(mc, order.map { it.toMediaItem() })
                messages.undoable("Smart shuffled: songs you finish come sooner") {
                    withPlayer { setUpcoming(it, before) }
                }
            }
        }
    }

    private fun upcomingItems(mc: Player): List<MediaItem> = upcomingIndices(mc).map { mc.getMediaItemAt(it) }

    private fun setUpcoming(mc: Player, items: List<MediaItem>) {
        fixPlayOrder(mc)
        mc.replaceMediaItems(mc.currentMediaItemIndex + 1, mc.mediaItemCount, items)
    }

    /**
     * Turns the player's hidden shuffle order into the real list order, so "play next" and
     * dragging land exactly where the listener put them. The current track is not interrupted.
     */
    private fun fixPlayOrder(mc: Player) {
        if (!mc.shuffleModeEnabled) return
        val before = previousIndices(mc).map { mc.getMediaItemAt(it) }
        val after = upcomingItems(mc)
        mc.shuffleModeEnabled = false
        mc.replaceMediaItems(mc.currentMediaItemIndex + 1, mc.mediaItemCount, after)
        mc.replaceMediaItems(0, mc.currentMediaItemIndex, before)
    }

    // --- This track's own settings ---
    fun editPreference(edit: (TrackPreferenceEntity) -> TrackPreferenceEntity) {
        val track = state.value.track ?: return
        viewModelScope.launch { app.library.editTrackPreference(track, edit) }
    }

    // --- Lyrics ---
    fun loadLyrics() {
        lyricsJob?.cancel()
        val track = state.value.track
        lyrics.value = LyricsUi()
        if (track == null) return
        if (track.isUnnamed) {
            lyrics.value = LyricsUi(Loadable.Ready(null))
            return
        }
        lyricsJob = viewModelScope.launch {
            showLyrics(
                try {
                    Loadable.Ready(app.lyrics.find(track))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Loadable.Failed(friendlyError(e))
                }
            )
        }
    }

    private suspend fun showLyrics(content: Loadable<LyricsData?>) {
        lyrics.value = LyricsUi(content)
        val lines = content.dataOrNull?.lines ?: return
        if (lines.any { Romanizer.needsRomanizing(it.text) }) {
            val romanized = Romanizer.romanize(lines.map { it.text })
            lyrics.update { it.copy(romanized = romanized.takeIf { r -> r.any { line -> line != null } }) }
        }
    }

    fun searchLyrics(title: String, artist: String) {
        val track = state.value.track ?: return
        lyricsJob?.cancel()
        lyricsJob = viewModelScope.launch {
            lyrics.value = LyricsUi()
            try {
                val found = RustCore.lyrics(track.copy(title = title, artist = artist, album = null, durationSec = null))
                app.lyrics.remember(track, found)
                showLyrics(Loadable.Ready(found))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                messages.show("No lyrics found for that search.")
                loadLyrics()
            }
        }
    }

    fun saveOwnLyrics(raw: String) {
        val track = state.value.track ?: return
        viewModelScope.launch {
            val saved = app.savedLyrics.save(track, raw)
            if (saved == null) return@launch messages.show("That text has no lyrics in it.")
            app.lyrics.remember(track, saved)
            showLyrics(Loadable.Ready(saved))
            messages.show("Lyrics saved for this song")
        }
    }

    fun deleteOwnLyrics() {
        val track = state.value.track ?: return
        viewModelScope.launch {
            app.savedLyrics.delete(track)
            app.lyrics.forget(track)
            loadLyrics()
        }
    }

    fun translateLyrics() {
        val track = state.value.track ?: return
        val lines = lyrics.value.content.dataOrNull?.lines ?: return
        val key = SecureCookieStore(app).getAiApiKey().orEmpty()
        viewModelScope.launch {
            lyrics.update { it.copy(translating = true) }
            val s = app.settings.settings.first()
            val result = OpenAiCompatibleProvider()
                .translateLyrics(lines.map { it.text }, s.lyricsLanguage, s.aiEndpoint, key, s.aiModel)
            if (state.value.track?.id != track.id) return@launch
            result.onFailure { messages.show("Translation failed. Check your AI service in Settings.") }
            lyrics.update { it.copy(translating = false, translated = result.getOrNull() ?: it.translated) }
        }
    }

    fun hideTranslation() = lyrics.update { it.copy(translated = null) }

    // --- Related ---
    fun loadRelated(force: Boolean = false) {
        val track = state.value.track ?: return
        if (relatedFor == track.id && !force) return
        relatedFor = track.id
        relatedJob?.cancel()
        if (track.isLocal) {
            related.value = Loadable.Ready(emptyList())
            return
        }
        related.value = Loadable.Loading
        relatedJob = viewModelScope.launch {
            related.value = try {
                Loadable.Ready(RustCore.related(track.id))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Loadable.Failed(friendlyError(e))
            }
        }
    }

    override fun onCleared() {
        controller?.release()
    }
}
