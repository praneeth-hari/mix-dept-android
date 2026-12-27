package app.aeri.mobile.cast

import java.net.InetAddress

/** What the TV should play. */
data class CastMedia(val url: String, val contentType: String, val title: String, val artist: String, val album: String?, val coverUrl: String?, val durationMs: Long)

/** What the TV says it is doing. */
data class CastPlayback(val session: Int, val state: String, val idleReason: String?, val positionMs: Long, val durationMs: Long?)

/** Everything the TV can tell the app. */
sealed interface CastEvent {
    data class Playback(val value: CastPlayback) : CastEvent
    data class Volume(val level: Float) : CastEvent
    data class LoadFailed(val requestId: Int) : CastEvent

    /** The connection broke, or something else is on the TV now. */
    data object Ended : CastEvent
}

/** A TV or speaker the app controls, whichever language it speaks. */
interface TvConnection {
    /** The phone's own address on the network it shares with the TV. */
    val localAddress: InetAddress?

    /** Connects, or throws an IOException when that does not work. */
    suspend fun open()

    /** Returns the number that a failure of this request is reported with. */
    fun load(media: CastMedia, positionMs: Long, play: Boolean): Int
    fun play(mediaSession: Int)
    fun pause(mediaSession: Int)
    fun stop(mediaSession: Int)
    fun seek(mediaSession: Int, positionMs: Long)
    fun askStatus()
    fun setVolume(level: Float)

    /** Stops the music on the TV and hangs up. */
    fun close()
}
