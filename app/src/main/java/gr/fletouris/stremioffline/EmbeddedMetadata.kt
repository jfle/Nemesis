package gr.fletouris.stremioffline

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Catalogs and title metadata are assembled on the device from Cinemeta and TMDB. */
class EmbeddedMetadata(private val cfg: Config, private val client: AddonClient) {
    data class Catalog(
        val type: String, val id: String, val name: String, val options: List<String> = emptyList(),
        val required: Boolean = false, val service: String? = null, val filterLabel: String? = null,
        val originalLanguage: String? = null, val description: String = "", val group: String = "",
    ) {
        fun json() = JSONObject().put("type", type).put("id", id).put("name", name)
            .put("options", JSONArray(options)).put("required", required)
            .put("service", service ?: JSONObject.NULL).put("filterLabel", filterLabel ?: JSONObject.NULL)
            .put("description", description).put("group", group)
    }

    data class Page(val items: List<JSONObject>, val nextSkip: Int?)

    data class DiscoverFilters(val years: String = "", val minRating: Int? = null) {
        fun tmdbParams(dateField: String = "first_air_date"): List<Pair<String, String>> = buildList {
            when {
                years == "old" -> add("$dateField.lte" to "1979-12-31")
                years.matches(Regex("y[0-9]{4}")) -> {
                    val year = years.drop(1)
                    add("$dateField.gte" to "$year-01-01")
                    add("$dateField.lte" to "$year-12-31")
                }
                years in listOf("1980", "1990", "2000", "2010", "2020") -> {
                    add("$dateField.gte" to "$years-01-01")
                    add("$dateField.lte" to "${years.toInt() + 9}-12-31")
                }
            }
            minRating?.takeIf { it in 6..8 }?.let { add("vote_average.gte" to it.toString()) }
        }

        fun matches(title: JSONObject): Boolean {
            val year = U.yearOf(title).toIntOrNull()
            val matchesYear = when {
                years == "old" -> year != null && year < 1980
                years.matches(Regex("y[0-9]{4}")) -> year == years.drop(1).toInt()
                years in listOf("1980", "1990", "2000", "2010", "2020") ->
                    year != null && year in years.toInt()..(years.toInt() + 9)
                else -> true
            }
            val ratingFloor = minRating?.takeIf { it in 6..8 }
            return matchesYear && (ratingFloor == null || title.optDouble("imdbRating") >= ratingFloor)
        }
    }

    private data class Service(val id: String, val names: List<String>)

    private val services = listOf(
        Service("nfx", listOf("Netflix")),
        Service("amp", listOf("Amazon Prime Video")),
        Service("dnp", listOf("Disney Plus", "Disney+")),
        Service("hbm", listOf("HBO Max", "Max")),
        Service("atp", listOf("Apple TV+", "Apple TV Plus", "Apple TV")),
        Service("sst", listOf("SkyShowtime")),
        Service("pmp", listOf("Paramount Plus", "Paramount+")),
        Service("hlu", listOf("Hulu")),
        Service("pcp", listOf("Peacock Premium", "Peacock")),
    )
    private val imdbPattern = Regex("tt\\d+")
    private val directTmdbPattern = Regex("tmdb:(\\d+)")
    private val workers = Executors.newFixedThreadPool(12)
    private val miniseriesWorkers = Executors.newFixedThreadPool(8)

    private fun objects(value: JSONArray?): List<JSONObject> =
        (0 until (value?.length() ?: 0)).mapNotNull { value?.optJSONObject(it) }

    private fun tmdbType(type: String) = if (type == "series") "tv" else "movie"

    fun cacheKey(): String = "${cfg.catalogLanguage}:${cfg.catalogRegion}:" +
        (cfg.tmdbKey?.let(OnlinePlayback::sourceKey) ?: "cinemeta")

    private fun tmdb(path: String, vararg params: Pair<String, String>, credential: String? = cfg.tmdbKey): JSONObject {
        val key = credential ?: throw ApiError(400, "Add your TMDB API key in Account & sources.")
        val v3 = Regex("[a-fA-F0-9]{32}").matches(key)
        val url = "$TMDB/$path".toHttpUrl().newBuilder()
        if (v3) url.addQueryParameter("api_key", key)
        for ((name, value) in params) url.addQueryParameter(name, value)
        return client.getJson(url.build().toString(), 7_000, if (v3) null else key)
    }

