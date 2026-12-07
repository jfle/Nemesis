package gr.fletouris.stremioffline

import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.max

/**
 * After a download: asks the subtitle addons again with the file's OpenSubtitles hash, then checks every
 * subtitle in the wanted languages against a timing reference and fixes offset / frame-rate problems.
 *
 * Reference, best first: a text subtitle track inside the MKV → an English subtitle the addons matched to this
 * file (agreed by ≥2 sources when possible) → just the video length.
 * Results go to "<video base>.subsync.json"; the best subtitle per language becomes "<base>.<lang>.srt".
 */
class SubSyncer(private val cfg: Config, private val subs: Subtitles, private val library: Library) {
    private data class Request(val fetch: Boolean, val audio: Boolean, val newTranslation: String?)
    private val pending = HashMap<String, Request?>()

    data class Media(val durationMs: Long, val fps: Double?, val mkv: MkvInfo?)

    fun probe(video: File): Media {
        var mkv: MkvInfo? = null
        if (Mkv.isMkv(video)) mkv = runCatching { Mkv.read(video, true) }.getOrNull()
        var dur = mkv?.durationMs ?: 0L
        var fps = mkv?.fps
        if (dur <= 0) runCatching {
            val r = MediaMetadataRetriever()
            try { r.setDataSource(video.absolutePath); dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0 } finally { r.release() }
        }
        if (fps == null) runCatching {
            val ex = MediaExtractor()
            try {
                ex.setDataSource(video.absolutePath)
                for (i in 0 until ex.trackCount) {
                    val f = ex.getTrackFormat(i)
                    if (f.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true && f.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        fps = runCatching { f.getFloat(MediaFormat.KEY_FRAME_RATE).toDouble() }.getOrElse { f.getInteger(MediaFormat.KEY_FRAME_RATE).toDouble() }
                        break
                    }
                }
            } finally { ex.release() }
        }
        return Media(dur, fps, mkv)
    }

    private fun sha(t: String) = MessageDigest.getInstance("SHA-1").digest(t.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)

    private fun englishReference(urls: List<String>, durMs: Long): Pair<List<Cue>, String>? {
        val c = urls.take(4).mapNotNull { u -> subs.downloadText(u, "eng")?.let { SubText.parse(it) } }
            .filter { it.size >= 50 && (durMs <= 0 || SyncEngine.durationOnly(it, durMs).status == "lengthok") }
        if (c.isEmpty()) return null
        if (c.size == 1) return c[0] to "English subtitle for this file"
        val agree = IntArray(c.size)
        for (i in c.indices) for (j in i + 1 until c.size) {
            val f = Aligner.align(c[i], c[j])
            if (f.conf > 0.5 && abs(f.a - 1) < 1e-4 && abs(f.b) < 300) { agree[i]++; agree[j]++ }
        }
        val best = c.indices.maxByOrNull { agree[it] * 10 - it }!!
        return c[best] to (if (agree[best] > 0) "English subtitles for this file" else "English subtitle for this file")
    }

    private val RANK = mapOf("embedded" to 0, "ok" to 1, "synced" to 2, "fps" to 3, "split" to 3, "lengthok" to 4, "unverified" to 6, "rejected" to 9)
    private fun rank(v: SyncVerdict) = (RANK[v.status] ?: 7) + (if (v.status == "fps" && v.reference == null) 2 else 0)

    private class Entry(val file: File?, val cues: List<Cue>, var verdict: SyncVerdict, val source: String, val n: Int, val partial: Int? = null) {
        val textKey by lazy { cues.joinToString("\u0001") { SubText.cleanText(it.text).trim() }.hashCode() }
    }

    /** Runs the whole pass; returns the record written (or null if a pass for this file is already running → re-run queued). */
    fun process(type: String, stremioId: String, video: File, filename: String?, fetch: Boolean = true,
                audio: Boolean = false, newTranslation: String? = null): JSONObject? {
        val key = video.absolutePath
        var request = Request(fetch, audio, newTranslation)
        synchronized(pending) {
            if (pending.containsKey(key)) {
                val old = pending[key]
                pending[key] = Request(fetch || old?.fetch == true, audio || old?.audio == true,
                    newTranslation ?: old?.newTranslation)
                return null
            }
            pending[key] = null
        }
        try {
            while (true) {
                val rec = pass(type, stremioId, video, filename, request)
                synchronized(pending) {
                    val next = pending[key]
                    if (next == null) {
                        pending.remove(key)
                        return rec
                    }
                    request = next
                    pending[key] = null
                }
            }
        } catch (error: Throwable) {
            synchronized(pending) { pending.remove(key) }
            throw error
        } finally { library.invalidate() }
    }

