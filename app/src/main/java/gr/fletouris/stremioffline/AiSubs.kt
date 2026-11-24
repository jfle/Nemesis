package gr.fletouris.stremioffline

import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Makes a Greek (or other wanted-language) subtitle on the tablet from an English one, using [AiTranslator].
 * Used when the Pi/addon has nothing for a download, and by "Generate AI subtitles" in the library.
 */
class AiSubs(private val cfg: Config, private val client: AddonClient, private val subs: Subtitles, val store: AiStore, val translator: AiTranslator,
             private val library: Library, private val notice: (String) -> Unit) {
    class Outcome(val file: String?, val message: String)

    private val running = ConcurrentHashMap.newKeySet<String>()

    /** Automatic use after a download: only in "fallback" mode and with something configured. */
    fun autoFallback(): Boolean = store.mode == "fallback" && store.hasAnyProvider()

    fun targetLang(): String = cfg.subtitleLangs.firstOrNull { it != "eng" && it in AiKinds.languages } ?: "ell"

    /** English subtitle texts offered by the subtitle addons for this title (best first), as parsed cues. */
    private fun englishSource(type: String, stremioId: String, filename: String?, hash: String?, size: Long): List<Cue>? {
        val urls = mutableListOf<String>()
        for (m in (cfg.subtitleAddons.toList() + "https://opensubtitles-v3.strem.io/manifest.json").distinct()) runCatching {
            for (s in client.subtitles(m, type, stremioId, filename, hash, size)) {
                val url = s.optString("url")
                if (url.startsWith("http") && U.normLang(s.optString("lang")) == "eng" && url !in urls) urls += url
            }
        }
        for (u in urls.take(6)) {
            val cues = subs.downloadText(u, "eng")?.let { SubText.parse(it) } ?: continue
            if (cues.size >= 30 && SubText.translationProgress(cues) == null) return cues
        }
        return null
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
            val src = englishSource(type, stremioId, filename ?: video?.name, hash, video?.length() ?: 0L) ?: return Outcome(null, "No English subtitle to translate was found")
            var last = -1
            val r = translator.translate(src, lang) { done, total -> val pct = done * 100 / total; if (pct != last) { last = pct; onProgress(pct) } }
            val name = "$baseName.${U.lang2(code)}.ai.srt"
            File(dir, name).writeText(SubText.toSrt(r.cues), Charsets.UTF_8)
            library.invalidate()
            val engines = r.used.entries.sortedByDescending { it.value }.joinToString(", ") { it.key }
            return Outcome(name, "AI subtitles made on this tablet (${src.size - r.failed}/${src.size} lines · $engines)")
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
