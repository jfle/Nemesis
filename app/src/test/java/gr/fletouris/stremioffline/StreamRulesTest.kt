package gr.fletouris.stremioffline

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamRulesTest {
    private val gb = 1024L * 1024 * 1024

    private fun facts(name: String, size: Long? = null, cached: Boolean = true, movie: Boolean = true, audio: List<String> = emptyList()): StreamRules.Facts {
        val tok = U.qualityTokens(name)
        val res = StreamRank.LADDER.firstOrNull { it in tok }
        return StreamRules.Facts(name, null, tok, res, size, Release.parse(name), audio, cached, movie)
    }

    @Test fun defaultsLeaveOutCinemaRecordingsAnd3dOnly() {
        val r = StreamRules()
        assertEquals("cinema recording (CAM/TS)", r.blockedBy(facts("Movie.2026.HDCAM.x264-GRP"), listOf("eng")))
        assertEquals("3D", r.blockedBy(facts("Movie.2026.1080p.BluRay.3D.HSBS.x264-GRP"), listOf("eng")))
        assertNull(r.blockedBy(facts("Movie.2026.2160p.WEB-DL.DV.HDR.HEVC-GRP"), listOf("eng")))
        assertNull(r.blockedBy(facts("Movie.2026.1080p.WEB-DL.x264-GRP", cached = false), listOf("eng")))
    }

    @Test fun cachedOnlyResolutionAndSize() {
        val r = StreamRules(cachedOnly = true, minRes = "1080p", maxRes = "1080p", movieMaxGb = 20.0, episodeMinGb = 0.5)
        assertEquals("not instantly available", r.blockedBy(facts("Movie.2026.1080p.WEB-DL-GRP", cached = false), listOf("eng")))
        assertEquals("below 1080p", r.blockedBy(facts("Movie.2026.720p.WEB-DL-GRP"), listOf("eng")))
        assertEquals("above 1080p", r.blockedBy(facts("Movie.2026.2160p.WEB-DL-GRP"), listOf("eng")))
        assertEquals("larger than 20 GB", r.blockedBy(facts("Movie.2026.1080p.BluRay-GRP", size = 31 * gb), listOf("eng")))
        assertEquals("smaller than 0.5 GB", r.blockedBy(facts("Show.S01E01.1080p.WEB-DL-GRP", size = gb / 4, movie = false), listOf("eng")))
        assertNull(r.blockedBy(facts("Movie.2026.1080p.BluRay-GRP"), listOf("eng")))   // unknown size passes
    }

    @Test fun formatsGroupsKeywordsAndAudio() {
        val r = StreamRules(excludeDv = true, excludeHevc = true, blockedGroups = listOf("BadGrp"),
            excludedKeywords = listOf("hc", "/kor-?sub/"), requiredKeywords = emptyList(), audioStrict = true)
        assertEquals("Dolby Vision", r.blockedBy(facts("Movie.2026.2160p.WEB-DL.DV-GRP"), listOf("eng")))
        assertEquals("HEVC (x265)", r.blockedBy(facts("Movie.2026.1080p.WEB-DL.x265-GRP"), listOf("eng")))
        assertEquals("blocked group BadGrp", r.blockedBy(facts("Movie.2026.1080p.WEB-DL.x264-BADGRP"), listOf("eng")))
        assertEquals("contains “hc”", r.blockedBy(facts("Movie.2026.1080p.HC.WEBRip.x264-GRP"), listOf("eng")))
        assertEquals("contains “/kor-?sub/”", r.blockedBy(facts("Movie.2026.1080p.KORSUB.WEBRip.x264-GRP"), listOf("eng")))
        assertNull(r.blockedBy(facts("Movie.2026.1080p.WEBRip.x264-CHC"), listOf("eng")))    // whole words only
        assertEquals("audio not in your languages", r.blockedBy(facts("Movie.2026.1080p.WEB-DL.x264-GRP", audio = listOf("ita")), listOf("eng", "ell")))
        assertNull(r.blockedBy(facts("Movie.2026.1080p.WEB-DL.x264-GRP", audio = listOf("ita", "eng")), listOf("eng", "ell")))
        assertNull(r.blockedBy(facts("Movie.2026.1080p.WEB-DL.x264-GRP"), listOf("eng")))    // unknown audio passes
        val need = StreamRules(requiredKeywords = listOf("amzn", "nf"))
        assertEquals("no required keyword", need.blockedBy(facts("Movie.2026.1080p.WEB-DL.x264-GRP"), listOf("eng")))
        assertNull(need.blockedBy(facts("Movie.2026.1080p.NF.WEB-DL.x264-GRP"), listOf("eng")))
    }

    @Test fun preferencesAddBonusWithReasons() {
        val r = StreamRules(preferredGroups = listOf("FLUX"), preferSurround = true)
        val (b, why) = r.bonus(facts("Movie.2026.1080p.WEB-DL.DDP5.1.x264-FLUX"), subtitleFit = false)
        assertEquals(33.0, b, 0.001)
        assertEquals(listOf("preferred group FLUX", "surround sound"), why)
        val fast = StreamRules(emphasis = "fast").bonus(facts("Movie.2026.1080p.WEB-DL-GRP", size = 10 * gb), false).first
        val big = StreamRules(emphasis = "fast").bonus(facts("Movie.2026.1080p.WEB-DL-GRP", size = 30 * gb), false).first
        assertTrue(fast > big)
        assertEquals(20.0, StreamRules(emphasis = "subtitles").bonus(facts("Movie.2026.1080p.WEB-DL-GRP"), true).first, 0.001)
    }

    @Test fun jsonRoundTripValidatesValues() {
        val rules = StreamRules.from(JSONObject().put("cachedOnly", true).put("minRes", "4K").put("maxResults", 7)
            .put("movieMaxGb", -3).put("emphasis", "quality").put("audioLanguages", JSONArray(listOf("el", "en", "en")))
            .put("blockedGroups", JSONArray(listOf(" YIFY ", "yify", ""))))
        assertTrue(rules.cachedOnly)
        assertEquals("any", rules.minRes)
        assertEquals(20, rules.maxResults)
        assertEquals(0.0, rules.movieMaxGb, 0.0)
        assertEquals("quality", rules.emphasis)
        assertEquals(listOf("YIFY"), rules.blockedGroups)
        assertEquals(rules, StreamRules.from(rules.toJson()))
        assertFalse(StreamRules.from(null).cachedOnly)
    }

    @Test fun contentRulesDefaultToBuiltInListsAndCanBeEdited() {
        assertEquals(ContentFilter.DEFAULT_COUNTRIES, ContentRules.from(null).countries)
        val edited = ContentRules.from(JSONObject().put("countries", JSONArray(listOf("jp", "XX"))).put("languages", JSONArray()).put("hideAnime", false))
        assertEquals(setOf("JP"), edited.countries)
        assertTrue(edited.languages.isEmpty())
        assertFalse(edited.hideAnime)
        assertEquals(edited, ContentRules.from(edited.toJson()))
    }
}
