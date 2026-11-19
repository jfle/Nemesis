package gr.fletouris.stremioffline

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

class ApiError(val status: Int, msg: String) : Exception(msg)

/** Discover rows, search, title pages with per-episode download state, streams + auto quality. */
class Browse(private val cfg: Config, private val client: AddonClient, private val library: Library,
             private val cands: Candidates, private val dl: Downloader) {
    var history: History? = null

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

    fun discoverFilters(): JSONArray {
        val manifest = client.manifest("${cfg.metaUrl}/manifest.json")
        val entries = manifest.optJSONArray("catalogs") ?: throw ApiError(503, "Could not load catalogs.")
        val catalogs = JSONArray()
        for (i in 0 until entries.length()) {
            val catalog = entries.getJSONObject(i)
            val type = catalog.optString("type")
            val id = catalog.optString("id")
            if (type !in setOf("movie", "series") || id !in setOf("top", "imdbRating", "year")) continue
            val extra = catalog.optJSONArray("extra") ?: JSONArray()
            val genre = (0 until extra.length()).map { extra.getJSONObject(it) }.firstOrNull { it.optString("name") == "genre" }
            catalogs.put(JSONObject().put("type", type).put("id", id).put("name", catalog.optString("name", id))
                .put("options", genre?.optJSONArray("options") ?: catalog.optJSONArray("genres") ?: JSONArray())
                .put("required", genre?.optBoolean("isRequired") == true))
        }
        return catalogs
    }

    fun discoverPage(type: String, id: String, filter: String, skip: Int): JSONObject {
        val filters = discoverFilters()
        val catalog = (0 until filters.length()).map { filters.getJSONObject(it) }
            .firstOrNull { it.optString("type") == type && it.optString("id") == id }
            ?: throw ApiError(400, "Choose an available catalog.")
        val options = catalog.getJSONArray("options")
        if ((filter.isEmpty() && catalog.optBoolean("required")) ||
            (filter.isNotEmpty() && (0 until options.length()).none { options.optString(it) == filter })) {
            throw ApiError(400, "Choose an available genre or year.")
        }
        val offset = skip.coerceIn(0, 10_000)
        val extras = buildList {
            if (filter.isNotEmpty()) add("genre=" + URLEncoder.encode(filter, "UTF-8").replace("+", "%20"))
            if (offset > 0) add("skip=$offset")
        }
        val suffix = if (extras.isEmpty()) "" else "/" + extras.joinToString("&")
        val url = "${cfg.metaUrl}/catalog/$type/$id$suffix.json"
        return client.cached("discover-page:$url", 600_000) {
            val metas = client.getJson(url).optJSONArray("metas") ?: JSONArray()
            val items = (0 until metas.length()).map { metas.getJSONObject(it) }
                .filter { Regex("^tt\\d+$").matches(it.optString("id")) }.map { preview(it, type) }
            JSONObject().put("items", JSONArray(items))
                .put("nextSkip", if (metas.length() > 0 && offset + metas.length() <= 10_000) offset + metas.length() else JSONObject.NULL)
        }
    }

    fun watchedDownloads(only: Set<String>? = null): JSONArray {
        val h = history ?: return JSONArray()
        val history = h.all()
        val (movies, series) = library.index()
        val result = JSONArray()
        fun entry(id: String, name: String, bytes: Long) {
            if ((only == null || id in only) && dl.activeFor(id) == null) {
                result.put(JSONObject().put("id", id).put("name", name).put("bytes", bytes))
            }
        }
        for ((id, movie) in movies) {
            if ((only == null || id in only) && h.movieStatus(id, history[id])?.optString("status") == "watched") {
                entry(id, movie.info.optString("name", id), movie.size)
            }
        }
        for ((id, show) in series) {
            if (only != null && only.none { it.startsWith("$id:") }) continue
            val item = history[id]
            val state = item?.optJSONObject("state")
            val videos = if (state?.str("watched") != null) {
                runCatching { client.meta("series", id)?.optJSONArray("videos") }.getOrNull()
            } else null
            val watched = h.watchedEpisodes(id, videos ?: JSONArray(), item)
            for (ep in show.episodes.values) {
                val episodeId = "$id:${ep.season}:${ep.episode}"
                if (episodeId in watched) {
                    val name = show.info.optString("name", id)
                    entry(episodeId, "$name · ${U.epCode(ep.season, ep.episode)}", ep.size)
                }
            }
        }
        return result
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
        if (type == "movie") return out.put("download", stateFor(id)).put("watch", history?.movieStatus(id) ?: JSONObject.NULL)

        val now = System.currentTimeMillis()
        val seasons = sortedMapOf<Int, MutableList<JSONObject>>()
        val vids = meta?.optJSONArray("videos") ?: JSONArray()
        val watched = history?.watchedEpisodes(id, vids) ?: emptySet()
        val inProg = history?.episodeInProgress(id)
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
                .put("watched", epId in watched).put("pct", if (inProg?.first == epId && epId !in watched) inProg.second else JSONObject.NULL)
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
        val up = upNext(seasons.filterKeys { it > 0 }.toSortedMap().values.flatMap { l -> l.sortedBy { it.getInt("episode") } }, watched, inProg?.first)
        return out.put("seasons", arr).put("upNext", up?.getString("id") ?: JSONObject.NULL).put("watchedCount", watched.size)
    }

    /** Next episode to watch: the one in progress, else the first unwatched after the last watched one. */
    private fun upNext(eps: List<JSONObject>, watched: Set<String>, inProg: String?): JSONObject? {
        if (inProg != null && inProg !in watched) eps.firstOrNull { it.getString("id") == inProg }?.let { return it }
        val last = eps.indexOfLast { it.getString("id") in watched }
        if (last < 0) return null
        return eps.drop(last + 1).firstOrNull { !it.optBoolean("upcoming") && it.getString("id") !in watched }
    }

    /** Whole Stremio library with watched/unwatched counts, next episode and download state (Library tab). */
    fun stremioLibrary(force: Boolean = false): JSONArray = client.cached(if (force) "lib:${System.nanoTime()}" else "stremioLibrary", 120_000) {
        val h = history ?: return@cached JSONArray()
        val items = h.all(force = force).values
            .filter { !it.optBoolean("removed") || h.lastWatched(it.optString("_id")) > 0 }
            .filter { it.optString("type") in setOf("movie", "series") }
        val pool = java.util.concurrent.Executors.newFixedThreadPool(8)
        val futures = items.map { it ->
            pool.submit<JSONObject?> {
                runCatching {
                    val id = it.optString("_id"); val type = it.optString("type")
                    val card = JSONObject().put("id", id).put("type", type).put("name", it.optString("name"))
                        .put("poster", it.str("poster") ?: JSONObject.NULL).put("lastWatched", h.lastWatched(id))
                        .put("added", it.str("_ctime") ?: "").put("inLibrary", !it.optBoolean("removed"))
                        .put("timesWatched", it.optJSONObject("state")?.optInt("timesWatched") ?: 0)
                    if (type == "movie") {
                        val st = h.movieStatus(id)
                        card.put("status", st?.optString("status") ?: "new").put("pct", st?.optInt("pct") ?: 0).put("download", stateFor(id))
                    } else {
                        val t = title("series", id)
                        val seasons = t.getJSONArray("seasons")
                        val eps = (0 until seasons.length()).map { seasons.getJSONObject(it) }.filter { it.getInt("season") > 0 }
                            .flatMap { s -> val a = s.getJSONArray("episodes"); (0 until a.length()).map { a.getJSONObject(it) } }
                            .filter { !it.optBoolean("upcoming") }
                        val watched = eps.count { it.optBoolean("watched") }
                        val dlCount = eps.count { it.getJSONObject("download").getString("state") == "downloaded" }
                        val next = (t.opt("upNext") as? String)?.let { n -> eps.firstOrNull { it.getString("id") == n } }
                            ?: if (watched == 0) eps.firstOrNull() else null
                        val unwatchedAfter = if (next == null) 0 else eps.drop(eps.indexOf(next)).count { !it.optBoolean("watched") }
                        card.put("total", eps.size).put("watched", watched).put("unwatched", unwatchedAfter).put("downloaded", dlCount)
                            .put("status", when { watched == 0 -> "new"; next == null -> "watched"; else -> "progress" })
                        next?.let { n ->
                            val p = U.parseId(n.getString("id"))
                            card.put("next", JSONObject().put("id", n.getString("id")).put("code", U.epCode(p.season!!, p.episode!!))
                                .put("title", n.optString("title")).put("pct", n.opt("pct") ?: JSONObject.NULL).put("download", n.getJSONObject("download")))
                        }
                    }
                    card
                }.getOrNull()
            }
        }
        val out = futures.mapNotNull { runCatching { it.get(60, java.util.concurrent.TimeUnit.SECONDS) }.getOrNull() }
        pool.shutdown()
        JSONArray(out.sortedByDescending { it.optLong("lastWatched") })
    }

    /** Queue the next [limit] unwatched, released episodes starting at "up next". */
    fun downloadNext(imdbId: String, limit: Int): JSONObject {
        val t = title("series", imdbId)
        val seasons = t.getJSONArray("seasons")
        val eps = (0 until seasons.length()).map { seasons.getJSONObject(it) }.filter { it.getInt("season") > 0 }
            .flatMap { s -> val a = s.getJSONArray("episodes"); (0 until a.length()).map { a.getJSONObject(it) } }.filter { !it.optBoolean("upcoming") }
        val start = (t.opt("upNext") as? String)?.let { n -> eps.indexOfFirst { it.getString("id") == n } }?.takeIf { it >= 0 }
            ?: eps.indexOfFirst { !it.optBoolean("watched") }.takeIf { it >= 0 } ?: return JSONObject().put("queued", 0)
        val todo = eps.drop(start).filter { !it.optBoolean("watched") && it.getJSONObject("download").getString("state") == "none" }.take(limit.coerceIn(1, 50))
        Thread {
            todo.forEach { e -> runCatching { downloadAuto("series", e.getString("id")) }.onFailure { dl.notice("${U.epCode(e.getInt("season"), e.getInt("episode"))}: ${it.message}") } }
        }.start()
        return JSONObject().put("queued", todo.size)
    }

    /** "Continue watching": movies in progress and series with an unwatched next episode, most recent first. */
    fun continueWatching(): JSONArray {
        val h = history ?: return JSONArray()
        val items = h.all(force = true).values.filter { !it.optBoolean("removed") || it.optJSONObject("state")?.str("lastWatched") != null }
            .filter { h.lastWatched(it.optString("_id")) > 0 }
            .sortedByDescending { h.lastWatched(it.optString("_id")) }.take(30)
        val res = arrayOfNulls<JSONObject>(items.size)
        items.mapIndexed { i, it ->
            Thread {
                res[i] = runCatching {
                    val id = it.optString("_id"); val type = it.optString("type")
                    val card = JSONObject().put("id", id).put("type", type).put("name", it.optString("name"))
                        .put("poster", it.str("poster") ?: JSONObject.NULL).put("lastWatched", h.lastWatched(id))
                    if (type == "movie") {
                        val st = h.movieStatus(id)
                        if (st?.optString("status") == "progress") card.put("label", "${st.optInt("pct")}% watched").put("pct", st.optInt("pct")).put("download", stateFor(id)) else null
                    } else if (type == "series") {
                        val t = title("series", id)
                        val next = t.opt("upNext") as? String ?: return@runCatching null
                        val p = U.parseId(next)
                        val seasons = t.getJSONArray("seasons")
                        val ep = (0 until seasons.length()).flatMap { si -> val a = seasons.getJSONObject(si).getJSONArray("episodes"); (0 until a.length()).map { a.getJSONObject(it) } }
                            .firstOrNull { it.getString("id") == next }
                        card.put("next", next).put("label", "Next: ${U.epCode(p.season!!, p.episode!!)}")
                            .put("epTitle", ep?.optString("title") ?: "").put("pct", ep?.opt("pct") ?: JSONObject.NULL).put("download", stateFor(next))
                    } else null
                }.getOrNull()
            }.also { t -> t.start() }
        }.forEach { it.join() }
        return JSONArray(res.filterNotNull())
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
                    val man = client.manifest(m)
                    val name = man.optString("name", U.redact(m))
                    if (!servesStreams(man, type)) null
                    else {
                        val all = client.streams(m, type, sid)
                        val direct = all.filter { U.isDownloadable(it) }
                        if (all.isNotEmpty() && direct.isEmpty()) synchronized(errors) { errors.put("$name: ${whyNotDirect(all)}") }
                        Triple(m, name, direct)
                    }
                } catch (e: Exception) {
                    val name = runCatching { client.manifest(m).optString("name") }.getOrNull()?.ifEmpty { null } ?: U.redact(m)
                    Exception("$name: ${e.message ?: e.javaClass.simpleName}")
                }
            }
            t.start(); t to th
        }.map { (t, th) -> t.join(); th[0] }
        results.filterNotNull()
        for (r in results) {
            if (r == null) continue
            if (r is Exception) { errors.put(r.message); continue }
            @Suppress("UNCHECKED_CAST") val t3 = r as Triple<String, String, List<JSONObject>>
            val (m, name, list) = t3
            for (s in list) {
                val label = U.labelOf(s); val tok = U.qualityTokens(label)
                val res = ladder.firstOrNull { it in tok }; val size = U.parseSize(label)
                val hevc = "hevc" in tok || "av1" in tok
                val hints = s.optJSONObject("behaviorHints")
                val hinted = s.optJSONArray("audioLanguages") ?: hints?.optJSONArray("audioLanguages")
                val audio = if (hinted != null) (0 until hinted.length()).map { AudioLanguages.code(hinted.optString(it)) }
                    .filter { it != "und" }.distinct() else emptyList()
                val allowed = AudioLanguages.allowed(cfg.audioLanguage)
                val audioRank = when {
                    cfg.audioLanguage in audio -> 2
                    "eng" in audio -> 1
                    audio.isEmpty() -> 0
                    else -> -1
                }
                val cid = cands.create(s, type, sid, m, name)
                out += JSONObject().put("cid", cid).put("source", name).put("name", s.optString("name").replace(Regex("\\s*\\n\\s*"), " "))
                    .put("title", s.optString("title", s.optString("description"))).put("label", label)
                    .put("res", res ?: JSONObject.NULL).put("size", size ?: JSONObject.NULL).put("hevc", hevc)
                    .put("hdr", "hdr" in tok || "dv" in tok).put("remux", "remux" in tok)
                    .put("audio", JSONArray(audio.map { AudioLanguages.display(it) }))
                    .put("audioRank", audioRank)
                    .put("audioAllowed", audio.isEmpty() || audio.any { it in allowed })
                    .put("score", score(res, tok, hevc, "remux" in tok, size, i++))
            }
        }
        out.filter { it.optBoolean("audioAllowed") }
            .maxWithOrNull(compareBy<JSONObject> { it.optInt("audioRank") }.thenBy { it.getDouble("score") })
            ?.put("recommended", true)
        return JSONObject().put("streams", JSONArray(out)).put("errors", errors)
    }

    /** Only ask addons that actually serve streams for this type (e.g. not a subtitle addon with a helper stream resource). */
    private fun servesStreams(man: JSONObject, type: String): Boolean {
        if (man.has("_error")) return true // unknown: try it and report what happens
        val res = man.optJSONArray("resources") ?: return true
        var ok = false
        for (i in 0 until res.length()) {
            val r = res.opt(i)
            if (r is String && r == "stream") ok = true
            if (r is JSONObject && r.optString("name") == "stream") {
                val types = r.optJSONArray("types")
                ok = types == null || (0 until types.length()).any { types.optString(it) == type }
                val pre = r.optJSONArray("idPrefixes")
                if (pre != null && (0 until pre.length()).none { "tt".startsWith(pre.optString(it)) || pre.optString(it).startsWith("tt") }) ok = false
            }
        }
        val types = man.optJSONArray("types")
        if (ok && types != null && (0 until types.length()).none { types.optString(it) == type }) ok = false
        val name = man.optString("name").lowercase()
        if (ok && Regex("subs|subtitle|υπότιτλ").containsMatchIn(name) && !Regex("aio|torrent|debrid|comet|mediafusion").containsMatchIn(name)) ok = false
        return ok
    }

    /** Explain why an addon's results can't be downloaded (torrent-only, external links, its own message…). */
    private fun whyNotDirect(all: List<JSONObject>): String {
        val noUrl = all.filter { !it.has("url") }
        val msg = noUrl.firstOrNull { !it.has("infoHash") && !it.has("externalUrl") && !it.has("ytId") }
            ?.let { (it.optString("name") + " " + it.optString("title", it.optString("description"))).replace(Regex("\\s+"), " ").trim() }
        return when {
            msg != null && msg.isNotEmpty() -> msg.take(160)
            all.all { it.has("infoHash") && !it.has("url") } -> "only torrent (P2P) results — connect your debrid service in the addon's settings so it returns direct links"
            all.any { it.has("externalUrl") } -> "only external links (open-in-browser), no direct files"
            else -> "${all.size} results, none are direct download links"
        }
    }

    fun downloadAuto(type: String, sid: String): JSONObject {
        val r = streams(type, sid)
        val list = r.getJSONArray("streams")
        val errs = r.getJSONArray("errors")
        if (list.length() > 0 && (0 until list.length()).none { list.getJSONObject(it).optBoolean("audioAllowed") }) {
            val languages = AudioLanguages.allowed(cfg.audioLanguage).joinToString(" or ") { AudioLanguages.display(it) }
            throw ApiError(404, "No stream advertises $languages audio. Pick another source or change Audio language in Settings.")
        }
        val best = (0 until list.length()).map { list.getJSONObject(it) }.firstOrNull { it.optBoolean("recommended") }
            ?: throw ApiError(404, "No downloadable stream found." + if (errs.length() > 0) " " + (0 until errs.length()).joinToString(" · ") { errs.optString(it) } else " Your sources returned nothing for this title.")
        val already = dl.enqueue(cands.get(best.getString("cid"))!!)
        return JSONObject().put("ok", true).put("already", already ?: JSONObject.NULL)
            .put("picked", JSONObject().put("res", best.opt("res")).put("size", best.opt("size")).put("source", best.opt("source")))
    }

    fun downloadSeason(imdbId: String, season: Int, unwatchedOnly: Boolean = true): JSONObject {
        val t = title("series", imdbId)
        val seasons = t.getJSONArray("seasons")
        val s = (0 until seasons.length()).map { seasons.getJSONObject(it) }.firstOrNull { it.getInt("season") == season } ?: throw ApiError(404, "Season not found")
        val eps = s.getJSONArray("episodes")
        val todo = (0 until eps.length()).map { eps.getJSONObject(it) }.filter { !it.optBoolean("upcoming") && it.getJSONObject("download").getString("state") == "none" }
            .filter { !(unwatchedOnly && it.optBoolean("watched")) }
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
