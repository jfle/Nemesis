package gr.fletouris.stremioffline

import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import android.widget.Toast
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File

/** A playback-scoped picker. Subtitle files stay private and are removed when playback closes. */
internal class OnlineSubtitlePicker(
    private val activity: AppCompatActivity,
    private val stream: JSONObject
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val cacheParent = File(activity.cacheDir, "online-subtitles")
    private val cache = File(cacheParent, java.util.UUID.randomUUID().toString())
    private val files = mutableMapOf<Subtitles.OnlineTrack, File>()
    private var result: Subtitles.OnlineResult? = null
    private var dialog: AlertDialog? = null
    private var automatic: kotlinx.coroutines.Job? = null

    fun cancelAutomatic() { automatic?.cancel(); automatic = null }

    /** Find a playable match in the user's language order. Manual choices always take precedence. */
    fun selectPreferred(select: (File, Subtitles.OnlineTrack) -> Unit) {
        cancelAutomatic()
        val languages = Core.cfg.subtitleLangs.toList()
        automatic = scope.launch {
            val found = runCatching { withContext(Dispatchers.IO) { Core.subs.onlineTracks(stream) } }.getOrNull()
                ?: return@launch
            if (!isActive) return@launch
            result = found
            for (language in languages) {
                val preferred = found.tracks.filter { it.lang == language }
                val original = preferred.filter { !it.ai }
                val ai = preferred.firstOrNull { it.ai }
                val attempts = original.filter { it.rank < 2 }.take(3).map { it to true } +
                    listOfNotNull(ai?.takeIf { it.rank == 2 }?.let { it to false }) +
                    original.take(2).map { it to false } +
                    listOfNotNull(ai?.takeIf { it.rank > 2 }?.let { it to false })
                for ((track, verifiedOnly) in attempts) {
                    if (!isActive) return@launch
                    val file = runCatching { downloadTrack(track, verifiedOnly) }.getOrNull() ?: continue
                    if (!isActive) return@launch
                    files[track] = file
                    select(file, track)
                    return@launch
                }
            }
        }
    }

    /** The receiver app may read a shared subtitle after the StremiOffline picker closes. */
    fun keepForExternalPlayback(file: File) {
        files.entries.removeAll { it.value == file }
    }

    fun show(select: (File, Subtitles.OnlineTrack) -> Unit) {
        cancelAutomatic()
        result?.takeIf { it.tracks.isNotEmpty() }?.let { showChoices(it, select); return }
        val loading = busy("Looking for subtitles…")
        val job = scope.launch {
            val found = runCatching { withContext(Dispatchers.IO) { Core.subs.onlineTracks(stream) } }.getOrNull()
            if (!isActive || dialog !== loading) return@launch
            loading.dismiss()
            if (found == null || found.tracks.isEmpty()) {
                val body = if (found == null || found.failed) "OpenSubtitles couldn’t be reached. You can try again."
                    else "No subtitles were found for this video."
                dialog = AlertDialog.Builder(activity).setTitle(el("No subtitles found")).setMessage(body)
                    .setPositiveButton(el("Try again")) { _, _ -> show(select) }
                    .setNegativeButton(el("Close"), null).show()
            } else {
                result = found
                showChoices(found, select)
            }
        }
        loading.setOnCancelListener { job.cancel() }
        loading.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { job.cancel(); loading.dismiss() }
    }

    private fun showChoices(result: Subtitles.OnlineResult, select: (File, Subtitles.OnlineTrack) -> Unit) {
        val tracks = result.tracks
        val duplicates = mutableMapOf<Pair<String, String>, Int>()
        val labels = tracks.map {
            val key = it.lang to it.source
            val index = (duplicates[key] ?: 0) + 1
            duplicates[key] = index
            "${AudioLanguages.display(it.lang)} · ${it.source}" + if (index > 1) " · $index" else ""
        }.toTypedArray()
        dialog = AlertDialog.Builder(activity).setTitle(el("Online subtitles"))
            .setItems(elAll(labels)) { _, index -> load(tracks[index], select) }
            .setNegativeButton(el("Close"), null).show()
    }

    private fun load(track: Subtitles.OnlineTrack, select: (File, Subtitles.OnlineTrack) -> Unit) {
        files[track]?.takeIf { it.exists() }?.let { select(it, track); return }
        val loading = busy("Loading ${AudioLanguages.display(track.lang)} subtitles…")
        val job = scope.launch {
            // Keep the worker responsible for its temporary file if the dialog or player closed.
            val loaded = runCatching {
                downloadTrack(track)
            }
            if (!isActive || dialog !== loading) return@launch
            loading.dismiss()
            loaded.onSuccess {
                files[track] = it
                select(it, track)
            }.onFailure { error ->
                val text = (error as? IllegalArgumentException)?.message ?: "Couldn’t load that subtitle. Try another track."
                Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
            }
        }
        loading.setOnCancelListener { job.cancel() }
        loading.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { job.cancel(); loading.dismiss() }
    }

    private suspend fun downloadTrack(track: Subtitles.OnlineTrack, verifiedOnly: Boolean = false): File = withContext(Dispatchers.IO) {
        cacheParent.listFiles()?.filter { it != cache && it.lastModified() < System.currentTimeMillis() - 86_400_000 }
            ?.forEach { it.deleteRecursively() }
        val file = Core.subs.saveOnlineTrack(track, cache, verifiedOnly)
        if (!isActive) {
            file.delete()
            cache.delete()
        }
        file
    }

    private fun busy(message: String): AlertDialog = AlertDialog.Builder(activity).setTitle(el("Online subtitles"))
        .setMessage(message).setNegativeButton(el("Cancel"), null).show().also { dialog = it }

    fun close() {
        scope.cancel()
        dialog?.dismiss()
        files.values.forEach { it.delete() }
        cache.delete()
    }
}
