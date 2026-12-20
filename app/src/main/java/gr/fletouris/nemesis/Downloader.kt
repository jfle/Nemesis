package gr.fletouris.nemesis

import android.os.StatFs
import kotlinx.coroutines.*
import okhttp3.Call
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** A stream offered for download; the (often signed) URL stays here, the UI only sees the id. */
class Candidates(dir: File) {
    private val file = File(dir, "candidates.json")
    private val map = ConcurrentHashMap<String, JSONObject>()
    init {
        U.readJson(file)?.let { j -> j.keys().forEach { k -> map[k] = j.getJSONObject(k) } }
        val cutoff = System.currentTimeMillis() - 24 * 3600_000L
        map.entries.removeIf { !it.value.optBoolean("embeddedSource") || it.value.optLong("createdAt") < cutoff }
    }
    fun create(s: JSONObject, type: String, mediaId: String, sourceManifest: String, sourceName: String): String {
        val url = s.optString("url")
        val hints = s.optJSONObject("behaviorHints") ?: JSONObject()
        val headers = hints.optJSONObject("proxyHeaders")?.optJSONObject("request") ?: JSONObject()
        val id = MessageDigest.getInstance("SHA-256")
            .digest(listOf(type, mediaId, sourceManifest, url, headers.toString()).joinToString("\u0000").toByteArray())
            .take(12).joinToString("") { "%02x".format(it) }
        map[id] = JSONObject().put("id", id).put("type", type).put("mediaId", mediaId).put("url", url).put("headers", headers)
            .put("filename", hints.str("filename") ?: JSONObject.NULL)
            .put("videoHash", hints.str("videoHash") ?: JSONObject.NULL)
            .put("videoSize", hints.optLong("videoSize", 0))
            .put("subtitles", s.optJSONArray("subtitles"))
            .put("embeddedSource", true).put("sourceManifest", sourceManifest).put("sourceName", sourceName)
            .put("label", U.labelOf(s)).put("createdAt", System.currentTimeMillis())
        scheduleSave()
        return id
    }
    private val saver = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "cands-save").apply { isDaemon = true } }
    @Volatile private var pending = false
    private fun scheduleSave() { if (pending) return; pending = true; saver.schedule({ pending = false; save() }, 400, java.util.concurrent.TimeUnit.MILLISECONDS) }
    fun get(id: String): JSONObject? = map[id]
    @Synchronized private fun save() = U.writeAtomic(file, JSONObject(map as Map<*, *>).toString())
}

/** Watch progress (resume points) + Smart Downloads trigger. */
class Progress(dir: File, private val onFinished: (String) -> Unit) {
    private val file = File(dir, "progress.json")
    private val data = U.readJson(file) ?: JSONObject()
    @Synchronized fun all(): JSONObject = JSONObject(data.toString())
    @Synchronized fun get(id: String): JSONObject? = data.optJSONObject(id)
    @Synchronized fun set(id: String, pos: Double, dur: Double): JSONObject {
        val r = data.optJSONObject(id) ?: JSONObject()
        r.put("pos", maxOf(0.0, pos)); if (dur > 0) r.put("dur", dur); r.put("updatedAt", System.currentTimeMillis())
        val d = r.optDouble("dur", 0.0)
        val finishedNow = d > 0 && pos / d > 0.92 && !r.optBoolean("finished")
        if (finishedNow) r.put("finished", true)
        if (d > 0 && pos / d < 0.5) r.put("finished", false)
        data.put(id, r)
        U.writeAtomic(file, data.toString())
        if (finishedNow) onFinished(id)
        WatchNext.report(id, (pos * 1000).toLong(), (d * 1000).toLong(), r.optBoolean("finished"))
        return r
    }
    @Synchronized fun clear(id: String) { data.remove(id); U.writeAtomic(file, data.toString()) }
    @Synchronized fun clearPlayback(matches: (String) -> Boolean): Int {
        val ids = data.keys().asSequence().filter { data.optJSONObject(it)?.has("updatedAt") == true && matches(it) }.toList()
        for (id in ids) {
            val entry = data.getJSONObject(id)
            listOf("pos", "dur", "updatedAt", "finished").forEach { entry.remove(it) }
            if (entry.length() == 0) data.remove(id)
        }
        if (ids.isNotEmpty()) U.writeAtomic(file, data.toString())
        return ids.size
    }

