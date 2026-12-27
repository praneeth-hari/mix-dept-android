package app.aeri.mobile.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.aeri.mobile.audio.dsp.ReverbPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "aeri_settings")

enum class AudioQuality(val label: String) {
    AUTO("Automatic"),
    HIGH("High (Opus)"),
    STANDARD("Standard (AAC)"),
    LOW_DATA("Low Data")
}

enum class ThemeMode(val label: String) {
    DARK("Dark"),
    LIGHT("Light"),
    SYSTEM("System")
}

enum class PlayerLayout(val label: String) {
    STANDARD("Standard"),
    IMMERSIVE("Immersive")
}

enum class AccentMode(val label: String, val description: String) {
    ALBUM_ART("Album artwork", "Follows the cover of the current track"),
    SYSTEM("System colors", "Uses your Android wallpaper colors"),
    CUSTOM("Custom color", "Always the color you pick")
}

enum class MotionPreference(val label: String) {
    SYSTEM("Follow system"),
    FULL("Full"),
    REDUCED("Reduced")
}

enum class LyricsSize(val label: String, val sp: Int) {
    SMALL("Small", 20),
    MEDIUM("Medium", 26),
    LARGE("Large", 32)
}

const val DEFAULT_ACCENT = 0xFFFF3048.toInt()

data class AppSettings(
    val audioQuality: AudioQuality = AudioQuality.AUTO,
    val wifiOnlyStreaming: Boolean = false,
    val normalizeVolume: Boolean = true,
    val playbackSpeed: Float = 1.0f,
    val equalizerEnabled: Boolean = false,
    val equalizerPreset: Int = 0,
    val bassBoostStrength: Int = 0,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val accentMode: AccentMode = AccentMode.ALBUM_ART,
    val customAccent: Int = DEFAULT_ACCENT,
    val motion: MotionPreference = MotionPreference.SYSTEM,
    val artworkBackdrop: Boolean = true,
    val animatedBackdrop: Boolean = true,
    val glassEffects: Boolean = true,
    val lockScreenPlayer: Boolean = false,
    val musicIsland: Boolean = false,
    val compactMode: Boolean = false,
    val hapticFeedback: Boolean = true,
    val playerLayout: PlayerLayout = PlayerLayout.STANDARD,
    val cacheLimitMb: Int = 256,
    val notificationsEnabled: Boolean = true,
    val lyricsOffsetMs: Long = 0L,
    val aiEndpoint: String = "https://api.openai.com/v1/chat/completions",
    val aiModel: String = "gpt-4o-mini",
    val hiddenHomeSections: Set<String> = emptySet(),
    val contentCountry: String = "US",
    val autoplay: Boolean = true,
    val skipSilence: Boolean = false,
    val resumeLongTracks: Boolean = true,
    val fadeSeconds: Int = 0,
    val crossfadeSeconds: Int = 0,
    val customEqGains: List<Float> = List(10) { 0f },
    val balance: Float = 0f,
    val monoAudio: Boolean = false,
    val crossfeed: Float = 0f,
    val reverb: ReverbPreset = ReverbPreset.OFF,
    val limiter: Boolean = true,
    val lyricsSize: LyricsSize = LyricsSize.MEDIUM,
    val romanizeLyrics: Boolean = false,
    val lyricsLanguage: String = "English",
    val historyPaused: Boolean = false,
    val hiddenSongs: List<BlockedSong> = emptyList(),
    val dislikedSongs: List<BlockedSong> = emptyList()
) {
    /** Songs the app must not suggest or play by itself. */
    fun isBlocked(id: String): Boolean = hiddenSongs.any { it.id == id } || dislikedSongs.any { it.id == id }
}

/** A song the listener hid or disliked. The name is kept so it can be listed in Settings. */
data class BlockedSong(val id: String, val title: String, val artist: String) {
    internal fun encode() = listOf(id, title, artist).joinToString(SEPARATOR) { it.replace(SEPARATOR, " ") }

    internal companion object {
        private const val SEPARATOR = "\u001F"

        fun decodeAll(raw: Set<String>?): List<BlockedSong> = raw.orEmpty().mapNotNull {
            val parts = it.split(SEPARATOR)
            if (parts.size == 3 && parts[0].isNotEmpty()) BlockedSong(parts[0], parts[1], parts[2]) else null
        }.sortedBy { it.title.lowercase() }
    }
}

