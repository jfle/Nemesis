package gr.fletouris.nemesis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InterruptedIOException

class AiTranslatorTest {
    private val cues = (1..45).map { Cue(it * 3000L, it * 3000L + 2000, "Line $it") }

    @Test fun sendsBatchesOfTwentyAndKeepsCueTimings() {
        val calls = mutableListOf<List<String>>()
        val progress = mutableListOf<Int>()
        val translator = AiTranslator({ lines, language ->
            assertEquals("Greek", language)
            calls += lines
            lines.map { "GR $it" }
        })

        val translated = translator.translate(cues, "Greek") { done, total ->
            assertEquals(45, total)
            progress += done
        }

        assertEquals(listOf(20, 20, 5), calls.map { it.size })
        assertEquals(listOf(20, 40, 45), progress)
        assertEquals(cues.map { it.start }, translated.map { it.start })
        assertEquals(cues.map { it.end }, translated.map { it.end })
        assertEquals("GR Line 1", translated.first().text)
        assertEquals("GR Line 45", translated.last().text)
    }

    @Test fun rejectsIncompleteTranslations() {
        val translator = AiTranslator({ lines, _ -> lines.dropLast(1).map { "GR $it" } })
        val error = runCatching { translator.translate(cues.take(4), "Greek") { _, _ -> } }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertEquals("AtlasMedia Server returned an incomplete translation.", error?.message)
    }

    @Test fun allowsBlankSourceLinesToStayBlank() {
        val input = listOf(Cue(0, 1000, "Hello"), Cue(1000, 2000, "   "))
        val translator = AiTranslator({ lines, _ -> lines.map { if (it.isBlank()) "" else "GR $it" } })
        val translated = translator.translate(input, "Greek") { _, _ -> }
        assertEquals(listOf("GR Hello", ""), translated.map { it.text })
    }

    @Test fun retriesBatchesAfterATemporaryFailure() {
        var calls = 0
        val translator = AiTranslator({ lines, _ ->
            calls++
            if (calls < 3) throw ApiError(502, "Server translation failed.")
            lines.map { "GR $it" }
        }, retryDelays = listOf(0L, 0L))
        val translated = translator.translate(cues.take(4), "Greek") { _, _ -> }
        assertEquals(3, calls)
        assertEquals("GR Line 1", translated.first().text)
    }

    @Test fun backgroundFailureRetainsTheStatusForThePlaybackRetryDecision() {
        val task = java.util.concurrent.FutureTask<Unit> { throw ApiError(403, "No access.") }
        task.run()
        val error = runCatching { task.translationResult() }.exceptionOrNull()
        assertTrue(error is ApiError && error.status == 403)
    }

    @Test fun doesNotRetryAClientError() {
        var calls = 0
        val translator = AiTranslator({ _, _ ->
            calls++
            throw ApiError(403, "No access.")
        }, retryDelays = listOf(0L, 0L))
        val error = runCatching { translator.translate(cues.take(4), "Greek") { _, _ -> } }.exceptionOrNull()
        assertEquals(1, calls)
        assertTrue(error is ApiError)
    }

    @Test fun splitsABatchWhenTheServerKeepsReturningIncompleteReplies() {
        val calls = mutableListOf<Int>()
        val translator = AiTranslator({ lines, _ ->
            calls += lines.size
            if (lines.size > 1) lines.dropLast(1).map { "GR $it" } else lines.map { "GR $it" }
        }, retryDelays = emptyList())
        val translated = translator.translate(cues.take(4), "Greek") { _, _ -> }
        assertEquals(listOf("GR Line 1", "GR Line 2", "GR Line 3", "GR Line 4"), translated.map { it.text })
        assertEquals(listOf(4, 2, 1, 1, 2, 1, 1), calls)
    }

    @Test fun splitsABatchAfterRetryableServerFailures() {
        val calls = mutableListOf<Int>()
        val translator = AiTranslator({ lines, _ ->
            calls += lines.size
            if (lines.size > 1) throw ApiError(502, "Server translation failed.")
            lines.map { "GR $it" }
        }, retryDelays = listOf(0L))
        val translated = translator.translate(cues.take(2), "Greek") { _, _ -> }
        assertEquals(listOf("GR Line 1", "GR Line 2"), translated.map { it.text })
        assertEquals(listOf(2, 2, 1, 1), calls)
    }

    @Test fun stopsWhenCancelledBetweenBatches() {
        var calls = 0
        val translator = AiTranslator({ lines, _ ->
            calls++
            Thread.currentThread().interrupt()
            lines.map { "GR $it" }
        })
        val error = runCatching {
            translator.translate(cues, "Greek") { _, _ -> }
        }.exceptionOrNull()
        assertTrue(error is InterruptedIOException)
        assertEquals(1, calls)
        Thread.interrupted()
    }
}
