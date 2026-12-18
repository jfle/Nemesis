package gr.fletouris.nemesis

import java.io.InterruptedIOException

/** Send bounded requests to AtlasMedia Server and preserve the original cue timestamps. */
internal class AiTranslator(
    private val translateBatch: (List<String>, String) -> List<String>,
    private val retryDelays: List<Long> = listOf(1_000L, 3_000L, 8_000L, 15_000L),
) {
    fun translate(cues: List<Cue>, language: String, progress: (Int, Int) -> Unit): List<Cue> {
        val translated = ArrayList<Cue>(cues.size)
        for (batch in cues.chunked(20)) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Subtitle translation cancelled.")
            val lines = request(batch.map { it.text }, language)
            require(lines.size == batch.size && lines.withIndex().none { (i, line) ->
                line.isBlank() && batch[i].text.isNotBlank()
            }) { "AtlasMedia Server returned an incomplete translation." }
            translated.addAll(batch.zip(lines) { cue, line -> cue.copy(text = line) })
            progress(translated.size, cues.size)
        }
        return translated
    }

    /** One batch, retried after a network drop, a busy server or a provider timeout instead of ending the translation. */
    private fun request(lines: List<String>, language: String): List<String> {
        var attempt = 0
        while (true) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Subtitle translation cancelled.")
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

    private fun retryable(error: Exception): Boolean = when (error) {
        is IllegalArgumentException, is InterruptedIOException -> false
        is ApiError -> error.status !in 400..499 || error.status == 408 || error.status == 429
        else -> true
    }
}
