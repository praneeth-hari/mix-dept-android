package app.aeri.mobile

import java.util.concurrent.ConcurrentHashMap

/** Remembers resolved stream addresses for a short while; they stop working after some time. */
class StreamCache(private val lifetimeMs: Long = 15 * 60 * 1000L, private val now: () -> Long = System::currentTimeMillis) {
    private class Entry(val info: StreamInfo, val quality: String, val savedAtMs: Long)

    private val entries = ConcurrentHashMap<String, List<Entry>>()

    private fun fresh(videoId: String) = entries[videoId].orEmpty().filter { now() - it.savedAtMs < lifetimeMs }

    fun get(videoId: String, quality: String): StreamInfo? = fresh(videoId).lastOrNull { it.quality == quality }?.info

    fun latest(videoId: String): StreamInfo? = fresh(videoId).lastOrNull()?.info

    fun put(videoId: String, quality: String, info: StreamInfo) {
        entries[videoId] = fresh(videoId).filter { it.quality != quality } + Entry(info, quality, now())
    }

    /** Drops every quality, so a refused address is never tried again. */
    fun forget(videoId: String) {
        entries.remove(videoId)
    }

    fun clear() = entries.clear()
}
