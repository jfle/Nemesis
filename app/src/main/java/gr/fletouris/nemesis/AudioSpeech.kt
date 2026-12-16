package gr.fletouris.nemesis

import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

/**
 * Finds when people are talking in a video by decoding a few samples of its audio, so subtitles can be timed against the sound
 * itself when no subtitle track or English reference exists. The result is a list of "speech" spans (as Cue with no text) that
 * the normal aligner can match subtitles against. Results are cached next to the video as "<base>.speech.json".
 */
object AudioSpeech {
    private const val HOP_MS = 20
    private const val CACHE_VERSION = 4 // 4: Silero VAD
    private const val WINDOW_MS = 180_000L
    private val SPOTS = doubleArrayOf(0.06, 0.20, 0.34, 0.50, 0.66, 0.82)

    /** Speech spans found in one decoded stretch of the audio (absolute times in ms); [neural] = found by Silero VAD. */
    class Win(val start: Long, val end: Long, val spans: List<Cue>, val neural: Boolean = false)

    /**
     * Silero VAD, loaded once from the app's assets (null until loaded, or when ONNX Runtime can't run here — the
     * band-pass energy detector below is then used, as before).
     */
    @Volatile var silero: SileroVad? = null

    /** Speech spans from Silero probabilities, or null when they look unusable (too few spans for a stretch of audio). */
    internal fun neuralSpans(probs: FloatArray, originMs: Long, fromMs: Long, toMs: Long): List<Cue>? {
        val spans = SileroVad.spans(probs, originMs).mapNotNull { c ->
            val s = max(c.start, fromMs); val e = min(c.end, toMs)
            if (e - s >= 120) Cue(s, e, "") else null
        }
        val minutes = (toMs - fromMs) / 60_000.0
        return spans.takeIf { it.size >= minSpans(toMs - fromMs) && it.size >= minutes * 1.5 }
    }

    fun cached(video: File): List<Win>? = runCatching {
        val f = File(video.parentFile, video.nameWithoutExtension + ".speech.json")
        val j = U.readJson(f) ?: return null
        if (j.optLong("size") != video.length() || j.optInt("v") != CACHE_VERSION) return null
        val a = j.getJSONArray("windows")
        (0 until a.length()).map { i -> val w = a.getJSONObject(i); val sp = w.getJSONArray("spans")
            Win(w.getLong("s"), w.getLong("e"), (0 until sp.length()).map { val p = sp.getJSONArray(it); Cue(p.getLong(0), p.getLong(1), "") }, w.optBoolean("n")) }
    }.getOrNull()

    private fun store(video: File, wins: List<Win>) = runCatching {
        val a = JSONArray()
        wins.forEach { w -> val sp = JSONArray(); w.spans.forEach { sp.put(JSONArray().put(it.start).put(it.end)) }; a.put(JSONObject().put("s", w.start).put("e", w.end).put("n", w.neural).put("spans", sp)) }
        U.writeAtomic(File(video.parentFile, video.nameWithoutExtension + ".speech.json"), JSONObject().put("v", CACHE_VERSION).put("size", video.length()).put("windows", a).toString())
    }

