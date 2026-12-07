package gr.fletouris.stremioffline

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLDecoder
import java.text.Normalizer

object U {
    val VIDEO_EXT = setOf("mkv", "mp4", "m4v", "webm", "avi", "mov", "ts")
    val SUB_EXT = setOf("srt", "vtt")
    val RES = listOf("auto", "2160p", "1080p", "720p", "480p")

    fun ext(name: String): String = name.substringAfterLast('.', "").lowercase()
    fun isVideo(name: String) = ext(name) in VIDEO_EXT && !name.endsWith(".part")
    fun isSub(name: String) = ext(name) in SUB_EXT

    // Android internal storage (FUSE) and exFAT SD cards reject these; names are limited to 255 bytes.
    fun sanitize(name: String?, maxBytes: Int = 120): String {
        var s = Normalizer.normalize(name ?: "", Normalizer.Form.NFC)
                        .replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1f\\x7f]"), " ")
            .replace(Regex("\\s+"), " ").trim()
        s = truncateBytes(s, maxBytes).trimEnd('.', ' ').trim()
        return s.ifEmpty { "Untitled" }
    }

    fun truncateBytes(s: String, max: Int): String {
        if (s.toByteArray(Charsets.UTF_8).size <= max) return s
        val sb = StringBuilder()
        var bytes = 0
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            val chunk = String(Character.toChars(cp))
            val b = chunk.toByteArray(Charsets.UTF_8).size
            if (bytes + b > max) break
            sb.append(chunk); bytes += b; i += Character.charCount(cp)
        }
        return sb.toString()
    }

    fun isInside(root: File, f: File): Boolean {
        val r = root.canonicalPath
        val p = f.canonicalPath
        return p == r || p.startsWith(r + File.separator)
    }

    data class Id(val imdbId: String, val season: Int?, val episode: Int?) {
        val isEpisode get() = season != null && episode != null
        val clean get() = if (isEpisode) "$imdbId:$season:$episode" else imdbId
    }

    fun parseId(id: String): Id {
        val p = id.removePrefix("soff:").split(":")
        return Id(p[0], p.getOrNull(1)?.toIntOrNull(), p.getOrNull(2)?.toIntOrNull())
    }

    fun pad2(n: Int) = n.toString().padStart(2, '0')
    fun epCode(s: Int, e: Int) = "S${pad2(s)}E${pad2(e)}"

    fun yearOf(meta: JSONObject?): String {
        if (meta == null) return ""
        meta.optString("year").takeIf { it.isNotEmpty() }?.let { return it.take(4) }
        val m = Regex("\\d{4}").find(meta.optString("releaseInfo", meta.optString("released")))
        return m?.value ?: ""
    }

    // ---- languages (addons use ISO 639-2; Greek = "ell") ----
    private val ALIASES = mapOf(
        "ell" to listOf("el", "ell", "gre", "greek", "ελληνικά"),
        "eng" to listOf("en", "eng", "english"),
        "fra" to listOf("fr", "fra", "fre", "french"),
        "deu" to listOf("de", "deu", "ger", "german"),
        "spa" to listOf("es", "spa", "spanish"),
        "ita" to listOf("it", "ita", "italian"),
        "por" to listOf("pt", "por", "pob", "portuguese"),
        "rus" to listOf("ru", "rus", "russian"),
        "tur" to listOf("tr", "tur", "turkish"),
        "ron" to listOf("ro", "ron", "rum", "romanian"),
        "bul" to listOf("bg", "bul", "bulgarian"),
        "srp" to listOf("sr", "srp", "scc", "serbian"),
        "hrv" to listOf("hr", "hrv", "scr", "croatian"),
        "sqi" to listOf("sq", "sqi", "alb", "albanian"),
        "nld" to listOf("nl", "nld", "dut", "dutch"),
        "pol" to listOf("pl", "pol", "polish"),
        "ara" to listOf("ar", "ara", "arabic"),
    )
    private val TO_CODE = ALIASES.flatMap { (c, l) -> l.map { it to c } }.toMap()
    val LANG_NAMES = mapOf("ell" to "Greek", "eng" to "English", "fra" to "French", "deu" to "German", "spa" to "Spanish", "ita" to "Italian")

    fun normLang(l: String?): String {
        val k = (l ?: "").trim().lowercase()
        TO_CODE[k]?.let { return it }
        if (Regex("^[a-z]{3}$").matches(k)) return k
        // Some addons label a track with more than a bare code, e.g. "Greek (AI)" or
        // "Greek (original, unverified)" — fall back to a known language name inside it.
        return TO_CODE.entries.firstOrNull { (alias, _) -> alias.length >= 4 && k.contains(alias) }?.value ?: "und"
    }
    fun lang2(code: String) = ALIASES[code]?.first() ?: code

    // ---- streams ----
    fun isDownloadable(s: JSONObject): Boolean {
        val url = s.optString("url")
        if (!Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(url)) return false
        return !Regex("\\.(m3u8|mpd)(\\?|#|$)", RegexOption.IGNORE_CASE).containsMatchIn(url)
    }

    fun labelOf(s: JSONObject): String =
        listOf(s.optString("name"), s.optString("title"), s.optString("description"))
            .filter { it.isNotBlank() }.joinToString(" ").replace(Regex("\\s+"), " ").trim()

    fun qualityTokens(label: String): Set<String> {
        val t = label.lowercase()
        val p = mapOf(
            // aggregator-style badges too: 4K UHD / QHD / FHD / HD / SD / Low Quality
            "2160p" to "2160p|\\b4k\\b|\\buhd\\b", "1440p" to "1440p|\\bqhd\\b|\\b2k\\b", "1080p" to "1080p|\\bfhd\\b|full ?hd",
            "720p" to "720p|(?<![a-z])hd(?![a-z0-9])", "480p" to "480p|576p|\\bsd\\b|low quality|\\bcam\\b|\\bts\\b",
            "vc1" to "vc-?1", "dts" to "\\bdts", "truehd" to "truehd|atmos",
            "hdr" to "\\bhdr", "dv" to "\\bdv\\b|dolby ?vision", "hevc" to "x265|hevc|h\\.?265", "avc" to "x264|h\\.?264|\\bavc\\b",
            "av1" to "\\bav1\\b", "remux" to "remux", "web" to "web-?dl|webrip|\\bweb\\b", "bluray" to "blu-?ray|bdrip|brrip",
        )
        return p.filter { Regex(it.value).containsMatchIn(t) }.keys
    }

    fun parseSize(label: String): Long? {
        val m = Regex("(\\d+(?:[.,]\\d+)?)\\s*(GB|GiB|MB|MiB)\\b", RegexOption.IGNORE_CASE).find(label) ?: return null
        val n = m.groupValues[1].replace(',', '.').toDouble()
        return (if (m.groupValues[2].lowercase().startsWith("g")) n * 1024.0 * 1024 * 1024 else n * 1024.0 * 1024).toLong()
    }

    fun pickExt(filename: String?, disposition: String?, url: String, ctype: String?): String {
        fun tryName(n: String?): String? = n?.let { ext(it) }?.takeIf { it in VIDEO_EXT }
        var fromDisp: String? = null
        if (disposition != null) {
            val m = Regex("filename\\*=(?:UTF-8'')?([^;]+)", RegexOption.IGNORE_CASE).find(disposition)
                ?: Regex("filename=\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(disposition)
            if (m != null) fromDisp = tryName(runCatching { URLDecoder.decode(m.groupValues[1].trim(), "UTF-8") }.getOrDefault(m.groupValues[1]))
        }
        val fromUrl = runCatching { tryName(URLDecoder.decode(java.net.URI(url).path ?: "", "UTF-8")) }.getOrNull()
        val ct = (ctype ?: "").lowercase()
        val fromType = when {
            "matroska" in ct -> "mkv"; "mp4" in ct -> "mp4"; "webm" in ct -> "webm"
            "msvideo" in ct -> "avi"; "quicktime" in ct -> "mov"; "mp2t" in ct -> "ts"; else -> null
        }
        return tryName(filename) ?: fromDisp ?: fromUrl ?: fromType ?: "mp4"
    }

    fun redact(url: String): String = runCatching { java.net.URI(url).host ?: "addon" }.getOrDefault("addon")

    fun fmtBytes(n: Long): String {
        val u = listOf("B", "KB", "MB", "GB", "TB")
        var v = n.toDouble(); var i = 0
        while (v >= 1024 && i < u.size - 1) { v /= 1024; i++ }
        return if (v >= 100 || i == 0) "${v.toLong()} ${u[i]}" else String.format("%.1f %s", v, u[i])
    }

    // ---- json files ----
    fun readJson(f: File): JSONObject? = runCatching { JSONObject(f.readText()) }.getOrNull()

    // Names used in files saved before 5.1; read once, then saved under the new names.
    const val LEGACY_ACCOUNT_KEY = "stremioAuthKey"
    const val LEGACY_EMAIL_KEY = "stremioEmail"
    const val LEGACY_PROGRESS_KEY = "stremioProgressSync"
    private const val LEGACY_ID_KEY = "stremioId"

    /** A saved download job or stream choice from before 5.1: its title id moves to "mediaId". */
    fun migrateId(o: JSONObject): JSONObject {
        if (!o.has("mediaId") && o.has(LEGACY_ID_KEY)) o.put("mediaId", o.remove(LEGACY_ID_KEY))
        return o
    }
    fun readJsonArray(f: File): JSONArray? = runCatching { JSONArray(f.readText()) }.getOrNull()
    fun writeAtomic(f: File, text: String) {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }
}

fun JSONObject.str(k: String): String? = if (has(k) && !isNull(k)) optString(k).takeIf { it.isNotEmpty() } else null
