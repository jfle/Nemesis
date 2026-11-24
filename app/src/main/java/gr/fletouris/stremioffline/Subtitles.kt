package gr.fletouris.stremioffline

import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.io.ByteArrayOutputStream
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

/**
 * Fetches subtitles (Greek by default) from the subtitle addons and stores them as UTF-8
 * side-car files next to the video ("<video>.el.srt"). Windows-1253 / ISO-8859-7 are converted.
 */
class Subtitles(private val cfg: Config, private val client: AddonClient) {
    data class Result(val saved: MutableList<String> = mutableListOf(), val existing: MutableList<String> = mutableListOf(),
                      var placeholders: Int = 0, var found: Int = 0, val errors: MutableList<String> = mutableListOf(),
                      /** English subtitle URLs (in addon order) – used only as a timing reference, never saved. */
                      val refs: MutableList<String> = mutableListOf(),
                      /** best progress seen of an unfinished AI translation that was skipped */
                      var translating: Int = 0)

    /** [rank]: 0 = your Pi addon (real subtitle already retimed to this release, or AI), 1 = OpenSubtitles as-is, 2 = other, 3 = from the stream */
    data class OnlineTrack(val url: String, val lang: String, val source: String, val rank: Int = 2)
    data class OnlineResult(val tracks: List<OnlineTrack>, val failed: Int)

    fun onlineTracks(stream: JSONObject): OnlineResult {
        val type = stream.getString("type")
        val id = stream.getString("stremioId")
        val providers = orderedAddons()
        val preferred = cfg.subtitleLangs.toList()
        val imported = cfg.importedAddons
        val names = (0 until imported.length()).mapNotNull { imported.optJSONObject(it) }
            .associate { it.optString("url") to it.optString("name") }
        fun track(item: JSONObject, source: String, rank: Int): OnlineTrack? {
            val url = item.str("url") ?: return null
            if (!url.startsWith("https://", true) && !url.startsWith("http://", true)) return null
            // "Greek (AI)" / "Greek (original, unverified)" from the Pi addon → still Greek
            val lang = (item.str("lang") ?: item.str("language")).orEmpty().substringBefore(" (")
            return OnlineTrack(url, AudioLanguages.code(lang), source, rank)
        }
        val linked = stream.optJSONArray("subtitles")
        val attached = (0 until (linked?.length() ?: 0)).mapNotNull {
            linked?.optJSONObject(it)?.let { sub -> track(sub, stream.optString("sourceName", "Stream"), 3) }
        }
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        try {
            val requests = providers.map { url ->
                java.util.concurrent.Callable {
                    val name = names[url]?.takeIf { it.isNotBlank() } ?: U.redact(url)
                    val rank = when { isAiAddon(url) -> 0; isOpenSubtitles(url) -> 1; else -> 2 }
                    client.subtitles(url, type, id, stream.str("filename"), stream.str("videoHash"),
                        stream.optLong("videoSize"), timeoutMs = 12_000).mapNotNull { track(it, name, rank) }
                }
            }
            val results = pool.invokeAll(requests, 22, TimeUnit.SECONDS).map { runCatching { it.get() }.getOrNull() }
            val tracks = (attached + results.filterNotNull().flatten()).distinctBy { it.url to it.lang }
                // a streamed video can't be synced against its audio on the tablet, so the Pi's retimed copy of the
                // real subtitle comes first; plain OpenSubtitles only when the Pi didn't answer (3.0.1)
                .sortedWith(compareBy({ preferred.indexOf(it.lang).let { index -> if (index < 0) Int.MAX_VALUE else index } }, { it.rank }))
                .take(100)
            return OnlineResult(tracks, results.count { it == null })
        } finally {
            pool.shutdownNow()
        }
    }

    fun saveOnlineTrack(track: OnlineTrack, dir: File): File {
        val (text, format) = decode(download(track.url, 35_000), track.lang)
        require(format != null) { "The add-on did not return a playable subtitle." }
        val parsed = SubText.parse(text)
        require(parsed.isNotEmpty()) { "The add-on did not return a playable subtitle." }
        val translation = SubText.translationProgress(parsed)
        require(translation == null || translation >= 100) { "This subtitle is still translating. Try it again later." }
        check(dir.isDirectory || dir.mkdirs()) { "Couldn't open the subtitle cache." }
        val target = File.createTempFile("online-${track.lang}-", ".$format", dir)
        try {
            target.writeText(text, Charsets.UTF_8)
            return target
        } catch (error: Exception) {
            target.delete()
            throw error
        }
    }

