package gr.fletouris.nemesis

import org.json.JSONArray
import org.json.JSONObject

class ApiError(val status: Int, msg: String) : Exception(msg)

/** Discover rows, search, title pages with per-episode download state, streams + auto quality. */
class Browse(private val cfg: Config, private val client: AddonClient, private val library: Library,
             private val cands: Candidates, private val dl: Downloader, private val genres: Genres) {
    var history: History? = null

    private fun preview(m: JSONObject, type: String) = JSONObject().put("id", m.optString("id")).put("type", type)
        .put("name", m.optString("name")).put("poster", m.str("poster") ?: JSONObject.NULL).put("year", U.yearOf(m))
        .put("rating", m.str("imdbRating") ?: JSONObject.NULL)
        .put("episodes", m.optInt("episodes").takeIf { it > 0 } ?: JSONObject.NULL)

    fun discover(): JSONArray = client.cached("discover:${client.metadata.cacheKey()}", 3_600_000) {
        val rows = listOf(
            EmbeddedMetadata.POPULAR.copy(type = "series"),
            EmbeddedMetadata.POPULAR,
            client.metadata.rankedCatalog("series"),
            client.metadata.rankedCatalog("movie"),
        )
        val workers = java.util.concurrent.Executors.newFixedThreadPool(5)
        val tasks = rows.map { catalog -> java.util.concurrent.Callable {
            val type = catalog.type
            fun load(source: EmbeddedMetadata.Catalog) =
                runCatching { client.metadata.page(source, "", 0).items }.getOrDefault(emptyList())
            val primary = load(catalog)
            val fallback = EmbeddedMetadata.RATED.copy(type = type)
            val source = if (primary.isEmpty() && catalog.id == "tmdb.top_rated") fallback else catalog
            val items = (if (source == catalog) primary else load(source)).take(24).mapIndexed { i, meta ->
                preview(meta, source.type).apply {
                    if (i == 0) put("background", meta.str("background")).put("description", meta.str("description"))
                }
            }
            val suffix = if (type == "movie") "movies" else "series"
            val label = if (source.id == "rated") "${suffix.replaceFirstChar(Char::uppercase)} rated 7.5+" else "${source.name} $suffix"
            JSONObject().put("title", label).put("items", JSONArray(items)).takeIf { items.isNotEmpty() }
        } }
        val minis = java.util.concurrent.Callable {
            if (cfg.tmdbKey != null) runCatching {
                val mini = EmbeddedMetadata.MINISERIES
                client.metadata.page(mini, mini.options.first(), 0).items
                    .take(24).map { preview(it, "series") }
            }.getOrNull()?.takeIf { it.isNotEmpty() }?.let {
                JSONObject().put("title", EmbeddedMetadata.MINISERIES.name).put("items", JSONArray(it))
            } else null
        }
        val loaded = try {
            workers.invokeAll(listOf(tasks.first(), minis) + tasks.drop(1), 20, java.util.concurrent.TimeUnit.SECONDS)
                .mapNotNull { runCatching { it.get() }.getOrNull() }
        } finally {
            workers.shutdownNow()
        }
        val out = JSONArray(loaded)
        if (out.length() == 0) throw ApiError(503, "offline")
        out
    }

    fun discoverFilters(): JSONArray = JSONArray(client.metadata.catalogs().map { it.json() })

    fun discoverPage(
        type: String, id: String, filter: String, skip: Int,
        discoverFilters: EmbeddedMetadata.DiscoverFilters = EmbeddedMetadata.DiscoverFilters(),
        detail: Boolean = false,
    ): JSONObject {
        val catalog = client.metadata.catalogs(type).firstOrNull { it.id == id }
            ?: throw ApiError(400, "Choose an available catalog.")
        if ((filter.isEmpty() && catalog.required) || (filter.isNotEmpty() && filter !in catalog.options)) {
            throw ApiError(400, "Choose an available catalog filter.")
        }
        val offset = skip.coerceIn(0, 10_000)
        val page = client.cached("discover-page:${client.metadata.cacheKey()}:$type:$id:$filter:$offset:$discoverFilters", 300_000) {
            val page = client.metadata.page(catalog, filter, offset, discoverFilters)
            val items = page.items.filter { IMDB_TITLE.matches(it.optString("id")) }.map {
                Personalization.addFacts(
                    preview(it, it.optString("type").takeIf { kind -> kind == "movie" || kind == "series" } ?: type), it)
            }
            JSONObject().put("items", JSONArray(items)).put("nextSkip", page.nextSkip ?: JSONObject.NULL)
        }
        // Watch history changes independently of the catalog, so it is applied to a copy of the cached page.
        return personalize(JSONObject(page.toString()), detail)
    }

    private fun personalize(page: JSONObject, detail: Boolean): JSONObject {
        val array = page.getJSONArray("items")
        val cards = (0 until array.length()).map { array.getJSONObject(it) }
        if (detail) addSeasons(cards.filter { it.optString("type") == "series" && !it.has("seasons") })
        val h = history
        if (h == null || !Core.account.signedIn) return page.put("history", "signedOut")
        val items = h.all()
        val account = Core.account.accountId
        val finished = account?.let { loadAccountCards(it) }?.items.orEmpty()
            .filter { it.optString("status") == "watched" }.map { it.optString("id") }.toSet()
        fun complete(id: String, item: JSONObject) = if (item.optString("type") == "movie") {
            h.movieStatus(id, item)?.optString("status") == "watched"
        } else id in finished || item.optJSONObject("state")?.optBoolean("seriesComplete") == true
        val seeds = tasteSeeds(h, items, ::complete)
        for (card in cards) {
            val id = card.optString("id")
            card.put("watched", items[id]?.let { complete(id, it) }
                ?: (card.optString("type") == "movie" && h.movieStatus(id, null)?.optString("status") == "watched"))
            val match = Personalization.match(id, Personalization.genresOf(card), seeds)
            card.put("score", match.score)
            if (match.score > 0) card.put("similarTo", match.title).put("sharedGenres", JSONArray(match.genres))
        }
        return page.put("history", if (seeds.isEmpty()) "none" else "ok")
    }

    /** What the profile finished recently (a series counts once any episode is finished), newest first. */
    private fun tasteSeeds(
        h: History, items: Map<String, JSONObject>, complete: (String, JSONObject) -> Boolean,
    ): List<Personalization.Seed> {
        val recent = items.entries.filter { (id, item) ->
            val state = item.optJSONObject("state")
            when (item.optString("type")) {
                "movie" -> complete(id, item)
                "series" -> complete(id, item) || state?.str("watched") != null ||
                    (state?.optInt("timesWatched") ?: 0) > 0 || state?.optInt("flaggedWatched") == 1
                else -> false
            }
        }.sortedByDescending { h.lastWatched(it.value) }.take(Personalization.SEEDS)
        val tasks = recent.map { (id, item) -> java.util.concurrent.Callable {
            Personalization.Seed(id, item.optString("name"), genres.of(item.optString("type"), id))
        } }
        return detailPool.invokeAll(tasks, 10, java.util.concurrent.TimeUnit.SECONDS)
            .mapNotNull { runCatching { it.get() }.getOrNull() }.filter { it.genres.isNotEmpty() }
    }

    /** Season counts need each series' full record, so they are fetched only while that filter is on. */
    private fun addSeasons(cards: List<JSONObject>) {
        val tasks = cards.map { card -> java.util.concurrent.Callable {
            card to client.metadata.cinemetaMeta("series", card.optString("id"))?.let { Personalization.seasons(it) }
        } }
        detailPool.invokeAll(tasks, 15, java.util.concurrent.TimeUnit.SECONDS).forEach { future ->
            runCatching { future.get() }.getOrNull()?.let { (card, count) -> if (count != null) card.put("seasons", count) }
        }
    }

    private val detailPool = java.util.concurrent.Executors.newFixedThreadPool(6)

    // ------------------------------------------------------------ Instant availability
    // Discover titles are checked against your stream providers: "instant" means at least one provider returns a
    // direct link that it marks as cached by your debrid service (⚡, [RD+] …), the same test as the "cached only"
    // stream rule. Verdicts are kept on the device: instant for 3 days,
    // not instant for 12 hours, so a title that gets cached later shows up again.
    private val instantFile by lazy { java.io.File(Core.app.filesDir, "instant-availability.json") }
    private val instantVerdicts by lazy {
        java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Boolean>>().also { map ->
            runCatching {
                val j = JSONObject(instantFile.readText())
                for (k in j.keys()) j.optJSONArray(k)?.let { map[k] = it.getLong(0) to it.getBoolean(1) }
            }
        }
    }
    private val instantPool = java.util.concurrent.Executors.newFixedThreadPool(4)

    fun instantAvailability(type: String, ids: List<String>): JSONObject {
        val providers = cfg.streamProviders
        val out = JSONObject()
        if (providers.isEmpty()) return out.put("providers", false).put("items", JSONObject())
        val scope = "v4-" + providers.map(OnlinePlayback::sourceKey).sorted().joinToString("|").hashCode().toString(16)
        val now = System.currentTimeMillis()
        fun key(id: String) = "$scope:$type:$id"
        fun fresh(id: String) = instantVerdicts[key(id)]?.takeIf { (at, ok) -> now - at < if (ok) 3 * 86_400_000L else 43_200_000L }
        val todo = ids.filter { fresh(it) == null }
        if (todo.isNotEmpty()) {
            val tasks = todo.map { id -> java.util.concurrent.Callable { id to probeInstant(type, id, providers) } }
            instantPool.invokeAll(tasks, 25, java.util.concurrent.TimeUnit.SECONDS).forEach { f ->
                runCatching { f.get() }.getOrNull()?.let { (id, ok) -> if (ok != null) instantVerdicts[key(id)] = now to ok }
            }
            saveInstant()
        }
        val items = JSONObject()
        for (id in ids) items.put(id, fresh(id)?.second ?: JSONObject.NULL)
        return out.put("providers", true).put("items", items)
    }

    /**
     * true: a cached link exists; false: providers answered without one; null: no provider could be asked.
     * A series counts as instant when its first episode or the first episode of its latest released season is: long
     * running shows often have only their recent seasons cached.
     */
    private fun probeInstant(type: String, id: String, providers: List<String>): Boolean? {
        if (type != "series") return probeInstantId(type, id, providers)
        val first = probeInstantId(type, "$id:1:1", providers)
        if (first == true) return true
        val latest = runCatching {
            val videos = client.meta("series", id)?.optJSONArray("videos") ?: JSONArray()
            val now = System.currentTimeMillis()
            (0 until videos.length()).mapNotNull { videos.optJSONObject(it) }.filter { v ->
                v.optInt("season", 0) > 1 && v.str("released")?.let { r ->
                    runCatching { java.time.Instant.parse(r).toEpochMilli() < now }.getOrDefault(false)
                } == true
            }.minWithOrNull(compareByDescending<JSONObject> { it.optInt("season") }
                .thenBy { if (it.has("episode")) it.optInt("episode") else it.optInt("number") })
        }.getOrNull() ?: return first
        val episode = if (latest.has("episode")) latest.optInt("episode") else latest.optInt("number")
        if (episode < 1) return first
        return probeInstantId(type, "$id:${latest.optInt("season")}:$episode", providers) ?: first
    }

    private fun probeInstantId(type: String, sid: String, providers: List<String>): Boolean? {
        var answered = false
        for (m in providers) {
            val man = client.manifest(m)
            if (man.has("_error") || EmbeddedStreams.isWrapper(man) || !servesStreams(man, type, sid)) continue
            val list = runCatching {
                val a = client.sourceJson("${client.base(m)}/stream/$type/$sid.json", 15_000).optJSONArray("streams") ?: JSONArray()
                (0 until a.length()).mapNotNull { a.optJSONObject(it) }
            }.getOrNull() ?: continue
            answered = true
            val direct = list.filter {
                Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(it.optString("url")) && !EmbeddedStreams.isLegacyUrl(it.optString("url"))
            }
            // The same test as the "cached only" stream rule: links marked cached (⚡, Meteor's 🌩️, [RD+] …). Meteor's
            // 🌩️ links were checked: AllDebrid serves the file at once (uncached results come as browser links).
            if (direct.any { CACHED_STREAM.containsMatchIn(U.labelOf(it)) }) return true
        }
        return if (answered) false else null
    }

    @Synchronized private fun saveInstant() = runCatching {
        val cutoff = System.currentTimeMillis() - 3 * 86_400_000L
        val keep = instantVerdicts.entries.filter { it.value.first > cutoff }.sortedByDescending { it.value.first }.take(4000)
        val j = JSONObject()
        for ((k, v) in keep) j.put(k, JSONArray().put(v.first).put(v.second))
        val tmp = java.io.File(instantFile.path + ".tmp")
        tmp.writeText(j.toString())
        tmp.renameTo(instantFile)
    }

    // Upcoming episodes from saved series, with metadata fetched in parallel.
    fun calendar(): JSONArray {
        // The AtlasMedia Server's calendar (TMDB air dates, already-watched episodes left out) when it has one.
        Core.nemesis.calendar(60)?.let { return it }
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
        return client.cached("search:${client.metadata.cacheKey()}:${query.lowercase()}", 600_000) {
            fun one(type: String) = runCatching {
                client.metadata.search(type, query).map { preview(it, type) }
            }.getOrDefault(emptyList())
            val movies = one("movie"); val series = one("series")
            val out = JSONArray()
            for (i in 0 until maxOf(movies.size, series.size)) { series.getOrNull(i)?.let { out.put(it) }; movies.getOrNull(i)?.let { out.put(it) } }
            out
        }
    }

    fun stateFor(mediaId: String): JSONObject {
        library.find(mediaId)?.let { return JSONObject().put("state", "downloaded").put("size", it.size) }
        dl.activeFor(mediaId)?.let { j ->
            val st = when (j.status) { "paused" -> "paused"; "queued" -> "queued"; else -> "downloading" }
            return JSONObject().put("state", st).put("pct", if (j.total > 0) (j.bytes * 100 / j.total).toInt() else 0).put("jobId", j.id)
        }
        dl.failedFor(mediaId)?.let { return JSONObject().put("state", "error").put("error", it.j.optString("error")).put("jobId", it.id) }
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

    fun title(type: String, id: String, summary: Boolean = false): JSONObject {
        val meta = runCatching {
            if (summary) client.metadata.cinemetaMeta(type, id) else client.meta(type, id)
        }.getOrNull()
        val local = library.title(id)
        if (meta == null && local == null) throw ApiError(503, "You seem to be offline, and this title is not downloaded.")
        val inf = local?.info ?: JSONObject()
        val titleGenres = meta?.optJSONArray("genres") ?: inf.optJSONArray("genres") ?: JSONArray()
        val genreNames = List(titleGenres.length()) { titleGenres.optString(it) }
        val out = JSONObject().put("id", id).put("type", type).put("online", meta != null)
            .put("name", meta?.str("name") ?: inf.optString("name", id))
            .put("year", U.yearOf(meta).ifEmpty { inf.optString("year") })
            .put("description", meta?.str("description") ?: inf.optString("description"))
            .put("genres", titleGenres)
            .put("categories", JSONArray(Categories.forTitle(id, meta?.str("name") ?: inf.optString("name", id), genreNames)))
            .put("runtime", meta?.str("runtime") ?: inf.optString("runtime"))
            .put("rating", meta?.str("imdbRating") ?: inf.optString("imdbRating"))
            .put("saved", history?.all()?.get(id)?.optBoolean("removed") == false)
            .put("canDismiss", history?.let { it.lastWatched(id) > 0 && !it.isDismissed(id) } == true)
            .put("poster", meta?.str("poster") ?: (if (local != null) "/art/$id/poster.jpg" else JSONObject.NULL))
            .put("background", meta?.str("background") ?: (if (local != null) "/art/$id/background.jpg" else JSONObject.NULL))
            .put("logo", meta?.str("logo") ?: JSONObject.NULL)
            .put("trailer", trailerId(meta) ?: JSONObject.NULL)
        // Full cast with photos and characters from TMDB when a key is set; otherwise Cinemeta's names
        val credits = if (!summary && meta != null) client.metadata.credits(type, id) else null
        out.put("cast", credits?.optJSONArray("cast")?.takeIf { it.length() > 0 } ?: people(meta, "cast", "cast"))
            .put("director", credits?.optJSONArray("directors")?.takeIf { it.length() > 0 } ?: people(meta, "director", "directors"))
            .put("writers", credits?.optJSONArray("writers")?.takeIf { it.length() > 0 } ?: people(meta, "writer", "writers"))
            .put("creators", type == "series" && credits?.optJSONArray("directors")?.length()?.let { it > 0 } == true)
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

    /** Whole account library with watched/unwatched counts, next episode and download state (Library tab). */
    private fun libraryCard(item: JSONObject, history: History, fetchGenres: Boolean = true): JSONObject {
        val id = item.optString("_id")
        val type = item.optString("type")
        val state = item.optJSONObject("state")
        val status = if (type == "movie") history.movieStatus(id, item) else null
        val stored = item.optJSONArray("genres")
        val list = if (stored != null && stored.length() > 0) List(stored.length()) { stored.optString(it) }
            else genres.of(type, id, fetchGenres)
        return JSONObject().put("id", id).put("type", type).put("name", item.optString("name"))
            .put("category", genres.category(type, list)).put("genres", JSONArray(list))
            .put("categories", JSONArray(Categories.forTitle(id, item.optString("name"), list)))
            .put("poster", item.str("poster") ?: JSONObject.NULL).put("lastWatched", history.lastWatched(item))
            .put("added", item.str("_ctime") ?: "").put("inLibrary", !item.optBoolean("removed"))
            .put("dismissed", history.isDismissed(id)).put("timesWatched", state?.optInt("timesWatched") ?: 0)
            .put("status", status?.optString("status") ?: when {
                type != "series" -> "new"
                state?.optBoolean("seriesComplete") == true -> "watched"
                history.lastWatched(item) > 0 -> "progress"
                else -> "new"
            })
            .put("pct", status?.optInt("pct") ?: 0).put("download", stateFor(id))
    }

    fun accountLibraryPreview(): JSONArray {
        val h = history ?: return JSONArray()
        if (!Core.account.signedIn) return JSONArray()
        val items = h.displayItems()
        return JSONArray(items.values.asSequence().filter { it.optString("type") in setOf("movie", "series") }
            .filter { !it.optBoolean("removed") || h.lastWatched(it) > 0 }
            .map { libraryCard(it, h, fetchGenres = false) }.sortedByDescending { it.optLong("lastWatched") }.toList())
    }

    // A live event needs the new history, not every series' episode list.
    private val libraryLock = Any()
    fun refreshHistory() {
        val h = history ?: return
        val before = h.revision()
        h.all(force = true)
        if (h.revision() != before) invalidateHistory()
    }

    fun invalidateHistory() {
        val account = Core.account.accountId ?: return
        synchronized(libraryLock) {
            client.invalidate("account-library:${OnlinePlayback.sourceKey(account)}")
        }
    }

    private val accountCardsFile by lazy { java.io.File(Core.app.filesDir, "data/account-library.json") }
    private data class CachedCards(val fingerprint: Int, val items: List<JSONObject>, val byId: Map<String, JSONObject>)

    private fun loadAccountCards(account: String): CachedCards? = synchronized(libraryLock) {
        val j = U.readJson(accountCardsFile) ?: return null
        if (j.optString("account") != account) return null
        val a = j.optJSONArray("items") ?: return null
        val list = (0 until a.length()).mapNotNull { a.optJSONObject(it) }
        CachedCards(j.optInt("fingerprint", -1), list, list.associateBy { it.optString("id") })
    }

    private fun saveAccountCards(account: String, fingerprint: Int, items: JSONArray) = synchronized(libraryLock) {
        runCatching { U.writeAtomic(accountCardsFile, JSONObject().put("account", account).put("fingerprint", fingerprint)
            .put("at", System.currentTimeMillis()).put("items", items).toString()) }
    }

    private fun mergeCachedCard(card: JSONObject, cached: JSONObject?) {
        if (cached == null) return
        for (key in listOf("total", "watched", "unwatched", "downloaded", "status")) {
            if (cached.has(key)) card.put(key, cached.opt(key))
        }
        cached.optJSONObject("next")?.let { n ->
            val copy = JSONObject(n.toString())
            if (copy.has("id")) copy.put("download", stateFor(copy.optString("id")))
            if (!card.has("next")) card.put("next", copy)
        }
    }

    /** Adds the series' episode counts and next episode from live metadata. Throws when metadata is unavailable. */
    private fun enrichSeriesCard(card: JSONObject, id: String) {
        val t = title("series", id, summary = true)
        val seasons = t.getJSONArray("seasons")
        val eps = (0 until seasons.length()).map { seasons.getJSONObject(it) }.filter { it.getInt("season") > 0 }
            .flatMap { s -> val a = s.getJSONArray("episodes"); (0 until a.length()).map { a.getJSONObject(it) } }
            .filter { !it.optBoolean("upcoming") }
        val watched = eps.count { it.optBoolean("watched") }
        val dlCount = eps.count { it.getJSONObject("download").getString("state") == "downloaded" }
        val next = (t.opt("upNext") as? String)?.let { n -> eps.firstOrNull { it.getString("id") == n } }
            ?: eps.firstOrNull { !it.optBoolean("watched") }
        val unwatchedAfter = eps.size - watched
        card.put("total", eps.size).put("watched", watched).put("unwatched", unwatchedAfter).put("downloaded", dlCount)
            .put("status", when { watched == 0 -> "new"; watched == eps.size -> "watched"; else -> "progress" })
        next?.let { n ->
            val p = U.parseId(n.getString("id"))
            card.put("next", JSONObject().put("id", n.getString("id")).put("code", U.epCode(p.season!!, p.episode!!))
                .put("title", n.optString("title")).put("pct", n.opt("pct") ?: JSONObject.NULL).put("download", n.getJSONObject("download")))
        }
    }

    fun accountLibrary(force: Boolean = false): JSONArray = synchronized(libraryLock) {
        val account = Core.account.accountId ?: return JSONArray()
        val key = "account-library:${OnlinePlayback.sourceKey(account)}"
        if (force) client.invalidate(key)
        return client.cached(key, 120_000) {
        val h = history ?: return@cached JSONArray()
        val synced = h.all(force = force)
        if (h.refreshFailed && synced.isEmpty()) {
            client.invalidate(key)
            throw ApiError(503, "Unable to sync your library. Check the server connection and retry.")
        }
        val cached = loadAccountCards(account)
        val fingerprint = h.fingerprint()
        if (!force && cached != null && cached.fingerprint == fingerprint && cached.byId.isNotEmpty()) {
            // Nothing changed in the library documents: reuse the saved cards (instant and offline-safe),
            // only refreshing the local download state.
            val items = cached.items.map { card ->
                JSONObject(card.toString()).apply {
                    if (optString("type") == "movie") put("download", stateFor(optString("id")))
                    optJSONObject("next")?.let { n -> put("next", JSONObject(n.toString()).put("download", stateFor(n.optString("id")))) }
                }
            }
            return@cached JSONArray(items)
        }
        val cachedCards = cached?.byId.orEmpty()
        val offline = Core.nemesis.offline()
        val items = synced.values
            .filter { !it.optBoolean("removed") || h.lastWatched(it) > 0 }
            .filter { it.optString("type") in setOf("movie", "series") }
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4) { task ->
            Thread(task, "library-details").apply { priority = Thread.MIN_PRIORITY }
        }
        val futures = items.map { it ->
            pool.submit<JSONObject?> {
                val id = it.optString("_id"); val type = it.optString("type")
                val cached = cachedCards[id]
                runCatching {
                    val card = libraryCard(it, h)
                    if (type == "series") {
                        if (!offline) {
                            runCatching { enrichSeriesCard(card, id) }.onFailure { mergeCachedCard(card, cached) }
                        } else mergeCachedCard(card, cached)
                    }
                    card
                }.getOrNull() ?: libraryCard(it, h, fetchGenres = false).also { mergeCachedCard(it, cached) }
            }
        }
        pool.shutdown()
        pool.awaitTermination(15, java.util.concurrent.TimeUnit.SECONDS)
        val out = futures.mapIndexed { index, future ->
            if (future.isDone) runCatching { future.get() }.getOrNull() ?: libraryCard(items[index], h, fetchGenres = false).also { mergeCachedCard(it, cachedCards[items[index].optString("_id")]) }
            else libraryCard(items[index], h, fetchGenres = false).also { mergeCachedCard(it, cachedCards[items[index].optString("_id")]) }
        }
        pool.shutdownNow()
        val sorted = JSONArray(out.sortedByDescending { it.optLong("lastWatched") })
        if (!offline) saveAccountCards(account, fingerprint, sorted)
        sorted
        }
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
        val items = h.all().values.filter { !it.optBoolean("removed") || it.optJSONObject("state")?.str("lastWatched") != null }
            .filter { !h.isShortPlay(it) }
            .filter { h.lastWatched(it.optString("_id")) > 0 && !h.isDismissed(it.optString("_id")) }
            .sortedByDescending { h.lastWatched(it.optString("_id")) }.take(30)
        val res = arrayOfNulls<JSONObject>(items.size)
        val workers = java.util.concurrent.Executors.newFixedThreadPool(4)
        val jobs = items.mapIndexed { i, it ->
            workers.submit {
                res[i] = runCatching {
                    val id = it.optString("_id"); val type = it.optString("type")
                    val card = JSONObject().put("id", id).put("type", type).put("name", it.optString("name"))
                        .put("poster", it.str("poster") ?: JSONObject.NULL).put("lastWatched", h.lastWatched(id))
                    if (type == "movie") {
                        val st = h.movieStatus(id)
                        if (st?.optString("status") == "progress") card.put("label", "${st.optInt("pct")}% watched").put("pct", st.optInt("pct")).put("download", stateFor(id)) else null
                    } else if (type == "series") {
                        val t = title("series", id, summary = true)
                        val next = t.opt("upNext") as? String ?: return@runCatching null
                        val p = U.parseId(next)
                        val seasons = t.getJSONArray("seasons")
                        val ep = (0 until seasons.length()).flatMap { si -> val a = seasons.getJSONObject(si).getJSONArray("episodes"); (0 until a.length()).map { a.getJSONObject(it) } }
                            .firstOrNull { it.getString("id") == next }
                        card.put("next", next).put("label", "Next: ${U.epCode(p.season!!, p.episode!!)}")
                            .put("epTitle", ep?.optString("title") ?: "").put("pct", ep?.opt("pct") ?: JSONObject.NULL).put("download", stateFor(next))
                    } else null
                }.getOrNull()
            }
        }
        workers.shutdown()
        jobs.forEach { it.get() }
        return JSONArray(res.filterNotNull())
    }

    @Volatile private var saverCache: Pair<Long, Pair<String, JSONArray>>? = null

    /**
     * 6.8 screen saver slides: backdrops with a logo and one line each. "smart" puts Continue watching first, then
     * upcoming episodes, then the library; "library" uses saved and downloaded titles only. Kept for 30 minutes.
     */
    fun screenSaverSlides(content: String): JSONArray {
        saverCache?.let { (at, v) -> if (v.first == content && System.currentTimeMillis() - at < 30 * 60_000) return v.second }
        data class Pick(val id: String, val type: String, val name: String, val label: String, val kind: String, val release: Long = 0)
        val picks = LinkedHashMap<String, Pick>()
        fun add(p: Pick) { if (p.id.isNotBlank() && p.type in setOf("movie", "series") && p.id !in picks && picks.size < 30) picks[p.id] = p }
        if (content == "smart") {
            runCatching { continueWatching() }.getOrNull()?.let { a ->
                for (i in 0 until minOf(a.length(), 10)) a.optJSONObject(i)?.let { add(Pick(it.optString("id"), it.optString("type"), it.optString("name"), it.optString("label"), "continue")) }
            }
            val now = System.currentTimeMillis()
            runCatching { calendar() }.getOrNull()?.let { a ->
                for (i in 0 until a.length()) {
                    val e = a.optJSONObject(i) ?: continue
                    val release = e.optLong("release")
                    if (release < now - 86_400_000L || release > now + 8 * 86_400_000L) continue
                    val show = e.optString("showId").ifBlank { e.optString("id").substringBefore(':') }
                    add(Pick(show, "series", e.optString("show"), e.optString("code"), "upcoming", release))
                    if (picks.count { it.value.kind == "upcoming" } >= 6) break
                }
            }
        }
        val saved = history?.all()?.values.orEmpty().filter { !it.optBoolean("removed") }
            .sortedByDescending { history?.lastWatched(it.optString("_id")) ?: 0L }
        val local = runCatching { library.summary() }.getOrNull() ?: JSONArray()
        val libraryPicks = saved.map { Pick(it.optString("_id"), it.optString("type"), it.optString("name"), "", "library") } +
            (0 until local.length()).mapNotNull { local.optJSONObject(it) }.map { Pick(it.optString("id"), it.optString("type"), it.optString("name"), "", "library") }
        libraryPicks.shuffled().forEach(::add)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        val slides = try {
            pool.invokeAll(picks.values.map { p -> java.util.concurrent.Callable {
                runCatching {
                    val t = title(p.type, p.id, summary = true)
                    val bg = t.str("background") ?: return@runCatching null
                    JSONObject().put("id", p.id).put("type", p.type).put("name", t.str("name") ?: p.name)
                        .put("label", p.label).put("kind", p.kind).put("release", p.release)
                        .put("background", bg).put("logo", t.opt("logo") ?: JSONObject.NULL)
                }.getOrNull()
            } }, 40, java.util.concurrent.TimeUnit.SECONDS).mapNotNull { runCatching { it.get() }.getOrNull() }
        } finally { pool.shutdownNow() }
        return JSONArray(slides).also { if (slides.isNotEmpty()) saverCache = System.currentTimeMillis() to (content to it) }
    }

    private val ladder = StreamRank.LADDER

    private val streamCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, JSONObject>>()
    private val streamFlight = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.FutureTask<JSONObject>>()

    /** Online stream lists are kept for 3 minutes and shared between simultaneous callers, so a prefetch makes Play now instant. */
    fun streamsCached(type: String, sid: String, online: Boolean, fast: Boolean): JSONObject {
        if (!online) return streams(type, sid, false)
        val key = "$type|$sid|$fast|${cfg.audioLanguage}|${cfg.streamRules.hashCode()}|${cfg.streamProviders.map(OnlinePlayback::sourceKey)}"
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

    fun streams(type: String, sid: String, online: Boolean = false, fast: Boolean = false): JSONObject {
        val rules = cfg.streamRules
        val allowed = rules.audioLanguages.ifEmpty { AudioLanguages.allowed(cfg.audioLanguage) }
        val manifests = cfg.streamProviders
        if (manifests.isEmpty()) throw ApiError(400, "Add your AIOStreams link in Settings › AtlasMedia Server & stream source.")
        val out = mutableListOf<JSONObject>(); val errors = JSONArray()
        var excludedCount = 0; val excludedReasons = LinkedHashMap<String, Int>()
        val seen = HashSet<Pair<String, String>>()
        var i = 0
        // 3.0: the OpenSubtitles list for this title, fetched alongside the streams, so each stream can be scored
        // by whether a subtitle in your language was made for that release.
        val catalog = arrayOfNulls<List<JSONObject>>(1)
        val catThread = Thread { catalog[0] = runCatching { Core.subs.catalog(type, sid) }.getOrNull() }.also { it.start() }
        // What the title is (years, country, genres), to leave out streams of another title with the same name.
        val known = arrayOfNulls<StreamIdentity>(1)
        val identityThread = Thread {
            if (sid.startsWith("tt")) known[0] = runCatching {
                StreamIdentity.from(type, sid, client.metadata.cinemetaMeta(type, sid.substringBefore(':')))
            }.getOrNull()
        }.also { it.start() }
        val results = manifests.map { m ->
            val th = arrayOfNulls<Any>(1)
            val t = Thread {
                th[0] = try {
                    val man = client.manifest(m)
                    val name = man.optString("name", U.redact(m))
                    if (man.has("_error")) throw ApiError(502, "Provider could not be reached.")
                    if (EmbeddedStreams.isWrapper(man)) throw ApiError(400, "Metadata and subtitle wrappers serve no streams: add a stream add-on instead.")
                    if (!servesStreams(man, type, sid)) null
                    else {
                        val all = client.streams(m, type, sid)
                        val direct = all.filter {
                            if (EmbeddedStreams.isLegacyUrl(it.optString("url"))) false
                            else if (online) Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(it.optString("url"))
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
        identityThread.join(if (fast && online) 1_500L else 8_000L)
        val identity = known[0]
        var otherTitles = 0
        val wanted = setOf(cfg.subtitleLanguage)
        fun subList(pred: (String) -> Boolean) = (catalog[0] ?: emptyList()).filter { pred(U.normLang(it.optString("lang"))) }.map {
            Triple(Release.parseSubtitle(it.optString("movieReleaseName"), it.optString("subtitleFileName"), it.optString("releaseGroup")),
                it.optInt("fpsMilli", 0).takeIf { f -> f > 0 }?.let { f -> f / 1000.0 }, it.optString("m") == "h")
        }
        val wantedSubs = subList { it in wanted }
        // Stream choice: a subtitle in your language for this exact release counts most, one in a translation source language less.
        val englishSubs = subList { it in cfg.subtitleSources && it !in wanted }
        val caps = DeviceProbe.caps(Core.app)
        // downloads: one file may take ~35% of the free space (a movie) or ~10% (an episode)
        val free = runCatching { android.os.StatFs(cfg.downloadDir.apply { mkdirs() }.absolutePath).availableBytes }.getOrNull()
        val budget = if (online || free == null) null else (free * (if (type == "movie") 0.35 else 0.10)).toLong()
        for (r in results) {
            if (r == null) continue
            if (r is Exception) { errors.put(r.message); continue }
            @Suppress("UNCHECKED_CAST") val t3 = r as Triple<String, String, List<JSONObject>>
            val (m, name, list) = t3
            // Aggregator addons return their results best-first and can send over a thousand; ranking them all
            // took ~20 s on the TV boxes. Only the add-on's top results are ranked here, and the best 20 are kept.
            val sameTitle = list.asSequence().filter { s ->
                val other = identity?.mismatch(s.optJSONObject("behaviorHints")?.str("filename"), U.labelOf(s))
                if (other != null) otherTitles++
                other == null
            }
            for (s in sameTitle.take(STREAMS_RANKED_PER_SOURCE)) {
                val hints = s.optJSONObject("behaviorHints")
                val headers = hints?.optJSONObject("proxyHeaders")?.optJSONObject("request")
                val aio = AioStreamData.of(s)
                if (aio?.skip == true) continue
                if (!seen.add(s.optString("url") to (headers?.toString() ?: ""))) continue
                val label = U.labelOf(s); val tok = U.qualityTokens(label) + aio?.tokens.orEmpty()
                val res = aio?.resolution?.takeIf { it in ladder } ?: ladder.firstOrNull { it in tok }
                val hevc = "hevc" in tok || "av1" in tok
                val size = hints?.optLong("videoSize")?.takeIf { it > 0 } ?: aio?.size ?: U.parseSize(label)
                val hinted = s.optJSONArray("audioLanguages") ?: hints?.optJSONArray("audioLanguages")
                val reportedAudio = if (hinted != null) (0 until hinted.length()).map { AudioLanguages.code(hinted.optString(it)) }
                    .filter { it != "und" }.distinct() else emptyList()
                val audio = reportedAudio.ifEmpty { aio?.languages.orEmpty() }.ifEmpty {
                    val description = listOf("name", "title", "description").joinToString("\n") { s.optString(it) }
                    AudioLanguages.streamHints(description)
                }
                val audioRank = AudioLanguages.rank(audio, allowed)
                val filename = hints?.str("filename") ?: aio?.filename
                val parsedRel = Release.parse(listOfNotNull(filename, label).joinToString(" "), groupFrom = filename)
                // AIOStreams' own parse of the file wins where it has one: its display format may hide the release name.
                val stremRel = if (aio == null) parsedRel else parsedRel.copy(source = aio.source ?: parsedRel.source,
                    group = aio.group ?: parsedRel.group, resolution = aio.resolution ?: parsedRel.resolution)
                val labelText = "$label ${filename.orEmpty()}"
                val inflated = identity?.upscaled(res, labelText) == true
                // An HD copy of a show recorded in SD has no more detail than the SD one: rank it as SD, after the originals.
                val rankRes = if (inflated && identity?.recordedInSd == true) "480p" else res
                val ranked = StreamRank.score(StreamRank.Input(label, filename, tok, rankRes, size, i,
                    wantedSubMatch = if (wantedSubs.isEmpty()) null else StreamRank.bestMatch(stremRel, wantedSubs),
                    englishSubMatch = if (englishSubs.isEmpty()) null else StreamRank.bestMatch(stremRel, englishSubs),
                    isMovie = type == "movie", budget = budget), caps,
                    // streaming: no storage involved, so always the best this device can show; the quality setting is for downloads
                    if (online) "auto" else cfg.quality, cfg.preferCompatible)
                val cid = cands.create(s, type, sid, m, name)
                val cached = aio?.cached ?: CACHED_STREAM.containsMatchIn(label)
                val facts = StreamRules.Facts(label, filename, tok, res, size, ranked.release.let { r ->
                    if (aio == null) r else r.copy(source = stremRel.source, group = stremRel.group) }, audio, cached, type == "movie")
                // Exclusions are enforced on every source, AIOStreams included, and never relaxed.
                val excluded = rules.excludedBy(facts)
                if (excluded != null) { excludedCount++; excludedReasons.merge(excluded, 1, Int::plus); continue }
                val blocked = rules.limitedBy(facts, allowed)
                val (extra, extraWhy) = rules.bonus(facts, ranked.why.any { it.contains("subtitle") })
                out += JSONObject().put("cid", cid).put("source", name).put("name", s.optString("name").replace(Regex("\\s*\\n\\s*"), " "))
                    .put("autoSafe", !online || !cfg.safeAutoStreams || StreamRank.automaticVideoSafe(label, filename, caps))
                    .put("title", s.optString("title", s.optString("description"))).put("label", label)
                    .put("res", res ?: JSONObject.NULL).put("size", size ?: JSONObject.NULL).put("hevc", hevc)
                    .put("hdr", "hdr" in tok || "dv" in tok).put("dolbyVision", "dv" in tok).put("remux", "remux" in tok)
                    .put("audio", JSONArray(audio.map { AudioLanguages.display(it) }))
                    .put("audioRank", audioRank)
                    .put("audioConfirmed", reportedAudio.isNotEmpty())
                    .put("audioAllowed", reportedAudio.isEmpty() || audioRank > 0)
                    .put("sourceType", StreamRank.sourceScore(ranked.release).second ?: JSONObject.NULL)
                    .put("why", JSONArray(ranked.why + extraWhy + if (inflated) listOf("upscaled, not original quality") else emptyList()))
                    .put("ruleBlocked", blocked ?: JSONObject.NULL)
                    .put("subFit", ranked.why.firstOrNull { it.contains("subtitle") } ?: JSONObject.NULL)
                    .put("score", ranked.score + extra + (if (cached) 20 else 0) - (if (inflated) StreamIdentity.UPSCALED_PENALTY else 0.0)).also { i++ }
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
        // Stream rules: streams that break a rule are left out; if none pass, either all are shown marked or none.
        val passing = options.filter { it.isNull("ruleBlocked") }
        val relaxed = passing.isEmpty() && options.isNotEmpty()
        val pool = if (!relaxed) passing else if (rules.whenNoneMatch == "relax") options else emptyList()
        if (relaxed && pool.isEmpty()) errors.put("No stream matches your stream rules (${options.size} found). Change them in Settings › Stream rules.")
        if (options.isEmpty() && otherTitles > 0) errors.put("The $otherTitles streams found belong to another title with a similar name.")
        if (options.isEmpty() && excludedCount > 0) errors.put("All $excludedCount streams found were left out by your stream rules (" +
            excludedReasons.entries.take(3).joinToString(", ") { "${it.value} ${it.key}" } + "). Change them in Settings › Stream rules.")
        val ranked = pool.sortedWith(compareByDescending<JSONObject> { it.optBoolean("autoSafe") }
            .thenByDescending { it.optInt("audioRank") }
            .thenByDescending { it.optBoolean("audioConfirmed") }
            .thenByDescending { preferred != null && candidateSource(it) == preferred }
            .thenByDescending { it.getDouble("score") })
        ranked.firstOrNull { it.optBoolean("autoSafe") && (it.optBoolean("audioAllowed") || type !in setOf("movie", "series")) }
            ?.put("recommended", true)
        val perRes = HashMap<String, Int>()
        val limited = if (rules.perResolution <= 0) ranked else ranked.filter {
            val k = it.optString("res"); val n = perRes.getOrDefault(k, 0); perRes[k] = n + 1
            n < rules.perResolution || it.optBoolean("recommended")
        }
        val kept = limited.take(rules.maxResults).let { top -> if (top.none { it.optBoolean("recommended") }) top + limited.filter { it.optBoolean("recommended") } else top }
        return JSONObject().put("streams", JSONArray(kept)).put("errors", errors)
            .put("rules", JSONObject().put("filtered", options.size - passing.size + excludedCount).put("excluded", excludedCount).put("otherTitles", otherTitles).put("relaxed", relaxed && pool.isNotEmpty()))
            .put("audioPolicy", allowed.joinToString(" or ") { AudioLanguages.display(it) })
    }

    private fun candidateSource(option: JSONObject) =
        cands.get(option.getString("cid"))?.str("sourceManifest")?.let(OnlinePlayback::sourceKey)

    /** Only ask addons that actually serve streams for this type (e.g. not a subtitle addon with a helper stream resource). */
    private fun servesStreams(man: JSONObject, type: String, sid: String): Boolean {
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
        // Automatic downloads never take a stream that breaks a stream rule.
        if (r.optJSONObject("rules")?.optBoolean("relaxed") == true)
            throw ApiError(404, "No stream matches your stream rules. Pick one yourself or change Settings › Stream rules.")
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
        private val IMDB_TITLE = Regex("tt\\d+")
        private val CACHED_STREAM = Regex("""⚡|🌩|\[(?:RD|AD|PM|TB|DL|ED|OC|PK|DB|EN)\+\]|\binstant\b""", RegexOption.IGNORE_CASE)
        /** Results ranked per add-on, and streams kept after ranking (choose-a-stream list and automatic picks). */
        const val STREAMS_RANKED_PER_SOURCE = 80
        const val STREAMS_KEPT = 20
    }
}
