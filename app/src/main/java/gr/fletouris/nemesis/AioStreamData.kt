package gr.fletouris.nemesis

import org.json.JSONObject
import java.util.Locale

/**
 * What an AIOStreams instance says about one stream in its `streamData` field: the parsed file (quality, encode,
 * visual tags, group, languages) and the debrid service's cached flag. AIOStreams only sends it to clients that ask
 * for it (see [AddonClient.STREAM_DATA_AGENT]); a plain Stremio-style list without it is read from its labels as before.
 *
 * Stream rules use these facts so an AIOStreams link cannot slip a CAM, 3D or not-yet-cached file past them just
 * because its display format hides the release name.
 */
internal data class AioStreamData(
    val skip: Boolean,
    val cached: Boolean?,
    val source: String?,
    val tokens: Set<String>,
    val resolution: String?,
    val group: String?,
    val languages: List<String>,
    val size: Long?,
    val filename: String?,
) {
    companion object {
        /** AIOStreams entries that are not videos: its statistics and error rows. */
        private val NOT_VIDEOS = setOf("statistic", "error")

        fun of(stream: JSONObject): AioStreamData? {
            val d = stream.optJSONObject("streamData") ?: return null
            val type = d.optString("type").lowercase(Locale.ROOT)
            if (type in NOT_VIDEOS) return AioStreamData(true, null, null, emptySet(), null, null, emptyList(), null, null)
            val service = d.optJSONObject("service")
            val cached = when {
                service != null && service.has("cached") -> service.optBoolean("cached")
                type == "p2p" -> false
                // Usenet, HTTP and library results are playable at once; debrid results without a service flag are unknown.
                type in setOf("http", "live", "usenet", "library", "youtube") -> true
                else -> null
            }
            val parsed = d.optJSONObject("parsedFile")
            val quality = parsed?.optString("quality").orEmpty().lowercase(Locale.ROOT)
            val source = when {
                quality.isEmpty() -> null
                "remux" in quality -> "remux"
                quality in setOf("cam", "ts", "tc", "scr", "hdcam", "telesync", "telecine", "screener") -> "cam"
                "hdtv" in quality || "pdtv" in quality || "tvrip" in quality -> "tv"
                "dvd" in quality -> "dvd"
                "blu" in quality || "bdrip" in quality -> "bluray"
                "web" in quality -> "web"
                else -> null
            }
            val tokens = HashSet<String>()
            val visual = parsed?.optJSONArray("visualTags")
            for (i in 0 until (visual?.length() ?: 0)) {
                when (visual!!.optString(i).uppercase(Locale.ROOT)) {
                    "3D", "H-SBS", "H-OU", "SBS", "OU" -> tokens += "3d"
                    "DV" -> tokens += "dv"
                    "HDR", "HDR10", "HDR10+", "HLG" -> tokens += "hdr"
                }
            }
            when (parsed?.optString("encode").orEmpty().uppercase(Locale.ROOT)) {
                "HEVC", "H265", "X265" -> tokens += "hevc"
                "AV1" -> tokens += "av1"
                "AVC", "H264", "X264" -> tokens += "avc"
            }
            if (source == "remux") tokens += "remux"
            val resolution = parsed?.optString("resolution")?.lowercase(Locale.ROOT)?.let { r ->
                when (r) { "4k", "2160p" -> "2160p"; "1440p" -> "1440p"; "1080p" -> "1080p"; "720p" -> "720p"; "576p", "480p", "360p", "240p", "144p" -> "480p"; else -> null }
            }
            val langs = parsed?.optJSONArray("languages")
            val languages = (0 until (langs?.length() ?: 0)).map { AudioLanguages.code(langs!!.optString(it)) }.filter { it != "und" }.distinct()
            return AioStreamData(
                skip = false, cached = cached, source = source, tokens = tokens, resolution = resolution,
                group = Release.normGroup(parsed?.optString("releaseGroup")),
                languages = languages,
                size = d.optLong("size").takeIf { it > 0 },
                filename = d.optString("filename").takeIf { it.isNotBlank() },
            )
        }
    }
}
