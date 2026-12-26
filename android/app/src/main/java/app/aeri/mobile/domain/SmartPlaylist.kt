package app.aeri.mobile.domain

/** A playlist that fills itself from what the listener likes and plays. */
enum class SmartPlaylist(val label: String, val detail: String, val empty: String) {
    TOP_MONTH("Most played this month", "Your top songs of the last 30 days", "Play some songs. The ones you play most show up here."),
    NOT_LATELY("Liked, not played lately", "Liked songs you haven't heard for 30 days", "You've played all your liked songs in the last 30 days."),
    ADDED_WEEK("Added this week", "Songs you liked or put in a playlist in the last 7 days", "Like a song or add one to a playlist, and it shows up here."),
    FORGOTTEN("Forgotten favorites", "Played 5 times or more, but not for 60 days", "Songs you used to play a lot will show up here."),
    TOP_EVER("All-time favorites", "Your most played songs ever", "Play some songs. The ones you play most show up here.");

    companion object {
        const val DAY_MS = 24 * 3600 * 1000L
        const val LIMIT = 100
    }
}
