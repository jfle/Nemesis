package gr.fletouris.stremioffline

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * What a release name says about a video or a subtitle (source, group, service, edition, resolution), and how
 * well a subtitle release fits a stream release. Pure Kotlin (unit-tested); same rules as the Pi addon's
 * parseRelease/fingerprint in src/sync.js.
 *
 * Why the source matters (checked against OpenSubtitles in Nov 2026): for titles from ~2015 on, most Greek and
 * English subtitles are timed to WEB-DL releases at 23.976 fps, and Blu-ray encodes usually share that timing.
 * TV/DVR captures (ad breaks, recaps, logos) and PAL DVD rips (25 fps, 4% faster) often don't. For older films many
 * Greek subtitles were made for DVD rips, so the stream that matches an *available* subtitle wins over a blanket
 * "prefer WEB-DL".
 */
data class Release(
    val source: String?,      // web | bluray | remux | tv | dvd | cam
    val webKind: String?,     // webdl | webrip
    val group: String?,
    val services: Set<String>,
    val edition: String?,
    val resolution: String?,
) {
    companion object {
        private val SERVICES = listOf("amzn", "nf", "dsnp", "atvp", "hmax", "max", "hulu", "pcok", "pmtp", "stan", "crav", "red", "cc", "bcore", "sky", "now")
        private val EDITIONS = listOf(
            Regex("\\bextended\\b", RegexOption.IGNORE_CASE) to "extended",
            Regex("\\bdirector'?s?[ ._-]?cut\\b|\\bdc\\b", RegexOption.IGNORE_CASE) to "directors",
            Regex("\\bunrated\\b|\\buncut\\b", RegexOption.IGNORE_CASE) to "unrated",
            Regex("\\btheatrical\\b", RegexOption.IGNORE_CASE) to "theatrical",
            Regex("\\bimax\\b", RegexOption.IGNORE_CASE) to "imax",
        )

        /** Trackers and re-uploaders that tack their tag onto the real group ("-GalaxyRG[TGx]", "-galaxyrgtgx"). */
        private val TRACKER_TAGS = listOf("tgx", "rarbg", "eztvre", "eztvx", "eztv", "ettv", "ethd", "rartv", "ytsmx", "ytsag", "yts")

        /** Lower-case group without tracker tags, so "GalaxyRG", "galaxyrgtgx" and "GalaxyRG[TGx]" are the same group. */
        fun normGroup(g: String?): String? {
            var x = g?.lowercase()?.replace(Regex("\\[[^\\]]*\\]|[^a-z0-9]"), "")?.takeIf { it.length >= 2 } ?: return null
            for (t in TRACKER_TAGS) if (x.endsWith(t) && x.length - t.length >= 2) { x = x.dropLast(t.length); break }
            return x.takeIf { !Regex("^(dl|rip|hd|sd|cd\\d|web|eng|gr|ell|el|srt|sub)$").matches(it) }
        }

        /**
         * A subtitle listed by OpenSubtitles: its release and file names, plus the `releaseGroup` field it reports
         * (more reliable than reading the group out of a file name like "Show - 1x01 - Pilot").
         */
        fun parseSubtitle(release: String?, file: String?, group: String? = null): Release {
            val r = parse(listOf(release.orEmpty(), file.orEmpty()).filter(String::isNotBlank).joinToString(" "), groupFrom = file)
            return normGroup(group)?.let { r.copy(group = it) } ?: r
        }

        /**
         * [name] is everything known about the release (file name and the add-on's description); the group is read
         * from the end of [groupFrom] — the file name — when given, since a description rarely ends with it.
         */
        fun parse(name: String?, groupFrom: String? = null): Release {
            val raw = name.orEmpty()
            val n = raw.replace(Regex("\\.(srt|sub|ass|ssa|vtt|txt|mkv|mp4|avi|m4v|ts|webm)$", RegexOption.IGNORE_CASE), "").replace(Regex("[._]+"), " ")
            val l = n.lowercase()
            val source = when {
                Regex("\\b(?:bd)?remux\\b").containsMatchIn(l) -> "remux"
                Regex("\\b(?:blu-?ray|bdrip|brrip|bd25|bd50|bdmv|uhd-?bd)\\b").containsMatchIn(l) -> "bluray"
                Regex("\\bweb(?:[- ]?(?:dl|rip))?\\b").containsMatchIn(l) -> "web"
                Regex("\\b(?:hdtv|pdtv|dsr|tvrip|satrip|dvb|dvr)\\b").containsMatchIn(l) -> "tv"
                Regex("\\b(?:dvd-?rip|dvdr|dvd5|dvd9|dvdscr|ntsc|pal|dvd)\\b").containsMatchIn(l) -> "dvd"
                Regex("\\b(?:hd-?cam|cam-?rip|cam|telesync|hdts|ts|telecine|tc|r5|scr|screener|workprint)\\b").containsMatchIn(l) -> "cam"
                else -> null
            }
            val webKind = if (source == "web") (if (Regex("\\bweb ?rip\\b").containsMatchIn(l)) "webrip" else "webdl") else null
            val services = if (source == "web") SERVICES.filter { Regex("\\b$it\\b").containsMatchIn(l) }.toSet() else emptySet()
            val edition = EDITIONS.firstOrNull { it.first.containsMatchIn(n) }?.second
            val res = Regex("\\b(2160|1080|720|576|480)[pi]\\b").find(l)?.groupValues?.get(1)?.let { "${it}p" }
                ?: if (Regex("\\b4k\\b|\\buhd\\b").containsMatchIn(l)) "2160p" else null
            val group = groupOf(groupFrom?.takeIf(String::isNotBlank) ?: raw)
            return Release(source, webKind, group, services, edition, res)
        }

        /** "-GROUP" at the end of a release or file name; a dash with spaces around it ("Show - Pilot") is not a group. */
        private fun groupOf(name: String): String? {
            var clean = name.trim().replace(Regex("\\.(srt|sub|ass|ssa|vtt|txt|mkv|mp4|avi|m4v|ts|webm)$", RegexOption.IGNORE_CASE), "")
            repeat(2) { clean = clean.replace(Regex("[._ ](hi|sdh|cc|eng?|english|forced|el|ell|gr|gre|greek)$", RegexOption.IGNORE_CASE), "") }
            val g = Regex("(?<=[A-Za-z0-9\\])])-([A-Za-z0-9]{2,24})(?:\\s?\\[[^\\]]*\\])?\\s*$").find(clean)?.groupValues?.get(1)
            return normGroup(g)
        }
    }
}

