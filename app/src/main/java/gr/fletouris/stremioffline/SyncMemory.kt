package gr.fletouris.stremioffline

import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Remembered subtitle timings (5.3.2): the same release played with the same subtitle is timed at once next time
 * (resume, replay). Per device.
 *
 * Key: the release that plays ([StreamSubSync.sourceOf]) plus a fingerprint of the subtitle's timing (the first 40
 * cue starts to 0.1 s), so an AI translation shares the entry of the subtitle it was translated from, and a
 * translation that is still filling in already matches. Value: the verdict's offset (ms the subtitle runs ahead of
 * the speech, in container time); each player adds its own output correction.
 */
internal object SyncMemory {
    private const val LIMIT = 500
    private val file by lazy { File(File(Core.app.filesDir, "data"), "subtitle-sync-memory.json") }
    private var cache: JSONObject? = null

    fun fingerprint(cues: List<Cue>): String? {
        if (cues.size < 20) return null
        val text = cues.sortedBy { it.start }.take(40).joinToString(",") { (it.start / 100).toString() }
        return MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
    }

    private fun key(source: String?, cues: List<Cue>): String? =
        if (source.isNullOrBlank()) null else fingerprint(cues)?.let { "$source|$it" }

    private fun load(): JSONObject = cache ?: (runCatching { U.readJson(file) }.getOrNull() ?: JSONObject()).also { cache = it }

    @Synchronized fun get(source: String?, cues: List<Cue>): Long? {
        val k = key(source, cues) ?: return null
        return load().optJSONObject(k)?.takeIf { it.has("offset") }?.getLong("offset")
    }

    @Synchronized fun put(source: String?, cues: List<Cue>, offset: Long, r: Double) {
        val k = key(source, cues) ?: return
        val all = load()
        all.put(k, JSONObject().put("offset", offset).put("r", Math.round(r * 100) / 100.0).put("date", System.currentTimeMillis()))
        if (all.length() > LIMIT) {
            val oldest = all.keys().asSequence().toList().sortedBy { all.optJSONObject(it)?.optLong("date") ?: 0L }
            oldest.take(all.length() - LIMIT).forEach { all.remove(it) }
        }
        runCatching { U.writeAtomic(file, all.toString()) }
    }
}