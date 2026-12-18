package gr.fletouris.nemesis.core

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

private fun obj(s: String) = Json.parseToJsonElement(s).jsonObject
private val st = { o: JsonObject -> o["state"]!!.jsonObject }

class TranslationTest {
    private val eps = listOf("tt2:1:1", "tt2:1:2", "tt2:1:3", "tt2:2:1")

    @Test fun movieWatchedAndInProgress() {
        val items = listOf(
            obj("""{"id":"i1","mediaType":"movie","tmdbId":"603","title":"The Matrix","year":1999,"runtimeMinutes":136,"externalIds":{"imdb":"tt1"},"addedAt":"2024-01-01T00:00:00Z","updatedAt":"2024-01-02T00:00:00Z","state":{"noNotif":false}}"""),
            obj("""{"id":"i3","mediaType":"movie","tmdbId":"tt3","title":"Heat","state":{}}"""),
        )
        val history = listOf(
            obj("""{"mediaType":"movie","tmdbId":"603","season":null,"episode":null,"watched":true,"inProgress":false,"plays":2,"durationSeconds":8160,"lastWatchedAt":"2024-02-01T00:00:00Z"}"""),
            obj("""{"mediaType":"movie","tmdbId":"tt3","watched":false,"inProgress":true,"playheadSeconds":600,"durationSeconds":6000,"lastWatchedAt":"2024-03-01T00:00:00Z"}"""),
        )
        val r = LibraryItemTranslation.translate(items, history, emptyList(), { null })
        val matrix = r.items.first { it.str("_id") == "tt1" }
        assertEquals("The Matrix", matrix.str("name")); assertEquals("136 min", matrix.str("runtime"))
        assertEquals(1, st(matrix).int("flaggedWatched")); assertEquals(2, st(matrix).int("timesWatched"))
        assertEquals(0L, st(matrix).long("timeOffset"))
        val heat = r.items.first { it.str("_id") == "tt3" }
        assertEquals(600_000L, st(heat).long("timeOffset")); assertEquals(6_000_000L, st(heat).long("duration"))
        assertEquals(0, st(heat).int("flaggedWatched"))
        assertEquals(ItemRef("603", "movie", "i1"), r.index["tt1"])
    }

    @Test fun seriesWatchedSetBecomesBitfield() {
        val items = listOf(obj("""{"id":"s","mediaType":"series","tmdbId":"1399","title":"Show","externalIds":{"imdb":"tt2"},"state":{}}"""))
        val history = listOf(
            obj("""{"mediaType":"series","tmdbId":"1399","season":1,"episode":1,"watched":true,"lastWatchedAt":"2024-01-01T00:00:00Z","durationSeconds":3000}"""),
            obj("""{"mediaType":"series","tmdbId":"1399","season":2,"episode":1,"watched":true,"lastWatchedAt":"2024-01-03T00:00:00Z"}"""),
            obj("""{"mediaType":"series","tmdbId":"1399","season":1,"episode":3,"watched":false,"inProgress":true,"playheadSeconds":120,"durationSeconds":3000,"lastWatchedAt":"2024-01-02T00:00:00Z"}"""),
        )
        val r = LibraryItemTranslation.translate(items, history, emptyList(), { if (it == "tt2") eps else null })
        val show = r.items.single()
        assertEquals(false, st(show).bool("seriesComplete"))
        fun complete(ids: List<String>) = st(LibraryItemTranslation.translate(items, history, emptyList(), { ids }).items.single()).bool("seriesComplete")
        assertTrue(complete(listOf("tt2:0:1", "tt2:1:1", "tt2:2:1")))
        assertEquals(false, complete(emptyList()))
        assertEquals(false, complete(listOf("tt2:1:1", "tt2:1:2", "tt2:2:1")))
        assertEquals(setOf("tt2:1:1", "tt2:2:1"), WatchedField.decode(st(show).str("watched")!!, eps))
        assertEquals("tt2:2:1", st(show).str("video_id")); assertEquals(2, st(show).int("timesWatched"))
        assertEquals(0L, st(show).long("timeOffset")) // the latest episode was finished
    }

    @Test fun pureTmdbItemsAreSkippedAndCounted() {
        val r = LibraryItemTranslation.translate(listOf(obj("""{"id":"x","mediaType":"movie","tmdbId":"42","title":"No IMDb","state":{}}""")),
            emptyList(), emptyList(), { null })
        assertTrue(r.items.isEmpty()); assertEquals(1, r.skippedNoImdb)
    }

