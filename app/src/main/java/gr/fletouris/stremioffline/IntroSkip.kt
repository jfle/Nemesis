package gr.fletouris.stremioffline

import android.util.Log
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Opening credits ("intro") for series episodes: where they start and end, so the player can skip them.
 * Sources, best first: the audio of your own downloads compared across the season (exact for your file),
 * then the community databases TheIntroDB and IntroDB (also used while streaming).
 */
class IntroSkip(dir: File, private val client: AddonClient, private val library: Library) {
    data class Seg(val start: Long, val end: Long, val src: String)

    private companion object { const val TAG = "IntroSkip" }
    private val file = File(dir, "intros.json")
    private val printDir = File(dir, "fingerprints").apply { mkdirs() }
    private val store: JSONObject = U.readJson(file) ?: JSONObject()
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "intro-detect").apply { priority = Thread.MIN_PRIORITY } }

    private fun seg(j: JSONObject?, src: String): Seg? {
        if (j == null || !j.has("start") || !j.has("end")) return null
        val s = j.optLong("start"); val e = j.optLong("end")
        return if (e - s in 8_000..300_000) Seg(s, e, src) else null
    }

    /** What is already known for "tt…:season:episode", without any network or decoding. */
    @Synchronized fun known(id: String): Seg? {
        val r = store.optJSONObject(id) ?: return null
        // records from before 3.3.1 may hold a recap that was filed as the opening: ask again instead of trusting them
        return seg(r.optJSONObject("audio"), "audio") ?: if (r.optInt("v") >= 2) seg(r.optJSONObject("online"), "online") else null
    }

    /** The "previously on" recap of an episode, when the online databases list one. */
    @Synchronized fun recap(id: String): Seg? = store.optJSONObject(id)?.takeIf { it.optInt("v") >= 2 }?.let { seg(it.optJSONObject("recap"), "online") }

    /** Where the end credits start (0 = unknown). */
    @Synchronized fun creditsStart(id: String): Long = store.optJSONObject(id)?.takeIf { it.optInt("v") >= 2 }?.optJSONObject("credits")?.optLong("start") ?: 0L

    /** False when the last online lookup could not reach either database. */
    @Volatile var lastReachable = true; private set

    @Synchronized private fun save() = U.writeAtomic(file, store.toString())

    @Synchronized private fun put(id: String, key: String, s: Seg) {
        val r = store.optJSONObject(id) ?: JSONObject().also { store.put(id, it) }
        r.put(key, JSONObject().put("start", s.start).put("end", s.end))
        save()
    }

    @Synchronized private fun putOnline(id: String, intro: Seg?, recap: Seg?, credits: Long) {
        val r = store.optJSONObject(id) ?: JSONObject().also { store.put(id, it) }
        r.put("v", 2)
        if (intro != null) r.put("online", JSONObject().put("start", intro.start).put("end", intro.end)) else r.remove("online")
        if (recap != null) r.put("recap", JSONObject().put("start", recap.start).put("end", recap.end)) else r.remove("recap")
        if (credits > 0) r.put("credits", JSONObject().put("start", credits)) else r.remove("credits")
        save()
    }

    @Synchronized private fun checkedAt(id: String) = store.optJSONObject(id)?.optLong("checked") ?: 0L
    @Synchronized private fun markChecked(id: String) {
        (store.optJSONObject(id) ?: JSONObject().also { store.put(id, it) }).put("checked", System.currentTimeMillis()); save()
    }

    private fun valid(start: Long, end: Long) = end - start in 8_000..300_000 && start >= 0

    /** Asks TheIntroDB and IntroDB. A found opening, or the lack of one, is remembered (a miss is retried after 3 days). */
    fun lookupOnline(id: String, durationMs: Long = 0): Seg? {
        known(id)?.let { return it }
        if (!U.parseId(id).isEpisode) return null
        if (System.currentTimeMillis() - checkedAt(id) < 3 * 86_400_000L) return null
        fetchOnline(id, durationMs)
        return known(id)
    }

    /**
     * Once the real length of the video is known, asks again: TheIntroDB picks the timestamps of the matching cut
     * (theatrical, extended, a different release) when it is given the duration. Also fills in the recap and credits.
     */
    fun refreshOnline(id: String, durationMs: Long): Seg? {
        if (durationMs <= 0 || !U.parseId(id).isEpisode) return known(id)
        fetchOnline(id, durationMs)
        return known(id)
    }

    private fun overlap(a: Seg, b: Seg) = maxOf(0L, minOf(a.end, b.end) - maxOf(a.start, b.start))

    private fun fetchOnline(id: String, durationMs: Long) {
        val p = U.parseId(id)
        var reachable = false
        val intros = mutableListOf<Seg>()
        var recap: Seg? = null
        var credits = 0L
        val tidb = runCatching {
            val url = "https://api.theintrodb.org/v3/media?imdb_id=${p.imdbId}&season=${p.season}&episode=${p.episode}" +
                if (durationMs > 0) "&duration_ms=$durationMs" else ""
            val j = client.getJson(url, 10_000)
            reachable = true
            j.optJSONArray("intro")?.let { a ->
                for (i in 0 until a.length()) {
                    val o = a.optJSONObject(i) ?: continue
                    if (o.isNull("end_ms")) continue
                    val s = if (o.isNull("start_ms")) 0L else o.optLong("start_ms")
                    val e = o.optLong("end_ms")
                    if (valid(s, e)) intros += Seg(s, e, "online")
                }
            }
            j.optJSONArray("recap")?.optJSONObject(0)?.let { o ->
                if (!o.isNull("end_ms")) { val s = if (o.isNull("start_ms")) 0L else o.optLong("start_ms"); val e = o.optLong("end_ms"); if (valid(s, e)) recap = Seg(s, e, "online") }
            }
            j.optJSONArray("credits")?.optJSONObject(0)?.let { o -> if (!o.isNull("start_ms")) credits = o.optLong("start_ms") }
        }
        if (tidb.exceptionOrNull().let { it is HttpException && it.status == 404 }) reachable = true
        // IntroDB always, too: it lists the recap and the end credits, and some openings that TheIntroDB has filed under the recap
        runCatching {
            val j = client.getJson("https://api.introdb.app/segments?imdb_id=${p.imdbId}&season=${p.season}&episode=${p.episode}", 10_000)
            reachable = true
            j.optJSONObject("intro")?.let { o -> val s = o.optLong("start_ms"); val e = o.optLong("end_ms"); if (valid(s, e)) intros += Seg(s, e, "online") }
            j.optJSONObject("recap")?.let { o -> val s = o.optLong("start_ms"); val e = o.optLong("end_ms"); if (recap == null && e - s in 8_000..200_000 && s >= 0) recap = Seg(s, e, "online") }
            j.optJSONObject("outro")?.let { o -> val s = o.optLong("start_ms"); if (credits == 0L && s > 0) credits = s }
        }.onFailure { if (it is HttpException && it.status == 404) reachable = true }
        lastReachable = reachable
        val r = recap
        // an "opening" that is mostly the recap is the recap: the real opening is the next one listed
        val intro = intros.firstOrNull { r == null || overlap(it, r) < (it.end - it.start) / 2 }
        Log.d(TAG, "$id: online lookup duration=${durationMs / 1000}s -> opening ${intro?.let { "${it.start / 1000}s-${it.end / 1000}s" } ?: "none"}, recap ${r?.let { "${it.start / 1000}s-${it.end / 1000}s" } ?: "none"}, credits ${if (credits > 0) "${credits / 1000}s" else "none"} (reachable=$reachable, theintrodb=${tidb.exceptionOrNull()?.message ?: "ok"})")
        if (!reachable) return
        putOnline(id, intro, r, credits)
        if (intro == null) markChecked(id)
    }

    /** What is stored, for diagnosing a missed skip: the timestamps and the fingerprints on disk. */
    @Synchronized fun debugJson(): JSONObject {
        val prints = org.json.JSONArray()
        printDir.listFiles().orEmpty().sortedBy { it.name }.forEach { prints.put(JSONObject().put("name", it.name).put("bytes", it.length())) }
        return JSONObject().put("store", JSONObject(store.toString())).put("fingerprints", prints)
    }

    // ---- audio comparison between downloaded episodes

    private fun printFile(id: String) = File(printDir, id.replace(':', '_') + ".fp")

    private fun readPrint(f: File, expectLength: Long?): IntroDetector.Print? = runCatching {
        if (!f.isFile) return null
        DataInputStream(f.inputStream().buffered()).use { d ->
            if (d.readInt() != 0x49503031) return null
            val len = d.readLong()
            if (expectLength != null && len != expectLength) return null
            val dur = d.readLong(); val n = d.readInt()
            IntroDetector.Print(IntArray(n) { d.readInt() }, BooleanArray(n) { d.readBoolean() }, dur)
        }
    }.getOrNull()

    private fun writePrint(f: File, length: Long, p: IntroDetector.Print) = runCatching {
        DataOutputStream(f.outputStream().buffered()).use { d ->
            d.writeInt(0x49503031); d.writeLong(length); d.writeLong(p.durationMs); d.writeInt(p.bits.size)
            p.bits.forEach { d.writeInt(it) }; p.loud.forEach { d.writeBoolean(it) }
        }
    }

    private fun print(id: String, video: File): IntroDetector.Print? {
        val f = printFile(id)
        readPrint(f, video.length())?.let { return it }
        val p = IntroDetector.fingerprint(video) ?: return null
        writePrint(f, video.length(), p)
        return p
    }

    // ---- live: recognise the opening while it plays (streams too), from fingerprints of other episodes

    /** Fingerprints of other episodes of this series (same season first, nearest episodes first), whatever way they were made. */
    private fun refPrints(id: String): List<Pair<String, IntroDetector.Print>> {
        val p = U.parseId(id)
        if (!p.isEpisode) return emptyList()
        val files = printDir.listFiles { f -> f.name.startsWith("${p.imdbId}_") && f.name.endsWith(".fp") }.orEmpty()
        return files.mapNotNull { f ->
            val parts = f.name.removeSuffix(".fp").split('_')
            val season = parts.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
            val ep = parts.getOrNull(2)?.toIntOrNull() ?: return@mapNotNull null
            if (season == p.season && ep == p.episode) null else Triple("${p.imdbId}:$season:$ep", f, abs(season - p.season!!) * 1000 + abs(ep - p.episode!!))
        }.sortedBy { it.third }.take(3).mapNotNull { (rid, f, _) -> readPrint(f, null)?.let { rid to it } }
    }

    /** The fingerprint of an episode that was streamed (kept so the next episode can be recognised). */
    fun saveLivePrint(id: String, p: IntroDetector.Print) {
        if (!U.parseId(id).isEpisode || p.bits.size < 3000 || p.loud.count { it } < 2000) return
        val f = printFile(id)
        if (f.isFile && readPrint(f, 0L) == null) return // keep a print made from a real file
        writePrint(f, 0L, p)
    }

    /**
     * Compares what has been heard so far with other episodes. While the opening is still playing, the end is taken
     * from the other episode (its known timestamps, moved by the time difference); once it has ended, the shared
     * stretch itself gives the timestamps for both episodes.
     */
    fun liveMatch(id: String, cur: IntroDetector.Print): Seg? {
        known(id)?.let { return it }
        val edge = cur.bits.size.toLong() * IntroDetector.HOP_MS
        for ((rid, ref) in refPrints(id)) {
            val m = IntroDetector.match(cur, ref, 100) ?: continue
            val offset = m.bStart - m.aStart
            val refSeg = known(rid)
            val inProgress = m.aEnd >= edge - 4_000
            if (inProgress) {
                // the other episode must know its opening, and the matched part must lie inside it
                if (refSeg == null || m.bStart < refSeg.start - 3_000 || m.bEnd > refSeg.end + 3_000) continue
                val s = Seg(maxOf(0L, refSeg.start - offset), refSeg.end - offset, "audio")
                if (!valid(s.start, s.end)) continue
                put(id, "audio", s); Log.d(TAG, "$id: opening ${s.start / 1000}s–${s.end / 1000}s recognised live from $rid")
                return s
            }
            if (!valid(m.aStart, m.aEnd)) continue
            val s = Seg(m.aStart, m.aEnd, "audio")
            put(id, "audio", s)
            if (refSeg == null && valid(m.bStart, m.bEnd)) put(rid, "audio", Seg(m.bStart, m.bEnd, "audio"))
            Log.d(TAG, "$id: opening ${s.start / 1000}s–${s.end / 1000}s learned live from $rid")
            return s
        }
        return null
    }

    /** Background: remember the opening of this downloaded episode (online first, then by comparing it with the season's other downloads). */
    fun analyze(id: String) { worker.execute { runCatching { analyzeNow(id) }.onFailure { Log.w(TAG, "analyze $id failed", it) } } }

    private fun analyzeNow(id: String) {
        val p = U.parseId(id)
        if (!p.isEpisode) return
        val title = library.title(p.imdbId) ?: run { Log.d(TAG, "$id: title not in library"); return }
        val me = title.episodes["${p.season}:${p.episode}"] ?: run { Log.d(TAG, "$id: episode not in library"); return }
        val mine = print(id, me.video)
        Log.d(TAG, "$id: fingerprint ${mine?.bits?.size ?: "none"} frames, ${mine?.loud?.count { it } ?: 0} loud")
        lookupOnline(id, mine?.durationMs ?: 0)
        if (mine == null || known(id)?.src == "audio") return
        val others = title.episodes.values.filter { it.season == p.season && it.episode != p.episode }
            .sortedBy { abs(it.episode - p.episode!!) }.take(3)
        val hits = mutableListOf<Pair<String, IntroDetector.Match>>()
        for (o in others) {
            val oid = "${p.imdbId}:${o.season}:${o.episode}"
            val op = print(oid, o.video) ?: continue
            IntroDetector.match(mine, op)?.let { hits += oid to it }
            if (hits.size >= 2) break
        }
        Log.d(TAG, "$id: compared with ${others.size} episode(s), ${hits.size} shared opening(s)")
        if (hits.isEmpty()) return
        // two comparisons that agree are better than one; otherwise take the longest shared stretch
        val lead = hits.maxByOrNull { it.second.frames }!!.second
        val agree = hits.map { it.second }.filter { abs(it.aStart - lead.aStart) <= 3_000 && abs(it.aEnd - lead.aEnd) <= 3_000 }
        val start = agree.map { it.aStart }.average().toLong(); val end = agree.map { it.aEnd }.average().toLong()
        if (valid(start, end)) { put(id, "audio", Seg(start, end, "audio")); Log.d(TAG, "$id: opening ${start / 1000}s–${end / 1000}s from audio") }
        // the other episode learns its opening from the same comparison
        for ((oid, m) in hits) if (known(oid)?.src != "audio" && valid(m.bStart, m.bEnd)) put(oid, "audio", Seg(m.bStart, m.bEnd, "audio"))
    }

    /** After start-up: every downloaded episode of a season that has none yet (a few at a time, in the background). */
    fun sweep() {
        worker.execute {
            Log.d(TAG, "sweep: ${library.index().second.size} series")
            runCatching {
                var budget = 40
                for (title in library.index().second.values) {
                    val bySeason = title.episodes.values.groupBy { it.season }
                    for ((_, eps) in bySeason) {
                        for (e in eps) {
                            val id = "${title.imdbId}:${e.season}:${e.episode}"
                            if (known(id)?.src == "audio" || budget <= 0) continue
                            budget--
                            runCatching { analyzeNow(id) }.onFailure { Log.w(TAG, "analyze $id failed", it) }
                        }
                    }
                }
            }
        }
    }
}
