package gr.fletouris.stremioffline

import android.content.Context
import android.os.SystemClock
import org.json.JSONObject

/**
 * Smarter stream choice: remembers, per add-on and per release group, how fast streams started on this device, how
 * often they stalled and whether they failed. The stream list then prefers sources that start fast and play smoothly.
 */
object StreamStats {
    @Volatile var launchedAt = 0L
    @Volatile private var current: JSONObject? = null
    @Volatile private var readyAt = 0L
    @Volatile private var lastStall = 0L

    private fun prefs() = Core.app.getSharedPreferences("stream_stats", Context.MODE_PRIVATE)

    private fun keys(c: JSONObject): List<String> {
        val out = mutableListOf<String>()
        c.str("sourceManifest")?.let { out += "addon:" + OnlinePlayback.sourceKey(it) }
        val rel = Release.parse(listOfNotNull(c.str("filename"), c.str("label")).joinToString(" "), groupFrom = c.str("filename"))
        rel.group?.takeIf { it.isNotBlank() }?.let { out += "group:" + it.lowercase() }
        return out
    }

    @Synchronized private fun update(c: JSONObject, change: (JSONObject) -> Unit) {
        val p = prefs(); val e = p.edit()
        for (k in keys(c)) {
            val s = runCatching { JSONObject(p.getString(k, "{}")!!) }.getOrDefault(JSONObject())
            change(s); s.put("at", System.currentTimeMillis())
            e.putString(k, s.toString())
        }
        e.apply()
    }

    /** The stream started playing. */
    fun ready(c: JSONObject) {
        runCatching {
            val now = SystemClock.elapsedRealtime()
            val took = if (launchedAt > 0) now - launchedAt else -1L
            current = c; readyAt = now
            update(c) { s ->
                val n = s.optInt("n"); s.put("n", n + 1)
                if (took in 1..120_000) s.put("start", ((s.optDouble("start", took.toDouble()) * n + took) / (n + 1)))
            }
        }
    }

    /** The player is waiting for data. Counted as a stall only once playback had started. */
    fun buffering() {
        val c = current ?: return
        val now = SystemClock.elapsedRealtime()
        if (now - readyAt < 4000 || now - lastStall < 15_000) return
        lastStall = now
        runCatching { update(c) { it.put("stalls", it.optInt("stalls") + 1) } }
    }

    fun failed(c: JSONObject) = runCatching { update(c) { it.put("fails", it.optInt("fails") + 1) } }

    fun end() { current = null; launchedAt = 0 }

    /** Score change for a stream and a short reason, from what this device has seen before. */
    fun adjustment(c: JSONObject?): Pair<Double, String?> {
        if (c == null) return 0.0 to null
        return runCatching {
            var bonus = 0.0; var why: String? = null
            for (k in keys(c)) {
                val s = JSONObject(prefs().getString(k, null) ?: continue)
                val n = s.optInt("n"); val fails = s.optInt("fails"); val stalls = s.optInt("stalls")
                if (fails >= 2 && fails > n) { bonus -= 20; why = "failed here before" }
                if (n >= 2 && stalls.toDouble() / n >= 0.5) { bonus -= 12; why = why ?: "stalled here before" }
                val start = s.optDouble("start", -1.0)
                if (n >= 2 && start in 0.0..4000.0 && stalls.toDouble() / n < 0.5) { bonus += 8; why = why ?: "starts fast here" }
                if (n >= 2 && start > 10_000) { bonus -= 6; why = why ?: "slow to start here" }
            }
            bonus.coerceIn(-25.0, 15.0) to why
        }.getOrDefault(0.0 to null)
    }
}
