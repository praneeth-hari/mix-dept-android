package app.aeri.mobile.audio

import app.aeri.mobile.audio.dsp.EqBands
import app.aeri.mobile.audio.dsp.SoundConfig
import app.aeri.mobile.data.AppSettings
import app.aeri.mobile.data.TrackPreferenceEntity

/** Ids 0 to 4 are stored by v0.1.0 and must keep their meaning. Gains run from 31 Hz to 16 kHz. */
enum class EqPreset(val id: Int, val label: String, private vararg val gains: Int) {
    NORMAL(0, "Flat", 0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
    FLAT(1, "Flat", 0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
    BASS_BOOST(2, "Bass boost", 6, 6, 5, 3, 1, 0, 0, 0, 0, 0),
    VOCAL(3, "Vocal", -3, -3, -2, 0, 2, 4, 4, 3, 1, 0),
    TREBLE(4, "Treble boost", 0, 0, 0, 0, 0, 1, 2, 4, 6, 6),
    ROCK(5, "Rock", 4, 4, 3, 1, -1, -1, 1, 3, 4, 4),
    POP(6, "Pop", -1, 0, 1, 3, 4, 3, 1, 0, 0, -1),
    ELECTRONIC(7, "Electronic", 5, 5, 3, 0, -2, 0, 1, 2, 4, 5),
    ACOUSTIC(8, "Acoustic", 3, 3, 2, 1, 1, 1, 2, 3, 3, 2),
    CLASSICAL(9, "Classical", 3, 2, 1, 0, 0, 0, -1, 1, 2, 3),
    LATE_NIGHT(10, "Late Night", -5, -4, -2, 0, 1, 2, 2, 1, -1, -3),
    CUSTOM(99, "Custom", 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);

    val gainsDb: List<Float> get() = gains.map { it.toFloat() }

    companion object {
        /** FLAT duplicates NORMAL and exists only so stored settings still load. */
        val selectable: List<EqPreset> = entries - FLAT
        fun fromId(id: Int): EqPreset = entries.firstOrNull { it.id == id } ?: NORMAL
    }
}

object SoundMapper {
    const val MAX_BASS_DB = 9f

    /** Turns saved settings, one track's overrides and its measured loudness into a signal chain. */
    fun toConfig(settings: AppSettings, track: TrackPreferenceEntity?, loudnessDb: Float?): SoundConfig {
        val presetId = track?.eqPreset ?: settings.equalizerPreset.takeIf { settings.equalizerEnabled }
        val gains = when (val preset = presetId?.let(EqPreset::fromId)) {
            null -> emptyList()
            EqPreset.CUSTOM -> settings.customEqGains.map { it.coerceIn(-EqBands.MAX_DB, EqBands.MAX_DB) }
            else -> preset.gainsDb
        }
        return SoundConfig(
            eqGainsDb = gains,
            bassDb = if (settings.equalizerEnabled) settings.bassBoostStrength / 1000f * MAX_BASS_DB else 0f,
            gainDb = normalizationDb(settings.normalizeVolume, loudnessDb) + (track?.gainDb ?: 0f),
            balance = settings.balance,
            mono = settings.monoAudio,
            crossfeed = settings.crossfeed,
            reverb = settings.reverb,
            limiter = settings.limiter
        )
    }

    /** Loudness is relative to the target, so a track at +3 dB is turned down by 3 dB. */
    fun normalizationDb(enabled: Boolean, loudnessDb: Float?): Float =
        if (!enabled || loudnessDb == null) 0f else (-loudnessDb).coerceIn(-12f, 6f)
}