    /**
     * Drops resume points under [thresholdSeconds] that were not watched through. The player keeps a test
     * stream's position like any other, so this is what keeps a two-minute look from counting as watched.
     * Subtitle choices on the same entry are preserved.
     */
    @Synchronized fun purgeShortPlay(thresholdSeconds: Double): Int {
        val ids = data.keys().asSequence().filter { k ->
            val r = data.optJSONObject(k) ?: return@filter false
            if (r.optBoolean("finished")) return@filter false
            val pos = r.optDouble("pos", 0.0)
            val dur = r.optDouble("dur", 0.0)
            pos > 0 && pos < thresholdSeconds && (dur <= 0 || pos / dur < 0.92)
        }.toList()
        for (id in ids) {
            val entry = data.getJSONObject(id)
            listOf("pos", "dur", "updatedAt", "finished").forEach { entry.remove(it) }
            if (entry.length() == 0) data.remove(id)
        }
        if (ids.isNotEmpty()) U.writeAtomic(file, data.toString())
        return ids.size
    }
    /** Player subtitle choice (file name / "off" / "builtin") and timing offset in ms, remembered per title. */
    @Synchronized fun setSubPref(id: String, sub: String?, offsetMs: Long) {
        val r = data.optJSONObject(id) ?: JSONObject()
        r.put("sub", sub ?: JSONObject.NULL); r.put("subOffset", offsetMs)
        data.put(id, r); U.writeAtomic(file, data.toString())
    }
}

class Job(var j: JSONObject) {
    val id get() = j.getString("id")
    val mediaId get() = j.getString("mediaId")
    var status: String get() = j.getString("status"); set(v) { j.put("status", v) }
    var bytes: Long get() = j.optLong("bytes"); set(v) { j.put("bytes", v) }
    var total: Long get() = j.optLong("total"); set(v) { j.put("total", v) }
    @Volatile var speed = 0L
    @Volatile var lastBytes = -1L
    @Volatile var call: Call? = null
    fun pub(): JSONObject = JSONObject().put("id", id).put("mediaId", mediaId).put("type", j.optString("type"))
        .put("name", j.optString("name")).put("source", j.optString("sourceName")).put("label", j.optString("label"))
        .put("status", status).put("bytes", bytes).put("total", total).put("speed", speed)
        .put("error", j.opt("error") ?: JSONObject.NULL).put("subs", j.optJSONObject("subs") ?: JSONObject()).put("waiting", j.opt("waiting") ?: JSONObject.NULL)
        .put("createdAt", j.optLong("createdAt")).put("finishedAt", j.opt("finishedAt") ?: JSONObject.NULL)
}

