package app.aeri.mobile

/** Resolves stream addresses, remembers them for a short while, and drops the ones YouTube refuses. */
class StreamSource(
    private val resolve: (videoId: String, quality: String) -> StreamInfo,
    private val rejectSession: (Long) -> Unit,
    private val lifetimeMs: Long = 15 * 60 * 1000L,
    private val now: () -> Long = System::currentTimeMillis
) {
    private class Entry(val videoId: String, val quality: String, val info: StreamInfo, val savedAtMs: Long)

    private val entries = ArrayList<Entry>()
    private var rejectedSession = -1L

    fun get(videoId: String, quality: String): StreamInfo {
        synchronized(entries) {
            usable().lastOrNull { it.videoId == videoId && it.quality == quality }?.let { return it.info }
        }
        val info = resolve(videoId, quality)
        synchronized(entries) {
            // Also drops expired entries, so the list stays small.
            val kept = usable().filterNot { it.videoId == videoId && it.quality == quality }
            entries.clear()
            entries += kept
            entries += Entry(videoId, quality, info, now())
        }
        return info
    }

    /** The most recently resolved sound of a track, whatever its quality. */
    fun latest(videoId: String): StreamInfo? =
        synchronized(entries) { usable().lastOrNull { it.videoId == videoId && !it.quality.startsWith(VIDEO) }?.info }

    /** Drops every quality of a track. */
    fun forget(videoId: String) {
        synchronized(entries) { entries.removeAll { it.videoId == videoId } }
    }

    /**
     * Handles a 403 for [url]. The refused track can be the next one in the queue, so it is found by
     * its address, or else taken to be [playingId].
     *
     * An address refused right after it was issued means the visitor session itself is refused. An older
     * one may just have expired or belong to a previous network, so it is only resolved again.
     */
    fun refused(url: String?, playingId: String) {
        val session = synchronized(entries) {
            val entry = entries.lastOrNull { it.info.url == url }
                ?: entries.lastOrNull { it.videoId == playingId }
            entries.removeAll { it.videoId == (entry?.videoId ?: playingId) }
            if (entry == null || now() - entry.savedAtMs >= JUST_ISSUED_MS) return
            rejectedSession = maxOf(rejectedSession, entry.info.session)
            entry.info.session
        }
        rejectSession(session)
    }

    private fun usable() =
        entries.filter { now() - it.savedAtMs < lifetimeMs && it.info.session > rejectedSession }

    companion object {
        /** The qualities "video" and "video-low" are the picture of a music video, without sound. */
        const val VIDEO = "video"
        private const val JUST_ISSUED_MS = 60_000L
    }
}
