package gr.fletouris.stremioffline

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.FutureTask

/**
 * Translates release-matched subtitles for streaming or downloaded videos.
 */
class AiSubs(private val cfg: Config, private val subs: Subtitles, val store: AiStore, val translator: AiTranslator,
             private val library: Library, private val cache: File, private val notice: (String) -> Unit) {
    class Outcome(val file: String?, val message: String)

    private val running = ConcurrentHashMap.newKeySet<String>()
    private val online = ConcurrentHashMap<String, FutureTask<List<Cue>>>()

    /** Automatic use after a download: only in "fallback" mode and with something configured. */
    fun autoFallback(): Boolean = store.mode == "fallback" && store.hasAnyProvider()

    fun targetLang(): String = cfg.subtitleLangs.firstOrNull { it != "eng" && it in AiKinds.languages } ?: "ell"

    fun translateOnline(cues: List<Cue>, code: String): List<Cue> {
        val language = AiKinds.languages[code] ?: throw IllegalArgumentException("This subtitle language is unavailable.")
        val key = OnlinePlayback.sourceKey("$code:\n${SubText.toSrt(cues)}")
        val file = File(cache, "$key.srt")
        val expiry = System.currentTimeMillis() - 30L * 86_400_000
        var mine = false
        val task = online.computeIfAbsent(key) {
            mine = true
            FutureTask {
                file.takeIf { it.isFile && it.lastModified() >= expiry }?.let {
                    runCatching { SubText.parse(it.readText()) }.getOrNull()?.takeIf { it.size == cues.size }
                } ?: translator.translate(cues, language).let { translated ->
                    if (translated.failed == 0) runCatching {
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
            if (!store.hasAnyProvider()) return Outcome(null, "No AI provider is set up (Settings → AI subtitles)")
            val code = targetLang()
            val lang = AiKinds.languages[code] ?: "Greek"
            val video = library.find(stremioId)?.video
            val hash = video?.let { v -> runCatching { OsHash.of(v) }.getOrNull() }
            val matches = subs.matches(type, stremioId, filename ?: video?.name, hash, video?.length() ?: 0L)
            val src = subs.translationSources(matches, code).take(6).firstNotNullOfOrNull { subs.usableCues(it, 30) }
                ?: return Outcome(null, "No subtitle to translate was found.")
            var last = -1
            val r = translator.translate(src, lang) { done, total -> val pct = done * 100 / total; if (pct != last) { last = pct; onProgress(pct) } }
            val name = "$baseName.${U.lang2(code)}.ai.srt"
            File(dir, name).writeText(SubText.toSrt(r.cues), Charsets.UTF_8)
            library.invalidate()
            val engines = r.used.entries.sortedByDescending { it.value }.joinToString(", ") { it.key }
            return Outcome(name, "AI subtitles created (${src.size - r.failed}/${src.size} lines · $engines)")
        } catch (e: Exception) {
            return Outcome(null, "AI subtitles failed: ${e.message}")
        } finally { running.remove(stremioId) }
    }

    /** Library action: translate in the background and tell the user when it is done. */
    fun generateFor(stremioId: String) {
        val local = library.find(stremioId) ?: throw IllegalArgumentException("Not in the library")
        if (!store.hasAnyProvider()) throw IllegalArgumentException("No AI provider is set up (Settings → AI subtitles)")
        if (stremioId in running) throw IllegalArgumentException("Already translating this title")
        val id = U.parseId(stremioId)
        Thread {
            val o = generate(if (id.isEpisode) "series" else "movie", stremioId, local.video.parentFile!!, local.video.nameWithoutExtension, null)
            notice(o.message)
        }.start()
    }
}