    @Test fun continueWatchingOutsideLibraryBecomesTemp() {
        val cw = listOf(obj("""{"mediaType":"movie","tmdbId":"tt9","watched":false,"inProgress":true,"playheadSeconds":300,"durationSeconds":3000,"lastWatchedAt":"2024-05-01T00:00:00Z"}"""))
        val r = LibraryItemTranslation.translate(emptyList(), cw, cw, { null }, meta = { _, _ -> TitleMeta("Nine", "https://p/9.jpg") })
        val item = r.items.single()
        assertTrue(item.bool("temp")); assertTrue(item.bool("removed")); assertEquals("Nine", item.str("name"))
        assertEquals(300_000L, st(item).long("timeOffset")); assertNull(r.index["tt9"]!!.itemId)
    }
}

class DiffTest {
    private val eps = listOf("tt2:1:1", "tt2:1:2", "tt2:1:3")
    private fun series(watched: Set<String>, video: String? = null, offset: Long = 0, duration: Long = 0, removed: Boolean = false, temp: Boolean = false) = buildJsonObject {
        put("_id", "tt2"); put("type", "series"); put("name", "Show"); put("removed", removed); put("temp", temp)
        putJsonObject("state") {
            put("watched", WatchedField.encode(watched, eps)); put("video_id", video); put("timeOffset", offset); put("duration", duration)
            put("lastWatched", "2024-06-01T10:00:00Z")
        }
    }
    private val ref = ItemRef("1399", "series", "item-1")
    private fun events(ops: List<LibraryDiff.Op>) = ops.filter { it.path == "/api/viewing/events" }.map { obj(it.body!!) }

    @Test fun newWatchedBitSendsExactlyOneEvent() {
        val ops = LibraryDiff.diff(series(setOf("tt2:1:1")), series(setOf("tt2:1:1", "tt2:1:2")), ref, "lib", eps, 0)
        val e = events(ops).single()
        assertEquals("watched", e.str("eventType")); assertEquals(2, e.int("episode")); assertEquals("1399", e.str("tmdbId"))
        assertEquals("2024-06-01T10:00:00Z", e.str("occurredAt"))
    }

    @Test fun clearedBitSendsUnwatched() {
        val e = events(LibraryDiff.diff(series(setOf("tt2:1:1", "tt2:1:2")), series(setOf("tt2:1:1")), ref, "lib", eps, 0)).single()
        assertEquals("unwatched", e.str("eventType")); assertEquals(2, e.int("episode"))
    }

    @Test fun smallProgressMovesAreCoalesced() {
        val a = series(emptySet(), "tt2:1:3", 600_000, 3_000_000)
        assertTrue(LibraryDiff.diff(a, series(emptySet(), "tt2:1:3", 603_000, 3_000_000), ref, "lib", eps, 0).isEmpty())
        val e = events(LibraryDiff.diff(a, series(emptySet(), "tt2:1:3", 900_000, 3_000_000), ref, "lib", eps, 0)).single()
        assertEquals("progress", e.str("eventType")); assertEquals(900.0, e.num("positionSeconds")!!, 0.01)
    }

    @Test fun ninetyFivePercentIsWatched() {
        val e = events(LibraryDiff.diff(series(emptySet(), "tt2:1:3", 600_000, 3_000_000), series(emptySet(), "tt2:1:3", 2_900_000, 3_000_000), ref, "lib", eps, 0)).single()
        assertEquals("watched", e.str("eventType")); assertEquals(3000.0, e.num("positionSeconds")!!, 0.01)
    }

    @Test fun addRemoveAndTempNeverCreatesItems() {
        val add = LibraryDiff.diff(series(emptySet(), removed = true, temp = true), series(emptySet()), ItemRef("tt2", "series", null), "lib", eps, 0)
        assertEquals("/api/libraries/lib/items", add.single().path)
        assertEquals("tt2", obj(add.single().body!!)["externalIds"]!!.jsonObject.str("imdb"))
        val remove = LibraryDiff.diff(series(emptySet()), series(emptySet(), removed = true), ref, "lib", eps, 0)
        assertEquals(LibraryDiff.Op("DELETE", "/api/library/items/item-1"), remove.single())
        val temp = LibraryDiff.diff(null, series(emptySet(), "tt2:1:1", 120_000, 3_000_000, removed = true, temp = true), null, "lib", eps, 0)
        assertTrue(temp.none { it.path.contains("/items") }); assertEquals("progress", events(temp).single().str("eventType"))
    }