class Downloader(
    private val dataDir: File,
    private val cfg: Config,
    private val client: AddonClient,
    private val library: Library,
    private val subs: Subtitles,
    private val onActive: () -> Unit,
) {
    private val file = File(dataDir, "queue.json")
    private val jobs = mutableListOf<Job>()
    private val lock = Any()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val notices = ArrayDeque<JSONObject>()
    var syncer: SubSyncer? = null
    var ai: AiSubs? = null
    var cands: Candidates? = null
    /** Automatic picks should finish within this time (episodes; movies get double); slower streams are swapped for the next-best one. */
    private val targetMs = 15 * 60_000L
    private val active = setOf("queued", "downloading", "paused")

    init {
        U.readJsonArray(file)?.let { a ->
            for (i in 0 until a.length()) {
                val job = Job(a.getJSONObject(i))
                if (job.status in active && !job.j.optBoolean("embeddedSource")) {
                    job.status = "error"
                    job.j.put("error", "Choose a new stream to continue this download.")
                } else if (job.status == "downloading") job.status = "queued"
                job.j.optJSONObject("subs")?.let { s -> if (s.optString("status") in listOf("fetching", "waiting")) s.put("status", "pending") }
                jobs += job
            }
        }
        scope.launch {
            while (isActive) {
                delay(1000)
                synchronized(lock) {
                    for (jb in jobs) if (jb.status == "downloading") { jb.speed = if (jb.lastBytes >= 0) maxOf(0, jb.bytes - jb.lastBytes) else 0; jb.lastBytes = jb.bytes }
                }
            }
        }
        // Travel rules: Wi-Fi only, night window and storage limit. Checked every 15 s; downloads pause and resume on their own.
        scope.launch {
            while (isActive) {
                delay(15_000)
                val reason = waitReason()
                if (reason != null) {
                    val stopped = synchronized(lock) { jobs.filter { it.status == "downloading" }.onEach { it.status = "queued"; it.j.put("waiting", reason) } }
                    stopped.forEach { it.call?.cancel() }
                    synchronized(lock) { jobs.filter { it.status == "queued" }.forEach { it.j.put("waiting", reason) } }
                    if (stopped.isNotEmpty()) save()
                } else pump()
            }
        }
        scope.launch {
            delay(500)
            pump()
            val pending = synchronized(lock) {
                jobs.filter { it.status == "done" && it.j.optJSONObject("subs")?.optString("status") == "pending" }
            }
            pending.forEach { job ->
                library.find(job.mediaId)?.video?.let { syncJob(job, it) }
            }
        }
    }

    fun save() = synchronized(lock) { U.writeAtomic(file, JSONArray(jobs.map { it.j }).toString()) }

    var onDownloaded: ((String) -> Unit)? = null

    fun notice(text: String) = synchronized(notices) {
        notices.addFirst(JSONObject().put("time", System.currentTimeMillis()).put("text", text))
        while (notices.size > 30) notices.removeLast()
    }
    fun notices(): JSONArray = synchronized(notices) { JSONArray(notices.take(10)) }

    fun list(): JSONArray = synchronized(lock) { JSONArray(jobs.map { it.pub() }) }
    fun activeJobs(): List<Job> = synchronized(lock) { jobs.filter { it.status in active } }
    fun hasWork(): Boolean = synchronized(lock) { jobs.any { it.status == "queued" || it.status == "downloading" } }
    fun activeFor(mediaId: String): Job? = synchronized(lock) { jobs.firstOrNull { it.mediaId == mediaId && it.status in active } }
    fun failedFor(mediaId: String): Job? = synchronized(lock) { jobs.firstOrNull { it.mediaId == mediaId && it.status == "error" } }
    private fun get(id: String) = synchronized(lock) { jobs.firstOrNull { it.id == id } }

    /** Returns "queued" / "downloaded" if nothing new was started. */
    fun enqueue(c: JSONObject, replace: Boolean = false): String? {
        val sid = c.getString("mediaId")
        if (activeFor(sid) != null) return "queued"
        if (!replace && library.find(sid) != null) return "downloaded"
        val id = U.parseId(sid)
        val type = c.optString("type", if (id.isEpisode) "series" else "movie")
        val meta = runCatching { client.meta(type, id.imdbId) }.onFailure { notice("Couldn't load title info for ${id.imdbId}") }.getOrNull()
        val t = library.prepareTarget(type, id.imdbId, id.season, id.episode, meta)
        val old = failedFor(sid)
        if (old != null && (!old.j.optBoolean("embeddedSource") || old.j.optString("url") != c.optString("url"))) {
            val part = File(t.dir, "${t.baseName}.part")
            if (part.exists() && !part.delete()) throw ApiError(409, "Couldn't replace the incomplete download.")
        }
        val job = Job(JSONObject()
            .put("id", java.util.UUID.randomUUID().toString().replace("-", "").take(12))
            .put("mediaId", sid).put("type", type).put("imdbId", id.imdbId)
            .put("season", id.season ?: JSONObject.NULL).put("episode", id.episode ?: JSONObject.NULL)
            .put("name", t.displayName).put("titleDir", t.titleDir.absolutePath).put("dir", t.dir.absolutePath).put("baseName", t.baseName)
            .put("embeddedSource", true).put("url", c.getString("url")).put("headers", c.optJSONObject("headers") ?: JSONObject())
            .put("filename", c.opt("filename") ?: JSONObject.NULL).put("sourceName", c.optString("sourceName")).put("label", c.optString("label"))
            .put("streamSubtitles", c.optJSONArray("subtitles"))
            .put("status", "queued").put("bytes", 0).put("total", 0).put("attempts", 0).put("replace", replace)
            .put("alts", c.optJSONArray("alts") ?: JSONArray()).put("tried", JSONArray().put(c.optString("id"))).put("expected", c.optLong("videoSize", 0).takeIf { it > 0 } ?: U.parseSize(c.optString("label")) ?: 0L)
            .put("createdAt", System.currentTimeMillis()).put("subs", JSONObject().put("status", "pending").put("files", JSONArray()).put("message", "")))
        synchronized(lock) {
            jobs.removeAll { it.mediaId == sid && it.status !in active }
            jobs += job
        }
        save(); pump()
        return null
    }

    @Volatile private var usedCache = 0L to 0L
    private fun usedBytes(): Long {
        val now = System.currentTimeMillis()
        if (now - usedCache.first < 60_000) return usedCache.second
        val used = runCatching { cfg.downloadDir.walkTopDown().filter { it.isFile }.sumOf { it.length() } }.getOrDefault(0L)
        usedCache = now to used
        return used
    }

    /** Why queued downloads must wait right now, or null when they may run. */
    fun waitReason(): String? {
        if (cfg.wifiOnly) {
            val cm = Core.app.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            if (caps == null || !caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) return "Waiting for Wi-Fi"
        }
        if (cfg.nightOnly) {
            val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            val inside = if (cfg.nightStart <= cfg.nightEnd) h in cfg.nightStart until cfg.nightEnd else h >= cfg.nightStart || h < cfg.nightEnd
            if (!inside) return "Waiting for the night window (%02d:00–%02d:00)".format(cfg.nightStart, cfg.nightEnd)
        }
        if (cfg.storageLimitGb > 0 && usedBytes() >= cfg.storageLimitGb * 1_000_000_000L) return "Storage limit reached (${cfg.storageLimitGb} GB)"
        return null
    }

    fun pump() {
        val reason = runCatching { waitReason() }.getOrNull()
        if (reason != null) {
            synchronized(lock) { jobs.filter { it.status == "queued" }.forEach { it.j.put("waiting", reason) } }
            return
        }
        synchronized(lock) { jobs.forEach { it.j.remove("waiting") } }
        val toStart = synchronized(lock) {
            var running = jobs.count { it.status == "downloading" }
            val l = mutableListOf<Job>()
            for (jb in jobs) { if (running >= cfg.maxConcurrent) break; if (jb.status == "queued") { jb.status = "downloading"; running++; l += jb } }
            l
        }
        if (toStart.isNotEmpty()) onActive()
        toStart.forEach { jb -> scope.launch { run(jb) } }
    }

    private suspend fun run(job: Job) {
        job.j.put("error", JSONObject.NULL); job.lastBytes = -1
        save()
        val dir = File(job.j.getString("dir")); dir.mkdirs()
        val base = job.j.getString("baseName")
        val part = File(dir, "$base.part")
        try {
            // 3.0.2: automatic picks start on the fastest of the top candidates (a few seconds' test, in parallel)
            if (!part.exists() || part.length() == 0L) raceStart(job)
            if (!transfer(job, part)) return
            try {
                AudioLanguages.verify(part, cfg.audioLanguage)
            } catch (error: IllegalArgumentException) {
                part.delete()
                job.bytes = 0
                throw error
            }
            if (job.status != "downloading") return
            val ext = job.j.optString("ext", "mp4").ifEmpty { "mp4" }
            val final = File(dir, "$base.$ext")
            dir.listFiles()?.forEach { f -> if (f.name != final.name && U.isVideo(f.name) && f.nameWithoutExtension == base) f.delete() }
            if (final.exists()) final.delete()
            if (!part.renameTo(final)) throw IllegalStateException("Could not finalize file")
            job.bytes = final.length(); job.total = job.bytes
            job.status = "done"; job.speed = 0
            job.j.put("finishedAt", System.currentTimeMillis())
            library.recordDownload(job.j.getString("type"), job.j.optInt("season").takeIf { job.j.has("season") && !job.j.isNull("season") },
                job.j.optInt("episode").takeIf { job.j.has("episode") && !job.j.isNull("episode") }, File(job.j.getString("titleDir")), final, job.j.str("filename"))
            notice("Downloaded ${job.j.optString("name")}")
            syncJob(job, final)
            runCatching { if (job.j.getString("type") == "series") onDownloaded?.invoke(job.mediaId) }
        } catch (e: Exception) {
            if (job.status == "downloading") {
                Core.diagnostics.error("Download failed", e, (e as? HttpException)?.status)
                job.status = "error"
                job.j.put("error", e.message ?: "error")
            }
        } finally {
            job.call = null
            if (job.status == "canceled") finishCancel(job)
            save(); pump()
        }
    }

    private fun freeBytes(dir: File): Long = runCatching { StatFs(dir.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)

    /** true when complete, false when paused/canceled/failed. */
    private suspend fun transfer(job: Job, part: File): Boolean {
        val max = 8
        while (true) {
            if (job.status != "downloading") return false
            var have = if (part.exists()) part.length() else 0L
            val start = have
            try {
                val rb = Request.Builder().url(job.j.getString("url")).header("User-Agent", client.ua).header("Accept", "*/*")
                job.j.optJSONObject("headers")?.let { h -> h.keys().forEach { k -> rb.header(k, h.optString(k)) } }
                if (have > 0) rb.header("Range", "bytes=$have-")
                val call = client.http.newBuilder().readTimeout(60, java.util.concurrent.TimeUnit.SECONDS).build().newCall(rb.build())
                job.call = call
                call.execute().use { r ->
                    if (r.code == 416 && have > 0) {
                        if (job.total > 0 && have >= job.total) return true
                        part.delete(); throw RetrySoon("Server refused to resume")
                    }
                    if (!r.isSuccessful) throw HttpException(r.code, "HTTP ${r.code} from ${U.redact(job.j.getString("url"))}")
                    val ct = (r.header("Content-Type") ?: "").lowercase()
                    if (Regex("mpegurl|text/html|application/json|dash\\+xml|text/xml").containsMatchIn(ct))
                        throw Fatal("Not a video file (${ct.substringBefore(';')}). Pick another stream.")
                    if (job.j.optString("ext").isEmpty()) job.j.put("ext", U.pickExt(job.j.str("filename"), r.header("Content-Disposition"), r.request.url.toString(), ct))
                    var append = false
                    if (r.code == 206) {
                        val m = Regex("bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)").find(r.header("Content-Range") ?: "")
                        if (m != null && m.groupValues[1].toLong() == have) { append = have > 0; m.groupValues[3].toLongOrNull()?.let { job.total = it } }
                        else { part.delete(); throw RetrySoon("Unexpected byte range") }
                    } else { have = 0; job.total = r.body?.contentLength()?.takeIf { it > 0 } ?: 0 }
                    if (job.total > 0) {
                        val free = freeBytes(part.parentFile!!)
                        if (free < job.total - have + 200L * 1024 * 1024) throw Fatal("Not enough free space: needs ${U.fmtBytes(job.total - have)}, ${U.fmtBytes(free)} free")
                    }
                    job.bytes = have; job.j.put("error", JSONObject.NULL)
                    val buf = ByteArray(256 * 1024)
                    var watch = job.j.optJSONArray("alts")?.length()?.let { it > 0 } == true && nextAlt(job) != null
                    val t0 = System.currentTimeMillis(); var wT = t0; var wB = job.bytes
                    r.body!!.byteStream().use { input ->
                        FileOutputStream(part, append).use { out ->
                            var lastSave = System.currentTimeMillis()
                            while (true) {
                                if (job.status != "downloading") return false
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                job.bytes += n
                                if (System.currentTimeMillis() - lastSave > 5000) { save(); lastSave = System.currentTimeMillis() }
                                val now = System.currentTimeMillis()
                                if (watch && now - wT >= 10_000) {
                                    val speed = (job.bytes - wB) * 1000.0 / (now - wT)
                                    val avg = (job.bytes - start) * 1000.0 / maxOf(1L, now - t0)
                                    val size = if (job.total > 0) job.total else job.j.optLong("expected")
                                    val left = if (size > 0) maxOf(0L, size - job.bytes) else -1L
                                    val target = if (job.j.optString("type") == "movie") targetMs * 2 else targetMs
                                    val budget = maxOf(target - (now - t0), 4 * 60_000L)
                                    // judged after 20 s on 10-second windows; both the last window and the average since
                                    // the start must be too slow, so one hiccup doesn't throw away a good stream
                                    fun tooSlow(v: Double) = if (left >= 0) left * 1000.0 / maxOf(v, 1.0) > budget else v < 1_000_000
                                    if (tooSlow(speed) && tooSlow(avg) && (now - t0 >= 20_000)) throw SlowStream("Too slow (${U.fmtBytes(speed.toLong())}/s)")
                                    wT = now; wB = job.bytes
                                }
                            }
                        }
                    }
                }
                if (job.total > 0 && part.length() < job.total) throw java.io.IOException("Connection closed early (${U.fmtBytes(part.length())} of ${U.fmtBytes(job.total)})")
                return true
            } catch (e: Exception) {
                if (job.status != "downloading") return false
                if (e is SlowStream) {
                    if (switchStream(job, part, e.message ?: "too slow")) continue
                    job.j.put("alts", JSONArray()) // nothing faster to try: carry on with this one
                    continue
                }
                var attempts = job.j.optInt("attempts")
                if (job.bytes > start + 1024 * 1024) attempts = 0
                attempts++
                job.j.put("attempts", attempts)
                val st = (e as? HttpException)?.status
                val hard = st != null && st in 400..499 && st !in listOf(408, 425, 429)
                if (e is Fatal || (hard && attempts >= 2) || attempts >= max) {
                    Core.diagnostics.error("Download transfer failed", e, st)
                    job.status = "error"
                    job.j.put("error", if (hard && st in listOf(403, 404, 410)) "${e.message} — the link probably expired. Choose the stream again." else e.message)
                    return false
                }
                job.j.put("error", "${e.message} — retrying ($attempts/$max)")
                save()
                delay(if (e is RetrySoon) 500 else minOf(60_000L, 2000L shl (attempts - 1)))
            }
        }
    }

    /**
     * Opens the current stream and up to two untried alternatives at once, reads for about 4 seconds each and keeps the
     * fastest (time to first byte included — debrid links that are still "warming up" lose). Only for automatic
     * picks (a stream chosen by hand stays), only before the first byte is saved, never touching finished files.
     */
    private fun raceStart(job: Job) {
        val store = cands ?: return
        val alts = job.j.optJSONArray("alts") ?: return
        if (alts.length() == 0 || job.j.optBoolean("raced")) return
        job.j.put("raced", true)
        val tried = job.j.optJSONArray("tried")?.let { t -> (0 until t.length()).map { t.optString(it) }.toSet() } ?: emptySet()
        val others = (0 until alts.length()).mapNotNull { store.get(alts.optString(it)) }
            .filter { it.optString("id") !in tried && it.optString("url") != job.j.optString("url") }.take(2)
        if (others.isEmpty()) return
        val current = JSONObject().put("id", "current").put("url", job.j.getString("url")).put("headers", job.j.optJSONObject("headers") ?: JSONObject())
        val contenders = listOf(current) + others
        val pool = java.util.concurrent.Executors.newFixedThreadPool(contenders.size)
        val speeds = try {
            pool.invokeAll(contenders.map { c -> java.util.concurrent.Callable { probe(c) } }, 12, java.util.concurrent.TimeUnit.SECONDS)
                .map { runCatching { it.get() }.getOrDefault(0.0) }
        } finally { pool.shutdownNow() }
        val best = speeds.indices.maxByOrNull { speeds[it] } ?: return
        if (best == 0 || speeds[best] < speeds[0] * 1.3) return // keep the planned (best-ranked) stream unless clearly slower
        val c = contenders[best]
        job.j.put("url", c.getString("url")).put("headers", c.optJSONObject("headers") ?: JSONObject()).put("filename", c.opt("filename") ?: JSONObject.NULL)
            .put("streamSubtitles", c.optJSONArray("subtitles"))
            .put("sourceName", c.optString("sourceName")).put("label", c.optString("label")).put("ext", "")
            .put("expected", c.optLong("videoSize", 0).takeIf { it > 0 } ?: U.parseSize(c.optString("label")) ?: 0L)
        job.j.optJSONArray("tried")?.put(c.optString("id"))
        notice("${job.j.optString("name")}: started on the fastest source (${U.fmtBytes(speeds[best].toLong())}/s vs ${U.fmtBytes(speeds[0].toLong())}/s)")
        save()
    }

    /** Bytes per second over the first ~4 s of a stream (0 when it fails or isn't a video). */
    private fun probe(c: JSONObject): Double {
        val rb = Request.Builder().url(c.getString("url")).header("User-Agent", client.ua).header("Accept", "*/*").header("Range", "bytes=0-")
        c.optJSONObject("headers")?.let { h -> h.keys().forEach { k -> rb.header(k, h.optString(k)) } }
        val http = client.http.newBuilder().readTimeout(6, java.util.concurrent.TimeUnit.SECONDS).callTimeout(10, java.util.concurrent.TimeUnit.SECONDS).build()
        val t0 = System.currentTimeMillis()
        return runCatching {
            http.newCall(rb.build()).execute().use { r ->
                val ct = (r.header("Content-Type") ?: "").lowercase()
                if (!r.isSuccessful || Regex("mpegurl|text/html|application/json").containsMatchIn(ct)) return@use 0.0
                val buf = ByteArray(256 * 1024); var n = 0L
                r.body!!.byteStream().use { input ->
                    while (System.currentTimeMillis() - t0 < 4_000 && n < 64L * 1024 * 1024) { val k = input.read(buf); if (k < 0) break; n += k }
                }
                n * 1000.0 / maxOf(1L, System.currentTimeMillis() - t0)
            }
        }.getOrDefault(0.0)
    }

    class Fatal(msg: String) : Exception(msg)
    class SlowStream(msg: String) : Exception(msg)

    /** The next-best stream for this title that was not tried yet (candidates saved when the download was started). */
    private fun nextAlt(job: Job): JSONObject? {
        val store = cands ?: return null
        val alts = job.j.optJSONArray("alts") ?: return null
        val tried = job.j.optJSONArray("tried")?.let { t -> (0 until t.length()).map { t.optString(it) }.toSet() } ?: emptySet()
        for (i in 0 until alts.length()) { val c = store.get(alts.optString(i)) ?: continue; if (c.optString("id") !in tried && c.optString("url") != job.j.optString("url")) return c }
        return null
    }

    /** Drops the slow partial file and restarts on the next stream. Only touches this job's .part file, never finished downloads. */
    private fun switchStream(job: Job, part: File, why: String): Boolean {
        val c = nextAlt(job) ?: return false
        runCatching { part.delete() }
        job.j.put("url", c.getString("url")).put("headers", c.optJSONObject("headers") ?: JSONObject()).put("filename", c.opt("filename") ?: JSONObject.NULL)
            .put("streamSubtitles", c.optJSONArray("subtitles"))
            .put("sourceName", c.optString("sourceName")).put("label", c.optString("label")).put("ext", "").put("attempts", 0)
            .put("expected", c.optLong("videoSize", 0).takeIf { it > 0 } ?: U.parseSize(c.optString("label")) ?: 0L)
        job.j.optJSONArray("tried")?.put(c.optString("id"))
        job.bytes = 0; job.total = 0; job.lastBytes = -1
        job.j.put("error", "Slow stream ($why) — switched to ${c.optString("sourceName")}")
        notice("${job.j.optString("name")}: stream was too slow, trying ${c.optString("sourceName")} ${c.optString("label").take(40)}")
        save()
        return true
    }
    class RetrySoon(msg: String) : Exception(msg)

    /**
     * Subtitles for a finished download, using the same automatic flow as online playback: built-in subtitles of
     * the video first, then the best release-matched OpenSubtitles track with the same timing checks, then an
     * AI translation (through the same translation cache) when needed, and finally a source-language fallback.
     */
    private fun runSubs(job: Job, video: File) {
        val s = job.j.optJSONObject("subs") ?: JSONObject().also { job.j.put("subs", it) }
        if (job.status != "done" || s.optString("status") != "pending") return
        s.put("status", "fetching")
        save()
        val cacheDir = File(Core.app.cacheDir, "download-subtitles/${job.id}").apply { mkdirs() }
        try {
            val type = job.j.getString("type")
            val filename = job.j.str("filename") ?: video.name
            val stream = JSONObject().put("type", type).put("mediaId", job.mediaId).put("filename", filename)
                .put("subtitles", job.j.optJSONArray("streamSubtitles") ?: JSONArray())
            val target = Core.ai.targetLang()
            val info = runCatching { Mkv.read(video, withCues = false) }.getOrNull()
            val savedTarget = library.find(job.mediaId)?.takeIf { it.video == video }?.subs
                ?.firstOrNull { it.lang == target && it.file.length() > 0 }
            val embeddedTarget = info?.textTracks.orEmpty().any {
                !it.forced && AudioLanguages.code(it.lang) == target
            }
            if (savedTarget != null || embeddedTarget) {
                s.put("status", "done").put("message", savedTarget?.let { "Subtitles: ${it.file.name}" }
                    ?: "Built-in subtitles: ${U.LANG_NAMES[target] ?: target}")
                return
            }
            val found = subs.onlineTracks(stream, video)
            val translator = ai
            val translate = translator?.autoFallback() == true
            val preferred = listOf(target) + if (cfg.showSourceFallback) cfg.subtitleSources.filter { it != target } else emptyList()
            val others = if (cfg.showSourceFallback && found.tracks.none { !it.ai && it.lang == target })
                found.tracks.filter { !it.ai && it.lang !in preferred && it.lang != "und" }.map { it.lang }.distinct()
            else emptyList()
            val attempts = Subtitles.automaticAttempts(found, (preferred + others).distinct(), translate)
            val durationMs = info?.durationMs ?: 0L
            val files = (s.optJSONArray("files") ?: JSONArray()).let { a -> (0 until a.length()).map { a.getString(it) } }.toMutableSet()
            val errors = mutableListOf<String>()
            var savedFile: File? = null
            var savedTrack: Subtitles.OnlineTrack? = null
            for ((track, verifiedOnly) in attempts) {
                if (savedFile != null) break
                try {
                    val temp = if (track.ai) {
                        if (translator == null) continue
                        s.put("message", "Translating subtitles…"); save()
                        val source = subs.onlineTranslationSource(track, durationMs)
                        val cues = translator.translateOnline(source, track.lang) { done, total ->
                            val pct = if (total > 0) done * 100 / total else 0
                            s.put("message", "Translating subtitles… $pct%")
                        }
                        subs.writeOnlineTrack(cues, track.lang, cacheDir)
                    } else {
                        subs.saveOnlineTrack(track, cacheDir, verifiedOnly = verifiedOnly, durationMs = durationMs)
                    }
                    val saved = try { Core.subs.saveTrackForDownload(video, track, temp) } finally { temp.delete() }
                    savedFile = saved
                    savedTrack = track
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    errors += "${U.LANG_NAMES[track.lang] ?: track.lang}: ${e.message ?: e.javaClass.simpleName}"
                }
            }
            // No online subtitle was suitable: translate the video's own text subtitle track (same AI flow and
            // cache as the built-in streaming translation).
            if (savedFile == null && translate && translator != null) {
                val local = library.find(job.mediaId)
                val source = local?.let { subs.localTranslationSource(it, target) }
                if (source != null) {
                    try {
                        s.put("message", "Translating subtitles…"); save()
                        val cues = translator.translateOnline(source.cues, target) { done, total ->
                            val pct = if (total > 0) done * 100 / total else 0
                            s.put("message", "Translating subtitles… $pct%")
                        }
                        val temp = subs.writeOnlineTrack(cues, target, cacheDir)
                        val saved = try {
                            Core.library.saveSubtitle(video, target, temp.readText(), "ai", source.label)
                        } finally { temp.delete() }
                        savedFile = saved
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        errors += e.message ?: e.javaClass.simpleName
                    }
                }
            }
            savedFile?.let { files += it.name }
            s.put("files", JSONArray(files.toList()))
            library.invalidate()
            val langs = cfg.subtitleLangs.joinToString("/") { U.LANG_NAMES[it] ?: it }
            when {
                savedFile != null && savedTrack?.ai == true -> s.put("status", "done").put("message", "AI subtitles created (${savedFile.name})")
                savedFile != null -> s.put("status", "done").put("message", "Subtitles: ${savedFile.name}")
                files.isNotEmpty() -> s.put("status", "done").put("message", "${files.size} subtitle file(s)")
                else -> s.put("status", "none").put("message",
                    if (errors.isNotEmpty()) "No $langs subtitles (${errors.first()})"
                    else if (found.failed) "No $langs subtitles (subtitle search failed)" else "No $langs subtitles found")
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            s.put("status", "none").put("message", e.message ?: "error")
        } finally {
            cacheDir.deleteRecursively()
            save()
        }
    }

    /** Hash-matched fetch + timing check for a finished download (runs in the background). */
    private fun syncJob(job: Job, video: File) {
        scope.launch {
            if (job.status != "done") return@launch
            runSubs(job, video)
            val sy = syncer ?: return@launch
            val s = job.j.optJSONObject("subs") ?: JSONObject().also { job.j.put("subs", it) }
            s.put("sync", "checking"); save()
            // runSubs already picked subtitles with the online flow; do not re-fetch different ones here.
            val rec = runCatching { sy.process(job.j.getString("type"), job.mediaId, video, job.j.str("filename"), fetch = false) }.getOrNull()
            if (rec != null) {
                val f = rec.optJSONObject("files") ?: JSONObject()
                s.put("sync", "done").put("files", JSONArray(f.keys().asSequence().toList()))
                if (f.length() > 0 && s.optString("status") != "waiting") s.put("status", "done").put("message", syncSummary(rec))
                val ch = rec.optJSONArray("changed")
                if (ch != null && ch.length() > 0) notice("Subtitles fixed for ${job.j.optString("name")}: ${ch.getString(0)}")
            } else s.remove("sync")
            save()
        }
    }

    private fun syncSummary(rec: JSONObject): String {
        val f = rec.optJSONObject("files") ?: return ""
        val first = f.keys().asSequence().sorted().firstOrNull()?.let { f.optJSONObject(it) }
        return "${f.length()} subtitle file(s)" + (SubSyncer.badge(first)?.let { " · $it" } ?: "")
    }

    /** "Check subtitles": fetch again (with the file hash) and re-check timing. */
    fun refreshSubs(mediaId: String, audio: Boolean = false) {
        val local = library.find(mediaId) ?: throw IllegalArgumentException("Not in the library")
        val id = U.parseId(mediaId)
        val before = local.subs.size
        scope.launch {
            val rec = syncer?.process(if (id.isEpisode) "series" else "movie", mediaId, local.video, library.sourceFilename(mediaId), audio = audio)
            if (rec == null) {
                if (syncer != null) return@launch notice("Subtitle check already running")
                val r = subs.fetchFor(if (id.isEpisode) "series" else "movie", mediaId, local.video.parentFile!!, local.video.nameWithoutExtension, null)
                library.invalidate()
                return@launch notice(if (r.saved.isNotEmpty()) "Added ${r.saved.size} subtitle file(s)" else "No new subtitles found")
            }
            val n = rec.optJSONObject("files")?.length() ?: 0
            val ch = rec.optJSONArray("changed")
            notice(when {
                ch != null && ch.length() > 0 -> "Subtitles fixed: ${ch.getString(0)}"
                n == 0 -> "No subtitles found"
                n > before -> "Added ${n - before} subtitle file(s) · ${syncSummary(rec).substringAfter(" · ", "checked")}"
                else -> "Subtitles checked · ${syncSummary(rec).substringAfter(" · ", "ok")}"
            })
        }
    }

    fun pause(id: String) {
        val j = get(id) ?: return
        if (j.status == "downloading" || j.status == "queued") { j.status = "paused"; j.call?.cancel() }
        j.speed = 0; save()
    }

    fun resume(id: String) {
        val j = get(id) ?: return
        if (j.status !in listOf("paused", "error")) return
        if (!j.j.optBoolean("embeddedSource")) throw ApiError(409, "Choose a new stream to continue this download.")
        j.status = "queued"; j.j.put("attempts", 0).put("error", JSONObject.NULL)
        save(); pump()
    }

    private fun finishCancel(job: Job) {
        val dir = File(job.j.getString("dir"))
        File(dir, "${job.j.getString("baseName")}.part").delete()
        if (library.find(job.mediaId) == null) {
            job.j.optJSONObject("subs")?.optJSONArray("files")?.let { a -> for (i in 0 until a.length()) File(dir, a.getString(i)).delete() }
            File(dir, "${job.j.getString("baseName")}.thumb.jpg").delete()
        }
        synchronized(lock) { jobs.remove(job) }
        val others = synchronized(lock) { jobs.any { it.j.optString("imdbId") == job.j.optString("imdbId") && it.status in active } }
        if (!others) runCatching { library.cleanupTitleIfEmpty(File(job.j.getString("titleDir")), job.j.getString("type")) }
        save()
    }

    fun cancel(id: String) {
        val j = get(id) ?: return
        if (j.status == "done") { synchronized(lock) { jobs.remove(j) }; save(); return }
        val running = j.status == "downloading"
        j.status = "canceled"
        if (running) j.call?.cancel() else finishCancel(j)
    }

    fun clearFinished() { synchronized(lock) { jobs.removeAll { it.status == "done" } }; save() }
}