class SettingsDataStore(private val context: Context) {
    private object Keys {
        val AUDIO_QUALITY = stringPreferencesKey("audio_quality")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val NORMALIZE_VOLUME = booleanPreferencesKey("normalize_volume")
        val PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
        val EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        val EQ_PRESET = intPreferencesKey("eq_preset")
        val BASS_BOOST = intPreferencesKey("bass_boost")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLORS = booleanPreferencesKey("dynamic_colors")
        val ALBUM_ART_TINT = booleanPreferencesKey("album_art_tint")
        val COMPACT_MODE = booleanPreferencesKey("compact_mode")
        val HAPTIC_FEEDBACK = booleanPreferencesKey("haptic_feedback")
        val PLAYER_LAYOUT = stringPreferencesKey("player_layout")
        val CACHE_LIMIT_MB = intPreferencesKey("cache_limit_mb")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val LYRICS_OFFSET_MS = longPreferencesKey("lyrics_offset_ms")
        val AI_ENDPOINT = stringPreferencesKey("ai_endpoint")
        val AI_MODEL = stringPreferencesKey("ai_model")
        val ACCENT_MODE = stringPreferencesKey("accent_mode")
        val CUSTOM_ACCENT = intPreferencesKey("custom_accent")
        val MOTION = stringPreferencesKey("motion")
        val ARTWORK_BACKDROP = booleanPreferencesKey("artwork_backdrop")
        val ANIMATED_BACKDROP = booleanPreferencesKey("animated_backdrop")
        val GLASS_EFFECTS = booleanPreferencesKey("glass_effects")
        val LOCK_SCREEN_PLAYER = booleanPreferencesKey("lock_screen_player")
        val MUSIC_ISLAND = booleanPreferencesKey("music_island")
        val HIDDEN_HOME_SECTIONS = stringSetPreferencesKey("hidden_home_sections")
        val CONTENT_COUNTRY = stringPreferencesKey("content_country")
        val AUTOPLAY = booleanPreferencesKey("autoplay")
        val SKIP_SILENCE = booleanPreferencesKey("skip_silence")
        val RESUME_LONG = booleanPreferencesKey("resume_long_tracks")
        val FADE_SECONDS = intPreferencesKey("fade_seconds")
        val CROSSFADE_SECONDS = intPreferencesKey("crossfade_seconds")
        val CUSTOM_EQ = stringPreferencesKey("custom_eq")
        val BALANCE = floatPreferencesKey("balance")
        val MONO = booleanPreferencesKey("mono_audio")
        val CROSSFEED = floatPreferencesKey("crossfeed")
        val REVERB = stringPreferencesKey("reverb")
        val LIMITER = booleanPreferencesKey("limiter")
        val LYRICS_SIZE = stringPreferencesKey("lyrics_size")
        val ROMANIZE = booleanPreferencesKey("romanize_lyrics")
        val LYRICS_LANGUAGE = stringPreferencesKey("lyrics_language")
        val HISTORY_PAUSED = booleanPreferencesKey("history_paused")
        val HIDDEN_SONGS = stringSetPreferencesKey("hidden_songs")
        val DISLIKED_SONGS = stringSetPreferencesKey("disliked_songs")

        /** Every setting with the type it must have. A wrong type would crash each later start. */
        val types: Map<String, (Any) -> Boolean> = buildMap {
            listOf(AUDIO_QUALITY, THEME_MODE, PLAYER_LAYOUT, AI_ENDPOINT, AI_MODEL, ACCENT_MODE, MOTION, CONTENT_COUNTRY, CUSTOM_EQ, REVERB, LYRICS_SIZE, LYRICS_LANGUAGE).forEach { put(it.name) { v -> v is String } }
            listOf(WIFI_ONLY, NORMALIZE_VOLUME, EQ_ENABLED, DYNAMIC_COLORS, ALBUM_ART_TINT, COMPACT_MODE, HAPTIC_FEEDBACK, NOTIFICATIONS_ENABLED, ARTWORK_BACKDROP, ANIMATED_BACKDROP, GLASS_EFFECTS, LOCK_SCREEN_PLAYER, MUSIC_ISLAND, AUTOPLAY, SKIP_SILENCE, RESUME_LONG, MONO, LIMITER, ROMANIZE, HISTORY_PAUSED).forEach { put(it.name) { v -> v is Boolean } }
            listOf(PLAYBACK_SPEED, BALANCE, CROSSFEED).forEach { put(it.name) { v -> v is Float } }
            listOf(EQ_PRESET, BASS_BOOST, CACHE_LIMIT_MB, CUSTOM_ACCENT, FADE_SECONDS, CROSSFADE_SECONDS).forEach { put(it.name) { v -> v is Int } }
            listOf(LYRICS_OFFSET_MS).forEach { put(it.name) { v -> v is Long } }
            listOf(HIDDEN_HOME_SECTIONS, HIDDEN_SONGS, DISLIKED_SONGS).forEach { put(it.name) { v -> v is Set<*> } }
        }
    }

