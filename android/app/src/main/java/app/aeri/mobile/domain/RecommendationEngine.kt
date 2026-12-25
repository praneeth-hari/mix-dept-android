package app.aeri.mobile.domain

import app.aeri.mobile.Track
import app.aeri.mobile.data.TrackFrequency

data class PersonalizedMix(
    val id: String,
    val title: String,
    val subtitle: String,
    val explanation: String,
    val tracks: List<Track>
)

object RecommendationEngine {
    /**
     * Generates transparent, history-driven mixes from local listening data.
     * discoveryBias: 0.0f = mostly familiar favorites, 1.0f = prioritize newer/less-played tracks.
     */
    fun buildPersonalizedMixes(
        favorites: List<Track>,
        frequentlyPlayed: List<TrackFrequency>,
        recentlyPlayed: List<Track>,
        discoveryBias: Float = 0.5f
    ): List<PersonalizedMix> {
        val mixes = mutableListOf<PersonalizedMix>()
        val bias = discoveryBias.coerceIn(0f, 1f)

        if (frequentlyPlayed.isNotEmpty()) {
            val heavyRotation = frequentlyPlayed
                .sortedByDescending { it.playCount }
                .take(15)
                .map { it.track }
            mixes.add(
                PersonalizedMix(
                    id = "heavy_rotation",
                    title = "Heavy Rotation",
                    subtitle = "${heavyRotation.size} most played tracks",
                    explanation = "Built from your most frequently played songs",
                    tracks = heavyRotation
                )
            )
        }

        val combinedPool = (favorites + recentlyPlayed + frequentlyPlayed.map { it.track })
            .distinctBy { it.id }

        if (combinedPool.size >= 3) {
            val freqMap = frequentlyPlayed.associate { it.track.id to it.playCount }
            val ordered = if (bias >= 0.5f) {
                combinedPool.sortedBy { freqMap[it.id] ?: 0 }
            } else {
                combinedPool.sortedByDescending { freqMap[it.id] ?: 0 }
            }
            val label = if (bias >= 0.5f) "Discovery Mix" else "Comfort Mix"
            val desc = if (bias >= 0.5f) {
                "Prioritizing less-played favorites & recent finds"
            } else {
                "Prioritizing your most familiar favorites"
            }
            mixes.add(
                PersonalizedMix(
                    id = "daily_blend",
                    title = label,
                    subtitle = "${ordered.take(20).size} tracks",
                    explanation = desc,
                    tracks = ordered.take(20)
                )
            )
        }

        val topArtist = frequentlyPlayed.firstOrNull()?.track?.artist?.takeIf { it.isNotBlank() }
        if (topArtist != null) {
            val artistTracks = combinedPool.filter { it.artist.equals(topArtist, ignoreCase = true) }
            if (artistTracks.isNotEmpty()) {
                mixes.add(
                    PersonalizedMix(
                        id = "artist_spotlight",
                        title = "$topArtist Mix",
                        subtitle = "Artist Spotlight",
                        explanation = "Because you listen to $topArtist frequently",
                        tracks = artistTracks
                    )
                )
            }
        }

        return mixes
    }
}
