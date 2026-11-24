package gr.fletouris.stremioffline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class SplitSyncTest {
    private val FILM = 100 * 60_000L

    private fun film(seed: Int): List<Cue> {
        val r = Random(seed); val out = ArrayList<Cue>(); var t = 30_000L
        while (t < FILM - 120_000) {
            val d = r.nextLong(800, 4500); out += Cue(t, t + d, "line ${out.size}")
            t += d + (if (r.nextInt(12) == 0) r.nextLong(8_000, 40_000) else r.nextLong(200, 3500))
        }
        return out
    }

    /** Another translator / language: merges, splits, jitter, dropped lines. */
    private fun retranslate(src: List<Cue>, seed: Int): List<Cue> {
        val r = Random(seed); val out = ArrayList<Cue>(); var i = 0
        while (i < src.size) {
            val c = src[i]
            when {
                r.nextInt(10) == 0 -> { i++; continue }
                r.nextInt(6) == 0 && i + 1 < src.size && src[i + 1].start - c.end < 1200 -> { out += Cue(c.start, src[i + 1].end, "μαζί"); i += 2; continue }
                r.nextInt(8) == 0 && c.end - c.start > 2500 -> { val m = (c.start + c.end) / 2; out += Cue(c.start, m - 40, "α"); out += Cue(m, c.end, "β") }
                else -> out += Cue(c.start + r.nextLong(-120, 120), c.end + r.nextLong(-200, 200), "Ελληνικά")
            }
            i++
        }
        return out
    }

    @Test fun constantDelayAcrossLanguages() {
        val en = film(1); val gr = retranslate(en, 2).map { it.copy(start = it.start + 2300, end = it.end + 2300) }
        val f = SplitSync.align(en, gr)
        assertTrue(f.reason, f.ok); assertEquals(0, f.splits)
        assertTrue("delay ${f.segments[0].delay}", abs(f.segments[0].delay + 2300) <= 60)
    }

    @Test fun palSpeedUpIsFound() {
        val en = film(3); val truth = retranslate(en, 4); val k = 23.976 / 25
        val pal = truth.map { Cue((it.start * k).toLong() + 800, (it.end * k).toLong() + 800, it.text) }
        val f = SplitSync.align(en, pal)
        assertTrue(f.ok); assertEquals(25 / 23.976, f.scale, 1e-3)
        val err = pal.indices.map { abs(f.map(pal[it].start) - truth[it].start) }.average()
        assertTrue("err $err", err < 120)
    }

    @Test fun tvCutWithAdBreaksIsRetimedPartByPart() {
        val web = film(7)
        fun cut(t: Long) = if (t < 25 * 60_000) t else if (t < 60 * 60_000) t - 40_000 else t - 135_000
        val tv = retranslate(web, 8).map { Cue(cut(it.start), cut(it.end), it.text) }
        val greek = retranslate(web, 9)
        val f = SplitSync.align(tv, greek)
        assertTrue(f.reason, f.ok); assertTrue("splits ${f.splits}", f.splits >= 2)
        val bad = greek.count { abs(f.map(it.start) - cut(it.start)) > 400 }
        assertTrue("$bad of ${greek.size} off", bad.toDouble() / greek.size < 0.03)
        // the verdict applies the parts
        val v = SplitSync.verdict(greek, tv, "ref")
        assertEquals("split", v.status)
        val fixed = v.apply(greek)
        val off = fixed.count { c -> tv.none { abs(it.start - c.start) < 450 } }
        assertTrue("$off lines without a partner", off.toDouble() / fixed.size < 0.25)
    }

    @Test fun slowNonStandardDriftIsOneScaleNotAStaircase() {
        val en = film(31); val truth = retranslate(en, 32); val k = 1 / 1.0021            // 0.21% speed difference
        val sub = truth.map { Cue((it.start * k).toLong() + 600, (it.end * k).toLong() + 600, it.text) }
        val f = SplitSync.align(en, sub)
        assertTrue(f.ok); assertEquals(0, f.splits); assertEquals(1.0021, f.scale, 4e-4)
        val err = sub.indices.map { abs(f.map(sub[it].start) - truth[it].start) }.average()
        assertTrue("err $err", err < 150)
    }

    @Test fun wrongFilmIsNotFixed() {
        val f = SplitSync.align(film(11), retranslate(film(12), 13))
        assertTrue("conf ${f.confidence}", !f.ok || f.confidence < 0.3)
        assertFalse(SplitSync.verdict(retranslate(film(12), 13), film(11), "ref").changes)
    }

    @Test fun inSyncStaysUntouched() {
        val en = film(14); val v = SplitSync.verdict(retranslate(en, 15), en, "ref")
        assertEquals("ok", v.status)
    }

    @Test fun speechSpansWorkAsReference() {
        // speech = the true dialogue, a bit shorter than subtitle display time, plus some noise bursts
        val truth = film(21); val r = Random(22)
        val speech = truth.map { Cue(it.start + 150, it.end - 300, "") }.filter { it.end > it.start } +
            (0 until 120).map { val t = r.nextLong(0, FILM); Cue(t, t + r.nextLong(200, 900), "") }
        val gr = retranslate(truth, 23).map { it.copy(start = it.start - 4100, end = it.end - 4100) }
        val v = SplitSync.verdict(gr, speech.sortedBy { it.start }, "the audio track")
        assertEquals("synced", v.status)
        assertTrue("b ${v.b}", abs(v.b - 4100) < 250)
    }

    @Test fun fftRoundTrip() {
        val re = DoubleArray(16) { (it * 7 % 5).toDouble() }; val im = DoubleArray(16); val orig = re.copyOf()
        SplitSync.fft(re, im); SplitSync.fft(re, im, true)
        for (i in re.indices) assertEquals(orig[i], re[i], 1e-9)
    }
}

