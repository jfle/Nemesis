package gr.fletouris.nemesis.core

import kotlinx.serialization.json.*
import java.time.Instant

/** Where a player-side title (IMDb id) lives on the server. [itemId] is null for titles not in the library. */
data class ItemRef(val tmdbId: String, val mediaType: String, val itemId: String?)

/** Minimal title details for continue-watching entries that are not library items. */
data class TitleMeta(val name: String, val poster: String?)

/**
 * Translates server state into the player's `libraryItem` documents, so the
 * player's history, episode ticks and continue-watching code keep working unchanged. Pure: no network.
 */
object LibraryItemTranslation {
    data class Result(val items: List<JsonObject>, val index: Map<String, ItemRef>, val skippedNoImdb: Int)

    /**
     * @param items server library items (default library, not removed)
     * @param history latest event per target (`GET /api/history`), all pages
     * @param continueWatching `GET /api/history/continue-watching`
     * @param videoIds ordered episode ids per series IMDb id; null when unknown (the watched field is then left out)
     * @param resolveImdb IMDb id for a server id that is not a library item (null when unknown)
     * @param meta name and poster for a temp item (null: the IMDb id is used as name)
     */
    fun translate(
        items: List<JsonObject>,
        history: List<JsonObject>,
        continueWatching: List<JsonObject>,
        videoIds: (String) -> List<String>?,
        resolveImdb: (mediaType: String, tmdbId: String) -> String? = { _, id -> id.takeIf(::isImdb) },
        meta: (mediaType: String, imdbId: String) -> TitleMeta? = { _, _ -> null },
    ): Result {
        val targets = history.groupBy { it.str("mediaType") to it.str("tmdbId") }
        val out = LinkedHashMap<String, JsonObject>()
        val index = LinkedHashMap<String, ItemRef>()
        var skipped = 0
        for (item in items) {
            val type = item.str("mediaType") ?: continue
            val tmdbId = item.str("tmdbId") ?: continue
            val imdb = imdbOf(item) ?: resolveImdb(type, tmdbId)
            if (imdb == null) { skipped++; continue }
            if (imdb in out) continue
            val state = item["state"] as? JsonObject
            out[imdb] = buildItem(imdb, type, targets[type to tmdbId].orEmpty(), videoIds, state, temp = false) {
                put("name", item.str("title") ?: imdb)
                item.str("poster")?.let { put("poster", it) }
                item.str("background")?.let { put("background", it) }
                item.str("overview")?.let { put("description", it) }
                (item["year"] as? JsonPrimitive)?.intOrNull?.let { put("year", it); put("releaseInfo", it.toString()) }
                (item["genres"] as? JsonArray)?.let { put("genres", it) }
                if (type == "movie") (item["runtimeMinutes"] as? JsonPrimitive)?.doubleOrNull?.let { put("runtime", "${it.toInt()} min") }
                put("_ctime", item.str("addedAt") ?: "")
                put("_mtime", item.str("updatedAt") ?: item.str("addedAt") ?: "")
            }
            index[imdb] = ItemRef(tmdbId, type, item.str("id"))
        }
        // Continue-watching titles that are not library items become temp items (never created on the server).
        for ((key, entries) in continueWatching.groupBy { it.str("mediaType") to it.str("tmdbId") }) {
            val (type, tmdbId) = key
            if (type == null || tmdbId == null) continue
            val imdb = resolveImdb(type, tmdbId) ?: run { skipped++; null } ?: continue
            if (imdb in out) continue
            val all = (targets[key].orEmpty() + entries)
            val m = meta(type, imdb)
            out[imdb] = buildItem(imdb, type, all, videoIds, null, temp = true) {
                put("name", m?.name ?: imdb)
                m?.poster?.let { put("poster", it) }
                val at = entries.mapNotNull { it.str("firstSeenAt") ?: it.str("lastWatchedAt") }.minOrNull() ?: ""
                put("_ctime", at); put("_mtime", entries.mapNotNull { it.str("lastWatchedAt") }.maxOrNull() ?: at)
            }
            index[imdb] = ItemRef(tmdbId, type, null)
        }
        return Result(out.values.toList(), index, skipped)
    }

