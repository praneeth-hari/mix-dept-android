package app.aeri.mobile

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import app.aeri.mobile.audio.AudioEffectsManager
import app.aeri.mobile.audio.MediaCacheProvider
import app.aeri.mobile.data.AppSettings
import app.aeri.mobile.data.LibraryRepository
import app.aeri.mobile.data.SettingsDataStore
import app.aeri.mobile.system.AeriWidgetProvider
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.IOException

@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    private var mediaLibrarySession: MediaLibrarySession? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var retryJob: Job? = null
    private var preloadJob: Job? = null
    private var retryAttempt = 0
    private val refusals = RefusalCounter()
    private val audioEffects = AudioEffectsManager()
    private lateinit var settingsStore: SettingsDataStore
    private lateinit var libraryRepository: LibraryRepository
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile private var currentSettings = AppSettings()
    @Volatile private var currentNetwork = NetworkState(hasInternet = true, isWifi = false)

    companion object {
        const val SCHEME = "aeri"
        const val HOST = "track"
        const val ACTION_TOGGLE = "app.aeri.mobile.ACTION_TOGGLE"
        const val ACTION_NEXT = "app.aeri.mobile.ACTION_NEXT"
        const val ACTION_PREV = "app.aeri.mobile.ACTION_PREV"

        private const val ROOT_ID = "aeri_root"
        private const val NODE_FAVORITES = "aeri_favorites"
        private const val NODE_RECENT = "aeri_recent"

        fun trackUri(videoId: String): Uri = Uri.parse("$SCHEME://$HOST/$videoId")
    }

    override fun onCreate() {
        super.onCreate()
        settingsStore = SettingsDataStore(this)
        libraryRepository = LibraryRepository(this)
        registerNetworkObserver()

        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(15_000)

        val resolvingFactory = ResolvingDataSource.Factory(httpDataSourceFactory) { dataSpec: DataSpec ->
            val uri = dataSpec.uri
            if (uri.scheme == SCHEME && uri.host == HOST) {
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
                    RustCore.streamUrlBlocking(videoId, quality)
                } catch (e: Exception) {
                    throw IOException("Failed to resolve stream for $videoId: ${e.message}", e)
                }
                val headers = HashMap(dataSpec.httpRequestHeaders)
                if (stream.userAgent.isNotEmpty()) {
                    headers["User-Agent"] = stream.userAgent
                }
                dataSpec.buildUpon()
                    .setUri(Uri.parse(stream.url))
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
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

        val hybridDataSourceFactory = DefaultDataSource.Factory(this, cacheFactory)

        val loadErrorPolicy = object : DefaultLoadErrorHandlingPolicy() {
            override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
                if (PlaybackPolicy.mayRepeatRequest(findHttpError(info.exception)?.responseCode)) super.getRetryDelayMsFor(info)
                else C.TIME_UNSET
        }

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(hybridDataSourceFactory).setLoadErrorHandlingPolicy(loadErrorPolicy)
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

        serviceScope.launch {
            settingsStore.settings.collect { s ->
                currentSettings = s
                RustCore.preferredQuality = when (s.audioQuality) {
                    app.aeri.mobile.data.AudioQuality.LOW_DATA -> "low"
                    app.aeri.mobile.data.AudioQuality.STANDARD -> "standard"
                    else -> "auto"
                }
                if (player.playbackParameters.speed != s.playbackSpeed) {
                    player.setPlaybackSpeed(s.playbackSpeed)
                }
                audioEffects.attach(player.audioSessionId)
                audioEffects.applyEqualizer(s.equalizerEnabled, s.equalizerPreset)
                audioEffects.applyBassBoost(s.equalizerEnabled, s.bassBoostStrength)
                val curId = player.currentMediaItem?.mediaId
                val loudness = curId?.let { RustCore.getCachedStream(it)?.loudnessDb }
                audioEffects.applyLoudnessNormalization(s.normalizeVolume, loudness)
            }
        }

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                audioEffects.attach(audioSessionId)
                audioEffects.applyEqualizer(currentSettings.equalizerEnabled, currentSettings.equalizerPreset)
                audioEffects.applyBassBoost(currentSettings.equalizerEnabled, currentSettings.bassBoostStrength)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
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
                retryJob?.cancel()
                retryAttempt = 0

                val md = mediaItem?.mediaMetadata
                AeriWidgetProvider.pushState(
                    this@PlaybackService,
                    md?.title?.toString(),
                    md?.artist?.toString(),
                    player.isPlaying
                )

                val curId = mediaItem?.mediaId
                val loudness = curId?.let { RustCore.getCachedStream(it)?.loudnessDb }
                audioEffects.applyLoudnessNormalization(currentSettings.normalizeVolume, loudness)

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
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val currentItem = player.currentMediaItem ?: return
                val videoId = currentItem.mediaId
                val cached = if (videoId.isNotEmpty()) RustCore.getCachedStream(videoId) else null
                val alreadyHls = currentItem.localConfiguration?.mimeType == MimeTypes.APPLICATION_M3U8
                val httpError = findHttpError(error)
                val httpStatus = httpError?.responseCode
                val refused = httpStatus == 403
                val isNetworkIo = hasCause<HttpDataSource.HttpDataSourceException>(error) ||
                    hasCause<IOException>(error)

                val attempt = if (refused) refusals.next(videoId, player.currentPosition) else retryAttempt

                val action = PlaybackPolicy.classifyPlaybackError(
                    isHlsCached = cached?.isHls == true,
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

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val player = mediaLibrarySession?.player
        when (intent?.action) {
            ACTION_TOGGLE -> player?.let { if (it.isPlaying) it.pause() else it.play() }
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
                else item.buildUpon().setUri(trackUri(item.mediaId)).build()
            }.toMutableList()
            return Futures.immediateFuture(resolved)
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

    private fun Track.toMediaItem(): MediaItem {
        val uri = if (isLocal && !localUri.isNullOrBlank()) Uri.parse(localUri) else trackUri(id)
        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setAlbumTitle(album)
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .apply { if (thumbUrl.isNotEmpty()) setArtworkUri(Uri.parse(thumbUrl)) }
                    .build()
            )
            .build()
    }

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
        retryJob?.cancel()
        preloadJob?.cancel()
        serviceScope.cancel()
        audioEffects.release()
        mediaLibrarySession?.run {
            player.release()
            release()
            mediaLibrarySession = null
        }
        super.onDestroy()
    }
}
