package io.github.grapedjuice.ytmrs.player

import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * What the music goes through in the app, as the settings want it: written by the UI, read by
 * the sound chain of every player there is.
 */
class SoundParams(val eq: EqParams = EqParams()) {
    val reverb = ReverbParams()
    val stereo = StereoParams()
}

/** Samples in a buffer, 16-bit or float in the buffer's own byte order; 1 is full scale. A 16-bit sample comes back out as it was. */
internal object Pcm {
    fun get(from: ByteBuffer, float: Boolean): Float = if (float) from.getFloat() else from.getShort() / 32768f

    fun put(to: ByteBuffer, sample: Float, float: Boolean) {
        if (float) to.putFloat(sample) else to.putShort((sample * 32768f).roundToInt().coerceIn(-32768, 32767).toShort())
    }
}

/**
 * One player's sound: the equalizer, the reverb, the two sides ([Stereo]) and the [Limiter], in
 * the desktop's order, a frame at a time and in float in between, so nothing clips on the way.
 * With every effect off the music is copied through as it is, bit for bit. All of it is made
 * here, once per stream: nothing is allocated while it plays.
 */
class SoundChain(params: SoundParams, rate: Int, private val channels: Int, private val float: Boolean) {
    private val eq = Eq(params.eq, rate, channels)
    private val reverb = Reverb(params.reverb, rate)
    private val stereo = Stereo(params.stereo, rate)
    private val limiter = Limiter(rate, channels)
    private val frame = FloatArray(channels)
    private val frameSize = channels * (if (float) 4 else 2)

    /** Every effect is off and done. */
    val idle: Boolean get() = eq.idle && reverb.idle && (channels < 2 || stereo.idle) && limiter.idle

    /** The most bytes [process] writes for [size] of them, and [drain] for none. */
    fun room(size: Int): Int = size + limiter.lookahead * frameSize

    /** The whole frames of [input] through the effects into [output], the last couple of milliseconds held back for later. */
    fun process(input: ByteBuffer, output: ByteBuffer) {
        if (idle && input.remaining() / frameSize > limiter.lookahead) return limiter.pass(input, output, float)
        while (input.remaining() >= frameSize) {
            for (c in 0 until channels) frame[c] = Pcm.get(input, float)
            if (limiter.process(frame, effects())) put(output)
        }
    }

    /** What is still held back, once the music has ended. */
    fun drain(output: ByteBuffer) {
        while (limiter.drain(frame)) put(output)
    }

    /** The music jumped somewhere else: what is held back is not heard. The effects ring on. */
    fun jump() = limiter.drop()

    /** The frame through each effect that is on. True when it may be past full scale now. */
    private fun effects(): Boolean {
        var loud = false
        if (!eq.idle) {
            for (c in 0 until channels) frame[c] = eq.process(frame[c], c)
            loud = eq.active
        }
        // A broken sample would stay in the effects for good.
        for (c in 0 until channels) if (!frame[c].isFinite()) frame[c] = 0f
        if (!reverb.idle && reverb.process(frame)) loud = true
        if (channels > 1 && !stereo.idle) {
            stereo.process(frame)
            if (stereo.boosts) loud = true
        }
        return loud
    }

    private fun put(output: ByteBuffer) {
        for (c in 0 until channels) Pcm.put(output, frame[c], float)
    }
}
