package gr.fletouris.stremioffline

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Catalogs and title metadata are assembled on the device from Cinemeta and TMDB. */
class EmbeddedMetadata(private val cfg: Config, private val client: AddonClient) {
    data class Catalog(
        val type: String, val id: String, val name: String, val options: List<String> = emptyList(),
        val required: Boolean = false, val service: String? = null, val filterLabel: String? = null,
        val originalLanguage: String? = null,
    ) {
        val usesProviderFilters: Boolean
            get() = id == MINISERIES.id || originalLanguage != null

        fun json() = JSONObject().put("type", type).put("id", id).put("name", name)
            .put("options", JSONArray(options)).put("required", required)
            .put("service", service ?: JSONObject.NULL).put("filterLabel", filterLabel ?: JSONObject.NULL)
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
    private val workers = Executors.newFixedThreadPool(6)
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

    fun catalogs(): List<Catalog> {
        val genres = runCatching {
            client.cached("cinemeta-catalog-filters", 86_400_000) {
                objects(client.getJson("$CINEMETA/manifest.json", 4_000).optJSONArray("catalogs"))
            }
        }.getOrDefault(emptyList()).associateBy { it.optString("type") to it.optString("id") }
        val fallback = listOf("movie", "series").flatMap { type ->
            listOf("top" to "Popular", "imdbRating" to "Top rated", "year" to "By year").map { (id, name) ->
                val genre = objects(genres[type to id]?.optJSONArray("extra")).firstOrNull { it.optString("name") == "genre" }
                val values = genre?.optJSONArray("options") ?: genres[type to id]?.optJSONArray("genres")
                val options = (0 until (values?.length() ?: 0)).mapNotNull { values?.optString(it) }
                    .filter { it.isNotBlank() && !it.equals("Anime", true) && !it.equals("Hentai", true) }
                val required = id == "year" || genre?.optBoolean("isRequired") == true
                Catalog(type, id, name, if (options.isEmpty() && id == "year") {
                    (java.time.Year.now().value downTo 1900).map(Int::toString)
                } else options, required)
            }
        }
        if (cfg.tmdbKey == null) return fallback
        val native = listOf("movie", "series").flatMap { type ->
            val platformRows = availableServices(type).map { (service, name) ->
                Catalog(type, "streaming.${service.id}", name, service = service.id)
            }
            val charts = listOf(Catalog(type, "tmdb.trending", "TMDB Trending"),
                Catalog(type, "tmdb.top", "TMDB Popular"), Catalog(type, "tmdb.top_rated", "TMDB Top Rated"))
            platformRows + charts + listOfNotNull(Catalog(type, "tmdb.airing_today", "TMDB Airing Today").takeIf { type == "series" },
                MINISERIES.takeIf { type == "series" })
        }
        return fallback + listOf(
            Catalog("movie", "tmdb.greek", "Greek Movies", originalLanguage = "el"),
            Catalog("series", "tmdb.greek", "Greek Series", originalLanguage = "el"),
        ) + native
    }

    private fun availableServices(type: String): List<Pair<Service, String>> {
        val region = cfg.catalogRegion
        val available = runCatching {
            client.cached("tmdb-services:${cacheKey()}:$type", 86_400_000) {
                tmdb("watch/providers/${tmdbType(type)}", "watch_region" to region).optJSONArray("results")
            }
        }.getOrNull()
        val names = objects(available).mapNotNull { it.str("provider_name") }
        return services.mapNotNull { service ->
            val name = service.names.firstOrNull { it in names } ?: return@mapNotNull null
            service to name
        }
    }

    fun page(catalog: Catalog, filter: String, skip: Int, filters: DiscoverFilters = DiscoverFilters()): Page =
        client.cached("embedded-catalog:${cacheKey()}:${catalog.type}:${catalog.id}:$filter:$skip:$filters", 600_000) {
            if (catalog.id == MINISERIES.id) miniseriesPage(filter, skip, filters)
            else if (catalog.usesProviderFilters) fillCatalogPage(skip) { tmdbPage(catalog, it, filters) }
            else if (catalog.id.startsWith("tmdb.") || catalog.service != null) tmdbPage(catalog, skip)
            else {
                val items = cinemeta(catalog.type, catalog.id, filter, skip)
                Page(cinemetaResults(catalog.type, items),
                    if (items.isEmpty() || skip + items.size > 10_000) null else skip + items.size)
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
        val tasks = items.map { item ->
            Callable {
                if (ContentFilter.excluded(item)) return@Callable null
                if (ContentFilter.hasCountry(item)) return@Callable item
                val id = item.optString("id")
                if (!imdbPattern.matches(id)) return@Callable null
                val details = cinemetaMeta(type, id) ?: return@Callable null
                item.takeIf { ContentFilter.hasCountry(details) && !ContentFilter.excluded(details) }
            }
        }
        return workers.invokeAll(tasks, 10, TimeUnit.SECONDS).mapNotNull { runCatching { it.get() }.getOrNull() }
    }

    private fun tmdbPage(catalog: Catalog, skip: Int, filters: DiscoverFilters = DiscoverFilters()): Page {
        val type = tmdbType(catalog.type)
        val path = when (catalog.id) {
            "tmdb.trending" -> "trending/$type/week"
            "tmdb.top" -> "$type/popular"
            "tmdb.top_rated" -> "$type/top_rated"
            "tmdb.airing_today" -> "tv/airing_today"
            else -> "discover/$type"
        }
        val serviceId = catalog.service?.let { code ->
            val service = services.firstOrNull { it.id == code } ?: throw ApiError(400, "Unknown streaming service.")
            val available = client.cached("tmdb-services:${cacheKey()}:${catalog.type}", 86_400_000) {
                tmdb("watch/providers/$type", "watch_region" to cfg.catalogRegion).optJSONArray("results")
            }
            val providers = objects(available)
            service.names.firstNotNullOfOrNull { name ->
                providers.firstOrNull { it.optString("provider_name") == name }?.optInt("provider_id")?.takeIf { it > 0 }
            } ?: return Page(emptyList(), null)
        }
        val page = skip / 20 + 1
        val params = buildList {
            add("language" to cfg.catalogLanguage)
            add("page" to page.toString())
            catalog.originalLanguage?.let { add("with_original_language" to it) }
            if (catalog.usesProviderFilters) {
                add("include_adult" to "false")
                addAll(filters.tmdbParams(if (type == "tv") "first_air_date" else "primary_release_date"))
            }
            if (serviceId != null) {
                add("watch_region" to cfg.catalogRegion)
                add("with_watch_providers" to serviceId.toString())
                add("with_watch_monetization_types" to "flatrate")
                add("sort_by" to "popularity.desc")
            }
        }
        val response = tmdb(path, *params.toTypedArray())
        val items = withImdbIds(catalog.type, response.optJSONArray("results"), catalog.originalLanguage)
        return Page(items, if (page < minOf(500, response.optInt("total_pages"))) page * 20 else null)
    }

    private fun withImdbIds(type: String, rows: JSONArray?, originalLanguage: String? = null): List<JSONObject> {
        val tasks = objects(rows).filter { row ->
            !ContentFilter.excluded(row) &&
                (originalLanguage == null || row.optString("original_language") == originalLanguage)
        }.take(20).map { row ->
            Callable {
                val id = row.optInt("id")
                if (id <= 0) return@Callable null
                val imdb = client.cached("tmdb-result-imdb:$type:$id", 86_400_000) {
                    val details = tmdb("${tmdbType(type)}/$id", "append_to_response" to "external_ids")
                    if (ContentFilter.excluded(details)) "" else details.optJSONObject("external_ids")?.optString("imdb_id").orEmpty()
                }
                if (!imdbPattern.matches(imdb)) return@Callable null
                val name = if (type == "series") "name" else "title"
                val date = if (type == "series") "first_air_date" else "release_date"
                val title = if (originalLanguage == null) row.optString(name)
                    else row.str("original_$name") ?: row.optString(name)
                JSONObject().put("type", type).put("id", imdb).put("name", title)
                    .put("releaseInfo", row.optString(date).take(4)).put("description", row.str("overview"))
                    .put("poster", image(row.str("poster_path"), "w500")).put("background", image(row.str("backdrop_path"), "w1280"))
                    .put("imdbRating", row.optDouble("vote_average").takeIf { it.isFinite() && it > 0 }
                        ?.let { String.format(java.util.Locale.US, "%.1f", it) })
            }
        }
        return workers.invokeAll(tasks, 10, TimeUnit.SECONDS).mapNotNull { runCatching { it.get() }.getOrNull() }
    }

    private fun miniseriesPage(filter: String, skip: Int, filters: DiscoverFilters): Page {
        val cap = Regex("\\d+").find(filter)?.value?.toIntOrNull()?.coerceIn(3, 30) ?: 10
        val filtersForTmdb = filters.tmdbParams().toTypedArray()
        return fillCatalogPage(skip) { offset ->
            val page = offset / 20 + 1
            val response = tmdb("discover/tv", "language" to cfg.catalogLanguage, "page" to page.toString(),
                "with_type" to "2", "with_status" to "3", "sort_by" to "popularity.desc",
                "include_adult" to "false", *filtersForTmdb)
            val items = miniseriesRows(response.optJSONArray("results"), cap)
            val nextSkip = if (page < minOf(500, response.optInt("total_pages"))) page * 20 else null
            Page(items, nextSkip)
        }
    }

    private fun miniseriesRows(rows: JSONArray?, cap: Int): List<JSONObject> {
        val tasks = objects(rows).filterNot(ContentFilter::excluded).map { row ->
            Callable {
                val id = row.optInt("id")
                if (id <= 0) return@Callable null
                val size = client.cached("tmdb-tvsize:$id", 86_400_000) {
                    val d = tmdb("tv/$id", "append_to_response" to "external_ids")
                    JSONObject().put("seasons", d.optInt("number_of_seasons"))
                        .put("excluded", ContentFilter.excluded(d))
                        .put("episodes", d.optInt("number_of_episodes"))
                        .put("imdb", d.optJSONObject("external_ids")?.optString("imdb_id") ?: "")
                }
                val episodes = size.optInt("episodes")
                val imdb = size.optString("imdb")
                if (size.optBoolean("excluded") || size.optInt("seasons") != 1 ||
                    episodes !in 2..cap || !imdbPattern.matches(imdb)) return@Callable null
                JSONObject().put("type", "series").put("id", imdb).put("name", row.optString("name"))
                    .put("releaseInfo", row.optString("first_air_date").take(4)).put("description", row.str("overview"))
                    .put("poster", image(row.str("poster_path"), "w500")).put("background", image(row.str("backdrop_path"), "w1280"))
                    .put("imdbRating", row.optDouble("vote_average").takeIf { it.isFinite() && it > 0 }
                        ?.let { String.format(java.util.Locale.US, "%.1f", it) })
                    .put("episodes", episodes)
            }
        }
        return miniseriesWorkers.invokeAll(tasks, 15, TimeUnit.SECONDS).mapNotNull { runCatching { it.get() }.getOrNull() }
    }

    fun search(type: String, query: String): List<JSONObject> {
        if (cfg.tmdbKey != null) {
            val results = runCatching {
                withImdbIds(type, tmdb("search/${tmdbType(type)}", "language" to cfg.catalogLanguage,
                    "query" to query, "include_adult" to "false").optJSONArray("results"))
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

    private fun image(path: String?, size: String): String? =
        path?.takeIf { it.startsWith("/") }?.let { "https://image.tmdb.org/t/p/$size$it" }

    companion object {
        private const val CINEMETA = "https://v3-cinemeta.strem.io"
        private const val TMDB = "https://api.themoviedb.org/3"
        const val DISCOVER_PAGE_TARGET = 50
        private const val CATALOG_SCAN_LIMIT = 12

        // Keep TMDB's unfiltered offset. Include all matches from the last page so the next request cannot skip any.
        internal fun fillCatalogPage(skip: Int, fetch: (Int) -> Page): Page {
            val items = linkedMapOf<String, JSONObject>()
            var nextSkip: Int? = skip
            repeat(CATALOG_SCAN_LIMIT) {
                val offset = nextSkip ?: return Page(items.values.toList(), null)
                val page = fetch(offset)
                for (item in page.items) items.putIfAbsent(item.getString("id"), item)
                nextSkip = page.nextSkip
                if (items.size >= DISCOVER_PAGE_TARGET) return Page(items.values.toList(), nextSkip)
            }
            return Page(items.values.toList(), nextSkip)
        }

        private val ADULT_HISTORY_KEYWORDS = setOf(
            "erotica", "erotic", "erotic thriller", "eroticism", "softcore", "sexploitation",
            "hardcore pornography", "pornographic film", "softcore pornography", "hardcore sex", "explicit sex",
        )

        /** Discover catalog and Home row for complete mini-series; the option is the maximum number of episodes. */
        val MINISERIES = Catalog("series", "tmdb.miniseries", "Mini-series (complete)",
            listOf("Up to 10 episodes", "Up to 6 episodes", "Up to 8 episodes", "Up to 12 episodes", "Up to 15 episodes"),
            required = true, filterLabel = "Episodes")
    }
}
