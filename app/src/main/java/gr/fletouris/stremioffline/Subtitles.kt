package gr.fletouris.stremioffline

import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.File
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
        if (b.size > 2 && b[0] == 0x1f.toByte() && b[1] == 0x8b.toByte()) b = GZIPInputStream(ByteArrayInputStream(b)).readBytes()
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

    private fun download(url: String): ByteArray {
        val c = client.http.newBuilder().callTimeout(cfg.subtitleTimeoutMs, TimeUnit.MILLISECONDS).build()
        c.newCall(Request.Builder().url(url).header("User-Agent", client.ua).build()).execute().use { r ->
            if (!r.isSuccessful) throw HttpException(r.code, "HTTP ${r.code}")
            val b = r.body!!.bytes()
            if (b.size > 10 * 1024 * 1024) throw IllegalStateException("subtitle too large")
            return b
        }
    }

    /** Downloads + decodes one subtitle; null if it isn't a usable subtitle. */
    fun downloadText(url: String, lang: String): String? = runCatching { decode(download(url), lang).let { (t, f) -> if (f == null) null else t } }.getOrNull()

    fun fetchFor(type: String, stremioId: String, dir: File, baseName: String, filename: String?,
                 videoHash: String? = null, videoSize: Long = 0, extraSlots: Int = 0, acceptPartial: Boolean = false): Result {
        val res = Result()
        val wanted = cfg.subtitleLangs.toList()
        data class Cand(val url: String, val lang: String)
        val cands = mutableListOf<Cand>()
        for (m in cfg.subtitleAddons.toList()) {
            try {
                for (s in client.subtitles(m, type, stremioId, filename, videoHash, videoSize)) {
                    val lang = U.normLang(s.optString("lang"))
                    val url = s.optString("url")
                    if (url.isNotEmpty() && lang in wanted) cands += Cand(url, lang)
                    if (url.isNotEmpty() && lang == "eng" && url !in res.refs) res.refs += url
                }
            } catch (e: Exception) { res.errors += "${U.redact(m)}: ${e.message}" }
        }
        res.found = cands.size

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
            for (c in cands.filter { it.lang == lang }) {
                if (have >= cfg.maxSubsPerLang + extraSlots) break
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
                    have++
                    res.saved += name
                } catch (e: Exception) { res.errors += "${U.redact(c.url)}: ${e.message}" }
            }
        }
        return res
    }
}
