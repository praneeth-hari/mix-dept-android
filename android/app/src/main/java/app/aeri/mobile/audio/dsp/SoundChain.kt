package app.aeri.mobile.audio.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

fun dbToGain(db: Float): Float = 10f.pow(db / 20f)

enum class ReverbPreset(val label: String, internal val wet: Float, internal val feedback: Float) {
    OFF("Off", 0f, 0f),
    ROOM("Room", 0.16f, 0.70f),
    STUDIO("Studio", 0.20f, 0.78f),
    HALL("Hall", 0.28f, 0.86f)
}

/** Everything the sound chain does to the signal. The default leaves audio untouched. */
data class SoundConfig(
    val eqGainsDb: List<Float> = emptyList(),
    val bassDb: Float = 0f,
    val gainDb: Float = 0f,
    val balance: Float = 0f,
    val mono: Boolean = false,
    val crossfeed: Float = 0f,
    val reverb: ReverbPreset = ReverbPreset.OFF,
    val limiter: Boolean = true
) {
    val isNeutral: Boolean
        get() = eqGainsDb.all { it == 0f } && bassDb == 0f && gainDb == 0f && balance == 0f &&
            !mono && crossfeed == 0f && reverb == ReverbPreset.OFF
}

object EqBands {
    /** Octave-spaced centre frequencies. */
    val FREQUENCIES = floatArrayOf(31.25f, 62.5f, 125f, 250f, 500f, 1_000f, 2_000f, 4_000f, 8_000f, 16_000f)
    const val MAX_DB = 12f
    /** One octave wide. */
    internal const val Q = 1.41
}

/** Second-order filter using the standard Audio EQ Cookbook formulas. */
internal class Biquad(private val channels: Int) {
    private var b0 = 1.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var a1 = 0.0
    private var a2 = 0.0
    private val z1 = DoubleArray(channels)
    private val z2 = DoubleArray(channels)
    var active = false
        private set

    fun reset() {
        z1.fill(0.0)
        z2.fill(0.0)
    }

    fun bypass() {
        active = false
        reset()
    }

    private fun set(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) {
        this.b0 = b0 / a0
        this.b1 = b1 / a0
        this.b2 = b2 / a0
        this.a1 = a1 / a0
        this.a2 = a2 / a0
        active = true
    }

    fun peaking(sampleRate: Int, frequency: Float, gainDb: Float, q: Double) {
        if (gainDb == 0f || frequency >= sampleRate * 0.49f) return bypass()
        val a = 10.0.pow(gainDb / 40.0)
        val w = 2.0 * PI * frequency / sampleRate
        val alpha = sin(w) / (2.0 * q)
        set(1 + alpha * a, -2 * cos(w), 1 - alpha * a, 1 + alpha / a, -2 * cos(w), 1 - alpha / a)
    }

    fun lowShelf(sampleRate: Int, frequency: Float, gainDb: Float) {
        if (gainDb == 0f) return bypass()
        val a = 10.0.pow(gainDb / 40.0)
        val w = 2.0 * PI * frequency / sampleRate
        val c = cos(w)
        val k = 2.0 * sqrt(a) * (sin(w) / 2.0 * sqrt(2.0))
        set(
            a * ((a + 1) - (a - 1) * c + k),
            2 * a * ((a - 1) - (a + 1) * c),
            a * ((a + 1) - (a - 1) * c - k),
            (a + 1) + (a - 1) * c + k,
            -2 * ((a - 1) + (a + 1) * c),
            (a + 1) + (a - 1) * c - k
        )
    }

    fun process(x: Float, channel: Int): Float {
        val y = b0 * x + z1[channel]
        z1[channel] = b1 * x - a1 * y + z2[channel]
        z2[channel] = b2 * x - a2 * y
        return y.toFloat()
    }
}

/** A small Schroeder reverb: parallel damped combs into two all-pass stages, per ear. */
internal class Reverb(sampleRate: Int) {
    private class Comb(size: Int) {
        private val buffer = FloatArray(size)
        private var index = 0
        private var damped = 0f
        fun next(x: Float, feedback: Float): Float {
            val out = buffer[index]
            damped = out * 0.7f + damped * 0.3f
            buffer[index] = x + damped * feedback
            index = (index + 1) % buffer.size
            return out
        }
        fun clear() { buffer.fill(0f); damped = 0f }
    }

    private class AllPass(size: Int) {
        private val buffer = FloatArray(size)
        private var index = 0
        fun next(x: Float): Float {
            val delayed = buffer[index]
            val out = delayed - 0.5f * x
            buffer[index] = x + 0.5f * out
            index = (index + 1) % buffer.size
            return out
        }
        fun clear() = buffer.fill(0f)
    }

