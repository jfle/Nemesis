package gr.fletouris.nemesis

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentPreferencesTest {
    @Test fun excludesAsianOriginEvenForEnglishAndInternationalCoProductions() {
        assertTrue(ContentFilter.excluded(JSONObject("""{"country":"United States, India","original_language":"en"}""")))
        assertTrue(ContentFilter.excluded(JSONObject("""{"origin_country":["GB","KR"]}""")))
        assertTrue(ContentFilter.excluded(JSONObject("""{"production_countries":[{"iso_3166_1":"JP"}]}""")))
        assertTrue(ContentFilter.excluded(JSONObject("""{"country":"United States","original_language":"ta-IN"}""")))
        assertTrue(ContentFilter.excluded(JSONObject("""{"country":"Hong Kong SAR China"}""")))
        assertTrue(ContentFilter.excluded(JSONObject("""{"country":"United States","genres":["Anime"]}""")))
    }

    @Test fun exploreAnswersLeaveOutHiddenTitles() {
        val ok = """{"title":"A","countries":["US"],"language":"en"}"""
        val hidden = """{"title":"B","countries":["KR"],"language":"ko"}"""
        val answer = ContentFilter.cleanExplore(JSONObject("""{"results":[$ok,$hidden],"hero":$hidden,"rows":[{"kind":"series","items":[$hidden,$ok]}]}"""))
        assertEquals(1, answer.getJSONArray("results").length())
        assertTrue(answer.isNull("hero"))
        assertEquals("A", answer.getJSONArray("rows").getJSONObject(0).getJSONArray("items").getJSONObject(0).getString("title"))
    }

    @Test fun keepsGreekAndOtherEligibleTitlesAndCanDetectMissingOrigin() {
        for (meta in listOf(
            """{"country":"Greece, Cyprus","original_language":"el"}""",
            """{"country":"Mexico","original_language":"es"}""",
            """{"country":"Egypt","original_language":"ar"}""",
            """{"country":"United States","genres":["Animation"],"audio":"ja"}""",
        )) {
            val title = JSONObject(meta)
            assertTrue(ContentFilter.hasCountry(title))
            assertFalse(ContentFilter.excluded(title))
        }
        assertFalse(ContentFilter.hasCountry(JSONObject("""{"original_language":"en"}""")))
    }

    @Test fun appliesYearAndRatingToTheWholeCatalogPage() {
        val filter = EmbeddedMetadata.DiscoverFilters("1990", 8)
        assertTrue(filter.matches(JSONObject("""{"releaseInfo":"1998–2005","imdbRating":"8.1"}""")))
        assertFalse(filter.matches(JSONObject("""{"year":"2000","imdbRating":"8.1"}""")))
        assertFalse(filter.matches(JSONObject("""{"year":"1993"}""")))
        assertFalse(filter.matches(JSONObject("""{"year":"1993","imdbRating":"7.9"}""")))
    }

    @Test fun readsLanguageFlagsOnlyFromTheProviderLanguageLine() {
        val label = "📄 Example with 🇺🇸 in its filename\n🌎/🇫🇷/🇬🇷/🇬🇧/🇺🇦"
        assertEquals(setOf("fra", "ell", "eng", "ukr"), AudioLanguages.streamHints(label).toSet())
        assertTrue(AudioLanguages.streamHints("Subtitles 🇬🇧 🇬🇷").isEmpty())
    }

    @Test fun prefersFiveLanguagesInOrderBeforeUnlabeledStreams() {
        val allowed = AudioLanguages.allowed("eng")
        assertEquals(listOf("eng", "ell", "deu", "spa", "fra"), allowed)
        assertEquals(listOf(5, 4, 3, 2, 1, 0, -1), listOf(
            listOf("fra", "eng"), listOf("ell"), listOf("deu"), listOf("spa"), listOf("fra"),
            emptyList(), listOf("ita")
        ).map { AudioLanguages.rank(it, allowed) })
        assertEquals(listOf("ell", "eng", "deu", "spa", "fra"), AudioLanguages.allowed("ell"))
    }
}