class ReleaseRankTest {
    @Test fun parsesReleases() {
        val r = Release.parse("Dune.Part.Two.2024.1080p.AMZN.WEB-DL.DDP5.1.H.264-FLUX.mkv")
        assertEquals("web", r.source); assertEquals("webdl", r.webKind); assertEquals("flux", r.group); assertEquals("1080p", r.resolution)
        assertTrue("amzn" in r.services)
        assertEquals("tv", Release.parse("Show.S01E01.720p.HDTV.x264-KILLERS").source)
        assertEquals("cam", Release.parse("Movie.2024.HDCAM.x264-XYZ").source)
        assertEquals("dvd", Release.parse("Movie.2004.DVDRip.XviD-AAA").source)
        assertEquals("extended", Release.parse("LOTR.2001.Extended.1080p.BluRay.x264").edition)
    }

    @Test fun subtitleForTheSameReleaseScoresHighCamLow() {
        val v = Release.parse("Film.2023.1080p.WEB-DL.H264-GOOD")
        assertTrue(ReleaseMatch.score(v, Release.parse("Film.2023.1080p.WEB-DL.H264-GOOD")) >= 40)
        assertTrue(ReleaseMatch.score(v, Release.parse("Film.2023.HDCAM-BAD")) < -20)
        assertTrue(ReleaseMatch.score(v, Release.parse("Film.2023.DVDRip.XviD-OLD"), 25.0) < 0)
        assertTrue(ReleaseMatch.score(v, Release.parse("Film.2023.Extended.1080p.WEB-DL-GOOD")) < 20)
    }

    private fun input(label: String, size: Double, sub: Int? = null, order: Int = 0) =
        StreamRank.Input(label, label, U.qualityTokens(label), StreamRank.LADDER.firstOrNull { it in U.qualityTokens(label) }, (size * 1_073_741_824).toLong(), order, sub)

    @Test fun tabletPrefers1080pDigitalSdrOver4kHdrAndCams() {
        val caps = DeviceCaps.TABLET
        fun sc(i: StreamRank.Input) = StreamRank.score(i, caps, "auto", true).score
        val web1080 = sc(input("Film.2023.1080p.WEB-DL.x265-GOOD", 3.0))
        assertTrue(web1080 > sc(input("Film.2023.2160p.WEB-DL.DV.HDR.x265-GOOD", 16.0)))
        assertTrue(web1080 > sc(input("Film.2023.1080p.WEB-DL.DV.x265-GOOD", 3.0)))     // DV-only: wrong colours here
        assertTrue(web1080 > sc(input("Film.2023.1080p.WEB-DL.AV1-GOOD", 2.0)))          // no AV1 decoder
        assertTrue(web1080 > sc(input("Film.2023.1080p.HDTV.x264-TV", 3.0)))
        assertTrue(sc(input("Film.2023.720p.WEB-DL.x264-GOOD", 1.5)) > sc(input("Film.2023.1080p.HDCAM-CAM", 2.0)))
        assertTrue(web1080 > sc(input("Film.2023.1080p.BluRay.REMUX.AVC.DTS-HD-BIG", 30.0)))
    }

    @Test fun aStreamWithAMatchingGreekSubtitleWins() {
        val caps = DeviceCaps.TABLET
        val noSub = StreamRank.score(input("Old.Film.1999.1080p.WEB-DL.x264-NEW", 4.0, sub = -5), caps, "auto", true).score
        val withSub = StreamRank.score(input("Old.Film.1999.1080p.BluRay.x264-OLDGRP", 6.0, sub = 55, order = 3), caps, "auto", true).score
        assertTrue("$withSub vs $noSub", withSub > noSub)
    }