object ReleaseMatch {
    /** Same release group, allowing for a tracker tag on one side ("galaxyrg" ↔ "galaxyrgtgx" after normalising). */
    fun sameGroup(a: String?, b: String?): Boolean =
        a != null && b != null && (a == b || (minOf(a.length, b.length) >= 4 && (a.startsWith(b) || b.startsWith(a))))

    /** How the source family lines up for timing: same master (WEB↔BluRay share timing far more often than not). */
    private fun family(s: String?) = when (s) { "remux", "bluray" -> "disc"; "web" -> "web"; else -> s }

    /**
     * Score of a subtitle release for a stream release. Above ~40 means "made for this release" (same group or
     * same source + service), 15–40 "same kind of source", below 0 "timed for something else".
     */
    fun score(stream: Release, sub: Release, subFps: Double? = null, hash: Boolean = false): Int {
        var s = 0
        if (hash) s += 100
        if (sameGroup(stream.group, sub.group)) s += 40
        if (stream.source != null && sub.source != null) {
            s += when {
                stream.source == sub.source -> 15
                family(stream.source) == "disc" && sub.source == "web" || stream.source == "web" && family(sub.source) == "disc" -> 5
                else -> -15
            }
        }
        if (stream.services.isNotEmpty() && sub.services.any { it in stream.services }) s += 10
        if (stream.edition != null || sub.edition != null) s += if (stream.edition == sub.edition) 20 else -40
        if (stream.resolution != null && stream.resolution == sub.resolution) s += 3
        if (sub.source == "cam" && stream.source != "cam") s -= 35
        // 25 fps subtitles are PAL DVD/TV timings; digital releases run at 23.976/24
        if (subFps != null && abs(subFps - 25.0) < 0.01 && stream.source in setOf("web", "bluray", "remux") && sub.source != stream.source) s -= 8
        return s
    }
}

