package app.aeri.mobile

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException

class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var retryJob: Job? = null
    private var retryAttempt = 0

    companion object {
        const val SCHEME = "aeri"
        const val HOST = "track"

        fun trackUri(videoId: String): Uri = Uri.parse("$SCHEME://$HOST/$videoId")
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()

        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(15_000)

        val resolvingFactory = ResolvingDataSource.Factory(httpDataSourceFactory) { dataSpec: DataSpec ->
            val uri = dataSpec.uri
            if (uri.scheme == SCHEME && uri.host == HOST) {
                val videoId = uri.lastPathSegment
                    ?: throw IOException("Missing videoId in URI: $uri")
                val stream = try {
                    RustCore.streamUrlBlocking(videoId)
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

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(resolvingFactory))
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

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                retryJob?.cancel()
                retryAttempt = 0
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
                val httpStatus = findHttpStatusCode(error)
                val isNetworkIo = hasCause<HttpDataSource.HttpDataSourceException>(error) ||
                    hasCause<IOException>(error)

                val action = PlaybackPolicy.classifyPlaybackError(
                    isHlsCached = cached?.isHls == true,
                    alreadyHls = alreadyHls,
                    httpStatusCode = httpStatus,
                    isNetworkIo = isNetworkIo,
                    attempt = retryAttempt
                )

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
                        scheduleRetry(player)
                    }
                    PlaybackFailureAction.RETRY_TRANSIENT -> {
                        scheduleRetry(player)
                    }
                    PlaybackFailureAction.FATAL -> {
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

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivityPendingIntent)
            .build()
    }

    @OptIn(UnstableApi::class)
    private fun findHttpStatusCode(error: Throwable): Int? {
        var cur: Throwable? = error
        while (cur != null) {
            if (cur is HttpDataSource.InvalidResponseCodeException) {
                return cur.responseCode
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

    private fun scheduleRetry(player: ExoPlayer) {
        val delayMs = PlaybackPolicy.backoffDelayMs(retryAttempt)
        retryAttempt += 1
        retryJob?.cancel()
        retryJob = serviceScope.launch {
            delay(delayMs)
            player.prepare()
            player.play()
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        retryJob?.cancel()
        serviceScope.cancel()
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }
}