    @Test fun bestResolutionFollowsTheScreen() {
        assertEquals("1080p", DeviceCaps.TABLET.bestRes)
        assertEquals("2160p", DeviceCaps.TABLET.copy(screenShort = 1800).bestRes)
    }
}

class SpeechDetectTest {
    @Test fun quietDialogueInQuietScenesAndNoMusicInLoudOnes() {
        val hop = 20; val n = 6 * 60_000 / hop; val r = Random(5)
        val band = DoubleArray(n); val full = DoubleArray(n); val cnt = IntArray(n) { 1 }
        val truth = BooleanArray(n)
        for (i in 0 until n) {
            val t = i * hop
            val loudScene = t in 120_000..240_000                                // music + effects for two minutes
            val noise = if (loudScene) 0.02 else 0.0005
            val talking = (t / 1500) % 3 != 2 && t % 20_000 < 15_000             // dialogue rhythm
            val voice = if (talking) (if (loudScene) 0.08 else 0.006) else 0.0  // quiet speech in quiet scenes
            truth[i] = talking
            band[i] = (voice + noise * (0.7 + 0.6 * r.nextDouble())) * 1.0
            full[i] = band[i] + (if (loudScene) 0.2 else 0.001)                   // loud scenes: bass-heavy music
        }
        val spans = AudioSpeech.detect(band, cnt, 0, full)
        val hit = BooleanArray(n); spans.forEach { s -> for (i in (s.start / hop).toInt() until (s.end / hop).toInt().coerceAtMost(n)) hit[i] = true }
        val quiet = (0 until n).filter { it * hop !in 120_000..240_000 }
        val recall = quiet.count { truth[it] && hit[it] }.toDouble() / quiet.count { truth[it] }
        assertTrue("quiet-scene recall $recall", recall > 0.8)
        val falseAlarm = quiet.count { !truth[it] && hit[it] }.toDouble() / quiet.count { !truth[it] }
        assertTrue("false alarms $falseAlarm", falseAlarm < 0.35)
    }
}

class StorageAwareTest {
    private val tv = DeviceCaps(2160, 3840, true, true, true, true, true, true, false)
    private fun input(label: String, gb: Double, budgetGb: Double?, movie: Boolean = true) =
        StreamRank.Input(label, label, U.qualityTokens(label), StreamRank.LADDER.firstOrNull { it in U.qualityTokens(label) }, (gb * 1_073_741_824).toLong(), 0,
            isMovie = movie, budget = budgetGb?.let { (it * 1_073_741_824).toLong() })

    @Test fun tvStreamsIn4kButDownloadsWhatFits() {
        // streaming on the 4K TV box: 4K HDR wins
        val s4k = StreamRank.score(input("Film.2024.2160p.WEB-DL.DV.HDR.x265-GOOD", 16.0, null), tv, "auto", true).score
        val s1080 = StreamRank.score(input("Film.2024.1080p.WEB-DL.x265-GOOD", 4.0, null), tv, "auto", true).score
        assertTrue("stream $s4k vs $s1080", s4k > s1080)
        // downloading with 23 GB free (budget ~8 GB): 1080p wins, the 16 GB 4K file is too big
        val d4k = StreamRank.score(input("Film.2024.2160p.WEB-DL.DV.HDR.x265-GOOD", 16.0, 8.0), tv, "auto", true).score
        val d1080 = StreamRank.score(input("Film.2024.1080p.WEB-DL.x265-GOOD", 4.0, 8.0), tv, "auto", true).score
        assertTrue("download $d4k vs $d1080", d1080 > d4k)
        assertEquals("1080p", StreamRank.autoRes(tv, true, 8L shl 30))
        assertEquals("2160p", StreamRank.autoRes(tv, true, 40L shl 30))
        assertEquals("1080p", StreamRank.autoRes(DeviceCaps.TABLET, true, null))
    }
}

class AtmosTest {
    @Test fun ddPlusAtmosIsNotTrueHd() {
        val l = "Film.2024.1080p.WEB-DL.DDP5.1.Atmos.H.264-GOOD"
        val sc = StreamRank.score(StreamRank.Input(l, l, U.qualityTokens(l), "1080p", 4L shl 30, 0), DeviceCaps.TABLET, "auto", true)
        assertFalse(sc.why.any { it.contains("TrueHD") })
        val t = "Film.2024.1080p.BluRay.TrueHD.7.1.Atmos.x264-GOOD"
        assertTrue(StreamRank.score(StreamRank.Input(t, t, U.qualityTokens(t), "1080p", 8L shl 30, 0), DeviceCaps.TABLET, "auto", true).why.any { it.contains("TrueHD") })
    }
}