    private fun readBounded(input: InputStream): ByteArray {
        val buffer = ByteArray(8192)
        val result = ByteArrayOutputStream()
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return result.toByteArray()
            require(result.size() + read <= 10 * 1024 * 1024) { "Subtitle is too large." }
            result.write(buffer, 0, read)
        }
    }

    private fun utf8Strict(b: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(b)).toString()
    } catch (_: CharacterCodingException) { null }

    private fun legacy(b: ByteArray, lang: String): String {
        if (lang == "ell") {
            // 'Ά' is 0xA2 in Windows-1253 but 0xB6 in ISO-8859-7 (where 0xB6 would be '¶').
            var a2 = 0; var b6 = 0
            for (x in b) { if (x == 0xA2.toByte()) a2++ else if (x == 0xB6.toByte()) b6++ }
            return String(b, Charset.forName(if (b6 > a2) "ISO-8859-7" else "windows-1253"))
        }
        val cs = when (lang) { "rus", "bul", "srp" -> "windows-1251"; "pol", "hrv", "ron", "sqi" -> "windows-1250"; else -> "windows-1252" }
        return String(b, Charset.forName(cs))
    }

    /** Returns text + format ("srt" / "vtt") or null format if not a subtitle. */
    fun decode(input: ByteArray, lang: String): Pair<String, String?> {
        var b = input
        if (b.size > 2 && b[0] == 0x1f.toByte() && b[1] == 0x8b.toByte()) b = GZIPInputStream(ByteArrayInputStream(b)).use(::readBounded)
        if (b.size > 2 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()) return "" to null
        var text = when {
            b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte() -> String(b, 3, b.size - 3, Charsets.UTF_8)
            b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16LE)
            b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16BE)
            else -> utf8Strict(b) ?: legacy(b, lang)
        }
        text = text.removePrefix("﻿").replace("\r\n", "\n").replace('\r', '\n').trimStart()
        val fmt = when {
            text.startsWith("WEBVTT") -> "vtt"
            Regex("\\d{1,2}:\\d{2}:\\d{2}[,.]\\d{1,3}\\s*-->\\s*\\d{1,2}:\\d{2}:\\d{2}").containsMatchIn(text) -> "srt"
            else -> null
        }
        return text to fmt
    }

    private fun cues(t: String) = Regex("-->").findAll(t).count()
    private fun hash(t: String): String = MessageDigest.getInstance("SHA-1").digest(t.replace(Regex("\\s+"), " ").trim().toByteArray())
        .joinToString("") { "%02x".format(it) }

    private fun download(url: String, timeoutMs: Long = cfg.subtitleTimeoutMs): ByteArray {
        val c = client.http.newBuilder().callTimeout(timeoutMs, TimeUnit.MILLISECONDS).build()
        c.newCall(Request.Builder().url(url).header("User-Agent", client.ua).build()).execute().use { r ->
            if (!r.isSuccessful) throw HttpException(r.code, "HTTP ${r.code}")
            return r.body!!.byteStream().use(::readBounded)
        }
    }

    /** Downloads + decodes one subtitle; null if it isn't a usable subtitle. */
    fun downloadText(url: String, lang: String): String? = runCatching { decode(download(url), lang).let { (t, f) -> if (f == null) null else t } }.getOrNull()

    /** Real subtitles first: OpenSubtitles v3, then other real-subtitle addons, then AI addons (3.0). */
    fun orderedAddons(): List<String> {
        val all = (cfg.subtitleAddons.toList() + OPENSUBTITLES).distinct()
        fun rank(u: String) = when { isOpenSubtitles(u) -> 0; isAiAddon(u) -> 2; else -> 1 }
        return all.withIndex().sortedWith(compareBy({ rank(it.value) }, { it.index })).map { it.value }
    }
    fun isAiAddon(url: String): Boolean {
        val name = (0 until cfg.importedAddons.length()).mapNotNull { cfg.importedAddons.optJSONObject(it) }.firstOrNull { it.optString("url") == url }?.optString("name").orEmpty()
        return Regex("\\bai\\b|fletouris|translat|μετάφρ", RegexOption.IGNORE_CASE).containsMatchIn("$name $url")
    }

    /**
     * The OpenSubtitles v3 list for a title (release names, fps, hash flags), cached for 30 minutes — used to rank
     * streams by whether a subtitle fits them *before* downloading.
     */
    fun catalog(type: String, stremioId: String): List<JSONObject> = client.cached("os-catalog:$type:$stremioId", 1_800_000) {
        org.json.JSONArray(runCatching { client.subtitles(OPENSUBTITLES, type, stremioId, null, null, 0, timeoutMs = 12_000) }.getOrDefault(emptyList()))
    }.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }

    fun fetchFor(type: String, stremioId: String, dir: File, baseName: String, filename: String?,
                 videoHash: String? = null, videoSize: Long = 0, extraSlots: Int = 0, acceptPartial: Boolean = false): Result {
        val res = Result()
        val wanted = cfg.subtitleLangs.toList()
        data class Cand(val url: String, val lang: String, val addon: Int, val score: Int, val meta: JSONObject, val pi: Boolean = false)
        val cands = mutableListOf<Cand>()
        val video = Release.parse(filename)
        for ((ai, m) in orderedAddons().withIndex()) {
            try {
                for (s in client.subtitles(m, type, stremioId, filename, videoHash, videoSize)) {
                    val lang = U.normLang(s.optString("lang"))
                    val url = s.optString("url")
                    val name = listOf(s.optString("movieReleaseName"), s.optString("subtitleFileName")).filter { it.isNotBlank() }.joinToString(" ")
                    val fps = s.optInt("fpsMilli", 0).takeIf { it > 0 }?.let { it / 1000.0 }
                    val hash = s.optString("m") == "h"
                    val score = ReleaseMatch.score(video, Release.parse(name), fps, hash)
                    val meta = JSONObject().put("release", name.ifEmpty { JSONObject.NULL }).put("fps", fps ?: JSONObject.NULL).put("hash", hash).put("score", score).put("addon", U.redact(m))
                    if (url.isNotEmpty() && lang in wanted) cands += Cand(url, lang, ai, score, meta, isAiAddon(m))
                    if (url.isNotEmpty() && lang == "eng" && url !in res.refs) res.refs += url
                }
            } catch (e: Exception) { res.errors += "${U.redact(m)}: ${e.message}" }
        }
        // OpenSubtitles first; within an addon the subtitle made for this release first; cinema-recording timings last
        cands.sortWith(compareBy<Cand>({ if (it.score <= -30) 1 else 0 }, { it.addon }, { -it.score }))
        res.found = cands.size
        val metaOut = SubMeta.read(dir, baseName)

        val hashes = HashSet<String>()
        val count = HashMap<String, Int>()
        dir.list()?.filter { U.isSub(it) && it.startsWith("$baseName.") }?.forEach { f ->
            val lang = U.normLang(f.substring(baseName.length + 1).substringBefore('.'))
            count[lang] = (count[lang] ?: 0) + 1
            if (lang in wanted) res.existing += f
            runCatching { hashes += hash(File(dir, f).readText()) }
        }
        for (lang in wanted) {
            var have = count[lang] ?: 0
            var piSaved = false
            for (c in cands.filter { it.lang == lang }) {
                // OpenSubtitles fills the slots first, but the Pi's (retimed / AI) version always gets one more
                if (have >= cfg.maxSubsPerLang + extraSlots && (!c.pi || piSaved)) continue
                try {
                    val (text, fmt) = decode(download(c.url), lang)
                    if (fmt == null) continue
                    if (cues(text) < 5) { res.placeholders++; continue } // AI addon still translating
                    val prog = SubText.translationProgress(SubText.parse(text))
                    if (prog != null && prog < 100 && !acceptPartial) { res.placeholders++; res.translating = maxOf(res.translating, prog); continue }
                    val h = hash(text)
                    if (!hashes.add(h)) continue
                    val code = U.lang2(lang)
                    var name = "$baseName.$code.$fmt"
                    var i = 2
                    while (File(dir, name).exists()) name = "$baseName.$code.${i++}.$fmt"
                    File(dir, name).writeText(text, Charsets.UTF_8)
                    metaOut.put(name, c.meta)
                    if (c.pi) piSaved = true
                    have++
                    res.saved += name
                } catch (e: Exception) { res.errors += "${U.redact(c.url)}: ${e.message}" }
            }
        }
        if (res.saved.isNotEmpty()) SubMeta.write(dir, baseName, metaOut)
        return res
    }

    companion object {
        const val OPENSUBTITLES = "https://opensubtitles-v3.strem.io/manifest.json"
        fun isOpenSubtitles(url: String) = url.contains("opensubtitles-v3.strem.io", ignoreCase = true)
    }
}

/** "<base>.subsmeta.json": where each saved subtitle came from (release name, fps, hash match, fit score). */
object SubMeta {
    private fun file(dir: File, base: String) = File(dir, "$base.subsmeta.json")
    fun read(dir: File, base: String): JSONObject = U.readJson(file(dir, base)) ?: JSONObject()
    @Synchronized fun write(dir: File, base: String, j: JSONObject) { runCatching { U.writeAtomic(file(dir, base), j.toString()) } }
}
