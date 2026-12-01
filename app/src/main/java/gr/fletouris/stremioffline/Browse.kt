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
                for (i in 0 until minOf(24, a.length())) {
                    val meta = a.getJSONObject(i)
                    val item = preview(meta, type)
                    if (i == 0) item.put("background", meta.str("background")).put("description", meta.str("description"))
                    items.put(item)
                }
                JSONObject().put("title", title).put("items", items)
            }.getOrNull()
        }.filterNotNull().filter { it.getJSONArray("items").length() > 0 }.forEach { out.put(it) }
        if (out.length() == 0) throw ApiError(503, "offline")
        out
    }

    // Streaming Catalogs accepts a base64 configuration in the manifest path.
    // Its US lineup includes Hulu, Peacock and Paramount+ for both media types.
    private val streamingManifest: String by lazy {
        val lineup = "nfx,amp,dnp,hbm,atp,hlu,pmp,pcp::US:0:0:0:"
        val config = java.util.Base64.getEncoder().encodeToString(lineup.toByteArray(Charsets.UTF_8))
        "https://7a82163c306e-stremio-netflix-catalog-addon.baby-beamup.club/$config/manifest.json"
    }

    private fun availableCatalogs(): List<JSONObject> {
        val builtIn = "${cfg.metaUrl}/manifest.json"
        val installed = cfg.importedAddons
        val providers = listOf(builtIn, streamingManifest) + (0 until installed.length()).mapNotNull { i ->
            val entry = installed.optJSONObject(i) ?: return@mapNotNull null
            val kinds = entry.optJSONArray("kinds") ?: return@mapNotNull null
            entry.str("url")?.takeIf { (0 until kinds.length()).any { index -> kinds.optString(index) == "catalog" } }
        }.distinct().filterNot { client.base(it) == cfg.metaUrl || it == streamingManifest }.take(12)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(6)
        val manifests = try {
            pool.invokeAll(providers.map { url -> java.util.concurrent.Callable { url to client.manifest(url) } },
                18, java.util.concurrent.TimeUnit.SECONDS).mapNotNull { runCatching { it.get() }.getOrNull() }
        } finally {
            pool.shutdownNow()
        }
        return manifests.flatMap { (url, manifest) ->
            val entries = manifest.optJSONArray("catalogs") ?: return@flatMap emptyList()
            (0 until entries.length()).mapNotNull { i ->
                val entry = entries.optJSONObject(i) ?: return@mapNotNull null
                val type = entry.optString("type")
                val id = entry.optString("id")
                if (type !in setOf("movie", "series", "tv", "channel", "other") || !Regex("^[A-Za-z0-9_.:-]+$").matches(id)) return@mapNotNull null
                if (url == builtIn && (type !in setOf("movie", "series") || id !in setOf("top", "imdbRating", "year"))) return@mapNotNull null
                val extras = entry.optJSONArray("extra") ?: JSONArray()
                val fields = (0 until extras.length()).mapNotNull { extras.optJSONObject(it) }
                if (fields.any { it.optBoolean("isRequired") && it.optString("name") != "genre" }) return@mapNotNull null
                val genre = fields.firstOrNull { it.optString("name") == "genre" }
                // other optional extras with a fixed option list (year, sort, quality… whatever the provider offers)
                val extraFilters = JSONArray()
                fields.filter { it.optString("name") !in setOf("genre", "skip", "search") && !it.optBoolean("isRequired") }.forEach { f ->
                    val name = f.optString("name"); val opts = f.optJSONArray("options")
                    if (Regex("^[A-Za-z0-9_-]{1,32}$").matches(name) && opts != null && opts.length() > 0)
                        extraFilters.put(JSONObject().put("name", name).put("options", opts))
                }
                val hash = java.security.MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
                    .take(8).joinToString("") { "%02x".format(it) }
                val key = if (url == builtIn) id else "$hash:$id"
                val name = entry.optString("name", id) + if (url == builtIn || url == streamingManifest) "" else " · ${manifest.optString("name", "Provider")}"
                JSONObject().put("type", type).put("id", key).put("name", name)
                    .apply { if (url == streamingManifest) put("service", id) }
                    .put("options", genre?.optJSONArray("options") ?: entry.optJSONArray("genres") ?: JSONArray())
                    .put("required", genre?.optBoolean("isRequired") == true)
                    .put("base", client.base(url)).put("manifest", url).put("remoteId", id)
                    .put("canPage", fields.any { it.optString("name") == "skip" })
                    .put("extras", extraFilters)
            }
        }
    }

    fun discoverFilters(): JSONArray {
        val catalogs = availableCatalogs()
        if (catalogs.isEmpty()) throw ApiError(503, "Could not load catalogs.")
        return JSONArray(catalogs.map { JSONObject(it.toString()).apply { remove("base"); remove("manifest"); remove("remoteId"); remove("canPage") } })
    }

    fun discoverPage(type: String, id: String, filter: String, skip: Int, extraValues: Map<String, String> = emptyMap()): JSONObject {
        val catalog = availableCatalogs().firstOrNull { it.optString("type") == type && it.optString("id") == id }
            ?: throw ApiError(400, "Choose an available catalog.")
        val options = catalog.getJSONArray("options")
        if ((filter.isEmpty() && catalog.optBoolean("required")) ||
            (filter.isNotEmpty() && (0 until options.length()).none { options.optString(it) == filter })) {
            throw ApiError(400, "Choose an available genre or year.")
        }
        val offset = skip.coerceIn(0, 10_000)
        val allowedExtras = catalog.optJSONArray("extras") ?: JSONArray()
        val extras = buildList {
            if (filter.isNotEmpty()) add("genre=" + URLEncoder.encode(filter, "UTF-8").replace("+", "%20"))
            for (i in 0 until allowedExtras.length()) {
                val f = allowedExtras.getJSONObject(i); val name = f.getString("name")
                val value = extraValues[name]?.takeIf { it.isNotEmpty() } ?: continue
                val opts = f.getJSONArray("options")
                if ((0 until opts.length()).none { opts.optString(it) == value }) throw ApiError(400, "Choose an available $name option.")
                add("$name=" + URLEncoder.encode(value, "UTF-8").replace("+", "%20"))
            }
            if (offset > 0) add("skip=$offset")
        }
        val suffix = if (extras.isEmpty()) "" else "/" + extras.joinToString("&")
        val url = "${catalog.getString("base")}/catalog/$type/${catalog.getString("remoteId")}$suffix.json"
        return client.cached("discover-page:$url", 600_000) {
            val metas = client.getJson(url).optJSONArray("metas") ?: JSONArray()
            val items = (0 until metas.length()).map { metas.getJSONObject(it) }
                .filter { Regex("^[A-Za-z0-9_.:-]{1,160}$").matches(it.optString("id")) }
                .map {
                    val item = preview(it, type)
                    if (type !in setOf("movie", "series") || !Regex("^tt\\d+$").matches(it.optString("id"))) item.put("providerCatalog", id)
                    item
                }
            JSONObject().put("items", JSONArray(items))
                .put("nextSkip", if (catalog.optBoolean("canPage") && metas.length() > 0 && offset + metas.length() <= 10_000) offset + metas.length() else JSONObject.NULL)
        }
    }

    fun providerStreams(type: String, catalogId: String, id: String): JSONObject {
        if (!Regex("^[A-Za-z0-9_.:-]{1,160}$").matches(id)) throw ApiError(400, "Invalid catalog title.")
        val catalog = availableCatalogs().firstOrNull { it.optString("type") == type && it.optString("id") == catalogId }
            ?: throw ApiError(404, "This provider catalog is unavailable.")
        return streams(type, id, online = true, manifests = (listOf(catalog.getString("manifest")) + cfg.sourceAddons).distinct())
    }

    // Upcoming episodes from saved series, with metadata fetched in parallel.
    fun calendar(): JSONArray {
        val followed = history?.all()?.values.orEmpty().filter { !it.optBoolean("removed") && it.optString("type") == "series" }
        val pool = java.util.concurrent.Executors.newFixedThreadPool(6)
        val since = java.time.Instant.now().minusSeconds(86_400 * 2)
        val until = since.plusSeconds(86_400 * 62)
        try {
            val tasks = followed.map { series -> java.util.concurrent.Callable {
                val id = series.optString("_id")
                val videos = runCatching { client.meta("series", id)?.optJSONArray("videos") }.getOrNull() ?: JSONArray()
                (0 until videos.length()).mapNotNull { i ->
                    val episode = videos.optJSONObject(i) ?: return@mapNotNull null
                    val date = episode.str("released")?.let { runCatching { java.time.Instant.parse(it) }.getOrNull() } ?: return@mapNotNull null
                    if (date < since || date > until) return@mapNotNull null
                    val season = episode.optInt("season", -1)
                    val number = episode.optInt("episode", episode.optInt("number", -1))
                    if (season < 1 || number < 1) return@mapNotNull null
                    JSONObject().put("id", "$id:$season:$number").put("showId", id)
                        .put("show", series.optString("name")).put("title", episode.optString("name", "Episode $number"))
                        .put("code", U.epCode(season, number)).put("release", date.toEpochMilli())
                }
            } }
            return JSONArray(pool.invokeAll(tasks, 30, java.util.concurrent.TimeUnit.SECONDS)
                .flatMap { runCatching { it.get() }.getOrDefault(emptyList()) }.sortedBy { it.optLong("release") })
        } finally {
            pool.shutdownNow()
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

    /** Cast / directors / writers from the addon meta: rich entries (with photos) when present, else plain names. */
    private fun people(meta: JSONObject?, key: String, extra: String): JSONArray {
        val out = JSONArray()
        val rich = meta?.optJSONObject("app_extras")?.optJSONArray(extra)
        if (rich != null) for (i in 0 until minOf(rich.length(), 20)) {
            val p = rich.optJSONObject(i) ?: continue
            val name = p.str("name") ?: continue
            out.put(JSONObject().put("name", name).put("role", p.str("character") ?: JSONObject.NULL).put("photo", p.str("photo") ?: JSONObject.NULL))
        }
        if (out.length() > 0) return out
        val plain = meta?.optJSONArray(key) ?: return out
        for (i in 0 until minOf(plain.length(), 20)) { val n = plain.optString(i); if (n.isNotBlank()) out.put(JSONObject().put("name", n)) }
        return out
    }

    /** YouTube id of the title's trailer (Cinemeta `trailers[].source`, or `trailerStreams[].ytId`). */
    private fun trailerId(meta: JSONObject?): String? {
        val ok = Regex("^[A-Za-z0-9_-]{6,20}$")
        val a = meta?.optJSONArray("trailers")
        if (a != null) for (i in 0 until a.length()) { val s = a.optJSONObject(i)?.str("source"); if (s != null && ok.matches(s)) return s }
        val t = meta?.optJSONArray("trailerStreams")
        if (t != null) for (i in 0 until t.length()) { val s = t.optJSONObject(i)?.str("ytId"); if (s != null && ok.matches(s)) return s }
        return null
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
            .put("saved", history?.all()?.get(id)?.optBoolean("removed") == false)
            .put("canDismiss", history?.let { it.lastWatched(id) > 0 && !it.isDismissed(id) } == true)
            .put("poster", meta?.str("poster") ?: (if (local != null) "/art/$id/poster.jpg" else JSONObject.NULL))
            .put("background", meta?.str("background") ?: (if (local != null) "/art/$id/background.jpg" else JSONObject.NULL))
            .put("logo", meta?.str("logo") ?: JSONObject.NULL)
            .put("cast", people(meta, "cast", "cast")).put("director", people(meta, "director", "directors"))
            .put("writers", people(meta, "writer", "writers")).put("trailer", trailerId(meta) ?: JSONObject.NULL)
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
                        .put("added", it.str("_ctime") ?: "").put("inLibrary", !it.optBoolean("removed")).put("dismissed", h.isDismissed(id))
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

    /**
     * Prepare for a trip: the next [episodes] episodes of every series in Continue watching, and movies in progress,
     * limited to the [titles] most recently watched.
     */
    fun prepareTrip(episodes: Int, titles: Int): JSONObject {
        val items = continueWatching()
        var series = 0; var movies = 0; var queued = 0
        for (i in 0 until minOf(items.length(), titles.coerceIn(1, 30))) {
            val m = items.optJSONObject(i) ?: continue
            when (m.optString("type")) {
                "series" -> { series++; queued += runCatching { downloadNext(m.optString("id"), episodes).optInt("queued") }.getOrDefault(0) }
                "movie" -> if (m.optJSONObject("download")?.optString("state") in setOf(null, "none", "error")) {
                    movies++; queued++
                    val id = m.optString("id")
                    Thread { runCatching { downloadAuto("movie", id) }.onFailure { dl.notice("${m.optString("name")}: ${it.message}") } }.start()
                }
            }
        }
        return JSONObject().put("queued", queued).put("series", series).put("movies", movies)
    }

    /** "Continue watching": movies in progress and series with an unwatched next episode, most recent first. */
    fun continueWatching(): JSONArray {
        val h = history ?: return JSONArray()
        val items = h.all(force = true).values.filter { !it.optBoolean("removed") || it.optJSONObject("state")?.str("lastWatched") != null }
            .filter { h.lastWatched(it.optString("_id")) > 0 && !h.isDismissed(it.optString("_id")) }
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

    private val ladder = StreamRank.LADDER

    private val streamCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, JSONObject>>()
    private val streamFlight = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.FutureTask<JSONObject>>()

    /** Online stream lists are kept for 3 minutes and shared between simultaneous callers, so a prefetch makes Play now instant. */
    fun streamsCached(type: String, sid: String, online: Boolean, fast: Boolean): JSONObject {
        if (!online) return streams(type, sid, false)
        val key = "$type|$sid|$fast"
        streamCache[key]?.let { if (System.currentTimeMillis() - it.first < 180_000) return it.second }
        var mine = false
        val task = streamFlight.computeIfAbsent(key) { mine = true; java.util.concurrent.FutureTask { streams(type, sid, true, fast = fast) } }
        if (mine) task.run()
        try {
            val result = task.get()
            if ((result.optJSONArray("streams")?.length() ?: 0) > 0) {
                if (streamCache.size > 24) streamCache.clear()
                streamCache[key] = System.currentTimeMillis() to result
            }
            return result
        } catch (e: java.util.concurrent.ExecutionException) {
            throw (e.cause ?: e)
        } finally {
            if (mine) streamFlight.remove(key)
        }
    }

    private fun awaitAddons(pairs: List<Pair<Thread, Array<Any?>>>, early: Boolean): List<Any?> {
        val started = System.currentTimeMillis()
        var firstAt = 0L
        while (pairs.any { it.first.isAlive }) {
            val now = System.currentTimeMillis()
            if (early) {
                // Play now: do not wait for the slowest add-on. Go once one add-on has links and the rest had a short grace period.
                if (firstAt == 0L && pairs.any { p -> !p.first.isAlive && (p.second[0] as? Triple<*, *, *>)?.third.let { it is List<*> && it.isNotEmpty() } }) firstAt = now
                if (firstAt > 0 && now - firstAt > 2_500) break
                if (now - started > 12_000) break
            }
            Thread.sleep(40)
        }
        return pairs.map { p -> if (p.first.isAlive) null else p.second[0] }
    }

    fun streams(type: String, sid: String, online: Boolean = false, manifests: List<String> = cfg.sourceAddons.toList(), fast: Boolean = false): JSONObject {
        if (manifests.isEmpty()) throw ApiError(400, "No download source yet — sign in with Stremio in Settings › Stremio account & sources.")
        val out = mutableListOf<JSONObject>(); val errors = JSONArray()
        var i = 0
        // 3.0: the OpenSubtitles list for this title, fetched alongside the streams, so each stream can be scored
        // by whether a subtitle in your language was made for that release.
        val catalog = arrayOfNulls<List<JSONObject>>(1)
        val catThread = Thread { catalog[0] = runCatching { Core.subs.catalog(type, sid) }.getOrNull() }.also { it.start() }
        val results = manifests.map { m ->
            val th = arrayOfNulls<Any>(1)
            val t = Thread {
                th[0] = try {
                    val man = client.manifest(m)
                    val name = man.optString("name", U.redact(m))
                    if (!servesStreams(man, type, sid)) null
                    else {
                        val all = client.streams(m, type, sid)
                        val direct = all.filter {
                            if (online) Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(it.optString("url"))
                            else U.isDownloadable(it)
                        }
                        if (all.isNotEmpty() && direct.isEmpty()) synchronized(errors) { errors.put("$name: ${whyNotDirect(all)}") }
                        Triple(m, name, direct)
                    }
                } catch (e: Exception) {
                    val name = runCatching { client.manifest(m).optString("name") }.getOrNull()?.ifEmpty { null } ?: U.redact(m)
                    Exception("$name: ${e.message ?: e.javaClass.simpleName}")
                }
            }
            t.start(); t to th
        }.let { pairs -> awaitAddons(pairs, fast && online) }
        catThread.join(if (fast && online) 1_500L else 15_000L)
        val wanted = cfg.subtitleLangs.toSet()
        fun subList(pred: (String) -> Boolean) = (catalog[0] ?: emptyList()).filter { pred(U.normLang(it.optString("lang"))) }.map {
            Triple(listOf(it.optString("movieReleaseName"), it.optString("subtitleFileName")).filter { n -> n.isNotBlank() }.joinToString(" "),
                it.optInt("fpsMilli", 0).takeIf { f -> f > 0 }?.let { f -> f / 1000.0 }, it.optString("m") == "h")
        }
        val wantedSubs = subList { it in wanted }
        val englishSubs = subList { it == "eng" }
        val caps = DeviceProbe.caps(Core.app)
        // downloads: one file may take ~35% of the free space (a movie) or ~10% (an episode)
        val free = runCatching { android.os.StatFs(cfg.downloadDir.apply { mkdirs() }.absolutePath).availableBytes }.getOrNull()
        val budget = if (online || free == null) null else (free * (if (type == "movie") 0.35 else 0.10)).toLong()
        for (r in results) {
            if (r == null) continue
            if (r is Exception) { errors.put(r.message); continue }
            @Suppress("UNCHECKED_CAST") val t3 = r as Triple<String, String, List<JSONObject>>
            val (m, name, list) = t3
            // Add-ons like AIOStreams return their results best-first and can send over a thousand; ranking them all
            // took ~20 s on the TV boxes. Only the add-on's top results are ranked here, and the best 20 are kept.
            for (s in list.take(STREAMS_RANKED_PER_SOURCE)) {
                val label = U.labelOf(s); val tok = U.qualityTokens(label)
                val res = ladder.firstOrNull { it in tok }
                val hevc = "hevc" in tok || "av1" in tok
                val hints = s.optJSONObject("behaviorHints")
                val size = hints?.optLong("videoSize")?.takeIf { it > 0 } ?: U.parseSize(label)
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
                val filename = hints?.str("filename")
                val stremRel = Release.parse(listOfNotNull(filename, label).joinToString(" "))
                val ranked = StreamRank.score(StreamRank.Input(label, filename, tok, res, size, i,
                    wantedSubMatch = if (wantedSubs.isEmpty()) null else StreamRank.bestMatch(stremRel, wantedSubs),
                    englishSubMatch = if (englishSubs.isEmpty()) null else StreamRank.bestMatch(stremRel, englishSubs),
                    isMovie = type == "movie", budget = budget), caps,
                    // streaming: no storage involved, so always the best this device can show; the quality setting is for downloads
                    if (online) "auto" else cfg.quality, cfg.preferCompatible)
                val cid = cands.create(s, type, sid, m, name)
                out += JSONObject().put("cid", cid).put("source", name).put("name", s.optString("name").replace(Regex("\\s*\\n\\s*"), " "))
                    .put("title", s.optString("title", s.optString("description"))).put("label", label)
                    .put("res", res ?: JSONObject.NULL).put("size", size ?: JSONObject.NULL).put("hevc", hevc)
                    .put("hdr", "hdr" in tok || "dv" in tok).put("dolbyVision", "dv" in tok).put("remux", "remux" in tok)
                    .put("audio", JSONArray(audio.map { AudioLanguages.display(it) }))
                    .put("audioRank", audioRank)
                    .put("audioAllowed", audio.isEmpty() || audio.any { it in allowed })
                    .put("sourceType", StreamRank.sourceScore(ranked.release).second ?: JSONObject.NULL)
                    .put("why", JSONArray(ranked.why))
                    .put("subFit", ranked.why.firstOrNull { it.contains("subtitle") } ?: JSONObject.NULL)
                    .put("score", ranked.score).also { i++ }
            }
        }
        val preferred = if (online) OnlinePlayback.preferredSource(type, sid) else null
        val options = out.distinctBy { it.getString("cid") }
        // Learned on this device: sources that start fast and don't stall move up, ones that failed move down.
        if (online) for (o in options) {
            val (bonus, why) = StreamStats.adjustment(cands.get(o.getString("cid")))
            if (bonus != 0.0) {
                o.put("score", o.getDouble("score") + bonus)
                why?.let { o.getJSONArray("why").put(it) }
            }
        }
        val ranked = options.sortedWith(compareByDescending<JSONObject> { it.optInt("audioRank") }
            .thenByDescending { preferred != null && candidateSource(it) == preferred }
            .thenByDescending { it.getDouble("score") })
        ranked.firstOrNull { it.optBoolean("audioAllowed") || type !in setOf("movie", "series") }
            ?.put("recommended", true)
        val kept = ranked.take(STREAMS_KEPT).let { top -> if (top.none { it.optBoolean("recommended") }) top + ranked.filter { it.optBoolean("recommended") } else top }
        return JSONObject().put("streams", JSONArray(kept)).put("errors", errors)
            .put("audioPolicy", AudioLanguages.allowed(cfg.audioLanguage).joinToString(" or ") { AudioLanguages.display(it) })
    }

    private fun candidateSource(option: JSONObject) =
        cands.get(option.getString("cid"))?.str("sourceManifest")?.let(OnlinePlayback::sourceKey)

    /** Only ask addons that actually serve streams for this type (e.g. not a subtitle addon with a helper stream resource). */
    private fun servesStreams(man: JSONObject, type: String, sid: String): Boolean {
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
                if (pre != null && (0 until pre.length()).none { sid.startsWith(pre.optString(it)) }) ok = false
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
        val alts = JSONArray()
        for (i in 0 until list.length()) { val o = list.getJSONObject(i); if (o.getString("cid") != best.getString("cid") && o.optBoolean("audioAllowed")) alts.put(o.getString("cid")) }
        val chosen = JSONObject(cands.get(best.getString("cid"))!!.toString()).put("alts", alts)
        val already = dl.enqueue(chosen)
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

    companion object {
        /** Results ranked per add-on, and streams kept after ranking (choose-a-stream list and automatic picks). */
        const val STREAMS_RANKED_PER_SOURCE = 80
        const val STREAMS_KEPT = 20
    }
}