    fun testKey(key: String) {
        try {
            tmdb("configuration", credential = key)
        } catch (_: Exception) {
            throw ApiError(502, "TMDB could not validate the key. Check your key and connection.")
        }
    }

    fun rankedCatalog(type: String) = if (cfg.tmdbKey != null) {
        Catalog(type, "tmdb.top_rated", "Top rated", description = "High audience ratings from established titles.")
    } else {
        RATED.copy(type = type)
    }

    fun catalogs(mediaType: String? = null): List<Catalog> {
        val manifest = runCatching {
            client.cached("cinemeta-catalog-filters", 86_400_000) {
                objects(client.getJson("$CINEMETA/manifest.json", 4_000).optJSONArray("catalogs"))
            }
        }.getOrDefault(emptyList()).associateBy { it.optString("type") to it.optString("id") }
        fun options(type: String, id: String): List<String> {
            val extra = objects(manifest[type to id]?.optJSONArray("extra"))
                .firstOrNull { it.optString("name") == "genre" }?.optJSONArray("options")
            return (0 until (extra?.length() ?: 0)).mapNotNull { extra?.optString(it)?.takeIf(String::isNotBlank) }
        }
        return listOf("movie", "series").filter { mediaType == null || it == mediaType }.flatMap { type ->
            val hasTmdb = cfg.tmdbKey != null
            buildList {
                add(POPULAR.copy(type = type))
                if (hasTmdb) {
                    add(Catalog(type, "tmdb.trending", "Trending this week", description = "Based on weekly activity on TMDB."))
                    add(Catalog(type, "tmdb.recent", if (type == "movie") "New releases" else "New series",
                        description = "Titles released in the past 120 days."))
                }
                add(rankedCatalog(type))
                add(Catalog(type, "genre", "By genre",
                    options(type, "top").ifEmpty { FALLBACK_GENRES }, required = true, filterLabel = "Genre"))
                add(Catalog(type, "year", "By year",
                    options(type, "year").ifEmpty { (LocalDate.now().year downTo 1960).map(Int::toString) },
                    required = true, filterLabel = "Release year"))
                if (hasTmdb) {
                    add(Catalog(type, "tmdb.greek", "Greek", originalLanguage = "el",
                        description = "Films and series originally made in Greek."))
                    if (type == "series") add(MINISERIES)
                    val region = Locale.Builder().setRegion(cfg.catalogRegion).build().getDisplayCountry(Locale.ENGLISH)
                    for ((service, name) in availableServices(type)) {
                        add(Catalog(type, "streaming.${service.id}", name, service = service.id,
                            description = "Subscription availability in $region from JustWatch."))
                    }
                }
                if (type == "series") {
                    add(Catalog(type, "documentaries", "Documentaries", group = "factual"))
                    add(Catalog(type, "reality", "Reality TV", group = "factual"))
                    for (category in FactualCatalog.entries) {
                        add(Catalog(type, category.id, category.label, description = category.description, group = "factual"))
                    }
                }
            }
        }
    }

    private fun availableServices(type: String): List<Pair<Service, String>> {
        val names = runCatching { watchProviders(type, tmdbType(type)) }.getOrDefault(emptyList())
            .mapNotNull { it.str("provider_name") }
        return services.mapNotNull { service ->
            val name = service.names.firstOrNull { it in names } ?: return@mapNotNull null
            service to name
        }
    }

    private fun watchProviders(type: String, kind: String): List<JSONObject> =
        client.cached("tmdb-services:${cacheKey()}:$type", 86_400_000) {
            objects(tmdb("watch/providers/$kind", "watch_region" to cfg.catalogRegion).optJSONArray("results"))
        }

