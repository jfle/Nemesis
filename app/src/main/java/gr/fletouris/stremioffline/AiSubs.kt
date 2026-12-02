package gr.fletouris.stremioffline

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.FutureTask

/**
 * Translates release-matched subtitles for streaming or downloaded videos.
 */
class AiSubs(private val cfg: Config, private val subs: Subtitles, val store: AiStore, val translator: AiTranslator,
             private val library: Library, private val syncer: SubSyncer, private val cache: File, private val notice: (String) -> Unit) {
    class Outcome(val file: String?, val message: String)

    private val running = ConcurrentHashMap.newKeySet<String>()
    private val online = ConcurrentHashMap<String, FutureTask<List<Cue>>>()

    /** Automatic use after a download: only in "fallback" mode and with something configured. */
    fun autoFallback(): Boolean = store.mode == "fallback" && store.hasAnyProvider()

    fun targetLang(): String = cfg.subtitleLangs.firstOrNull { it != "eng" && it in AiKinds.languages } ?: "ell"

    fun translateOnline(cues: List<Cue>, code: String, fresh: Boolean = false): List<Cue> {
        val language = AiKinds.languages[code] ?: throw IllegalArgumentException("This subtitle language is unavailable.")
        val key = OnlinePlayback.sourceKey("$code:\n${SubText.toSrt(cues)}")
        val file = File(cache, "$key.srt")
        val expiry = System.currentTimeMillis() - 30L * 86_400_000
        var mine = false
        val task = online.computeIfAbsent(key) {
            mine = true
            FutureTask {
                file.takeIf { !fresh && it.isFile && it.lastModified() >= expiry }?.let {
                    runCatching { SubText.parse(it.readText()) }.getOrNull()?.takeIf { it.size == cues.size }
                } ?: translator.translate(cues, language).let { translated ->
                    if (translated.failed != 0) throw IllegalArgumentException(incomplete(translated.failed, cues.size))
                    runCatching {
                        cache.mkdirs()
                        cache.listFiles()?.filter { it.extension == "srt" && it.lastModified() < expiry }?.forEach { it.delete() }
                        U.writeAtomic(file, SubText.toSrt(translated.cues))
                    }
                    translated.cues
                }
            }
        }
        if (mine) task.run()
        try {
            return task.get()
        } finally {
            if (mine) online.remove(key, task)
        }
    }

    /** Blocking. Saves "<base>.<lang>.ai.srt" next to the video. */
    fun generate(type: String, stremioId: String, dir: File, baseName: String, filename: String?, onProgress: (Int) -> Unit = {}): Outcome {
        if (!running.add(stremioId)) return Outcome(null, "Already translating this title")
        try {
            return generateLocked(type, stremioId, dir, baseName, filename, onProgress = onProgress)
        } finally { running.remove(stremioId) }
    }

    private fun generateLocked(type: String, stremioId: String, dir: File, baseName: String, filename: String?,
                               preferFresh: Boolean = false, onProgress: (Int) -> Unit = {}): Outcome {
        try {
            if (!store.hasAnyProvider()) return Outcome(null, "No AI provider is set up (Settings → AI subtitles)")
            val code = targetLang()
            val lang = AiKinds.languages[code] ?: "Greek"
            val local = library.find(stremioId)
            val video = local?.video
            val modified = video?.lastModified()
            val size = video?.length() ?: 0L
            val localSource = local?.let { subs.localTranslationSource(it, code) }
            val src = localSource?.takeUnless { preferFresh } ?: run {
                val hash = video?.let { v -> runCatching { OsHash.of(v) }.getOrNull() }
                val matches = runCatching { subs.matches(type, stremioId, filename ?: video?.name, hash, size) }
                    .getOrElse { error -> if (localSource == null) throw error else emptyList() }
                val downloaded = subs.translationSources(matches, code).take(6).firstNotNullOfOrNull { subs.usableCues(it, 30) }
                downloaded ?: localSource
            }
                ?: return Outcome(null, "No subtitle to translate was found.")
            var last = -1
            val r = translator.translate(src, lang) { done, total -> val pct = done * 100 / total; if (pct != last) { last = pct; onProgress(pct) } }
            if (r.failed != 0) return Outcome(null, incomplete(r.failed, src.size) + (r.lastError?.let { " · ${it.take(140)}" } ?: ""))
            if (video != null && (!video.isFile || video.length() != size || video.lastModified() != modified))
                return Outcome(null, "This download changed during translation. Try again.")
            val variant = if (preferFresh) "ai-${System.nanoTime().toString(36)}" else "ai"
            val name = "$baseName.${U.lang2(code)}.$variant.srt"
            U.writeAtomic(File(dir, name), SubText.toSrt(r.cues))
            library.invalidate()
            val engines = r.used.entries.sortedByDescending { it.value }.joinToString(", ") { it.key }
            return Outcome(name, "AI subtitles created (${src.size} cues · $engines)")
        } catch (e: Exception) {
            return Outcome(null, "AI subtitles failed: ${e.message}")
        }
    }

    /** Fetches, translates, and synchronizes subtitles without downloading the video again. */
    fun retryFor(stremioId: String) {
        val local = library.find(stremioId) ?: throw IllegalArgumentException("Not in the library")
        if (!store.hasAnyProvider()) throw IllegalArgumentException("No AI provider is set up (Settings → AI subtitles)")
        val id = U.parseId(stremioId)
        val type = if (id.isEpisode) "series" else "movie"
        val video = local.video
        val filename = library.sourceFilename(stremioId) ?: video.name
        require(running.add(stremioId)) { "Already translating this title" }
        Thread({
            try {
                val result = generateLocked(type, stremioId, video.parentFile!!, video.nameWithoutExtension, filename, preferFresh = true)
                if (result.file == null) {
                    notice(result.message)
                } else {
                    val synced = runCatching {
                        syncer.process(type, stremioId, video, filename, newTranslation = result.file)
                    }
                    notice(when {
                        synced.isFailure -> "${result.message}. Sync failed. Use Check subtitles to retry."
                        synced.getOrNull() == null -> "${result.message}. Subtitle sync is queued."
                        synced.getOrThrow()?.optJSONObject("files")?.let { files ->
                            files.keys().asSequence().any {
                                val status = files.optJSONObject(it)
                                status?.optString("source") == "ai" && status.optString("status") != "rejected"
                            }
                        } == true -> "${result.message}. Subtitle timing checked."
                        else -> "${result.message}. The translation did not match this video."
                    })
                }
            } finally { running.remove(stremioId) }
        }, "subtitle-retry").start()
    }

    private fun incomplete(failed: Int, total: Int) =
        "Translation incomplete ($failed of $total cues unfinished). Try again when an AI provider is available."
}
