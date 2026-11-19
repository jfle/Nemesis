package gr.fletouris.stremioffline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.random.Random

class SubSyncTest {
    private val FILM = 100 * 60_000L

    /** A realistic dialogue track: ~1000 cues over 100 minutes. */
    private fun film(seed: Int): List<Cue> {
        val r = Random(seed); val out = ArrayList<Cue>(); var t = 30_000L
        while (t < FILM - 120_000) {
            val d = r.nextLong(800, 4500); out += Cue(t, t + d, "line ${out.size}")
            t += d + (if (r.nextInt(12) == 0) r.nextLong(8_000, 40_000) else r.nextLong(200, 3500))
        }
        return out
    }

    /** Same dialogue, but a different translator: merges/splits lines, jitters boundaries, drops some. */
    private fun retranslate(src: List<Cue>, seed: Int): List<Cue> {
        val r = Random(seed); val out = ArrayList<Cue>(); var i = 0
        while (i < src.size) {
            val c = src[i]
            when {
                r.nextInt(10) == 0 -> { i++; continue }                                  // dropped line
                r.nextInt(6) == 0 && i + 1 < src.size && src[i + 1].start - c.end < 1200 -> { out += Cue(c.start, src[i + 1].end, "merged"); i += 2; continue }
                r.nextInt(8) == 0 && c.end - c.start > 2500 -> { val m = (c.start + c.end) / 2; out += Cue(c.start, m - 40, "a"); out += Cue(m, c.end, "b") }
                else -> out += Cue(c.start + r.nextLong(-120, 120), c.end + r.nextLong(-200, 200), "Ελληνικά")
            }
            i++
        }
        return out
    }

    /** mean |error| of start times after correction, against the true timing (matched by index of origin). */
    private fun meanErr(fixed: List<Cue>, truth: List<Cue>): Double = fixed.zip(truth).map { abs(it.first.start - it.second.start).toDouble() }.average()

    @Test fun parsesSrtVttAndAss() {
        val srt = "﻿1\r\n00:00:01,500 --> 00:00:03,000\r\nΓεια σου\r\n<i>κόσμε</i>\r\n\r\n2\r\n00:01:02,05 --> 00:01:04,000\r\nΔεύτερη\r\n3\r\n00:01:05,000 --> 00:01:06,000\r\nΤρίτη\r\n"
        val c = SubText.parse(srt)
        assertEquals(3, c.size)
        assertEquals(1500L, c[0].start); assertEquals("Γεια σου\n<i>κόσμε</i>", c[0].text)
        assertEquals(62050L, c[1].start); assertEquals("Δεύτερη", c[1].text)
        val vtt = "WEBVTT\n\n00:05.000 --> 00:07.250 align:start\n<c.yellow>Hello</c>\n\n01:00:00.000 --> 01:00:01.000\nLate\n"
        val v = SubText.parse(vtt)
        assertEquals(5000L, v[0].start); assertEquals(7250L, v[0].end); assertEquals(3_600_000L, v[1].start)
        assertEquals("Hello", SubText.cleanText(v[0].text))
        val ass = "[Script Info]\nTitle: x\n\n[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\nDialogue: 0,0:00:02.50,0:00:04.00,Default,,0,0,0,,{\\i1}Hi,{\\i0} there\\Nfriend\n"
        val a = SubText.parse(ass)
        assertEquals(1, a.size); assertEquals(2500L, a[0].start); assertEquals("Hi, there\nfriend", a[0].text)
        val round = SubText.parse(SubText.toSrt(c))
        assertEquals(c, round)
    }

    @Test fun inSyncSubtitleIsLeftAlone() {
        val ref = film(1); val gr = retranslate(ref, 2)
        val v = SyncEngine.withReference(gr, ref, "English")
        assertEquals("ok", v.status); assertFalse(v.changes)
        assertTrue("conf ${v.conf}", v.conf > 0.5)
    }

    @Test fun fixesConstantOffset() {
        val ref = film(3); val gr = retranslate(ref, 4)
        for (shift in longArrayOf(3400, -2100, 47_000, -125_000)) {
            val bad = SubText.transform(gr, 1.0, shift)
            val v = SyncEngine.withReference(bad, ref, "English")
            assertEquals("shift $shift", "synced", v.status)
            assertEquals("shift $shift → ${v.b}", -shift.toDouble(), v.b.toDouble(), 120.0)
            assertTrue(meanErr(v.apply(bad), gr) < 120 || shift < 0) // negative shifts drop leading cues; checked via b
        }
    }

