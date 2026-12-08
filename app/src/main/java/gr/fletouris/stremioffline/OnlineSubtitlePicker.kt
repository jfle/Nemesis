package gr.fletouris.stremioffline

import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File

internal suspend fun awaitSubtitleDuration(duration: () -> Long, timeoutMs: Long = 5_000): Long =
    withTimeoutOrNull(timeoutMs) {
        var length = duration()
        while (length <= 0) {
            delay(100)
            length = duration()
        }
        length
    } ?: 0L

/** A playback-scoped picker. Subtitle files stay private and are removed when playback closes. */
internal class OnlineSubtitlePicker(
    private val activity: AppCompatActivity,
    private val stream: JSONObject,
    private val downloaded: File? = null,
) {
    constructor(activity: AppCompatActivity, id: String, local: Library.Local) : this(
        activity,
        JSONObject().put("type", if (U.parseId(id).isEpisode) "series" else "movie")
            .put("mediaId", id).put("filename", Core.library.sourceFilename(id) ?: local.video.name),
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
    private var lastTranslation: Subtitles.OnlineTrack? = null
    // Built-in players supply their live position. External players receive a complete file.
    var playbackPosition: (() -> Long)? = null

    fun cancelAutomatic() { automatic?.cancel(); automatic = null }

    /** Find a playable match in the user's language order. Manual choices always take precedence. */
    fun selectPreferred(duration: () -> Long, embeddedLanguage: String? = null, select: (File, Subtitles.OnlineTrack) -> Unit) {
        cancelAutomatic()
        val translate = Core.ai.autoFallback()
        val target = Core.ai.targetLang()
        // Your subtitle language, then (as a last resort, untranslated) your translation source languages.
        val preferred = listOf(target) + if (Core.cfg.showSourceFallback) Core.cfg.subtitleSources.filter { it != target } else emptyList()
        val languages = preferred.takeWhile { it != embeddedLanguage }
        android.util.Log.i("NemesisSubtitles", "Automatic subtitle preferences: ${languages.joinToString()}, embedded=${embeddedLanguage ?: "none"}")
        if (languages.isEmpty()) return
        automatic = scope.launch {
            val found = runCatching { withContext(Dispatchers.IO) { Core.subs.onlineTracks(stream, downloaded) } }.getOrNull()
                ?: return@launch
            if (!isActive) return@launch
            result = found
            val attempts = Subtitles.automaticAttempts(found, languages, translate)
            val titleId = U.parseId(stream.optString("mediaId")).clean
            android.util.Log.i("NemesisSubtitles", "Automatic subtitle search for $titleId: ${found.tracks.size} tracks, ${attempts.size} attempts, lookupFailed=${found.failed}")
            var waitedForDuration = false
            var announcedTranslation = false
            for ((track, verifiedOnly) in attempts) {
                if (!isActive) return@launch
                var durationMs = duration()
                if (!verifiedOnly && !track.match.verified && durationMs <= 0) {
                    if (!waitedForDuration) {
                        waitedForDuration = true
                        durationMs = awaitSubtitleDuration(duration)
                    }
                    if (durationMs <= 0) continue
                }
                android.util.Log.i("NemesisSubtitles", "Automatic subtitle attempt (language=${track.lang}, rank=${track.rank}, durationMs=$durationMs)")
                if (track.ai && !announcedTranslation) {
                    announcedTranslation = true
                    android.widget.Toast.makeText(activity,
                        tr("Translating subtitles…", "Μετάφραση υποτίτλων…"), android.widget.Toast.LENGTH_SHORT).show()
                }
                val loaded = runCatching {
                    if (track.ai && playbackPosition != null) {
                        translateDuringPlayback(track, durationMs = durationMs, select = select)
                    } else {
                        val file = downloadTrack(track, verifiedOnly = verifiedOnly, durationMs = durationMs)
                        if (!isActive) return@launch
                        remember(track, file)
                        select(file, track)
                    }
                }
                    .onFailure { error ->
                        if (error is CancellationException) throw error
                        android.util.Log.i("NemesisSubtitles", "Automatic subtitle attempt failed (language=${track.lang}, rank=${track.rank}, error=${error.javaClass.simpleName})")
                    }
                if (loaded.isFailure) continue
                android.util.Log.i("NemesisSubtitles", "Automatic subtitle selected (language=${track.lang}, translated=${track.ai})")
                return@launch
            }
        }
    }

    /** The receiver app may read a shared subtitle after the Nemesis Player picker closes. */
    fun keepForExternalPlayback(file: File) {
        files.entries.removeAll { it.value == file }
    }

    fun show(refresh: Boolean = false, select: (File, Subtitles.OnlineTrack) -> Unit) {
        if (!refresh) result?.takeIf { it.tracks.isNotEmpty() || it.translations.isNotEmpty() }?.let { showChoices(it, select); return }
        val loading = busy("Looking for subtitles…")
        val job = scope.launch {
            val found = runCatching { withContext(Dispatchers.IO) { Core.subs.onlineTracks(stream, downloaded, refresh) } }.getOrNull()
            if (!isActive || dialog !== loading) return@launch
            loading.dismiss()
            if (found == null || (found.tracks.isEmpty() && found.translations.isEmpty())) {
                val body = if (found == null || found.failed)
                    tr("The subtitle search failed. Try again.", "Η αναζήτηση υποτίτλων απέτυχε. Δοκιμάστε ξανά.")
                else tr("The subtitle sources returned no tracks for this video. Check the tracks inside the video in the Subtitles menu.",
                    "Οι πηγές υποτίτλων δεν επέστρεψαν υπότιτλους. Ελέγξτε τους ενσωματωμένους υπότιτλους στο μενού.")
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
        val savedSource = downloaded?.let(Core.subs::lastTranslationSource)
        dialog = AlertDialog.Builder(activity).setTitle(tr("Translate to $target", "Μετάφραση σε $target"))
            .setItems(tracks.map {
                val origin = when {
                    it.embeddedTrack != null -> el("Subtitles inside the video")
                    it.localSource != null -> el("Saved subtitle")
                    else -> "OpenSubtitles"
                }
                (if (lastTranslation == it || (lastTranslation == null && savedSource != null && savedSource == it.sourceLabel()))
                    "${el("Last translated source")} · " else "") +
                    label(requireNotNull(it.reference), origin)
            }.toTypedArray()) {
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
                if (choice == 0) { cancelAutomatic(); lastTranslation = track; select(existing, track) }
                else load(track, select, fresh = true)
            }.setNegativeButton(el("Close"), null).show()
    }

    private fun load(track: Subtitles.OnlineTrack, select: (File, Subtitles.OnlineTrack) -> Unit, fresh: Boolean = false) {
        cancelAutomatic()
        if (!fresh) files[track]?.takeIf { it.exists() }?.let {
            if (track.ai) lastTranslation = track
            select(it, track)
            return
        }
        val lang = subtitleLanguage(track.lang)
        val loading = busy(if (track.ai) tr("Translating to $lang…", "Μετάφραση σε $lang…") else "Loading $lang subtitles…")
        val job = scope.launch {
            val loaded = runCatching {
                if (track.ai && playbackPosition != null) {
                    translateDuringPlayback(track, fresh) { file, version ->
                        if (!version.translationUpdate) loading.dismiss()
                        select(file, version)
                    }
                } else {
                    val file = downloadTrack(track, fresh = fresh)
                    if (!isActive || dialog !== loading) return@launch
                    loading.dismiss()
                    remember(track, file)
                    select(file, track)
                }
            }
            loaded.onFailure { error ->
                if (!isActive || dialog !== loading) return@launch
                loading.dismiss()
                val text = error.cause?.message ?: (error as? IllegalArgumentException)?.message ?: "Couldn’t load that subtitle. Try another track."
                dialog = AlertDialog.Builder(activity).setTitle(el("Subtitle unavailable")).setMessage(text)
                    .setPositiveButton(el("Try again")) { _, _ -> load(track, select, fresh) }
                    .setNeutralButton(el("Choose another")) { _, _ ->
                        if (track.ai && result?.translations?.isNotEmpty() == true) showTranslations(result!!, select)
                        else show(select = select)
                    }.setNegativeButton(el("Close"), null).show()
            }
        }
        automatic = job
        loading.setOnCancelListener { job.cancel() }
        loading.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { job.cancel(); loading.dismiss() }
    }

    private val retiredFiles = mutableListOf<File>()

    private fun translationWindows(source: List<Cue>, position: Long): Sequence<IntRange> = sequence {
        val first = source.indexOfFirst { it.end > position - 8_000 }.coerceAtLeast(0)
        // Cover the viewer's position and subsequent scenes first, then fill earlier scenes.
        for ((start, limit) in listOf(first to source.size, 0 to first)) {
            var from = start
            while (from < limit) {
                val anchor = if (from == first) maxOf(position, source[from].start) else source[from].start
                val cutoff = anchor + 180_000
                var until = from + 1
                while (until < limit && source[until].start < cutoff) until++
                yield(from until until)
                from = until
            }
        }
    }

    private fun remember(track: Subtitles.OnlineTrack, file: File) {
        files.put(track, file)?.takeIf { it != file && it.parentFile == cache }?.let(retiredFiles::add)
        if (track.ai) lastTranslation = track
    }

    private suspend fun translateDuringPlayback(
        track: Subtitles.OnlineTrack, fresh: Boolean = false, durationMs: Long = 0,
        select: (File, Subtitles.OnlineTrack) -> Unit,
    ) {
        val source = runInterruptible(Dispatchers.IO) { Core.subs.onlineTranslationSource(track, durationMs) }
        val cached = if (fresh) null else withContext(Dispatchers.IO) { Core.ai.cachedOnline(source, track.lang) }
        if (cached != null) {
            val file = saveTranslationVersion(track, cached, finished = true)
            remember(track, file)
            select(file, track)
            return
        }
        // Show the source subtitle while the first part is translated, so there is never a gap.
        val reference = track.reference
        if (Core.cfg.showSourceFallback && reference != null && !track.translationUpdate) runCatching {
            val original = withContext(Dispatchers.IO) { Core.subs.writeOnlineTrack(source, reference.lang, cache) }
            select(original, Subtitles.OnlineTrack(reference, reference.source, 3))
        }
        val position = playbackPosition?.invoke()?.coerceIn(0L, source.maxOf { it.end }) ?: 0L
        val passes = translationWindows(source, position).toList()
        val translated = arrayOfNulls<Cue>(source.size)
        val previews = ArrayDeque<File>()
        for ((pass, indices) in passes.withIndex()) {
            try {
                val cues = runInterruptible(Dispatchers.IO) {
                    Core.ai.translateOnline(indices.map(source::get), track.lang, fresh)
                }
                indices.zip(cues).forEach { (index, cue) -> translated[index] = cue }
                val finished = pass == passes.lastIndex
                val visible = translated.filterNotNull()
                val file = saveTranslationVersion(track, visible, finished)
                if (finished) {
                    remember(track, file)
                    withContext(Dispatchers.IO) { Core.ai.cacheOnline(source, track.lang, visible) }
                } else previews.addLast(file)
                lastTranslation = track
                select(file, track.copy(translationUpdate = pass > 0))
                // Keep the previous preview available while each player opens the new version.
                while (previews.size > 2) previews.removeFirst().delete()
                android.util.Log.i("NemesisSubtitles", "Attached translated subtitles: ${visible.size}/${source.size} cues")
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                if (error is CancellationException || pass == 0) throw error
                android.util.Log.w("NemesisSubtitles", "Background subtitle translation stopped (${error.javaClass.simpleName})")
                android.widget.Toast.makeText(activity,
                    tr("Translation stopped. The translated part is still available.", "Η μετάφραση σταμάτησε. Το μεταφρασμένο μέρος παραμένει διαθέσιμο."),
                    android.widget.Toast.LENGTH_LONG).show()
                return
            }
        }
    }

    private suspend fun saveTranslationVersion(track: Subtitles.OnlineTrack, cues: List<Cue>, finished: Boolean): File =
        withContext(Dispatchers.IO) {
            val preview = Core.subs.writeOnlineTrack(cues, track.lang, cache)
            if (!finished || downloaded == null) return@withContext preview
            try {
                require(downloaded.length() == videoLength && downloaded.lastModified() == videoModified) {
                    "This download changed. Open it again."
                }
                Core.subs.saveTrackForDownload(downloaded, track, preview)
            } finally { preview.delete() }
        }

    private suspend fun downloadTrack(track: Subtitles.OnlineTrack, verifiedOnly: Boolean = false, fresh: Boolean = false,
                                      durationMs: Long = 0): File = withContext(Dispatchers.IO) {
        cacheParent.listFiles()?.filter { it != cache && it.lastModified() < System.currentTimeMillis() - 86_400_000 }
            ?.forEach { it.deleteRecursively() }
        val file = Core.subs.saveOnlineTrack(track, cache, verifiedOnly, fresh, durationMs)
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
