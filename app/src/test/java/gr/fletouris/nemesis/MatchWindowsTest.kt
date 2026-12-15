package gr.fletouris.nemesis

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

    private fun stretch(from: Long, length: Long = StreamSubSync.CHUNK_MS) = AudioSpeech.Win(from, from + length,
        speech.filter { it.end > from && it.start < from + length }
            .map { Cue(maxOf(it.start, from), minOf(it.end, from + length), "") }
            .filter { it.end - it.start >= 120 }, true)

    /** Listens stretch after stretch from [start] like the player does; the first accepted verdict, or null. */
    private fun check(cues: List<Cue>, start: Long, limit: Int = StreamSubSync.MAX_CHUNKS): AudioSpeech.Match? =
        timed(cues, start, limit)?.first

    /** The accepted verdict and how much was heard (ms) before it. */
    private fun timed(cues: List<Cue>, start: Long, limit: Int = StreamSubSync.MAX_CHUNKS): Pair<AudioSpeech.Match, Long>? {
        val heard = ArrayList<AudioSpeech.Win>()
        for (i in 0 until limit) {
            heard += stretch(start + i * StreamSubSync.CHUNK_MS)
            AudioSpeech.matchWindows(cues, heard)?.takeIf { it.accepted }?.let { return it to (i + 1) * StreamSubSync.CHUNK_MS }
        }
        return null
    }

    /** 6.11: the manual check stops at 4 minutes and usually decides in about 2. */
    @Test fun decidesInAboutTwoMinutes() {
        val cues = load("tulsa-king-s04e08-cues.txt")
        val heard = (30_000L until 1_850_000L step 30_000L).map { timed(cues, it)?.second ?: Long.MAX_VALUE }.sorted()
        val median = heard[heard.size / 2]
        val undecided = heard.count { it == Long.MAX_VALUE }
        println("MatchWindows: median ${median / 1000} s, mean ${heard.filter { it != Long.MAX_VALUE }.average() / 1000} s, undecided $undecided of ${heard.size}")
        // 5.3.2 with 60 s stretches: median 180 s, 9 of 61 undecided after 4 minutes
        assertTrue("median ${median / 1000} s", median <= 160_000)
        assertTrue("undecided $undecided", undecided <= 6)
    }

    /** Any true shift is found, not only small ones. */
    @Test fun findsLargeShiftsToo() {
        val base = load("tulsa-king-s04e08-cues.txt")
        for (extra in listOf(25_000L, -70_000L, 150_000L)) {
            val cues = base.map { it.copy(start = it.start + extra, end = it.end + extra) }
            var decided = 0
            for (start in 60_000L until 1_800_000L step 120_000L) {
                val m = check(cues, start, StreamSubSync.AUTO_CHUNKS) ?: continue
                decided++
                assertTrue("extra $extra from ${start / 1000}s: $m", abs(m.offset - (extra - 5600)) <= 600)
            }
            assertTrue("extra $extra: decided $decided", decided >= 12)
        }
    }

    /** A subtitle from another episode, or a mirrored one, is never accepted at any shift. */
    @Test fun unrelatedSubtitlesAreNeverApplied() {
        val e08 = load("tulsa-king-s04e08-cues.txt")
        val end = e08.maxOf { it.end }
        val mirrored = e08.map { Cue(end - it.end, end - it.start, "") }.sortedBy { it.start }
        val e07 = load("tulsa-king-s04e07-cues.txt")
        for ((name, cues) in listOf("e07+40s" to e07.map { it.copy(start = it.start + 40_000, end = it.end + 40_000) },
                "e07-90s" to e07.map { it.copy(start = it.start - 90_000, end = it.end - 90_000) }, "mirrored" to mirrored))
            for (start in 30_000L until 1_850_000L step 90_000L)
                assertTrue("$name from ${start / 1000}s was accepted", check(cues, start, StreamSubSync.AUTO_CHUNKS) == null)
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

    /**
     * A winner at the end of the ±200 s search is the search running out, not a lag (seen on a 44-cue stream
     * accepted at -200 120 ms). A shift this large is a different cut, which SplitSync handles.
     */
    private fun synthetic(shift: Long): Pair<List<Cue>, List<AudioSpeech.Win>> {
        // irregular dialogue, so the only lag that lines up is the true one
        val rnd = java.util.Random(11)
        var t = 0L
        val cues = ArrayList<Cue>()
        while (t < 200_000) {
            val speech = 1_500L + rnd.nextInt(2_500)
            cues += Cue(t, t + speech, "")
            t += speech + 1_500L + rnd.nextInt(3_000)
        }
        val wins = (0 until 4).map { i ->
            val from = shift + i * 30_000L
            val spans = cues.map { Cue(it.start + shift, it.end + shift, "") }
                .filter { it.end > from && it.start < from + 30_000L }
                .map { Cue(maxOf(it.start, from), minOf(it.end, from + 30_000L), "") }
            AudioSpeech.Win(from, from + 30_000L, spans, true)
        }
        return cues to wins
    }

    @Test fun aLagInsideTheSearchIsFound() {
        val (cues, wins) = synthetic(150_000)
        val m = AudioSpeech.matchWindows(cues, wins)
        assertTrue("not accepted: $m", m?.accepted == true)
        assertTrue("offset ${m!!.offset}", abs(m.offset + 150_000) <= 600)
    }

    @Test fun aLagAtTheEdgeOfTheSearchIsNeverAccepted() {
        val (cues, wins) = synthetic(200_000)
        val m = AudioSpeech.matchWindows(cues, wins)
        assertTrue("accepted at the search edge: $m", m?.accepted != true)
        assertTrue(AudioSpeech.lagInReach(-194_000))
        assertTrue(!AudioSpeech.lagInReach(-196_000))
        assertTrue(!AudioSpeech.lagInReach(200_000))
    }
}
