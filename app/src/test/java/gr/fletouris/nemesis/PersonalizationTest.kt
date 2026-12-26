package gr.fletouris.nemesis

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalizationTest {
    private val heat = Personalization.Seed("tt1", "Heat", listOf("Crime", "Thriller"))
    private val up = Personalization.Seed("tt2", "Up", listOf("Animation"))

    @Test fun explainsTheClosestRecentTitle() {
        val match = Personalization.match("tt9", listOf("Crime", "Thriller"), listOf(heat, up))
        assertEquals("Heat", match.title)
        assertEquals(listOf("Crime", "Thriller"), match.genres)
    }

    @Test fun newerViewingCountsForMore() {
        val newer = Personalization.match("tt9", listOf("Animation"), listOf(up, heat)).score
        val older = Personalization.match("tt9", listOf("Animation"), listOf(heat, up)).score
        assertTrue(newer > older)
    }

    @Test fun noExplanationWithoutSharedGenresOrData() {
        for (genres in listOf(listOf("Romance"), emptyList())) {
            val match = Personalization.match("tt9", genres, listOf(heat))
            assertEquals(0.0, match.score, 0.0)
            assertEquals("", match.title)
        }
        assertEquals(0.0, Personalization.match("tt1", heat.genres, listOf(heat)).score, 0.0)
    }

    @Test fun matchesCinemetaAndTmdbGenreNames() {
        val seed = Personalization.Seed("tt3", "Dune", listOf("Sci-Fi"))
        assertEquals(listOf("Sci-Fi & Fantasy"), Personalization.match("tt9", listOf("Sci-Fi & Fantasy"), listOf(seed)).genres)
    }

    @Test fun readsOnlyFactsThatExist() {
        assertEquals(116, Personalization.minutes("116 min"))
        assertEquals(116, Personalization.minutes("1h 56min"))
        assertEquals(54, Personalization.minutes(54))
        for (unknown in listOf(null, "", "N/A", 0)) assertNull(Personalization.minutes(unknown))
        val empty = Personalization.addFacts(JSONObject(), JSONObject())
        assertEquals(setOf("genres"), empty.keys().asSequence().toSet())
        val full = Personalization.addFacts(JSONObject(), JSONObject("""{"genres":[{"name":"Drama"}],"runtime":"45 min","seasons":2,"status":"Returning Series"}"""))
        assertEquals("Drama", full.getJSONArray("genres").getString(0))
        assertEquals(45, full.getInt("runtime"))
        assertEquals(2, full.getInt("seasons"))
        assertEquals("ongoing", full.getString("completion"))
    }

    @Test fun countsReleasedSeasonsWithoutSpecials() {
        fun video(season: Int, released: String) = JSONObject().put("season", season).put("released", released)
        val meta = JSONObject().put("videos", JSONArray(listOf(video(0, "2000-01-01T00:00:00Z"),
            video(1, "2001-01-01T00:00:00Z"), video(2, "2002-01-01T00:00:00Z"), video(3, "2999-01-01T00:00:00Z"))))
        assertEquals(2, Personalization.seasons(meta))
        assertNull(Personalization.seasons(JSONObject()))
    }
}