/** What this device plays well. Filled from MediaCodecList/Display on Android, plain data for tests. */
data class DeviceCaps(
    val screenShort: Int,      // shorter side in pixels (1320 on a Galaxy Tab S10 Lite)
    val screenLong: Int,
    val hevcHw: Boolean,
    val av1Hw: Boolean,
    val vp9Hw: Boolean,
    val dolbyVision: Boolean,
    val hdrDisplay: Boolean,
    val dts: Boolean,
    val truehd: Boolean,
    val hdrFormats: Set<String> = emptySet(),
) {
    /** The resolution that fills this screen without wasting storage: 1080p up to ~1600 px, 4K above. */
    val bestRes: String get() = when { screenShort >= 1600 -> "2160p"; screenShort >= 1000 -> "1080p"; screenShort >= 700 -> "720p"; else -> "480p" }
    companion object { val TABLET = DeviceCaps(1320, 2112, true, false, true, false, false, false, false) }
}

/** Ranks downloadable streams for this device and for subtitle fit. Pure (unit-tested). */
object StreamRank {
    val LADDER = listOf("2160p", "1440p", "1080p", "720p", "480p")
    private val dolbyVisionLabel = Regex("""(?i)(?<![a-z0-9])(?:dolby[ ._-]*vision|dovi|dv|dvhe(?:[.0-9]+)?|dvh1(?:[.0-9]+)?)(?![a-z0-9])""")
    private val hdr10PlusLabel = Regex("""(?i)\bhdr10(?:\+|[ ._-]*plus)""")
    private val hdr10Label = Regex("""(?i)\bhdr(?:10)?\b|\bpq\b""")
    private val hlgLabel = Regex("""(?i)\bhlg\b""")

    fun automaticVideoSafe(label: String, filename: String?, caps: DeviceCaps): Boolean {
        val text = "$label ${filename.orEmpty()}"
        if (dolbyVisionLabel.containsMatchIn(text)) return false
        val requiredHdr = when {
            hdr10PlusLabel.containsMatchIn(text) -> "hdr10plus"
            hlgLabel.containsMatchIn(text) -> "hlg"
            hdr10Label.containsMatchIn(text) -> "hdr10"
            else -> null
        }
        return requiredHdr == null || requiredHdr in caps.hdrFormats
    }

    data class Input(
        val label: String, val filename: String?, val tokens: Set<String>, val res: String?, val size: Long?, val order: Int,
        /** best ReleaseMatch score of an available subtitle in the wanted language (null = none listed) */
        val wantedSubMatch: Int? = null,
        /** best ReleaseMatch score of an English subtitle (source for an AI translation) */
        val englishSubMatch: Int? = null,
        val isMovie: Boolean = true,
        /** downloads only: how much of the free space one file may take (null = streaming, no limit) */
        val budget: Long? = null,
    )
    data class Scored(val score: Double, val why: List<String>, val release: Release)

    /** Source quality for picture *and* subtitle availability: digital first, cinema recordings last. */
    fun sourceScore(r: Release): Pair<Double, String?> = when {
        r.source == "web" && r.webKind == "webdl" -> 30.0 to "WEB-DL"
        r.source == "bluray" -> 26.0 to "BluRay"
        r.source == "web" -> 20.0 to "WEBRip"
        r.source == "remux" -> 12.0 to "REMUX"
        r.source == "tv" -> -10.0 to "TV/DVR capture"
        r.source == "dvd" -> -18.0 to "DVD rip"
        r.source == "cam" -> -90.0 to "cinema recording"
        else -> 0.0 to null
    }

