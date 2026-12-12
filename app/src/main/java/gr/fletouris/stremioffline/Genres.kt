package gr.fletouris.stremioffline

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Genres for the Library tab's categories.
 *
 * A title's genres come from its own download (info.json) when the file is on this device, else from a list
 * remembered on disk, and only then from Cinemeta. Genres do not change, so each title is fetched at most once.
 * "Reality-TV" is shown under Reality and "Sci-Fi" under Science Fun; every other title keeps its own type.
 */
class Genres(private val client: AddonClient, private val library: Library, dir: File) {
    private val file = File(dir, "genres.json")
    private val data = U.readJson(file) ?: JSONObject()

    private fun isReality(g: String) = g.equals("Reality-TV", true) || g.equals("Reality", true)
    private fun isScience(g: String) = g.equals("Sci-Fi", true) || g.equals("Science Fiction", true)

    /**
     * Genres for a title. [fetch] is false on the quick path (the Library preview painted first) so it never
     * waits for Cinemeta; the full Library load runs in parallel and fills the cache in.
     */
    fun of(type: String, imdbId: String, fetch: Boolean = true): List<String> {
        if (imdbId.isEmpty() || type !in setOf("movie", "series")) return emptyList()
        downloaded(imdbId)?.takeIf { it.isNotEmpty() }?.let { return it }
        remembered(type, imdbId)?.let { return it }
        if (!fetch) return emptyList()
        val array = runCatching { client.metadata.cinemetaMeta(type, imdbId)?.optJSONArray("genres") }.getOrNull() ?: return emptyList()
        val list = List(array.length()) { array.optString(it) }.filter { it.isNotBlank() }
        remember(type, imdbId, list)
        return list
    }

    /** The category a title belongs to: "reality", "science", or its own type. */
    fun category(type: String, genres: List<String>): String = when {
        genres.any(::isReality) -> "reality"
        genres.any(::isScience) -> "science"
        else -> type
    }

    /** Genres recorded when the title was downloaded — works offline and beats the network. */
    private fun downloaded(imdbId: String): List<String>? =
        library.title(imdbId)?.info?.optJSONArray("genres")?.let { a ->
            List(a.length()) { a.optString(it) }.filter { it.isNotBlank() }
        }

    @Synchronized private fun remembered(type: String, imdbId: String): List<String>? =
        data.optJSONArray("$type:$imdbId")?.let { a -> List(a.length()) { a.optString(it) } }

    @Synchronized private fun remember(type: String, imdbId: String, genres: List<String>) {
        if (genres.isEmpty()) return
        val key = "$type:$imdbId"
        if (data.optJSONArray(key) != null) return
        data.put(key, JSONArray(genres))
        U.writeAtomic(file, data.toString())
    }
}
