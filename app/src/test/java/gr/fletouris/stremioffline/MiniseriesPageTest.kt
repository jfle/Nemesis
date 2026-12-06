package gr.fletouris.stremioffline

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MiniseriesPageTest {
    @Test fun fillsAcrossSparsePagesWithoutLosingMatchesOrCountingDuplicates() {
        val offsets = mutableListOf<Int>()
        val page = EmbeddedMetadata.fillCatalogPage(0) { offset ->
            offsets += offset
            val ids = when (offset) {
                0 -> 1..5
                20 -> 1..0
                40 -> 5..14
                60 -> 15..34
                80 -> 35..54
                else -> error("Unexpected TMDB offset: $offset")
            }
            EmbeddedMetadata.Page(ids.map { JSONObject().put("id", "tt$it") }, offset + 20)
        }

        assertEquals(listOf(0, 20, 40, 60, 80), offsets)
        assertEquals((1..54).map { "tt$it" }, page.items.map { it.getString("id") })
        assertEquals(100, page.nextSkip)
    }

    @Test fun shortBatchKeepsTheNextUnscannedOffset() {
        val offsets = mutableListOf<Int>()
        val page = EmbeddedMetadata.fillCatalogPage(40) { offset ->
            offsets += offset
            EmbeddedMetadata.Page(emptyList(), offset + 20)
        }

        assertEquals((40..260 step 20).toList(), offsets)
        assertEquals(emptyList<JSONObject>(), page.items)
        assertEquals(280, page.nextSkip)
    }

    @Test fun scopesTheCandidateSearchToTheSelectedYearsAndRating() {
        assertEquals(
            listOf("first_air_date.gte" to "2020-01-01", "first_air_date.lte" to "2029-12-31", "vote_average.gte" to "8"),
            EmbeddedMetadata.DiscoverFilters("2020", 8).tmdbParams(),
        )
        assertEquals(
            listOf("first_air_date.gte" to "2025-01-01", "first_air_date.lte" to "2025-12-31"),
            EmbeddedMetadata.DiscoverFilters("y2025").tmdbParams(),
        )
        assertEquals(listOf("first_air_date.lte" to "1979-12-31"), EmbeddedMetadata.DiscoverFilters("old").tmdbParams())
        assertEquals(
            listOf("primary_release_date.gte" to "2025-01-01", "primary_release_date.lte" to "2025-12-31"),
            EmbeddedMetadata.DiscoverFilters("y2025").tmdbParams("primary_release_date"),
        )
        assertEquals(emptyList<Pair<String, String>>(), EmbeddedMetadata.DiscoverFilters("", 10).tmdbParams())
    }

    @Test fun stopsWhenTmdbHasNoMorePages() {
        val page = EmbeddedMetadata.fillCatalogPage(80) { offset ->
            assertEquals(80, offset)
            EmbeddedMetadata.Page(listOf(JSONObject().put("id", "tt1")), null)
        }

        assertEquals(1, page.items.size)
        assertNull(page.nextSkip)
    }
}
