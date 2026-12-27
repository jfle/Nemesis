package gr.fletouris.nemesis

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp

/**
 * Folds 5.1/6.1/7.1 sound to stereo with headroom and a peak limiter, so loud effects are turned down for a moment
 * instead of being cut off (heard as crackling "holes" on explosions). Mono and stereo are left alone.
 */
@OptIn(UnstableApi::class)
class StereoDownmix : BaseAudioProcessor() {
    private var channels = 0
    private var limiter = Limiter(48000)

    /** Per-sample peak limiter: cuts at once, recovers slowly; both sides share the gain so the image stays put. */
    class Limiter(sampleRate: Int) {
        private val release = exp(-1.0 / (0.25 * sampleRate)).toFloat()
        private var gain = 1f
        fun gainFor(peak: Float): Float {
            val wanted = if (peak > CEILING) CEILING / peak else 1f
            gain = if (wanted < gain) wanted else wanted - (wanted - gain) * release
            return gain
        }
        fun reset() { gain = 1f }
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount !in 6..8) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        return AudioProcessor.AudioFormat(inputAudioFormat.sampleRate, 2, C.ENCODING_PCM_16BIT)
    }

    override fun onFlush() {
        channels = inputAudioFormat.channelCount
        limiter = Limiter(maxOf(1, inputAudioFormat.sampleRate))
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val frames = inputBuffer.remaining() / (2 * channels)
        if (frames == 0) return
        val out = replaceOutputBuffer(frames * 4).order(ByteOrder.nativeOrder())
        val input = inputBuffer.order(ByteOrder.nativeOrder())
        val frame = FloatArray(channels)
        val stereo = FloatArray(2)
        repeat(frames) {
            for (c in 0 until channels) frame[c] = input.short / 32768f
            mix(frame, stereo)
            val g = limiter.gainFor(maxOf(abs(stereo[0]), abs(stereo[1])))
            out.putShort((stereo[0] * g * 32767f).toInt().toShort())
            out.putShort((stereo[1] * g * 32767f).toInt().toShort())
        }
        out.flip()
    }

    companion object {
        const val CEILING = 0.97f
        private const val MAIN = 0.8f
        private const val SIDE = 0.707f * MAIN
        private const val LFE = 0.5f * MAIN

        /** Android channel order: FL FR FC LFE, then 5.1: BL BR; 6.1: BL BR BC; 7.1: BL BR SL SR. */
        fun mix(f: FloatArray, out: FloatArray) {
            val shared = f[2] * SIDE + f[3] * LFE
            var l = f[0] * MAIN + shared + f[4] * SIDE
            var r = f[1] * MAIN + shared + f[5] * SIDE
            if (f.size == 7) { l += f[6] * SIDE * 0.707f; r += f[6] * SIDE * 0.707f }
            if (f.size == 8) { l += f[6] * SIDE; r += f[7] * SIDE }
            out[0] = l; out[1] = r
        }
    }
}
