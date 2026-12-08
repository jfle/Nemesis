package gr.fletouris.stremioffline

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
}