    val settings: Flow<AppSettings> = context.settingsDataStore.data.map { p ->
        AppSettings(
            audioQuality = enumOrDefault(p[Keys.AUDIO_QUALITY], AudioQuality.AUTO),
            wifiOnlyStreaming = p[Keys.WIFI_ONLY] ?: false,
            normalizeVolume = p[Keys.NORMALIZE_VOLUME] ?: true,
            playbackSpeed = (p[Keys.PLAYBACK_SPEED] ?: 1.0f).coerceIn(0.5f, 2.0f),
            equalizerEnabled = p[Keys.EQ_ENABLED] ?: false,
            equalizerPreset = p[Keys.EQ_PRESET] ?: 0,
            bassBoostStrength = (p[Keys.BASS_BOOST] ?: 0).coerceIn(0, 1000),
            themeMode = enumOrDefault(p[Keys.THEME_MODE], ThemeMode.DARK),
            accentMode = enumOrDefault(
                p[Keys.ACCENT_MODE],
                legacyAccentMode(p[Keys.DYNAMIC_COLORS] ?: false, p[Keys.ALBUM_ART_TINT] ?: true)
            ),
            customAccent = p[Keys.CUSTOM_ACCENT] ?: DEFAULT_ACCENT,
            motion = enumOrDefault(p[Keys.MOTION], MotionPreference.SYSTEM),
            artworkBackdrop = p[Keys.ARTWORK_BACKDROP] ?: true,
            animatedBackdrop = p[Keys.ANIMATED_BACKDROP] ?: true,
            glassEffects = p[Keys.GLASS_EFFECTS] ?: true,
            lockScreenPlayer = p[Keys.LOCK_SCREEN_PLAYER] ?: false,
            musicIsland = p[Keys.MUSIC_ISLAND] ?: false,
            compactMode = p[Keys.COMPACT_MODE] ?: false,
            hapticFeedback = p[Keys.HAPTIC_FEEDBACK] ?: true,
            playerLayout = enumOrDefault(p[Keys.PLAYER_LAYOUT], PlayerLayout.STANDARD),
            cacheLimitMb = p[Keys.CACHE_LIMIT_MB] ?: 256,
            notificationsEnabled = p[Keys.NOTIFICATIONS_ENABLED] ?: true,
            lyricsOffsetMs = p[Keys.LYRICS_OFFSET_MS] ?: 0L,
            aiEndpoint = p[Keys.AI_ENDPOINT] ?: "https://api.openai.com/v1/chat/completions",
            aiModel = p[Keys.AI_MODEL] ?: "gpt-4o-mini",
            hiddenHomeSections = p[Keys.HIDDEN_HOME_SECTIONS] ?: emptySet(),
            contentCountry = p[Keys.CONTENT_COUNTRY] ?: "US",
            autoplay = p[Keys.AUTOPLAY] ?: true,
            skipSilence = p[Keys.SKIP_SILENCE] ?: false,
            resumeLongTracks = p[Keys.RESUME_LONG] ?: true,
            fadeSeconds = (p[Keys.FADE_SECONDS] ?: 0).coerceIn(0, 8),
            crossfadeSeconds = (p[Keys.CROSSFADE_SECONDS] ?: 0).coerceIn(0, 12),
            customEqGains = decodeGains(p[Keys.CUSTOM_EQ]),
            balance = (p[Keys.BALANCE] ?: 0f).coerceIn(-1f, 1f),
            monoAudio = p[Keys.MONO] ?: false,
            crossfeed = (p[Keys.CROSSFEED] ?: 0f).coerceIn(0f, 1f),
            reverb = enumOrDefault(p[Keys.REVERB], ReverbPreset.OFF),
            limiter = p[Keys.LIMITER] ?: true,
            lyricsSize = enumOrDefault(p[Keys.LYRICS_SIZE], LyricsSize.MEDIUM),
            romanizeLyrics = p[Keys.ROMANIZE] ?: false,
            lyricsLanguage = p[Keys.LYRICS_LANGUAGE] ?: "English",
            historyPaused = p[Keys.HISTORY_PAUSED] ?: false,
            hiddenSongs = BlockedSong.decodeAll(p[Keys.HIDDEN_SONGS]),
            dislikedSongs = BlockedSong.decodeAll(p[Keys.DISLIKED_SONGS])
        )
    }

