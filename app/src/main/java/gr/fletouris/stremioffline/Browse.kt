package gr.fletouris.stremioffline

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

class ApiError(val status: Int, msg: String) : Exception(msg)

/** Discover rows, search, title pages with per-episode download state, streams + auto quality. */
class Browse(private val cfg: Config, private val client: AddonClient, private val library: Library,
             private val cands: Candidates, private val dl: Downloader) {

    private fun preview(m: JSONObject, type: String) = JSONObject().put("id", m.optString("id")).put("type", type)
        .put("name", m.optString("name")).put("poster", m.str("poster") ?: JSONObject.NULL).put("year", U.yearOf(m))
        .put("rating", m.str("imdbRating") ?: JSONObject.NULL)

    fun discover(): JSONArray = client.cached("discover", 3_600_000) {
        val rows = listOf(Triple("series", "top", "Popular series"), Triple("movie", "top", "Popular movies"),
            Triple("series", "imdbRating", "Top rated series"), Triple("movie", "imdbRating", "Top rated movies"))
        val out = JSONArray()
        rows.map { (type, cat, title) ->
            runCatching {
                val a = client.getJson("${cfg.metaUrl}/catalog/$type/$cat.json").optJSONArray("metas") ?: JSONArray()
                val items = JSONArray()
                for (i in 0 until minOf(24, a.length())) items.put(preview(a.getJSONObject(i), type))
                JSONObject().put("title", title).put("items", items)
            }.getOrNull()
        }.filterNotNull().filter { it.getJSONArray("items").length() > 0 }.forEach { out.put(it) }
        if (out.length() == 0) throw ApiError(503, "offline")
        out
    }

    fun search(q: String): JSONArray {
        val query = q.trim()
        if (query.isEmpty()) return JSONArray()
        return client.cached("search:${query.lowercase()}", 600_000) {
            fun one(type: String) = runCatching {
                val a = client.getJson("${cfg.metaUrl}/catalog/$type/top/search=${URLEncoder.encode(query, "UTF-8").replace("+", "%20")}.json").optJSONArray("metas") ?: JSONArray()
                (0 until a.length()).map { preview(a.getJSONObject(it), type) }
            }.getOrDefault(emptyList())
            val movies = one("movie"); val series = one("series")
            val out = JSONArray()
            for (i in 0 until maxOf(movies.size, series.size)) { series.getOrNull(i)?.let { out.put(it) }; movies.getOrNull(i)?.let { out.put(it) } }
            out
        }
    }

    fun stateFor(stremioId: String): JSONObject {
        library.find(stremioId)?.let { return JSONObject().put("state", "downloaded").put("size", it.size) }
        dl.activeFor(stremioId)?.let { j ->
            val st = when (j.status) { "paused" -> "paused"; "queued" -> "queued"; else -> "downloading" }
            return JSONObject().put("state", st).put("pct", if (j.total > 0) (j.bytes * 100 / j.total).toInt() else 0).put("jobId", j.id)
        }
        dl.failedFor(stremioId)?.let { return JSONObject().put("state", "error").put("error", it.j.optString("error")).put("jobId", it.id) }
        return JSONObject().put("state", "none")
    }

    fun title(type: String, id: String): JSONObject {
        val meta = runCatching { client.meta(type, id) }.getOrNull()
        val local = library.title(id)
        if (meta == null && local == null) throw ApiError(503, "You seem to be offline, and this title is not downloaded.")
        val inf = local?.info ?: JSONObject()
        val out = JSONObject().put("id", id).put("type", type).put("online", meta != null)
            .put("name", meta?.str("name") ?: inf.optString("name", id))
            .put("year", U.yearOf(meta).ifEmpty { inf.optString("year") })
            .put("description", meta?.str("description") ?: inf.optString("description"))
            .put("genres", meta?.optJSONArray("genres") ?: inf.optJSONArray("genres") ?: JSONArray())
            .put("runtime", meta?.str("runtime") ?: inf.optString("runtime"))
            .put("rating", meta?.str("imdbRating") ?: inf.optString("imdbRating"))
            .put("poster", meta?.str("poster") ?: (if (local != null) "/art/$id/poster.jpg" else JSONObject.NULL))
            .put("background", meta?.str("background") ?: (if (local != null) "/art/$id/background.jpg" else JSONObject.NULL))
            .put("logo", meta?.str("logo") ?: JSONObject.NULL)
        if (type == "movie") return out.put("download", stateFor(id))

        val now = System.currentTimeMillis()
        val seasons = sortedMapOf<Int, MutableList<JSONObject>>()
        val vids = meta?.optJSONArray("videos") ?: JSONArray()
        for (i in 0 until vids.length()) {
            val v = vids.getJSONObject(i)
            val s = v.optInt("season", -1); val e = if (v.has("episode")) v.optInt("episode", -1) else v.optInt("number", -1)
            if (s < 0 || e < 0) continue
            val epId = "$id:$s:$e"
            val released = v.str("released")
            val upcoming = released?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() > now }.getOrDefault(false) } ?: false
            seasons.getOrPut(s) { mutableListOf() } += JSONObject().put("id", epId).put("season", s).put("episode", e)
                .put("title", v.str("name") ?: v.str("title") ?: "Episode $e").put("overview", v.str("overview") ?: v.str("description") ?: "")
                .put("thumbnail", v.str("thumbnail") ?: JSONObject.NULL).put("released", released ?: JSONObject.NULL)
                .put("upcoming", upcoming).put("download", stateFor(epId))
        }
        if (vids.length() == 0 && local != null) {
            local.episodes.values.forEach { ep ->
                val epId = "$id:${ep.season}:${ep.episode}"
                seasons.getOrPut(ep.season) { mutableListOf() } += JSONObject().put("id", epId).put("season", ep.season).put("episode", ep.episode)
                    .put("title", ep.title.ifEmpty { "Episode ${ep.episode}" }).put("overview", ep.overview).put("thumbnail", JSONObject.NULL)
                    .put("upcoming", false).put("download", stateFor(epId))
            }
        }
        val arr = JSONArray()
        (seasons.keys.filter { it > 0 } + seasons.keys.filter { it == 0 }).forEach { s ->
            arr.put(JSONObject().put("season", s).put("episodes", JSONArray(seasons[s]!!.sortedBy { it.getInt("episode") })))
        }
        return out.put("seasons", arr)
    }

    private val ladder = listOf("2160p", "1440p", "1080p", "720p", "480p")

    private fun score(res: String?, tok: Set<String>, hevc: Boolean, remux: Boolean, size: Long?, i: Int): Double {
        val target = ladder.indexOf(cfg.quality)
        val r = res?.let { ladder.indexOf(it) } ?: -1
        var s = when { r == -1 -> 40.0; r == target -> 100.0; r > target -> 70.0 - (r - target) * 12; else -> 62.0 - (target - r) * 15 }
        if (cfg.preferCompatible && hevc) s -= 25
        if ("vc1" in tok) s -= 40 // VC-1 video rarely plays on Android
        if (cfg.preferCompatible && ("dts" in tok || "truehd" in tok)) s -= 15 // many tablets lack DTS/TrueHD decoders
        if (remux) s -= 30
        if (size != null && size > 12L * 1024 * 1024 * 1024) s -= 20
        return s - i * 0.5
    }

    fun streams(type: String, sid: String): JSONObject {
        if (cfg.sourceAddons.isEmpty()) throw ApiError(400, "No download source yet — sign in with Stremio in Settings › Stremio account & sources.")
        val out = mutableListOf<JSONObject>(); val errors = JSONArray()
        var i = 0
        val results = cfg.sourceAddons.toList().map { m ->
            val th = arrayOfNulls<Any>(1)
            val t = Thread {
                th[0] = try {
                    val name = client.manifest(m).optString("name", U.redact(m))
                    Triple(m, name, client.streams(m, type, sid).filter { U.isDownloadable(it) })
                } catch (e: Exception) { e }
            }
            t.start(); t to th
        }.map { (t, th) -> t.join(); th[0] }
        for (r in results) {
            if (r is Exception) { errors.put(r.message); continue }
            @Suppress("UNCHECKED_CAST") val t3 = r as Triple<String, String, List<JSONObject>>
            val (m, name, list) = t3
            for (s in list) {
                val label = U.labelOf(s); val tok = U.qualityTokens(label)
                val res = ladder.firstOrNull { it in tok }; val size = U.parseSize(label)
                val hevc = "hevc" in tok || "av1" in tok
                val cid = cands.create(s, type, sid, m, name)
                out += JSONObject().put("cid", cid).put("source", name).put("name", s.optString("name").replace(Regex("\\s*\\n\\s*"), " "))
                    .put("title", s.optString("title", s.optString("description"))).put("label", label)
                    .put("res", res ?: JSONObject.NULL).put("size", size ?: JSONObject.NULL).put("hevc", hevc)
                    .put("hdr", "hdr" in tok || "dv" in tok).put("remux", "remux" in tok)
                    .put("score", score(res, tok, hevc, "remux" in tok, size, i++))
            }
        }
        out.maxByOrNull { it.getDouble("score") }?.put("recommended", true)
        return JSONObject().put("streams", JSONArray(out)).put("errors", errors)
    }

    fun downloadAuto(type: String, sid: String): JSONObject {
        val list = streams(type, sid).getJSONArray("streams")
        val best = (0 until list.length()).map { list.getJSONObject(it) }.firstOrNull { it.optBoolean("recommended") }
            ?: throw ApiError(404, "No downloadable stream found for this title.")
        val already = dl.enqueue(cands.get(best.getString("cid"))!!)
        return JSONObject().put("ok", true).put("already", already ?: JSONObject.NULL)
            .put("picked", JSONObject().put("res", best.opt("res")).put("size", best.opt("size")).put("source", best.opt("source")))
    }

    fun downloadSeason(imdbId: String, season: Int): JSONObject {
        val t = title("series", imdbId)
        val seasons = t.getJSONArray("seasons")
        val s = (0 until seasons.length()).map { seasons.getJSONObject(it) }.firstOrNull { it.getInt("season") == season } ?: throw ApiError(404, "Season not found")
        val eps = s.getJSONArray("episodes")
        val todo = (0 until eps.length()).map { eps.getJSONObject(it) }.filter { !it.optBoolean("upcoming") && it.getJSONObject("download").getString("state") == "none" }
        Thread {
            todo.forEach { e -> runCatching { downloadAuto("series", e.getString("id")) }.onFailure { dl.notice("${U.epCode(e.getInt("season"), e.getInt("episode"))}: ${it.message}") } }
        }.start()
        return JSONObject().put("queued", todo.size)
    }

    fun nextEpisodeId(sid: String): String? {
        val id = U.parseId(sid)
        val seasons = title("series", id.imdbId).getJSONArray("seasons")
        val all = (0 until seasons.length()).map { seasons.getJSONObject(it) }.filter { it.getInt("season") > 0 }
            .flatMap { s -> val a = s.getJSONArray("episodes"); (0 until a.length()).map { a.getJSONObject(it) } }
            .filter { !it.optBoolean("upcoming") }
        val i = all.indexOfFirst { it.getInt("season") == id.season && it.getInt("episode") == id.episode }
        return if (i >= 0 && i + 1 < all.size) all[i + 1].getString("id") else null
    }
}