    // Mutually prime-ish delays in milliseconds; the right ear is offset for width.
    private val combs = Array(2) { ear ->
        floatArrayOf(29.7f, 37.1f, 41.1f, 43.7f).map { Comb(((it + ear * 0.53f) * sampleRate / 1000f).toInt()) }
    }
    private val allPasses = Array(2) { ear ->
        floatArrayOf(5.0f, 1.7f).map { AllPass(((it + ear * 0.31f) * sampleRate / 1000f).toInt()) }
    }

    fun next(input: Float, ear: Int, feedback: Float): Float {
        var sum = 0f
        for (c in combs[ear]) sum += c.next(input, feedback)
        var out = sum * 0.25f
        for (a in allPasses[ear]) out = a.next(out)
        return out
    }

    fun clear() {
        combs.forEach { ear -> ear.forEach { it.clear() } }
        allPasses.forEach { ear -> ear.forEach { it.clear() } }
    }
}

/**
 * Processes interleaved float samples in place. Runs on the audio thread, so it allocates only
 * when the configuration changes.
 */
class SoundChain(private val sampleRate: Int, private val channels: Int) {
    private val eq = Array(EqBands.FREQUENCIES.size) { Biquad(channels) }
    private val bass = Biquad(channels)
    private var reverb: Reverb? = null
    private var config = SoundConfig()
    private var gain = 1f
    private var leftGain = 1f
    private var rightGain = 1f
    private var crossLowLeft = 0f
    private var crossLowRight = 0f
    private val crossCoefficient = (1.0 - exp(-2.0 * PI * 700.0 / sampleRate)).toFloat()
    private var limiterGain = 1f
    private val limiterRelease = (1.0 - exp(-1.0 / (0.12 * sampleRate))).toFloat()

    fun configure(next: SoundConfig) {
        config = next
        eq.forEachIndexed { i, band ->
            band.peaking(sampleRate, EqBands.FREQUENCIES[i], next.eqGainsDb.getOrElse(i) { 0f }, EqBands.Q)
        }
        bass.lowShelf(sampleRate, 110f, next.bassDb)
        gain = dbToGain(next.gainDb)
        leftGain = if (next.balance > 0f) 1f - next.balance else 1f
        rightGain = if (next.balance < 0f) 1f + next.balance else 1f
        if (next.reverb == ReverbPreset.OFF) reverb = null
        else if (reverb == null) reverb = Reverb(sampleRate)
    }

    fun reset() {
        eq.forEach { it.reset() }
        bass.reset()
        reverb?.clear()
        crossLowLeft = 0f
        crossLowRight = 0f
        limiterGain = 1f
    }

    fun process(samples: FloatArray, frames: Int) {
        if (config.isNeutral) return
        var i = 0
        repeat(frames) {
            for (c in 0 until channels) {
                var x = samples[i + c] * gain
                for (band in eq) if (band.active) x = band.process(x, c)
                if (bass.active) x = bass.process(x, c)
                samples[i + c] = x
            }
            if (channels == 2) stereo(samples, i)
            if (config.limiter) limit(samples, i)
            i += channels
        }
    }

    private fun stereo(samples: FloatArray, i: Int) {
        var left = samples[i]
        var right = samples[i + 1]
        if (config.mono) {
            left = (left + right) * 0.5f
            right = left
        } else if (config.crossfeed > 0f) {
            // Each ear also gets the other side's low frequencies, as it would from speakers.
            crossLowLeft += crossCoefficient * (left - crossLowLeft)
            crossLowRight += crossCoefficient * (right - crossLowRight)
            val amount = config.crossfeed * 0.45f
            val scale = 1f / (1f + amount)
            val newLeft = (left + crossLowRight * amount) * scale
            right = (right + crossLowLeft * amount) * scale
            left = newLeft
        }
        reverb?.let {
            val input = (left + right) * 0.5f
            left += it.next(input, 0, config.reverb.feedback) * config.reverb.wet
            right += it.next(input, 1, config.reverb.feedback) * config.reverb.wet
        }
        samples[i] = left * leftGain
        samples[i + 1] = right * rightGain
    }

    /** Instant attack, slow release: peaks never pass the ceiling, so boosts cannot clip. */
    private fun limit(samples: FloatArray, i: Int) {
        var peak = 0f
        for (c in 0 until channels) peak = maxOf(peak, abs(samples[i + c]))
        val wanted = if (peak > CEILING) CEILING / peak else 1f
        limiterGain = if (wanted < limiterGain) wanted else limiterGain + (wanted - limiterGain) * limiterRelease
        if (limiterGain < 1f) for (c in 0 until channels) samples[i + c] *= limiterGain
    }

    companion object {
        const val CEILING = 0.98f
    }
}