    fun page(catalog: Catalog, filter: String, skip: Int, filters: DiscoverFilters = DiscoverFilters()): Page =
        client.cached("embedded-catalog:${cacheKey()}:${catalog.type}:${catalog.id}:$filter:$skip:$filters", 600_000) {
            val serviceId = catalog.service?.let { code ->
                val type = tmdbType(catalog.type)
                val entries = watchProviders(catalog.type, type)
                services.firstOrNull { it.id == code }?.names?.firstNotNullOfOrNull { name ->
                    entries.firstOrNull { it.optString("provider_name") == name }?.optInt("provider_id")?.takeIf { it > 0 }
                } ?: throw ApiError(400, "This service is unavailable for the selected catalog region.")
            }
            val factual = FactualCatalog.entries.firstOrNull { it.id == catalog.id }
            fillCatalogPage(skip, scanLimit = 5, target = 24) { offset ->
                val page = when {
                    factual != null -> factualPage(factual, offset)
                    catalog.id == MINISERIES.id -> miniseriesPage(filter, offset, filters)
                    catalog.id.startsWith("tmdb.") || serviceId != null -> tmdbPage(catalog, offset, filters, serviceId)
                    else -> cinemetaPage(catalog, filter, offset, filters)
                }
                page.copy(items = page.items.filter(filters::matches))
            }
        }

    internal fun supportsHistoryId(id: String): Boolean =
        id.startsWith("hubtraffic:") || imdbPattern.matches(id) || directTmdbPattern.matches(id)

    internal fun classifyAdultHistory(titles: Map<String, String>): Map<String, Boolean?> {
        val candidates = titles.entries.toList()
        val tasks = candidates.map { (id, type) ->
            Callable {
                if (id.startsWith("hubtraffic:")) return@Callable true
                if (cfg.tmdbKey == null) return@Callable null
                client.cached("tmdb-adult-history:${cacheKey()}:$id:$type", 600_000) {
                    val directId = directTmdbPattern.matchEntire(id)?.groupValues?.get(1)
                    val (kind, row) = if (directId != null) {
                        if (type !in setOf("movie", "series")) return@cached null
                        val kind = tmdbType(type)
                        kind to tmdb("$kind/$directId")
                    } else {
                        val match = tmdb("find/$id", "external_source" to "imdb_id")
                        val order = if (type == "series") listOf("tv", "movie") else listOf("movie", "tv")
                        order.firstNotNullOfOrNull { kind ->
                            objects(match.optJSONArray("${kind}_results")).firstOrNull()?.let { kind to it }
                        } ?: return@cached null
                    }
                    if (row.optBoolean("adult")) return@cached true
                    val tags = tmdb("$kind/${row.getInt("id")}/keywords").getJSONArray(
                        if (kind == "tv") "results" else "keywords",
                    )
                    objects(tags).any { it.optString("name").lowercase(java.util.Locale.ROOT) in ADULT_HISTORY_KEYWORDS }
                }
            }
        }
        val results = workers.invokeAll(tasks, 90, TimeUnit.SECONDS)
        return candidates.mapIndexed { index, entry ->
            entry.key to runCatching { results[index].get() }.getOrNull()
        }.toMap()
    }

    private fun cinemeta(type: String, id: String, genre: String = "", skip: Int = 0, search: String = ""): List<JSONObject> {
        fun enc(value: String) = java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")
        val extra = buildList {
            if (genre.isNotEmpty()) add("genre=" + enc(genre))
            if (search.isNotEmpty()) add("search=" + enc(search))
            if (skip > 0) add("skip=$skip")
        }.joinToString("&")
        val suffix = if (extra.isEmpty()) "" else "/$extra"
        return objects(client.getJson("$CINEMETA/catalog/$type/$id$suffix.json").optJSONArray("metas"))
    }

    private fun cinemetaMeta(type: String, id: String): JSONObject? =
        client.cached("cinemeta-meta:$type:$id", 3_600_000) {
            client.getJson("$CINEMETA/meta/$type/$id.json", 10_000).optJSONObject("meta")
        }

