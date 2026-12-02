package gr.fletouris.stremioffline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSubtitleOptionsTest {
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