    @Test fun movieWatchedAndDismiss() {
        fun movie(times: Int, flagged: Int, offset: Long, video: String? = null) = buildJsonObject {
            put("_id", "tt1"); put("type", "movie"); put("removed", false); put("temp", false)
            putJsonObject("state") { put("timesWatched", times); put("flaggedWatched", flagged); put("timeOffset", offset); put("duration", 6_000_000); put("video_id", video) }
        }
        val r = ItemRef("603", "movie", "i1")
        assertEquals("watched", events(LibraryDiff.diff(movie(0, 0, 0), movie(1, 1, 0), r, "lib", null, 0)).single().str("eventType"))
        assertEquals("unwatched", events(LibraryDiff.diff(movie(1, 1, 0), movie(0, 0, 0), r, "lib", null, 0)).single().str("eventType"))
        assertEquals("/api/library/dismissals", LibraryDiff.diff(movie(0, 0, 600_000), movie(0, 0, 0), r, "lib", null, 0).single().path)
    }
}

class DeltaSyncTest {
    private val key = SessionKey("inst", "p1")
    private fun sync(http: FakeHttp, kv: MemKv = MemKv(), clock: FakeClock = FakeClock()): NemesisSync {
        val store = MemStore().apply { save(StoredSession(key, "A", "R", clock.now, 900_000, null)) }
        val client = NemesisClient(http, store, clock, "http://h:8787").also { it.key = key }
        return NemesisSync(client, kv, { emptyMap() }, { _, _ -> null }, clock)
    }

    @Test fun pullsDeltaAndFallsBackToCacheOffline() {
        val clock = FakeClock()
        var online = true
        var sinceSeen: String? = "none"
        val http = FakeHttp { r ->
            if (!online) throw IOException("offline")
            assertTrue(r.url.contains("/api/sync/library"))
            val since = Regex("[?&]since=([^&]+)").find(r.url)?.groupValues?.get(1)
                ?.let { java.net.URLDecoder.decode(it, "UTF-8") }
            sinceSeen = since
            when (since) {
                null -> ok("""{"libraryId":"lib","cursor":"2024-01-01T00:00:01Z","full":true,
                    "items":[{"id":"i1","mediaType":"movie","tmdbId":"603","title":"Matrix","externalIds":{"imdb":"tt1"},"state":{}}],
                    "removed":[],"history":[],"continueWatching":[]}""")
                else -> ok("""{"libraryId":"lib","cursor":"2024-01-01T00:00:02Z","full":false,
                    "items":[],"removed":[],"history":[],"continueWatching":[]}""")
            }
        }
        val kv = MemKv()
        val s = sync(http, kv, clock)
        val first = s.pull()
        assertEquals(null, sinceSeen)
        assertEquals("Matrix", first.single().str("name"))
        val second = s.pull()
        assertEquals("2024-01-01T00:00:01Z", sinceSeen)
        assertEquals("Matrix", second.single().str("name"))

        // Offline now: the saved library is returned instead of throwing.
        online = false
        val offline = s.pull()
        assertEquals("Matrix", offline.single().str("name"))
        assertTrue(s.status().offline)
        // A fresh instance (app restart) also serves the cache offline.
        val again = sync(http, kv, clock)
        online = true
        val third = again.pull()
        assertEquals("Matrix", third.single().str("name"))
        assertEquals("2024-01-01T00:00:02Z", sinceSeen)
        assertFalse(again.status().offline)
    }
}

class MemKv : KeyValueStore {
    val map = mutableMapOf<String, String>()
    override fun read(name: String) = map[name]
    override fun write(name: String, value: String?) { if (value == null) map.remove(name) else map[name] = value }
}

class OutboxTest {
    private val key = SessionKey("inst", "p1")
    private fun client(http: FakeHttp, clock: FakeClock): NemesisClient {
        val store = MemStore().apply { save(StoredSession(key, "A", "R", clock.now, 900_000, null)) }
        return NemesisClient(http, store, clock, "http://h:8787").also { it.key = key }
    }

