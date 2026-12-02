package gr.fletouris.stremioffline

import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File

/** A playback-scoped picker. Subtitle files stay private and are removed when playback closes. */
internal class OnlineSubtitlePicker(
    private val activity: AppCompatActivity,
    private val stream: JSONObject,
    private val downloaded: File? = null,
) {
    constructor(activity: AppCompatActivity, id: String, local: Library.Local) : this(
        activity,
        JSONObject().put("type", if (U.parseId(id).isEpisode) "series" else "movie")
            .put("stremioId", id).put("filename", Core.library.sourceFilename(id) ?: local.video.name),
        local.video,
    )

    private val videoLength = downloaded?.length()
    private val videoModified = downloaded?.lastModified()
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

    fun show(refresh: Boolean = false, select: (File, Subtitles.OnlineTrack) -> Unit) {
        cancelAutomatic()
        if (!refresh) result?.takeIf { it.tracks.isNotEmpty() || it.translations.isNotEmpty() }?.let { showChoices(it, select); return }
        val loading = busy("Looking for subtitles…")
        val job = scope.launch {
            val found = runCatching { withContext(Dispatchers.IO) { Core.subs.onlineTracks(stream, downloaded) } }.getOrNull()
            if (!isActive || dialog !== loading) return@launch
            loading.dismiss()
            if (found == null || (found.tracks.isEmpty() && found.translations.isEmpty())) {
                val body = if (found == null || found.failed) "OpenSubtitles couldn’t be reached. You can try again."
                    else "No subtitles were found for this video."
                dialog = AlertDialog.Builder(activity).setTitle(el("No subtitles found")).setMessage(body)
                    .setPositiveButton(el("Try again")) { _, _ -> show(refresh = true, select = select) }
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
        val original = result.tracks.filterNot { it.ai }
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        if (result.translations.isNotEmpty()) actions += el("Translate a source subtitle") to { showTranslations(result, select) }
        original.forEach { track -> actions += label(track.match, track.source) to { load(track, select) } }
        dialog = AlertDialog.Builder(activity).setTitle(el("Find subtitles"))
            .setItems(actions.map { it.first }.toTypedArray()) { _, index -> actions[index].second() }
            .setNeutralButton(el("Refresh")) { _, _ -> show(refresh = true, select = select) }
            .setNegativeButton(el("Close"), null).show()
    }

    private fun showTranslations(result: Subtitles.OnlineResult, select: (File, Subtitles.OnlineTrack) -> Unit) {
        val tracks = result.translations
        val target = subtitleLanguage(tracks.first().lang)
        dialog = AlertDialog.Builder(activity).setTitle(tr("Translate to $target", "Μετάφραση σε $target"))
            .setItems(tracks.map { label(requireNotNull(it.reference), null) }.toTypedArray()) {
                _, index -> chooseTranslation(tracks[index], select)
            }
            .setNeutralButton(el("Back")) { _, _ -> showChoices(result, select) }
            .setNegativeButton(el("Close"), null).show()
    }

    private fun label(match: Subtitles.Match, provider: String?): String =
        listOfNotNull(subtitleLanguage(match.lang), provider, if (match.hash) el("File match") else null,
            match.release.takeIf { it.isNotBlank() }?.take(100)).joinToString(" · ")

    private fun chooseTranslation(track: Subtitles.OnlineTrack, select: (File, Subtitles.OnlineTrack) -> Unit) {
        val existing = files[track]?.takeIf { it.isFile }
        if (existing == null) { load(track, select); return }
        dialog = AlertDialog.Builder(activity).setTitle(el("AI translation"))
            .setItems(elAll(arrayOf("Use saved translation", "Translate again"))) { _, choice ->
                if (choice == 0) select(existing, track) else load(track, select, fresh = true)
            }.setNegativeButton(el("Close"), null).show()
    }

    private fun load(track: Subtitles.OnlineTrack, select: (File, Subtitles.OnlineTrack) -> Unit, fresh: Boolean = false) {
        if (!fresh) files[track]?.takeIf { it.exists() }?.let { select(it, track); return }
        val lang = subtitleLanguage(track.lang)
        val loading = busy(if (track.ai) tr("Translating to $lang…", "Μετάφραση σε $lang…") else "Loading $lang subtitles…")
        val job = scope.launch {
            // Keep the worker responsible for its temporary file if the dialog or player closed.
            val loaded = runCatching {
                downloadTrack(track, fresh = fresh)
            }
            if (!isActive || dialog !== loading) return@launch
            loading.dismiss()
            loaded.onSuccess {
                files.put(track, it)?.takeIf { old -> downloaded == null && old != it }?.let(retiredFiles::add)
                select(it, track)
            }.onFailure { error ->
                val text = error.cause?.message ?: (error as? IllegalArgumentException)?.message ?: "Couldn’t load that subtitle. Try another track."
                dialog = AlertDialog.Builder(activity).setTitle(el("Subtitle unavailable")).setMessage(text)
                    .setPositiveButton(el("Try again")) { _, _ -> load(track, select, fresh) }
                    .setNeutralButton(el("Choose another")) { _, _ ->
                        if (track.ai && result?.translations?.isNotEmpty() == true) showTranslations(result!!, select)
                        else show(select = select)
                    }.setNegativeButton(el("Close"), null).show()
            }
        }
        loading.setOnCancelListener { job.cancel() }
        loading.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { job.cancel(); loading.dismiss() }
    }

    private val retiredFiles = mutableListOf<File>()

    private suspend fun downloadTrack(track: Subtitles.OnlineTrack, verifiedOnly: Boolean = false, fresh: Boolean = false): File = withContext(Dispatchers.IO) {
        cacheParent.listFiles()?.filter { it != cache && it.lastModified() < System.currentTimeMillis() - 86_400_000 }
            ?.forEach { it.deleteRecursively() }
        val file = Core.subs.saveOnlineTrack(track, cache, verifiedOnly, fresh)
        if (!isActive) {
            file.delete()
            cache.delete()
        }
        if (isActive && downloaded != null) {
            try {
                require(downloaded.length() == videoLength && downloaded.lastModified() == videoModified) { "This download changed. Open it again." }
                Core.subs.saveTrackForDownload(downloaded, track, file)
            } finally { file.delete() }
        } else file
    }

    private fun busy(message: String): AlertDialog = AlertDialog.Builder(activity).setTitle(el("Online subtitles"))
        .setMessage(message).setNegativeButton(el("Cancel"), null).show().also { dialog = it }

    fun close() {
        scope.cancel()
        dialog?.dismiss()
        if (downloaded == null) (files.values + retiredFiles).forEach { it.delete() }
        cache.delete()
    }
}
