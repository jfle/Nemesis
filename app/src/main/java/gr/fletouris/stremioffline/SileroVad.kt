package gr.fletouris.stremioffline

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Neural voice-activity detection with Silero VAD (MIT, github.com/snakers4/silero-vad, v6 16 kHz model).
 *
 * Why: subtitle timing against the sound is only as good as the speech detector. On a real episode (Miss Scarlet
 * S06E04, 5.1 E-AC3, checked against its embedded English track) Silero found speech with MCC 0.79 against the
 * subtitle timing versus 0.60 for the band-pass energy detector, and over 2-minute stretches with a random delay
 * it recovered the delay with a median error of 15 ms (energy: 134 ms, with a constant 140 ms bias). This matches
 * published comparisons (Silero MCC 0.72 vs WebRTC 0.41 vs RMS 0.11, arXiv 2601.17270).
 *
 * The network runs here in plain Kotlin — no native library. ONNX Runtime crashed (SIGBUS, unaligned read) on the
 * Xiaomi TV boxes' 32-bit ARM, and the model is small: a fixed STFT (258×256 filters), four 1-D convolutions, one
 * 128-unit LSTM and a sigmoid, about 0.66 M multiply-adds per 32 ms chunk. The weights are the ONNX model's,
 * exported unchanged to `silero_vad.bin` ("SVAD", tensor count, then size + little-endian floats per tensor);
 * unit tests check the output against onnxruntime.
 */
class SileroVad(weights: ByteArray) {
    // Convolution weights are stored [out][tap][in] (transposed from ONNX's [out][in][tap]) so the inner loop reads
    // both the weights and the time-major activations contiguously.
    private val e0w: FloatArray; private val e0b: FloatArray   // 129 → 128
    private val e1w: FloatArray; private val e1b: FloatArray   // 128 → 64, stride 2
    private val e2w: FloatArray; private val e2b: FloatArray   // 64 → 64, stride 2
    private val e3w: FloatArray; private val e3b: FloatArray   // 64 → 128
    private val lw: FloatArray; private val lr: FloatArray; private val lb: FloatArray // LSTM [512][128] ×2, [1024]; gates i,o,f,c
    private val ow: FloatArray; private val ob: Float