    private fun cinemetaResults(type: String, items: List<JSONObject>): List<JSONObject> {
        val candidates = items.filter { imdbPattern.matches(it.optString("id")) && !ContentFilter.excluded(it) }
        val (known, unknown) = candidates.partition(ContentFilter::hasCountry)
        if (unknown.isEmpty()) return known
        val tasks = unknown.map { item ->
            Callable {
                val detail = cinemetaMeta(type, item.getString("id")) ?: return@Callable null
                item.takeIf { ContentFilter.hasCountry(detail) && !ContentFilter.excluded(detail) }
            }
        }
        val confirmed = workers.invokeAll(tasks, 7, TimeUnit.SECONDS).mapNotNull { runCatching { it.get() }.getOrNull() }
            .toSet()
        return candidates.filter { it in confirmed || ContentFilter.hasCountry(it) }
    }

    private fun cinemetaPage(catalog: Catalog, filter: String, skip: Int, filters: DiscoverFilters): Page {
        val year = filters.years.takeIf { it.matches(Regex("y[0-9]{4}")) }?.drop(1)
        val (id, option) = when {
            catalog.id == "year" -> "year" to filter
            catalog.id == "genre" -> "top" to filter
            catalog.id == "documentaries" -> "top" to "Documentary"
            catalog.id == "reality" -> "top" to "Reality-TV"
            year != null -> "year" to year
            else -> "top" to filter
        }
        val response = cinemeta(catalog.type, id, option, skip)
        val candidates = response.filter { catalog.id != "rated" || it.optDouble("imdbRating") >= 7.5 }
        val next = skip + CINEMETA_PAGE_SIZE
        return Page(cinemetaResults(catalog.type, candidates), next.takeIf { response.isNotEmpty() && it <= 10_000 })
    }

    private fun factualPage(category: FactualCatalog, skip: Int): Page {
        if (skip > 0) return Page(emptyList(), null)
        val tasks = category.titles.map { id -> Callable { cinemetaMeta("series", id) } }
        val items = workers.invokeAll(tasks, 12, TimeUnit.SECONDS).mapNotNull { runCatching { it.get() }.getOrNull() }
        if (items.isEmpty()) throw ApiError(503, "This catalog is temporarily unavailable.")
        return Page(items.filter { ContentFilter.hasCountry(it) && !ContentFilter.excluded(it) }, null)
    }

    private fun tmdbPage(catalog: Catalog, skip: Int, filters: DiscoverFilters, serviceId: Int?): Page {
        val type = tmdbType(catalog.type)
        val page = skip / 20 + 1
        val dateField = if (type == "tv") "first_air_date" else "primary_release_date"
        val trending = catalog.id == "tmdb.trending"
        val path = if (trending) "trending/$type/week" else "discover/$type"
        val providerFilters = when (catalog.id) {
            "tmdb.recent" -> filters.copy(years = "")
            "tmdb.top_rated" -> filters.copy(minRating = maxOf(7, filters.minRating?.takeIf { it in 6..8 } ?: 0))
            else -> filters
        }
        val params = buildList {
            add("language" to cfg.catalogLanguage)
            add("page" to page.toString())
            if (!trending) {
                add("include_adult" to "false")
                addAll(providerFilters.tmdbParams(dateField))
                catalog.originalLanguage?.let { add("with_original_language" to it) }
                if (serviceId != null) {
                    add("watch_region" to cfg.catalogRegion)
                    add("with_watch_providers" to serviceId.toString())
                    add("with_watch_monetization_types" to "flatrate")
                }
                when (catalog.id) {
                    "tmdb.recent" -> {
                        val today = LocalDate.now()
                        add("$dateField.gte" to today.minusDays(120).toString())
                        add("$dateField.lte" to today.toString())
                        add("sort_by" to "$dateField.desc")
                    }
                    "tmdb.top_rated" -> {
                        add("vote_count.gte" to if (type == "tv") "150" else "500")
                        add("sort_by" to "vote_average.desc")
                    }
                    else -> add("sort_by" to "popularity.desc")
                }
            }
        }
        val response = tmdb(path, *params.toTypedArray())
        val items = withImdbIds(catalog.type, response.optJSONArray("results"), catalog.originalLanguage)
        return Page(items, if (page < minOf(500, response.optInt("total_pages"))) page * 20 else null)
    }

