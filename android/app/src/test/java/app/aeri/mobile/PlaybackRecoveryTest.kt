package app.aeri.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Recovery from refused streams, against a fake YouTube. Nothing here uses the network. */
class PlaybackRecoveryTest {

    private var clock = 0L
    private var session = 1L
    private var resolved = 0
    private val rejected = mutableListOf<Long>()

    private val source = StreamSource(
        resolve = { id, quality -> stream("$id/$quality/${++resolved}", session) },
        // Like the Rust core: only the session in use is replaced.
        rejectSession = { rejected += it; if (it == session) session++ },
        now = { clock }
    )

    private fun stream(url: String, session: Long) =
        StreamInfo(url, "audio/webm", 251, null, 0L, isHls = false, userAgent = "", session = session)

    /** What the service does with one track. Returns the HTTP status of every attempt. */
    private fun play(id: String, status: (StreamInfo) -> Int): List<Int> {
        val refusals = RefusalCounter()
        val statuses = mutableListOf<Int>()
        while (statuses.size < 50) {
            val info = source.get(id, "auto")
            statuses += status(info)
            if (statuses.last() == 200) break
            val refused = statuses.last() == 403
            val attempt = if (refused) refusals.next(id, 0L) else statuses.size - 1
            val action = PlaybackPolicy.classifyPlaybackError(false, false, statuses.last(), true, attempt)
            if (refused) source.refused(info.url, id)
            if (action == PlaybackFailureAction.FATAL) break
            if (action == PlaybackFailureAction.RETRY_WITH_INVALIDATION) source.forget(id)
        }
        return statuses
    }

    @Test
    fun `playback recovers once the refused session is replaced`() {
        assertEquals(listOf(403, 200), play("a") { if (it.session == 1L) 403 else 200 })
        assertEquals(listOf(1L), rejected)
        assertEquals(listOf(200), play("b") { if (it.session == 1L) 403 else 200 })
    }

    @Test
    fun `endless refusals stop after three retries`() {
        assertEquals(listOf(403, 403, 403, 403), play("a") { 403 })
    }

    @Test
    fun `other http errors never replace the session`() {
        assertEquals(listOf(503, 503, 503, 503), play("a") { 503 })
        assertEquals(1, resolved)
        assertEquals(listOf(404, 404, 404, 404), play("b") { 404 })
        assertEquals(listOf(400, 400, 400, 400), play("c") { 400 })
        assertTrue(rejected.isEmpty())
        assertTrue(listOf(null, 400, 404, 410, 416, 429, 500, 503).all(PlaybackPolicy::mayRepeatRequest))
        assertFalse(PlaybackPolicy.mayRepeatRequest(403))
    }

    @Test
    fun `forgetting a track drops the address of every quality`() {
        val old = source.get("a", "auto").url
        source.get("a", "low")
        source.get("b", "auto")
        source.forget("a")
        assertNull(source.latest("a"))
        assertTrue(source.get("a", "auto").url != old)
        assertEquals("b/auto/3", source.get("b", "auto").url)
    }

    @Test
    fun `addresses are reused per quality until they expire`() {
        val auto = source.get("a", "auto")
        assertEquals("a/low/2", source.get("a", "low").url)
        assertEquals(auto, source.get("a", "auto"))
        clock += 15 * 60 * 1000L
        assertNull(source.latest("a"))
        assertEquals("a/auto/3", source.get("a", "auto").url)
    }

    @Test
    fun `a rejected session takes all of its addresses with it`() {
        source.get("next", "auto")
        source.refused(source.get("a", "auto").url, "a")
        assertNull(source.latest("next"))
        assertEquals(2L, source.get("next", "auto").session)
    }

    @Test
    fun `an older address is resolved again before the session is blamed`() {
        val old = source.get("a", "auto").url
        clock += 5 * 60 * 1000L
        source.refused(old, "a")
        assertTrue(rejected.isEmpty())
        source.refused(source.get("a", "auto").url, "a")
        assertEquals(listOf(1L), rejected)
    }

    @Test
    fun `a refusal of the preloaded next track is not blamed on the playing one`() {
        source.get("playing", "auto")
        val next = source.get("next", "auto").url
        clock += 5 * 60 * 1000L
        source.refused(next, "playing")
        assertNull(source.latest("next"))
        assertNotNull(source.latest("playing"))
    }

    @Test
    fun `concurrent refusals replace the session once`() {
        val tracks = (1..8).map { "t$it" }
        val urls = tracks.map { source.get(it, "auto").url }
        val pool = Executors.newFixedThreadPool(tracks.size)
        val start = CountDownLatch(1)
        val lock = Any()
        val calls = mutableListOf<Long>()
        val shared = StreamSource(
            resolve = { id, _ -> stream(id, 1L) },
            rejectSession = { synchronized(lock) { calls += it } },
            now = { 0L }
        )
        tracks.forEach { shared.get(it, "auto") }
        tracks.forEach { pool.execute { start.await(); shared.refused(it, it) } }
        start.countDown()
        pool.shutdown()
        assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS))
        // Every report names the refused session, never its replacement, so the core refreshes once.
        assertTrue(calls.isNotEmpty() && calls.all { it == 1L })

        urls.forEachIndexed { i, url -> source.refused(url, tracks[i]) }
        assertEquals(2L, session)
    }

    @Test
    fun `an address that was still being resolved for a rejected session is not kept`() {
        lateinit var slow: StreamSource
        slow = StreamSource(
            resolve = { id, _ ->
                if (id == "slow") slow.refused("quick", "quick")
                stream(id, 1L)
            },
            rejectSession = {},
            now = { 0L }
        )
        slow.get("quick", "auto")
        slow.get("slow", "auto")
        assertNull(slow.latest("slow"))
    }

    @Test
    fun `refusals are counted per track and spot, not reset by a cached start`() {
        val refusals = RefusalCounter()
        assertEquals(listOf(0, 1, 2), List(3) { refusals.next("a", 4_000L) })
        assertEquals(0, refusals.next("a", 60_000L))
        assertEquals(1, refusals.next("a", 61_000L))
        assertEquals(0, refusals.next("b", 61_000L))
        assertEquals(1, refusals.next("b", 61_000L))
        refusals.reset()
        assertEquals(0, refusals.next("b", 61_000L))
    }

    @Test
    fun `the session number is read from the core's answer`() {
        val json = org.json.JSONObject("""{"url":"u","session":3}""")
        assertEquals(3L, RustJsonParser.parseStreamInfo(json).session)
    }
}
