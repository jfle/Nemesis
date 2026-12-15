package gr.fletouris.nemesis

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Passes the sound through untouched while, on request, measuring how loud the voice band is every 20 ms as the player plays it.
 * Used by "Sync with the audio" in the player: after a minute or two the speech spans are compared with the subtitles.
 */
@OptIn(UnstableApi::class)
class SpeechTap : BaseAudioProcessor() {
    private val hop = 20
    @Volatile var position = 0L            // media position in ms, kept up to date by the player screen
    @Volatile private var wanted = 0L      // ms of audio to collect; 0 = idle
    @Volatile var collected = 0L; private set
    @Volatile var aborted = false; private set
    @Volatile var unsupported = false; private set
    private var startMs = 0L
    private var sumSq = DoubleArray(0); private var cnt = IntArray(0)
    private var rate = 48000; private var channels = 2; private var float = false
    private var hpY = 0f; private var xPrev = 0f; private var lpY = 0f
    private var n = 0L; private var started = false
    // the same sound at 16 kHz mono for Silero VAD (run in result(), off the audio thread)
    private var resampler: SileroVad.Resampler? = null
    private var pcm = FloatArray(0); private var pcmCount = 0
    private val rsOut = FloatArray(8)

    @Synchronized fun begin(ms: Long) {
        val frames = (ms / hop + 50).toInt()
        sumSq = DoubleArray(frames); cnt = IntArray(frames)
        collected = 0; aborted = false; n = 0; started = false; hpY = 0f; xPrev = 0f; lpY = 0f
        pcm = if (AudioSpeech.silero != null) FloatArray(((ms + 2000) * SileroVad.RATE / 1000).toInt()) else FloatArray(0)
        pcmCount = 0; resampler = null
        wanted = ms
    }
    @Synchronized fun cancel() { wanted = 0 }
    val active get() = wanted > 0 && collected < wanted
    val finished get() = wanted > 0 && collected >= wanted
    /** Sound heard in the current stretch, in ms (diagnostics). */
    val heardMs get() = collected
    @Volatile var inputs = 0L; private set

    /** Speech spans collected so far, or null when nothing usable was heard. Runs Silero VAD: call off the UI thread. */
    @Synchronized fun result(): AudioSpeech.Win? {
        if (collected < 15_000) return null
        val end = startMs + collected
        val model = AudioSpeech.silero
        if (model != null && pcmCount > SileroVad.RATE * 15) runCatching {
            val probs = model.probabilities(pcm.copyOf(pcmCount))
            AudioSpeech.neuralSpans(probs, startMs, startMs, end)?.let { return AudioSpeech.Win(startMs, end, it, true) }
        }.onFailure { android.util.Log.w("NemesisSync", "Silero VAD failed: $it") }
        val spans = AudioSpeech.detect(sumSq.copyOf((collected / hop).toInt() + 1), cnt.copyOf((collected / hop).toInt() + 1), startMs)
        return if (spans.size >= AudioSpeech.minSpans(collected) + 1) AudioSpeech.Win(startMs, end, spans) else null
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            unsupported = true; throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        unsupported = false
        android.util.Log.i("NemesisSync", "speech tap configured: $inputAudioFormat")
        rate = inputAudioFormat.sampleRate; channels = maxOf(1, inputAudioFormat.channelCount); float = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        return inputAudioFormat
    }

    override fun onFlush() { if (active) { aborted = true; wanted = 0 } }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        inputs++
        if (active) analyse(inputBuffer.duplicate().order(ByteOrder.nativeOrder()))
        replaceOutputBuffer(size).put(inputBuffer).flip()
    }

    @Synchronized private fun analyse(b: ByteBuffer) {
        if (!started) { started = true; startMs = position }
        val bytes = if (float) 4 else 2
        val frames = b.remaining() / (bytes * channels)
        val hpA = 1.0f - (2 * Math.PI * 300 / rate).toFloat()
        val lpB = (2 * Math.PI * 3400 / rate).toFloat().coerceAtMost(1f)
        val base = b.position()
        for (k in 0 until frames) {
            val at = base + k * channels * bytes
            fun s(ch: Int): Float = if (float) b.getFloat(at + ch * 4) else b.getShort(at + ch * 2) / 32768f
            val x = if (channels >= 6) s(2) else if (channels >= 2) (s(0) + s(1)) / 2 else s(0)
            hpY = hpA * (hpY + x - xPrev); xPrev = x
            lpY += lpB * (hpY - lpY)
            val fi = ((n + k) * 1000 / rate / hop).toInt()
            if (fi in sumSq.indices) { sumSq[fi] += (lpY * lpY).toDouble(); cnt[fi]++ }
            if (pcm.isNotEmpty()) {
                val rs = resampler ?: SileroVad.Resampler(rate, SileroVad.RATE).also { resampler = it }
                val m = rs.process(x, rsOut)
                for (j in 0 until m) if (pcmCount < pcm.size) pcm[pcmCount++] = rsOut[j]
            }
        }
        n += frames
        collected = n * 1000 / rate
    }
}
