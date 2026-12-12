package gr.fletouris.nemesis.core

import java.net.URLEncoder

/** Joins a base URL (which may carry an ingress path prefix) and an API path with exactly one slash. */
fun joinUrl(base: String, path: String, query: Map<String, String?> = emptyMap()): String {
    val url = base.trimEnd('/') + "/" + path.trimStart('/')
    val q = query.filterValues { it != null }.entries
        .joinToString("&") { enc(it.key) + "=" + enc(it.value!!) }
    return if (q.isEmpty()) url else "$url?$q"
}

private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
