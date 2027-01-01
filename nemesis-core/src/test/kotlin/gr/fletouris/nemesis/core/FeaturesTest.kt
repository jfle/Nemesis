package gr.fletouris.nemesis.core

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Ratings, favorites, Watchlist and notifications always address the server's id for a title, never the IMDb id. */
class FeaturesTest {
    private val key = SessionKey("inst", "p1")
    private fun obj(s: String) = Json.parseToJsonElement(s).jsonObject

    private class Server {
        val favorites = mutableSetOf<String>()
        val ratings = mutableMapOf<String, Double>()
        val watch = mutableListOf<JsonObject>()
        var notifRead = mutableSetOf<String>()
        val http = FakeHttp { r ->
            val path = r.url.substringAfter("8787").substringBefore('?')
            val body = r.body?.let { Json.parseToJsonElement(it).jsonObject }
            when {
                path == "/api/libraries" -> ok("""{"libraries":[{"id":"lib","isDefault":true}]}""")
                path == "/api/libraries/lib/items" -> ok("""{"items":[{"id":"item-bb","libraryId":"lib","mediaType":"series","tmdbId":"1396","title":"Breaking Bad","externalIds":{"imdb":"tt0903747"},"state":{}}],"hasMore":false}""")
                path == "/api/history" -> ok("""{"items":[],"hasMore":false}""")
                path == "/api/history/continue-watching" -> ok("""{"items":[]}""")
                path == "/api/ratings" && r.method == "PUT" -> { ratings[body!!.str("mediaType") + "/" + body.str("tmdbId")] = body["rating"]!!.jsonPrimitive.double; ok("{}") }
                path.startsWith("/api/ratings/") && r.method == "DELETE" -> { ratings.remove(path.removePrefix("/api/ratings/")); ok("""{"removed":true}""") }
                path.startsWith("/api/ratings/") -> ratings[path.removePrefix("/api/ratings/")]
                    ?.let { ok("""{"rating":{"rating":$it}}""") } ?: ok("""{"rating":null}""")
                path == "/api/favorites" && r.method == "PUT" -> { favorites += body!!.str("mediaType") + "/" + body.str("tmdbId"); ok("{}", 201) }
                path.startsWith("/api/favorites/") && r.method == "DELETE" -> { favorites.remove(path.removePrefix("/api/favorites/")); ok("{}") }
                path.startsWith("/api/favorites/") -> ok("""{"favorite":${path.removePrefix("/api/favorites/") in favorites}}""")
                path == "/api/lists" -> ok("""{"lists":[{"id":"custom1","kind":"custom","isSystem":false},{"id":"wl","kind":"watchlist","isSystem":true}]}""")
                path == "/api/lists/wl" -> ok("""{"list":{"id":"wl","kind":"watchlist","items":${JsonArray(watch)}}}""")
                path == "/api/lists/wl/items" -> {
                    if (watch.any { it.str("tmdbId") == body!!.str("tmdbId") }) err(409, "conflict")
                    else { watch += body!!; ok("{}", 201) }
                }
                path.startsWith("/api/lists/wl/items/") && r.method == "DELETE" -> {
                    val id = path.substringAfterLast('/')
                    if (watch.removeIf { it.str("tmdbId") == id }) ok("{}") else err(404, "not_found")
                }
                path == "/api/notifications" -> ok("""{"notifications":[{"id":"n1","seriesTmdbId":"1396","season":5,"episode":16,"title":"Felina","readAt":null}],"unreadCount":1}""")
                path == "/api/notifications/n1/read" -> { notifRead += "n1"; ok("{}") }
                path == "/api/notifications/read-all" -> { notifRead += "all"; ok("""{"updated":1}""") }
                else -> err(404, "not_found")
            }
        }
    }

    private fun setup(): Pair<Server, NemesisFeatures> {
        val server = Server()
        val clock = FakeClock()
        val store = MemStore().apply { save(StoredSession(key, "A", "R", clock.now, 900_000, null)) }
        val client = NemesisClient(server.http, store, clock, "http://h:8787").also { it.key = key }
        val sync = NemesisSync(client, MemKv(), { emptyMap() }, { _, _ -> null }, clock)
        sync.pull()
        return server to NemesisFeatures(client, sync)
    }

