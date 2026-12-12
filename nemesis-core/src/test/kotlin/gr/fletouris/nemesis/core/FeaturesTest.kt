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
        val feed = ChangeFeed(client, stream, { calls.countDown() }, debounceMs = 50)
        feed.start()
        assertTrue(calls.await(3, TimeUnit.SECONDS))
        feed.stop()
        assertEquals("Bearer A", seen.first().headers["authorization"])
        assertTrue(seen.first().url.endsWith("/api/events"))
        assertNotNull(f)
    }
}
