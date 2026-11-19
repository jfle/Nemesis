package gr.fletouris.stremioffline

import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryTest {
    private val field = "tt1:1:5:5:eJwTZwAAADAAGA==" // S1E1-3 and S1E5 watched, anchor S1E5
    private val eps = (1..10).map { "tt1:1:$it" }

    @Test fun decodesStremioWatchedBitfield() {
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
}
