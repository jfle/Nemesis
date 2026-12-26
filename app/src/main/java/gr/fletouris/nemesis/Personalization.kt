package gr.fletouris.nemesis

import org.json.JSONArray
import org.json.JSONObject

/**
 * Discover personalization: "Best match" scores titles by the genres they share with what the signed-in profile
 * finished watching recently. Every fact comes from catalog metadata; a title without a fact simply has none.
 */
internal object Personalization {
    /** A recently finished title. */
    data class Seed(val id: String, val name: String, val genres: List<String>)

    /** [score] 0 means nothing in common; [title] and [genres] then stay empty. */
    data class Match(val score: Double, val title: String, val genres: List<String>)

    const val SEEDS = 12

    /** One spelling for Cinemeta's and TMDB's genre names, so "Sci-Fi" matches "Sci-Fi & Fantasy". */
    fun canonical(genre: String): List<String> = genre.split('&').map { part ->
        when (val g = part.trim().lowercase(java.util.Locale.ROOT)) {
            "sci-fi", "science fiction" -> "science fiction"
            "reality-tv" -> "reality"
            else -> g
        }
    }.filter { it.isNotEmpty() }

    /** [seeds] newest first; a newer title counts for more. */
    fun match(id: String, genres: List<String>, seeds: List<Seed>): Match {
        val own = genres.flatMap(::canonical).toSet()
        var score = 0.0
        var best = 0.0
        var title = ""
        var shared = emptyList<String>()
        seeds.forEachIndexed { rank, seed ->
            if (seed.id == id || own.isEmpty()) return@forEachIndexed
            val other = seed.genres.flatMap(::canonical).toSet()
            val common = genres.filter { g -> canonical(g).any { it in other } }
            if (common.isEmpty()) return@forEachIndexed
            val value = (own intersect other).size.toDouble() / (own union other).size / (1 + rank * 0.15)
            score += value
            if (value > best) { best = value; title = seed.name; shared = common.take(2) }
        }
        return Match(score, title, shared)
    }

    fun genresOf(meta: JSONObject): List<String> {
        val a = meta.optJSONArray("genres") ?: meta.optJSONArray("genre") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            ((a.opt(i) as? JSONObject)?.optString("name") ?: a.opt(i) as? String)?.takeIf(String::isNotBlank)
        }
    }

    /** Minutes from 116, "116 min" or "1h 56min"; null when unknown. */
    fun minutes(value: Any?): Int? {
        if (value is Number) return value.toInt().takeIf { it > 0 }
        val text = (value as? String)?.trim()?.lowercase(java.util.Locale.ROOT) ?: return null
        val m = Regex("(?:(\\d+)\\s*h[a-z]*)?\\s*(?:(\\d+)\\s*(?:m[a-z]*)?)?").matchEntire(text) ?: return null
        return ((m.groupValues[1].toIntOrNull() ?: 0) * 60 + (m.groupValues[2].toIntOrNull() ?: 0)).takeIf { it > 0 }
    }

    /** "ended" or "ongoing" from a series' production status; null when unknown. */
    fun completion(status: String?): String? = when (status?.trim()?.lowercase(java.util.Locale.ROOT)) {
        "ended", "canceled", "cancelled" -> "ended"
        "continuing", "returning series", "in production" -> "ongoing"
        else -> null
    }

    /** Released seasons in a full metadata record (specials excluded). Catalog lists truncate episodes: don't use them. */
    fun seasons(meta: JSONObject, now: Long = System.currentTimeMillis()): Int? {
        val videos = meta.optJSONArray("videos") ?: return null
        return (0 until videos.length()).mapNotNull { videos.optJSONObject(it) }.filter { v ->
            val released = runCatching { java.time.Instant.parse(v.optString("released")).toEpochMilli() }.getOrNull()
            released == null || released <= now
        }.map { it.optInt("season") }.filter { it > 0 }.distinct().size.takeIf { it > 0 }
    }

    /** Adds genres, runtime, seasons and completion to a Discover card, only where the source has them. */
    fun addFacts(card: JSONObject, meta: JSONObject): JSONObject {
        card.put("genres", JSONArray(genresOf(meta)))
        minutes(meta.opt("runtime"))?.let { card.put("runtime", it) }
        meta.optInt("seasons").takeIf { it > 0 }?.let { card.put("seasons", it) }
        completion(meta.optString("status"))?.let { card.put("completion", it) }
        return card
    }
}
