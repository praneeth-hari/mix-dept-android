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

/**
 * The player's queue is the only copy of the queue, so each item carries the full track.
 * [autoplay] marks tracks the app added by itself.
 */
fun Track.toMediaItem(autoplay: Boolean = false): MediaItem {
    val extras = Bundle().apply {
        durationSec?.let { putInt(KEY_DURATION, it) }
        albumId?.let { putString(KEY_ALBUM_ID, it) }
        if (isLocal) putString(KEY_LOCAL_URI, localUri)
        if (artists.isNotEmpty()) {
            putStringArray(KEY_ARTIST_NAMES, artists.map { it.name }.toTypedArray())
            putStringArray(KEY_ARTIST_IDS, artists.map { it.id.orEmpty() }.toTypedArray())
        }
        if (autoplay) putBoolean(KEY_AUTOPLAY, true)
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
        .setUri(playableUri(id, localUri.takeIf { isLocal }))
        .setMediaMetadata(metadata)
        .build()
}

fun playableUri(mediaId: String, localUri: String?): Uri =
    if (localUri.isNullOrBlank()) PlaybackService.trackUri(mediaId) else Uri.parse(localUri)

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
