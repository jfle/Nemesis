package gr.fletouris.nemesis

import java.io.InterruptedIOException

/** Send bounded requests to AtlasMedia Server and preserve the original cue timestamps. */
internal class AiTranslator(private val translateBatch: (List<String>, String) -> List<String>) {
    fun translate(cues: List<Cue>, language: String, progress: (Int, Int) -> Unit): List<Cue> {
        val translated = ArrayList<Cue>(cues.size)
        for (batch in cues.chunked(20)) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Subtitle translation cancelled.")
            val lines = translateBatch(batch.map { it.text }, language)
            require(lines.size == batch.size && lines.withIndex().none { (i, line) ->
                line.isBlank() && batch[i].text.isNotBlank()
            }) { "AtlasMedia Server returned an incomplete translation." }
            translated.addAll(batch.zip(lines) { cue, line -> cue.copy(text = line) })
            progress(translated.size, cues.size)
        }
        return translated
    }
}