    private fun pass(type: String, stremioId: String, video: File, filename: String?, request: Request): JSONObject {
        val t0 = System.currentTimeMillis()
        val dir = video.parentFile!!; val base = video.nameWithoutExtension
        val recFile = File(dir, "$base.subsync.json")
        val old = U.readJson(recFile)?.optJSONObject("files") ?: JSONObject()
        val oldBySha = HashMap<String, JSONObject>()
        old.keys().forEach { k -> old.optJSONObject(k)?.let { o -> o.optString("sha").takeIf { it.isNotEmpty() }?.let { oldBySha[it] = o } } }

        val media = probe(video)
        val hash = runCatching { OsHash.of(video) }.getOrNull()
        var refs: List<String> = emptyList()
        var translating = 0
        var fetchErr: String? = null
        if (request.fetch) runCatching {
            val r = subs.fetchFor(type, stremioId, dir, base, filename, hash, video.length(), extraSlots = 2)
            refs = r.refs
            if (r.errors.isNotEmpty() && r.found == 0) fetchErr = r.errors[0]
        }.onFailure { fetchErr = it.message }

        // Reference (3.0): the subtitle track inside the video when there is one — otherwise the audio is the ground
        // truth. The English reference subtitle is first checked against the speech in the audio and corrected
        // (it may belong to another release), then used as a dense, clean reference; when it doesn't fit the audio
        // at all, subtitles are aligned to the speech directly.
        val embRef = media.mkv?.let { Mkv.referenceTrack(it) }
        var refNote: String? = null
        var audioWins: List<AudioSpeech.Win>? = null
        var ref: Pair<List<Cue>, String>? = embRef?.let { it.cues to "the subtitle track inside the video" }
        if (ref == null) {
            val english = englishReference(refs, media.durationMs)
            val wins = runCatching { AudioSpeech.windows(video, media.durationMs) }.getOrNull()?.takeIf { w -> w.sumOf { it.spans.size } >= 40 }
            val speech = wins?.takeIf { AudioSpeech.isFull(it, media.durationMs) }?.let { AudioSpeech.spans(it) }?.takeIf { it.size >= 150 }
            if (english != null && speech != null) {
                val v = SplitSync.verdict(english.first, speech, "the audio track", media.durationMs)
                when {
                    v.status == "ok" -> ref = english.first to "${english.second} (checked against the audio)"
                    v.changes && v.conf >= 0.4 -> { ref = v.apply(english.first) to "${english.second}, corrected to the audio"; refNote = "English reference: ${v.note}" }
                    else -> audioWins = wins // the English subtitle doesn't fit this video: use the speech itself
                }
            } else if (english != null && !request.audio) ref = english
            else if (wins != null) audioWins = wins
        }
        val speechRef: List<Cue>? = audioWins?.takeIf { AudioSpeech.isFull(it, media.durationMs) }?.let { AudioSpeech.spans(it) }
        val refName: String? = if (audioWins != null) "the audio track" else ref?.second
        val meta = SubMeta.read(dir, base)

        val wanted = cfg.subtitleLangs.toMutableList()
        request.newTranslation?.substringAfter("$base.")?.substringBefore('.')?.let(U::normLang)
            ?.takeIf { it != "und" && it !in wanted }?.let(wanted::add)
        val files = JSONObject()
        val changed = mutableListOf<String>()
        val dropped = org.json.JSONArray()
        for (lang in wanted) {
            val code = U.lang2(lang)
            val entries = ArrayList<Entry>()
            val seen = HashSet<String>()
            // embedded tracks in this language are perfect by definition
            media.mkv?.textTracks?.filter { U.normLang(it.lang.substringBefore('-')) == lang && !it.forced && it.cues.size >= 5 }?.forEach {
                if (seen.add(sha(SubText.toSrt(it.cues)))) entries += Entry(null, it.cues, SyncVerdict("embedded", conf = 1.0, note = "From the video file"), "embedded", 0)
            }
            val current = dir.listFiles()?.filter { f -> U.isSub(f.name) && f.name.startsWith("$base.") && run {
                val mid = f.name.substring(base.length + 1).substringBefore('.')
                U.normLang(mid) == lang || (mid.isEmpty() && lang == wanted.first())
            } }?.sortedBy { it.name } ?: emptyList()
            for ((i, f) in current.withIndex()) {
                val raw = runCatching { SubText.parse(f.readText()) }.getOrDefault(emptyList())
                val cues = SubText.stripProgress(raw)
                val s = sha(SubText.toSrt(cues))
                if (!seen.add(s)) { f.delete(); continue }           // duplicate of an embedded/other track
                val prev = oldBySha[s]
                val partial = SubText.translationProgress(raw)?.takeIf { it < 100 } ?: prev?.optInt("partial")?.takeIf { it in 1..99 }
                // the subtitle's own frame rate (from OpenSubtitles) against the video's: a hint for the aligner
                val hint = meta.optJSONObject(f.name)?.optDouble("fps", 0.0)?.takeIf { it > 10 }?.let { sf -> media.fps?.takeIf { it > 10 }?.let { vf -> sf / vf } }
                    ?.takeIf { abs(it - 1) > 0.0005 }
                var v = when {
                    speechRef != null -> SplitSync.verdict(cues, speechRef, "the audio track", media.durationMs, hint)
                    audioWins != null -> AudioSpeech.verdict(cues, audioWins, media.durationMs)
                    ref != null -> SplitSync.verdict(cues, ref.first, ref.second, media.durationMs, hint).let { sv ->
                        // keep the anchor-based check when the split aligner has nothing better to say
                        if (sv.status in setOf("ok", "synced", "fps", "split")) sv else SyncEngine.withReference(cues, ref.first, ref.second, media.durationMs)
                    }
                    else -> SyncEngine.durationOnly(cues, media.durationMs)
                }
                // a file we already corrected re-checks as "ok": keep showing what was fixed
                if (prev != null && prev.optString("status") in setOf("synced", "fps", "split", "embedded") && v.status in setOf("ok", "lengthok"))
                    v = SyncVerdict(prev.optString("status"), prev.optDouble("a", 1.0), prev.optLong("b"), max(v.conf, prev.optDouble("conf", 0.0)),
                        prev.str("reference"), prev.optString("note"))
                        .copy(status = "kept:" + prev.optString("status"))
                val source = if (f.name.substringAfter("$base.$code.").startsWith("ai")) "ai"
                    else prev?.str("source") ?: meta.optJSONObject(f.name)?.str("source") ?: "addon"
                entries += Entry(f, cues, v, source, i, partial)
            }
            if (entries.isEmpty()) continue
            val good = entries.any { it.verdict.status != "rejected" }
            val complete = entries.any { it.verdict.status != "rejected" && it.partial == null }
            val sorted = entries.filter { !(good && it.verdict.status == "rejected") && !(complete && it.partial != null) }
                .sortedWith(compareBy<Entry>(
                    { rank(it.verdict.copy(status = it.verdict.status.removePrefix("kept:"))) + (if (it.partial != null) 5 else 0) },
                    { if (it.file?.name == request.newTranslation && request.newTranslation != null) 0 else 1 },
                    { -it.verdict.conf }, { it.n },
                ))
            // drop near-duplicates (same lines, same timing after correction)
            val keep = ArrayList<Entry>()
            for (e in sorted) {
                val fixed = if (e.verdict.status.startsWith("kept:")) e.cues else e.verdict.apply(e.cues)
                val dup = keep.any { k ->
                    if (k.textKey != e.textKey) return@any false
                    val kf = if (k.verdict.status.startsWith("kept:")) k.cues else k.verdict.apply(k.cues)
                    kf.size == fixed.size && kf.zip(fixed).map { abs(it.first.start - it.second.start) }.average() < 250
                }
                if (dup) dropped.put(JSONObject().put("file", e.file?.name).put("why", "duplicate").put("status", e.verdict.status.removePrefix("kept:")).put("note", e.verdict.note))
                else if (keep.size > max(cfg.maxSubsPerLang, 2)) dropped.put(JSONObject().put("file", e.file?.name).put("why", "extra"))
                else keep += e
            }
            entries.filter { it !in sorted }.forEach { e -> dropped.put(JSONObject().put("file", e.file?.name).put("why", if (e.partial != null) "unfinished translation" else "wrong version").put("note", e.verdict.note)) }
            // write corrected/normalised copies to temp names, then swap into place
            val temps = keep.mapIndexed { i, e ->
                val out = SubText.toSrt(if (e.verdict.status.startsWith("kept:")) e.cues else e.verdict.apply(e.cues))
                val tmp = File(dir, "$base.$code.sync$i.tmp"); tmp.writeText(out, Charsets.UTF_8)
                Triple(tmp, out, e)
            }
            entries.forEach { e ->
                if (e.verdict.status == "rejected" && temps.none { it.third === e }) Log.i("SubSync", "dropped ${e.file?.name}: ${e.verdict.note}")
                e.file?.delete()
            }
            for ((i, t) in temps.withIndex()) {
                val (tmp, out, e) = t
                val name = if (i == 0) "$base.$code.srt" else "$base.$code.${i + 1}.srt"
                val dst = File(dir, name); dst.delete(); tmp.renameTo(dst)
                val v = e.verdict.copy(status = e.verdict.status.removePrefix("kept:"))
                if (v.changes && !e.verdict.status.startsWith("kept:")) changed += v.note
                files.put(name, JSONObject().put("status", v.status).put("note", v.note).put("a", v.a).put("b", v.b)
                    .put("conf", "%.2f".format(v.conf).toDouble()).put("reference", v.reference ?: JSONObject.NULL)
                    .put("source", e.source).put("sha", sha(out)).put("lang", lang).put("partial", e.partial ?: JSONObject.NULL)
                    .put("parts", v.segments?.size ?: 1))
                if (i == 0 && e.partial != null) translating = max(translating, e.partial)
            }
        }
        val rec = JSONObject().put("engine", ENGINE).put("checkedAt", System.currentTimeMillis()).put("tookMs", System.currentTimeMillis() - t0)
            .put("videoHash", hash ?: JSONObject.NULL).put("durationMs", media.durationMs).put("fps", media.fps ?: JSONObject.NULL)
            .put("reference", refName ?: JSONObject.NULL).put("referenceNote", refNote ?: JSONObject.NULL).put("files", files).put("changed", org.json.JSONArray(changed)).put("dropped", dropped)
            .put("fetchError", fetchErr ?: JSONObject.NULL).put("translating", translating)
        U.writeAtomic(recFile, rec.toString(2))
        return rec
    }

