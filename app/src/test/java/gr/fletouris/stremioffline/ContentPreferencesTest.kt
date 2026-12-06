package gr.fletouris.stremioffline

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentPreferencesTest {
    @Test fun excludesAsianProductionsEvenWhenDubbed() {
        assertTrue(ContentFilter.excluded(JSONObject("""{"original_language":"en","origin_country":["KR"]}""")))
        assertTrue(ContentFilter.excluded(JSONObject("""{"original_language":"en","production_countries":[{"iso_3166_1":"IN"}]}""")))
        assertTrue(ContentFilter.excluded(JSONObject("""{"country":"United States, South Korea"}""")))
        assertTrue(ContentFilter.excluded(JSONObject("""{"original_language":"ta","origin_country":[]}""")))
        assertTrue(ContentFilter.excluded(JSONObject("""{"genres":["Animation"],"country":"Japan"}""")))
    }

    @Test fun excludesAnimeAndHentaiWithoutExcludingWesternAnimation() {
        assertTrue(ContentFilter.excluded(JSONObject("""{"genres":["Anime"],"country":"United States"}""")))
        assertTrue(ContentFilter.excluded(JSONObject("""{"title":"Example","genres":["Hentai"]}""")))
        assertFalse(ContentFilter.excluded(JSONObject("""{"name":"Animated Example","genres":["Animation"],"country":"Canada"}""")))
        assertFalse(ContentFilter.excluded(JSONObject("""{"country":"Greece","original_language":"el"}""")))
        assertFalse(ContentFilter.excluded(JSONObject("""{"country":"Germany","original_language":"de"}""")))
        assertTrue(ContentFilter.hasCountry(JSONObject("""{"country":"United States, United Kingdom"}""")))
        assertFalse(ContentFilter.hasCountry(JSONObject("""{"name":"Metadata unavailable"}""")))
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