    private fun withImdbIds(
        type: String, rows: JSONArray?, originalLanguage: String? = null, episodeCap: Int? = null,
    ): List<JSONObject> {
        val tasks = objects(rows).filter { row ->
            !ContentFilter.excluded(row) && (originalLanguage == null || row.optString("original_language") == originalLanguage)
        }.take(20).map { row ->
            Callable {
                val id = row.optInt("id")
                if (id <= 0) return@Callable null
                val details = client.cached("tmdb-discovery-details:$type:$id", 86_400_000) {
                    tmdb("${tmdbType(type)}/$id", "append_to_response" to "external_ids")
                }
                val imdb = details.optJSONObject("external_ids")?.optString("imdb_id").orEmpty()
                if (!imdbPattern.matches(imdb) || ContentFilter.excluded(details) ||
                    (!ContentFilter.hasCountry(row) && !ContentFilter.hasCountry(details))) return@Callable null
                val episodes = details.optInt("number_of_episodes")
                if (episodeCap != null && (details.optInt("number_of_seasons") != 1 || episodes !in 2..episodeCap)) {
                    return@Callable null
                }
                val name = if (type == "series") "name" else "title"
                val date = if (type == "series") "first_air_date" else "release_date"
                val title = if (originalLanguage == null) row.optString(name)
                    else row.str("original_$name") ?: row.optString(name)
                JSONObject().put("type", type).put("id", imdb).put("name", title)
                    .put("releaseInfo", row.optString(date).take(4)).put("description", row.str("overview"))
                    .put("poster", image(row.str("poster_path"), "w500")).put("background", image(row.str("backdrop_path"), "w1280"))
                    .put("imdbRating", row.optDouble("vote_average").takeIf { it.isFinite() && it > 0 }
                        ?.let { String.format(Locale.US, "%.1f", it) })
                    .apply { if (episodeCap != null) put("episodes", episodes) }
            }
        }
        val pool = if (episodeCap == null) workers else miniseriesWorkers
        return pool.invokeAll(tasks, 10, TimeUnit.SECONDS).mapNotNull { runCatching { it.get() }.getOrNull() }
    }

    private fun miniseriesPage(filter: String, skip: Int, filters: DiscoverFilters): Page {
        val cap = Regex("\\d+").find(filter)?.value?.toIntOrNull()?.coerceIn(3, 30) ?: 10
        val filtersForTmdb = filters.tmdbParams().toTypedArray()
        val page = skip / 20 + 1
        val response = tmdb("discover/tv", "language" to cfg.catalogLanguage, "page" to page.toString(),
            "include_adult" to "false", "with_type" to "2", "with_status" to "3", "sort_by" to "popularity.desc",
            *filtersForTmdb)
        val items = withImdbIds("series", response.optJSONArray("results"), episodeCap = cap)
        return Page(items, if (page < minOf(500, response.optInt("total_pages"))) page * 20 else null)
    }

    fun search(type: String, query: String): List<JSONObject> {
        if (cfg.tmdbKey != null) {
            val results = runCatching {
                withImdbIds(type, tmdb("search/${tmdbType(type)}", "language" to cfg.catalogLanguage,
                    "query" to query).optJSONArray("results"))
            }.getOrNull()
            if (!results.isNullOrEmpty()) return results
        }
        return cinemetaResults(type, cinemeta(type, "top", search = query))
    }

    fun meta(type: String, imdbId: String): JSONObject? {
        if (!imdbPattern.matches(imdbId) || type !in setOf("movie", "series")) return null
        val baseResult = runCatching { cinemetaMeta(type, imdbId) }
        if (cfg.tmdbKey == null) return baseResult.getOrThrow()
        val base = baseResult.getOrNull()
        return runCatching {
            client.cached("embedded-meta:${cacheKey()}:$type:$imdbId", 3_600_000) {
                val found = tmdb("find/$imdbId", "external_source" to "imdb_id", "language" to cfg.catalogLanguage)
                    .optJSONArray(if (type == "series") "tv_results" else "movie_results")?.optJSONObject(0)
                    ?: return@cached null
                val meta = base?.let { JSONObject(it.toString()) } ?: JSONObject().put("id", imdbId).put("type", type)
                found.str(if (type == "series") "name" else "title")?.let { meta.put("name", it) }
                found.str("overview")?.let { meta.put("description", it) }
                image(found.str("poster_path"), "w500")?.let { meta.put("poster", it) }
                image(found.str("backdrop_path"), "w1280")?.let { meta.put("background", it) }
                meta
            }
        }.getOrNull() ?: base
    }

