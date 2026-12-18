package gr.fletouris.nemesis

import java.io.InterruptedIOException

/** Send bounded requests to AtlasMedia Server and preserve the original cue timestamps. */
internal class AiTranslator(
    private val translateBatch: (List<String>, String) -> List<String>,
    private val retryDelays: List<Long> = listOf(1_000L, 3_000L, 8_000L, 15_000L),
) {
    private class IncompleteTranslation : Exception()

    fun translate(cues: List<Cue>, language: String, progress: (Int, Int) -> Unit): List<Cue> {
        val translated = ArrayList<Cue>(cues.size)
        for (batch in cues.chunked(20)) {
            checkInterrupted()
            val lines = translateLines(batch.map { it.text }, language, 0)
            translated.addAll(batch.zip(lines) { cue, line -> cue.copy(text = line) })
            progress(translated.size, cues.size)
        }
        return translated
    }

    /**
     * Translates one batch, splitting it in half when the server returns an incomplete reply or keeps failing
     * after the normal retries. A single difficult batch therefore never ends a long subtitle translation;
     * client errors (bad key, forbidden) are not retried or split.
     */
    private fun translateLines(lines: List<String>, language: String, depth: Int): List<String> {
        checkInterrupted()
        try {
            val out = request(lines, language)
            if (out.size != lines.size || lines.indices.any { i -> lines[i].isNotBlank() && out[i].isBlank() }) {
                throw IncompleteTranslation()
            }
            return out
        } catch (e: Exception) {
            if (e is InterruptedIOException || Thread.currentThread().isInterrupted) throw e
            if (!splitAllowed(e) || lines.size <= 1 || depth >= 4) {
                if (e is IncompleteTranslation) throw IllegalArgumentException(INCOMPLETE)
                throw e
            }
        }
        val middle = (lines.size + 1) / 2
        return translateLines(lines.subList(0, middle), language, depth + 1) +
            translateLines(lines.subList(middle, lines.size), language, depth + 1)
    }

    /** One batch, retried after a network drop, a busy server or a provider timeout instead of ending the translation. */
    private fun request(lines: List<String>, language: String): List<String> {
        var attempt = 0
        while (true) {
            checkInterrupted()
            try {
                return translateBatch(lines, language)
            } catch (e: Exception) {
                if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Subtitle translation cancelled.")
                if (attempt >= retryDelays.size || !retryable(e)) throw e
                val wait = retryDelays[attempt++]
                if (wait > 0) try {
                    Thread.sleep(wait)
                } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException("Subtitle translation cancelled.")
                }
            }
        }
    }

    private fun checkInterrupted() {
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Subtitle translation cancelled.")
    }

    private fun retryable(error: Exception): Boolean = when (error) {
        is IllegalArgumentException, is InterruptedIOException -> false
        is ApiError -> error.status !in 400..499 || error.status == 408 || error.status == 429
        else -> true
    }

    private fun splitAllowed(error: Exception): Boolean = when (error) {
        is IncompleteTranslation -> true
        is IllegalArgumentException, is InterruptedIOException -> false
        is ApiError -> error.status !in 400..499 || error.status == 408 || error.status == 429
        else -> true
    }

    private companion object {
        const val INCOMPLETE = "AtlasMedia Server returned an incomplete translation."
    }
}
