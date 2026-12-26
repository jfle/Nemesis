package gr.fletouris.nemesis

import android.content.Context
import java.io.File
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.FutureTask

// Playback needs the actual HTTP status, not FutureTask's ExecutionException wrapper.
internal fun <T> FutureTask<T>.translationResult(): T = try {
    get()
} catch (error: java.util.concurrent.ExecutionException) {
    throw error.cause ?: error
}

/**
 * Translates release-matched subtitles for streaming or downloaded videos.
 */
class AiSubs(private val cfg: Config, private val subs: Subtitles, private val account: NemesisAccount,
             private val diagnostics: Diagnostics, context: Context,
             private val library: Library, private val syncer: SubSyncer, private val cache: File, private val notice: (String) -> Unit) {
    class Outcome(val file: String?, val message: String)

    private val running = ConcurrentHashMap.newKeySet<String>()
    private data class Translation(val cues: List<Cue>, val provider: String)
    private val translations = ConcurrentHashMap<String, FutureTask<Translation>>()

    private val translator = AiTranslator(account::translateLines)
    private val preferences = context.getSharedPreferences("translation-options", Context.MODE_PRIVATE)

    init {
        val legacy = File(context.filesDir, "ai-providers.json")
        if (!preferences.contains("mode")) {
            val mode = runCatching { JSONObject(legacy.readText()).optString("mode") }.getOrNull()
            setMode(mode ?: "fallback")
        }
        // Provider keys live on AtlasMedia Server now; a stale device copy would only leak them.
        legacy.delete()
    }

    val mode: String get() = preferences.getString("mode", "fallback") ?: "fallback"
    fun setMode(mode: String) {
        preferences.edit().putString("mode", mode.takeIf { it in listOf("fallback", "manual", "off") } ?: "fallback").apply()
    }

    fun canTranslate(): Boolean = mode != "off" && account.signedIn

    fun settings(): JSONObject {
        val server = if (account.signedIn) runCatching { account.translationStatus() }.getOrElse {
            JSONObject().put("message", it.message)
        } else JSONObject().put("message", "Pair this player with your AtlasMedia Server first.")
        return server.put("mode", mode)
    }

    /** Automatic use after a download when the server has a provider configured. */
    fun autoFallback(): Boolean = mode == "fallback" && account.signedIn &&
        runCatching { account.translationStatus().optBoolean("configured") }.getOrDefault(false)

    fun targetLang(): String = cfg.subtitleLanguage

    fun translateOnline(cues: List<Cue>, code: String, fresh: Boolean = false,
                        progress: (Int, Int) -> Unit = { _, _ -> }): List<Cue> {
        android.util.Log.i("NemesisSubtitles", "Online translation started (language=$code, cues=${cues.size})")
        val result = translateCached(cues, code, fresh, progress)
        android.util.Log.i("NemesisSubtitles", "Online translation finished (language=$code, cues=${result.cues.size}, provider=${result.provider})")
        return result.cues
    }

    private fun translationKey(cues: List<Cue>, code: String): String {
        val transcript = org.json.JSONArray(cues.map { it.text }).toString()
        return OnlinePlayback.sourceKey("dialogue-v1:$code:$transcript")
    }

    internal fun cachedOnline(cues: List<Cue>, code: String): List<Cue>? {
        val expiry = System.currentTimeMillis() - 30L * 86_400_000
        val originalKey = OnlinePlayback.sourceKey("$code:\n${SubText.toSrt(cues)}")
        return listOf(translationKey(cues, code), originalKey).firstNotNullOfOrNull { key ->
            val file = File(cache, "$key.srt")
            if (!file.isFile || file.lastModified() < expiry) return@firstNotNullOfOrNull null
            runCatching { SubText.parse(file.readText()) }.getOrNull()
                ?.takeIf { it.size == cues.size }
                ?.let { saved -> cues.zip(saved) { original, translated -> original.copy(text = translated.text) } }
        }
    }

    internal fun cacheOnline(cues: List<Cue>, code: String, translated: List<Cue>) {
        runCatching {
            cache.mkdirs()
            val expiry = System.currentTimeMillis() - 30L * 86_400_000
            cache.listFiles()?.filter { it.extension == "srt" && it.lastModified() < expiry }?.forEach { it.delete() }
            U.writeAtomic(File(cache, "${translationKey(cues, code)}.srt"), SubText.toSrt(translated))
        }.onFailure { diagnostics.error("Translation cache write", it) }
    }

    private fun translateCached(cues: List<Cue>, code: String, fresh: Boolean = false,
                                progress: (Int, Int) -> Unit = { _, _ -> }): Translation {
        val language = AiKinds.languages[code] ?: throw IllegalArgumentException("This subtitle language is unavailable.")
        val key = translationKey(cues, code)
        var mine = false
        val task = translations.computeIfAbsent(key) {
            mine = true
            FutureTask {
                val cached = if (fresh) null else cachedOnline(cues, code)
                cached?.let { Translation(it, "cached translation") } ?: run {
                    val translated = translateOnServer(cues, language, progress)
                    cacheOnline(cues, code, translated)
                    Translation(translated, "AtlasMedia Server")
                }
            }
        }
        if (mine) task.run()
        try {
            val result = task.translationResult()
            return result.copy(cues = cues.zip(result.cues) { original, translated -> original.copy(text = translated.text) })
        } finally {
            if (mine) translations.remove(key, task)
        }
    }

    /** One translation run, timed for the Settings > Translation history screen. */
    private fun translateOnServer(cues: List<Cue>, language: String, progress: (Int, Int) -> Unit): List<Cue> {
        val run = Diagnostics.TranslationRun(cues.size)
        val started = System.nanoTime()
        var status = "Failed"
        try {
            val translated = translator.translate(cues, language, progress)
            status = "Completed"
            return translated
        } finally {
            run.attempt(isLocal = false, cues.size, System.nanoTime() - started)
            diagnostics.translations.add(run.entry(status))
        }
    }

    /** Blocking. Saves "<base>.<lang>.ai.srt" next to the video. */
    fun generate(type: String, mediaId: String, dir: File, baseName: String, filename: String?, onProgress: (Int) -> Unit = {}): Outcome {
        if (!running.add(mediaId)) return Outcome(null, "Already translating this title")
        try {
            return generateLocked(type, mediaId, dir, baseName, filename, onProgress = onProgress)
        } finally { running.remove(mediaId) }
    }

    private fun generateLocked(type: String, mediaId: String, dir: File, baseName: String, filename: String?,
                               preferFresh: Boolean = false, onProgress: (Int) -> Unit = {}): Outcome {
        try {
            if (!canTranslate()) return Outcome(null, "Enable translation and pair with AtlasMedia Server (Settings → AI subtitles)")
            val code = targetLang()
            val local = library.find(mediaId)
            val video = local?.video
            val modified = video?.lastModified()
            val size = video?.length() ?: 0L
            val localSource = local?.let { subs.localTranslationSource(it, code) }
            val src = localSource?.takeUnless { preferFresh } ?: run {
                val hash = video?.let { v -> runCatching { OsHash.of(v) }.getOrNull() }
                val matches = runCatching { subs.matches(type, mediaId, filename ?: video?.name, hash, size) }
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
                diagnostics.error("Saving translated subtitles", e)
                throw e
            }
            library.invalidate()
            return Outcome(name, "AI subtitles created (${src.cues.size} cues · ${r.provider})")
        } catch (e: Exception) {
            return Outcome(null, "AI subtitles failed: ${e.message}")
        }
    }

    /** Fetches, translates, and synchronizes subtitles without downloading the video again. */
    fun retryFor(mediaId: String) {
        val local = library.find(mediaId) ?: throw IllegalArgumentException("Not in the library")
        if (!canTranslate()) throw IllegalArgumentException("Enable translation and pair with AtlasMedia Server (Settings → AI subtitles)")
        val id = U.parseId(mediaId)
        val type = if (id.isEpisode) "series" else "movie"
        val video = local.video
        val filename = library.sourceFilename(mediaId) ?: video.name
        require(running.add(mediaId)) { "Already translating this title" }
        Thread({
            try {
                val result = generateLocked(type, mediaId, video.parentFile!!, video.nameWithoutExtension, filename, preferFresh = true)
                if (result.file == null) {
                    notice(result.message)
                } else {
                    val synced = runCatching {
                        syncer.process(type, mediaId, video, filename, newTranslation = result.file)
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
            } finally { running.remove(mediaId) }
        }, "subtitle-retry").start()
    }

    private fun incomplete(failed: Int, total: Int) =
        "Translation incomplete ($failed of $total cues unfinished). Try again when an AI provider is available."
}
