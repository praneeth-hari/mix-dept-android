package app.aeri.mobile.playback

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import app.aeri.mobile.ArtistRef
import app.aeri.mobile.PlaybackService
import app.aeri.mobile.Track

private const val KEY_DURATION = "mix_duration_sec"
private const val KEY_ALBUM_ID = "mix_album_id"
private const val KEY_LOCAL_URI = "mix_local_uri"
private const val KEY_ARTIST_NAMES = "mix_artist_names"
private const val KEY_ARTIST_IDS = "mix_artist_ids"
private const val KEY_AUTOPLAY = "mix_autoplay"
private const val KEY_VIDEO_ID = "mix_video_id"
private const val KEY_FROM_ID = "mix_from_id"
private const val KEY_FROM_KIND = "mix_from_kind"
private const val KEY_FROM_NAME = "mix_from_name"

/** The page a queue was started from. [id] tells pages with the same name apart. */
data class PlayingFrom(val id: String, val kind: String, val name: String)

/**
 * The player's queue is the only copy of the queue, so each item carries the full track.
 * [autoplay] marks tracks the app added by itself. With [videoId] the song plays as that video.
 */
fun Track.toMediaItem(autoplay: Boolean = false, from: PlayingFrom? = null, videoId: String? = null): MediaItem {
    val extras = Bundle().apply {
        durationSec?.let { putInt(KEY_DURATION, it) }
        albumId?.let { putString(KEY_ALBUM_ID, it) }
        if (isLocal) putString(KEY_LOCAL_URI, localUri)
        if (artists.isNotEmpty()) {
            putStringArray(KEY_ARTIST_NAMES, artists.map { it.name }.toTypedArray())
            putStringArray(KEY_ARTIST_IDS, artists.map { it.id.orEmpty() }.toTypedArray())
        }
        if (autoplay) putBoolean(KEY_AUTOPLAY, true)
        videoId?.let { putString(KEY_VIDEO_ID, it) }
        from?.let {
            putString(KEY_FROM_ID, it.id)
            putString(KEY_FROM_KIND, it.kind)
            putString(KEY_FROM_NAME, it.name)
        }
    }
    val metadata = MediaMetadata.Builder()
        .setTitle(title)
        .setArtist(artist)
        .setAlbumTitle(album)
        .setIsBrowsable(false)
        .setIsPlayable(true)
        .setExtras(extras)
        .apply { if (thumbUrl.isNotEmpty()) setArtworkUri(Uri.parse(thumbUrl)) }
        .build()
    return MediaItem.Builder()
        .setMediaId(id)
        .setUri(playableUri(id, localUri.takeIf { isLocal }, videoId))
        .setMediaMetadata(metadata)
        .build()
}

fun playableUri(mediaId: String, localUri: String?, videoId: String? = null): Uri = when {
    videoId != null -> PlaybackService.videoUri(videoId)
    localUri.isNullOrBlank() -> PlaybackService.trackUri(mediaId)
    else -> Uri.parse(localUri)
}

/** Set while the song plays as a music video. */
val MediaItem.videoId: String? get() = mediaMetadata.extras?.getString(KEY_VIDEO_ID)

/** Whose sound is playing: the video has its own, which can differ from the song's. */
val MediaItem.streamId: String get() = videoId ?: mediaId

val MediaItem.playingFrom: PlayingFrom?
    get() = mediaMetadata.extras?.let { x ->
        PlayingFrom(x.getString(KEY_FROM_ID) ?: return null, x.getString(KEY_FROM_KIND).orEmpty(), x.getString(KEY_FROM_NAME).orEmpty())
    }

/** The same queue entry with other details about the song. */
fun MediaItem.withTrack(track: Track, videoId: String? = this.videoId): MediaItem = track.toMediaItem(isAutoplay, playingFrom, videoId)

val MediaItem.localUri: String? get() = mediaMetadata.extras?.getString(KEY_LOCAL_URI)

val MediaItem.isAutoplay: Boolean get() = mediaMetadata.extras?.getBoolean(KEY_AUTOPLAY) == true

fun MediaItem.toTrack(): Track? {
    val id = mediaId.ifEmpty { return null }
    val md = mediaMetadata
    val extras = md.extras ?: Bundle.EMPTY
    val names = extras.getStringArray(KEY_ARTIST_NAMES).orEmpty()
    val ids = extras.getStringArray(KEY_ARTIST_IDS).orEmpty()
    return Track(
        id = id,
        title = md.title?.toString() ?: "Unknown",
        artist = md.artist?.toString() ?: "",
        album = md.albumTitle?.toString(),
        durationSec = extras.getInt(KEY_DURATION, 0).takeIf { it > 0 },
        thumbUrl = md.artworkUri?.toString() ?: "",
        isLocal = localUri != null,
        localUri = localUri,
        artists = names.mapIndexed { i, name -> ArtistRef(name, ids.getOrNull(i)?.ifEmpty { null }) },
        albumId = extras.getString(KEY_ALBUM_ID)
    )
}
