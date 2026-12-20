package io.github.grapedjuice.ytmrs.player

import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max

/** Runs interleaved PCM through an [Eq]: 16-bit and float, in native byte order. */
object EqPcm {
    /**
     * Every 16-bit sample of [input] through [eq] into [output] (which has the room). Past full
     * scale a sample is held at it. Returns the loudest sample before that, 1 being full scale.
     */
    fun process16(eq: Eq, input: ByteBuffer, output: ByteBuffer, channels: Int): Float {
        var peak = 0f
        var ch = 0
        while (input.remaining() >= 2) {
            val y = eq.process(input.getShort() / 32768f, ch)
            peak = max(peak, abs(y))
            output.putShort((y * 32768f).coerceIn(-32768f, 32767f).toInt().toShort())
            if (++ch == channels) ch = 0
        }
        return peak
    }

    /** Every float sample of [input] through [eq] into [output]. Returns the loudest one. */
    fun processFloat(eq: Eq, input: ByteBuffer, output: ByteBuffer, channels: Int): Float {
        var peak = 0f
        var ch = 0
        while (input.remaining() >= 4) {
            val y = eq.process(input.getFloat(), ch)
            peak = max(peak, abs(y))
            output.putFloat(y)
            if (++ch == channels) ch = 0
        }
        return peak
    }
}

/**
 * The equalizer in the player's audio chain, before silence skipping and the speed change. It
 * is always in the chain (so switching it on or off needs no reconfiguring, which would cut
 * the sound); flat or off, [Eq] hands the samples through as they are.
 */
@UnstableApi
class EqAudioProcessor(private val params: EqParams) : BaseAudioProcessor() {
    private var eq: Eq? = null
    private var rate = 0
    private var channels = 2
    private var float = false

    // Debug builds: the loudest sample of the last few seconds, to check Prevent clipping by.
    private var peak = 0f
    private var peakAt = 0L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        val f = inputAudioFormat
        if (f == AudioProcessor.AudioFormat.NOT_SET) return
        // A new stream (or another rate) starts at the settings; a seek keeps the filters as they are.
        val e = eq
        if (e == null || channels != f.channelCount || rate != f.sampleRate) {
            eq = Eq(params, f.sampleRate, f.channelCount)
            rate = f.sampleRate
            channels = f.channelCount
        }
        float = f.encoding == C.ENCODING_PCM_FLOAT
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        val e = eq
        if (e == null) {
            out.put(inputBuffer)
        } else {
            val p = if (float) EqPcm.processFloat(e, inputBuffer, out, channels) else EqPcm.process16(e, inputBuffer, out, channels)
            // Whatever is left of a frame cut short goes through as it is.
            if (inputBuffer.hasRemaining()) out.put(inputBuffer)
            if (BuildConfig.DEBUG) notePeak(p, e.active)
        }
        out.flip()
    }

    private fun notePeak(p: Float, active: Boolean) {
        peak = max(peak, p)
        val now = SystemClock.elapsedRealtime()
        if (now - peakAt < PEAK_LOG_MS) return
        if (active) Log.d(TAG, "eq peak %.2f dBFS%s".format(20f * log10(peak.coerceAtLeast(1e-6f)), if (peak > 1f) " (over full scale)" else ""))
        peak = 0f
        peakAt = now
    }

    override fun onReset() {
        eq = null
        rate = 0
    }

    private companion object {
        const val TAG = "YtmEq"
        const val PEAK_LOG_MS = 3000L
    }
}