    @Test fun offlineChangesReplayOnceInOrder() {
        val clock = FakeClock()
        var online = false
        val http = FakeHttp { r ->
            if (!online) throw IOException("offline")
            when {
                r.url.contains("/api/viewing/events") -> ok("""{"event":{}}""", 201)
                else -> ok("{}")
            }
        }
        val kv = MemKv()
        val sync = NemesisSync(client(http, clock), kv, { emptyMap() }, { _, _ -> null }, clock)
        fun movie(times: Int) = buildJsonObject {
            put("_id", "tt1"); put("type", "movie"); put("removed", true); put("temp", true)
            putJsonObject("state") { put("timesWatched", times); put("flaggedWatched", if (times > 0) 1 else 0) }
        }
        sync.push(listOf(movie(1)))
        sync.push(listOf(movie(0)))
        assertEquals(2, sync.status().pending)
        // A fresh instance (app restart) still has the queue.
        val again = NemesisSync(client(http, clock), kv, { emptyMap() }, { _, _ -> null }, clock)
        online = true
        http.requests.clear() // failed offline attempts
        assertTrue(again.flush())
        val sent = http.requests.filter { it.url.endsWith("/api/viewing/events") }.map { obj(it.body!!).str("eventType") }
        assertEquals(listOf("watched", "unwatched"), sent)
        assertEquals(0, again.status().pending)
        assertTrue(again.flush())
        assertEquals(2, http.requests.count { it.url.endsWith("/api/viewing/events") }) // nothing re-sent
    }

    @Test fun rejectedCallIsDroppedNotRetriedForever() {
        val clock = FakeClock()
        val http = FakeHttp { r -> if (r.url.contains("/events")) err(400, "bad_request") else ok("{}") }
        val sync = NemesisSync(client(http, clock), MemKv(), { emptyMap() }, { _, _ -> null }, clock)
        sync.push(listOf(buildJsonObject { put("_id", "tt1"); put("type", "movie"); put("temp", true); put("removed", true)
            putJsonObject("state") { put("timesWatched", 1) } }))
        assertEquals(0, sync.status().pending)
    }
}

class EndpointTest {
    @Test fun ordersLanFirstThenLastGoodRemoteThenOtherRemotes() {
        val nabu = "https://x.ui.nabu.casa/api/hassio_ingress/t"; val dyn = "https://home.dyndns.org:8443"; val ip = "https://203.0.113.7:8443"
        val p = ServerProfile("i", "n", listOf(nabu, "http://192.168.1.5:8787", dyn, ip), dyn, null, null)
        assertEquals(listOf("http://192.168.1.5:8787", dyn, nabu, ip), EndpointSelector.ordered(p))
    }

    @Test fun pinsRoundTripAndHostKeys() {
        val p = ServerProfile("i", "n", listOf("https://203.0.113.7:8443"), null, null, null, pins = mapOf("203.0.113.7:8443" to "AB:CD"))
        assertEquals(p, ServerProfile.fromJson(p.toJson()))
        assertEquals("home.dyndns.org:443", ServerProfile.hostKey("https://Home.DynDNS.org/"))
        assertEquals("203.0.113.7:8443", ServerProfile.hostKey("https://203.0.113.7:8443"))
    }

    @Test fun picksFirstMatchingInstance() {
        val http = FakeHttp { r ->
            when {
                r.url.startsWith("http://a") -> throw IOException("down")
                r.url.endsWith("/health") -> ok("""{"status":"ok"}""")
                r.url.startsWith("http://b") -> ok("""{"instanceId":"other"}""")
                else -> ok("""{"instanceId":"inst","name":"Home"}""")
            }
        }
        val probes = EndpointSelector(http, 500).race(listOf("http://a", "http://b", "http://c"), "inst")
        assertEquals("http://c", probes.last { it.ok }.baseUrl)
        assertEquals(listOf(false, false, true), probes.map { it.ok })
    }

    @Test fun privateRanges() {
        assertTrue(EndpointSelector.isPrivate("http://10.0.0.2:8787"))
        assertTrue(EndpointSelector.isPrivate("http://homeassistant.local:8787"))
        assertFalse(EndpointSelector.isPrivate("https://example.com"))
        assertFalse(EndpointSelector.isPrivate("http://172.32.0.1"))
    }
}

/** the player's IMDb ids and the server's ids are different namespaces. */
class IdentityTest {
    private val key = SessionKey("inst", "p1")