    @Test fun fixesFrameRateStretchPlusOffset() {
        val ref = film(5); val gr = retranslate(ref, 6)
        // subtitle made for a 25 fps (PAL) release, video is 23.976 → subtitle runs 4.1% too fast, plus 1.2 s offset
        val bad = SubText.transform(gr, 23.976 / 25.0, 1200)
        val v = SyncEngine.withReference(bad, ref, "English")
        assertEquals("fps", v.status)
        assertEquals(25.0 / 23.976, v.a, 0.0007)
        val fixed = v.apply(bad)
        assertTrue("err ${meanErr(fixed, gr)}", meanErr(fixed, gr) < 150)
        assertNotNull(SyncEngine.fpsLabel(v.a)); assertTrue(v.note, v.note.startsWith("Frame rate fixed 25→23.976"))
        // and the other direction (23.976 subtitle on a 25 fps PAL video)
        val bad2 = SubText.transform(gr, 25.0 / 23.976, -800)
        val v2 = SyncEngine.withReference(bad2, ref, "English")
        assertEquals("fps", v2.status); assertEquals(23.976 / 25.0, v2.a, 0.0007)
        assertTrue(meanErr(v2.apply(bad2), gr) < 150)
    }

    @Test fun subtitleForAnotherFilmIsNotTrusted() {
        val ref = film(7); val other = retranslate(film(99), 8)
        val v = SyncEngine.withReference(other, ref, "English", FILM)
        assertFalse(v.status, v.status == "synced" || v.status == "fps" || v.status == "ok")
    }

    @Test fun durationCheck() {
        val gr = retranslate(film(9), 10)
        assertEquals("lengthok", SyncEngine.durationOnly(gr, FILM).status)
        val pal = SubText.transform(gr, 25.0 / 23.976, 0) // runs past the end
        val v = SyncEngine.durationOnly(pal, FILM)
        assertEquals("fps", v.status); assertEquals(23.976 / 25.0, v.a, 0.002)
        assertEquals("rejected", SyncEngine.durationOnly(gr.filter { it.start < FILM / 2 }, FILM).status) // CD1 of 2
        assertEquals("rejected", SyncEngine.durationOnly(SubText.transform(gr, 1.0, 20 * 60_000L), FILM).status) // other cut
    }

    private fun res(n: String) = File(javaClass.classLoader!!.getResource(n)!!.toURI())

    @Test fun readsEmbeddedMkvTextTracks() {
        val f = res("sample.mkv")
        assertTrue(Mkv.isMkv(f))
        val info = Mkv.read(f)!!
        assertEquals(180_014.0, info.durationMs.toDouble(), 50.0)
        assertEquals(23.976, info.fps!!, 0.01)
        assertEquals(2, info.textTracks.size)
        val en = info.textTracks.first { it.lang == "eng" }
        assertEquals(40, en.cues.size)
        assertEquals("English line 0", en.cues[0].text)
        assertEquals(1500L, en.cues[0].start)
        assertTrue(en.cues[0].end > en.cues[0].start)
        val ref = Mkv.referenceTrack(info)!!
        assertEquals("eng", ref.lang)
        // matches the source SRT exactly
        val gr = info.textTracks.first { it.lang == "gre" }
        assertEquals("Ελληνική γραμμή 5", gr.cues[5].text)
        assertEquals(en.cues.map { it.start to it.end }, gr.cues.map { it.start to it.end })
        // duration-only read skips clusters
        assertEquals(0, Mkv.read(f, withCues = false)!!.textTracks.sumOf { it.cues.size })
    }

    @Test fun detectsUnfinishedAiTranslation() {
        val t = "1\n00:00:00,000 --> 00:00:08,000\n⏳ Μετάφραση AI: 78%\nΓια τη συνέχεια: υπότιτλοι OFF και ξανά ON\n\n2\n00:00:23,000 --> 00:00:24,500\nΕίσαι κάθαρμα, Τομ.\n\n3\n00:09:22,000 --> 00:09:24,000\n<i>There's a lesson.</i>\n[⏳ 78% · OFF/ON για ελληνικά]\n"
        val c = SubText.parse(t)
        assertEquals(78, SubText.translationProgress(c))
        val s = SubText.stripProgress(c)
        assertEquals(2, s.size); assertEquals("<i>There's a lesson.</i>", s[1].text)
        assertEquals(null, SubText.translationProgress(s))
    }

    @Test fun openSubtitlesHash() {
        assertEquals("84db1a391c1cc07f", OsHash.of(res("sample.mkv")))
    }
}
