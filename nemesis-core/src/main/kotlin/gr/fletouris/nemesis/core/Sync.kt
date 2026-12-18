package gr.fletouris.nemesis.core

import kotlinx.serialization.json.*
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Small persistent key/value port for sync state (snapshot, outbox). Device-local, never replicated or backed up. */
interface KeyValueStore {
    fun read(name: String): String?
    fun write(name: String, value: String?)
}

/** Ordered episode ids (`tt…:season:episode`) per series IMDb id; missing ids are left out. */
fun interface VideoIdSource { fun videoIds(imdbIds: List<String>): Map<String, List<String>> }

/** Name and poster for a title by IMDb id (the player's own metadata source). */
fun interface MetaSource { fun meta(mediaType: String, imdbId: String): TitleMeta? }

/** One paired server. Base URLs may hold an ingress capability token: store this like a credential. */
data class ServerProfile(
    val instanceId: String, val name: String, val baseUrls: List<String>, val lastGood: String?,
    val profileId: String?, val profileName: String?, val metadataConfigured: Boolean = false,
    /** Self-signed certificates the user confirmed, by "host:port" -> SHA-256 of the certificate (hex, colons). */
    val pins: Map<String, String> = emptyMap(),
) {
    fun toJson() = buildJsonObject {
        put("instanceId", instanceId); put("name", name); putJsonArray("baseUrls") { baseUrls.forEach { add(it) } }
        put("lastGood", lastGood); put("profileId", profileId); put("profileName", profileName)
        put("metadataConfigured", metadataConfigured)
        putJsonObject("pins") { pins.forEach { (k, v) -> put(k, v) } }
    }
    companion object {
        fun fromJson(j: JsonObject) = ServerProfile(
            j.str("instanceId") ?: "", j.str("name") ?: "AtlasMedia",
            (j["baseUrls"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(),
            j.str("lastGood"), j.str("profileId"), j.str("profileName"), j.bool("metadataConfigured"),
            (j["pins"] as? JsonObject)?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }?.toMap().orEmpty(),
        )
        /** "host:port" of a base URL, the key for [pins]. */
        fun hostKey(url: String): String? = runCatching {
            val u = java.net.URI(url); val host = u.host?.lowercase() ?: return null
            "$host:${if (u.port > 0) u.port else if (u.scheme == "https") 443 else 80}"
        }.getOrNull()
    }
}

/**
 * Picks the base URL to use: candidates are probed at the same time with short timeouts;
 * the first in priority order (last good, LAN, cloud, manual) that answers `/health` and reports the expected
 * instance wins. Never keyed by URL: [expectedInstance] null accepts any instance (first setup).
 */
class EndpointSelector(private val http: HttpTransport, private val timeoutMs: Int = 2_500) {
    data class Probe(val baseUrl: String, val ok: Boolean, val instance: InstanceInfo?, val error: String?)

    fun probe(base: String, expectedInstance: String?): Probe = try {
        val health = http.execute(HttpRequest("GET", joinUrl(base, "/health"), mapOf("accept" to "application/json"), timeoutMs = timeoutMs))
        if (health.status !in 200..299) Probe(base, false, null, "health answered HTTP ${health.status}")
        else {
            val api = http.execute(HttpRequest("GET", joinUrl(base, "/api"), mapOf("accept" to "application/json"), timeoutMs = timeoutMs))
            val j = NemesisClient.parseObject(api.body)
            val id = j.str("instanceId")
            when {
                api.status !in 200..299 || id == null -> Probe(base, false, null, "not an AtlasMedia server")
                expectedInstance != null && id != expectedInstance -> Probe(base, false, null, "a different AtlasMedia server")
                else -> Probe(base, true, InstanceInfo(j.str("name") ?: "AtlasMedia", j.str("version") ?: "", id,
                    (j["config"] as? JsonObject)?.str("metadata") == "configured"), null)
            }
        }
    } catch (e: javax.net.ssl.SSLException) { Probe(base, false, null, CERT_ERROR) }
    catch (e: IOException) { Probe(base, false, null, "unreachable") }

    /** All probes, in priority order. The winner is the first with [Probe.ok]. */
    fun race(candidates: List<String>, expectedInstance: String?): List<Probe> {
        val list = candidates.map { it.trim().trimEnd('/') }.filter { it.isNotEmpty() }.distinct()
        if (list.isEmpty()) return emptyList()
        val pool = Executors.newFixedThreadPool(list.size.coerceAtMost(6))
        try {
            val futures = list.map { base -> pool.submit(Callable { probe(base, expectedInstance) }) }
            val deadline = System.currentTimeMillis() + timeoutMs * 2 + 500
            val results = mutableListOf<Probe>()
            for ((i, f) in futures.withIndex()) {
                val wait = (deadline - System.currentTimeMillis()).coerceAtLeast(1)
                val r = runCatching { f.get(wait, TimeUnit.MILLISECONDS) }.getOrElse { Probe(list[i], false, null, "timed out") }
                results += r
                if (r.ok) { futures.drop(i + 1).forEach { it.cancel(true) }; break }
            }
            return results
        } finally { pool.shutdownNow() }
    }

    companion object {
        /** Probe error when TLS fails: an untrusted (self-signed) certificate, or one that no longer matches its pin. */
        const val CERT_ERROR = "certificate not trusted"

        /**
         * Priority order: home network first (the last good LAN address before other LAN ones), then the last good
         * remote address, then HTTPS remote addresses (Home Assistant Cloud, DynDNS name, public IP) as entered.
         * All are probed at once, so an unreachable LAN address only costs the probe timeout when away from home.
         */
        fun ordered(profile: ServerProfile): List<String> {
            val all = profile.baseUrls.distinct()
            val lan = all.filter { isPrivate(it) }.sortedByDescending { it == profile.lastGood }
            val remote = all.filter { !isPrivate(it) }.sortedByDescending { it == profile.lastGood }
            return lan + remote.filter { it.startsWith("https://") } + remote.filter { !it.startsWith("https://") }
        }

        fun isPrivate(url: String): Boolean {
            val host = runCatching { java.net.URI(url).host }.getOrNull()?.lowercase() ?: return false
            if (host.endsWith(".local") || host == "localhost" || host == "homeassistant") return true
            val p = host.split('.').mapNotNull { it.toIntOrNull() }
            if (p.size != 4) return false
            return p[0] == 10 || p[0] == 127 || (p[0] == 192 && p[1] == 168) || (p[0] == 172 && p[1] in 16..31) ||
                (p[0] == 169 && p[1] == 254) || (p[0] == 100 && p[1] in 64..127)
        }
    }
}

/**
 * Library sync against a paired server: the read path builds the player's library items, the write path diffs changed
 * documents against the last synced snapshot and runs the resulting calls through an ordered, persistent outbox.
 * A document's snapshot only advances after every call for it succeeded.
 */
class NemesisSync(
    private val client: NemesisClient,
    private val store: KeyValueStore,
    private val videos: VideoIdSource,
    private val meta: MetaSource,
    private val clock: Clock = SystemClock,
    private val log: (String) -> Unit = {},
) {
    data class Status(val pending: Int, val lastError: String?, val skippedNoImdb: Int, val lastPullMs: Long,
                      val offline: Boolean = false)

    private val lock = Any()
    private var snapshot: MutableMap<String, JsonObject> = loadDocs("snapshot")
    private var index: MutableMap<String, ItemRef> = loadIndex()
    private var defaultLibraryId: String? = store.read("defaultLibrary")
    private var serverLibraryId: String? = store.read("serverLibraryId")
    private var syncCursor: String? = store.read("syncCursor")
    private var rawItems: MutableMap<String, JsonObject> = loadById("rawItems")
    private var rawHistory: MutableMap<String, JsonObject> = loadByKey("rawHistory") { historyKey(it) }
    private var rawCw: MutableList<JsonObject> = ((parse("rawCw") as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()).toMutableList()
    private val videoIdCache: MutableMap<String, List<String>> = loadStringLists("videoIdsCache")
    private val metaCache: MutableMap<String, JsonObject> = loadByKey("metaCache") { it.str("_key") ?: "" }
    private var outbox: MutableList<JsonObject> = loadOutbox()
    // Misses from older versions were stored as "" forever: drop them so those titles are looked up again.
    private val imdbCache: MutableMap<String, String> = loadMap("imdbIds").filterValues { it.isNotEmpty() }.toMutableMap()
    @Volatile var metadataConfigured = false
    @Volatile private var lastError: String? = null
    @Volatile private var skipped = 0
    @Volatile private var lastPull = 0L
    @Volatile private var offline = false

    fun status() = Status(synchronized(lock) { outbox.size }, lastError, skipped, lastPull, offline)

    /** Read path. Pending local changes are sent first; any still pending are laid over the server state.
     * Online sync is incremental through `/api/sync/library` (falling back to the older full endpoints).
     * When the server is unreachable the last saved library is returned instead of failing. */
    fun pull(onLibrary: ((List<JsonObject>) -> Unit)? = null): List<JsonObject> {
        flush()
        try {
            val result = onlinePull(onLibrary)
            offline = false
            lastError = null
            return result
        } catch (e: SessionDeadException) {
            throw e
        } catch (e: IOException) {
            offline = true
            if (hasCached()) { lastError = null; return cachedDocs() }
            lastError = "The server is unreachable."
            throw e
        } catch (e: NemesisException) {
            if (e.status == 0 || e.status >= 500 || e.status == 429) {
                offline = true
                if (hasCached()) { lastError = null; return cachedDocs() }
            }
            throw e
        }
    }

    private fun hasCached(): Boolean = synchronized(lock) {
        snapshot.isNotEmpty() || syncCursor != null || rawItems.isNotEmpty()
    }

    private fun cachedDocs(): List<JsonObject> = synchronized(lock) {
        val pending = outbox.mapNotNull { (it["doc"] as? JsonObject)?.let { d -> d.str("_id")!! to d } }.toMap()
        (snapshot + pending).values.toList()
    }

    private fun onlinePull(onLibrary: ((List<JsonObject>) -> Unit)?): List<JsonObject> {
        val cursor = synchronized(lock) { syncCursor }
        val response = try {
            client.call("GET", "/api/sync/library", if (cursor != null) mapOf("since" to cursor) else emptyMap())
        } catch (e: NemesisException) {
            if (e.status == 404) null else throw e
        }
        if (response != null) {
            val j = response.json
            if (j.containsKey("cursor") && j.containsKey("items")) {
                val full = cursor == null || j.bool("full")
                applyDelta(j, full)
                val preview = cachedDocs()
                if (onLibrary != null && preview.isNotEmpty()) onLibrary(preview)
                return translateRaw()
            }
        }
        return legacyPull(onLibrary)
    }

    private fun applyDelta(j: JsonObject, full: Boolean) = synchronized(lock) {
        if (full) { rawItems.clear(); rawHistory.clear(); rawCw.clear() }
        serverLibraryId = j.str("libraryId")
        if (serverLibraryId != null) defaultLibraryId = serverLibraryId
        j.str("cursor")?.let { syncCursor = it }
        (j["items"] as? JsonArray)?.forEach { el ->
            (el as? JsonObject)?.str("id")?.let { id ->
                val type = el.str("mediaType"); val tmdb = el.str("tmdbId")
                if (type != null && tmdb != null) rawItems.entries.removeIf { (key, old) ->
                    key != id && old.str("mediaType") == type && old.str("tmdbId") == tmdb
                }
                rawItems[id] = el
            }
        }
        (j["removed"] as? JsonArray)?.forEach { el ->
            (el as? JsonObject)?.str("id")?.let { id -> rawItems.remove(id) }
        }
        (j["history"] as? JsonArray)?.forEach { el ->
            (el as? JsonObject)?.let { rawHistory[historyKey(it)] = it }
        }
        (j["continueWatching"] as? JsonArray)?.let { arr ->
            rawCw.clear()
            arr.forEach { (it as? JsonObject)?.let { o -> rawCw += o } }
        }
        persistRaw()
    }

    private fun historyKey(o: JsonObject): String = listOf(
        o.str("mediaType") ?: "", o.str("tmdbId") ?: "",
        (o["season"] as? JsonPrimitive)?.contentOrNull ?: "",
        (o["episode"] as? JsonPrimitive)?.contentOrNull ?: "",
    ).joinToString("|")

    private data class SnapshotState(val items: List<JsonObject>, val history: List<JsonObject>, val cw: List<JsonObject>, val default: String?)

    private fun translateRaw(): List<JsonObject> {
        val s = synchronized(lock) {
            SnapshotState(rawItems.values.toList(), rawHistory.values.toList(), rawCw.toList(), defaultLibraryId)
        }
        return translateLists(s.items, s.history, s.cw, s.default)
    }

    private fun translateLists(items: List<JsonObject>, history: List<JsonObject>, cw: List<JsonObject>,
                               libId: String?): List<JsonObject> {
        // TMDB enrichment: titles the server knows only by TMDB id get their IMDb id from the server's metadata
        // (cached; at most MAX_LOOKUPS_PER_PULL new lookups per pull, the rest follow on later pulls).
        var lookups = 0
        fun lookup(type: String, tmdb: String): String? {
            val cached = LibraryItemTranslation.isImdb(tmdb) || cachedImdb("$type:$tmdb") != null
            if (!cached) { if (!metadataConfigured || lookups >= MAX_LOOKUPS_PER_PULL) return null; lookups++ }
            return resolveImdb(type, tmdb)
        }
        fun itemImdb(item: JsonObject) = LibraryItemTranslation.imdbOf(item)
            ?: item.str("mediaType")?.let { t -> item.str("tmdbId")?.let { lookup(t, it) } }
        val seriesImdb = (items.filter { it.str("mediaType") == "series" }.mapNotNull(::itemImdb) +
            cw.filter { it.str("mediaType") == "series" }.mapNotNull { e -> e.str("tmdbId")?.let { lookup("series", it) } })
            .distinct()
        val videoIds = ensureVideoIds(seriesImdb)
        val result = LibraryItemTranslation.translate(items, history, cw, { videoIds[it] }, ::lookup, ::cachedMeta)
        // Every history target the server knows also maps imdbId -> server id, so a write for a watched title that
        // is neither in the library nor in Continue watching still lands on the server's existing target.
        val historyIndex = LinkedHashMap<String, ItemRef>()
        for (e in history) {
            val type = e.str("mediaType") ?: continue
            val tmdb = e.str("tmdbId") ?: continue
            if (result.index.values.any { it.tmdbId == tmdb && it.mediaType == type } || historyIndex.values.any { it.tmdbId == tmdb }) continue
            val imdb = lookup(type, tmdb) ?: continue
            if (imdb !in result.index) historyIndex[imdb] = ItemRef(tmdb, type, null)
        }
        synchronized(lock) {
            defaultLibraryId = libId
            snapshot = result.items.associateBy { it.str("_id")!! }.toMutableMap()
            index = (historyIndex + result.index).toMutableMap()
            skipped = result.skippedNoImdb
            lastPull = clock.nowMs()
            persist()
            val pending = outbox.mapNotNull { (it["doc"] as? JsonObject)?.let { d -> d.str("_id")!! to d } }.toMap()
            return (snapshot + pending).values.toList()
        }
    }

    private fun legacyPull(onLibrary: ((List<JsonObject>) -> Unit)?): List<JsonObject> {
        val libraries = client.call("GET", "/api/libraries").json["libraries"] as? JsonArray ?: JsonArray(emptyList())
        val libs = libraries.mapNotNull { it as? JsonObject }
        val default = libs.firstOrNull { it.bool("isDefault") } ?: libs.firstOrNull()
        val items = default?.str("id")?.let { id -> paged("/api/libraries/${enc(id)}/items", emptyMap()) }.orEmpty()
        // Let a new device display saved titles before the history pages, episode
        // lists and optional metadata fetches. Never persist this partial view.
        if (onLibrary != null) {
            val preview = LibraryItemTranslation.translate(items, emptyList(), emptyList(), { null },
                { type, id -> if (LibraryItemTranslation.isImdb(id)) id else cachedImdb("$type:$id")?.getOrNull() })
            onLibrary(preview.items)
        }
        val history = paged("/api/history", emptyMap())
        val cw = (client.call("GET", "/api/history/continue-watching", mapOf("limit" to "100")).json["items"] as? JsonArray)
            ?.mapNotNull { it as? JsonObject }.orEmpty()
        synchronized(lock) {
            serverLibraryId = default?.str("id")
            defaultLibraryId = serverLibraryId
            syncCursor = null
            rawItems = items.mapNotNull { o -> o.str("id")?.let { it to o } }.toMap().toMutableMap()
            rawHistory = history.associateBy(::historyKey).toMutableMap()
            rawCw = cw.toMutableList()
            persistRaw()
        }
        return translateLists(items, history, cw, default?.str("id"))
    }

    private fun ensureVideoIds(ids: List<String>): Map<String, List<String>> {
        val out = HashMap<String, List<String>>()
        val missing = ids.filter { id ->
            val cached = synchronized(lock) { videoIdCache[id] }
            if (cached != null) out[id] = cached
            cached == null
        }
        if (missing.isNotEmpty()) {
            val fetched = runCatching { videos.videoIds(missing) }
                .onFailure { log("episode lists unavailable: ${it.javaClass.simpleName}") }
                .getOrDefault(emptyMap()).mapValues { WatchedField.order(it.value) }
            if (fetched.isNotEmpty()) synchronized(lock) {
                for ((id, list) in fetched) { videoIdCache[id] = list; out[id] = list }
                saveVideoIds()
            }
        }
        return out
    }

    private fun cachedMeta(type: String, imdbId: String): TitleMeta? {
        val key = "$type:$imdbId"
        synchronized(lock) { metaCache[key] }?.let { m -> return TitleMeta(m.str("name") ?: imdbId, m.str("poster")) }
        val m = runCatching { meta.meta(type, imdbId) }.getOrNull() ?: return null
        synchronized(lock) {
            metaCache[key] = buildJsonObject {
                put("_key", key); put("name", m.name)
                if (m.poster != null) put("poster", m.poster) else put("poster", JsonNull)
            }
            saveMeta()
        }
        return m
    }

    /** Write path: queue the calls for each changed document, then try to send them. Never throws for network errors. */
    fun push(docs: List<JsonObject>) {
        val series = docs.filter { it.str("type") == "series" }.mapNotNull { it.str("_id") }.distinct()
        val videoIds = if (series.isEmpty()) emptyMap() else runCatching { videos.videoIds(series) }.getOrDefault(emptyMap())
            .mapValues { WatchedField.order(it.value) }
        synchronized(lock) {
            for (doc in docs) {
                val id = doc.str("_id") ?: continue
                // Diff against the newest state this device already queued, so nothing is sent twice.
                val base = outbox.lastOrNull { (it["doc"] as? JsonObject)?.str("_id") == id }?.get("doc") as? JsonObject ?: snapshot[id]
                val ops = LibraryDiff.diff(base, doc, index[id], defaultLibraryId, videoIds[id], clock.nowMs())
                outbox += buildJsonObject {
                    put("doc", doc); put("done", 0)
                    putJsonArray("ops") { ops.forEach { add(it.toJson()) } }
                }
            }
            persist()
        }
        flush()
    }

    /** Replays the outbox once, in order. Stops at the first call that may succeed later (offline, 5xx, 429). */
    fun flush(): Boolean = synchronized(lock) {
        while (outbox.isNotEmpty()) {
            val entry = outbox.first()
            val ops = (entry["ops"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let(LibraryDiff.Op::fromJson) }.orEmpty()
            var done = entry.int("done")
            val doc = entry["doc"] as? JsonObject
            while (done < ops.size) {
                val op = ops[done]
                try {
                    val res = client.call(op.method, op.path, body = op.body?.let { Json.parseToJsonElement(it) })
                    if (op.method == "POST" && op.path.endsWith("/items") && doc != null) {
                        (res.json["item"] as? JsonObject)?.let { item ->
                            val tmdb = item.str("tmdbId"); val itemId = item.str("id")
                            if (tmdb != null) index[doc.str("_id")!!] = ItemRef(tmdb, item.str("mediaType") ?: doc.str("type")!!, itemId)
                        }
                    }
                    if (op.method == "DELETE" && doc != null) index[doc.str("_id")!!]?.let { index[doc.str("_id")!!] = it.copy(itemId = null) }
                } catch (e: SessionDeadException) {
                    lastError = "The server session ended. Pair this device again."
                    saveProgress(entry, done); return false
                } catch (e: NemesisException) {
                    if (e.status in 400..499 && e.status !in setOf(401, 408, 429)) {
                        // The server will never accept this call: drop it, never retry it forever.
                        log("sync call dropped (HTTP ${e.status} ${e.code ?: ""})")
                    } else { lastError = e.message; saveProgress(entry, done); return false }
                } catch (e: IOException) {
                    lastError = "The server is unreachable. Changes are kept and sent later."
                    saveProgress(entry, done); return false
                }
                done++
            }
            outbox.removeAt(0)
            if (doc != null) snapshot[doc.str("_id")!!] = doc
            persist()
        }
        lastError = null
        true
    }

    fun clear() = synchronized(lock) {
        snapshot.clear(); index.clear(); outbox.clear(); imdbCache.clear(); defaultLibraryId = null
        serverLibraryId = null; syncCursor = null
        rawItems.clear(); rawHistory.clear(); rawCw.clear(); videoIdCache.clear(); metaCache.clear()
        offline = false
        listOf("snapshot", "index", "outbox", "imdbIds", "defaultLibrary", "serverLibraryId", "syncCursor",
            "rawItems", "rawHistory", "rawCw", "videoIdsCache", "metaCache").forEach { store.write(it, null) }
    }

    fun snapshotDoc(id: String): JsonObject? = synchronized(lock) { snapshot[id] }

    // ------------------------------------------------------------------ helpers

    private fun paged(path: String, query: Map<String, String>): List<JsonObject> {
        val out = mutableListOf<JsonObject>()
        var offset = 0
        while (true) {
            val j = client.call("GET", path, query + mapOf("limit" to "200", "offset" to offset.toString())).json
            val page = (j["items"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
            out += page
            offset += page.size
            if (!j.bool("hasMore") || page.isEmpty() || offset >= 50_000) return out
        }
    }

    /** Cached answer for a server id: the IMDb id, a recent miss (null), or not cached / miss expired (absent). */
    private fun cachedImdb(key: String): Result<String?>? = synchronized(lock) {
        val v = imdbCache[key] ?: return null
        when {
            LibraryItemTranslation.isImdb(v) -> Result.success(v)
            v.startsWith(MISS) && clock.nowMs() - (v.removePrefix(MISS).toLongOrNull() ?: 0L) < MISS_TTL_MS -> Result.success(null)
            else -> { imdbCache.remove(key); null }
        }
    }

    private fun resolveImdb(type: String, tmdbId: String): String? {
        if (LibraryItemTranslation.isImdb(tmdbId)) return tmdbId
        val key = "$type:$tmdbId"
        cachedImdb(key)?.let { return it.getOrNull() }
        if (!metadataConfigured) return null
        val found = runCatching {
            val details = client.call("GET", "/api/metadata/${enc(type)}/${enc(tmdbId)}").json["details"] as? JsonObject
            val ext = details?.get("externalIds") as? JsonObject
            // The server passes TMDB's external ids through: "imdb_id"; newer servers also send "imdb".
            listOfNotNull(ext?.str("imdb"), ext?.str("imdb_id"), details?.str("imdbId"), details?.str("imdb_id"))
                .firstOrNull(LibraryItemTranslation::isImdb)
        }
        // A miss (no IMDb id, or 404) is retried after a day; any other failure (offline, 5xx, 429) is not cached.
        if (found.isFailure && (found.exceptionOrNull() as? NemesisException)?.status != 404) return null
        synchronized(lock) {
            imdbCache[key] = found.getOrNull() ?: "$MISS${clock.nowMs()}"
            saveImdbCache()
        }
        return found.getOrNull()
    }

    private fun saveImdbCache() = store.write("imdbIds", JsonObject(imdbCache.mapValues { JsonPrimitive(it.value) }).toString())

    private fun saveProgress(entry: JsonObject, done: Int) {
        outbox[0] = JsonObject(entry + ("done" to JsonPrimitive(done)))
        persist()
    }

    private fun persist() {
        store.write("snapshot", JsonArray(snapshot.values.toList()).toString())
        store.write("index", JsonObject(index.mapValues { (_, r) -> buildJsonObject {
            put("tmdbId", r.tmdbId); put("mediaType", r.mediaType); put("itemId", r.itemId) } }).toString())
        store.write("outbox", JsonArray(outbox).toString())
        store.write("defaultLibrary", defaultLibraryId)
    }

    private fun persistRaw() {
        store.write("serverLibraryId", serverLibraryId)
        store.write("syncCursor", syncCursor)
        store.write("rawItems", JsonArray(rawItems.values.toList()).toString())
        store.write("rawHistory", JsonArray(rawHistory.values.toList()).toString())
        store.write("rawCw", JsonArray(rawCw).toString())
    }

    private fun saveVideoIds() {
        store.write("videoIdsCache", JsonObject(videoIdCache.mapValues { (_, list) ->
            JsonArray(list.map(::JsonPrimitive)) }).toString())
    }

    private fun saveMeta() {
        store.write("metaCache", JsonArray(metaCache.values.toList()).toString())
    }

    private fun loadById(name: String): MutableMap<String, JsonObject> =
        ((parse(name) as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty())
            .mapNotNull { o -> o.str("id")?.let { it to o } }.toMap().toMutableMap()

    private fun loadByKey(name: String, key: (JsonObject) -> String): MutableMap<String, JsonObject> =
        ((parse(name) as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty())
            .mapNotNull { o -> key(o).takeIf { it.isNotEmpty() }?.let { it to o } }
            .toMap().toMutableMap()

    private fun loadStringLists(name: String): MutableMap<String, List<String>> =
        ((parse(name) as? JsonObject).orEmpty()).mapNotNull { (k, v) ->
            val arr = v as? JsonArray ?: return@mapNotNull null
            k to arr.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        }.toMap().toMutableMap()

    private fun parse(name: String): JsonElement? = store.read(name)?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() }
    private fun loadDocs(name: String) = ((parse(name) as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty())
        .filter { it.str("_id") != null }.associateBy { it.str("_id")!! }.toMutableMap()
    private fun loadOutbox() = ((parse("outbox") as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()).toMutableList()
    private fun loadIndex() = ((parse("index") as? JsonObject).orEmpty()).mapNotNull { (k, v) ->
        val o = v as? JsonObject ?: return@mapNotNull null
        k to ItemRef(o.str("tmdbId") ?: return@mapNotNull null, o.str("mediaType") ?: "movie", o.str("itemId"))
    }.toMap().toMutableMap()
    private fun loadMap(name: String) = ((parse(name) as? JsonObject).orEmpty())
        .mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }.toMap().toMutableMap()

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** Player IMDb id for a server id: from the index, else the server's (cached) metadata. */
    fun imdbFor(mediaType: String, tmdbId: String): String? = synchronized(lock) {
        index.entries.firstOrNull { it.value.tmdbId == tmdbId && it.value.mediaType == mediaType }?.key
    } ?: resolveImdb(mediaType, tmdbId)

    /** Server id for a player IMDb id, when the server knows the title. */
    fun refFor(imdbId: String): ItemRef? = synchronized(lock) { index[imdbId] }

    companion object {
        const val MAX_LOOKUPS_PER_PULL = 100
        private const val MISS = "-"
        const val MISS_TTL_MS = 24 * 3_600_000L
    }
}
