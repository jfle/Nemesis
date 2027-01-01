package gr.fletouris.nemesis

import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import kotlin.coroutines.resume

// The provider status is a synchronous HTTP request. Playback callbacks run on Main.
internal suspend fun playbackTranslationEnabled(check: () -> Boolean): Boolean =
    withContext(Dispatchers.IO) { check() }

/** The video's own subtitles are translated once every online subtitle and online translation into [target] is used up. */
internal fun builtInTranslationDue(translate: Boolean, track: Subtitles.OnlineTrack, target: String) =
    translate && track.lang != target

/**
 * Up to 1080p the video is small enough to read its subtitles from the network a second time, so translating the
 * built-in subtitles (always in time with the picture) comes before translating subtitles found online. Above that,
 * or when the size is unknown, online subtitles are translated first. The real picture size wins over the label.
 */
internal fun builtInTranslationFirst(width: Int, height: Int, label: String): Boolean {
    if (width > 0 && height > 0) return width <= 1920 && height <= 1088
    val tokens = U.qualityTokens(label)
    return "2160p" !in tokens && "1440p" !in tokens && listOf("1080p", "720p", "480p").any { it in tokens }
}

internal fun embeddedSources(languages: List<String>, target: String, preferred: List<String>): List<String> =
    languages.map(AudioLanguages::code).distinct().filter { it != target }
        .sortedBy { lang ->
            if (lang == "und") Int.MAX_VALUE else preferred.indexOf(lang).takeIf { it >= 0 } ?: preferred.size
        }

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
    /** Width and height of the playing picture, zero while unknown. */
    var videoSize: (() -> Pair<Int, Int>)? = null

    fun cancelAutomatic() { automatic?.cancel(); automatic = null }

    /** What the automatic search is doing, for the player's preparation checklist (6.11). */
    sealed class Progress {
        object Searching : Progress()
        /** A translation into the target language started; [from] names its source. */
        class Translating(val from: String) : Progress()
        /** A subtitle file was attached (a translation: its first part). */
        class Ready(val track: Subtitles.OnlineTrack) : Progress()
        /** Nothing suitable was found or every attempt failed. */
        object NotFound : Progress()
    }
    /** Told about each step of [selectPreferred] on the main thread. */
    var onProgress: ((Progress) -> Unit)? = null
    private fun progress(p: Progress) { onProgress?.invoke(p) }

    private companion object {
        /** How long the automatic order waits for the first translated part of the built-in subtitles. */
        const val BUILT_IN_START_MS = 30_000L
        /** Tries for the first part of an online translation before the automatic order moves to the next source. */
        const val ONLINE_START_TRIES = 3
    }

    /**
     * Find a playable match in the user's language order. Manual choices always take precedence.
     *
     * The player has already used a built-in track in the target language if there is one. Then: target-language
     * subtitles found online, then translations: up to 1080p the video's own subtitles first and online ones after,
     * above 1080p the other way round. Untranslated source languages are the last resort.
     */
    fun selectPreferred(duration: () -> Long, embeddedLanguage: String? = null, builtInLanguages: List<String> = emptyList(),
                        select: (File, Subtitles.OnlineTrack) -> Unit) {
        cancelAutomatic()
        val target = Core.ai.targetLang()
        // Your subtitle language, then (as a last resort, untranslated) your translation source languages.
        val preferred = listOf(target) + if (Core.cfg.showSourceFallback) Core.cfg.subtitleSources.filter { it != target } else emptyList()
        val languages = preferred.takeWhile { it != embeddedLanguage }
        android.util.Log.i("NemesisSubtitles", "Automatic subtitle preferences: ${languages.joinToString()}, embedded=${embeddedLanguage ?: "none"}")
        if (languages.isEmpty()) return
        progress(Progress.Searching)
        automatic = scope.launch {
            val translate = playbackTranslationEnabled { Core.ai.autoFallback() }
            val found = runCatching { withContext(Dispatchers.IO) { Core.subs.onlineTracks(stream, downloaded) } }.getOrNull()
            if (found == null) {
                if (translate && tryBuiltInTranslation(builtInLanguages, target, select)) return@launch
                progress(Progress.NotFound); return@launch
            }
            if (!isActive) return@launch
            result = found
            // Preferred source languages only set the order: when none of them has a subtitle, any other language
            // found is shown untranslated as the last resort (not when the video carries subtitles of its own).
            val others = if (Core.cfg.showSourceFallback && embeddedLanguage == null && languages.size == preferred.size)
                found.tracks.filter { !it.ai && it.lang !in preferred && it.lang != "und" }.map { it.lang }.distinct() else emptyList()
            val attempts = Subtitles.automaticAttempts(found, languages + others, translate)
            val titleId = U.parseId(stream.optString("mediaId")).clean
            android.util.Log.i("NemesisSubtitles", "Automatic subtitle search for $titleId: ${found.tracks.size} tracks, ${attempts.size} attempts, lookupFailed=${found.failed}")
            var waitedForDuration = false
            var announcedTranslation = false
            var triedBuiltIn = false
            for ((track, verifiedOnly) in attempts) {
                if (!isActive) return@launch
                // Up to 1080p before translating online subtitles, and always before settling for another language untranslated.
                if (!triedBuiltIn && (builtInTranslationDue(translate, track, target) || translate && track.ai && preferBuiltIn())) {
                    triedBuiltIn = true
                    if (tryBuiltInTranslation(builtInLanguages, target, select)) return@launch
                }
                var durationMs = duration()
                if (!verifiedOnly && !track.match.verified && durationMs <= 0) {
                    if (!waitedForDuration) {
                        waitedForDuration = true
                        durationMs = awaitSubtitleDuration(duration)
                    }
                    if (durationMs <= 0 && (track.ai || track.lang != target)) continue
                }
                android.util.Log.i("NemesisSubtitles", "Automatic subtitle attempt (language=${track.lang}, rank=${track.rank}, durationMs=$durationMs)")
                if (track.ai && !announcedTranslation) {
                    announcedTranslation = true
                    if (onProgress == null) android.widget.Toast.makeText(activity,
                        tr("Translating subtitles…", "Μετάφραση υποτίτλων…"), android.widget.Toast.LENGTH_SHORT).show()
                }
                if (track.ai) progress(Progress.Translating(track.reference?.let { sourceDescription(it.lang, it.source) } ?: ""))
                val loaded = runCatching {
                    if (track.ai && playbackPosition != null) {
                        translateDuringPlayback(track, durationMs = durationMs, startTries = ONLINE_START_TRIES, select = reporting(select))
                    } else {
                        val file = downloadTrack(track, verifiedOnly = verifiedOnly, durationMs = durationMs)
                        if (!isActive) return@launch
                        remember(track, file)
                        select(file, track)
                        progress(Progress.Ready(track))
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
            // Last resort: nothing in your language and no subtitle file to translate, but the video has subtitles
            // in another language built in (any language). Translating them means reading the video a second
            // time, so it only happens after you agree.
            val builtIn = embeddedLanguage
            if (translate && !triedBuiltIn && tryBuiltInTranslation(builtInLanguages, target, select)) return@launch
            if (translate && downloaded == null && builtIn != null && builtIn != target && builtIn != "und" &&
                stream.optString("url").startsWith("http") && playbackPosition != null && !triedBuiltIn) {
                progress(Progress.NotFound)
                offerBuiltInTranslation(builtIn, target, select)
                return@launch
            }
            progress(Progress.NotFound)
        }
    }

    private fun preferBuiltIn(): Boolean {
        val (width, height) = videoSize?.invoke() ?: (0 to 0)
        return builtInTranslationFirst(width, height, "${stream.optString("label")} ${stream.optString("filename")}")
    }

    private fun sourceDescription(language: String, source: String): String =
        listOf(subtitleLanguage(language), source).filter { it.isNotBlank() }.joinToString(" · ")

    /** Passes each attached file on, and reports the first real (not a preview of the source) as ready. */
    private fun reporting(select: (File, Subtitles.OnlineTrack) -> Unit): (File, Subtitles.OnlineTrack) -> Unit {
        var reported = false
        return { file, track ->
            select(file, track)
            if (!reported && track.ai) { reported = true; progress(Progress.Ready(track)) }
        }
    }

    // Share the startup budget across languages. A missing or unreadable preferred track
    // must not prevent a different embedded text track from supplying the translation.
    private suspend fun tryBuiltInTranslation(languages: List<String>, target: String, select: (File, Subtitles.OnlineTrack) -> Unit): Boolean {
        if (!canTranslateBuiltIn()) return false
        val sources = embeddedSources(languages, target, Core.cfg.subtitleSources)
        val deadline = android.os.SystemClock.elapsedRealtime() + BUILT_IN_START_MS
        for ((index, language) in sources.withIndex()) {
            val remaining = deadline - android.os.SystemClock.elapsedRealtime()
            if (remaining <= 0) break
            val budget = if (index == sources.lastIndex) remaining else maxOf(remaining / 2, 1L)
            if (startEmbedded(language, target, select, budget)) return true
        }
        return false
    }

    private suspend fun startEmbedded(language: String, target: String, select: (File, Subtitles.OnlineTrack) -> Unit,
                                      budget: Long): Boolean {
        progress(Progress.Translating(sourceDescription(language, tr("built into the video", "ενσωματωμένοι"))))
        android.util.Log.i("NemesisSubtitles", "Automatic built-in subtitle translation (language=$language)")
        val started = CompletableDeferred<Boolean>()
        val job = scope.launch {
            val ok = runCatching { translateBuiltIn(language, target, reporting(select), quiet = true, started = started) }
            if (!started.isCompleted) started.complete(false)
            ok.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        }
        val ok = try { withTimeoutOrNull(budget) { started.await() } ?: false }
            catch (e: CancellationException) { job.cancel(); throw e }
        if (!ok) android.util.Log.i("NemesisSubtitles", "Built-in subtitle translation did not start; trying the next source")
        if (ok) automatic = job else job.cancel()
        return ok
    }

    private suspend fun offerBuiltInTranslation(language: String, target: String, select: (File, Subtitles.OnlineTrack) -> Unit) {
        val from = AiKinds.languages[language] ?: language
        val into = AiKinds.languages[target] ?: target
        val agreed = suspendCancellableCoroutine { cont ->
            val prompt = GlassAlertDialog.Builder(activity)
                .setTitle(tr("Translate the built-in subtitles?", "Μετάφραση των ενσωματωμένων υποτίτλων;"))
                .setMessage(tr(
                    "No $into subtitles were found. AtlasMedia can translate the $from subtitles built into this video while you watch.\n\n" +
                        "To do this it reads the video a second time over the network. This uses extra Wi-Fi and can cause buffering on a slow connection.",
                    "Δεν βρέθηκαν υπότιτλοι στη γλώσσα σας. Το AtlasMedia μπορεί να μεταφράζει τους ενσωματωμένους υπότιτλους ($from) όσο βλέπετε.\n\n" +
                        "Για αυτό διαβάζει το βίντεο δεύτερη φορά από το δίκτυο. Χρησιμοποιεί επιπλέον Wi-Fi και μπορεί να προκαλέσει διακοπές σε αργή σύνδεση."))
                .setPositiveButton(tr("Translate", "Μετάφραση")) { _, _ -> if (cont.isActive) cont.resume(true) }
                .setNegativeButton(tr("Not now", "Όχι τώρα")) { _, _ -> if (cont.isActive) cont.resume(false) }
                .setOnCancelListener { if (cont.isActive) cont.resume(false) }
                .show()
            // One press of OK agrees; Back or "Not now" declines.
            prompt.getButton(AlertDialog.BUTTON_POSITIVE)?.requestFocus()
            dialog = prompt
            cont.invokeOnCancellation { prompt.dismiss() }
        }
        android.util.Log.i("NemesisSubtitles", "Built-in subtitle translation ${if (agreed) "accepted" else "declined"} (language=$language)")
        if (agreed) translateBuiltIn(language, target, select)
    }

    private fun streamBytes(): HttpBytes {
        val headers = stream.optJSONObject("headers")?.let { h -> h.keys().asSequence().associateWith { h.optString(it) } }.orEmpty()
        return HttpBytes(stream.optString("url"), headers)
    }

    /** True while streaming in a built-in player with an AI provider set up: built-in subtitles can be translated. */
    private fun canTranslateBuiltIn() = downloaded == null && playbackPosition != null && stream.optString("url").startsWith("http") &&
        Core.ai.canTranslate()

    private fun trackLabel(t: MkvTextTrack): String {
        val code = U.normLang(t.lang.substringBefore('-'))
        return listOfNotNull(subtitleLanguage(code), t.name?.takeIf { it.isNotBlank() }, if (t.forced) el("Forced") else null,
            "${el("Track")} ${t.number}").joinToString(" · ")
    }

    /**
     * You chose to translate the subtitles inside the video yourself: lists the video's text subtitle tracks (any
     * language, forced ones too), and translates the one you pick while you watch. No confirmation: you asked for it.
     */
    private fun chooseBuiltIn(select: (File, Subtitles.OnlineTrack) -> Unit) {
        cancelAutomatic()
        val loading = busy(tr("Reading the subtitles inside the video…", "Ανάγνωση των ενσωματωμένων υποτίτλων…"))
        val job = scope.launch {
            val tracks = withContext(Dispatchers.IO) { runCatching { streamBytes().use { Mkv.Stream.textTracks(it) } }.getOrDefault(emptyList()) }
            if (!isActive || dialog !== loading) return@launch
            loading.dismiss()
            if (tracks.isEmpty()) {
                dialog = GlassAlertDialog.Builder(activity).setTitle(el("Subtitles inside the video"))
                    .setMessage(tr("This video has no built-in text subtitles that can be translated (only text subtitles in MKV videos can).",
                        "Αυτό το βίντεο δεν έχει ενσωματωμένους υπότιτλους κειμένου που μπορούν να μεταφραστούν (μόνο υπότιτλοι κειμένου σε βίντεο MKV)."))
                    .setNegativeButton(el("Close"), null).show()
                return@launch
            }
            val target = Core.ai.targetLang()
            val ordered = tracks.sortedWith(compareBy<MkvTextTrack> { it.forced }.thenBy {
                Core.cfg.subtitleSources.indexOf(U.normLang(it.lang.substringBefore('-'))).takeIf { i -> i >= 0 } ?: Int.MAX_VALUE
            })
            dialog = GlassAlertDialog.Builder(activity).setTitle(tr("Translate to ${subtitleLanguage(target)} from", "Μετάφραση σε ${subtitleLanguage(target)} από"))
                .setItems(ordered.map(::trackLabel).toTypedArray()) { _, index ->
                    val chosen = ordered[index]
                    val language = AudioLanguages.code(chosen.lang)
                    android.util.Log.i("NemesisSubtitles", "Built-in subtitle translation chosen manually (language=$language, track=${chosen.number})")
                    android.widget.Toast.makeText(activity, tr("Translating subtitles…", "Μετάφραση υποτίτλων…"), android.widget.Toast.LENGTH_SHORT).show()
                    automatic = scope.launch {
                        translateBuiltIn(language, target, select) { bytes -> Mkv.Stream.open(bytes) { list -> list.firstOrNull { it.number == chosen.number } } }
                    }
                }
                .setNegativeButton(el("Close"), null).show()
        }
        automatic = job
        loading.setOnCancelListener { job.cancel() }
        loading.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { job.cancel(); loading.dismiss() }
    }

    private suspend fun translateBuiltIn(
        language: String, target: String, select: (File, Subtitles.OnlineTrack) -> Unit,
        quiet: Boolean = false, started: CompletableDeferred<Boolean>? = null,
        opener: (Bytes) -> Mkv.Stream? = { Mkv.Stream.open(it, language) },
    ) {
        val opened = withContext(Dispatchers.IO) { runCatching { opener(streamBytes()) }.getOrNull() }
        if (opened == null) {
            started?.complete(false)
            if (!quiet) android.widget.Toast.makeText(activity, tr("These built-in subtitles can't be translated (only text subtitles in MKV videos can).",
                "Αυτοί οι ενσωματωμένοι υπότιτλοι δεν μπορούν να μεταφραστούν (μόνο υπότιτλοι κειμένου σε βίντεο MKV)."), android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val reader = opened
        val position = { playbackPosition?.invoke() ?: 0L }
        val reference = Subtitles.Match("builtin:${reader.track.number}", language, reader.track.name ?: "Built-in", null, false, 0, "Built-in subtitles")
        val track = Subtitles.OnlineTrack(reference.copy(lang = target), "AI translation", 4, reference, ai = true)
        val done = mutableListOf<Cue>()
        val previews = ArrayDeque<File>()
        var published = false
        try {
            reader.embeddedBatches(position()).collect { lines ->
                val batch = lines.mapIndexed { i, c ->
                    if (c.end > c.start) c else c.copy(end = minOf(lines.getOrNull(i + 1)?.start ?: (c.start + 3_000),
                        c.start + 5_000).coerceAtLeast(c.start + 700))
                }
                var translateBackoff = 2_000L
                while (true) {
                    val translated = try {
                        runInterruptible(Dispatchers.IO) { Core.ai.translateOnline(batch, target) }
                    } catch (error: Exception) {
                        currentCoroutineContext().ensureActive()
                        if (error is CancellationException) throw error
                        val permanent = error is ApiError && error.status in 400..499 && error.status !in setOf(408, 429)
                        if (permanent) throw error
                        android.util.Log.w("NemesisSubtitles", "Built-in subtitle translation batch failed, retrying (${error.javaClass.simpleName}: ${error.message})")
                        delay(translateBackoff)
                        translateBackoff = (translateBackoff * 2).coerceAtMost(30_000L)
                        continue
                    }
                    done += translated
                    val file = withContext(Dispatchers.IO) { Core.subs.writeOnlineTrack(done.sortedBy { it.start }, target, cache) }
                    select(file, track.copy(translationUpdate = published))
                    published = true
                    started?.complete(true)
                    lastTranslation = track
                    previews.addLast(file)
                    while (previews.size > 3) previews.removeFirst().delete()
                    android.util.Log.i("NemesisSubtitles", "Built-in translation: ${done.size} cues, read ${reader.transferred / 1_048_576} MB")
                    break
                }
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            android.util.Log.w("NemesisSubtitles", "Built-in subtitle translation stopped (${error.javaClass.simpleName}: ${error.message})")
            if (started?.isCompleted == false) { started.complete(false); return }
            android.widget.Toast.makeText(activity,
                if (published) tr("Translation stopped. The translated part is still available.", "Η μετάφραση σταμάτησε. Το μεταφρασμένο μέρος παραμένει διαθέσιμο.")
                else tr("The built-in subtitles couldn't be translated.", "Οι ενσωματωμένοι υπότιτλοι δεν μεταφράστηκαν."),
                android.widget.Toast.LENGTH_LONG).show()
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { runCatching { reader.close() } }
        }
    }

    /** The receiver app may read a shared subtitle after the AtlasMedia Player picker closes. */
    fun keepForExternalPlayback(file: File) {
        files.entries.removeAll { it.value == file }
    }

    fun show(refresh: Boolean = false, select: (File, Subtitles.OnlineTrack) -> Unit) {
        if (!refresh) result?.takeIf { it.tracks.isNotEmpty() || it.manualTranslations.isNotEmpty() || canTranslateBuiltIn() }?.let { showChoices(it, select); return }
        val loading = busy("Looking for subtitles…")
        val job = scope.launch {
            val found = runCatching { withContext(Dispatchers.IO) { Core.subs.onlineTracks(stream, downloaded, refresh) } }.getOrNull()
            if (!isActive || dialog !== loading) return@launch
            loading.dismiss()
            if (found != null && found.tracks.isEmpty() && found.manualTranslations.isEmpty() && canTranslateBuiltIn()) {
                result = found
                showChoices(found, select)
            } else if (found == null || (found.tracks.isEmpty() && found.manualTranslations.isEmpty())) {
                val body = if (found == null || found.failed)
                    tr("The subtitle search failed. Try again.", "Η αναζήτηση υποτίτλων απέτυχε. Δοκιμάστε ξανά.")
                else tr("The subtitle sources returned no tracks for this video. Check the tracks inside the video in the Subtitles menu.",
                    "Οι πηγές υποτίτλων δεν επέστρεψαν υπότιτλους. Ελέγξτε τους ενσωματωμένους υπότιτλους στο μενού.")
                dialog = GlassAlertDialog.Builder(activity).setTitle(el("No subtitles found")).setMessage(body)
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
        val builtin = canTranslateBuiltIn()
        if (result.manualTranslations.isNotEmpty()) actions += el("Translate a source subtitle") to { showTranslations(result, select) }
        if (builtin) actions += tr("Translate the subtitles inside the video", "Μετάφραση των ενσωματωμένων υποτίτλων") to { chooseBuiltIn(select) }
        original.forEach { track -> actions += label(track.match, track.source) to { load(track, select) } }
        // Say plainly that nothing came from the online sources, so the shorter list is not read as a broken search.
        val notice = if (original.isEmpty() && result.manualTranslations.isEmpty()) when {
            result.failed -> tr("The online subtitle search failed. Press Refresh to try again.",
                "Η διαδικτυακή αναζήτηση υποτίτλων απέτυχε. Πατήστε Ανανέωση για νέα προσπάθεια.")
            builtin -> tr("No online subtitles were found for this title. You can translate the subtitles built into the video below.",
                "Δεν βρέθηκαν διαδικτυακοί υπότιτλοι για αυτόν τον τίτλο. Μπορείτε να μεταφράσετε τους ενσωματωμένους υποτίτλους παρακάτω.")
            else -> tr("No online subtitles were found for this title. Check the Subtitles menu for the video's built-in subtitles.",
                "Δεν βρέθηκαν διαδικτυακοί υπότιτλοι για αυτόν τον τίτλο. Ελέγξτε το μενού Υπότιτλοι για τους ενσωματωμένους υπότιτλους του βίντεο.")
        } else null
        dialog = GlassAlertDialog.Builder(activity).setTitle(el("Find subtitles"))
            .apply { if (notice != null) setMessage(notice) }
            .setItems(actions.map { it.first }.toTypedArray()) { _, index -> actions[index].second() }
            .setNeutralButton(el("Refresh")) { _, _ -> show(refresh = true, select = select) }
            .setNegativeButton(el("Close"), null).show()
    }

    private fun showTranslations(result: Subtitles.OnlineResult, select: (File, Subtitles.OnlineTrack) -> Unit) {
        val tracks = result.manualTranslations
        val target = subtitleLanguage(tracks.first().lang)
        val savedSource = downloaded?.let(Core.subs::lastTranslationSource)
        dialog = GlassAlertDialog.Builder(activity).setTitle(tr("Translate to $target", "Μετάφραση σε $target"))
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
        dialog = GlassAlertDialog.Builder(activity).setTitle(el("AI translation"))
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
                dialog = GlassAlertDialog.Builder(activity).setTitle(el("Subtitle unavailable")).setMessage(text)
                    .setPositiveButton(el("Try again")) { _, _ -> load(track, select, fresh) }
                    .setNeutralButton(el("Choose another")) { _, _ ->
                        if (track.ai && result?.manualTranslations?.isNotEmpty() == true) showTranslations(result!!, select)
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
        track: Subtitles.OnlineTrack, fresh: Boolean = false, durationMs: Long = 0, startTries: Int = Int.MAX_VALUE,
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
                var backoff = 2_000L
                var tries = 0
                var translatedPass: List<Cue>? = null
                while (translatedPass == null) {
                    currentCoroutineContext().ensureActive()
                    try {
                        translatedPass = runInterruptible(Dispatchers.IO) {
                            Core.ai.translateOnline(indices.map(source::get), track.lang, fresh)
                        }
                    } catch (error: Exception) {
                        currentCoroutineContext().ensureActive()
                        if (error is CancellationException) throw error
                        val permanent = error is ApiError && error.status in 400..499 && error.status !in setOf(408, 429)
                        if (permanent || pass == 0 && ++tries >= startTries) throw error
                        android.util.Log.w("NemesisSubtitles", "Subtitle translation pass failed, retrying (${error.javaClass.simpleName}: ${error.message})")
                        delay(backoff)
                        backoff = (backoff * 2).coerceAtMost(30_000L)
                    }
                }
                val cues = translatedPass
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

    private fun busy(message: String): AlertDialog = GlassAlertDialog.Builder(activity).setTitle(el("Online subtitles"))
        .setMessage(message).setNegativeButton(el("Cancel"), null).show().also { dialog = it }

    fun close() {
        scope.cancel()
        dialog?.dismiss()
        if (downloaded == null) (files.values + retiredFiles).forEach { it.delete() }
        cache.delete()
    }
}