    private fun Server.noImdbWrites() = assertTrue(http.requests.none { it.url.contains("tt0903747") || it.body?.contains("tt0903747") == true })

    @Test fun ratingUsesMappedIdAndHalfStars() {
        val (server, f) = setup()
        f.rate("series", "tt0903747", 8.3)
        assertEquals(8.5, server.ratings["series/1396"]!!, 0.0)
        assertEquals(8.5, f.titleState("series", "tt0903747").rating!!, 0.0)
        f.rate("series", "tt0903747", null)
        assertNull(f.titleState("series", "tt0903747").rating)
        server.noImdbWrites()
    }

    @Test fun favoriteAndWatchlistUseMappedId() {
        val (server, f) = setup()
        f.favorite("series", "tt0903747", true)
        f.watchlist("series", "tt0903747", true, "Breaking Bad", "https://img/p.jpg")
        f.watchlist("series", "tt0903747", true) // already there: 409 is fine
        val s = f.titleState("series", "tt0903747")
        assertTrue(s.favorite); assertTrue(s.inWatchlist)
        assertEquals(setOf("series/1396"), server.favorites)
        assertEquals("1396", server.watch.single().str("tmdbId"))
        f.favorite("series", "tt0903747", false)
        f.watchlist("series", "tt0903747", false)
        f.watchlist("series", "tt0903747", false) // already gone: 404 is fine
        assertFalse(f.titleState("series", "tt0903747").favorite)
        assertTrue(server.watch.isEmpty())
        server.noImdbWrites()
        // Adding to the Watchlist never creates a library item.
        assertTrue(server.http.requests.none { it.method == "POST" && it.url.contains("/api/libraries/") })
    }

    @Test fun unknownTitleFallsBackToImdbId() {
        val (server, f) = setup()
        f.favorite("movie", "tt0133093", true)
        assertEquals(setOf("movie/tt0133093"), server.favorites)
    }

    @Test fun notificationsCarryPlayerIds() {
        val (server, f) = setup()
        val n = f.notifications()["notifications"]!!.jsonArray.single().jsonObject
        assertEquals("tt0903747", n.str("imdbId"))
        assertEquals("tt0903747:5:16", n.str("videoId"))
        f.markRead("n1"); f.markRead(null)
        assertEquals(setOf("n1", "all"), server.notifRead)
    }

    @Test fun changeFeedRefetchesOnConnectAndOnChange() {
        val (_, f) = setup()
        val clock = FakeClock()
        val store = MemStore().apply { save(StoredSession(key, "A", "R", clock.now, 900_000, null)) }
        val client = NemesisClient(FakeHttp { ok("{}") }, store, clock, "http://h:8787").also { it.key = key }
        val seen = mutableListOf<HttpRequest>()
        val calls = CountDownLatch(2)
        val stream = object : StreamTransport {
            var n = 0
            override fun stream(request: HttpRequest, onLine: (String) -> Boolean): Int {
                seen += request
                if (n++ > 0) { Thread.sleep(10_000); return 200 }
                onLine("event: ready"); onLine("data: {}"); onLine("")
                Thread.sleep(150)
                onLine("event: heartbeat"); onLine("")
                onLine("event: change"); onLine("data: {}"); onLine("")
                Thread.sleep(10_000)
                return 200
            }
        }
        val feed = ChangeFeed(client, stream, { calls.countDown(); true }, debounceMs = 50)
        feed.start()
        assertTrue(calls.await(3, TimeUnit.SECONDS))
        feed.stop()
        assertEquals("Bearer A", seen.first().headers["authorization"])
        assertTrue(seen.first().url.endsWith("/api/events"))
        assertNotNull(f)
    }

