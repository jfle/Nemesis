package gr.fletouris.stremioffline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class IntroDetectorTest {
    private fun noise(n: Int, seed: Long): IntroDetector.Print {
        val r = Random(seed)
        return IntroDetector.Print(IntArray(n) { r.nextInt() }, BooleanArray(n) { true }, n * 100L)
    }

    /** Copy [frames] frames of [from] starting at [fromAt] into [into] at [at], with some bit noise like a different mix would add. */
    private fun share(into: IntroDetector.Print, at: Int, from: IntroDetector.Print, fromAt: Int, frames: Int, seed: Long) {
        val r = Random(seed)
        for (i in 0 until frames) {
            var w = from.bits[fromAt + i]
            repeat(4) { w = w xor (1 shl r.nextInt(32)) } // ~4 flipped bits a frame
            into.bits[at + i] = w
        }
    }

    @Test fun findsOpeningAtDifferentTimesInTwoEpisodes() {
        val a = noise(4800, 1); val b = noise(4800, 2)
        val theme = noise(600, 3)               // 60 s theme
        share(a, 1200, theme, 0, 600, 10)       // starts at 2:00 in episode A
        share(b, 300, theme, 0, 600, 11)        // starts at 0:30 in episode B
        val m = IntroDetector.match(a, b)
        assertNotNull(m)
        assertTrue("start ${m!!.aStart}", Math.abs(m.aStart - 120_000) <= 1_000)
        assertTrue("end ${m.aEnd}", Math.abs(m.aEnd - 180_000) <= 1_000)
        assertTrue(Math.abs(m.bStart - 30_000) <= 1_000)
        assertTrue(Math.abs(m.bEnd - 90_000) <= 1_000)
    }

    @Test fun toleratesShortGaps() {
        val a = noise(4800, 4); val b = noise(4800, 5)
        val theme = noise(400, 6)
        share(a, 500, theme, 0, 400, 12); share(b, 500, theme, 0, 400, 13)
        for (i in 200 until 202) b.bits[500 + i] = b.bits[500 + i].inv() // 0.2 s dropout (talking over the music)
        val m = IntroDetector.match(a, b)
        assertNotNull(m)
        assertEquals(40_000.0, (m!!.aEnd - m.aStart).toDouble(), 1_000.0)
    }

    @Test fun unrelatedEpisodesHaveNoOpening() {
        assertNull(IntroDetector.match(noise(4800, 7), noise(4800, 8)))
    }

    @Test fun silenceIsNotAnOpening() {
        val a = noise(4800, 9); val b = noise(4800, 9)
        for (i in 0 until 4800) { a.loud[i] = false; b.loud[i] = false }
        assertNull(IntroDetector.match(a, b))
    }

    @Test fun tooShortIsIgnored() {
        val a = noise(4800, 14); val b = noise(4800, 15)
        val theme = noise(80, 16)               // 8 s sting, not an opening
        share(a, 100, theme, 0, 80, 17); share(b, 900, theme, 0, 80, 18)
        assertNull(IntroDetector.match(a, b))
    }

    // ---- the audio front end: synthetic music through the real fingerprinter

    private val rate = 48_000
    private fun chordSeq(seed: Long, seconds: Int): FloatArray {
        val r = Random(seed); val out = FloatArray(seconds * rate)
        var i = 0
        while (i < out.size) {
            val f = DoubleArray(3) { 250 + r.nextDouble() * 2800 }
            val n = minOf((0.4 * rate).toInt(), out.size - i)
            for (k in 0 until n) out[i + k] = (f.sumOf { Math.sin(2 * Math.PI * it * k / rate) } / 6).toFloat()
            i += n
        }
        return out
    }

    private fun printOf(vararg parts: FloatArray): IntroDetector.Print {
        val sink = IntroDetector.Sink(rate)
        for (p in parts) for (x in p) sink.sample(x)
        return sink.snapshot()
    }

    @Test fun recognisesTheSameMusicAtDifferentTimesThroughTheRealFingerprinter() {
        val theme = chordSeq(100, 40)
        val a = printOf(chordSeq(1, 25), theme, chordSeq(2, 60))      // opening at 25 s
        val b = printOf(chordSeq(3, 70), theme, chordSeq(4, 40))      // opening at 70 s
        val m = IntroDetector.match(a, b)
        assertNotNull(m)
        assertTrue("start ${m!!.aStart}", Math.abs(m.aStart - 25_000) <= 600)
        assertTrue("end ${m.aEnd}", Math.abs(m.aEnd - 65_000) <= 600)
        assertTrue("b start ${m.bStart}", Math.abs(m.bStart - 70_000) <= 600)
    }

    @Test fun differentMusicDoesNotMatchThroughTheRealFingerprinter() {
        val a = printOf(chordSeq(11, 90)); val b = printOf(chordSeq(12, 90))
        assertNull(IntroDetector.match(a, b))
    }

    @Test fun livePrintIsPlacedByMediaTimeAfterASeek() {
        val sink = IntroDetector.Sink(rate)
        sink.jump(60_000)
        for (x in chordSeq(5, 20)) sink.sample(x)
        val p = sink.snapshot()
        assertTrue(p.bits.size in 799..801)                  // frames up to 60 s + 20 s
        assertTrue(p.loud.take(600).none { it })             // nothing was heard before the jump
        assertTrue(p.loud.drop(620).count { it } > 150)
    }
}
