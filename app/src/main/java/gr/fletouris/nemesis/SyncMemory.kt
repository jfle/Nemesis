package gr.fletouris.nemesis

import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Remembered subtitle timings (5.3.2): the same release played with the same subtitle is timed at once next time
 * (resume, replay). Per device.
 *
 * Key: the release that plays ([StreamSubSync.sourceOf]) plus a fingerprint of the subtitle's timing (the first 40
 * cue starts to 0.1 s), so an AI translation shares the entry of the subtitle it was translated from, and a
 * translation that is still filling in already matches. Value: the delay to apply, positive = show later, with no
 * engine's own output correction in it: Media3 hears the sound [MEDIA3_LIVE_BIAS_NEURAL_MS] late, VLC and mpv don't,
 * so each engine adds its correction when it measures and none when it reads. Before 6.11.2 the value was Media3's
 * raw verdict, which came back 0.26 s off in VLC and mpv on the same release and subtitle (see [KEY_VERSION]).
 */
internal object SyncMemory {
    private const val LIMIT = 500

    /**
     * 6.11.2: entries are stored without an engine's output correction, and older entries mixed Media3's in. The
     * suffix retires them instead of applying them to the wrong engine (they are measured again once).
     */
    private const val KEY_VERSION = "c1"

    /** Media3's audio sink runs this far ahead of the position it stamps on what it hears (live checking only). */
    const val MEDIA3_LIVE_BIAS_NEURAL_MS = 260L
    const val MEDIA3_LIVE_BIAS_ENERGY_MS = 400L

    /** [MEDIA3_LIVE_BIAS_NEURAL_MS] or [MEDIA3_LIVE_BIAS_ENERGY_MS]: what to add to a live Media3 verdict, never to a remembered one. */
    fun media3LiveBias(neural: Boolean) = if (neural) MEDIA3_LIVE_BIAS_NEURAL_MS else MEDIA3_LIVE_BIAS_ENERGY_MS

    private val file by lazy { File(File(Core.app.filesDir, "data"), "subtitle-sync-memory.json") }
    private var cache: JSONObject? = null

    fun fingerprint(cues: List<Cue>): String? {
        if (cues.size < 20) return null
        val text = cues.sortedBy { it.start }.take(40).joinToString(",") { (it.start / 100).toString() }
        return MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
    }

    private fun key(source: String?, cues: List<Cue>): String? =
        if (source.isNullOrBlank()) null else fingerprint(cues)?.let { "$source|$it|$KEY_VERSION" }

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