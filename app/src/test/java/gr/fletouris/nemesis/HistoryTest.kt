package gr.fletouris.nemesis

import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryTest {
    private val field = "tt1:1:5:5:eJwTZwAAADAAGA==" // S1E1-3 and S1E5 watched, anchor S1E5
    private val eps = (1..10).map { "tt1:1:$it" }

    @Test fun decodesWatchedBitfield() {
        assertEquals(setOf("tt1:1:1", "tt1:1:2", "tt1:1:3", "tt1:1:5"), History.decodeWatched(field, eps))
    }

    @Test fun shiftsWhenEpisodeListChanged() {
        // a special (season 0) now sorts first: everything moves one place, the anchor keeps it aligned
        assertEquals(setOf("tt1:1:1", "tt1:1:2", "tt1:1:3", "tt1:1:5"), History.decodeWatched(field, listOf("tt1:0:1") + eps))
    }

    @Test fun unknownAnchorOrGarbageIsEmpty() {
        assertEquals(emptySet<String>(), History.decodeWatched(field, listOf("tt2:1:1")))
        assertEquals(emptySet<String>(), History.decodeWatched("nonsense", eps))
    }

    @Test fun encodeRoundTrip() {
        val w = setOf("tt1:1:1", "tt1:1:2", "tt1:1:3", "tt1:1:5", "tt1:1:6")
        val f = History.encodeWatched(w, eps)!!
        assertEquals(true, f.startsWith("tt1:1:6:6:"))
        assertEquals(w, History.decodeWatched(f, eps))
        assertEquals(null, History.encodeWatched(emptySet(), eps))
    }

    /* ---------------- test streams (under three minutes) ---------------- */

    private fun state(vararg pairs: Pair<String, Any>) = org.json.JSONObject().apply { pairs.forEach { put(it.first, it.second) } }

    @Test fun twoMinutesIsATestStream() {
        assertEquals(true, History.isShortPlayState(state("timeOffset" to 120_000L, "duration" to 5_400_000L)))
        assertEquals(true, History.isShortPlayState(state("timeWatched" to 90_000L)))
    }

    @Test fun threeMinutesOrMoreIsRealWatching() {
        assertEquals(false, History.isShortPlayState(state("timeOffset" to 180_000L)))
        assertEquals(false, History.isShortPlayState(state("timeWatched" to 181_000L)))
        assertEquals(false, History.isShortPlayState(state("overallTimeWatched" to 900_000L)))
    }

    @Test fun explicitMarksAndFinishedPositionsWin() {
        assertEquals(false, History.isShortPlayState(state("timeOffset" to 60_000L, "flaggedWatched" to 1)))
        assertEquals(false, History.isShortPlayState(state("timeOffset" to 60_000L, "timesWatched" to 1)))
        assertEquals(false, History.isShortPlayState(state("timeOffset" to 60_000L, "watched" to "tt1:1:5:5:eJwTZwAAADAAGA==")))
        // watched through: 95% of a 40 minute film
        assertEquals(false, History.isShortPlayState(state("timeOffset" to 2_280_000L, "duration" to 2_400_000L)))
    }

    @Test fun newerPositionFromAnotherDeviceWins() {
        val st = state("timeOffset" to 2_400_000L, "duration" to 5_400_000L)
        assertEquals(true, History.watchedLaterElsewhere(st, 10_000_000L, 5_000_000L))
        assertEquals(false, History.watchedLaterElsewhere(st, 5_030_000L, 5_000_000L)) // this device's own report
        assertEquals(false, History.watchedLaterElsewhere(st, 1_000_000L, 5_000_000L))
        assertEquals(false, History.watchedLaterElsewhere(state("timeOffset" to 0L), 10_000_000L, 5_000_000L))
    }

    @Test fun neverPlayedIsNotATestStream() {
        assertEquals(false, History.isShortPlayState(null))
        assertEquals(false, History.isShortPlayState(state()))
        assertEquals(false, History.isShortPlayState(state("timeOffset" to 0L, "timeWatched" to 0L, "duration" to 0L)))
    }
}
