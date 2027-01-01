package gr.fletouris.nemesis

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.zip.Inflater

/**
 * Account watch history (the "library" collection): what's been watched, what's in progress,
 * and per-episode watched flags decoded from the account's watched bit-field. Combined with AtlasMedia Player's own
 * playback progress. Cached on disk so it also works offline.
 */
class History(private val cfg: Config, private val account: LibraryAccount, private val client: AddonClient,
              dataDir: File, private val progress: () -> Progress) {
    private val file = File(dataDir, "history.json")
    @Volatile private var items: Map<String, JSONObject> = load()
    @Volatile private var fetchedAt = file.lastModified()
    private val scheduled = java.util.concurrent.atomic.AtomicBoolean()
    @Volatile var onRefresh: (() -> Unit)? = null
    @Volatile private var syncing = false
    @Volatile private var revision = 0L

    /** Increments only when the cached library documents actually change. */
    fun revision(): Long = revision

    /** Stable content fingerprint of the cached library documents, for derived card caches. */
    fun fingerprint(): Int = items.values.sortedBy { it.optString("_id") }
        .joinToString("\u0000") { it.toString() }.hashCode()

    private fun sameItems(a: Map<String, JSONObject>, b: Map<String, JSONObject>): Boolean =
        a.size == b.size && a.all { (k, v) -> b[k]?.toString() == v.toString() }

    fun health() = JSONObject().put("items", items.size).put("lastSync", fetchedAt)
        .put("sync", when {
            syncing -> "Syncing"
            refreshFailed -> "Offline cache"
            runCatching { Core.nemesis.offline() }.getOrDefault(false) -> "Offline cache"
            fetchedAt == 0L -> "Initial sync"
            System.currentTimeMillis() - fetchedAt > 360_000 -> "Delayed"
            else -> "Current"
        })

    fun schedule(force: Boolean = false) {
        if (account.accountId == null || (!force && !due()) || !scheduled.compareAndSet(false, true)) return
        Thread {
            try {
                val before = revision
                all(force, background = true)
                if (revision != before) {
                    Core.browse.invalidateHistory()
                    onRefresh?.invoke()
                }
            } finally { scheduled.set(false) }
        }.apply { name = "library-refresh"; priority = Thread.MIN_PRIORITY; start() }
    }

    private fun due() = System.currentTimeMillis().let {
        it - fetchedAt !in 0..300_000L && it - attemptedAt !in 0..30_000L
    }
    @Volatile private var attemptedAt = 0L

    @Volatile private var preview: Map<String, JSONObject> = emptyMap()
    @Volatile var refreshFailed = false
        private set
    fun displayItems() = items.ifEmpty { preview }
    private fun byId(a: JSONArray) = (0 until a.length()).map { a.getJSONObject(it) }
        .filter { it.optString("_id").startsWith("tt") }.associateBy { it.optString("_id") }

    private fun load(): Map<String, JSONObject> {
        val a = U.readJsonArray(file) ?: return emptyMap()
        return (0 until a.length()).map { a.getJSONObject(it) }.associateBy { it.optString("_id") }
    }

    /** Library items keyed by imdb id; refreshed from the account at most every 5 minutes. */
    fun all(force: Boolean = false, background: Boolean = false): Map<String, JSONObject> {
        val key = account.accountId ?: return emptyMap()
        if (!force && !background && (items.isNotEmpty() || fetchedAt > 0)) {
            schedule()
            return items
        }
        if (force || due()) synchronized(this) {
            if (force || due()) {
                syncing = true
                attemptedAt = System.currentTimeMillis()
                runCatching {
                    val a = if (items.isEmpty()) account.libraryItems { rows ->
                        if (account.accountId == key) preview = byId(rows)
                    } else account.libraryItems()
                    if (account.accountId == key) {
                        val next = byId(a)
                        val changed = !sameItems(items, next)
                        items = next
                        preview = emptyMap()
                        refreshFailed = false
                        // Offline, the account answers with its saved copy. That is not a sync: try again soon.
                        if (!runCatching { Core.nemesis.offline() }.getOrDefault(false)) fetchedAt = System.currentTimeMillis()
                        if (changed) {
                            revision++
                            U.writeAtomic(file, JSONArray(items.values).toString())
                        }
                    }
                }.onFailure { refreshFailed = true }
                syncing = false
            }
        }
        return items
    }

    @Synchronized fun clear() { preview = emptyMap(); refreshFailed = false; items = emptyMap(); fetchedAt = 0; attemptedAt = 0; file.delete(); revision++ }

    @Synchronized fun cleanAdultHistory(): JSONObject {
        val authKey = account.accountId
        fun cloudItems(): List<JSONObject> {
            if (authKey == null) return emptyList()
            if (account.accountId != authKey) throw ApiError(409, "The library account changed.")
            val history = account.libraryItems()
            if (account.accountId != authKey) throw ApiError(409, "The library account changed.")
            return (0 until history.length()).mapNotNull(history::optJSONObject)
        }
        val playbackCounters = listOf("timeWatched", "timeOffset", "overallTimeWatched", "timesWatched", "flaggedWatched")
        fun hasPlayback(item: JSONObject): Boolean {
            val state = item.optJSONObject("state") ?: return false
            return lastWatched(item) > 0L || state.str("watched") != null ||
                playbackCounters.any { state.optLong(it) > 0L }
        }
        fun titleId(id: String) = when {
            id.startsWith("tt") -> id.substringBefore(':')
            id.startsWith("tmdb:") -> id.split(':', limit = 3).take(2).joinToString(":")
            else -> id
        }
        val titles = mutableMapOf<String, String>()
        WatchNext.historyIds().forEach { titles[it] = "" }
        val local = progress().all()
        local.keys().forEach { id ->
            if (local.optJSONObject(id)?.has("updatedAt") == true) {
                val title = titleId(id)
                titles[title] = if (id.startsWith("$title:")) "series" else "movie"
            }
        }
        cloudItems().filter(::hasPlayback).forEach { item ->
            titles[item.getString("_id")] = item.optString("type")
        }
        val supported = titles.filterKeys(client.metadata::supportsHistoryId)
        val classification = client.metadata.classifyAdultHistory(supported)
        val matched = classification.filterValues { it == true }.keys
        val changes = if (matched.isEmpty()) emptyList() else cloudItems().filter {
            it.optString("_id") in matched && hasPlayback(it)
        }.onEach { item ->
            val state = item.getJSONObject("state")
            (playbackCounters + "duration").forEach { state.put(it, 0) }
            listOf("lastWatched", "video_id", "watched").forEach { state.put(it, JSONObject.NULL) }
            item.put("_mtime", iso(System.currentTimeMillis()))
        }
        if (changes.isNotEmpty()) {
            account.putLibraryItems(changes, authKey)
            items = items + changes.filter { it.optString("_id").startsWith("tt") }.associateBy { it.getString("_id") }
            revision++
            U.writeAtomic(file, JSONArray(items.values).toString())
        }
        val cleared = progress().clearPlayback { titleId(it) in matched }
        val launcherCleared = WatchNext.clearHistory(matched)
        return JSONObject().put("checked", titles.size).put("unclassified", classification.count { it.value == null })
            .put("otherSources", titles.size - supported.size)
            .put("cloudSignedIn", authKey != null).put("cloudCleared", changes.size).put("localCleared", cleared)
            .put("launcherCleared", launcherCleared)
    }

    private fun state(id: String) = all()[id]?.optJSONObject("state")

    /** Movie: "watched" | "progress" (with pct) | null */
    fun movieStatus(id: String, item: JSONObject? = all()[id]): JSONObject? {
        val st = item?.optJSONObject("state")
        val local = progress().get(id)?.takeUnless {
            shortLocal(it.optDouble("pos", 0.0), it.optDouble("dur", 0.0), it.optBoolean("finished")) ||
                (!it.optBoolean("finished") && watchedLaterElsewhere(st, lastWatched(item), it.optLong("updatedAt")))
        }
        val watched = (st != null && (st.optInt("flaggedWatched") == 1 || st.optInt("timesWatched") > 0)) || local?.optBoolean("finished") == true
        if (watched) return JSONObject().put("status", "watched")
        val pct = when {
            local != null && local.optDouble("dur", 0.0) > 0 -> local.optDouble("pos") / local.optDouble("dur")
            st != null && st.optLong("duration") > 0 && st.optLong("timeOffset") > 0 -> st.optLong("timeOffset").toDouble() / st.optLong("duration")
            else -> 0.0
        }
        return if (pct > 0.02) JSONObject().put("status", "progress").put("pct", (pct * 100).toInt()) else null
    }

    /* ---------------- test streams (under three minutes) ---------------- */

    /** True when a local resume point is shorter than three minutes and was not watched through. */
    private fun shortLocal(pos: Double, dur: Double, finished: Boolean): Boolean =
        !finished && pos > 0 && pos < SHORT_PLAY_SECONDS && (dur <= 0 || pos / dur < FINISHED_RATIO)

    /** True when the account's only trace of this title is under three minutes of playback. */
    fun isShortPlay(item: JSONObject?): Boolean = isShortPlayState(item?.optJSONObject("state"))

    /** Drops local resume points shorter than three minutes; subtitle choices are kept. */
    fun purgeLocalShortPlays(): Int = progress().purgeShortPlay(SHORT_PLAY_SECONDS)

    /**
     * Clears test streams from the account as well: anything played under three minutes loses its resume point,
     * its watched bit and its "last watched" stamp, so it leaves the library's watched state and Continue
     * watching. The downloaded files themselves are never touched.
     */
    @Synchronized fun purgeShortPlays(): JSONObject {
        val local = purgeLocalShortPlays()
        val key = account.accountId ?: return JSONObject().put("local", local).put("account", 0).put("signedIn", false)
        val current = account.libraryItems()
        val changes = mutableListOf<JSONObject>()
        for (i in 0 until current.length()) {
            val item = current.getJSONObject(i)
            if (!item.optString("_id").startsWith("tt") || !isShortPlay(item)) continue
            val state = item.optJSONObject("state") ?: continue
            listOf("timeWatched", "timeOffset", "overallTimeWatched", "timesWatched", "flaggedWatched", "duration")
                .forEach { state.put(it, 0) }
            listOf("lastWatched", "video_id", "watched").forEach { state.put(it, JSONObject.NULL) }
            item.put("_mtime", iso(System.currentTimeMillis()))
            changes += item
        }
        if (changes.isNotEmpty()) {
            account.putLibraryItems(changes, key)
            items = items + changes.associateBy { it.optString("_id") }
            revision++
            U.writeAtomic(file, JSONArray(items.values).toString())
        }
        return JSONObject().put("local", local).put("account", changes.size).put("signedIn", true)
    }

    /** The account's ordering of a series' videos (season, episode, release date) – the index base of the bit-field. */
    private fun videoIds(videos: JSONArray): List<String> {
        data class V(val id: String, val s: Long, val e: Long, val r: Long)
        return (0 until videos.length()).map { videos.getJSONObject(it) }.map { v ->
            V(v.optString("id"), if (v.has("season")) v.optLong("season") else Long.MIN_VALUE,
                if (v.has("episode")) v.optLong("episode") else if (v.has("number")) v.optLong("number") else Long.MIN_VALUE,
                v.str("released")?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: Long.MIN_VALUE)
        }.sortedWith(compareBy<V>({ it.s }, { it.e }, { it.r })).map { it.id }
    }

    /** Episode ids watched (account bit-field + flagged + AtlasMedia Player finished). */
    fun watchedEpisodes(imdbId: String, videos: JSONArray, item: JSONObject? = all()[imdbId]): Set<String> {
        val out = HashSet<String>()
        val st = item?.optJSONObject("state")
        val ids = videoIds(videos)
        st?.str("watched")?.let { out += decodeWatched(it, ids) }
        val all = progress().all()
        all.keys().forEach { k -> if (k.startsWith("$imdbId:") && all.optJSONObject(k)?.optBoolean("finished") == true) out += k }
        return out
    }

    /** Episode currently in progress on the account (id → pct). */
    fun episodeInProgress(imdbId: String): Pair<String, Int>? {
        val st = state(imdbId) ?: return null
        val vid = st.str("video_id") ?: return null
        val d = st.optLong("duration"); val o = st.optLong("timeOffset")
        return if (d > 0 && o > 0) vid to (o * 100 / d).toInt() else null
    }

    /**
     * The account's resume point for a movie or episode as (position ms, last watched epoch ms), read from the cached
     * library only (safe on the UI thread). Null when the account has no usable position for exactly this video.
     */
    fun remoteResume(mediaId: String): Pair<Long, Long>? {
        if (account.accountId == null || !cfg.progressSync) return null
        val p = U.parseId(mediaId)
        val st = items[p.imdbId]?.optJSONObject("state") ?: return null
        if (p.isEpisode && st.optString("video_id") != mediaId) return null
        val offset = st.optLong("timeOffset"); val duration = st.optLong("duration")
        if (offset < 30_000 || (duration > 0 && offset > duration * 0.92)) return null
        val at = st.str("lastWatched")?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L
        return offset to at
    }

    /** Refreshes the cached library in the background so the next resume sees positions saved on other devices. */
    fun refreshSoon() {
        if (account.accountId == null || !cfg.progressSync) return
        if (System.currentTimeMillis() - fetchedAt < 10_000) return
        schedule(force = true)
    }

    fun snapshot(): Map<String, JSONObject> = items

    fun lastWatched(id: String): Long = lastWatched(all()[id])

    fun lastWatched(item: JSONObject?): Long = item?.optJSONObject("state")?.str("lastWatched")
        ?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L

    private val dismissed by lazy { Core.app.getSharedPreferences("dismissed-titles", android.content.Context.MODE_PRIVATE) }
    private fun dismissKey(id: String) = "${account.accountId}:${U.parseId(id).imdbId}"
    fun isDismissed(id: String) = dismissed.getBoolean(dismissKey(id), false)

    /* ---------------- write-back to the account ---------------- */

    private fun iso(ms: Long) = java.time.Instant.ofEpochMilli(ms).toString()

    /** Copy of the item from the account (or a new "temp" item, as created for watched-but-not-added titles). */
    private fun itemFor(mediaId: String, titleType: String? = null): JSONObject? {
        val p = U.parseId(mediaId)
        val type = titleType ?: if (p.isEpisode) "series" else "movie"
        // The cached library (refreshed at most every 5 minutes), not a full server read on every write: the
        // server sync diffs against its own snapshot of the same read, so nothing stale is sent.
        val cur = all()[p.imdbId]
        if (cur != null) return JSONObject(cur.toString())
        val meta = runCatching { client.meta(type, p.imdbId) }.getOrNull() ?: return null
        val now = iso(System.currentTimeMillis())
        return JSONObject().put("_id", p.imdbId).put("name", meta.optString("name")).put("type", type)
            .put("poster", meta.str("poster") ?: JSONObject.NULL).put("posterShape", "poster").put("removed", true).put("temp", true)
            .put("_ctime", now).put("_mtime", now)
            .put("state", JSONObject().put("lastWatched", now).put("timeWatched", 0).put("timeOffset", 0).put("overallTimeWatched", 0)
                .put("timesWatched", 0).put("flaggedWatched", 0).put("duration", 0).put("video_id", JSONObject.NULL)
                .put("watched", JSONObject.NULL).put("noNotif", false))
            .put("behaviorHints", JSONObject().put("defaultVideoId", JSONObject.NULL).put("featuredVideoId", JSONObject.NULL).put("hasScheduledVideos", false))
    }

    private fun push(item: JSONObject) {
        val now = System.currentTimeMillis()
        item.put("_mtime", iso(now))
        account.putLibraryItems(listOf(item))
        items = items + (item.optString("_id") to item)
        revision++
        U.writeAtomic(file, JSONArray(items.values).toString())
    }

    @Synchronized fun editItem(id: String, type: String, action: String, season: Int = -1) {
        if (account.accountId == null) throw ApiError(401, "Sign in to your library account first.")
        val parsed = U.parseId(id)
        if (type !in setOf("movie", "series") || (parsed.isEpisode && type != "series")) throw ApiError(400, "Invalid title type.")
        val item = itemFor(id, type) ?: throw ApiError(404, "Title details are unavailable.")
        val state = item.getJSONObject("state")
        val priorVideo = state.str("video_id")
        when (action) {
            "add" -> item.put("removed", false).put("temp", false)
            "remove" -> item.put("removed", true).put("temp", false)
            "dismiss" -> state.put("timeOffset", 0).put("timeWatched", 0).put("video_id", JSONObject.NULL)
            "watched", "unwatched" -> {
                val watched = action == "watched"
                if (!parsed.isEpisode && type == "movie") {
                    state.put("flaggedWatched", if (watched) 1 else 0).put("timesWatched", if (watched) maxOf(1, state.optInt("timesWatched")) else 0)
                    state.put("timeOffset", 0)
                } else if (parsed.isEpisode) {
                    val videos = client.meta("series", parsed.imdbId)?.optJSONArray("videos") ?: throw ApiError(503, "Episode details are unavailable.")
                    val ids = videoIds(videos)
                    if (id !in ids) throw ApiError(404, "Episode not found.")
                    val old = state.str("watched")?.let { decodeWatched(it, ids) } ?: emptySet()
                    state.put("watched", encodeWatched(if (watched) old + id else old - id, ids) ?: JSONObject.NULL)
                    if (state.optString("video_id") == id) state.put("timeOffset", 0)
                } else throw ApiError(400, "Choose a specific episode.")
            }
            "season-watched", "season-unwatched" -> {
                if (parsed.isEpisode || type != "series" || season < 0) throw ApiError(400, "Choose a season.")
                val markWatched = action == "season-watched"
                val videos = client.meta("series", parsed.imdbId)?.optJSONArray("videos") ?: throw ApiError(503, "Episode details are unavailable.")
                val ids = videoIds(videos)
                val now = System.currentTimeMillis()
                val inSeason = mutableSetOf<String>()
                for (i in 0 until videos.length()) {
                    val v = videos.getJSONObject(i)
                    if (v.optInt("season", -1) != season) continue
                    val released = v.str("released")
                    val upcoming = released?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() > now }.getOrDefault(false) } ?: false
                    if (upcoming && markWatched) continue // not aired yet
                    val vid = v.optString("id"); if (vid.isEmpty()) continue
                    inSeason += vid
                }
                if (inSeason.isEmpty()) throw ApiError(404, "No episodes found in this season.")
                val old = state.str("watched")?.let { decodeWatched(it, ids) } ?: emptySet()
                state.put("watched", encodeWatched(if (markWatched) old + inSeason else old - inSeason, ids) ?: JSONObject.NULL)
                if (state.optString("video_id").startsWith("${parsed.imdbId}:$season:")) state.put("timeOffset", 0)
            }
            else -> throw ApiError(400, "Invalid library action.")
        }
        push(item)
        if (action == "dismiss") {
            dismissed.edit().putBoolean(dismissKey(id), true).apply()
            if (priorVideo?.startsWith("${parsed.imdbId}:") == true) progress().clear(priorVideo)
        }
        if (action in setOf("watched", "unwatched", "dismiss")) progress().clear(id)
    }

    @Volatile private var lastReport = 0L

    /**
     * During playback: keeps the server's resume point current (every 2 min) in case the app is never closed cleanly.
     * Each report is one small progress event on the AtlasMedia Server, so other devices resume close to here.
     */
    fun reportWhilePlaying(mediaId: String, posMs: Long, durMs: Long) {
        val now = System.currentTimeMillis()
        if (account.accountId == null || !cfg.progressSync || now - lastReport < 120_000) return
        if (durMs <= 0 || posMs.toDouble() / durMs > 0.92) return
        lastReport = now
        Thread { reportPosition(mediaId, posMs, durMs) }.start()
    }

    /** Called when playback is closed: resume point + "last watched", so Continue watching matches on every device. */
    @Synchronized fun reportPosition(mediaId: String, posMs: Long, durMs: Long) {
        if (account.accountId == null || !cfg.progressSync || durMs <= 0 || posMs < 30_000) return
        runCatching {
            val it = itemFor(mediaId) ?: return
            val st = it.getJSONObject("state")
            val prevOffset = if (st.optString("video_id") == mediaId || !U.parseId(mediaId).isEpisode) st.optLong("timeOffset") else 0
            st.put("lastWatched", iso(System.currentTimeMillis())).put("timeOffset", posMs).put("duration", durMs)
                .put("timeWatched", st.optLong("timeWatched") + maxOf(0, posMs - prevOffset))
                .put("overallTimeWatched", st.optLong("overallTimeWatched") + maxOf(0, posMs - prevOffset))
            if (U.parseId(mediaId).isEpisode) st.put("video_id", mediaId)
            it.put("removed", it.optBoolean("removed")).put("temp", it.optBoolean("temp"))
            push(it)
            lastReport = System.currentTimeMillis()
            dismissed.edit().remove(dismissKey(mediaId)).apply()
        }.onFailure { android.util.Log.w("History", "position sync failed: ${it.message}") }
    }

    /** Called when a movie/episode is finished (>92%): mark it watched in the account. */
    @Synchronized fun markWatched(mediaId: String) {
        if (account.accountId == null) return
        runCatching {
            val p = U.parseId(mediaId)
            val it = itemFor(mediaId) ?: return
            val st = it.getJSONObject("state")
            st.put("lastWatched", iso(System.currentTimeMillis())).put("timeOffset", 0).put("timesWatched", st.optInt("timesWatched") + 1)
            if (!p.isEpisode) st.put("flaggedWatched", 1)
            else {
                val meta = client.meta("series", p.imdbId) ?: return
                val ids = videoIds(meta.optJSONArray("videos") ?: JSONArray())
                val watched = (st.str("watched")?.let { decodeWatched(it, ids) } ?: emptySet()) + mediaId
                encodeWatched(watched, ids)?.let { f -> st.put("watched", f) }
                st.put("video_id", mediaId)
            }
            push(it)
            dismissed.edit().remove(dismissKey(mediaId)).apply()
        }.onFailure { android.util.Log.w("History", "watched sync failed: ${it.message}") }
    }

    companion object {
        /** The account has a newer resume point than this device (same one-minute margin as [Resume]). */
        fun watchedLaterElsewhere(st: JSONObject?, accountAt: Long, localAt: Long): Boolean =
            st != null && st.optLong("duration") > 0 && st.optLong("timeOffset") > 0 && accountAt > localAt + 60_000

        /** Anything played for less than three minutes is treated as a test, not as something watched. */
        const val SHORT_PLAY_MS = 180_000L
        const val SHORT_PLAY_SECONDS = 180.0
        private const val FINISHED_RATIO = 0.92

        /**
         * Test-stream rule: a title whose only playback evidence is under three minutes was looked at, not
         * watched. Explicit marks, a watched bit-field or a finished position always win.
         */
        fun isShortPlayState(st: JSONObject?): Boolean {
            if (st == null) return false
            if (st.optInt("flaggedWatched") > 0 || st.optInt("timesWatched") > 0) return false
            if (st.str("watched") != null) return false
            val duration = st.optLong("duration")
            val offset = st.optLong("timeOffset")
            if (duration > 0 && offset > 0 && offset.toDouble() / duration >= FINISHED_RATIO) return false
            val watched = maxOf(st.optLong("timeWatched"), st.optLong("overallTimeWatched"))
            if (watched >= SHORT_PLAY_MS || offset >= SHORT_PLAY_MS) return false
            return watched > 0 || offset > 0
        }

        /** Inverse of [decodeWatched]: anchor = last watched video, length = its index + 1. */
        fun encodeWatched(watched: Set<String>, videoIds: List<String>): String? {
            val last = videoIds.indexOfLast { it in watched }
            if (last < 0) return null
            val bytes = ByteArray((videoIds.size + 7) / 8)
            videoIds.forEachIndexed { i, id -> if (id in watched) bytes[i / 8] = (bytes[i / 8].toInt() or (1 shl (i % 8))).toByte() }
            val def = java.util.zip.Deflater(6); def.setInput(bytes); def.finish()
            val out = ByteArrayOutputStream(); val tmp = ByteArray(4096)
            while (!def.finished()) { val n = def.deflate(tmp); out.write(tmp, 0, n) }
            def.end()
            return "${videoIds[last]}:${last + 1}:${Base64.getEncoder().encodeToString(out.toByteArray())}"
        }

        /** Account watched field: "{anchorVideoId}:{anchorLength}:{base64(zlib(bits))}", bit i = byte i/8, bit i%8 (LSB first). */
        fun decodeWatched(field: String, videoIds: List<String>): Set<String> {
            val parts = field.split(':')
            if (parts.size < 3) return emptySet()
            val buf = parts.last()
            val anchorLen = parts[parts.size - 2].toIntOrNull() ?: return emptySet()
            val anchor = parts.subList(0, parts.size - 2).joinToString(":")
            val bytes = runCatching {
                val raw = Base64.getDecoder().decode(buf)
                val inf = Inflater(); inf.setInput(raw)
                val out = ByteArrayOutputStream(); val tmp = ByteArray(4096)
                while (!inf.finished()) { val n = inf.inflate(tmp); if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break; out.write(tmp, 0, n) }
                inf.end(); out.toByteArray()
            }.getOrNull() ?: return emptySet()
            fun bit(i: Int) = i >= 0 && i / 8 < bytes.size && (bytes[i / 8].toInt() shr (i % 8)) and 1 != 0
            val idx = videoIds.indexOf(anchor)
            if (idx < 0) return emptySet()
            val offset = anchorLen - idx - 1
            return videoIds.indices.filter { bit(it + offset) }.map { videoIds[it] }.toSet()
        }
    }
}