    /** All stored settings by name, for a backup. */
    suspend fun export(): Map<String, Any> =
        context.settingsDataStore.data.first().asMap().entries.filter { it.key.name in Keys.types }.associate { it.key.name to it.value }

    /** Takes over settings from a backup. Unknown names and wrong types are left out. */
    suspend fun import(saved: Map<String, Any>) {
        val usable = saved.filter { (name, value) -> Keys.types[name]?.invoke(value) == true }
        context.settingsDataStore.edit { prefs ->
            for ((name, value) in usable) when (value) {
                is Boolean -> prefs[booleanPreferencesKey(name)] = value
                is Int -> prefs[intPreferencesKey(name)] = value
                is Long -> prefs[longPreferencesKey(name)] = value
                is Float -> if (value.isFinite()) prefs[floatPreferencesKey(name)] = value
                is String -> prefs[stringPreferencesKey(name)] = value
                // Hidden and disliked songs on this phone stay hidden too.
                is Set<*> -> stringSetPreferencesKey(name).let { key -> prefs[key] = prefs[key].orEmpty() + value.filterIsInstance<String>() }
            }
        }
        (usable[Keys.CACHE_LIMIT_MB.name] as? Int)?.let { app.aeri.mobile.audio.MediaCacheProvider.persistLimitMb(context, it) }
    }

    suspend fun update(transform: suspend (MutableSettings) -> Unit) {
        var newCacheLimitMb: Int? = null
        context.settingsDataStore.edit { prefs ->
            val mutable = MutableSettings(prefs)
            transform(mutable)
            newCacheLimitMb = mutable.pendingCacheLimitMb
        }
        newCacheLimitMb?.let { mb ->
            app.aeri.mobile.audio.MediaCacheProvider.persistLimitMb(context, mb)
        }
    }