    @Test fun restartReplacesASilentConnectionAndRefetches() {
        val clock = FakeClock()
        val store = MemStore().apply { save(StoredSession(key, "A", "R", clock.now, 900_000, null)) }
        val client = NemesisClient(FakeHttp { ok("{}") }, store, clock, "http://h:8787").also { it.key = key }
        val opened = java.util.concurrent.atomic.AtomicInteger()
        val refetches = java.util.concurrent.Semaphore(0)
        val stream = object : StreamTransport {
            override fun stream(request: HttpRequest, onLine: (String) -> Boolean): Int {
                opened.incrementAndGet()
                onLine("event: ready")
                Thread.sleep(10_000) // standby: nothing arrives and nothing fails
                return 200
            }
        }
        val feed = ChangeFeed(client, stream, { refetches.release(); true }, debounceMs = 50)
        feed.start()
        assertTrue(refetches.tryAcquire(3, TimeUnit.SECONDS))
        feed.start() // what returning to the app did when the old connection was still registered
        assertFalse(refetches.tryAcquire(300, TimeUnit.MILLISECONDS))
        feed.restart()
        assertTrue(refetches.tryAcquire(3, TimeUnit.SECONDS))
        assertEquals(2, opened.get())
        feed.stop()
    }

    @Test fun failedRefetchRepeatsUntilItWorksAndThenStaysQuiet() {
        val clock = FakeClock()
        val store = MemStore().apply { save(StoredSession(key, "A", "R", clock.now, 900_000, null)) }
        val client = NemesisClient(FakeHttp { ok("{}") }, store, clock, "http://h:8787").also { it.key = key }
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val stream = object : StreamTransport {
            override fun stream(request: HttpRequest, onLine: (String) -> Boolean): Int {
                onLine("event: ready")
                repeat(100) { Thread.sleep(50); onLine("event: heartbeat") }
                return 200
            }
        }
        val feed = ChangeFeed(client, stream, { calls.incrementAndGet() == 3 }, debounceMs = 20, retryMs = 50)
        feed.start()
        Thread.sleep(1_500)
        feed.stop()
        assertEquals(3, calls.get()) // two failures, one success, and heartbeats never trigger a refetch
    }
}

/** Optional TMDB enrichment through the server's metadata. */
class EnrichmentTest {
    private val key = SessionKey("inst", "p1")

    private fun setup(metadata: Boolean): Pair<FakeHttp, NemesisSync> {
        val http = FakeHttp { r ->
            val path = r.url.substringAfter("8787").substringBefore('?')
            when (path) {
                "/api/libraries" -> ok("""{"libraries":[{"id":"lib","isDefault":true}]}""")
                "/api/libraries/lib/items" -> ok("""{"items":[{"id":"item-m","libraryId":"lib","mediaType":"movie","tmdbId":"603","title":"The Matrix","externalIds":{},"state":{}}],"hasMore":false}""")
                "/api/history" -> ok("""{"items":[],"hasMore":false}""")
                "/api/history/continue-watching" -> ok("""{"items":[]}""")
                "/api/metadata/movie/603" -> ok("""{"details":{"externalIds":{"imdb":"tt0133093"}}}""")
                "/api/metadata/series/1396" -> ok("""{"details":{"externalIds":{"imdb":"tt0903747"}}}""")
                "/api/calendar" -> ok("""{"events":[{"seriesTmdbId":"1396","seriesTitle":"Breaking Bad","season":6,"episode":1,"episodeTitle":"Pilot","airDate":"2027-01-05"}]}""")
                else -> err(404, "not_found")
            }
        }
        val clock = FakeClock()
        val store = MemStore().apply { save(StoredSession(key, "A", "R", clock.now, 900_000, null)) }
        val client = NemesisClient(http, store, clock, "http://h:8787").also { it.key = key }
        val sync = NemesisSync(client, MemKv(), { emptyMap() }, { _, _ -> null }, clock).also { it.metadataConfigured = metadata }
        return http to sync
    }

    @Test fun tmdbOnlyItemGetsImdbIdFromServerMetadata() {
        val (_, sync) = setup(true)
        val doc = sync.pull().single()
        assertEquals("tt0133093", doc.str("_id"))
        assertEquals(ItemRef("603", "movie", "item-m"), sync.refFor("tt0133093"))
        assertEquals(0, sync.status().skippedNoImdb)
    }

