package gr.fletouris.stremioffline

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MiniseriesPageTest {
    @Test fun fillsAcrossSparsePagesWithoutLosingMatchesOrCountingDuplicates() {
        val offsets = mutableListOf<Int>()
        val page = EmbeddedMetadata.fillMiniseriesPage(0) { offset ->
            offsets += offset
            val ids = when (offset) {
                0 -> 1..5
                20 -> 1..0
                40 -> 5..14
                60 -> 15..27
                else -> error("Unexpected TMDB offset: $offset")
            }
            EmbeddedMetadata.Page(ids.map { JSONObject().put("id", "tt$it") }, offset + 20)
        }

        assertEquals(listOf(0, 20, 40, 60), offsets)
        assertEquals((1..27).map { "tt$it" }, page.items.map { it.getString("id") })
        assertEquals(80, page.nextSkip)
    }

    @Test fun shortBatchKeepsTheNextUnscannedOffset() {
        val offsets = mutableListOf<Int>()
        val page = EmbeddedMetadata.fillMiniseriesPage(40) { offset ->
            offsets += offset
            EmbeddedMetadata.Page(emptyList(), offset + 20)
        }

        assertEquals(listOf(40, 60, 80, 100, 120, 140), offsets)
        assertEquals(emptyList<JSONObject>(), page.items)
        assertEquals(160, page.nextSkip)
    }

    @Test fun stopsWhenTmdbHasNoMorePages() {
        val page = EmbeddedMetadata.fillMiniseriesPage(80) { offset ->
            assertEquals(80, offset)
            EmbeddedMetadata.Page(listOf(JSONObject().put("id", "tt1")), null)
        }

        assertEquals(1, page.items.size)
        assertNull(page.nextSkip)
    }
}