    /** A tiny in-memory server: one library holding Breaking Bad under TMDB id 1396, with imdb tt0903747. */
    private class FakeServer {
        val items = mutableListOf(obj("""{"id":"item-bb","libraryId":"lib","mediaType":"series","tmdbId":"1396","title":"Breaking Bad","externalIds":{"imdb":"tt0903747","tmdb":"1396"},"state":{}}"""))
        val events = mutableListOf<JsonObject>()
        val http = FakeHttp { r ->
            val path = r.url.substringAfter("8787").substringBefore('?')
            when {
                path == "/api/libraries" -> ok("""{"libraries":[{"id":"lib","isDefault":true}]}""")
                path == "/api/libraries/lib/items" && r.method == "GET" -> ok("""{"items":${JsonArray(items)},"hasMore":false}""")
                path == "/api/libraries/lib/items" && r.method == "POST" -> {
                    val body = obj(r.body!!)
                    val existing = items.indexOfFirst { it.str("tmdbId") == body.str("tmdbId") }
                    val item = JsonObject(body + mapOf("id" to JsonPrimitive("item-${items.size}"), "libraryId" to JsonPrimitive("lib")))
                    if (existing >= 0) items[existing] = item else items += item
                    ok("""{"item":$item}""", 201)
                }
                path == "/api/history" -> ok("""{"items":[{"mediaType":"series","tmdbId":"1396","season":1,"episode":1,"watched":true,"lastWatchedAt":"2024-01-01T00:00:00Z"}],"hasMore":false}""")
                path == "/api/history/continue-watching" -> ok("""{"items":[]}""")
                path == "/api/viewing/events" -> { events += obj(r.body!!); ok("""{"event":{}}""", 201) }
                else -> ok("{}")
            }
        }
    }

    private fun sync(server: FakeServer, clock: FakeClock = FakeClock()): NemesisSync {
        val store = MemStore().apply { save(StoredSession(key, "A", "R", clock.now, 900_000, null)) }
        val client = NemesisClient(server.http, store, clock, "http://h:8787").also { it.key = key }
        val eps = listOf("tt0903747:1:1", "tt0903747:1:2", "tt0903747:1:3")
        return NemesisSync(client, MemKv(), { ids -> ids.associateWith { eps } }, { _, _ -> null }, clock)
    }

    @Test fun previewPrecedesHistoryAndDoesNotReplaceWatchedState() {
        val server = FakeServer()
        var delivered = false
        val rows = sync(server).pull { preview ->
            assertTrue(server.http.requests.none { it.url.contains("/api/history") })
            assertTrue(preview.any { it.str("_id") == "tt0903747" })
            delivered = true
        }
        assertTrue(delivered)
        assertTrue(rows.single { it.str("_id") == "tt0903747" }["state"]!!.jsonObject.str("watched") != null)
    }

    @Test fun diffForImdbIdWritesToMappedServerId() {
        val server = FakeServer()
        val s = sync(server)
        val doc = s.pull().single { it.str("_id") == "tt0903747" }
        assertEquals(ItemRef("1396", "series", "item-bb"), s.refFor("tt0903747"))
        val eps = listOf("tt0903747:1:1", "tt0903747:1:2", "tt0903747:1:3")
        val next = JsonObject(doc + ("state" to JsonObject(doc["state"]!!.jsonObject +
            ("watched" to JsonPrimitive(WatchedField.encode(setOf("tt0903747:1:1", "tt0903747:1:2"), eps))))))
        s.push(listOf(next))
        val e = server.events.single()
        assertEquals("1396", e.str("tmdbId")); assertEquals(2, e.int("episode"))
        assertTrue(server.http.requests.none { it.body?.contains("\"tmdbId\":\"tt0903747\"") == true })
    }

    @Test fun firstPlaybackSyncDoesNotDuplicateItems() {
        val server = FakeServer()
        val s = sync(server)
        val doc = s.pull().single()
        val before = server.items.size
        // First playback on this device: progress on episode 3.
        val played = JsonObject(doc + ("state" to JsonObject(doc["state"]!!.jsonObject + mapOf(
            "video_id" to JsonPrimitive("tt0903747:1:3"), "timeOffset" to JsonPrimitive(600_000), "duration" to JsonPrimitive(3_000_000)))))
        s.push(listOf(played))
        assertEquals(before, server.items.size)
        assertTrue(server.http.requests.none { it.method == "POST" && it.url.endsWith("/items") })
        assertEquals("1396", server.events.single().str("tmdbId"))
        // A device with no snapshot yet that sees the title as a library item also never re-creates it.
        val fresh = LibraryDiff.diff(null, played, ItemRef("1396", "series", "item-bb"), "lib", null, 0)
        assertTrue(fresh.none { it.path.endsWith("/items") })
    }

    @Test fun unknownTitleFallsBackToImdbIdOnlyThen() {
        val add = LibraryDiff.diff(null, buildJsonObject { put("_id", "tt7777777"); put("type", "movie"); put("name", "New"); put("removed", false); put("temp", false)
            putJsonObject("state") {} }, null, "lib", null, 0)
        assertEquals("tt7777777", obj(add.single().body!!).str("tmdbId"))
    }
}
