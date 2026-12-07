package gr.fletouris.stremioffline

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/** Source configuration for the app's stream aggregator. */
internal object EmbeddedStreams {
    const val MAX_PROVIDERS = 20

    fun manifestUrl(value: String): String? {
        val url = value.trim().replace(Regex("^stremio://", RegexOption.IGNORE_CASE), "https://")
            .toHttpUrlOrNull() ?: return null
        if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.fragment != null ||
            url.query != null || isLegacyUrl(url.toString())) return null
        val path = url.encodedPath.trimEnd('/')
        if (path.endsWith("/manifest.json", ignoreCase = true)) return url.newBuilder().encodedPath(path).build().toString()
        return url.newBuilder().encodedPath("$path/manifest.json").build().toString()
    }

    fun isLegacyUrl(value: String): Boolean {
        val url = value.toHttpUrlOrNull() ?: return false
        return url.host.endsWith(".local-ip.sh") || url.port in setOf(8443, 8444, 8445, 8453, 8454, 8455) ||
            url.encodedPath.lowercase().startsWith("/api/stremio/")
    }

    fun isWrapper(manifest: JSONObject): Boolean {
        val id = manifest.optString("id").lowercase()
        val name = manifest.optString("name").lowercase()
        return "aiostreams" in id || "aiometadata" in id || "ai-greek-subs" in id || "subtitles-greek" in id ||
            name.startsWith("aiostreams") || name.startsWith("aiometadata") || name in setOf("ai-fletouris", "greek subtitles for stremio")
    }

    data class SourceImport(val providers: List<String>, val skipped: Int)

    /** AIOStreams export files (imported into NemeStreams) can include resolved URLs, custom sources and credential-based presets. */
    fun fromExport(export: JSONObject): SourceImport {
        val config = export.optJSONObject("config") ?: export
        val addons = config.optJSONArray("addons") ?: JSONArray()
        val presets = config.optJSONArray("presets") ?: JSONArray()
        val services = config.optJSONArray("services") ?: JSONArray()
        val urls = linkedSetOf<String>()
        var skipped = 0
        fun list(array: JSONArray?) = (0 until (array?.length() ?: 0)).mapNotNull { array?.optString(it) }
        fun add(candidate: String?) {
            val url = candidate?.let(::manifestUrl)
            if (url == null || (urls.size >= MAX_PROVIDERS && url !in urls)) skipped++ else urls += url
        }
        val keys = (0 until services.length()).mapNotNull { i ->
            val service = services.optJSONObject(i)?.takeIf { it.optBoolean("enabled", true) } ?: return@mapNotNull null
            val key = service.optJSONObject("credentials")?.str("apiKey")?.takeIf { Regex("[A-Za-z0-9._~-]+").matches(it) }
                ?: return@mapNotNull null
            service.optString("id") to key
        }.toMap()
        for (i in 0 until addons.length()) addons.optJSONObject(i)?.let { row ->
            val resources = list(row.optJSONArray("resources"))
            if (row.optBoolean("enabled", true) && (resources.isEmpty() || "stream" in resources)) {
                add(row.str("manifestUrl")?.takeUnless { row.optBoolean("serviceWrapped") || (row.optJSONObject("headers")?.length() ?: 0) > 0 })
            }
        }
        for (i in 0 until presets.length()) presets.optJSONObject(i)?.let { row ->
            if (!row.optBoolean("enabled", true)) return@let
            val options = row.optJSONObject("options")
            val resources = list(options?.optJSONArray("resources"))
            if (resources.isNotEmpty() && "stream" !in resources) return@let
            val configured = options?.str("manifestUrl") ?: options?.str("url")?.takeIf { it.endsWith("/manifest.json") }
            if (configured != null) {
                add(configured)
                return@let
            }
            when (row.optString("type")) {
                "torbox" -> {
                    val host = "https://stremio.torbox.app"
                    val base = options?.str("url")?.trimEnd('/') ?: host
                    add(keys["torbox"]?.takeIf { base == host }?.let { "$host/$it/manifest.json" })
                }
                "torrentio" -> {
                    val host = "https://torrentio.strem.fun"
                    val base = options?.str("url")?.trimEnd('/') ?: host
                    val supported = setOf("realdebrid", "premiumize", "alldebrid", "torbox", "easydebrid", "debridlink", "offcloud")
                    val selected = list(options?.optJSONArray("services")).ifEmpty { keys.keys.toList() }
                    val chosen = selected.filter { it in supported && it in keys }
                    if (base != host || chosen.isEmpty()) {
                        skipped++
                        return@let
                    }
                    val providers = list(options?.optJSONArray("providers")).filter { Regex("[A-Za-z0-9_-]+").matches(it) }
                    val groups = if (options?.optBoolean("useMultipleInstances") == true) chosen.map { listOf(it) } else listOf(chosen)
                    for (group in groups) {
                        val values = group.map { "$it=${keys.getValue(it)}" } +
                            listOfNotNull(providers.takeIf { it.isNotEmpty() }?.joinToString(",")?.let { "providers=$it" })
                        val segment = URLEncoder.encode(values.joinToString("|"), "UTF-8")
                        add("$host/$segment/manifest.json")
                    }
                }
                else -> skipped++
            }
        }
        return SourceImport(urls.toList(), skipped)
    }
}
