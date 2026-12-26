package app.aeri.mobile

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import app.aeri.mobile.audio.MediaCacheProvider
import app.aeri.mobile.audio.SoundMapper
import app.aeri.mobile.audio.SoundProcessor
import app.aeri.mobile.data.AppSettings
import app.aeri.mobile.data.LibraryRepository
import app.aeri.mobile.data.TrackPreferenceEntity
import app.aeri.mobile.data.isUnnamed
import app.aeri.mobile.data.namedFrom
import app.aeri.mobile.domain.FinishedPlay
import app.aeri.mobile.domain.PlayTracker
import app.aeri.mobile.playback.MusicVideoSourceFactory
import app.aeri.mobile.playback.PlaybackControls
import app.aeri.mobile.playback.PlaybackRules
import app.aeri.mobile.playback.localUri
import app.aeri.mobile.playback.playableUri
import app.aeri.mobile.playback.streamId
import app.aeri.mobile.playback.toMediaItem
import app.aeri.mobile.playback.toTrack
import app.aeri.mobile.playback.videoId
import app.aeri.mobile.playback.withTrack
import app.aeri.mobile.system.AeriWidgetProvider
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.IOException
import app.aeri.mobile.playback.StreamDns
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    private var mediaLibrarySession: MediaLibrarySession? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var retryJob: Job? = null
    private var preloadJob: Job? = null
    private var retryAttempt = 0
    private val refusals = RefusalCounter()
    private val sound = SoundProcessor()
    private val libraryRepository: LibraryRepository get() = application.mixDept.library
    private val playTracker = PlayTracker(SystemClock::elapsedRealtime, System::currentTimeMillis)
    private var trackPreference: TrackPreferenceEntity? = null
    private var preferenceJob: Job? = null
    private var tickJob: Job? = null
    private var saveQueueJob: Job? = null
    private var extendJob: Job? = null
    private var audibleTrackId: String? = null
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile private var currentSettings = AppSettings()
    @Volatile private var currentNetwork = NetworkState(hasInternet = true, isWifi = false)

    companion object {
        const val SCHEME = "aeri"
        const val HOST = "track"
        private const val VIDEO_HOST = "video"
        const val ACTION_TOGGLE = "app.aeri.mobile.ACTION_TOGGLE"
        const val ACTION_NEXT = "app.aeri.mobile.ACTION_NEXT"
        const val ACTION_PREV = "app.aeri.mobile.ACTION_PREV"

        private const val ROOT_ID = "aeri_root"
        private const val NODE_FAVORITES = "aeri_favorites"
        private const val NODE_RECENT = "aeri_recent"

        fun trackUri(videoId: String): Uri = Uri.parse("$SCHEME://$HOST/$videoId")
        fun videoUri(videoId: String): Uri = Uri.parse("$SCHEME://$VIDEO_HOST/$videoId")
    }

    override fun onCreate() {
        super.onCreate()
        registerNetworkObserver()

        val streamDns = StreamDns()
        val streamHttp = OkHttpClient.Builder()
            .dns(streamDns)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
        val httpDataSourceFactory = OkHttpDataSource.Factory(streamHttp)
            .setUserAgent("Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15")

        val resolvingFactory = ResolvingDataSource.Factory(httpDataSourceFactory) { dataSpec: DataSpec ->
            val uri = dataSpec.uri
            if (uri.scheme == SCHEME && (uri.host == HOST || uri.host == VIDEO_HOST)) {
                if (!NetworkPolicy.isRemoteStreamingAllowed(currentSettings.wifiOnlyStreaming, currentNetwork)) {
                    throw WifiOnlyBlockedException(
                        if (currentSettings.wifiOnlyStreaming && !currentNetwork.isWifi) {
                            "Wi-Fi-only streaming is enabled"
                        } else {
                            "No internet connection"
                        }
                    )
                }
                val videoId = uri.lastPathSegment
                    ?: throw IOException("Missing videoId in URI: $uri")
                val quality = when (currentSettings.audioQuality) {
                    app.aeri.mobile.data.AudioQuality.LOW_DATA -> "low"
                    app.aeri.mobile.data.AudioQuality.STANDARD -> "standard"
                    else -> "auto"
                }
                val stream = try {
                    if (uri.host == VIDEO_HOST) RustCore.videoStreamBlocking(videoId)
                    else RustCore.streamUrlBlocking(videoId, quality)
                } catch (e: Exception) {
                    throw IOException("Failed to resolve stream for $videoId: ${e.message}", e)
                }
                val headers = HashMap(dataSpec.httpRequestHeaders)
                if (stream.userAgent.isNotEmpty()) {
                    headers["User-Agent"] = stream.userAgent
                }
                val streamUri = Uri.parse(stream.url)
                streamDns.expect(streamUri.host, streamUri.getQueryParameter("ip"))
                dataSpec.buildUpon()
                    .setUri(streamUri)
                    .setHttpRequestHeaders(headers)
                    .build()
            } else {
                dataSpec
            }
        }

        val cache = MediaCacheProvider.getCache(this)
        val cacheFactory = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(resolvingFactory)
            // Each quality is a different file, so bytes of one must never continue another.
            .setCacheKeyFactory { spec ->
                val quality = currentSettings.audioQuality
                spec.uri.toString() + if (quality == app.aeri.mobile.data.AudioQuality.LOW_DATA || quality == app.aeri.mobile.data.AudioQuality.STANDARD) "#${quality.name}" else ""
            }
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

        val hybridDataSourceFactory = DefaultDataSource.Factory(this, cacheFactory)

        val loadErrorPolicy = object : DefaultLoadErrorHandlingPolicy() {
            override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
                if (PlaybackPolicy.mayRepeatRequest(findHttpError(info.exception)?.responseCode)) super.getRetryDelayMsFor(info)
                else C.TIME_UNSET
        }

        // The sound chain needs decoded PCM, so audio offload stays off.
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(sound)).build()
        }

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(
                MusicVideoSourceFactory(
                    DefaultMediaSourceFactory(hybridDataSourceFactory).setLoadErrorHandlingPolicy(loadErrorPolicy),
                    // Pictures would push every song out of the cache, so they are not kept.
                    DefaultMediaSourceFactory(resolvingFactory).setLoadErrorHandlingPolicy(loadErrorPolicy)
                )
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        // Only a visible player screen asks for the picture, so nothing is loaded for it in the background.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build()

        serviceScope.launch {
            application.mixDept.settings.settings.collect { s ->
                currentSettings = s
                RustCore.preferredQuality = when (s.audioQuality) {
                    app.aeri.mobile.data.AudioQuality.LOW_DATA -> "low"
                    app.aeri.mobile.data.AudioQuality.STANDARD -> "standard"
                    else -> "auto"
                }
                player.skipSilenceEnabled = s.skipSilence
                if (s.fadeSeconds == 0 && PlaybackControls.sleepDeadline.value == null) player.volume = 1f
                applySound(player)
            }
        }
        serviceScope.launch {
            PlaybackControls.sleepAtTrackEnd.collect { player.pauseAtEndOfMediaItems = it }
        }
        restoreQueue(player)

        player.addListener(object : Player.Listener {
            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                    scheduleQueueSave(player)
                    extendQueueIfNeeded(player)
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                    PlaybackControls.sleepAtTrackEnd.value = false
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying && playTracker.isIdle) playTracker.moveTo(player.currentMediaItem?.toTrack(), false)
                playTracker.setDuration(player.duration)
                playTracker.setPlaying(isPlaying)
                if (isPlaying) {
                    startTicking(player)
                    extendQueueIfNeeded(player)
                } else {
                    tickJob?.cancel()
                    saveProgress(player)
                }
                val md = player.currentMediaItem?.mediaMetadata
                AeriWidgetProvider.pushState(
                    this@PlaybackService,
                    md?.title?.toString(),
                    md?.artist?.toString(),
                    isPlaying
                )
            }

            // A shared song gets its real name while it is already loaded.
            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                val md = player.currentMediaItem?.mediaMetadata
                AeriWidgetProvider.pushState(
                    this@PlaybackService,
                    md?.title?.toString(),
                    md?.artist?.toString(),
                    player.isPlaying
                )
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // Switching a stream to HLS replaces the item but not the song.
                val sameSong = reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED &&
                    mediaItem?.mediaId == audibleTrackId
                if (sameSong) return
                retryJob?.cancel()
                retryAttempt = 0
                audibleTrackId = mediaItem?.mediaId
                val byHand = reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED
                record(playTracker.moveTo(mediaItem?.toTrack(), byHand))
                if (PlaybackControls.abLoop.value?.trackId != mediaItem?.mediaId) PlaybackControls.abLoop.value = null
                followTrackPreference(player, mediaItem?.toTrack())
                scheduleQueueSave(player)
                extendQueueIfNeeded(player)

                val md = mediaItem?.mediaMetadata
                AeriWidgetProvider.pushState(
                    this@PlaybackService,
                    md?.title?.toString(),
                    md?.artist?.toString(),
                    player.isPlaying
                )

                // Preload next online track URL in background for gapless transitions
                preloadJob?.cancel()
                val nextIdx = player.nextMediaItemIndex
                if (nextIdx != C.INDEX_UNSET && nextIdx in 0 until player.mediaItemCount) {
                    val nextItem = player.getMediaItemAt(nextIdx)
                    val nextUri = nextItem.localConfiguration?.uri
                    if (nextUri?.scheme == SCHEME) {
                        val nextId = nextItem.mediaId
                        if (nextId.isNotEmpty()) {
                            preloadJob = serviceScope.launch(Dispatchers.IO) {
                                runCatching { RustCore.streamUrlBlocking(nextId) }
                            }
                        }
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    retryAttempt = 0
                    playTracker.setDuration(player.duration)
                    // The stream's loudness is only known once it has been opened.
                    applySound(player)
                } else if (playbackState == Player.STATE_ENDED) {
                    record(playTracker.moveTo(null, false))
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val currentItem = player.currentMediaItem ?: return
                val videoId = currentItem.streamId
                val cached = if (videoId.isNotEmpty()) RustCore.getCachedStream(videoId) else null
                val alreadyHls = currentItem.localConfiguration?.mimeType == MimeTypes.APPLICATION_M3U8
                val httpError = findHttpError(error)
                val httpStatus = httpError?.responseCode
                val refused = httpStatus == 403
                val isNetworkIo = hasCause<HttpDataSource.HttpDataSourceException>(error) ||
                    hasCause<IOException>(error)

                val attempt = if (refused) refusals.next(videoId, player.currentPosition) else retryAttempt

                val action = PlaybackPolicy.classifyPlaybackError(
                    isHlsCached = cached?.isHls == true && currentItem.videoId == null,
                    alreadyHls = alreadyHls,
                    httpStatusCode = httpStatus,
                    isNetworkIo = isNetworkIo,
                    attempt = attempt,
                    isWifiOnlyBlocked = hasCause<WifiOnlyBlockedException>(error)
                )

                if (refused) RustCore.onStreamRefused(httpError?.dataSpec?.uri?.toString(), videoId)

                when (action) {
                    PlaybackFailureAction.SWITCH_TO_HLS -> {
                        val idx = player.currentMediaItemIndex
                        val pos = player.currentPosition.coerceAtLeast(0L)
                        val hlsItem = currentItem.buildUpon()
                            .setMimeType(MimeTypes.APPLICATION_M3U8)
                            .build()
                        player.replaceMediaItem(idx, hlsItem)
                        player.seekTo(idx, pos)
                        player.prepare()
                        player.play()
                    }
                    PlaybackFailureAction.RETRY_WITH_INVALIDATION -> {
                        if (videoId.isNotEmpty()) RustCore.invalidateStreamCache(videoId)
                        scheduleRetry(player, attempt, resume = !refused)
                    }
                    PlaybackFailureAction.RETRY_TRANSIENT -> {
                        scheduleRetry(player)
                    }
                    PlaybackFailureAction.FATAL -> {
                        if (refused) refusals.reset()
                        if (videoId.isNotEmpty()) RustCore.invalidateStreamCache(videoId)
                        if (currentItem.videoId != null) backToSong(player, currentItem)
                    }
                }
            }
        })

        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        mediaLibrarySession = MediaLibrarySession.Builder(this, player, AeriLibraryCallback())
            .setSessionActivity(sessionActivityPendingIntent)
            .build()
    }

    /** A broken video must not stop the music. */
    private fun backToSong(player: Player, item: MediaItem) {
        val track = item.toTrack() ?: return
        val position = player.currentPosition.coerceAtLeast(0L)
        val index = player.currentMediaItemIndex
        player.replaceMediaItem(index, item.withTrack(track, videoId = null))
        player.seekTo(index, position)
        player.prepare()
        application.mixDept.messages.show("The video stopped working, so the song plays without it.")
    }

    // --- Sound ---
    private fun applySound(player: Player) {
        val loudness = player.currentMediaItem?.streamId?.let { RustCore.getCachedStream(it)?.loudnessDb }
        val next = SoundMapper.toConfig(currentSettings, trackPreference, loudness)
        if (sound.config != next) sound.config = next
        val speed = trackPreference?.speed ?: currentSettings.playbackSpeed
        if (player.playbackParameters.speed != speed) player.setPlaybackSpeed(speed)
    }

    /** Applies this track's own settings, now and whenever they change while it plays. */
    private fun followTrackPreference(player: Player, track: Track?) {
        preferenceJob?.cancel()
        trackPreference = null
        applySound(player)
        if (track == null) return
        preferenceJob = serviceScope.launch {
            var first = true
            libraryRepository.observeTrackPreference(track.id).collect { preference ->
                trackPreference = preference
                applySound(player)
                if (first && currentSettings.resumeLongTracks && player.currentPosition < 3_000L) {
                    PlaybackRules.resumePosition(preference?.resumePositionMs, (track.durationSec ?: 0) * 1000L)
                        ?.let(player::seekTo)
                }
                first = false
            }
        }
    }

    // --- Things that depend on the playback position ---
    private fun startTicking(player: Player) {
        tickJob?.cancel()
        if (PlaybackControls.sleepDeadline.value?.let { it <= SystemClock.elapsedRealtime() } == true) {
            PlaybackControls.cancelSleep()
        }
        tickJob = serviceScope.launch {
            var ticks = 0
            while (true) {
                val position = player.currentPosition
                PlaybackControls.abLoop.value?.let { if (it.shouldJumpBack(position)) player.seekTo(it.startMs) }
                val fade = PlaybackRules.fadeVolume(position, player.duration, currentSettings.fadeSeconds * 1000L)
                val sleepLeft = PlaybackControls.sleepDeadline.value?.minus(SystemClock.elapsedRealtime())
                player.volume = fade * (sleepLeft?.let(PlaybackRules::sleepVolume) ?: 1f)
                if (sleepLeft != null && sleepLeft <= 0L) {
                    PlaybackControls.cancelSleep()
                    player.pause()
                    player.volume = 1f
                }
                if (++ticks % 25 == 0) saveProgress(player)
                delay(200)
            }
        }
    }

    private fun saveProgress(player: Player) {
        val position = player.currentPosition.coerceAtLeast(0L)
        val duration = player.duration
        val track = player.currentMediaItem?.toTrack() ?: return
        application.mixDept.appScope.launch {
            libraryRepository.updateCurrentQueuePosition(position)
            if (duration >= PlaybackRules.LONG_TRACK_MS) {
                libraryRepository.editTrackPreference(track) { it.copy(resumePositionMs = position) }
            }
        }
    }

    private fun record(play: FinishedPlay?) {
        if (play == null || currentSettings.historyPaused) return
        application.mixDept.appScope.launch { libraryRepository.recordPlay(play) }
    }

    // --- Queue ---
    private fun restoreQueue(player: Player) {
        serviceScope.launch {
            val (tracks, index, position) = libraryRepository.restoreQueueSnapshot() ?: return@launch
            // Something may have started playing while the saved queue was loading.
            if (player.mediaItemCount == 0) player.setMediaItems(tracks.map { it.toMediaItem() }, index, position)
        }
    }

    private fun scheduleQueueSave(player: Player) {
        saveQueueJob?.cancel()
        saveQueueJob = serviceScope.launch {
            delay(600)
            val tracks = (0 until player.mediaItemCount).mapNotNull { player.getMediaItemAt(it).toTrack() }
            if (tracks.isNotEmpty()) {
                libraryRepository.saveQueueSnapshot(tracks, player.currentMediaItemIndex, player.currentPosition)
            }
        }
    }

    /** Adds similar tracks when the queue is about to run out, and names a shared song that has no name yet. */
    private fun extendQueueIfNeeded(player: Player) {
        val seed = player.currentMediaItem?.toTrack() ?: return
        if (!player.playWhenReady || extendJob?.isActive == true) return
        val runsOut = PlaybackRules.shouldExtendQueue(
            enabled = currentSettings.autoplay,
            isLocal = seed.isLocal,
            repeatMode = player.repeatMode,
            shuffled = player.shuffleModeEnabled,
            hasNext = player.hasNextMediaItem(),
            index = player.currentMediaItemIndex,
            count = player.mediaItemCount
        )
        if (!runsOut && !seed.isUnnamed) return
        extendJob = serviceScope.launch {
            val similar = try {
                RustCore.radio(seed.id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return@launch
            }
            // The listener may have started something else in the meantime.
            val item = player.currentMediaItem?.takeIf { it.mediaId == seed.id } ?: return@launch
            val named = seed.namedFrom(similar)
            if (named != seed) {
                val details = item.withTrack(named).mediaMetadata
                player.replaceMediaItem(player.currentMediaItemIndex, item.buildUpon().setMediaMetadata(details).build())
            }
            if (!runsOut) return@launch
            val queued = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }.toSet()
            player.addMediaItems(similar.filter { it.id !in queued && !currentSettings.isBlocked(it.id) }.map { it.toMediaItem(autoplay = true) })
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val player = mediaLibrarySession?.player
        when (intent?.action) {
            ACTION_TOGGLE -> player?.let { Util.handlePlayPauseButtonAction(it) }
            ACTION_NEXT -> player?.let { if (it.hasNextMediaItem()) it.seekToNextMediaItem() }
            ACTION_PREV -> player?.let {
                if (it.currentPosition > 3000L) it.seekTo(0L)
                else if (it.hasPreviousMediaItem()) it.seekToPreviousMediaItem()
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    private inner class AeriLibraryCallback : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val root = MediaItem.Builder()
                .setMediaId(ROOT_ID)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle("MIX DEPT")
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                        .build()
                )
                .build()
            return Futures.immediateFuture(LibraryResult.ofItem(root, params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            serviceScope.launch {
                val items = when (parentId) {
                    ROOT_ID -> listOf(
                        browsableFolder(NODE_FAVORITES, "Favorites"),
                        browsableFolder(NODE_RECENT, "Recently Played")
                    )
                    NODE_FAVORITES -> libraryRepository.favorites.first().map { it.toMediaItem() }
                    NODE_RECENT -> libraryRepository.recentlyPlayed.first().map { it.track.toMediaItem() }
                    else -> emptyList()
                }
                future.set(LibraryResult.ofItemList(ImmutableList.copyOf(items), params))
            }
            return future
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            val resolved = mediaItems.map { item ->
                if (item.localConfiguration != null) item
                else item.buildUpon().setUri(playableUri(item.mediaId, item.localUri, item.videoId)).build()
            }.toMutableList()
            return Futures.immediateFuture(resolved)
        }

        /** Lets headset buttons and the system media card start the last queue again. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            serviceScope.launch {
                val saved = libraryRepository.restoreQueueSnapshot()
                if (saved == null) {
                    future.setException(UnsupportedOperationException("Nothing to resume"))
                } else {
                    val (tracks, index, position) = saved
                    future.set(MediaSession.MediaItemsWithStartPosition(tracks.map { it.toMediaItem() }, index, position))
                }
            }
            return future
        }
    }

    private fun browsableFolder(id: String, title: String): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS)
                    .build()
            )
            .build()

    private fun findHttpError(error: Throwable): HttpDataSource.InvalidResponseCodeException? {
        var cur: Throwable? = error
        while (cur != null) {
            if (cur is HttpDataSource.InvalidResponseCodeException) {
                return cur
            }
            cur = cur.cause
        }
        return null
    }

    private inline fun <reified T : Throwable> hasCause(error: Throwable): Boolean {
        var cur: Throwable? = error
        while (cur != null) {
            if (cur is T) return true
            cur = cur.cause
        }
        return false
    }

    /** Without [resume] the player keeps its own play/pause state, which survives errors. */
    private fun scheduleRetry(player: ExoPlayer, attempt: Int = retryAttempt, resume: Boolean = true) {
        val delayMs = PlaybackPolicy.backoffDelayMs(attempt)
        retryAttempt += 1
        retryJob?.cancel()
        retryJob = serviceScope.launch {
            delay(delayMs)
            player.prepare()
            if (resume) player.play()
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaLibrarySession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaLibrarySession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    private fun registerNetworkObserver() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        connectivityManager = cm
        currentNetwork = evaluateNetwork(cm)
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                currentNetwork = evaluateNetwork(cm)
            }

            override fun onLost(network: Network) {
                currentNetwork = evaluateNetwork(cm)
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                currentNetwork = evaluateNetwork(cm)
            }
        }
        networkCallback = cb
        try {
            cm.registerDefaultNetworkCallback(cb)
        } catch (_: Exception) {
        }
    }

    private fun evaluateNetwork(cm: ConnectivityManager): NetworkState {
        val active = cm.activeNetwork ?: return NetworkState(hasInternet = false, isWifi = false)
        val caps = cm.getNetworkCapabilities(active) ?: return NetworkState(hasInternet = false, isWifi = false)
        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        return NetworkState(hasInternet = hasInternet, isWifi = isWifi)
    }

    override fun onDestroy() {
        try {
            networkCallback?.let { connectivityManager?.unregisterNetworkCallback(it) }
        } catch (_: Exception) {
        }
        record(playTracker.moveTo(null, false))
        mediaLibrarySession?.player?.let(::saveProgress)
        serviceScope.cancel()
        mediaLibrarySession?.run {
            player.release()
            release()
            mediaLibrarySession = null
        }
        super.onDestroy()
    }
}
