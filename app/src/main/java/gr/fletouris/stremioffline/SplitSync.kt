package gr.fletouris.stremioffline

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * Split-aware timing alignment (alass-style), independent of language — the same engine as the Pi addon's
 * src/splitsync.js.
 *
 * Lines a subtitle up with a timing reference by comparing *when* lines are on screen (or, with the audio track
 * as reference, when people speak), never what they say. One pass finds:
 *  • a constant delay
 *  • a frame-rate stretch (25 ↔ 23.976 / 24 / 29.97 / 30 fps, PAL speed-up) — the subtitle's own fps is a hint
 *  • different cuts (TV/DVR ad breaks, recaps, extended scenes): each part gets its own delay
 *
 * 1. Both tracks become on/off masks at 100 ms; FFT cross-correlation gives the best delay for every ratio.
 * 2. The same correlation over 10-minute stretches proposes delays for individual parts.
 * 3. Dynamic programming picks a delay per line among those, with a penalty for every change of delay.
 * 4. Short or unconvincing parts are folded into their neighbours; each delay is fine-tuned at 10 ms.
 */
object SplitSync {
    private const val STEP = 100L
    private val NOISE = longArrayOf(23_000, -41_000, 67_000, -97_000, 131_000, -173_000)

    data class Segment(val from: Int, val at: Long, val delay: Long)
    data class Fit(
        val ok: Boolean, val scale: Double, val segments: List<Segment>, val score: Double, val globalScore: Double,
        val baseScore: Double, val confidence: Double, val reason: String? = null,
    ) {
        val splits get() = segments.size - 1
        /** New time for an original time [t] (parts start at their first line's original time). */
        fun map(t: Long): Long {
            var d = segments[0].delay
            for (s in segments) { if (t >= s.at - 1) d = s.delay else break }
            return (t * scale).roundToLong() + d
        }
        fun apply(cues: List<Cue>): List<Cue> = cues.mapNotNull {
            val s = map(it.start); val e = s + ((it.end - it.start) * scale).roundToLong()
            if (e <= 0) null else Cue(max(0, s), e, it.text)
        }.sortedBy { it.start }
    }

    // ------------------------------------------------------------------ FFT (iterative radix-2)

