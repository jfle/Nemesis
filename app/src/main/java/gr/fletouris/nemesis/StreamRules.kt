package gr.fletouris.nemesis

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Stream rules (Settings › Stream rules): hard filters and preferences applied to every stream list, for online
 * playback and for downloads. All sources are debrid links, so torrent health (seeders, peers, age) is not used;
 * "instantly available" (cached) is the rule that matters instead.
 */
data class StreamRules(
    val cachedOnly: Boolean = false,
    val excludeCam: Boolean = true,
    val excludeTv: Boolean = false,
    val excludeDvd: Boolean = false,
    val excludeRemux: Boolean = false,
    val exclude3d: Boolean = true,
    val excludeDv: Boolean = false,
    val excludeHdr: Boolean = false,
    val excludeHevc: Boolean = false,
    val excludeAv1: Boolean = false,
    val minRes: String = "any",
    val maxRes: String = "any",
    val movieMinGb: Double = 0.0,
    val movieMaxGb: Double = 0.0,
    val episodeMinGb: Double = 0.0,
    val episodeMaxGb: Double = 0.0,
    val audioLanguages: List<String> = emptyList(),
    val audioStrict: Boolean = false,
    val preferSurround: Boolean = false,
    val preferredGroups: List<String> = emptyList(),
    val blockedGroups: List<String> = emptyList(),
    val requiredKeywords: List<String> = emptyList(),
    val excludedKeywords: List<String> = emptyList(),
    val emphasis: String = "balanced",
    val maxResults: Int = 20,
    val perResolution: Int = 0,
    val whenNoneMatch: String = "relax",
) {
    /** What is known about one stream when the rules are applied. */
    data class Facts(
        val label: String, val filename: String?, val tokens: Set<String>, val res: String?, val size: Long?,
        val release: Release, val audio: List<String>, val cached: Boolean, val isMovie: Boolean,
    ) {
        val text: String = listOfNotNull(label, filename).joinToString(" ").lowercase(Locale.ROOT)
    }

    /** The first rule a stream breaks, in words, or null when it passes. Unknown facts (size, resolution) pass. */
    fun blockedBy(f: Facts, allowedAudio: List<String>): String? = excludedBy(f) ?: limitedBy(f, allowedAudio)

    /**
     * Exclusions (Settings › Stream rules › Exclude, blocked groups and excluded words). These are always enforced,
     * whatever source the stream came from (an AIOStreams link included), and are never relaxed when nothing passes.
     */
    fun excludedBy(f: Facts): String? {
        if (cachedOnly && !f.cached) return "not instantly available"
        when (f.release.source) {
            "cam" -> if (excludeCam) return "cinema recording (CAM/TS)"
            "tv" -> if (excludeTv) return "TV capture"
            "dvd" -> if (excludeDvd) return "DVD rip"
        }
        if (excludeRemux && ("remux" in f.tokens || f.release.source == "remux")) return "REMUX"
        if (exclude3d && ("3d" in f.tokens || THREE_D.containsMatchIn(f.text))) return "3D"
        if (excludeDv && "dv" in f.tokens) return "Dolby Vision"
        if (excludeHdr && "hdr" in f.tokens) return "HDR"
        if (excludeHevc && "hevc" in f.tokens) return "HEVC (x265)"
        if (excludeAv1 && "av1" in f.tokens) return "AV1"
        val group = f.release.group
        if (group != null) blockedGroups.firstOrNull { Release.normGroup(it) == group || it.equals(group, ignoreCase = true) }?.let { return "blocked group $it" }
        excludedKeywords.firstOrNull { matches(it, f.text) }?.let { return "contains “$it”" }
        return null
    }

    /** Limits (resolution, size, required words, audio). When no stream passes them, [whenNoneMatch] decides. */
    fun limitedBy(f: Facts, allowedAudio: List<String>): String? {
        val ri = f.res?.let { StreamRank.LADDER.indexOf(it) } ?: -1    // 0 = 2160p … 4 = 480p
        if (ri >= 0) {
            ladderIndex(minRes)?.let { if (ri > it) return "below $minRes" }
            ladderIndex(maxRes)?.let { if (ri < it) return "above $maxRes" }
        }
        f.size?.let { bytes ->
            val gb = bytes / GB
            val (min, max) = if (f.isMovie) movieMinGb to movieMaxGb else episodeMinGb to episodeMaxGb
            if (min > 0 && gb < min) return "smaller than ${gbText(min)} GB"
            if (max > 0 && gb > max) return "larger than ${gbText(max)} GB"
        }
        if (requiredKeywords.isNotEmpty() && requiredKeywords.none { matches(it, f.text) }) return "no required keyword"
        if (audioStrict && f.audio.isNotEmpty() && f.audio.none { it in allowedAudio }) return "audio not in your languages"
        return null
    }

    /** Ranking bonus from preferences, with the reasons shown next to the stream. */
    fun bonus(f: Facts, subtitleFit: Boolean): Pair<Double, List<String>> {
        var b = 0.0
        val why = ArrayList<String>()
        val group = f.release.group
        if (group != null) preferredGroups.firstOrNull { it.equals(group, ignoreCase = true) }?.let { b += 25; why += "preferred group $it" }
        if (preferSurround && ("dts" in f.tokens || "truehd" in f.tokens || SURROUND.containsMatchIn(f.text))) { b += 8; why += "surround sound" }
        val gb = (f.size ?: 0L) / GB
        when (emphasis) {
            "quality" -> {
                val ri = f.res?.let { StreamRank.LADDER.indexOf(it) }?.takeIf { it >= 0 } ?: 3
                b += (4 - ri) * 6 + minOf(gb, 40.0) * 0.6
            }
            "fast" -> { b -= minOf(gb, 40.0) * 1.5; if (f.cached) b += 15 }
            "subtitles" -> if (subtitleFit) b += 20
        }
        return b to why
    }

    fun toJson(): JSONObject = JSONObject()
        .put("cachedOnly", cachedOnly).put("excludeCam", excludeCam).put("excludeTv", excludeTv).put("excludeDvd", excludeDvd)
        .put("excludeRemux", excludeRemux).put("exclude3d", exclude3d).put("excludeDv", excludeDv).put("excludeHdr", excludeHdr)
        .put("excludeHevc", excludeHevc).put("excludeAv1", excludeAv1).put("minRes", minRes).put("maxRes", maxRes)
        .put("movieMinGb", movieMinGb).put("movieMaxGb", movieMaxGb).put("episodeMinGb", episodeMinGb).put("episodeMaxGb", episodeMaxGb)
        .put("audioLanguages", JSONArray(audioLanguages)).put("audioStrict", audioStrict).put("preferSurround", preferSurround)
        .put("preferredGroups", JSONArray(preferredGroups)).put("blockedGroups", JSONArray(blockedGroups))
        .put("requiredKeywords", JSONArray(requiredKeywords)).put("excludedKeywords", JSONArray(excludedKeywords))
        .put("emphasis", emphasis).put("maxResults", maxResults).put("perResolution", perResolution).put("whenNoneMatch", whenNoneMatch)

    companion object {
        private const val GB = 1024.0 * 1024 * 1024
        private val THREE_D = Regex("""(?<![a-z0-9])(3d|h-?sbs|h-?ou|half-?sbs|half-?ou)(?![a-z0-9])""")
        private val SURROUND = Regex("""(?<![0-9])(5\.1|7\.1|ddp?5|eac3|atmos)(?![0-9])""")
        val RESOLUTIONS = listOf("any") + StreamRank.LADDER
        val EMPHASES = listOf("balanced", "quality", "fast", "subtitles")
        val MAX_RESULTS = listOf(10, 20, 40)
        val PER_RESOLUTION = listOf(0, 2, 3, 5, 10)

        private fun ladderIndex(r: String) = StreamRank.LADDER.indexOf(r).takeIf { it >= 0 }
        private fun gbText(v: Double) = if (v % 1.0 == 0.0) v.toInt().toString() else "%.1f".format(Locale.ROOT, v)

        /** Plain words match whole words; /…/ is a regular expression. */
        fun matches(rule: String, text: String): Boolean {
            val r = rule.trim()
            if (r.isEmpty()) return false
            if (r.length > 2 && r.startsWith("/") && r.endsWith("/"))
                return runCatching { Regex(r.substring(1, r.length - 1), RegexOption.IGNORE_CASE).containsMatchIn(text) }.getOrDefault(false)
            return Regex("(?<![a-z0-9])" + Regex.escape(r.lowercase(Locale.ROOT)) + "(?![a-z0-9])").containsMatchIn(text)
        }

        private fun strings(a: JSONArray?, max: Int = 50, len: Int = 60): List<String> =
            (0 until (a?.length() ?: 0)).mapNotNull { a?.optString(it)?.trim()?.take(len)?.takeIf(String::isNotEmpty) }
                .distinctBy { it.lowercase(Locale.ROOT) }.take(max)

        private fun gb(j: JSONObject, k: String) = j.optDouble(k, 0.0).takeIf { it.isFinite() }?.coerceIn(0.0, 500.0) ?: 0.0

        fun from(j: JSONObject?): StreamRules {
            if (j == null) return StreamRules()
            val d = StreamRules()
            return StreamRules(
                cachedOnly = j.optBoolean("cachedOnly", d.cachedOnly), excludeCam = j.optBoolean("excludeCam", d.excludeCam),
                excludeTv = j.optBoolean("excludeTv", d.excludeTv), excludeDvd = j.optBoolean("excludeDvd", d.excludeDvd),
                excludeRemux = j.optBoolean("excludeRemux", d.excludeRemux), exclude3d = j.optBoolean("exclude3d", d.exclude3d),
                excludeDv = j.optBoolean("excludeDv", d.excludeDv), excludeHdr = j.optBoolean("excludeHdr", d.excludeHdr),
                excludeHevc = j.optBoolean("excludeHevc", d.excludeHevc), excludeAv1 = j.optBoolean("excludeAv1", d.excludeAv1),
                minRes = j.optString("minRes").takeIf { it in RESOLUTIONS } ?: "any",
                maxRes = j.optString("maxRes").takeIf { it in RESOLUTIONS } ?: "any",
                movieMinGb = gb(j, "movieMinGb"), movieMaxGb = gb(j, "movieMaxGb"),
                episodeMinGb = gb(j, "episodeMinGb"), episodeMaxGb = gb(j, "episodeMaxGb"),
                audioLanguages = strings(j.optJSONArray("audioLanguages"), 8, 12).map(AudioLanguages::code).filter { it != "und" }.distinct(),
                audioStrict = j.optBoolean("audioStrict", d.audioStrict), preferSurround = j.optBoolean("preferSurround", d.preferSurround),
                preferredGroups = strings(j.optJSONArray("preferredGroups")), blockedGroups = strings(j.optJSONArray("blockedGroups")),
                requiredKeywords = strings(j.optJSONArray("requiredKeywords")), excludedKeywords = strings(j.optJSONArray("excludedKeywords")),
                emphasis = j.optString("emphasis").takeIf { it in EMPHASES } ?: "balanced",
                maxResults = j.optInt("maxResults", 20).takeIf { it in MAX_RESULTS } ?: 20,
                perResolution = j.optInt("perResolution", 0).takeIf { it in PER_RESOLUTION } ?: 0,
                whenNoneMatch = j.optString("whenNoneMatch").takeIf { it in setOf("relax", "hide") } ?: "relax",
            )
        }

        /** Choices for the Stream rules screen: languages and countries with their English names, and defaults. */
        fun options(): JSONObject {
            val countries = Locale.getISOCountries().map { it to Locale.Builder().setRegion(it).build().getDisplayCountry(Locale.ENGLISH) }
                .sortedBy { it.second }
            val languages = Locale.getISOLanguages().mapNotNull { l ->
                val loc = Locale.forLanguageTag(l)
                val code = runCatching { loc.isO3Language }.getOrNull()?.takeIf { it.length == 3 } ?: return@mapNotNull null
                AudioLanguages.code(code) to loc.getDisplayLanguage(Locale.ENGLISH)
            }.distinctBy { it.first }.sortedBy { it.second }
            return JSONObject()
                .put("countries", JSONArray(countries.map { JSONObject().put("code", it.first).put("name", it.second) }))
                .put("languages", JSONArray(languages.map { JSONObject().put("code", it.first).put("name", it.second) }))
                .put("audioOptions", JSONObject(AudioLanguages.options))
                .put("streamDefaults", StreamRules().toJson())
                .put("contentDefaults", ContentRules().toJson())
        }
    }
}

/** Catalogue content rules (Discover and recommendations): which titles are left out. Adult titles are always left out. */
data class ContentRules(
    val countries: Set<String> = ContentFilter.DEFAULT_COUNTRIES,
    val languages: Set<String> = ContentFilter.DEFAULT_LANGUAGES,
    val hideAnime: Boolean = true,
) {
    fun toJson(): JSONObject = JSONObject().put("countries", JSONArray(countries.sorted()))
        .put("languages", JSONArray(languages.sorted())).put("hideAnime", hideAnime)

    companion object {
        private val iso = Locale.getISOCountries().toSet()
        fun from(j: JSONObject?): ContentRules {
            if (j == null) return ContentRules()
            fun list(k: String) = j.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it).trim() } }
            return ContentRules(
                countries = list("countries")?.map { it.uppercase(Locale.ROOT) }?.filter { it in iso }?.toSet() ?: ContentFilter.DEFAULT_COUNTRIES,
                languages = list("languages")?.map { AudioLanguages.code(it) }?.filter { it.length == 3 && it != "und" }?.toSet() ?: ContentFilter.DEFAULT_LANGUAGES,
                hideAnime = j.optBoolean("hideAnime", true),
            )
        }
    }
}
