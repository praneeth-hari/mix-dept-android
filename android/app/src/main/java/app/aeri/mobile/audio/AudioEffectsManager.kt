package app.aeri.mobile.audio

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import kotlin.math.roundToInt

enum class EqPreset(val id: Int, val label: String) {
    NORMAL(0, "Normal"),
    FLAT(1, "Flat"),
    BASS_BOOST(2, "Bass Boost"),
    VOCAL(3, "Vocal"),
    TREBLE(4, "Treble");

    companion object {
        fun fromId(id: Int): EqPreset = entries.firstOrNull { it.id == id } ?: NORMAL
    }
}

class AudioEffectsManager {
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var attachedSessionId: Int = 0

    var isEqualizerSupported: Boolean = false
        private set
    var isBassBoostSupported: Boolean = false
        private set

    fun attach(audioSessionId: Int) {
        if (audioSessionId <= 0 || audioSessionId == attachedSessionId) return
        release()
        attachedSessionId = audioSessionId

        try {
            equalizer = Equalizer(0, audioSessionId)
            isEqualizerSupported = (equalizer?.numberOfBands ?: 0) > 0
        } catch (_: Exception) {
            equalizer = null
            isEqualizerSupported = false
        }

        try {
            bassBoost = BassBoost(0, audioSessionId)
            isBassBoostSupported = bassBoost?.strengthSupported == true
        } catch (_: Exception) {
            bassBoost = null
            isBassBoostSupported = false
        }

        try {
            loudnessEnhancer = LoudnessEnhancer(audioSessionId)
        } catch (_: Exception) {
            loudnessEnhancer = null
        }
    }

    fun applyEqualizer(enabled: Boolean, presetId: Int) {
        val eq = equalizer ?: return
        try {
            eq.enabled = enabled
            if (!enabled) return

            val bands = eq.numberOfBands.toInt()
            if (bands <= 0) return
            val range = eq.bandLevelRange
            val minLv = range[0].toInt()
            val maxLv = range[1].toInt()
            val preset = EqPreset.fromId(presetId)

            for (b in 0 until bands) {
                val freqHz = eq.getCenterFreq(b.toShort()) / 1000
                val targetRatio = when (preset) {
                    EqPreset.NORMAL -> 0.0f
                    EqPreset.FLAT -> 0.0f
                    EqPreset.BASS_BOOST -> if (freqHz <= 250) 0.7f else if (freqHz <= 600) 0.2f else 0.0f
                    EqPreset.VOCAL -> if (freqHz in 500..4000) 0.55f else -0.15f
                    EqPreset.TREBLE -> if (freqHz >= 3000) 0.65f else 0.0f
                }
                val level = if (targetRatio >= 0f) {
                    (targetRatio * maxLv).roundToInt()
                } else {
                    ((-targetRatio) * minLv).roundToInt()
                }.coerceIn(minLv, maxLv).toShort()
                eq.setBandLevel(b.toShort(), level)
            }
        } catch (_: Exception) {
        }
    }

    fun applyBassBoost(enabled: Boolean, strength: Int) {
        val bb = bassBoost ?: return
        try {
            bb.enabled = enabled && strength > 0
            if (bb.strengthSupported && strength > 0) {
                bb.setStrength(strength.coerceIn(0, 1000).toShort())
            }
        } catch (_: Exception) {
        }
    }

    fun applyLoudnessNormalization(enabled: Boolean, loudnessDb: Float?) {
        val le = loudnessEnhancer ?: return
        try {
            if (!enabled || loudnessDb == null) {
                le.enabled = false
                return
            }
            val gainMb = ((-loudnessDb) * 100f).roundToInt().coerceIn(0, 800)
            le.setTargetGain(gainMb)
            le.enabled = gainMb > 0
        } catch (_: Exception) {
        }
    }

    fun release() {
        try { equalizer?.release() } catch (_: Exception) {}
        try { bassBoost?.release() } catch (_: Exception) {}
        try { loudnessEnhancer?.release() } catch (_: Exception) {}
        equalizer = null
        bassBoost = null
        loudnessEnhancer = null
        attachedSessionId = 0
        isEqualizerSupported = false
        isBassBoostSupported = false
    }
}