    internal fun fft(re: DoubleArray, im: DoubleArray, inverse: Boolean = false) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t }
        }
        var len = 2
        while (len <= n) {
            val ang = (if (inverse) 2 else -2) * PI / len
            val wr = cos(ang); val wi = sin(ang); val half = len shr 1
            var i = 0
            while (i < n) {
                var cr = 1.0; var ci = 0.0
                for (k in 0 until half) {
                    val a = i + k; val b = a + half
                    val xr = re[b] * cr - im[b] * ci; val xi = re[b] * ci + im[b] * cr
                    re[b] = re[a] - xr; im[b] = im[a] - xi; re[a] += xr; im[a] += xi
                    val t = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = t
                }
                i += len
            }
            len = len shl 1
        }
        if (inverse) for (i in 0 until n) { re[i] /= n; im[i] /= n }
    }

    // ------------------------------------------------------------------ intervals

    private class Iv(val s: DoubleArray, val e: DoubleArray) {
        val size get() = s.size
        val total: Double by lazy { var t = 0.0; for (i in s.indices) t += e[i] - s[i]; t }
        /** ms of [a, b] covered (merged, sorted intervals; binary search). */
        fun covered(a: Double, b: Double): Double {
            var lo = 0; var hi = s.size
            while (lo < hi) { val m = (lo + hi) ushr 1; if (e[m] <= a) lo = m + 1 else hi = m }
            var n = 0.0; var i = lo
            while (i < s.size && s[i] < b) { n += max(0.0, min(b, e[i]) - max(a, s[i])); i++ }
            return n
        }
        fun span() = if (s.isEmpty()) 0.0 else e[e.size - 1] - s[0]
    }

    private fun union(cues: List<Cue>, scale: Double = 1.0, offset: Double = 0.0): Iv {
        val iv = cues.map { Pair(it.start * scale + offset, it.end * scale + offset) }.filter { it.second > it.first }.sortedBy { it.first }
        val s = ArrayList<Double>(); val e = ArrayList<Double>()
        for ((a, b) in iv) {
            if (s.isNotEmpty() && a <= e[e.size - 1]) { if (b > e[e.size - 1]) e[e.size - 1] = b } else { s += a; e += b }
        }
        return Iv(s.toDoubleArray(), e.toDoubleArray())
    }

    private fun fill(arr: DoubleArray, iv: Iv, origin: Double) {
        for (k in 0 until iv.size) {
            val a = max(0, floor((iv.s[k] - origin) / STEP).toInt()); val b = min(arr.size - 1, ceil((iv.e[k] - origin) / STEP).toInt())
            for (i in a until b) arr[i] = 1.0
        }
    }

    private class Prepared(val n: Int, val origin: Double, val re: DoubleArray, val im: DoubleArray, val k: Int)

    private fun prepare(ref: Iv, tgtEnd: Double, maxShift: Long): Prepared {
        val refEnd = if (ref.size > 0) ref.e[ref.size - 1] else 0.0
        val span = max(refEnd, tgtEnd * 1.27) + 2 * maxShift + 10_000
        val cells = ceil(span / STEP).toInt()
        var n = 1; while (n < cells * 2) n = n shl 1
        val origin = -maxShift - 5000.0
        val re = DoubleArray(n); val im = DoubleArray(n)
        fill(re, ref, origin); fft(re, im)
        return Prepared(n, origin, re, im, ceil(maxShift.toDouble() / STEP).toInt())
    }

    /** Overlap (ms) for every delay in ±maxShift; index k+K ↔ subtitle moved later by k·STEP ms. */
    private fun correlate(p: Prepared, tgt: Iv): DoubleArray {
        val re = DoubleArray(p.n); val im = DoubleArray(p.n)
        fill(re, tgt, p.origin); fft(re, im)
        for (i in 0 until p.n) {
            val a = p.re[i]; val b = p.im[i]; val c = re[i]; val d = im[i]
            re[i] = a * c + b * d; im[i] = b * c - a * d
        }
        fft(re, im, true)
        return DoubleArray(2 * p.k + 1) { re[(it - p.k + p.n) % p.n] * STEP }
    }

    /** Like [correlate] but for one stretch of the subtitle and delays in [lo, hi] ms only — a small FFT. Index 0 ↔ lo. */
    private fun correlateLocal(ref: Iv, tgt: Iv, lo: Long, hi: Long): DoubleArray {
        if (tgt.size == 0) return DoubleArray(1)
        val t0 = tgt.s[0]; val t1 = tgt.e[tgt.size - 1]
        val origin = t0 + lo - 2 * STEP
        val cells = ceil((t1 + hi - origin) / STEP).toInt() + 4
        var n = 1; while (n < cells * 2) n = n shl 1
        val rr = DoubleArray(n); val ri = DoubleArray(n); val tr = DoubleArray(n); val ti = DoubleArray(n)
        val keep = (0 until ref.size).filter { ref.e[it] >= origin && ref.s[it] <= t1 + hi + STEP }
        fill(rr, Iv(DoubleArray(keep.size) { ref.s[keep[it]] }, DoubleArray(keep.size) { ref.e[keep[it]] }), origin)
        fill(tr, Iv(DoubleArray(tgt.size) { tgt.s[it] + lo }, DoubleArray(tgt.size) { tgt.e[it] + lo }), origin)
        fft(rr, ri); fft(tr, ti)
        for (i in 0 until n) { val a = rr[i]; val b = ri[i]; val c = tr[i]; val d = ti[i]; rr[i] = a * c + b * d; ri[i] = b * c - a * d }
        fft(rr, ri, true)
        val k = ceil((hi - lo).toDouble() / STEP).toInt()
        return DoubleArray(k + 1) { rr[it] * STEP }
    }

    private fun peaks(corr: DoubleArray, k: Int, count: Int, gap: Int = 6): List<Pair<Long, Double>> {
        val order = corr.indices.sortedByDescending { corr[it] }
        val out = ArrayList<Int>()
        for (i in order) { if (out.size >= count) break; if (out.all { abs(it - i) > gap }) out += i }
        return out.map { (it - k) * STEP to corr[it] }
    }

    // ------------------------------------------------------------------ alignment

    /**
     * Aligns [tgt] onto [ref] (reference cues or speech spans — only times are used).
     * [scaleHint] = subtitle fps / video fps when both are known (e.g. 25/23.976).
     */
    fun align(ref: List<Cue>, tgt: List<Cue>, scaleHint: Double? = null, maxShiftMs: Long = 600_000, splitPenalty: Double = 3.5,
              allowSplit: Boolean = true, minConfidence: Double = 0.3): Fit {
        fun fail(why: String) = Fit(false, 1.0, listOf(Segment(0, 0, 0)), 0.0, 0.0, 0.0, 0.0, why)
        if (ref.size < 10 || tgt.size < 10) return fail("not enough lines")
        val cues = tgt.sortedBy { it.start }
        val refIv = union(ref)
        val tgtEnd = cues.last().end.toDouble()
        val p = prepare(refIv, tgtEnd, maxShiftMs)

        fun share(sub: List<Cue>, scale: Double, delayFor: (Int) -> Double): Double {
            var hit = 0.0; var dur = 0.0
            sub.forEachIndexed { i, c -> val d = delayFor(i); val s = c.start * scale + d; val e = c.end * scale + d; hit += refIv.covered(s, e); dur += e - s }
            return if (dur > 0) hit / dur else 0.0
        }
        val baseScore = share(cues, 1.0) { 0.0 }

        // 1. global delay for every plausible frame-rate ratio
        val ratio = refIv.span() / max(1.0, union(cues).span())
        val plausible = Aligner.SCALES.filter { it == 1.0 || abs(ratio / it - 1) < 0.025 }
        val pool = if (plausible.size <= 1) Aligner.SCALES else plausible
        val scales = if (scaleHint != null && pool.none { abs(it - scaleHint) < 1e-4 }) pool + scaleHint else pool
        var bestScale = 1.0; var bestDelay = 0L; var bestAdj = -1.0; var bestCorr = DoubleArray(0)
        for (s in scales) {
            val iv = union(cues, s)
            val corr = correlate(p, iv)
            val top = peaks(corr, p.k, 1)[0]
            val norm = top.second / max(1.0, min(refIv.total, iv.total))
            val hinted = scaleHint != null && abs(s - scaleHint) < 1e-3
            val adj = norm - (if (s == 1.0 || hinted) 0.0 else 0.015)
            if (adj > bestAdj) { bestAdj = adj; bestScale = s; bestDelay = top.first; bestCorr = corr }
        }
        // A slow non-standard drift (re-encode, slightly different speed): when one delay doesn't fit the start and
        // the end alike, measure the delay near both ends (small FFTs) and try the scale that slope implies.
        fun thirdsOf(sc: Double, d: Long) = (0..2).map { q ->
            val part = cues.filter { c -> c.start * sc >= tgtEnd * sc * q / 3 && c.start * sc < tgtEnd * sc * (q + 1) / 3 }
            if (part.isEmpty()) 0.0 else share(part, sc) { d.toDouble() }
        }
        run {
            val th = thirdsOf(bestScale, bestDelay)
            if (th.max() - th.min() <= 0.05) return@run
            fun near(from: Double, to: Double): Pair<Double, Long>? {
                val part = cues.filter { c -> c.start * bestScale >= from && c.start * bestScale < to }
                if (part.size < 20) return null
                val iv = union(part, bestScale)
                val lo = bestDelay - 60_000
                val corr = correlateLocal(refIv, iv, lo, bestDelay + 60_000)
                val (d, v) = peaks(corr, 0, 1)[0]
                return if (v / max(1.0, iv.total) >= 0.35) (from + to) / 2 to d + lo else null
            }
            val end = tgtEnd * bestScale
            val a = near(end * 0.05, end * 0.05 + 900_000) ?: return@run
            val b = near(end * 0.95 - 900_000, end * 0.95) ?: return@run
            if (b.first - a.first <= 1_200_000) return@run
            val slope = (b.second - a.second) / (b.first - a.first)
            if (abs(slope) <= 0.0003 || abs(slope) >= 0.01) return@run
            val sc = bestScale * (1 + slope)
            val iv = union(cues, sc)
            val corr = correlate(p, iv)
            val top = peaks(corr, p.k, 1)[0]
            val norm = top.second / max(1.0, min(refIv.total, iv.total))
            if (norm > bestAdj + 0.01) { bestAdj = norm; bestScale = sc; bestDelay = top.first; bestCorr = corr }
        }
        val scale = bestScale
        fun at(idx: IntRange, d: Double): Double { var n = 0.0; for (i in idx) { val c = cues[i]; n += refIv.covered(c.start * scale + d, c.end * scale + d) }; return n }
        fun fine(delay: Long, idx: IntRange): Long {
            var bd = delay; var bs = -1.0; var d = delay - 120
            while (d <= delay + 120) { val sc = at(idx, d.toDouble()); if (sc > bs) { bs = sc; bd = d }; d += 10 }
            return bd
        }
        val all = cues.indices
        val globalDelay = fine(bestDelay, all)
        val globalScore = share(cues, scale) { globalDelay.toDouble() }

        // 2. candidate delays (skipped when one delay fits every third of the film equally well)
        val cand = ArrayList<Long>()
        peaks(bestCorr, p.k, 4).forEach { cand += it.first }
        cand += globalDelay
        val thirds = thirdsOf(scale, globalDelay).map { if (it == 0.0) globalScore else it }
        val even = thirds.min() >= globalScore - 0.05
        if (allowSplit && !even) {
            var w = 0.0
            while (w < tgtEnd * scale) {
                val part = cues.filter { c -> c.start * scale >= w && c.start * scale < w + 600_000 }
                if (part.size >= 12) {
                    // parts differ from the global delay by minutes at most (ad break, recap): ±3 min, small FFT
                    val iv = union(part, scale)
                    val lo = globalDelay - 180_000
                    for ((d, v) in peaks(correlateLocal(refIv, iv, lo, globalDelay + 180_000), 0, 2)) if (v / max(1.0, iv.total) >= 0.3) cand += d + lo
                }
                w += 300_000
            }
        }
        val delays = ArrayList<Long>()
        for (d in cand.sorted()) if (delays.isEmpty() || d - delays.last() > 150) delays += d

        // 3. DP: one delay per line, penalty per change
        val n = cues.size; val m = delays.size
        fun score(i: Int, d: Long): Double {
            val c = cues[i]; val s = c.start * scale + d; val e = c.end * scale + d
            return if (e > s) refIv.covered(s, e) / (e - s) else 0.0
        }
        var prev = DoubleArray(m) { score(0, delays[it]) + if (delays[it] == globalDelay) 1e-6 else 0.0 }
        val back = ArrayList<IntArray>(n)
        for (i in 1 until n) {
            var bj = 0; for (j in 1 until m) if (prev[j] > prev[bj]) bj = j
            val cur = DoubleArray(m); val bk = IntArray(m)
            for (j in 0 until m) {
                val stay = prev[j]; val jump = prev[bj] - splitPenalty
                if (stay >= jump) { cur[j] = stay; bk[j] = j } else { cur[j] = jump; bk[j] = bj }
                cur[j] += score(i, delays[j])
            }
            back += bk; prev = cur
        }
        var j = 0; for (k in 1 until m) if (prev[k] > prev[j]) j = k
        val pick = IntArray(n); pick[n - 1] = j
        for (i in n - 1 downTo 1) { j = back[i - 1][j]; pick[i - 1] = j }

        // 4. parts: fold away short or unconvincing ones, merge equal neighbours, fine-tune
        data class Part(var from: Int, var delay: Long)
        var segs = ArrayList<Part>()
        for (i in 0 until n) if (segs.isEmpty() || pick[i] != pick[i - 1]) segs += Part(i, delays[pick[i]])
        fun range(k: Int) = segs[k].from until (if (k + 1 < segs.size) segs[k + 1].from else n)
        fun partConf(k: Int): Double {
            val idx = range(k); var dur = 0.0
            for (i in idx) dur += (cues[i].end - cues[i].start) * scale
            val sh = at(idx, segs[k].delay.toDouble()) / max(1.0, dur)
            val nz = NOISE.sumOf { at(idx, (segs[k].delay + it).toDouble()) } / NOISE.size / max(1.0, dur)
            return if (nz >= 0.999) 0.0 else (sh - nz) / (1 - nz)
        }
        while (segs.size > 1) {
            var worst = -1; var worstConf = Double.MAX_VALUE
            for (k in segs.indices) {
                val c = if (range(k).count() < 15) -1.0 else partConf(k)
                if (c < 0.45 && c < worstConf) { worst = k; worstConf = c }
            }
            if (worst < 0) break
            val left = if (worst > 0) segs[worst - 1] else null
            val right = if (worst + 1 < segs.size) segs[worst + 1] else null
            val idx = range(worst)
            fun fit(d: Long) = idx.sumOf { score(it, d) }
            val toLeft = right == null || (left != null && fit(left.delay) >= fit(right.delay))
            if (!toLeft) right!!.from = segs[worst].from
            segs.removeAt(worst)
        }
        val merged = ArrayList<Part>()
        for (s in segs) if (merged.isEmpty() || abs(s.delay - merged.last().delay) > 120) merged += s
        segs = merged
        for (k in segs.indices) segs[k].delay = fine(segs[k].delay, range(k))
        fun delayAt(i: Int): Long { var d = segs[0].delay; for (s in segs) { if (s.from <= i) d = s.delay else break }; return d }
        var final = if (segs.size > 1) share(cues, scale) { delayAt(it).toDouble() } else globalScore
        if (segs.size > 1 && final < globalScore + 0.04) { segs = arrayListOf(Part(0, globalDelay)); final = globalScore }
        val noise = NOISE.sumOf { o -> share(cues, scale) { (delayAt(it) + o).toDouble() } } / NOISE.size
        val conf = if (noise >= 0.999) 0.0 else ((final - noise) / (1 - noise)).coerceIn(0.0, 1.0)
        val out = segs.map { Segment(it.from, cues[it.from].start, it.delay) }
        return Fit(conf >= minConfidence, scale, out, final, globalScore, baseScore, conf,
            if (conf < minConfidence) "timing doesn't match (${(conf * 100).toInt()}%)" else null)
    }

    // ------------------------------------------------------------------ verdict for the sync pipeline

    /** Same contract as [SyncEngine.withReference], with split-aware alignment. */
    fun verdict(tgt: List<Cue>, ref: List<Cue>, refName: String, durationMs: Long = 0, scaleHint: Double? = null): SyncVerdict {
        if (tgt.size < 5) return SyncVerdict("rejected", note = "Almost empty subtitle")
        val f = align(ref, tgt, scaleHint)
        if (!f.ok || f.confidence < SyncEngine.MIN_CONF) {
            val d = SyncEngine.durationOnly(tgt, durationMs)
            return d.copy(reference = refName, note = "Didn't match $refName; " + d.note)
        }
        val fps = abs(f.scale - 1) > 0.001
        val d0 = f.segments[0].delay
        val identity = !fps && f.splits == 0 && abs(d0) < 150
        if (identity) return SyncVerdict("ok", conf = f.confidence, reference = refName, note = "Matches $refName")
        val shift = { d: Long -> "%+.1f s".format(d / 1000.0).replace("-", "−") }
        if (f.splits > 0) {
            val note = (if (fps) "Frame rate fixed ${SyncEngine.fpsLabel(f.scale) ?: "×%.4f".format(f.scale)}, " else "") +
                "re-timed in ${f.segments.size} parts (cuts or ad breaks) against $refName"
            return SyncVerdict("split", f.scale, d0, f.confidence, refName, note, f.segments.map { it.at to it.delay })
        }
        val note = if (fps) "Frame rate fixed ${SyncEngine.fpsLabel(f.scale) ?: "×%.4f".format(f.scale)}" + (if (abs(d0) >= 150) ", shifted " + shift(d0) else "")
        else "Shifted " + shift(d0)
        return SyncVerdict(if (fps) "fps" else "synced", f.scale, d0, f.confidence, refName, "$note (against $refName)")
    }
}