    class MutableSettings(private val prefs: androidx.datastore.preferences.core.MutablePreferences) {
        internal var pendingCacheLimitMb: Int? = null
        fun setAudioQuality(q: AudioQuality) { prefs[Keys.AUDIO_QUALITY] = q.name }
        fun setWifiOnly(v: Boolean) { prefs[Keys.WIFI_ONLY] = v }
        fun setNormalizeVolume(v: Boolean) { prefs[Keys.NORMALIZE_VOLUME] = v }
        fun setPlaybackSpeed(v: Float) { prefs[Keys.PLAYBACK_SPEED] = v.coerceIn(0.5f, 2.0f) }
        fun setEqualizerEnabled(v: Boolean) { prefs[Keys.EQ_ENABLED] = v }
        fun setEqualizerPreset(v: Int) { prefs[Keys.EQ_PRESET] = v }
        fun setBassBoost(v: Int) { prefs[Keys.BASS_BOOST] = v.coerceIn(0, 1000) }
        fun setThemeMode(v: ThemeMode) { prefs[Keys.THEME_MODE] = v.name }
        fun setAccentMode(v: AccentMode) { prefs[Keys.ACCENT_MODE] = v.name }
        fun setCustomAccent(v: Int) { prefs[Keys.CUSTOM_ACCENT] = v }
        fun setMotion(v: MotionPreference) { prefs[Keys.MOTION] = v.name }
        fun setArtworkBackdrop(v: Boolean) { prefs[Keys.ARTWORK_BACKDROP] = v }
        fun setAnimatedBackdrop(v: Boolean) { prefs[Keys.ANIMATED_BACKDROP] = v }
        fun setGlassEffects(v: Boolean) { prefs[Keys.GLASS_EFFECTS] = v }
        fun setLockScreenPlayer(v: Boolean) { prefs[Keys.LOCK_SCREEN_PLAYER] = v }
        fun setMusicIsland(v: Boolean) { prefs[Keys.MUSIC_ISLAND] = v }
        fun setHomeSectionHidden(id: String, hidden: Boolean) {
            val current = prefs[Keys.HIDDEN_HOME_SECTIONS] ?: emptySet()
            prefs[Keys.HIDDEN_HOME_SECTIONS] = if (hidden) current + id else current - id
        }
        fun setContentCountry(v: String) { prefs[Keys.CONTENT_COUNTRY] = v }
        fun setAutoplay(v: Boolean) { prefs[Keys.AUTOPLAY] = v }
        fun setSkipSilence(v: Boolean) { prefs[Keys.SKIP_SILENCE] = v }
        fun setResumeLongTracks(v: Boolean) { prefs[Keys.RESUME_LONG] = v }
        // Fading out and overlapping are two answers to the same question, so only one can be on.
        fun setFadeSeconds(v: Int) {
            prefs[Keys.FADE_SECONDS] = v.coerceIn(0, 8)
            if (v > 0) prefs[Keys.CROSSFADE_SECONDS] = 0
        }
        fun setCrossfadeSeconds(v: Int) {
            prefs[Keys.CROSSFADE_SECONDS] = v.coerceIn(0, 12)
            if (v > 0) prefs[Keys.FADE_SECONDS] = 0
        }
        fun setCustomEqGains(v: List<Float>) { prefs[Keys.CUSTOM_EQ] = v.joinToString(",") }
        fun setBalance(v: Float) { prefs[Keys.BALANCE] = v.coerceIn(-1f, 1f) }
        fun setMonoAudio(v: Boolean) { prefs[Keys.MONO] = v }
        fun setCrossfeed(v: Float) { prefs[Keys.CROSSFEED] = v.coerceIn(0f, 1f) }
        fun setReverb(v: ReverbPreset) { prefs[Keys.REVERB] = v.name }
        fun setLimiter(v: Boolean) { prefs[Keys.LIMITER] = v }
        fun setLyricsSize(v: LyricsSize) { prefs[Keys.LYRICS_SIZE] = v.name }
        fun setRomanizeLyrics(v: Boolean) { prefs[Keys.ROMANIZE] = v }
        fun setLyricsLanguage(v: String) { prefs[Keys.LYRICS_LANGUAGE] = v }
        fun setHistoryPaused(v: Boolean) { prefs[Keys.HISTORY_PAUSED] = v }
        fun setHidden(song: BlockedSong, on: Boolean) = setListed(Keys.HIDDEN_SONGS, song, on)
        fun setDisliked(song: BlockedSong, on: Boolean) = setListed(Keys.DISLIKED_SONGS, song, on)
        private fun setListed(key: Preferences.Key<Set<String>>, song: BlockedSong, on: Boolean) {
            val others = BlockedSong.decodeAll(prefs[key]).filter { it.id != song.id }
            prefs[key] = (if (on) others + song else others).mapTo(HashSet()) { it.encode() }
        }
        fun setCompactMode(v: Boolean) { prefs[Keys.COMPACT_MODE] = v }
        fun setHapticFeedback(v: Boolean) { prefs[Keys.HAPTIC_FEEDBACK] = v }
        fun setPlayerLayout(v: PlayerLayout) { prefs[Keys.PLAYER_LAYOUT] = v.name }
        fun setCacheLimitMb(v: Int) {
            val clamped = v.coerceIn(64, 2048)
            prefs[Keys.CACHE_LIMIT_MB] = clamped
            pendingCacheLimitMb = clamped
        }
        fun setNotificationsEnabled(v: Boolean) { prefs[Keys.NOTIFICATIONS_ENABLED] = v }
        fun setLyricsOffsetMs(v: Long) { prefs[Keys.LYRICS_OFFSET_MS] = v }
        fun setAiEndpoint(v: String) { prefs[Keys.AI_ENDPOINT] = v }
        fun setAiModel(v: String) { prefs[Keys.AI_MODEL] = v }
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, default: T): T {
        if (raw == null) return default
        return try {
            enumValueOf<T>(raw)
        } catch (_: Exception) {
            default
        }
    }
}

/** v0.1.0 stored two switches instead of one accent choice. */
internal fun legacyAccentMode(dynamicColors: Boolean, albumArtTint: Boolean): AccentMode = when {
    dynamicColors -> AccentMode.SYSTEM
    albumArtTint -> AccentMode.ALBUM_ART
    else -> AccentMode.CUSTOM
}

internal fun decodeGains(raw: String?): List<Float> {
    val parsed = raw?.split(',')?.mapNotNull { it.toFloatOrNull() }.orEmpty()
    return List(10) { parsed.getOrElse(it) { 0f }.coerceIn(-12f, 12f) }
}