    /** TMDB's id for an IMDb title (cached for a day), or null without a key or a match. */
    private fun tmdbId(type: String, imdbId: String): Int? {
        if (cfg.tmdbKey == null || !imdbPattern.matches(imdbId)) return null
        return runCatching {
            client.cached("tmdb-id:$type:$imdbId", 86_400_000) {
                tmdb("find/$imdbId", "external_source" to "imdb_id")
                    .optJSONArray(if (type == "series") "tv_results" else "movie_results")?.optJSONObject(0)?.optInt("id")?.takeIf { it > 0 }
            }
        }.getOrNull()
    }

    /**
     * Full cast and crew from TMDB: up to 20 actors with the character they play and a photo, directors (for a
     * series, its creators) and writers. Each person carries TMDB's id so the app can open their page. Null without
     * a TMDB key; the caller then keeps Cinemeta's three names.
     */
    fun credits(type: String, imdbId: String): JSONObject? {
        val id = tmdbId(type, imdbId) ?: return null
        return runCatching {
            client.cached("tmdb-credits:${cfg.catalogLanguage}:$type:$imdbId", 86_400_000) {
                fun person(p: JSONObject, role: String?) = JSONObject().put("id", p.optInt("id")).put("name", p.optString("name"))
                    .put("role", role?.takeIf(String::isNotBlank) ?: JSONObject.NULL).put("photo", image(p.str("profile_path"), "w185") ?: JSONObject.NULL)
                val out = JSONObject()
                if (type == "series") {
                    val d = tmdb("tv/$id", "append_to_response" to "aggregate_credits", "language" to cfg.catalogLanguage)
                    val credits = d.optJSONObject("aggregate_credits")
                    out.put("cast", JSONArray(objects(credits?.optJSONArray("cast")).take(20).map { p ->
                        val roles = objects(p.optJSONArray("roles")).sortedByDescending { it.optInt("episode_count") }
                        person(p, roles.firstOrNull()?.str("character")).put("episodes", roles.sumOf { it.optInt("episode_count") })
                    }))
                    out.put("directors", JSONArray(objects(d.optJSONArray("created_by")).take(4).map { person(it, null) }))
                    out.put("writers", JSONArray(objects(credits?.optJSONArray("crew")).filter { it.optString("department") == "Writing" }
                        .sortedByDescending { c -> objects(c.optJSONArray("jobs")).sumOf { it.optInt("episode_count") } }
                        .distinctBy { it.optInt("id") }.take(4).map { person(it, null) }))
                } else {
                    val c = tmdb("movie/$id/credits", "language" to cfg.catalogLanguage)
                    out.put("cast", JSONArray(objects(c.optJSONArray("cast")).sortedBy { it.optInt("order") }.take(20).map { person(it, it.str("character")) }))
                    val crew = objects(c.optJSONArray("crew"))
                    out.put("directors", JSONArray(crew.filter { it.optString("job") == "Director" }.distinctBy { it.optInt("id") }.take(4).map { person(it, null) }))
                    out.put("writers", JSONArray(crew.filter { it.optString("department") == "Writing" }.distinctBy { it.optInt("id") }.take(4)
                        .map { person(it, it.str("job")) }))
                }
                out
            }
        }.getOrNull()
    }