    private fun buildItem(imdb: String, type: String, targets: List<JsonObject>, videoIds: (String) -> List<String>?,
                          itemState: JsonObject?, temp: Boolean, fields: JsonObjectBuilder.() -> Unit): JsonObject {
        val series = type == "series"
        fun ep(t: JsonObject): Pair<Int, Int>? {
            val s = (t["season"] as? JsonPrimitive)?.intOrNull ?: return null
            val e = (t["episode"] as? JsonPrimitive)?.intOrNull ?: return null
            return s to e
        }
        val unique = targets.distinctBy { ep(it) }
        val latest = unique.filter { !series || ep(it) != null }.maxByOrNull { it.str("lastWatchedAt") ?: "" }
        val watchedTargets = unique.filter { it.bool("watched") }
        val latestDone = latest != null && latest.bool("watched") && !latest.bool("inProgress")
        val dismissedAt = itemState?.str("dismissedAt")?.takeIf { itemState.bool("dismissed") }
        val dismissed = dismissedAt != null && dismissedAt >= (latest?.str("lastWatchedAt") ?: "")
        val offset = if (latestDone || dismissed) 0L else ((latest?.num("playheadSeconds") ?: 0.0) * 1000).toLong()
        val duration = ((latest?.num("durationSeconds") ?: 0.0) * 1000).toLong()
        val movieWatched = !series && watchedTargets.any { ep(it) == null }
        var complete = false
        val watchedField = if (series) {
            val ids = videoIds(imdb)
            val set = watchedTargets.mapNotNull { t -> ep(t)?.let { "$imdb:${it.first}:${it.second}" } }.toSet()
            val regular = ids.orEmpty().filter { (WatchedField.parseEpisode(it)?.season ?: 0) > 0 }
            complete = regular.isNotEmpty() && regular.all { it in set }
            if (set.isEmpty() || ids == null) null else WatchedField.encode(set, ids)
        } else null
        val timeWatched = (watchedTargets.sumOf { it.num("durationSeconds") ?: 0.0 } * 1000).toLong()
        return buildJsonObject {
            put("_id", imdb); put("type", type); put("posterShape", "poster")
            fields()
            put("removed", temp); put("temp", temp)
            putJsonObject("state") {
                put("lastWatched", latest?.str("lastWatchedAt") ?: itemState?.str("lastWatchedAt"))
                put("timeWatched", timeWatched); put("overallTimeWatched", timeWatched)
                put("timeOffset", offset); put("duration", duration)
                put("timesWatched", if (series) watchedTargets.count { ep(it) != null }
                    else if (movieWatched) maxOf(1, watchedTargets.maxOf { (it["plays"] as? JsonPrimitive)?.intOrNull ?: 1 }) else 0)
                put("flaggedWatched", if (movieWatched) 1 else 0)
                put("video_id", if (series) latest?.let { ep(it) }?.let { "$imdb:${it.first}:${it.second}" } ?: "" else "")
                if (series) latest?.let { ep(it) }?.let { put("season", it.first); put("episode", it.second) }
                    ?: run { put("season", 0); put("episode", 0) }
                if (series) put("seriesComplete", complete)
                if (watchedField != null) put("watched", watchedField) else put("watched", JsonNull)
                put("noNotif", itemState?.bool("noNotif") ?: false)
            }
        }
    }

    fun isImdb(id: String) = Regex("tt\\d+").matches(id)

    /** `externalIds.imdb`, else the server id itself when it is an IMDb id. */
    fun imdbOf(item: JsonObject): String? =
        (item["externalIds"] as? JsonObject)?.str("imdb")?.takeIf(::isImdb) ?: item.str("tmdbId")?.takeIf(::isImdb)
}

