package app.aeri.mobile.lyrics

import android.content.Context
import android.icu.text.Transliterator
import android.os.Build
import app.aeri.mobile.LyricLine
import app.aeri.mobile.LyricWord
import app.aeri.mobile.LyricsData
import app.aeri.mobile.RustCore
import app.aeri.mobile.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Reads LRC text, including the "enhanced" form that carries a time stamp per word. */
object LrcParser {
    private val lineTag = Regex("""\[(\d{1,3}):(\d{1,2}(?:[.:]\d{1,3})?)]""")
    private val wordTag = Regex("""<(\d{1,3}):(\d{1,2}(?:[.:]\d{1,3})?)>""")

    fun parse(raw: String, source: String): LyricsData? {
        val timed = mutableListOf<LyricLine>()
        val plain = mutableListOf<LyricLine>()
        for (line in raw.lineSequence().map { it.trim() }) {
            val stamps = generateSequence(lineTag.matchAt(line, 0)) { lineTag.matchAt(line, it.range.last + 1) }.toList()
            if (stamps.isEmpty()) {
                // [ar:Name] and similar tags are metadata, not lyrics.
                if (line.isNotEmpty() && !line.startsWith("[")) plain += LyricLine(0L, line)
                continue
            }
            val body = line.substring(stamps.last().range.last + 1).trim()
            val words = parseWords(body)
            val text = body.replace(wordTag, "").replace(Regex("\\s+"), " ").trim()
            // A line sung more than once lists every start time; its word times fit only one of them.
            stamps.forEach { timed += LyricLine(millis(it), text, if (stamps.size == 1) words else emptyList()) }
        }
        return when {
            timed.isNotEmpty() -> LyricsData(true, source, timed.sortedBy { it.timeMs })
            plain.isNotEmpty() -> LyricsData(false, source, plain)
            else -> null
        }
    }

    private fun parseWords(body: String): List<LyricWord> {
        val tags = wordTag.findAll(body).toList()
        return tags.mapIndexedNotNull { i, tag ->
            val end = tags.getOrNull(i + 1)?.range?.first ?: body.length
            val text = body.substring(tag.range.last + 1, end)
            if (text.isBlank()) null else LyricWord(millis(tag), text)
        }
    }

    private fun millis(tag: MatchResult): Long {
        val (minutes, seconds) = tag.destructured
        return minutes.toLong() * 60_000L + Math.round(seconds.replace(':', '.').toDouble() * 1000.0)
    }
}

interface LyricsProvider {
    val name: String
    suspend fun find(track: Track): LyricsData?
}

/** LRCLIB, reached through the native core. */
class LrcLibProvider : LyricsProvider {
    override val name = "LRCLIB"
    override suspend fun find(track: Track): LyricsData? =
        RustCore.lyrics(track).takeIf { it.lines.isNotEmpty() }
}

/** Lyrics the user pasted or imported for a track. These win over online results. */
class SavedLyricsProvider(context: Context) : LyricsProvider {
    override val name = "Your lyrics"
    private val dir = File(context.filesDir, "lyrics")

    private fun file(track: Track) = File(dir, track.id.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".lrc")

    override suspend fun find(track: Track): LyricsData? = withContext(Dispatchers.IO) {
        file(track).takeIf { it.exists() }?.let { LrcParser.parse(it.readText(), name) }
    }

    suspend fun save(track: Track, raw: String): LyricsData? = withContext(Dispatchers.IO) {
        val parsed = LrcParser.parse(raw, name) ?: return@withContext null
        dir.mkdirs()
        file(track).writeText(raw)
        parsed
    }

    suspend fun delete(track: Track) = withContext(Dispatchers.IO) { file(track).delete() }

    /** File name to text, for a backup. */
    suspend fun export(): Map<String, String> = withContext(Dispatchers.IO) {
        dir.listFiles { f -> f.name.endsWith(".lrc") }.orEmpty().associate { it.name to it.readText() }
    }

    /** Lyrics already saved on this phone win. */
    suspend fun import(saved: Map<String, String>) = withContext(Dispatchers.IO) {
        if (saved.isNotEmpty()) dir.mkdirs()
        for ((name, text) in saved) File(dir, name).let { if (!it.exists()) it.writeText(text) }
    }
}

/** Asks each provider in order and keeps recent answers in memory. */
class LyricsRepository(private val providers: List<LyricsProvider>) {
    private val cache = object : LinkedHashMap<String, LyricsData>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LyricsData>) = size > 40
    }

    /** Null means every provider answered and none has lyrics; an exception means a lookup failed. */
    suspend fun find(track: Track): LyricsData? {
        synchronized(cache) { cache[track.id] }?.let { return it }
        var failure: Exception? = null
        for (provider in providers) {
            try {
                provider.find(track)?.let { found ->
                    remember(track, found)
                    return found
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e.message?.contains("No lyrics found") != true) failure = e
            }
        }
        failure?.let { throw it }
        return null
    }

    fun remember(track: Track, lyrics: LyricsData) {
        synchronized(cache) { cache[track.id] = lyrics }
    }

    fun forget(track: Track) {
        synchronized(cache) { cache.remove(track.id) }
    }
}

/** On-device romanization with Android's own transliterator (Android 10 and later). */
object Romanizer {
    val isSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    fun needsRomanizing(text: String): Boolean =
        text.any { it.isLetter() && Character.UnicodeScript.of(it.code) != Character.UnicodeScript.LATIN }

    suspend fun romanize(lines: List<String>): List<String?> = withContext(Dispatchers.Default) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext lines.map { null }
        val transliterator = Transliterator.getInstance("Any-Latin; NFC")
        lines.map { if (needsRomanizing(it)) transliterator.transliterate(it) else null }
    }
}