    /**
     * A person's page: photo, short biography (English when there is none in the interface language), and their
     * best-known films and series as catalog items (IMDb ids, same origin filter as Discover). Talk shows, news and
     * appearances as themselves are left out.
     */
    fun person(personId: Int): JSONObject = client.cached("tmdb-person:${cfg.catalogLanguage}:$personId", 86_400_000) {
        val p = tmdb("person/$personId", "append_to_response" to "combined_credits", "language" to cfg.catalogLanguage)
        val bio = p.str("biography") ?: runCatching { tmdb("person/$personId", "language" to "en-US").str("biography") }.getOrNull()
        val credits = p.optJSONObject("combined_credits")
        val rows = objects(credits?.optJSONArray("cast")) + objects(credits?.optJSONArray("crew")).filter { it.optString("job") in setOf("Director", "Creator") }
        fun pick(media: String): JSONArray {
            val chosen = rows.filter { r ->
                r.optString("media_type") == media && !Regex("(?i)^(self|himself|herself|themselves|narrator)\\b").containsMatchIn(r.optString("character")) &&
                    (0 until (r.optJSONArray("genre_ids")?.length() ?: 0)).none { r.optJSONArray("genre_ids")!!.optInt(it) in setOf(10763, 10767) }
            }.distinctBy { it.optInt("id") }.sortedByDescending { it.optDouble("vote_count", 0.0) * 0.01 + it.optDouble("popularity", 0.0) }
            return JSONArray(withImdbIds(if (media == "tv") "series" else "movie", JSONArray(chosen.take(30))))
        }
        JSONObject().put("id", personId).put("name", p.optString("name"))
            .put("photo", image(p.str("profile_path"), "h632") ?: JSONObject.NULL)
            .put("bio", bio ?: JSONObject.NULL).put("born", p.str("birthday") ?: JSONObject.NULL).put("died", p.str("deathday") ?: JSONObject.NULL)
            .put("place", p.str("place_of_birth") ?: JSONObject.NULL).put("knownFor", p.str("known_for_department") ?: JSONObject.NULL)
            .put("movies", pick("movie")).put("series", pick("tv"))
    }

    private fun image(path: String?, size: String): String? =
        path?.takeIf { it.startsWith("/") }?.let { "https://image.tmdb.org/t/p/$size$it" }

    companion object {
        private const val CINEMETA = "https://v3-cinemeta.strem.io"
        private const val TMDB = "https://api.themoviedb.org/3"
        private const val CINEMETA_PAGE_SIZE = 50
        const val DISCOVER_PAGE_TARGET = 50
        private const val CATALOG_SCAN_LIMIT = 12

        // Keep TMDB's unfiltered offset. Include all matches from the last page so the next request cannot skip any.
        internal fun fillCatalogPage(
            skip: Int, scanLimit: Int = CATALOG_SCAN_LIMIT, target: Int = DISCOVER_PAGE_TARGET, fetch: (Int) -> Page,
        ): Page {
            val items = linkedMapOf<String, JSONObject>()
            var nextSkip: Int? = skip
            repeat(scanLimit) {
                val offset = nextSkip ?: return Page(items.values.toList(), null)
                val page = try {
                    fetch(offset)
                } catch (error: Exception) {
                    if (items.isEmpty() || error is InterruptedException) throw error
                    return Page(items.values.toList(), offset)
                }
                for (item in page.items) items.putIfAbsent(item.getString("id"), item)
                nextSkip = page.nextSkip?.takeIf { it > offset }
                if (items.size >= target) return Page(items.values.toList(), nextSkip)
            }
            return Page(items.values.toList(), nextSkip)
        }

        private val ADULT_HISTORY_KEYWORDS = setOf(
            "erotica", "erotic", "erotic thriller", "eroticism", "softcore", "sexploitation",
            "hardcore pornography", "pornographic film", "softcore pornography", "hardcore sex", "explicit sex",
        )

        /** Discover catalog and Home row for complete mini-series; the option is the maximum number of episodes. */
        val MINISERIES = Catalog("series", "tmdb.miniseries", "Limited series",
            listOf("Up to 10 episodes", "Up to 6 episodes", "Up to 8 episodes", "Up to 12 episodes", "Up to 15 episodes"),
            required = true, filterLabel = "Episodes", description = "Completed, single-season series.")

        val POPULAR = Catalog("movie", "top", "Popular", description = "Popular titles from Cinemeta.")
        val RATED = Catalog("movie", "rated", "Rated 7.5+", description = "Popular titles with an IMDb rating of 7.5 or higher.")
        private val FALLBACK_GENRES = listOf("Action", "Adventure", "Animation", "Comedy", "Crime", "Documentary",
            "Drama", "Family", "Fantasy", "History", "Horror", "Mystery", "Romance", "Sci-Fi", "Thriller")
    }
}
