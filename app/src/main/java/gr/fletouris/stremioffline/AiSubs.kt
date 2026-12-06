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
    private data class Translation(val cues: List<Cue>, val provider: String)
    private val translations = ConcurrentHashMap<String, FutureTask<Translation>>()

    /** Automatic use after a download: only in "fallback" mode and with something configured. */
    fun autoFallback(): Boolean = store.mode == "fallback" && store.hasAnyProvider()

    fun targetLang(): String = cfg.translationLanguage ?: cfg.subtitleLangs.firstOrNull { it != "eng" && it in AiKinds.languages } ?: "ell"

    fun translateOnline(cues: List<Cue>, code: String, fresh: Boolean = false): List<Cue> {
        android.util.Log.i("NemesisSubtitles", "Online translation started (language=$code, cues=${cues.size})")
        val result = translateCached(cues, code, fresh)
        android.util.Log.i("NemesisSubtitles", "Online translation finished (language=$code, cues=${result.cues.size}, provider=${result.provider})")
        return result.cues
    }

    private fun translateCached(cues: List<Cue>, code: String, fresh: Boolean = false,
                                progress: (Int, Int) -> Unit = { _, _ -> }): Translation {
        val language = AiKinds.languages[code] ?: throw IllegalArgumentException("This subtitle language is unavailable.")
        val transcript = org.json.JSONArray(cues.map { it.text }).toString()
        val key = OnlinePlayback.sourceKey("dialogue-v1:$code:$transcript")
        val originalKey = OnlinePlayback.sourceKey("$code:\n${SubText.toSrt(cues)}")
        val file = File(cache, "$key.srt")
        val expiry = System.currentTimeMillis() - 30L * 86_400_000
        var mine = false
        val task = translations.computeIfAbsent(key) {
            mine = true
            FutureTask {
                val cached = if (fresh) null else listOf(file, File(cache, "$originalKey.srt")).firstNotNullOfOrNull {
                    it.takeIf { candidate -> candidate.isFile && candidate.lastModified() >= expiry }
                        ?.let { candidate -> runCatching { SubText.parse(candidate.readText()) }.getOrNull() }
                        ?.takeIf { saved -> saved.size == cues.size }
                }
                cached?.let { Translation(it, "cached translation") } ?: translator.translate(cues, language, progress = progress).let { translated ->
                    if (translated.failed != 0) throw IllegalArgumentException(incomplete(translated.failed, cues.size) +
                        (translated.lastError?.let { " · ${it.take(140)}" } ?: ""))
                    runCatching {
                        cache.mkdirs()
                        cache.listFiles()?.filter { it.extension == "srt" && it.lastModified() < expiry }?.forEach { it.delete() }
                        U.writeAtomic(file, SubText.toSrt(translated.cues))
                    }
                    Translation(translated.cues, translated.used.entries.sortedByDescending { it.value }.joinToString(", ") { it.key })
                }
            }
        }
        if (mine) task.run()
        try {
            val result = task.get()
            return result.copy(cues = cues.zip(result.cues) { original, translated -> original.copy(text = translated.text) })
        } finally {
            if (mine) translations.remove(key, task)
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
            val local = library.find(stremioId)
            val video = local?.video
            val modified = video?.lastModified()
            val size = video?.length() ?: 0L
            val localSource = local?.let { subs.localTranslationSource(it, code) }
            val src = localSource?.takeUnless { preferFresh } ?: run {
                val hash = video?.let { v -> runCatching { OsHash.of(v) }.getOrNull() }
                val matches = runCatching { subs.matches(type, stremioId, filename ?: video?.name, hash, size) }
                    .getOrElse { error -> if (localSource == null) throw error else emptyList() }
                val downloaded = subs.translationSources(matches, code).take(6).firstNotNullOfOrNull { match ->
                    subs.usableCues(match, 30)?.let { Subtitles.Source(it, Subtitles.translationSourceLabel(match.lang, match.release)) }
                }
                downloaded ?: localSource
            }
                ?: return Outcome(null, "No subtitle to translate was found.")
            var last = -1
            val r = translateCached(src.cues, code, fresh = preferFresh) { done, total ->
                val pct = done * 100 / total
                if (pct != last) { last = pct; onProgress(pct) }
            }
            if (video != null && (!video.isFile || video.length() != size || video.lastModified() != modified))
                return Outcome(null, "This download changed during translation. Try again.")
            val variant = if (preferFresh) "ai-${System.nanoTime().toString(36)}" else "ai"
            val name = "$baseName.${U.lang2(code)}.$variant.srt"
            try {
                U.writeAtomic(File(dir, name), SubText.toSrt(r.cues))
                SubMeta.recordTranslation(dir, baseName, name, src.label)
            } catch (e: Exception) {
                translator.diagnostics?.error("Saving translated subtitles", e)
                throw e
            }
            library.invalidate()
            return Outcome(name, "AI subtitles created (${src.cues.size} cues · ${r.provider})")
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