    @Test fun withoutMetadataTheItemIsSkippedAndCounted() {
        val (http, sync) = setup(false)
        assertTrue(sync.pull().isEmpty())
        assertEquals(1, sync.status().skippedNoImdb)
        assertTrue(http.requests.none { it.url.contains("/api/metadata/") })
    }

    @Test fun calendarMapsToPlayerIds() {
        val (http, sync) = setup(true)
        val f = NemesisFeatures(NemesisClient(http, MemStore().apply { save(StoredSession(key, "A", "R", 1_000_000L, 900_000, null)) }, FakeClock(), "http://h:8787").also { it.key = key }, sync)
        val e = f.calendar(60)!!.single()
        assertEquals("tt0903747", e.str("imdbId"))
        assertNull(NemesisFeatures(NemesisClient(http, MemStore(), FakeClock(), "http://h:8787"), setup(false).second).calendar(60))
    }
}

/** IMDb id lookups: the server's key names, and misses that do not stick forever (6.0.1). */
class ImdbLookupTest {
    private val key = SessionKey("inst", "p1")
    private var metaStatus = 200
    private var metaBody = """{"details":{"externalIds":{"imdb_id":"tt0133093","tvdb_id":"1"}}}"""

    private fun setup(kv: MemKv, clock: FakeClock): Pair<FakeHttp, NemesisSync> {
        val http = FakeHttp { r ->
            when (r.url.substringAfter("8787").substringBefore('?')) {
                "/api/libraries" -> ok("""{"libraries":[{"id":"lib","isDefault":true}]}""")
                "/api/libraries/lib/items" -> ok("""{"items":[{"id":"item-m","libraryId":"lib","mediaType":"movie","tmdbId":"603","title":"The Matrix","externalIds":{},"state":{}}],"hasMore":false}""")
                "/api/history" -> ok("""{"items":[],"hasMore":false}""")
                "/api/history/continue-watching" -> ok("""{"items":[]}""")
                "/api/metadata/movie/603" -> if (metaStatus == 200) ok(metaBody) else err(metaStatus, "unavailable")
                else -> err(404, "not_found")
            }
        }
        val store = MemStore().apply { save(StoredSession(key, "A", "R", clock.now, 900_000_000, null)) }
        val client = NemesisClient(http, store, clock, "http://h:8787").also { it.key = key }
        return http to NemesisSync(client, kv, { emptyMap() }, { _, _ -> null }, clock).also { it.metadataConfigured = true }
    }
    private fun metaCalls(http: FakeHttp) = http.requests.count { it.url.contains("/api/metadata/") }

    @Test fun readsTmdbImdbIdKey() {
        val (_, s) = setup(MemKv(), FakeClock())
        assertEquals("tt0133093", s.pull().single().str("_id"))
    }

    @Test fun oldForeverMissesAreDroppedOnUpgrade() {
        val kv = MemKv().apply { write("imdbIds", """{"movie:603":""}""") }
        val (http, s) = setup(kv, FakeClock())
        assertEquals("tt0133093", s.pull().single().str("_id"))
        assertEquals(1, metaCalls(http))
    }

    @Test fun missIsRetriedAfterADay() {
        metaBody = """{"details":{"externalIds":{}}}"""
        val kv = MemKv(); val clock = FakeClock()
        val (http, s) = setup(kv, clock)
        assertTrue(s.pull().isEmpty())
        assertTrue(s.pull().isEmpty())
        assertEquals(1, metaCalls(http)) // cached miss
        metaBody = """{"details":{"externalIds":{"imdb":"tt0133093"}}}"""
        clock.now += NemesisSync.MISS_TTL_MS + 1
        assertEquals("tt0133093", s.pull().single().str("_id"))
        assertEquals(2, metaCalls(http))
    }

    @Test fun serverErrorsAreNotCached() {
        metaStatus = 503
        val (http, s) = setup(MemKv(), FakeClock())
        assertTrue(s.pull().isEmpty())
        metaStatus = 200
        assertEquals("tt0133093", s.pull().single().str("_id"))
        assertEquals(2, metaCalls(http))
    }
}