    /** Has this download been synced by the current engine? (false → the library re-sync picks it up) */
    fun upToDate(video: File): Boolean =
        (U.readJson(File(video.parentFile, video.nameWithoutExtension + ".subsync.json"))?.optInt("engine", 0) ?: 0) >= ENGINE

    /**
     * Re-syncs every download that the current engine hasn't checked yet, one at a time, in the background.
     * Resumable: each file is marked when done, so closing the app just continues next time.
     */
    fun resyncLibrary(onDone: (Int, Int) -> Unit) {
        val items = runCatching { library.summary() }.getOrNull() ?: return
        val ids = ArrayList<Pair<String, String>>()
        for (i in 0 until items.length()) {
            val t = items.optJSONObject(i) ?: continue
            if (t.optString("type") == "movie") ids += "movie" to t.optString("id")
            else t.optJSONArray("episodes")?.let { a -> for (k in 0 until a.length()) a.optJSONObject(k)?.optString("id")?.let { ids += "series" to it } }
        }
        var done = 0; var fixed = 0
        for ((type, id) in ids) {
            val local = library.find(id) ?: continue
            if (upToDate(local.video)) continue
            val rec = runCatching { process(type, id, local.video, library.sourceFilename(id)) }.onFailure { Log.w("SubSync", "re-sync $id: ${it.message}") }.getOrNull()
            done++
            if ((rec?.optJSONArray("changed")?.length() ?: 0) > 0) fixed++
        }
        if (done > 0) onDone(done, fixed)
    }

    companion object {
        const val ENGINE = 4 // 4: speech found with Silero VAD
        /** Short label for the UI/player: "Synced to video", "Auto-synced −2.1 s", … */
        fun badge(o: JSONObject?): String? {
            o ?: return null
            if (o.optInt("partial") in 1..99) return "AI translation ${o.optInt("partial")}% done"
            return when (o.optString("status")) {
                "embedded" -> "From the video file"
                "ok" -> "Verified in sync"
                "synced" -> "Auto-synced " + "%+.1f s".format(o.optLong("b") / 1000.0).replace("-", "−")
                "fps" -> o.optString("note").substringBefore(" (").substringBefore(",").ifEmpty { "Frame rate fixed" }
                "split" -> "Re-timed in ${o.optInt("parts", 2)} parts"
                "lengthok" -> "Length matches"
                "unverified" -> "Not verified"
                "rejected" -> "Probably wrong version"
                else -> null
            }
        }
    }
}