/**
 * The write path: compares a changed library document with the last synced copy and
 * returns the server calls that express the change. Pure: the caller runs them (through the outbox).
 */
object LibraryDiff {
    data class Op(val method: String, val path: String, val body: String? = null) {
        fun toJson() = buildJsonObject { put("method", method); put("path", path); put("body", body) }
        companion object {
            fun fromJson(j: JsonObject) = Op(j.str("method") ?: "GET", j.str("path") ?: "/", j.str("body"))
        }
    }

    fun diff(old: JsonObject?, new: JsonObject, ref: ItemRef?, defaultLibraryId: String?, videoIds: List<String>?,
             nowMs: Long): List<Op> {
        val id = new.str("_id") ?: return emptyList()
        val type = new.str("type")?.takeIf { it == "movie" || it == "series" } ?: return emptyList()
        // Two id namespaces: the player knows IMDb ids, the server keys titles by its own tmdbId (often a TMDB
        // number). Always write to the mapped server id; the IMDb id is used only for a title the server never saw.
        val tmdbId = ref?.tmdbId ?: id
        val ops = mutableListOf<Op>()
        val oldSt = old?.get("state") as? JsonObject ?: JsonObject(emptyMap())
        val st = new["state"] as? JsonObject ?: JsonObject(emptyMap())
        val temp = new.bool("temp"); val removed = new.bool("removed")
        // A title the server already holds as a library item (matched through externalIds.imdb) is never re-created,
        // even when this device has no snapshot of it yet.
        val wasInLibrary = (old != null && !old.bool("removed") && !old.bool("temp")) || (old == null && ref?.itemId != null)
        val occurredAt = st.str("lastWatched")?.takeIf { runCatching { Instant.parse(it) }.isSuccess }
            ?: Instant.ofEpochMilli(nowMs).toString()

        if (removed && !temp) {
            if (wasInLibrary && ref?.itemId != null) ops += Op("DELETE", "/api/library/items/${enc(ref.itemId)}")
        } else if (!temp && !removed && !wasInLibrary && defaultLibraryId != null) {
            ops += Op("POST", "/api/libraries/${enc(defaultLibraryId)}/items", buildJsonObject {
                put("mediaType", type); put("tmdbId", tmdbId); put("title", new.str("name")?.take(300)?.ifBlank { null } ?: id)
                yearOf(new)?.let { put("year", it) }
                new.str("poster")?.takeIf { it.startsWith("http") }?.let { put("poster", it.take(2048)) }
                new.str("background")?.takeIf { it.startsWith("http") }?.let { put("background", it.take(2048)) }
                new.str("description")?.let { put("overview", it.take(4000)) }
                new.str("runtime")?.let { Regex("(\\d+)").find(it)?.value?.toIntOrNull() }?.takeIf { it in 0..1000 }?.let { put("runtimeMinutes", it) }
                (new["genres"] as? JsonArray)?.let { g -> putJsonArray("genres") { g.forEach { e -> (e as? JsonPrimitive)?.contentOrNull?.let { add(it) } } } }
                if (LibraryItemTranslation.isImdb(id)) putJsonObject("externalIds") { put("imdb", id) }
            }.toString())
        }

        fun event(eventType: String, season: Int?, episode: Int?, position: Double? = null, duration: Double? = null) =
            Op("POST", "/api/viewing/events", buildJsonObject {
                put("mediaType", type); put("tmdbId", tmdbId)
                if (season != null && episode != null) { put("season", season); put("episode", episode) }
                put("eventType", eventType)
                position?.let { put("positionSeconds", it) }; duration?.let { put("durationSeconds", it) }
                put("occurredAt", occurredAt); put("source", "player")
            }.toString())

        val newlyWatched = mutableSetOf<String>()
        if (type == "series") {
            val oldField = oldSt.str("watched"); val newField = st.str("watched")
            if (oldField != newField) {
                if (videoIds != null) {
                    val before = oldField?.let { WatchedField.decode(it, videoIds) }.orEmpty()
                    val after = newField?.let { WatchedField.decode(it, videoIds) }.orEmpty()
                    (after - before).forEach { v -> WatchedField.parseEpisode(v)?.let { newlyWatched += v; ops += event("watched", it.season, it.episode) } }
                    (before - after).forEach { v -> WatchedField.parseEpisode(v)?.let { ops += event("unwatched", it.season, it.episode) } }
                } else if (oldField.isNullOrEmpty() && !newField.isNullOrEmpty()) {
                    // No episode list: the best available evidence is the current episode.
                    st.str("video_id")?.let(WatchedField::parseEpisode)?.let {
                        newlyWatched += st.str("video_id")!!; ops += event("watched", it.season, it.episode)
                    }
                }
            }
        } else {
            val times = st.int("timesWatched"); val oldTimes = oldSt.int("timesWatched")
            val flagged = st.int("flaggedWatched"); val oldFlagged = oldSt.int("flaggedWatched")
            val delta = when {
                times > oldTimes -> times - oldTimes
                flagged > oldFlagged -> 1
                else -> 0
            }.coerceAtMost(5)
            repeat(delta) { ops += event("watched", null, null) }
            if (delta > 0) newlyWatched += id
            if (delta == 0 && ((oldFlagged > 0 && flagged == 0) || (oldTimes > 0 && times == 0))) ops += event("unwatched", null, null)
        }

        // Progress: only real moves of 5 s or more, or another episode.
        val video = st.str("video_id"); val oldVideo = oldSt.str("video_id")
        val offset = st.long("timeOffset"); val oldOffset = oldSt.long("timeOffset")
        val duration = st.long("duration")
        val target = if (type == "series") video?.let(WatchedField::parseEpisode) else null
        val movedEnough = video != oldVideo || kotlin.math.abs(offset - oldOffset) >= 5_000
        if (offset > 0 && duration > 0 && movedEnough && (type == "movie" || target != null)) {
            val key = if (type == "series") video!! else id
            if (offset >= duration * 0.95) {
                if (key !in newlyWatched) ops += event("watched", target?.season, target?.episode, duration / 1000.0, duration / 1000.0)
            } else ops += event("progress", target?.season, target?.episode, offset / 1000.0, duration / 1000.0)
        } else if (offset == 0L && oldOffset > 0 && newlyWatched.isEmpty() && st.str("video_id").isNullOrEmpty()) {
            // Cleared resume point with no watched change: the title was dismissed from Continue watching.
            val gone = if (type == "series") oldVideo?.let(WatchedField::parseEpisode) else null
            ops += Op("POST", "/api/library/dismissals", buildJsonObject {
                put("mediaType", type); put("tmdbId", tmdbId)
                if (gone != null) { put("season", gone.season); put("episode", gone.episode) }
                put("dismissed", true)
            }.toString())
        }

        if (st.bool("noNotif") != oldSt.bool("noNotif") && ref?.itemId != null && !temp && !removed)
            ops += Op("PATCH", "/api/library/items/${enc(ref.itemId)}/state", buildJsonObject { put("noNotif", st.bool("noNotif")) }.toString())
        return ops
    }

    private fun yearOf(item: JsonObject): Int? =
        ((item["year"] as? JsonPrimitive)?.intOrNull ?: item.str("year")?.take(4)?.toIntOrNull() ?: item.str("releaseInfo")?.take(4)?.toIntOrNull())
            ?.takeIf { it in 1800..3000 }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}

internal fun JsonObject.bool(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull ?: false
internal fun JsonObject.num(k: String) = (this[k] as? JsonPrimitive)?.doubleOrNull
internal fun JsonObject.int(k: String) = (this[k] as? JsonPrimitive)?.intOrNull ?: 0
internal fun JsonObject.long(k: String) = (this[k] as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() } ?: 0L
