package gr.fletouris.stremioffline

import android.app.UiModeManager
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.media.tv.TvContract
import android.net.Uri
import android.os.SystemClock
import java.util.concurrent.Executors

/**
 * Google TV "Continue watching" row (Watch Next). Each title has one card: the episode or movie in progress, or the next
 * episode once one is finished. Choosing the card opens stremioffline://play/… and playback starts straight away.
 */
object WatchNext {
    private val exec = Executors.newSingleThreadExecutor()
    private val lastWrite = HashMap<String, Long>()
    private val finishedSent = HashSet<String>()

    fun report(id: String, positionMs: Long, durationMs: Long, finished: Boolean) {
        runCatching {
            val ctx = Core.app
            if (!isTv(ctx)) { android.util.Log.i("WatchNext", "not a TV"); return }
            if (!Regex("^tt\\d+(:\\d+:\\d+)?$").matches(id)) return
            synchronized(this) {
                val now = SystemClock.elapsedRealtime()
                if (finished) { if (!finishedSent.add(id)) return } else {
                    finishedSent.remove(id)
                    if (now - (lastWrite[id] ?: 0L) < 60_000) return
                }
                lastWrite[id] = now
            }
            exec.execute { runCatching { write(ctx, id, positionMs, durationMs, finished) }.onFailure { android.util.Log.w("WatchNext", "update failed for $id", it) } }
        }
    }

    internal fun historyIds(): Set<String> = Core.app.getSharedPreferences("watch_next", Context.MODE_PRIVATE).all.keys

    internal fun clearHistory(ids: Set<String>): Int {
        if (ids.isEmpty()) return 0
        return exec.submit<Int> {
            val ctx = Core.app
            if (!isTv(ctx)) return@submit 0
            val prefs = ctx.getSharedPreferences("watch_next", Context.MODE_PRIVATE)
            ids.count { id ->
                val row = prefs.getLong(id, -1L)
                if (row < 0) return@count false
                ctx.contentResolver.delete(TvContract.buildWatchNextProgramUri(row), null, null)
                prefs.edit().remove(id).apply()
                true
            }
        }.get()
    }

    private fun isTv(ctx: Context) =
        (ctx.getSystemService(Context.UI_MODE_SERVICE) as UiModeManager).currentModeType == Configuration.UI_MODE_TYPE_TELEVISION

    private fun write(ctx: Context, id: String, positionMs: Long, durationMs: Long, finished: Boolean) {
        val p = U.parseId(id)
        val type = if (p.isEpisode) "series" else "movie"
        val prefs = ctx.getSharedPreferences("watch_next", Context.MODE_PRIVATE)
        val existing = prefs.getLong(p.imdbId, -1L)
        val resolver = ctx.contentResolver
        fun remove() {
            if (existing >= 0) resolver.delete(TvContract.buildWatchNextProgramUri(existing), null, null)
            prefs.edit().remove(p.imdbId).apply()
        }
        val meta = runCatching { Core.client.meta(type, p.imdbId) }.getOrNull()
        val name = Core.library.title(p.imdbId)?.info?.optString("name")?.takeIf { it.isNotBlank() } ?: meta?.optString("name")?.takeIf { it.isNotBlank() } ?: run { android.util.Log.w("WatchNext", "no title for $id"); return }
        var target = id; var season = p.season; var episode = p.episode; var episodeTitle = ""
        val videos = meta?.optJSONArray("videos")
        fun videoTitle(s: Int?, e: Int?): String {
            if (videos == null || s == null || e == null) return ""
            for (i in 0 until videos.length()) {
                val v = videos.optJSONObject(i) ?: continue
                if (v.optInt("season") == s && v.optInt("episode", v.optInt("number")) == e) return v.optString("name").ifBlank { v.optString("title") }
            }
            return ""
        }
        if (finished) {
            if (!p.isEpisode || videos == null) { remove(); return }
            // The next aired episode after this one.
            val now = System.currentTimeMillis()
            val next = (0 until videos.length()).mapNotNull { videos.optJSONObject(it) }
                .filter { it.optInt("season") > 0 }
                .filter { runCatching { java.time.Instant.parse(it.optString("released")).toEpochMilli() <= now }.getOrDefault(true) }
                .map { Triple(it.optInt("season"), it.optInt("episode", it.optInt("number")), it) }
                .sortedWith(compareBy({ it.first }, { it.second }))
                .firstOrNull { it.first > p.season!! || (it.first == p.season && it.second > p.episode!!) } ?: run { remove(); return }
            season = next.first; episode = next.second; target = "${p.imdbId}:$season:$episode"
        }
        if (p.isEpisode) episodeTitle = videoTitle(season, episode)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("stremioffline://play/$type/$target")).setPackage(ctx.packageName)
        val values = ContentValues().apply {
            put(TvContract.WatchNextPrograms.COLUMN_TYPE, if (p.isEpisode) TvContract.WatchNextPrograms.TYPE_TV_EPISODE else TvContract.WatchNextPrograms.TYPE_MOVIE)
            put(TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE,
                if (finished) TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT else TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
            put(TvContract.WatchNextPrograms.COLUMN_TITLE, name)
            if (p.isEpisode) {
                put(TvContract.WatchNextPrograms.COLUMN_SEASON_DISPLAY_NUMBER, season.toString())
                put(TvContract.WatchNextPrograms.COLUMN_EPISODE_DISPLAY_NUMBER, episode.toString())
                if (episodeTitle.isNotBlank()) put(TvContract.WatchNextPrograms.COLUMN_EPISODE_TITLE, episodeTitle)
            }
            meta?.optString("description")?.takeIf { it.isNotBlank() }?.let { put(TvContract.WatchNextPrograms.COLUMN_SHORT_DESCRIPTION, it.take(300)) }
            put(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_URI, "https://images.metahub.space/background/medium/${p.imdbId}/img")
            put(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_ASPECT_RATIO, TvContract.WatchNextPrograms.ASPECT_RATIO_16_9)
            put(TvContract.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, if (finished) 0 else positionMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            if (durationMs > 0 && !finished) put(TvContract.WatchNextPrograms.COLUMN_DURATION_MILLIS, durationMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            put(TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, System.currentTimeMillis())
            put(TvContract.WatchNextPrograms.COLUMN_INTENT_URI, intent.toUri(Intent.URI_INTENT_SCHEME))
            put(TvContract.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID, target)
        }
        if (existing >= 0 && resolver.update(TvContract.buildWatchNextProgramUri(existing), values, null, null) > 0) return
        val uri = resolver.insert(TvContract.WatchNextPrograms.CONTENT_URI, values) ?: return
        prefs.edit().putLong(p.imdbId, ContentUris.parseId(uri)).apply()
        android.util.Log.i("WatchNext", "added $target")
    }
}
