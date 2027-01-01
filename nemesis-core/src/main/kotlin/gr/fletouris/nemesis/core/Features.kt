package gr.fletouris.nemesis.core

import kotlinx.serialization.json.*
import java.io.IOException

/**
 * Owned-data features beyond the library: ratings, favorites, the Watchlist and
 * new-episode notifications. Every call uses the server's id for the title (mapped from the player's IMDb id).
 */
class NemesisFeatures(private val client: NemesisClient, private val sync: NemesisSync) {
    data class TitleState(val rating: Double?, val favorite: Boolean, val inWatchlist: Boolean)

    @Volatile private var watchlistId: String? = null

    private fun target(type: String, imdbId: String): Pair<String, String> {
        require(type == "movie" || type == "series") { "Unknown title type" }
        return type to (sync.refFor(imdbId)?.tmdbId ?: imdbId)
    }
    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun titleState(type: String, imdbId: String): TitleState {
        val (t, id) = target(type, imdbId)
        val rating = (client.call("GET", "/api/ratings/${enc(t)}/${enc(id)}").json["rating"] as? JsonObject)?.num("rating")
        val favorite = client.call("GET", "/api/favorites/${enc(t)}/${enc(id)}").json.bool("favorite")
        val list = watchlist()
        val inList = list?.let { l -> (l["items"] as? JsonArray)?.any { (it as? JsonObject)?.let { i -> i.str("tmdbId") == id && i.str("mediaType") == t } == true } } ?: false
        return TitleState(rating, favorite, inList)
    }

    /** Half stars from 0.5 to 10; null clears the rating. */
    fun rate(type: String, imdbId: String, rating: Double?) {
        val (t, id) = target(type, imdbId)
        if (rating == null) { client.call("DELETE", "/api/ratings/${enc(t)}/${enc(id)}"); return }
        client.call("PUT", "/api/ratings", body = buildJsonObject {
            put("mediaType", t); put("tmdbId", id); put("rating", (Math.round(rating.coerceIn(0.5, 10.0) * 2) / 2.0))
        })
    }

    fun favorite(type: String, imdbId: String, on: Boolean) {
        val (t, id) = target(type, imdbId)
        if (on) client.call("PUT", "/api/favorites", body = buildJsonObject { put("mediaType", t); put("tmdbId", id) })
        else client.call("DELETE", "/api/favorites/${enc(t)}/${enc(id)}")
    }

    /** Adds to or removes from the system Watchlist (separate from the library: adding never creates a library item). */
    fun watchlist(type: String, imdbId: String, on: Boolean, title: String? = null, poster: String? = null) {
        val (t, id) = target(type, imdbId)
        val listId = watchlistId ?: watchlist()?.str("id") ?: throw NemesisException("The server has no Watchlist.")
        if (on) {
            try {
                client.call("POST", "/api/lists/${enc(listId)}/items", body = buildJsonObject {
                    put("mediaType", t); put("tmdbId", id)
                    title?.take(300)?.let { put("title", it) }; poster?.takeIf { it.startsWith("http") }?.take(2048)?.let { put("poster", it) }
                })
            } catch (e: NemesisException) { if (e.status != 409) throw e } // already on the list
        } else try { client.call("DELETE", "/api/lists/${enc(listId)}/items/${enc(t)}/${enc(id)}") }
            catch (e: NemesisException) { if (e.status != 404) throw e }
    }

