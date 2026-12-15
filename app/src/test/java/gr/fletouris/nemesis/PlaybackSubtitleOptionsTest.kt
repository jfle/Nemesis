package gr.fletouris.nemesis

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSubtitleOptionsTest {
    @Test fun automaticFallbackWaitsForPlaybackToReportDuration() = runBlocking {
        var reads = 0
        val duration = awaitSubtitleDuration({ if (++reads == 1) 0L else 120_000L }, timeoutMs = 1_000)
        assertEquals(120_000L, duration)
        assertEquals(0L, awaitSubtitleDuration({ 0L }, timeoutMs = 25))
    }

    /** 6.11: subtitles whose timing is already known are not checked against the dialogue. */
    @Test fun knownTimingSkipsTheDialogueCheck() {
        fun match(lang: String, hash: Boolean = false, score: Int = 0, url: String = "https://example.test/$lang") =
            Subtitles.Match(url, lang, "", null, hash, score)
        val hashed = Subtitles.OnlineTrack(match("ell", hash = true), "OpenSubtitles", 0)
        val named = Subtitles.OnlineTrack(match("ell", score = 40), "OpenSubtitles", 0)
        val other = Subtitles.OnlineTrack(match("ell", score = 10), "OpenSubtitles", 3)
        assertEquals("made for this exact file", Subtitles.timingReason(hashed, fitted = false))
        assertEquals("made for this release", Subtitles.timingReason(named, fitted = false))
        assertEquals(null, Subtitles.timingReason(other, fitted = false))
        assertEquals("fitted to a subtitle made for this release", Subtitles.timingReason(other, fitted = true))
        val builtIn = Subtitles.OnlineTrack(match("ell"), "AI translation", 4, match("eng", url = "builtin:3"), ai = true)
        assertEquals("translated from the subtitles built into the video", Subtitles.timingReason(builtIn, fitted = false))
        val fromRelease = Subtitles.OnlineTrack(match("ell"), "AI translation", 2, match("eng", hash = true), ai = true)
        assertEquals("translated from a subtitle made for this release", Subtitles.timingReason(fromRelease, fitted = false))
        val fromAny = Subtitles.OnlineTrack(match("ell"), "AI translation", 4, match("eng", score = 5), ai = true)
        assertEquals(null, Subtitles.timingReason(fromAny, fitted = true))
    }

    @Test fun automaticSelectionUsesConfiguredLanguageAndMatchOrder() {
        fun track(lang: String, rank: Int, ai: Boolean = false) =
            Subtitles.OnlineTrack(Subtitles.Match("https://example.test/$lang/$rank", lang, "", null, false, 0), "", rank, ai = ai)

        val english = track("eng", 0)
        val french = track("fra", 0)
        val greekTimed = track("ell", 1)
        val greekOriginal = track("ell", 3)
        val greekMatchedTranslation = track("ell", 2, true)
        val greekCatalogTranslation = track("ell", 4, true)
        val found = Subtitles.OnlineResult(
            listOf(english, french, greekTimed, greekOriginal),
            listOf(greekMatchedTranslation, greekCatalogTranslation), false,
        )
        assertEquals(
            // Human subtitles in a language (synced to the audio) come before machine translations into it.
            listOf(french to true, greekTimed to true, greekTimed to false, greekOriginal to false,
                greekMatchedTranslation to false, greekCatalogTranslation to false, english to true),
            Subtitles.automaticAttempts(found, listOf("fra", "ell", "eng"), translate = true),
        )
        assertEquals(
            listOf(greekTimed to true, greekTimed to false, greekOriginal to false),
            Subtitles.automaticAttempts(found, listOf("ell"), translate = false),
        )
    }

    @Test fun alternateTranslationsKeepTheSelectedSource() {
        val first = Subtitles.Match("https://example.test/a.srt", "eng", "WEB-DL", 23.976, true, 44)
        val second = Subtitles.Match("https://example.test/b.srt", "fra", "Blu-ray", 24.0, false, 18)
        val options = Subtitles.translationOptions(listOf(first, first, second), "ell")
        assertEquals(listOf(first, second), options.map { it.reference })
        assertEquals(listOf("ell", "ell"), options.map { it.lang })
        assertEquals(listOf(2, 4), options.map { it.rank })
        assertTrue(options.all { it.ai })
    }

    @Test fun skipOnlyAppliesDuringAnOpeningThatFitsTheVideo() {
        val opening = IntroSkip.Seg(1_000, 30_000, "online")
        assertTrue(IntroController.inSegment(opening, 5_000, 45_000))
        assertFalse(IntroController.inSegment(opening, 35_000, 45_000))
        assertFalse(IntroController.inSegment(opening, 5_000, 20_000))
        assertFalse(IntroController.inSegment(opening, 5_000, 0))
    }

    @Test fun translationMayUseAnyLanguageInTheRightOrder() {
        fun m(lang: String, fps: Double?, hash: Boolean = false, score: Int = 10) =
            Subtitles.Match("https://example.test/$lang/$fps/$hash/$score", lang, "", fps, hash, score)
        val exactPortuguese = m("por", 23.976, hash = true, score = 50)
        val englishOtherFps = m("eng", 25.0, score = 20)
        val englishSameFps = m("eng", 23.976, score = 15)
        val japaneseSameFps = m("jpn", 23.976, score = 30)
        val arabicUnknownFps = m("ara", null, score = 35)
        val greekTarget = m("ell", 23.976, score = 60)
        val knownMismatch = m("fra", 23.976, score = -5)
        val ranked = Subtitles.rankTranslationSources(
            listOf(englishOtherFps, arabicUnknownFps, japaneseSameFps, greekTarget, knownMismatch, englishSameFps, exactPortuguese),
            target = "ell", preferred = listOf("eng"),
        )
        // The exact release first whatever its language, then a frame-rate fit (your languages first), then unknown,
        // then a different frame rate. The target language and known mismatches are never translation sources.
        assertEquals(listOf(exactPortuguese, englishSameFps, japaneseSameFps, arabicUnknownFps, englishOtherFps), ranked)
    }

    @Test fun translationWorksWithNoPreferredLanguages() {
        val korean = Subtitles.Match("https://example.test/k.srt", "kor", "", null, false, 5)
        val unknown = Subtitles.Match("https://example.test/u.srt", "und", "", null, false, 50)
        assertEquals(listOf(korean), Subtitles.rankTranslationSources(listOf(unknown, korean), "ell", emptyList()))
    }

    @Test fun frameRateFit() {
        assertEquals(2, Subtitles.fpsFit(23.976, 23.98))
        assertEquals(1, Subtitles.fpsFit(null, 25.0))
        assertEquals(0, Subtitles.fpsFit(25.0, 23.976))
    }

    @Test fun legacySubtitlesInOtherLanguagesDecode() {
        assertEquals("windows-1256", Subtitles.legacyCharset("ara"))
        assertEquals("windows-1255", Subtitles.legacyCharset("heb"))
        assertEquals("windows-1251", Subtitles.legacyCharset("ukr"))
        assertEquals("windows-1252", Subtitles.legacyCharset("fra"))
        val hebrew = "שלום".toByteArray(java.nio.charset.Charset.forName("windows-1255"))
        assertEquals("שלום", String(hebrew, java.nio.charset.Charset.forName(Subtitles.legacyCharset("heb"))))
    }
}
