package gr.fletouris.stremioffline

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 5.3.1 regression: Tulsa King S04E08 (ITA.ENG AMZN WEB-DL), whose English subtitles run 5.6 s early. Speech spans
 * are Silero's on the English centre channel; cue timings are the 772-cue subtitle the Living Room box translated.
 * The old single 45 s check shifted these subtitles by +2.6 s or +150 s depending on where it listened.
 */
class MatchWindowsTest {
    private fun load(name: String): List<Cue> =
        javaClass.getResource("/sync/$name")!!.readText().lineSequence().filter { it.isNotBlank() }
            .map { val (s, e) = it.trim().split(" "); Cue(s.toLong(), e.toLong(), "") }.toList()

    private val speech = load("tulsa-king-s04e08-speech.txt")

    private fun stretch(from: Long) = AudioSpeech.Win(from, from + 60_000,
        speech.filter { it.end > from && it.start < from + 60_000 }
            .map { Cue(maxOf(it.start, from), minOf(it.end, from + 60_000), "") }
            .filter { it.end - it.start >= 120 }, true)

    /** Listens stretch after stretch from [start] like the player does; the first accepted verdict, or null. */
    private fun check(cues: List<Cue>, start: Long, limit: Int = StreamSubSync.MAX_CHUNKS): AudioSpeech.Match? {
        val heard = ArrayList<AudioSpeech.Win>()
        for (i in 0 until limit) {
            heard += stretch(start + i * StreamSubSync.CHUNK_MS)
            AudioSpeech.matchWindows(cues, heard)?.takeIf { it.accepted }?.let { return it }
        }
        return null
    }

    @Test fun rightSubtitleIsNeverShiftedWrongly() {
        val cues = load("tulsa-king-s04e08-cues.txt")
        var tries = 0; var decided = 0
        for (start in 30_000L until 1_850_000L step 30_000L) {
            tries++
            val m = check(cues, start) ?: continue
            decided++
            assertTrue("from ${start / 1000}s: shift ${-m.offset} ms, expected about +5600 ($m)", abs(m.offset + 5600) <= 600)
        }
        assertTrue("decided only $decided of $tries", decided >= tries * 8 / 10)
    }

    /** 5.3.2: the automatic check listens up to 8 stretches in one go: every start decides, none wrongly. */
    @Test fun automaticCheckAlwaysDecidesRightly() {
        val cues = load("tulsa-king-s04e08-cues.txt")
        for (start in 30_000L until 1_600_000L step 30_000L) {
            val m = check(cues, start, StreamSubSync.AUTO_CHUNKS)
            assertTrue("from ${start / 1000}s: no verdict within 8 stretches", m != null)
            assertTrue("from ${start / 1000}s: shift ${-m!!.offset} ms ($m)", abs(m.offset + 5600) <= 600)
        }
    }

    @Test fun anotherEpisodesSubtitleIsNeverApplied() {
        val cues = load("tulsa-king-s04e07-cues.txt")
        for (start in 30_000L until 1_850_000L step 60_000L)
            assertTrue("from ${start / 1000}s another episode's subtitle was accepted", check(cues, start, StreamSubSync.AUTO_CHUNKS) == null)
    }

    /** 5.3.2: a translation that is still filling in, the finished one and its source share one remembered timing. */
    @Test fun rememberedTimingFollowsTheSubtitleNotItsText() {
        val full = load("tulsa-king-s04e08-cues.txt")
        val translated = full.map { it.copy(text = "μετάφραση") }
        val partial = full.take(87)
        val other = load("tulsa-king-s04e07-cues.txt")
        val f = SyncMemory.fingerprint(full)!!
        assertTrue(f == SyncMemory.fingerprint(translated))
        assertTrue(f == SyncMemory.fingerprint(partial))
        assertTrue(f != SyncMemory.fingerprint(other))
        assertTrue(SyncMemory.fingerprint(full.take(10)) == null)
    }

    @Test fun oneStretchIsNeverEnough() {
        val cues = load("tulsa-king-s04e08-cues.txt")
        assertTrue(AudioSpeech.matchWindows(cues, listOf(stretch(126_000))) == null)
    }
}
