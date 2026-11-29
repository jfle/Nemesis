package gr.fletouris.stremioffline

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Passes the sound through untouched while fingerprinting the first minutes of what is actually playing
 * (streams included), so an opening can be recognised on the spot, with nothing downloaded or decoded in advance.
 */
@OptIn(UnstableApi::class)
class IntroTap : BaseAudioProcessor() {
    @Volatile var position = 0L          // media position in ms, kept up to date by the player screen
    @Volatile var enabled = true
    @Volatile private var sink: IntroDetector.Sink? = null
    private var channels = 2
    private var float = false
    @Volatile private var needJump = true

    /** Frames heard so far (placed by media time), or null when nothing has been heard. */
    fun snapshot(): IntroDetector.Print? = sink?.takeIf { it.count > 0 }?.snapshot()

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        channels = maxOf(1, inputAudioFormat.channelCount); float = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        sink = IntroDetector.Sink(inputAudioFormat.sampleRate)
        needJump = true
        return inputAudioFormat
    }

    override fun onFlush() { needJump = true }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val s = sink
        if (enabled && s != null && position < IntroDetector.WINDOW_MS) {
            if (needJump) { s.jump(position); needJump = false }
            val b = inputBuffer.duplicate().order(ByteOrder.nativeOrder())
            val width = if (float) 4 else 2
            val frames = b.remaining() / (width * channels)
            val base = b.position()
            for (k in 0 until frames) {
                val at = base + k * channels * width
                val l = if (float) b.getFloat(at) else b.getShort(at) / 32768f
                val r = if (channels > 1) (if (float) b.getFloat(at + width) else b.getShort(at + width) / 32768f) else l
                s.sample((l + r) / 2)
            }
        }
        replaceOutputBuffer(size).put(inputBuffer).flip()
    }
}
