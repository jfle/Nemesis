package gr.fletouris.stremioffline

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.zip.Inflater

/**
 * Stremio watch history (the account's "library" collection): what's been watched, what's in progress,
 * and per-episode watched flags decoded from Stremio's watched bit-field. Combined with StremiOffline's own
 * playback progress. Cached on disk so it also works offline.
 */
class History(private val cfg: Config, private val account: StremioAccount, private val client: AddonClient,
              dataDir: File, private val progress: () -> Progress) {
    private val file = File(dataDir, "history.json")
    @Volatile private var items: Map<String, JSONObject> = load()
    @Volatile private var fetchedAt = 0L

    private fun load(): Map<String, JSONObject> {
        val a = U.readJsonArray(file) ?: return emptyMap()
        return (0 until a.length()).map { a.getJSONObject(it) }.associateBy { it.optString("_id") }
    }

    /** Library items keyed by imdb id; refreshed from Stremio at most every 5 minutes. */
    fun all(force: Boolean = false): Map<String, JSONObject> {
        if (cfg.stremioAuthKey != null && (force || System.currentTimeMillis() - fetchedAt > 300_000)) {
            runCatching {
                val a = account.libraryItems()
                items = (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("_id").startsWith("tt") }.associateBy { it.optString("_id") }
                fetchedAt = System.currentTimeMillis()
                U.writeAtomic(file, JSONArray(items.values).toString())
            }
        }
        return items
    }

    fun clear() { items = emptyMap(); fetchedAt = 0; file.delete() }

    private fun state(id: String) = all()[id]?.optJSONObject("state")

    /** Movie: "watched" | "progress" (with pct) | null */
    fun movieStatus(id: String): JSONObject? {
        val st = state(id)
        val local = progress().get(id)
        val watched = (st != null && (st.optInt("flaggedWatched") == 1 || st.optInt("timesWatched") > 0)) || local?.optBoolean("finished") == true
        if (watched) return JSONObject().put("status", "watched")
        val pct = when {
            local != null && local.optDouble("dur", 0.0) > 0 -> local.optDouble("pos") / local.optDouble("dur")
            st != null && st.optLong("duration") > 0 && st.optLong("timeOffset") > 0 -> st.optLong("timeOffset").toDouble() / st.optLong("duration")
            else -> 0.0
        }
        return if (pct > 0.02) JSONObject().put("status", "progress").put("pct", (pct * 100).toInt()) else null
    }

    /** Stremio's ordering of a series' videos (season, episode, release date) – the index base of the bit-field. */
    private fun videoIds(videos: JSONArray): List<String> {
        data class V(val id: String, val s: Long, val e: Long, val r: Long)
        return (0 until videos.length()).map { videos.getJSONObject(it) }.map { v ->
            V(v.optString("id"), if (v.has("season")) v.optLong("season") else Long.MIN_VALUE,
                if (v.has("episode")) v.optLong("episode") else if (v.has("number")) v.optLong("number") else Long.MIN_VALUE,
                v.str("released")?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: Long.MIN_VALUE)
        }.sortedWith(compareBy<V>({ it.s }, { it.e }, { it.r })).map { it.id }
    }

    /** Episode ids watched (Stremio bit-field + flagged + StremiOffline finished). */
    fun watchedEpisodes(imdbId: String, videos: JSONArray): Set<String> {
        val out = HashSet<String>()
        val st = state(imdbId)
        val ids = videoIds(videos)
        st?.str("watched")?.let { out += decodeWatched(it, ids) }
        val all = progress().all()
        all.keys().forEach { k -> if (k.startsWith("$imdbId:") && all.optJSONObject(k)?.optBoolean("finished") == true) out += k }
        return out
    }

    /** Episode currently in progress on Stremio (id → pct). */
    fun episodeInProgress(imdbId: String): Pair<String, Int>? {
        val st = state(imdbId) ?: return null
        val vid = st.str("video_id") ?: return null
        val d = st.optLong("duration"); val o = st.optLong("timeOffset")
        return if (d > 0 && o > 0) vid to (o * 100 / d).toInt() else null
    }

    fun lastWatched(id: String): Long = all()[id]?.optJSONObject("state")?.str("lastWatched")
        ?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L

    companion object {
        /** Stremio watched field: "{anchorVideoId}:{anchorLength}:{base64(zlib(bits))}", bit i = byte i/8, bit i%8 (LSB first). */
        fun decodeWatched(field: String, videoIds: List<String>): Set<String> {
            val parts = field.split(':')
            if (parts.size < 3) return emptySet()
            val buf = parts.last()
            val anchorLen = parts[parts.size - 2].toIntOrNull() ?: return emptySet()
            val anchor = parts.subList(0, parts.size - 2).joinToString(":")
            val bytes = runCatching {
                val raw = Base64.getDecoder().decode(buf)
                val inf = Inflater(); inf.setInput(raw)
                val out = ByteArrayOutputStream(); val tmp = ByteArray(4096)
                while (!inf.finished()) { val n = inf.inflate(tmp); if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break; out.write(tmp, 0, n) }
                inf.end(); out.toByteArray()
            }.getOrNull() ?: return emptySet()
            fun bit(i: Int) = i >= 0 && i / 8 < bytes.size && (bytes[i / 8].toInt() shr (i % 8)) and 1 != 0
            val idx = videoIds.indexOf(anchor)
            if (idx < 0) return emptySet()
            val offset = anchorLen - idx - 1
            return videoIds.indices.filter { bit(it + offset) }.map { videoIds[it] }.toSet()
        }
    }
}
