package app.aeri.mobile.playback

import app.aeri.mobile.Track
import java.text.Normalizer

/** Finds the music video that belongs to a song. */
object MusicVideo {
    // Uploads that carry a song's name but are not its video.
    private val OTHER_VERSIONS = setOf(
        "cover", "karaoke", "instrumental", "slowed", "reverb", "remix", "mashup", "lofi", "8d", "live", "reaction",
        "teaser", "trailer", "promo", "jukebox", "audio", "status", "shorts", "tutorial", "dance", "sped", "nightcore"
    )
    private val BRACKETS = Regex("""\([^)]*\)|\[[^]]*]""")
    private val SEPARATORS = Regex("""[^\p{L}\p{M}\p{N}]+""")

    /** YouTube uses its own wide pictures for videos and square covers for songs. */
    fun isItselfAVideo(track: Track): Boolean = !track.isLocal && "ytimg.com/vi" in track.thumbUrl

    fun match(song: Track, videos: List<Track>): Track? {
        val name = words(song.title.replace(BRACKETS, " ")).ifEmpty { words(song.title) }
        val wanted = words(song.title).toSet()
        val artists = song.artists.map { it.name }.ifEmpty { song.artist.split(",", "&") }.map(::words).filter { it.isNotEmpty() }
        if (name.isEmpty() || artists.isEmpty()) return null
        return videos.filter { video ->
            val title = words(video.title)
            val about = title + words(video.artist)
            title.containsRun(name) &&
                artists.any { about.containsRun(it) } &&
                title.none { it in OTHER_VERSIONS && it !in wanted } &&
                similarLength(song.durationSec, video.durationSec)
        }.maxByOrNull { video ->
            // The first of equals wins, which keeps YouTube's own order.
            val title = words(video.title)
            (if ("official" in title) 2 else 0) + (if ("video" in title) 1 else 0) - (if ("lyrical" in title || "lyrics" in title || "lyric" in title) 2 else 0)
        }
    }

    private fun similarLength(song: Int?, video: Int?): Boolean =
        song == null || video == null || video in (song * 6 / 10)..(song * 2)

    private fun words(text: String): List<String> =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFKC).split(SEPARATORS).filter { it.isNotEmpty() }

    private fun List<String>.containsRun(part: List<String>): Boolean =
        part.isNotEmpty() && (0..size - part.size).any { subList(it, it + part.size) == part }
}
