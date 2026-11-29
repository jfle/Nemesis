package gr.fletouris.stremioffline

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Finds a repeated opening by comparing the sound of two episodes of a series.
 * Each episode's first minutes become a compact spectral fingerprint (10 frames a second, 32 bits each);
 * the longest stretch that matches at some time shift is the opening that both episodes share.
 */
object IntroDetector {
    const val WINDOW_MS = 600_000L      // only the first 10 minutes are looked at
    const val HOP_MS = 100
    private const val FFT_MAX = 1024
    private const val BANDS = 33
    private const val MIN_FRAMES = 150  // an opening is at least 15 s
    private const val MAX_FRAMES = 3000 // ...and at most 5 min; longer is not an opening
    private const val GAP = 3           // frames that may not match inside one run
    private const val MAX_BIT_ERRORS = 12

    class Print(val bits: IntArray, val loud: BooleanArray, val durationMs: Long)
    data class Match(val aStart: Long, val aEnd: Long, val bStart: Long, val bEnd: Long, val frames: Int)

    /** The fingerprint of the first minutes of this file's audio, or null when it can't be decoded here. */
    fun fingerprint(file: File): Print? = runCatching { decode(file) }
        .onFailure { android.util.Log.w("IntroSkip", "cannot fingerprint ${file.name}: ${it.javaClass.simpleName} ${it.message}") }.getOrNull()

    /** Longest shared stretch between two prints, or null when they share no opening. */
    fun match(a: Print, b: Print, minFrames: Int = MIN_FRAMES): Match? {
        val na = a.bits.size; val nb = b.bits.size
        if (na < minFrames || nb < minFrames) return null
        var best = 0; var bestStart = 0; var bestLag = 0
        for (lag in -(na - minFrames)..(nb - minFrames)) {
            val i0 = max(0, -lag); val i1 = min(na, nb - lag)
            if (i1 - i0 < minFrames) continue
            var runStart = -1; var lastGood = -1; var good = 0
            var i = i0
            while (i < i1) {
                val j = i + lag
                if (a.loud[i] && b.loud[j] && Integer.bitCount(a.bits[i] xor b.bits[j]) <= MAX_BIT_ERRORS) {
                    if (runStart < 0) { runStart = i; good = 0 }
                    lastGood = i; good++
                    val len = lastGood - runStart + 1
                    if (len > best && good * 10 >= len * 8) { best = len; bestStart = runStart; bestLag = lag }
                } else if (runStart >= 0 && i - lastGood > GAP) runStart = -1
                i++
            }
        }
        if (best < minFrames || best > MAX_FRAMES) return null
        val aStart = bestStart.toLong() * HOP_MS; val aEnd = (bestStart + best).toLong() * HOP_MS
        return Match(aStart, aEnd, aStart + bestLag.toLong() * HOP_MS, aEnd + bestLag.toLong() * HOP_MS, best)
    }

    /** Turns mono samples into fingerprint frames. Used by the file decoder and, live, by [IntroTap]. */
    class Sink(rate: Int) {
        private val dec = max(1, rate / 12_000)
        private val er = rate / dec
        private val hop = er / 10
        private val win = Integer.highestOneBit(min(FFT_MAX, hop))
        private val hann = FloatArray(win) { (0.5 - 0.5 * cos(2 * PI * it / (win - 1))).toFloat() }
        private val cosT = FloatArray(win / 2) { cos(-2 * PI * it / win).toFloat() }
        private val sinT = FloatArray(win / 2) { sin(-2 * PI * it / win).toFloat() }
        private val edges = IntArray(BANDS + 1).also { e ->
            val lo = 200.0; val hi = min(4000.0, er / 2 * 0.9)
            val binOf = { f: Double -> (f * win / er).toInt().coerceIn(1, win / 2 - 1) }
            e[0] = binOf(lo)
            for (k in 1..BANDS) e[k] = max(e[k - 1] + 1, binOf(lo * Math.pow(hi / lo, k.toDouble() / BANDS)))
        }
        private val frame = FloatArray(hop)
        private var filled = 0
        private var acc = 0f; private var accN = 0
        private val re = FloatArray(win); private val im = FloatArray(win)
        private var prev = FloatArray(BANDS)
        private var havePrev = false
        val maxFrames = (WINDOW_MS / HOP_MS).toInt()
        val bits = IntArray(maxFrames); val loud = BooleanArray(maxFrames)
        private var slot = 0
        var count = 0; private set
        val full get() = slot >= maxFrames

        /** Live use: from now on frames belong at this media time (after a seek); a half-filled frame is dropped. */
        fun jump(ms: Long) { filled = 0; acc = 0f; accN = 0; havePrev = false; slot = (ms / HOP_MS).toInt().coerceIn(0, maxFrames) }
        fun snapshot() = Print(bits.copyOf(count), loud.copyOf(count), 0)

        fun sample(v: Float) {
            acc += v; accN++
            if (accN < dec) return
            frame[filled++] = acc / dec; acc = 0f; accN = 0
            if (filled == hop) { process(); filled = 0 }
        }

