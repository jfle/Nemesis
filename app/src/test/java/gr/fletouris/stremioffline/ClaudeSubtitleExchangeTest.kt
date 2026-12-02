package gr.fletouris.stremioffline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

class ClaudeSubtitleExchangeTest {
    @get:Rule val folder = TemporaryFolder()
    private val source = listOf(Cue(100, 700, "Hello"), Cue(1100, 1700, "Thank you"))
    private val translated = listOf(Cue(100, 700, "Γεια σου"), Cue(1100, 1700, "Ευχαριστώ"))
    private val fingerprint = ClaudeSubtitleExchange.timing(source)

    @Test fun acceptsFencedTranslationWithTheSameCueTimings() {
        val srt = SubText.toSrt(translated)
        val fenced = "Here is the SRT:\n```srt\n$srt```"
        assertEquals(srt, ClaudeSubtitleExchange.validateTranslation(fenced, fingerprint))
        assertTrue(ClaudeSubtitleExchange.instructions("Movie.el.srt", srt).endsWith("\nSUBTITLES\n\n$srt"))
    }

    @Test fun rejectsAnIncompleteTranslationOrChangedTiming() {
        val differentTime = listOf(translated[0], translated[1].copy(end = 1900))
        for (cues in listOf(translated.take(1), differentTime, source)) {
            assertThrows(IllegalArgumentException::class.java) {
                ClaudeSubtitleExchange.validateTranslation(SubText.toSrt(cues), fingerprint)
            }
        }
    }

    @Test fun keepsAnExistingGreekSubtitle() {
        val video = folder.newFile("Movie.mkv")
        val original = File(video.parentFile, "Movie.el.srt").apply { writeText("Original") }
        val srt = SubText.toSrt(translated)
        val result = ClaudeSubtitleExchange.writeTranslation(video, srt)
        assertEquals("Movie.el.2.srt", result.name)
        assertEquals(srt, result.readText())
        assertEquals("Original", original.readText())
    }

    @Test fun boundsSubtitleImports() {
        val bytes = ByteArray(ClaudeSubtitleExchange.MAX_BYTES)
        assertEquals(bytes.size, ClaudeSubtitleExchange.readBounded(ByteArrayInputStream(bytes)).size)
        assertThrows(IllegalArgumentException::class.java) {
            ClaudeSubtitleExchange.readBounded(ByteArrayInputStream(ByteArray(bytes.size + 1)))
        }
    }
}