    fun score(i: Input, caps: DeviceCaps, quality: String, compatible: Boolean): Scored {
        val why = ArrayList<String>()
        val rel = Release.parse(listOfNotNull(i.filename, i.label).joinToString(" "), groupFrom = i.filename)
        val target = LADDER.indexOf(if (quality == "auto") autoRes(caps, i.isMovie, i.budget) else quality).let { if (it < 0) 2 else it }
        val r = i.res?.let { LADDER.indexOf(it) } ?: -1
        var s = when { r == -1 -> 40.0; r == target -> 100.0; r > target -> 70.0 - (r - target) * 12; else -> 62.0 - (target - r) * 15 }
        val (src, srcName) = sourceScore(rel); s += src; if (srcName != null) why += srcName
        val tok = i.tokens
        val dvOnly = "dv" in tok && "hdr" !in tok
        if (compatible) {
            if ("av1" in tok && !caps.av1Hw) { s -= 35; why += "AV1 (no hardware decoder)" }
            if ("hevc" in tok && !caps.hevcHw) { s -= 25; why += "HEVC (no hardware decoder)" }
            if (dvOnly && !caps.dolbyVision) { s -= 60; why += "Dolby Vision only (wrong colours here)" }
            else if (("hdr" in tok || "dv" in tok) && !caps.hdrDisplay) { s -= 12; why += "HDR on an SDR screen" }
            // "Atmos" alone is usually Dolby Digital+ Atmos (decoded almost everywhere); only a real TrueHD label counts
            val trueHd = Regex("true-?hd", RegexOption.IGNORE_CASE).containsMatchIn(i.label)
            if (("dts" in tok && !caps.dts) || (trueHd && !caps.truehd)) { s -= 15; why += "DTS/TrueHD audio (no decoder)" }
        }
        if ("vc1" in tok) s -= 40
        if ("remux" in tok) s -= 30
        // storage: a sensible size for the target resolution, never giant files on a tablet
        val gb = (i.size ?: 0L) / 1_073_741_824.0
        val cap = (if (i.isMovie) 1.0 else 0.35) * when (target) { 0 -> 25.0; 1 -> 14.0; 2 -> 9.0; 3 -> 4.0; else -> 2.0 }
        if (gb > cap) s -= min(25.0, (gb - cap) / cap * 20)
        if (gb in 0.01..(cap * 0.12)) s -= 10 // suspiciously small for the resolution
        if (i.budget != null && (i.size ?: 0L) > i.budget) { s -= 60; why += "too big for the free space" }
        // subtitles that fit this exact release
        i.wantedSubMatch?.let { m ->
            when {
                m >= 40 -> { s += 35; why += "subtitle made for this release" }
                m >= 15 -> { s += 18; why += "subtitle for the same source" }
                m >= 0 -> s += 6
                else -> s -= 4
            }
        }
        if (i.wantedSubMatch == null) i.englishSubMatch?.let { m -> if (m >= 40) { s += 12; why += "English subtitle for this release (AI)" } else if (m >= 15) s += 6 }
        return Scored(s - i.order * 0.3, why, rel)
    }

    /**
     * "Best for this device", for downloads also fitting the free space: a 4K film (~15–25 GB) only when it takes at
     * most about a third of it (a 4K episode ~10%); otherwise 1080p. Streaming (budget null) always gets the best.
     */
    fun autoRes(caps: DeviceCaps, isMovie: Boolean, budget: Long?): String {
        val best = caps.bestRes
        if (budget == null || best != "2160p") return best
        val typical4k = if (isMovie) 18L shl 30 else 6L shl 30
        return if (budget >= typical4k) best else "1080p"
    }

    /** Best match of [subs] (subtitle release, fps, hash flag) for a stream release. */
    fun bestMatch(stream: Release, subs: List<Triple<Release, Double?, Boolean>>): Int? =
        subs.maxOfOrNull { (release, fps, hash) -> ReleaseMatch.score(stream, release, fps, hash) }
}

