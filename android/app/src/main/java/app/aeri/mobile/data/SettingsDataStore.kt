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
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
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

data class AppSettings(
    val audioQuality: AudioQuality = AudioQuality.AUTO,
    val wifiOnlyStreaming: Boolean = false,
    val normalizeVolume: Boolean = true,
    val playbackSpeed: Float = 1.0f,
    val equalizerEnabled: Boolean = false,
    val equalizerPreset: Int = 0,
    val bassBoostStrength: Int = 0,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val dynamicColors: Boolean = false,
    val albumArtTint: Boolean = true,
    val compactMode: Boolean = false,
    val hapticFeedback: Boolean = true,
    val playerLayout: PlayerLayout = PlayerLayout.STANDARD,
    val cacheLimitMb: Int = 256,
    val notificationsEnabled: Boolean = true,
    val lyricsOffsetMs: Long = 0L,
    val aiEndpoint: String = "https://api.openai.com/v1/chat/completions",
    val aiModel: String = "gpt-4o-mini"
)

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
            dynamicColors = p[Keys.DYNAMIC_COLORS] ?: false,
            albumArtTint = p[Keys.ALBUM_ART_TINT] ?: true,
            compactMode = p[Keys.COMPACT_MODE] ?: false,
            hapticFeedback = p[Keys.HAPTIC_FEEDBACK] ?: true,
            playerLayout = enumOrDefault(p[Keys.PLAYER_LAYOUT], PlayerLayout.STANDARD),
            cacheLimitMb = p[Keys.CACHE_LIMIT_MB] ?: 256,
            notificationsEnabled = p[Keys.NOTIFICATIONS_ENABLED] ?: true,
            lyricsOffsetMs = p[Keys.LYRICS_OFFSET_MS] ?: 0L,
            aiEndpoint = p[Keys.AI_ENDPOINT] ?: "https://api.openai.com/v1/chat/completions",
            aiModel = p[Keys.AI_MODEL] ?: "gpt-4o-mini"
        )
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
        fun setDynamicColors(v: Boolean) { prefs[Keys.DYNAMIC_COLORS] = v }
        fun setAlbumArtTint(v: Boolean) { prefs[Keys.ALBUM_ART_TINT] = v }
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
