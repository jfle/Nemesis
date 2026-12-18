package gr.fletouris.nemesis

import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.security.MessageDigest

/** Resolves fresh streams for the built-in players without putting provider URLs in the UI. */
internal class OnlinePlayback(private val activity: AppCompatActivity, private val mode: String) {
    private var dialog: AlertDialog? = null
    private var pausedAt: Long? = null

    fun paused() {
        if (pausedAt == null) pausedAt = android.os.SystemClock.elapsedRealtime()
    }

    fun resume(id: String, key: String?, position: Long) {
        val since = pausedAt ?: return
        pausedAt = null
        if (key == null || android.os.SystemClock.elapsedRealtime() - since < 10 * 60_000L ||
            dialog?.isShowing == true) return
        val original = PlaybackLauncher.candidate(id, key) ?: return
        resolve("Refreshing your stream…", {
            val matching = sources(original.getString("type"), id, original).map { it.getString("cid") }
                .filter { sameVideo(original, PlaybackLauncher.candidate(id, it)) }
            matching.firstOrNull { it != key } ?: matching.firstOrNull()
        }) { refreshed ->
            if (refreshed != null) {
                android.util.Log.i("NemesisPlayback", "Reopening $mode at the saved position after a long pause")
                switch(id, refreshed, position, true)
            }
        }
    }

    fun next(id: String, key: String, ended: Boolean) {
        if (dialog?.isShowing == true) return
        resolve("Looking for the next episode…", {
            val next = Core.browse.nextEpisodeId(id) ?: return@resolve null
            val options = if (Core.library.find(next) != null) emptyList()
                else sources("series", next, PlaybackLauncher.candidate(id, key)).filter { it.optBoolean("autoSafe") }
            next to options
        }) { result ->
            if (result == null) {
                if (ended) activity.finish() else message("There is no next episode available.")
                return@resolve
            }
            val (next, options) = result
            val local = Core.library.find(next) != null
            val selected = options.firstOrNull()
            if (local || selected != null) switch(next, selected?.getString("cid"), null, false)
            else {
                message("No matching stream for the next episode.")
                if (ended) activity.finish()
            }
        }
    }

    fun recover(id: String, key: String, position: Long?, automatic: Boolean, wrongAudio: Boolean = false) {
        if (dialog?.isShowing == true) return
        val current = PlaybackLauncher.candidate(id, key) ?: return
        resolve(if (automatic) "Refreshing the stream…" else "Finding streams…", {
            val alternatives = sources(current.getString("type"), id, current).filter { option ->
                val candidate = Core.cands.get(option.getString("cid"))
                (!automatic || option.optBoolean("autoSafe") || sameVideo(current, candidate)) &&
                    (!wrongAudio || !sameVideo(current, candidate))
            }
            val refreshed = alternatives.filter { it.getString("cid") != key }
            if (automatic && refreshed.isEmpty() && !wrongAudio) alternatives else refreshed
        }) { options ->
            when {
                options.isNullOrEmpty() && automatic -> failed(id, key, position, "Couldn't refresh this stream")
                options.isNullOrEmpty() -> message("No other matching stream is available.")
                automatic -> switch(id, options.first().getString("cid"), position, true)
                else -> {
                    val labels = options.map {
                        val audio = it.optJSONArray("audio")
                        val languages = if (audio == null) "" else (0 until audio.length()).joinToString(", ", transform = audio::optString)
                        listOfNotNull(it.str("res"), it.optString("source"), languages.takeIf(String::isNotBlank),
                            it.str("title")?.lineSequence()?.firstOrNull()?.take(100))
                            .joinToString(" · ")
                    }
                    dialog = GlassAlertDialog.Builder(activity).setTitle(el("Choose a stream"))
                        .setItems(elAll(labels.toTypedArray())) { _, index ->
                            switch(id, options[index].getString("cid"), position, false)
                        }.setNegativeButton(el("Cancel"), null).show()
                }
            }
        }
    }

    fun failed(id: String, key: String, position: Long?, title: String, wrongAudio: Boolean = false) {
        if (dialog?.isShowing == true || activity.isFinishing || activity.isDestroyed) return
        // A playback failure that isn't about the audio language may be the player, not the stream.
        if (!wrongAudio && PlaybackLauncher.fallback(activity, mode, id, key, position)) return
        if (!wrongAudio) PlaybackLauncher.candidate(id, key)?.let { StreamStats.failed(it) }
        dialog = GlassAlertDialog.Builder(activity).setTitle(title)
            .setPositiveButton(el("Choose another stream")) { d, _ ->
                d.dismiss()
                recover(id, key, position, automatic = false, wrongAudio = wrongAudio)
            }.setNegativeButton(el("Close"), null).show()
    }

    fun close() {
        dialog?.dismiss()
        dialog = null
    }

    private fun switch(id: String, key: String?, position: Long?, renewed: Boolean) {
        PlaybackLauncher.replace(activity, mode, id, key, position, renewed)
    }

    private fun <T> resolve(title: String, work: () -> T, done: (T) -> Unit) {
        if (activity.isFinishing || activity.isDestroyed) return
        val pending = GlassAlertDialog.Builder(activity).setTitle(title)
            .setMessage(el("Contacting your configured sources."))
            .setNegativeButton(el("Cancel"), null).show()
        dialog = pending
        Thread {
            val result = runCatching(work)
            activity.runOnUiThread {
                if (dialog !== pending || !pending.isShowing || activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                pending.dismiss()
                result.onSuccess(done).onFailure { message("Couldn't reach your sources. Try again.") }
            }
        }.start()
    }

    private fun message(text: String) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()

    companion object {
        private val episodeId = Regex("""^(tt\d+):\d+:\d+$""")

        fun isEpisode(id: String) = episodeId.matches(id)

        private fun preferenceKey(type: String, id: String) =
            "$type:" + (episodeId.matchEntire(id)?.groupValues?.get(1) ?: id)

        private fun preferences() = Core.app.getSharedPreferences("online_sources", android.content.Context.MODE_PRIVATE)

        fun sourceKey(manifest: String): String = MessageDigest.getInstance("SHA-256")
            .digest(manifest.toByteArray()).joinToString("") { "%02x".format(it) }

        fun preferredSource(type: String, id: String): String? =
            preferences().getString(preferenceKey(type, id), null)

        fun remember(candidate: JSONObject) {
            StreamStats.ready(candidate)
            val manifest = candidate.str("sourceManifest") ?: return
            val key = preferenceKey(candidate.getString("type"), candidate.getString("mediaId"))
            preferences().edit().putString(key, sourceKey(manifest)).apply()
        }

        private fun sameVideo(previous: JSONObject, next: JSONObject?): Boolean {
            if (next == null) return false
            if (previous.optString("id") == next.optString("id")) return true
            val hash = previous.str("videoHash")
            if (hash != null && hash == next.str("videoHash")) return true
            val filename = previous.str("filename")
            if (filename != null && filename == next.str("filename")) return true
            val label = previous.str("label")
            return label != null && label == next.str("label") && previous.str("sourceManifest") == next.str("sourceManifest")
        }

        private fun sources(type: String, id: String, previous: JSONObject?): List<JSONObject> {
            val streams = Core.browse.streams(type, id, online = true).getJSONArray("streams")
            return (0 until streams.length()).map(streams::getJSONObject)
                .filter { type !in setOf("movie", "series") || it.optBoolean("audioAllowed") }
                .sortedByDescending { previous != null && sameVideo(previous, Core.cands.get(it.getString("cid"))) }
        }
    }
}
