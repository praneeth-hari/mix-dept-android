package app.aeri.mobile.playback

import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import app.aeri.mobile.PlaybackService

/** Joins the picture and the sound of a music video, which YouTube sends as two streams. */
@OptIn(UnstableApi::class)
class MusicVideoSourceFactory(
    private val sound: MediaSource.Factory,
    private val picture: MediaSource.Factory
) : MediaSource.Factory {
    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val videoId = mediaItem.videoId ?: return sound.createMediaSource(mediaItem)
        return MergingMediaSource(
            /* adjustPeriodTimeOffsets = */ true,
            /* clipDurations = */ true,
            // The first one gives the player its media item.
            picture.createMediaSource(mediaItem),
            sound.createMediaSource(mediaItem.buildUpon().setUri(PlaybackService.trackUri(videoId)).build())
        )
    }

    override fun getSupportedTypes(): IntArray = sound.supportedTypes

    override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider) = apply {
        sound.setDrmSessionManagerProvider(provider)
        picture.setDrmSessionManagerProvider(provider)
    }

    override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy) = apply {
        sound.setLoadErrorHandlingPolicy(policy)
        picture.setLoadErrorHandlingPolicy(policy)
    }
}