        private fun process() {
            if (full) return
            var sq = 0.0
            val off = hop - win
            for (i in 0 until win) { val x = frame[off + i]; sq += x * x; re[i] = x * hann[i]; im[i] = 0f }
            fft()
            val e = FloatArray(BANDS)
            for (b in 0 until BANDS) {
                var s = 0f
                for (k in edges[b] until min(edges[b + 1], win / 2)) s += re[k] * re[k] + im[k] * im[k]
                e[b] = s
            }
            var word = 0
            if (havePrev) for (b in 0 until 32) if ((e[b] - e[b + 1]) - (prev[b] - prev[b + 1]) > 0f) word = word or (1 shl b)
            bits[slot] = word
            loud[slot] = havePrev && sqrt(sq / win) > 0.004
            slot++
            if (slot > count) count = slot
            prev = e; havePrev = true
        }

        private fun fft() {
            var j = 0
            for (i in 1 until win) {
                var bit = win shr 1
                while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
                j = j xor bit
                if (i < j) { val t = re[i]; re[i] = re[j]; re[j] = t }
            }
            var len = 2
            while (len <= win) {
                val step = win / len
                var i = 0
                while (i < win) {
                    for (k in 0 until len / 2) {
                        val wr = cosT[k * step]; val wi = sinT[k * step]
                        val a = i + k; val b = a + len / 2
                        val xr = re[b] * wr - im[b] * wi; val xi = re[b] * wi + im[b] * wr
                        re[b] = re[a] - xr; im[b] = im[a] - xi
                        re[a] += xr; im[a] += xi
                    }
                    i += len
                }
                len = len shl 1
            }
        }
    }

    private fun decode(file: File): Print? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(file.absolutePath)
            var track = -1; var fmt: MediaFormat? = null
            var durationUs = 0L
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                if (f.containsKey(MediaFormat.KEY_DURATION)) durationUs = max(durationUs, f.getLong(MediaFormat.KEY_DURATION))
            }
            // the track the player plays (the chosen audio language), not just the first one in the file
            AudioLanguages.audioTracks(ex).firstOrNull()?.let { track = it; fmt = ex.getTrackFormat(it) }
            if (track < 0 || fmt == null) { android.util.Log.w("IntroSkip", "${file.name}: no audio track"); return null }
            android.util.Log.d("IntroSkip", "${file.name}: audio ${fmt.getString(MediaFormat.KEY_MIME)} ${fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)} Hz")
            ex.selectTrack(track)
            codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            // a stereo mix is all that is needed, and cheaper for surround decoders to produce
            runCatching { fmt.setInteger(MediaFormat.KEY_MAX_OUTPUT_CHANNEL_COUNT, 2) }
            codec.configure(fmt, null, null, 0); codec.start()
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = max(1, fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
            var float = false
            var sink = Sink(rate)
            val info = MediaCodec.BufferInfo()
            var inputDone = false; var outDone = false; var idle = 0
            val deadline = System.currentTimeMillis() + 150_000
            while (!outDone && !sink.full && System.currentTimeMillis() < deadline) {
                var progressed = false
                // feed every input buffer that is free right now
                while (!inputDone) {
                    val i = codec.dequeueInputBuffer(0)
                    if (i < 0) break
                    val buf = codec.getInputBuffer(i)!!
                    val n = ex.readSampleData(buf, 0)
                    val t = ex.sampleTime
                    if (n < 0 || t > WINDOW_MS * 1000 + 2_000_000) {
                        codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true
                    } else { codec.queueInputBuffer(i, 0, n, t, 0); ex.advance() }
                    progressed = true
                }
                // and drain everything the decoder has ready
                while (!sink.full) {
                    val o = codec.dequeueOutputBuffer(info, 0)
                    if (o >= 0) {
                        progressed = true
                        val ob = codec.getOutputBuffer(o)
                        if (ob != null && info.size > 0) {
                            ob.position(info.offset); ob.limit(info.offset + info.size); ob.order(ByteOrder.LITTLE_ENDIAN)
                            val width = if (float) 4 else 2
                            val frames = info.size / (width * channels)
                            // front left + right are enough to recognise music
                            for (f in 0 until frames) {
                                val base = info.offset + f * width * channels
                                val l = if (float) ob.getFloat(base) else ob.getShort(base) / 32768f
                                val r = if (channels > 1) (if (float) ob.getFloat(base + width) else ob.getShort(base + width) / 32768f) else l
                                sink.sample((l + r) / 2)
                            }
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) { outDone = true; break }
                    } else if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        progressed = true
                        val f = codec.outputFormat
                        val newRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = max(1, f.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
                        float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == android.media.AudioFormat.ENCODING_PCM_FLOAT
                        if (newRate != rate && sink.count == 0) { rate = newRate; sink = Sink(rate) }
                    } else break
                }
                if (!progressed) { if (inputDone && ++idle > 500) break; Thread.sleep(2) } else idle = 0
            }
            if (sink.count < MIN_FRAMES) return null
            return Print(sink.bits.copyOf(sink.count), sink.loud.copyOf(sink.count), durationUs / 1000)
        } finally {
            runCatching { codec?.stop() }; runCatching { codec?.release() }; runCatching { ex.release() }
        }
    }
}