    /** The Watchlist with its items (system list, kind "watchlist", first in the server's order). */
    fun watchlist(): JsonObject? {
        val lists = (client.call("GET", "/api/lists").json["lists"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val summary = lists.firstOrNull { it.str("kind") == "watchlist" } ?: lists.firstOrNull { it.bool("isSystem") } ?: return null
        watchlistId = summary.str("id")
        return client.call("GET", "/api/lists/${enc(summary.str("id")!!)}").json["list"] as? JsonObject
    }

    /** New-episode notifications, each with the player's IMDb id and episode id where known. */
    fun notifications(unreadOnly: Boolean = false): JsonObject {
        val j = client.call("GET", "/api/notifications", mapOf("unread" to unreadOnly.toString())).json
        val items = (j["notifications"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty().map { n ->
            val imdb = n.str("seriesTmdbId")?.let { sync.imdbFor("series", it) }
            JsonObject(n + buildJsonObject {
                put("imdbId", imdb)
                if (imdb != null) put("videoId", "$imdb:${n.int("season")}:${n.int("episode")}")
            })
        }
        return buildJsonObject { put("notifications", JsonArray(items)); put("unreadCount", j.int("unreadCount")) }
    }

    /**
     * Upcoming episodes of library series from the server (TMDB air dates), each with the player's IMDb id. Null when
     * the server has no metadata provider, so the caller keeps its own calendar.
     */
    fun calendar(days: Int = 30): List<JsonObject>? {
        if (!sync.metadataConfigured) return null
        val events = (client.call("GET", "/api/calendar", mapOf("days" to days.coerceIn(1, 90).toString())).json["events"] as? JsonArray)
            ?.mapNotNull { it as? JsonObject } ?: return null
        return events.mapNotNull { e ->
            val imdb = e.str("seriesTmdbId")?.let { sync.imdbFor("series", it) } ?: return@mapNotNull null
            JsonObject(e + ("imdbId" to JsonPrimitive(imdb)))
        }
    }

    fun markRead(id: String?) {
        if (id == null) client.call("POST", "/api/notifications/read-all")
        else client.call("POST", "/api/notifications/${enc(id)}/read")
    }
}

/** Streaming HTTP port for Server-Sent Events. [onLine] returns false to stop reading. */
interface StreamTransport {
    @Throws(IOException::class)
    fun stream(request: HttpRequest, onLine: (String) -> Boolean): Int
    /** Aborts a stream that is blocked reading (called from another thread by [ChangeFeed.stop]). */
    fun cancel() {}
}

/**
 * The server's change feed (`GET /api/events`). Calls [onChange] (debounced) after each `change` event and once
 * after every (re)connect, so views refetch what changed while offline. Reconnects with back-off until [stop].
 * [onChange] returns false when the refetch failed; it is then repeated with back-off, as nothing else polls.
 */
class ChangeFeed(private val client: NemesisClient, private val stream: StreamTransport, private val onChange: () -> Boolean,
                 private val log: (String) -> Unit = {}, private val debounceMs: Long = 2_000,
                 private val maxBackoffMs: Long = 10_000,
                 private val retryMs: Long = 5_000) {
    @Volatile private var running = false
    @Volatile private var generation = 0
    @Volatile private var thread: Thread? = null
    @Volatile private var pendingAt = 0L

    @Synchronized fun start() {
        if (running) return
        running = true
        val gen = ++generation
        thread = Thread({ loop(gen) }, "nemesis-events").apply { isDaemon = true; start() }
    }

    @Synchronized fun stop() {
        running = false; generation++
        thread?.interrupt(); thread = null
        runCatching { stream.cancel() }
    }

    /** Opens a new connection: after standby the old one can look alive for a minute while it delivers nothing. */
    @Synchronized fun restart() { stop(); start() }

    val isRunning: Boolean get() = running

    private fun live(gen: Int) = running && generation == gen

    private fun loop(gen: Int) {
        var backoff = 2_000L
        while (live(gen)) {
            try {
                val token = client.bearer()
                var connected = false
                val status = stream.stream(HttpRequest("GET", joinUrl(client.baseUrl, "/api/events"),
                    mapOf("accept" to "text/event-stream", "authorization" to "Bearer $token"), timeoutMs = 0)) { line ->
                    if (!connected) { connected = true; backoff = 2_000L; schedule(gen) }
                    if (line.startsWith("event:") && line.substringAfter(':').trim() == "change") schedule(gen)
                    live(gen)
                }
                if (status == 401) client.call("GET", "/api/auth/me") // refreshes, or reports a dead session
            } catch (e: SessionDeadException) {
                log("change feed stopped: session ended")
                synchronized(this) { if (generation == gen) running = false }
                return
            } catch (e: InterruptedException) { return }
            catch (e: Exception) { if (live(gen)) log("change feed reconnecting (${e.javaClass.simpleName})") }
            if (!live(gen)) return
            try { Thread.sleep(backoff) } catch (_: InterruptedException) { return }
            backoff = (backoff * 2).coerceAtMost(maxBackoffMs)
        }
    }

    private fun schedule(gen: Int) {
        if (!live(gen)) return // a closing connection must not cancel the new one's refetch
        val at = System.nanoTime()
        pendingAt = at
        Thread {
            var wait = debounceMs
            var retry = retryMs
            while (true) {
                try { Thread.sleep(wait) } catch (_: InterruptedException) { return@Thread }
                if (pendingAt != at || !live(gen)) return@Thread
                val done = runCatching(onChange).onFailure { log("refetch failed: ${it.javaClass.simpleName}") }.getOrDefault(false)
                if (done) return@Thread
                wait = retry
                retry = (retry * 2).coerceAtMost(60_000)
            }
        }.apply { isDaemon = true }.start()
    }
}
