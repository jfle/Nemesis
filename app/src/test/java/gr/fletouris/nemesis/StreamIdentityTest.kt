package gr.fletouris.nemesis

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamIdentityTest {
    private val topGear = StreamIdentity(false, "Top Gear", 2002, 2002, setOf("GB"), setOf("adventure", "comedy", "sport"))
    private val newSpider = StreamIdentity(true, "Spider-Man: Brand New Day", 2026, 2026)

    @Test fun olderFilmIsLeftOut() {
        assertNotNull(newSpider.mismatch("Spider-Man.Homecoming.2017.2160p.WEB-DL.mkv", "4K"))
        assertNotNull(newSpider.mismatch(null, "Spider-Man Homecoming (2017) 1080p"))
        assertNull(newSpider.mismatch("Spider-Man.Brand.New.Day.2026.1080p.mkv", ""))
        assertNull(newSpider.mismatch("spiderman.mkv", "1080p"))
    }

    @Test fun yearsInTitlesRemastersAndCollectionsPass() {
        assertNull(StreamIdentity(true, "Blade Runner 2049", 2017, 2017).mismatch("Blade.Runner.2049.2017.1080p.mkv", ""))
        assertNull(StreamIdentity(true, "Blade Runner 2049", 2017, 2017).mismatch("Blade.Runner.2049.1080p.mkv", ""))
        assertNull(StreamIdentity(true, "Blade Runner", 1982, 1982).mismatch("Blade.Runner.1982.Remaster.2018.mkv", ""))
        assertNull(StreamIdentity(true, "Spider-Man 2", 2004, 2004).mismatch("Spider-Man.Collection.2002-2021.mkv", ""))
    }

    @Test fun anotherShowWithTheSameNameIsLeftOut() {
        assertNotNull(topGear.mismatch("Top.Gear.US.S01E01.720p.mkv", ""))
        assertNotNull(topGear.mismatch("Top Gear (2026) S01E01 1080p.mkv", ""))
        assertNull(topGear.mismatch("Top.Gear.UK.S01E01.mkv", ""))
        assertNull(topGear.mismatch("Top Gear - S01E01 [2002.10.20].avi", ""))
        assertNull(topGear.mismatch("Top.Gear.S01E01.DVDRip.avi", ""))
        assertNull(topGear.copy(releaseYear = 2010).mismatch("Top Gear (2002) S14E01.mkv", ""))
    }

    @Test fun hdOfAnOldStudioShowIsNotOriginal() {
        assertTrue(topGear.upscaled("1080p", ""))
        assertFalse(topGear.upscaled("480p", ""))
        assertFalse(topGear.copy(releaseYear = 2012).upscaled("1080p", ""))
        // shot on film: the HD version can be a real scan
        assertFalse(StreamIdentity(false, "Friends", 1994, 1994, genres = setOf("comedy", "romance")).upscaled("1080p", ""))
        assertTrue(newSpider.upscaled("2160p", "Spider-Man 2160p AI Upscaled"))
    }

    @Test fun readsTheEpisodeYear() {
        val meta = JSONObject().put("name", "Top Gear").put("releaseInfo", "2002–2022").put("country", "United Kingdom")
            .put("genres", JSONArray(listOf("Sport")))
            .put("videos", JSONArray().put(JSONObject().put("season", 14).put("episode", 1).put("released", "2009-11-15T00:00:00.000Z")))
        val identity = StreamIdentity.from("series", "tt1628033:14:1", meta)!!
        assertEquals(2002, identity.startYear); assertEquals(2009, identity.releaseYear); assertEquals(setOf("GB"), identity.countries)
    }

    @Test fun builtInSubtitlesAreTranslatedFirstUpTo1080p() {
        assertTrue(builtInTranslationFirst(1920, 1080, "4K"))
        assertFalse(builtInTranslationFirst(3840, 1600, "1080p"))
        assertTrue(builtInTranslationFirst(0, 0, "Show 720p"))
        assertFalse(builtInTranslationFirst(0, 0, "Film 2160p"))
        assertFalse(builtInTranslationFirst(0, 0, "Film"))
    }
}
