package gr.fletouris.nemesis

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

/** Source configuration for the app's stream aggregator. */
internal object EmbeddedStreams {
    /** The public app uses one stream source: an AIOStreams-type aggregator does the combining and ranking. */
    const val MAX_PROVIDERS = 1

    /** Only an example shown in the setup field: any AIOStreams instance works, and the user chooses it. */
    const val EXAMPLE_AIOSTREAMS = "https://aiostreams.elfhosted.com/"

    fun manifestUrl(value: String): String? {
        // Provider pages hand out install links with their own app scheme; they point at the same https manifest.
        val url = value.trim().replace(Regex("^[a-z][a-z0-9+.-]*://", RegexOption.IGNORE_CASE)) { m ->
            if (m.value.lowercase() in setOf("http://", "https://")) m.value else "https://" }
            .toHttpUrlOrNull() ?: return null
        if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.fragment != null ||
            url.query != null || isLegacyUrl(url.toString())) return null
        val path = url.encodedPath.trimEnd('/')
        if (path.endsWith("/manifest.json", ignoreCase = true)) return url.newBuilder().encodedPath(path).build().toString()
        return url.newBuilder().encodedPath("$path/manifest.json").build().toString()
    }

    fun isLegacyUrl(value: String): Boolean {
        val url = value.toHttpUrlOrNull() ?: return false
        // Aggregators served through Home Assistant ingress need a browser session and never work from the player.
        return url.host.endsWith(".local-ip.sh") || url.encodedPath.lowercase().contains("/api/hassio_ingress/") ||
            Regex("^/api/[a-z]+/aio/").containsMatchIn(url.encodedPath.lowercase())
    }

    /**
     * Metadata and subtitle wrappers that serve no streams of their own. Stream aggregators such as AIOStreams are
     * regular stream add-ons and are not wrappers.
     */
    fun isWrapper(manifest: JSONObject): Boolean {
        val id = manifest.optString("id").lowercase()
        val name = manifest.optString("name").lowercase()
        return "aiometadata" in id || "ai-greek-subs" in id || "subtitles-greek" in id || name.startsWith("aiometadata")
    }
}