    /** Speech spans per audio window, or null when the video's audio can't be decoded on this device. */
    fun windows(video: File, durationMs: Long): List<Win>? {
        cached(video)?.let { return it }
        val ex = MediaExtractor()
        try {
            video.inputStream().use { ex.setDataSource(it.fd, 0, video.length()) }
            val order = AudioLanguages.audioTracks(ex) // the sound that is played, so the timing is checked against what is heard
            for (t in order) {
                val fmt = ex.getTrackFormat(t)
                val dur = if (durationMs > 0) durationMs else if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) / 1000 else 0L
                if (dur <= 0) continue
                val res = decodeTrack(ex, t, fmt, dur)
                if (res != null && res.sumOf { it.spans.size } > 0) { store(video, res); return res }
            }
            return null
        } catch (e: Exception) { return null } finally { ex.release() }
    }

    /**
     * Speech heard in one stretch of a downloaded file or an online stream, decoded separately from the player
     * (VLC and mpv have no audio tap). Times come from the container, so no output-latency correction is needed.
     */
    fun listen(source: String, headers: Map<String, String>, fromMs: Long, lengthMs: Long, deadline: Long = Long.MAX_VALUE): Win? {
        val ex = MediaExtractor()
        try {
            if (source.startsWith("http", ignoreCase = true)) ex.setDataSource(source, headers)
            else File(source).let { video -> video.inputStream().use { ex.setDataSource(it.fd, 0, video.length()) } }
            val tracks = AudioLanguages.audioTracks(ex)
            if (tracks.isEmpty()) android.util.Log.i("NemesisSync", "Android audio extractor returned no audio tracks")
            for (t in tracks) {
                val fmt = ex.getTrackFormat(t)
                val began = System.currentTimeMillis()
                val win = withDecoder(ex, t, fmt) { decodeWindow(ex, it, fromMs, fromMs + lengthMs, deadline) }
                    ?: continue
                android.util.Log.i("NemesisSync", "listened track $t from ${fromMs / 1000}s for ${lengthMs / 1000}s: ${win.spans.size} speech spans (${if (win.neural) "Silero" else "energy"}) in ${System.currentTimeMillis() - began} ms")
                if (win.spans.size >= minSpans(lengthMs)) return win
            }
            return null
        } catch (e: Exception) { android.util.Log.w("NemesisSync", "listen failed: $e"); return null } finally { ex.release() }
    }

    private fun decodeTrack(ex: MediaExtractor, track: Int, fmt: MediaFormat, durMs: Long, full: Boolean = true): List<Win>? {
        // 3.0: the whole track (a downloaded file is local, decoding runs far faster than real time) — every scene
        // becomes evidence, which the split-aware aligner needs to find cuts. Sampled stretches only as a fallback.
        val windows: List<Pair<Long, Long>> =
            if (full || durMs <= 4 * WINDOW_MS) listOf(0L to durMs)
            else SPOTS.map { val s = (durMs * it).toLong(); s to min(durMs, s + WINDOW_MS) }
        return withDecoder(ex, track, fmt) { codec ->
            windows.map { (start, end) -> decodeWindow(ex, codec, start, end, full = true) }
        }
    }

    private fun <T> withDecoder(ex: MediaExtractor, track: Int, format: MediaFormat, work: (MediaCodec) -> T): T? {
        val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
        val codec = runCatching {
            val compatible = MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(format)
            if (compatible != null) MediaCodec.createByCodecName(compatible) else MediaCodec.createDecoderByType(mime)
        }.getOrElse {
            android.util.Log.w("NemesisSync", "No decoder could open the $mime audio track")
            return null
        }
        try {
            ex.selectTrack(track)
            codec.configure(format, null, null, 0)
            codec.start()
            return work(codec)
        } catch (e: Exception) {
            android.util.Log.w("NemesisSync", "Could not decode the $mime audio track (${e.javaClass.simpleName})")
            return null
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { ex.unselectTrack(track) }
        }
    }

    private fun decodeWindow(ex: MediaExtractor, codec: MediaCodec, startMs: Long, endMs: Long, deadline: Long = Long.MAX_VALUE,
                             full: Boolean = false): Win {
        ex.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        codec.flush()
        val frames = ((endMs - startMs) / HOP_MS + 2).toInt()
        val sumSq = DoubleArray(frames); val fullSq = DoubleArray(frames); val cnt = IntArray(frames)
        val info = MediaCodec.BufferInfo()
        var channels = 2; var rate = 48000; var enc = 2
        var inDone = false; var done = false; var idle = 0
        // band-pass 300–3400 Hz (one-pole high-pass + low-pass) so bass, explosions and hiss count less than voices
        var hpY = 0f; var xPrev = 0f; var lpY = 0f
        // Silero VAD on the same samples (resampled to 16 kHz inside the stream); times come from the first decoded sample
        val model = silero
        var vad: SileroVad.Stream? = null
        var vadOrigin = 0L; var vadFailed = model == null
        val began = System.currentTimeMillis()
        while (!done && idle < 400 && System.currentTimeMillis() < deadline) {
            if (!inDone) {
                val ii = codec.dequeueInputBuffer(5000)
                if (ii >= 0) {
                    val buf = codec.getInputBuffer(ii)!!
                    val n = ex.readSampleData(buf, 0)
                    if (n < 0 || ex.sampleTime > endMs * 1000 + 500_000) { codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                    else { codec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0); ex.advance() }
                }
            }
            val oi = codec.dequeueOutputBuffer(info, 5000)
            when {
                oi >= 0 -> {
                    idle = 0
                    val ob = codec.getOutputBuffer(oi)
                    if (ob != null && info.size > 0) {
                        ob.position(info.offset); ob.limit(info.offset + info.size)
                        val bo = ob.order(ByteOrder.nativeOrder())
                        val bytesPer = if (enc == 4) 4 else 2
                        val n = info.size / (bytesPer * channels)
                        val t0 = info.presentationTimeUs / 1000.0
                        if (!vadFailed) runCatching {
                            if (vad == null) { vad = model!!.stream(rate, parallel = full); vadOrigin = t0.toLong() }
                            // a jump in the decoded timeline (rare): fill it with silence so later times stay right
                            val expected = vadOrigin + vad!!.consumed * 1000 / SileroVad.RATE
                            if (t0 - expected > 40) vad!!.silence((t0 - expected).toLong())
                        }.onFailure { vadFailed = true }
                        val hpA = 1.0f - (2 * Math.PI * 300 / rate).toFloat()
                        val lpB = (2 * Math.PI * 3400 / rate).toFloat().coerceAtMost(1f)
                        for (k in 0 until n) {
                            val base = info.offset + k * channels * bytesPer
                            fun s(ch: Int): Float = if (enc == 4) bo.getFloat(base + ch * 4) else bo.getShort(base + ch * 2) / 32768f
                            val x = if (channels >= 6) s(2) else if (channels >= 2) (s(0) + s(1)) / 2 else s(0)
                            hpY = hpA * (hpY + x - xPrev); xPrev = x
                            lpY += lpB * (hpY - lpY)
                            val t = t0 + k * 1000.0 / rate
                            val fi = ((t - startMs) / HOP_MS).toInt()
                            if (fi in 0 until frames) { sumSq[fi] += (lpY * lpY).toDouble(); fullSq[fi] += (x * x).toDouble(); cnt[fi]++ }
                            if (!vadFailed) try { vad!!.push(x) } catch (e: Exception) { vadFailed = true }
                        }
                    }
                    codec.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || info.presentationTimeUs >= endMs * 1000) done = true
                }
                oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val f = codec.outputFormat
                    channels = max(1, f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)); rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    enc = if (f.containsKey(MediaFormat.KEY_PCM_ENCODING)) f.getInteger(MediaFormat.KEY_PCM_ENCODING) else 2
                }
                else -> idle++
            }
        }
        val energy = detect(sumSq, cnt, startMs, fullSq)
        val neural = if (vadFailed) null else runCatching { neuralSpans(vad!!.finish(), vadOrigin, startMs, endMs) }
            .onFailure { android.util.Log.w("NemesisSync", "Silero VAD failed: $it") }.getOrNull()
        android.util.Log.i("NemesisSync", "speech ${startMs / 1000}-${endMs / 1000}s: energy ${energy.size}, Silero ${neural?.size ?: "-"} spans, ${System.currentTimeMillis() - began} ms")
        return if (neural != null) Win(startMs, endMs, neural, true) else Win(startMs, endMs, energy)
    }

    /**
     * Voice activity: a frame is speech when the voice band (300–3400 Hz) is clearly above the *local* noise floor
     * (20th percentile of the surrounding ±15 s, so quiet dialogue counts in quiet scenes and music doesn't in
     * loud ones) and — when the full-band level is known — carries a real share of the energy (bass-heavy music
     * and explosions don't). Gaps under 300 ms are bridged, blips under 200 ms dropped.
     */
    internal fun detect(sumSq: DoubleArray, cnt: IntArray, startMs: Long, fullSq: DoubleArray? = null): List<Cue> {
        val n = sumSq.size
        val db = DoubleArray(n) { if (cnt[it] > 0) 10 * log10(sumSq[it] / cnt[it] + 1e-10) else -100.0 }
        val live = db.filter { it > -99 }.sorted()
        if (live.size < 200) return emptyList()
        val gFloor = live[(live.size * 0.15).toInt()]; val gPeak = live[(live.size * 0.95).toInt()]
        if (gPeak - gFloor < 10) return emptyList()
        // local floor / peak per 5 s block, taken over ±15 s / ±30 s
        val block = 250
        val nb = (n + block - 1) / block
        fun pct(from: Int, to: Int, q: Double): Double {
            val v = ArrayList<Double>(); for (i in max(0, from) until min(n, to)) if (db[i] > -99) v += db[i]
            if (v.size < 20) return Double.NaN
            v.sort(); return v[(v.size * q).toInt().coerceAtMost(v.size - 1)]
        }
        val floorB = DoubleArray(nb) { b -> pct((b - 3) * block, (b + 4) * block, 0.20).let { if (it.isNaN()) gFloor else it } }
        val peakB = DoubleArray(nb) { b -> pct((b - 6) * block, (b + 7) * block, 0.95).let { if (it.isNaN()) gPeak else it } }
        val speech = BooleanArray(n) { i ->
            val b = i / block
            val fl = floorB[b]; val pk = max(peakB[b], fl + 8)
            val thr = fl + max(6.0, 0.45 * (pk - fl))
            val ratioOk = fullSq == null || fullSq[i] <= 0 || sumSq[i] / fullSq[i] >= 0.22
            db[i] > thr && db[i] > gFloor + 4 && ratioOk
        }
        val spans = ArrayList<LongArray>()
        var i = 0
        while (i < n) {
            if (speech[i]) {
                var j = i; var gap = 0; var last = i
                while (j < n && gap <= 14) { if (speech[j]) { last = j; gap = 0 } else gap++; j++ }
                if ((last - i + 1) * HOP_MS >= 200) spans += longArrayOf(startMs + i.toLong() * HOP_MS, startMs + (last + 1).toLong() * HOP_MS)
                i = last + 1
            } else i++
        }
        return spans.map { Cue(it[0], it[1], "") }
    }

    /** All speech spans of the file as one list (for the split-aware aligner). */
    fun spans(wins: List<Win>): List<Cue> = wins.flatMap { it.spans }.sortedBy { it.start }

    /** True when the windows cover the whole film (not just sampled stretches). */
    fun isFull(wins: List<Win>, durationMs: Long): Boolean = wins.size == 1 && wins[0].start <= 1000 && wins[0].end >= durationMs * 0.95

    // ------------------------------------------------------------------ matching subtitles to speech

    private const val STEP = 100L // ms resolution of the coarse search
    private const val SEARCH = 200_000L // ± ms
    /**
     * How close to the end of the search a winner may sit. A peak at the very edge means the search ran out while
     * the correlation was still rising, not that the subtitle is that far off: a stream that is 3 1/2 minutes out of
     * step is a different cut, which [SplitSync] handles. Seen on a 44-cue stream accepted at -200 120 ms.
     */
    private const val SEARCH_EDGE = 5_000L
    /** True when a lag found inside the ±[SEARCH] search is a real lag and not the edge of the search. */
    fun lagInReach(lag: Long): Boolean = abs(lag) <= SEARCH - SEARCH_EDGE

    private fun mask(spans: List<Cue>, from: Long, to: Long, step: Long): FloatArray {
        val n = ((to - from) / step).toInt() + 1
        val a = FloatArray(n)
        for (c in spans) {
            val s = ((c.start - from) / step).toInt().coerceAtLeast(0); val e = ((c.end - from) / step).toInt().coerceAtMost(n - 1)
            for (i in s..e) if (i in 0 until n) a[i] = 1f
        }
        return a
    }

    /** Pearson correlation between the window's speech and the subtitle activity shifted by [k] steps. */
    private fun corr(a: FloatArray, sub: FloatArray, base: Int, k: Int): Double {
        val n = a.size; var sa = 0.0; var sb = 0.0; var sab = 0.0; var saa = 0.0; var sbb = 0.0
        for (i in 0 until n) { val j = base + i + k; val y = if (j in sub.indices) sub[j].toDouble() else 0.0; val x = a[i].toDouble()
            sa += x; sb += y; sab += x * y; saa += x * x; sbb += y * y }
        val va = saa - sa * sa / n; val vb = sbb - sb * sb / n
        return if (va <= 1e-9 || vb <= 1e-9) 0.0 else (sab - sa * sb / n) / Math.sqrt(va * vb)
    }

    /** Fewest speech spans a listened minute needs to count as evidence. */
    const val MIN_SPANS = 6

    /** [MIN_SPANS] scaled to a stretch of [lengthMs] (6.11: stretches are 20 s, which need 2). */
    fun minSpans(lengthMs: Long): Int = maxOf(2, Math.ceil(MIN_SPANS * lengthMs / 60_000.0).toInt()).coerceAtMost(MIN_SPANS)

    /**
     * Sparse-subtitle gate, applied only to the automatic first pass.
     * Returns true when the subtitle has too few cues per minute of audio to be worth listening to.
     * A real dialogue track typically has 8-20 cues/min; very sparse documentaries ~4/min.
     * The second clause catches trailer/sample subtitles that also stop early without punishing short films.
     * Never applied when track.translationUpdate is true, when knownTiming != null,
     * or for the manual "Sync subtitles with video" — the user can always insist.
     */
    fun sparse(cues: List<Cue>, durationMs: Long, translationUpdate: Boolean): Boolean {
        if (translationUpdate) return false // still filling in, don't gate
        if (durationMs <= 0) return false // no duration info, don't gate
        val perMinute = cues.size * 60_000.0 / durationMs
        val reach = cues.maxOf { it.end }.toDouble() / durationMs
        return perMinute < 2.0 || (perMinute < 4.0 && reach < 0.4)
    }

    /**
     * The verdict on several listened stretches against one subtitle: [offset] = ms the subtitle runs ahead of the
     * speech (the shift to apply is −offset), [r] = averaged correlation at that lag, [margin] = how far it stands
     * above the best lag more than 2 s away, [agree] = stretches whose own best lag is within 0.5 s of it.
     */
    class Match(val offset: Long, val r: Double, val margin: Double, val agree: Int, val windows: Int, val accepted: Boolean) {
        override fun toString() = "offset=$offset r=%.2f margin=%.2f agree=$agree/$windows accepted=$accepted".format(java.util.Locale.ROOT, r, margin)
    }

    /**
     * Times a subtitle against everything heard so far.
     *
     * 6.11: all heard stretches are pooled into one correlation over ±200 s (every 100 ms of heard sound counts the
     * same, instead of averaging per-stretch correlations), and the verdict is weighed after every 20 s stretch once
     * [MIN_HEARD_MS] were heard, instead of every 60 s. The robustness test stays: the first and the second half of
     * what was heard must each peak within 0.5 s of the pooled lag on their own.
     *
     * Why the gate: a single 45 s stretch is not enough evidence for a ±200 s search (5.3.1: on Tulsa King S04E08
     * single stretches applied a wrong shift in 29% of attempts). On the same episode from 61 starting points
     * ([MatchWindowsTest]): no wrong shift; median time to a verdict 160 s (was 180 s with 60 s stretches) and 4 of 61
     * undecided within 4 minutes (was 9). Also tested with true shifts of +25, −70 and +150 s, and with the other
     * episode's and mirrored subtitles at several shifts (none accepted in up to 8 minutes). Deciding before 2
     * minutes was tried and dropped: at 60 to 80 s the other episode's subtitle (it shares the recap) was accepted in
     * 13 of 427 simulated attempts.
     *
     * Accepted when the pooled r ≥ 0.30, its margin over the best lag more than 2 s away ≥ 0.10, and both halves agree.
     * Null when there is not enough to weigh yet (under 2 stretches or [MIN_POOLED_SPANS] speech spans).
     */
    fun matchWindows(cues: List<Cue>, wins: List<Win>): Match? {
        val use = wins.filter { it.end - it.start >= 5_000 }.sortedBy { it.start }
        if (cues.size < 20 || use.size < 2 || use.sumOf { it.spans.size } < MIN_POOLED_SPANS) return null
        val lo = (use.minOf { it.start } - SEARCH - 5000).coerceAtLeast(-SEARCH)
        val hi = max(cues.maxOf { it.end }, use.maxOf { it.end }) + SEARCH
        val kMax = (SEARCH / STEP).toInt()
        val sub = mask(cues, lo, hi, STEP)
        val parts = use.map { w -> Pooled.of(mask(w.spans, w.start, w.end, STEP), sub, ((w.start - lo) / STEP).toInt(), kMax) }
        val all = Pooled.sum(parts)
        val curve = all.curve()
        val bi = curve.indices.maxBy { curve[it] }
        var second = -1.0
        for (i in curve.indices) if (abs(i - bi) > 20 && curve[i] > second) second = curve[i]
        val margin = curve[bi] - second
        val half = parts.size / 2
        val halves = listOf(Pooled.sum(parts.subList(0, half)), Pooled.sum(parts.subList(half, parts.size)))
        val agree = halves.count { h -> val c = h.curve(); abs(c.indices.maxBy { c[it] } - bi) <= 5 }
        val heardMs = use.sumOf { it.end - it.start }
        // a winner at the end of the search is the mask running out, not a lag: never accepted
        val accepted = heardMs >= MIN_HEARD_MS && agree == 2 && lagInReach((bi - kMax) * STEP) &&
            curve[bi] >= 0.30 && margin >= 0.10
        // refine at 20 ms around the winner, pooled over all stretches
        val sub20 = mask(cues, lo, hi, 20)
        val a20 = use.map { mask(it.spans, it.start, it.end, 20) to ((it.start - lo) / 20).toInt() }
        val k0 = (bi - kMax) * 5
        val bestK = (k0 - 6..k0 + 6).maxBy { k -> pooledCorr(a20, sub20, k) }
        return Match(bestK * 20L, curve[bi], margin, agree, use.size, accepted)
    }

    /** Fewest speech spans, over everything heard, before a verdict is attempted. */
    const val MIN_POOLED_SPANS = 12
    /** Least sound heard before a verdict can be accepted. */
    const val MIN_HEARD_MS = 120_000L

    /** Running sums for a Pearson correlation of binary masks at every lag, which add up across stretches. */
    private class Pooled(val n: Long, val sa: Double, val sb: DoubleArray, val sab: DoubleArray) {
        fun curve(): DoubleArray {
            val va = sa - sa * sa / n
            return DoubleArray(sb.size) { i ->
                val vb = sb[i] - sb[i] * sb[i] / n
                if (va <= 1e-9 || vb <= 1e-9) 0.0 else (sab[i] - sa * sb[i] / n) / Math.sqrt(va * vb)
            }
        }
        companion object {
            fun of(a: FloatArray, sub: FloatArray, base: Int, kMax: Int): Pooled {
                val sb = DoubleArray(2 * kMax + 1); val sab = DoubleArray(2 * kMax + 1)
                var sa = 0.0
                for (x in a) sa += x
                for (k in -kMax..kMax) {
                    var b = 0.0; var ab = 0.0
                    for (i in a.indices) { val j = base + i + k; if (j in sub.indices) { val y = sub[j]; b += y; ab += a[i] * y } }
                    sb[k + kMax] = b; sab[k + kMax] = ab
                }
                return Pooled(a.size.toLong(), sa, sb, sab)
            }
            fun sum(ps: List<Pooled>): Pooled {
                val size = ps.first().sb.size
                val sb = DoubleArray(size); val sab = DoubleArray(size)
                for (p in ps) for (i in 0 until size) { sb[i] += p.sb[i]; sab[i] += p.sab[i] }
                return Pooled(ps.sumOf { it.n }, ps.sumOf { it.sa }, sb, sab)
            }
        }
    }

    private fun pooledCorr(parts: List<Pair<FloatArray, Int>>, sub: FloatArray, k: Int): Double {
        var n = 0L; var sa = 0.0; var sb = 0.0; var sab = 0.0
        for ((a, base) in parts) for (i in a.indices) {
            val j = base + i + k; val y = if (j in sub.indices) sub[j].toDouble() else 0.0
            n++; sa += a[i]; sb += y; sab += a[i] * y
        }
        val va = sa - sa * sa / n; val vb = sb - sb * sb / n
        return if (va <= 1e-9 || vb <= 1e-9) 0.0 else (sab - sa * sb / n) / Math.sqrt(va * vb)
    }

    private class Fit(val centre: Long, val offset: Long, val r: Double, val r0: Double, val rMed: Double)

    /** For each window: how far (ms) subtitle activity has to be read ahead to line up with the speech, and how well. */
    private fun fits(cues: List<Cue>, wins: List<Win>): List<Fit> {
        if (cues.isEmpty()) return emptyList()
        val lo = (wins.minOf { it.start } - SEARCH - 5000).coerceAtLeast(-SEARCH)
        val hi = max(cues.maxOf { it.end }, wins.maxOf { it.end }) + SEARCH
        val sub = mask(cues, lo, hi, STEP)
        val out = ArrayList<Fit>()
        for (w in wins) {
            if (w.spans.size < 8) continue
            val a = mask(w.spans, w.start, w.end, STEP)
            val base = ((w.start - lo) / STEP).toInt()
            val kMax = (SEARCH / STEP).toInt()
            val rs = DoubleArray(2 * kMax + 1) { corr(a, sub, base, it - kMax) }
            var bi = 0; for (i in rs.indices) if (rs[i] > rs[bi]) bi = i
            // the search ran out while the correlation was still rising: not a lag this window can vouch for
            if (!lagInReach((bi - kMax) * STEP)) continue
            // refine at 20 ms around the winner
            val sub20 = mask(cues, lo, hi, 20); val a20 = mask(w.spans, w.start, w.end, 20); val base20 = ((w.start - lo) / 20).toInt()
            var bestK = (bi - kMax) * 5; var bestR = -1.0
            for (k in (bi - kMax) * 5 - 6..(bi - kMax) * 5 + 6) { val r = corr(a20, sub20, base20, k); if (r > bestR) { bestR = r; bestK = k } }
            val sorted = rs.sorted()
            out += Fit((w.start + w.end) / 2, bestK * 20L, rs[bi], rs[kMax], sorted[sorted.size / 2])
        }
        return out
    }

    /**
     * Decides whether the subtitle matches the audio, is shifted by a constant, or drifts like a frame-rate mismatch.
     * Needs several windows to agree, otherwise it says nothing (the caller keeps its length check).
     */
    fun verdict(cues: List<Cue>, wins: List<Win>, durationMs: Long): SyncVerdict {
        if (cues.size < 5) return SyncVerdict("rejected", note = "Almost empty subtitle")
        val fs = fits(cues, wins).filter { it.r >= 0.25 && it.r - it.rMed >= 0.12 }
        val ref = "the audio track"
        val need = if (wins.size >= 3) 2 else 1
        // constant shift: windows that agree within 400 ms
        var best: List<Fit> = emptyList()
        for (f in fs) { val g = fs.filter { Math.abs(it.offset - f.offset) <= 800 }; if (g.size > best.size) best = g }
        if (best.size >= need && best.size * 2 > fs.size - 0 || best.size >= 3) {
            val off = best.map { it.offset }.sorted()[best.size / 2]
            val conf = (best.size.toDouble() / max(wins.size, 1)).coerceAtMost(1.0) * best.map { it.r }.average().coerceAtMost(1.0) * 1.4
            if (Math.abs(off) < 250) return SyncVerdict("ok", conf = conf.coerceIn(0.4, 1.0), reference = ref, note = "Matches the speech in the $ref")
            return SyncVerdict("synced", 1.0, -off, conf.coerceIn(0.4, 1.0), ref, "Shifted " + "%+.1f s".format(-off / 1000.0).replace("-", "−") + " (timed against the audio)")
        }
        // drift: offsets move linearly with time, like a 25 ↔ 23.976 fps mismatch
        if (fs.size >= 3) {
            val a = fs.minByOrNull { it.centre }!!; val b = fs.maxByOrNull { it.centre }!!
            if (b.centre - a.centre > 600_000) {
                val m = (b.offset - a.offset).toDouble() / (b.centre - a.centre)
                val scale = 1.0 / (1.0 + m)
                val snapped = Aligner.SCALES.minByOrNull { Math.abs(it - scale) }
                if (snapped != null && Math.abs(snapped - 1.0) > 0.002 && Math.abs(snapped - scale) < 0.003) {
                    val c0 = a.offset - m * a.centre
                    val ok = fs.all { Math.abs(it.offset - (m * it.centre + c0)) <= 500 }
                    if (ok) { val bb = (-c0 * snapped).toLong()
                        return SyncVerdict("fps", snapped, bb, 0.6, ref, "Frame rate fixed ${SyncEngine.fpsLabel(snapped) ?: "×%.4f".format(snapped)} (timed against the audio)") }
                }
            }
        }
        return SyncVerdict("unverified", note = "Couldn't match the audio").let { SyncEngine.durationOnly(cues, durationMs).let { d -> if (d.status == "lengthok") d.copy(note = "Audio check inconclusive; " + d.note) else d } }
    }
}
