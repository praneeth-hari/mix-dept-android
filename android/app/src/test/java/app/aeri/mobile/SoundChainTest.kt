package app.aeri.mobile

import app.aeri.mobile.audio.EqPreset
import app.aeri.mobile.audio.SoundMapper
import app.aeri.mobile.audio.dsp.ReverbPreset
import app.aeri.mobile.audio.dsp.SoundChain
import app.aeri.mobile.audio.dsp.SoundConfig
import app.aeri.mobile.data.AppSettings
import app.aeri.mobile.data.TrackPreferenceEntity
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class SoundChainTest {
    private val rate = 48_000

    private fun tone(hz: Double, level: Float, seconds: Double = 0.5, right: Float = level): FloatArray {
        val frames = (rate * seconds).toInt()
        return FloatArray(frames * 2) { i ->
            val s = sin(2 * PI * hz * (i / 2) / rate).toFloat()
            s * if (i % 2 == 0) level else right
        }
    }

    private fun run(config: SoundConfig, input: FloatArray): FloatArray =
        input.copyOf().also { SoundChain(rate, 2).apply { configure(config) }.process(it, it.size / 2) }

    /** Level of one channel over the second half, after filters have settled. */
    private fun rms(x: FloatArray, channel: Int = 0): Double {
        val from = x.size / 4 * 2
        var sum = 0.0
        var n = 0
        for (i in from + channel until x.size step 2) { sum += x[i] * x[i]; n++ }
        return sqrt(sum / n)
    }

    private fun changeDb(config: SoundConfig, hz: Double) = tone(hz, 0.1f).let { 20 * log10(rms(run(config, it)) / rms(it)) }

    private fun bands(vararg set: Pair<Int, Float>) = List(10) { i -> set.toMap()[i] ?: 0f }

    @Test
    fun neutralSettingsLeaveAudioUntouched() {
        val x = tone(440.0, 0.8f)
        assertArrayEquals(x, run(SoundConfig(), x), 0f)
    }

    @Test
    fun aBandChangesItsOwnFrequencyByTheRequestedAmount() {
        val config = SoundConfig(eqGainsDb = bands(5 to 6f))
        assertEquals(6.0, changeDb(config, 1_000.0), 0.2)
        assertEquals(0.0, changeDb(config, 60.0), 0.3)
        assertEquals(-9.0, changeDb(SoundConfig(eqGainsDb = bands(2 to -9f)), 125.0), 0.2)
    }

    @Test
    fun bassShelfLiftsLowsOnly() {
        assertEquals(9.0, changeDb(SoundConfig(bassDb = 9f), 30.0), 0.6)
        assertEquals(0.0, changeDb(SoundConfig(bassDb = 9f), 4_000.0), 0.2)
    }

    @Test
    fun limiterStopsBoostsFromClipping() {
        val loud = run(SoundConfig(gainDb = 12f), tone(200.0, 0.9f))
        assertTrue(loud.maxOf { abs(it) } <= SoundChain.CEILING + 1e-4f)
        val free = run(SoundConfig(gainDb = 12f, limiter = false), tone(200.0, 0.9f))
        assertTrue(free.maxOf { abs(it) } > 3f)
    }

    @Test
    fun monoBalanceAndCrossfeedMoveChannels() {
        val leftOnly = tone(300.0, 0.5f, right = 0f)
        val mono = run(SoundConfig(mono = true), leftOnly)
        assertEquals(rms(mono, 0), rms(mono, 1), 1e-6)
        assertEquals(0.0, rms(run(SoundConfig(balance = 1f), tone(300.0, 0.5f)), 0), 1e-6)
        val crossed = run(SoundConfig(crossfeed = 1f), leftOnly)
        assertTrue(rms(crossed, 1) > 0.02)
        assertTrue(rms(crossed, 0) > rms(crossed, 1))
    }

    @Test
    fun everyReverbRingsOutAndFades() {
        for (preset in ReverbPreset.entries - ReverbPreset.OFF) {
            val x = FloatArray(rate * 2 * 4).also { it[0] = 0.9f; it[1] = 0.9f }
            val y = run(SoundConfig(reverb = preset), x)
            val early = y.slice(rate / 5..rate / 2).maxOf { abs(it) }
            val late = y.takeLast(rate / 2).maxOf { abs(it) }
            assertTrue("$preset has a tail", early > 1e-4f)
            assertTrue("$preset dies away", late < early / 10)
        }
    }

    @Test
    fun storedPresetIdsKeepTheirMeaning() {
        assertEquals(listOf(0, 1, 2, 3, 4), listOf(EqPreset.NORMAL, EqPreset.FLAT, EqPreset.BASS_BOOST, EqPreset.VOCAL, EqPreset.TREBLE).map { it.id })
        assertTrue(EqPreset.entries.all { it.gainsDb.size == 10 })
        assertEquals(EqPreset.entries.size, EqPreset.entries.map { it.id }.toSet().size)
        assertEquals(EqPreset.NORMAL, EqPreset.fromId(1234))
    }

    @Test
    fun songSettingsOverrideAppSettings() {
        val app = AppSettings(equalizerEnabled = false, normalizeVolume = true)
        val plain = SoundMapper.toConfig(app, null, 4f)
        assertTrue(plain.eqGainsDb.isEmpty())
        assertEquals(-4f, plain.gainDb)
        val own = SoundMapper.toConfig(app, TrackPreferenceEntity("t", gainDb = 3f, eqPreset = EqPreset.ROCK.id), 4f)
        assertEquals(EqPreset.ROCK.gainsDb, own.eqGainsDb)
        assertEquals(-1f, own.gainDb)
        assertEquals("quiet songs are lifted, within reason", 6f, SoundMapper.normalizationDb(true, -20f))
        assertEquals(0f, SoundMapper.normalizationDb(false, 8f))
    }
}
