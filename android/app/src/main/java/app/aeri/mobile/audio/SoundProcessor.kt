package app.aeri.mobile.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import app.aeri.mobile.audio.dsp.SoundChain
import app.aeri.mobile.audio.dsp.SoundConfig
import java.nio.ByteBuffer

/**
 * Runs [SoundChain] inside ExoPlayer's audio pipeline. It does not depend on the phone's own
 * equalizer, so every control behaves the same on every device.
 */
@OptIn(UnstableApi::class)
class SoundProcessor : BaseAudioProcessor() {
    /** Read on the audio thread at the next buffer. */
    @Volatile
    var config = SoundConfig()

    private var applied: SoundConfig? = null
    private var chain: SoundChain? = null
    private var samples = FloatArray(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun onFlush() {
        chain = SoundChain(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        applied = null
    }

    override fun onReset() {
        chain = null
        applied = null
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        val current = config
        val chain = chain
        if (chain == null || current.isNeutral) {
            applied = null
            out.put(inputBuffer)
        } else {
            if (applied !== current) {
                chain.configure(current)
                applied = current
            }
            val count = size / 2
            if (samples.size < count) samples = FloatArray(count)
            for (i in 0 until count) samples[i] = inputBuffer.short / 32768f
            chain.process(samples, count / inputAudioFormat.channelCount)
            for (i in 0 until count) {
                out.putShort((samples[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort())
            }
        }
        out.flip()
    }
}