    init {
        val b = ByteBuffer.wrap(weights).order(ByteOrder.LITTLE_ENDIAN)
        require(b.int == 0x44415653) { "Not a Silero VAD weight file" } // "SVAD"
        val n = b.int
        val t = List(n) { FloatArray(b.int).also { a -> b.asFloatBuffer().get(a); b.position(b.position() + a.size * 4) } }
        require(n == 14 && t[0].size == 258 * 256 && t[9].size == 512 * 128 && t[11].size == 1024) { "Unexpected Silero VAD weights" }
        // The STFT filters are a periodic Hann window times the DFT (checked when loading): an FFT gives the same magnitudes
        val basis = t[0]
        for (k in intArrayOf(0, 1, 37, 128)) for (i in intArrayOf(0, 5, 100, 255)) {
            val w = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / 256)
            require(Math.abs(basis[k * 256 + i] - w * Math.cos(2 * Math.PI * k * i / 256)) < 1e-4) { "Unexpected STFT filters" }
        }
        e0w = tapMajor(t[1], 128, 129); e0b = t[2]; e1w = tapMajor(t[3], 64, 128); e1b = t[4]
        e2w = tapMajor(t[5], 64, 64); e2b = t[6]; e3w = tapMajor(t[7], 128, 64); e3b = t[8]
        lw = t[9]; lr = t[10]; lb = t[11]; ow = t[12]; ob = t[13][0]
    }

    private fun tapMajor(w: FloatArray, outC: Int, inC: Int) = FloatArray(w.size).also { r ->
        for (o in 0 until outC) for (c in 0 until inC) for (k in 0 until 3) r[(o * 3 + k) * inC + c] = w[(o * inC + c) * 3 + k]
    }

    /** Work buffers for one stream (the weights are shared and read-only, so streams can run on different threads). */
    private class Scratch {
        val x = FloatArray(640); val re = FloatArray(256); val im = FloatArray(256)
        val mag = FloatArray(4 * 129); val a = FloatArray(4 * 128); val b = FloatArray(2 * 64)
        val c = FloatArray(64); val e = FloatArray(128)
    }
    private val scratch = ThreadLocal.withInitial { Scratch() }

    /**
     * The convolutional half for one 32 ms chunk ([row] at [rowAt] = 64 samples of context + 512 new samples at 16 kHz):
     * 128 features into [feat] at [featAt]. Independent per chunk, so batches run on several threads.
     */
    private fun features(row: FloatArray, rowAt: Int, s: Scratch, feat: FloatArray, featAt: Int) {
        val x = s.x
        System.arraycopy(row, rowAt, x, 0, ROW)
        for (j in 0 until 64) x[ROW + j] = row[rowAt + ROW - 2 - j]           // reflect padding on the right
        // STFT magnitude: 4 Hann-windowed frames of 256 samples, hop 128 (time-major: mag[frame][bin])
        val re = s.re; val im = s.im
        for (f in 0 until 4) {
            val at = f * 128
            for (i in 0 until 256) { re[BITREV[i]] = x[at + i] * HANN[i]; im[i] = 0f }
            fft256(re, im)
            for (k in 0 until 129) s.mag[f * 129 + k] = sqrt(re[k] * re[k] + im[k] * im[k])
        }
        conv(s.mag, 129, 4, e0w, e0b, 128, 1, s.a)    // → [4][128]
        conv(s.a, 128, 4, e1w, e1b, 64, 2, s.b)       // → [2][64]
        conv(s.b, 64, 2, e2w, e2b, 64, 2, s.c)        // → [1][64]
        conv(s.c, 64, 1, e3w, e3b, 128, 1, s.e)       // → [1][128]
        System.arraycopy(s.e, 0, feat, featAt, 128)
    }

    /** The recurrent half: one LSTM step on [feat] at [at], updating [h]/[cell]; returns the speech probability. */
    private fun lstm(feat: FloatArray, at: Int, h: FloatArray, cell: FloatArray, z: FloatArray): Float {
        for (g in 0 until 512) {
            var v = lb[g] + lb[512 + g]
            val wa = g * 128
            for (i in 0 until 128) v += lw[wa + i] * feat[at + i] + lr[wa + i] * h[i]
            z[g] = v
        }
        var out = ob
        for (u in 0 until 128) {
            val ig = sigmoid(z[u]); val og = sigmoid(z[128 + u]); val fg = sigmoid(z[256 + u]); val cg = tanh(z[384 + u])
            cell[u] = fg * cell[u] + ig * cg
            h[u] = og * tanh(cell[u])
        }
        for (u in 0 until 128) out += ow[u] * max(0f, h[u])
        return sigmoid(out)
    }

    /** 1-D convolution, kernel 3, padding 1, then ReLU. [inp] is [len][inC], [out] becomes [len / stride][outC]. */
    private fun conv(inp: FloatArray, inC: Int, len: Int, w: FloatArray, bias: FloatArray, outC: Int, stride: Int, out: FloatArray) {
        val outLen = (len + 2 - 3) / stride + 1
        for (t in 0 until outLen) for (o in 0 until outC) {
            var v = bias[o]
            for (k in 0 until 3) {
                val p = t * stride + k - 1
                if (p < 0 || p >= len) continue
                val wb = (o * 3 + k) * inC; val ib = p * inC
                for (c in 0 until inC) v += w[wb + c] * inp[ib + c]
            }
            out[t * outC + o] = max(0f, v)
        }
    }

    /** In-place radix-2 FFT of 256 points; input already in bit-reversed order. */
    private fun fft256(re: FloatArray, im: FloatArray) {
        var size = 2
        while (size <= 256) {
            val half = size / 2; val step = 256 / size
            var i = 0
            while (i < 256) {
                for (j in 0 until half) {
                    val wr = COS[j * step]; val wi = -SIN[j * step]
                    val a = i + j; val b = a + half
                    val tr = wr * re[b] - wi * im[b]; val ti = wr * im[b] + wi * re[b]
                    re[b] = re[a] - tr; im[b] = im[a] - ti
                    re[a] += tr; im[a] += ti
                }
                i += size
            }
            size *= 2
        }
    }

    /** Speech probability for every 32 ms chunk of 16 kHz mono audio (no resampling here). */
    fun probabilities(samples16k: FloatArray): FloatArray {
        val s = stream(RATE)
        s.push(samples16k, 0, samples16k.size)
        return s.finish()
    }

    /**
     * [parallel]: let a batch's convolutions use the worker threads. Off whenever a video is playing (the stream
     * check in the player, or a background sync during playback), so the player keeps the CPU it needs.
     */
    fun stream(sourceRate: Int, parallel: Boolean = false) = Stream(sourceRate, parallel)

    /**
     * Feeds audio at any sample rate (mono floats, ±1) and collects one speech probability per 32 ms chunk. Chunks are
     * gathered in batches of [BATCH] (8 s); a batch's convolutions run on [WORKERS] low-priority threads, then the
     * LSTM walks through it in order.
     */
    inner class Stream(sourceRate: Int, private val parallel: Boolean = false) {
        private val resampler = Resampler(sourceRate, RATE)
        private val rows = FloatArray(BATCH * ROW)
        private val feats = FloatArray(BATCH * 128)
        private var rowCount = 0
        private val context = FloatArray(CONTEXT)
        private var filled = 0
        private val h = FloatArray(128); private val cell = FloatArray(128); private val z = FloatArray(512)
        private val out = FloatArray(8)
        private var probs = FloatArray(4096)
        private var count = 0

        /** Number of 16 kHz samples consumed so far (for timing). */
        var consumed = 0L; private set

        fun push(x: FloatArray, from: Int, to: Int) { for (i in from until to) push(x[i]) }

        fun push(sample: Float) {
            val n = resampler.process(sample, out)
            for (k in 0 until n) take(out[k])
        }

        private fun take(v: Float) {
            val base = rowCount * ROW
            if (filled == 0) System.arraycopy(context, 0, rows, base, CONTEXT)
            rows[base + CONTEXT + filled++] = v
            consumed++
            if (filled == CHUNK) {
                System.arraycopy(rows, base + ROW - CONTEXT, context, 0, CONTEXT)   // the chunk's last 64 samples are the next context
                filled = 0
                if (++rowCount == BATCH) run()
            }
        }

        private fun run() {
            val n = rowCount
            if (n == 0) return
            val parts = if (n < 32 || !parallel || Playing.now) 1 else WORKERS
            if (parts == 1) for (i in 0 until n) features(rows, i * ROW, scratch.get(), feats, i * 128)
            else (0 until parts).map { p ->
                POOL.submit { val sc = scratch.get(); var i = p; while (i < n) { features(rows, i * ROW, sc, feats, i * 128); i += parts } }
            }.forEach { it.get() }
            if (count + n > probs.size) probs = probs.copyOf(max(probs.size * 2, count + n))
            for (i in 0 until n) probs[count++] = lstm(feats, i * 128, h, cell, z)
            rowCount = 0
            // during playback, leave breathing room: at most ~2/3 of one core (8 s of audio takes ~1.3 s on a TV box)
            if (Playing.now) Thread.sleep(600)
        }

        /** Pushes [ms] of silence (a gap in the decoded sound) so later times stay right. */
        fun silence(ms: Long) { repeat((ms * resampler.inRate / 1000).toInt().coerceAtMost(resampler.inRate * 600)) { push(0f) } }

        /** Runs what is left (a last partial chunk is left out) and returns every probability. */
        fun finish(): FloatArray { run(); return probs.copyOf(count) }
    }

    /**
     * Converts any rate to 16 kHz: a two-pole low-pass at ~7 kHz against aliasing, then linear interpolation at
     * fractional positions. Plenty for speech detection; 48 kHz → 16 kHz keeps every third filtered sample.
     */
    class Resampler(val inRate: Int, private val outRate: Int) {
        private val step = inRate.toDouble() / outRate
        private val alpha = run {
            val cutoff = min(7000.0, outRate * 0.45)
            val dt = 1.0 / inRate; val rc = 1.0 / (2 * Math.PI * cutoff)
            (dt / (rc + dt)).toFloat()
        }
        private var y1 = 0f; private var y2 = 0f; private var prev = 0f
        private var pos = 0.0   // next output position, in input samples after the previous one (0 = at it, 1 = at this one)

        /** One input sample in, 0…n output samples written to [out]; returns how many. */
        fun process(x: Float, out: FloatArray): Int {
            if (inRate == outRate) { out[0] = x; return 1 }
            y1 += alpha * (x - y1); y2 += alpha * (y1 - y2)
            val cur = y2
            var n = 0
            while (pos <= 1.0 && n < out.size) {
                out[n++] = prev + (cur - prev) * pos.toFloat()
                pos += step
            }
            prev = cur
            pos -= 1.0
            return n
        }
    }

    companion object {
        const val RATE = 16_000
        const val CHUNK = 512
        const val CONTEXT = 64
        const val ROW = CHUNK + CONTEXT
        const val CHUNK_MS = 32L
        private const val BATCH = 256
        private val WORKERS = Runtime.getRuntime().availableProcessors().coerceIn(1, 3).let { if (it > 2) 2 else it }
        private val POOL = java.util.concurrent.Executors.newFixedThreadPool(WORKERS) { r ->
            Thread(r, "silero-vad").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
        }

        /**
         * Probabilities → speech spans with Silero's own rules: speech starts at ≥ [threshold], ends after
         * [minSilenceMs] below [threshold] − 0.15; spans shorter than [minSpeechMs] are dropped and each is padded by
         * [padMs]. Times are ms from [originMs]. Pure (unit-tested).
         */
        fun spans(probs: FloatArray, originMs: Long = 0, threshold: Float = 0.5f, minSpeechMs: Long = 250,
                  minSilenceMs: Long = 100, padMs: Long = 30): List<Cue> {
            val neg = max(threshold - 0.15f, 0.01f)
            val out = ArrayList<Cue>()
            var on = false; var start = 0L; var silentFrom = -1L
            for (i in probs.indices) {
                val t = i * CHUNK_MS
                val p = probs[i]
                if (p >= threshold) {
                    silentFrom = -1
                    if (!on) { on = true; start = t }
                } else if (on && p < neg) {
                    if (silentFrom < 0) silentFrom = t
                    if (t - silentFrom >= minSilenceMs) {
                        if (silentFrom - start >= minSpeechMs) out += Cue(originMs + max(0, start - padMs), originMs + silentFrom + padMs, "")
                        on = false; silentFrom = -1
                    }
                }
            }
            val end = probs.size * CHUNK_MS
            if (on && end - start >= minSpeechMs) out += Cue(originMs + max(0, start - padMs), originMs + end + padMs, "")
            // padding can make neighbours touch: merge them
            val merged = ArrayList<Cue>()
            for (c in out) if (merged.isNotEmpty() && c.start <= merged.last().end) merged[merged.size - 1] = merged.last().copy(end = max(merged.last().end, c.end)) else merged += c
            return merged
        }

        private fun sigmoid(v: Float) = 1f / (1f + exp(-v))
        private val HANN = FloatArray(256) { (0.5 - 0.5 * Math.cos(2 * Math.PI * it / 256)).toFloat() }
        private val COS = FloatArray(128) { Math.cos(2 * Math.PI * it / 256).toFloat() }
        private val SIN = FloatArray(128) { Math.sin(2 * Math.PI * it / 256).toFloat() }
        private val BITREV = IntArray(256) { Integer.reverse(it) ushr 24 }

        /** Share of chunks above [threshold], a quick sanity value for logs. */
        fun share(probs: FloatArray, threshold: Float = 0.5f): Int = if (probs.isEmpty()) 0 else (probs.count { it >= threshold } * 100.0 / probs.size).roundToInt()
    }
}
