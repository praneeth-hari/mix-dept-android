package app.aeri.mobile.domain

import app.aeri.mobile.Track
import kotlin.math.ln
import kotlin.random.Random

/** Shuffles upcoming tracks, favouring ones you finish and keeping one artist from clustering. */
object SmartShuffle {
    fun order(
        upcoming: List<Track>,
        current: Track?,
        playCounts: Map<String, Int>,
        skipCounts: Map<String, Int>,
        random: Random = Random.Default
    ): List<Track> {
        val remaining = upcoming.toMutableList()
        val result = ArrayList<Track>(remaining.size)
        var previousArtist = current?.artist
        while (remaining.isNotEmpty()) {
            val otherArtists = remaining.filter { it.artist != previousArtist }
            val pool = otherArtists.ifEmpty { remaining }
            val pick = weightedPick(pool, random) { weight(playCounts[it.id] ?: 0, skipCounts[it.id] ?: 0) }
            remaining.remove(pick)
            result += pick
            previousArtist = pick.artist
        }
        return result
    }

    internal fun weight(plays: Int, skips: Int): Double = (1.0 + ln(1.0 + plays)) / (1.0 + 2.0 * skips)

    private fun weightedPick(pool: List<Track>, random: Random, weight: (Track) -> Double): Track {
        val weights = pool.map(weight)
        var ticket = random.nextDouble() * weights.sum()
        pool.forEachIndexed { i, track ->
            ticket -= weights[i]
            if (ticket <= 0.0) return track
        }
        return pool.last()
    }
}
