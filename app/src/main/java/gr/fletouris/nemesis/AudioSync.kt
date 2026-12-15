package gr.fletouris.nemesis

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import java.io.File
import java.util.Locale
import kotlin.math.abs

/** Thrown by a listener when the sound can't be checked here; a non-null message is shown when the user asked. */
internal class SyncUnavailable(message: String?) : Exception(message)

/** Hears about [lengthMs] of speech from [fromMs] on (blocking, called off the UI thread). */
internal interface SpeechListener {
    /** Why this source can't be listened to right now (checked before anything is announced), or null. */
    fun refusal(auto: Boolean): SyncUnavailable? = null
    /** The release being played, for remembered timings ([SyncMemory]); null = don't remember. */
    fun source(): String? = null
    fun listen(fromMs: Long, lengthMs: Long, auto: Boolean): AudioSpeech.Win?
}

/**
 * Automatic subtitle timing for VLC and mpv (Media3 has its own audio tap). Speech is heard in [CHUNK_MS] stretches
 * and weighed against the add-on subtitle with [AudioSpeech.matchWindows]; [apply] receives the total subtitle delay
 * in ms (positive = show later).
 *
 * 5.3.1: what is heard belongs to the video, not to a subtitle, so it is kept for the whole playback: choosing
 * another subtitle is timed at once from it, an AI translation that fills in batch by batch no longer restarts the
 * check (each batch used to throw the running check away), and a new subtitle starts from no delay instead of
 * inheriting the previous one's.
 */
internal class StreamSubSync(
    private val activity: Activity,
    private val listener: SpeechListener,
    private val position: () -> Long,
    private val canAuto: () -> Boolean,
    private val engine: String = "player",
    private val apply: (Long) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var file: File? = null
    private var tries = 0
    private var busy = false
    private var revision = 0
    @Volatile private var closed = false
    private var gaveUp = false
    private var decided = false
    private val heard = ArrayList<AudioSpeech.Win>()
    private val automatic = Runnable { attempt(auto = true) }

    /**
     * An add-on subtitle was attached. [update]: the same subtitle grew (an AI translation filling in) — the timing
     * and any running check carry on and read the newest file when they decide.
     */
    fun watch(subtitle: File, update: Boolean = false, knownTiming: String? = null) {
        if (file == subtitle) return
        val had = file
        file = subtitle
        if (update && had != null) return
        revision++
        tries = 0; gaveUp = false; decided = false
        apply(0) // the previous subtitle's delay does not belong to this one
        handler.removeCallbacks(automatic)
        // 6.11: made for this release, fitted to such a subtitle, or translated from one: already in time
        if (knownTiming != null) {
            decided = true
            Core.diagnostics.sync(engine, "timing already known", mapOf("file" to subtitle.name, "reason" to knownTiming))
            return
        }
        // 5.3.2: start almost at once (was 20 s); the check reads the newest subtitle file when it decides
        handler.postDelayed(automatic, if (heardCount() >= 2) 1_000 else START_DELAY_MS)
        val selected = revision
        Thread {
            val cues = runCatching { SubText.parse(subtitle.readText()) }.getOrDefault(emptyList())
            val source = listener.source()
            val remembered = SyncMemory.get(source, cues)
            Core.diagnostics.sync(engine, "subtitle chosen", mapOf("file" to subtitle.name, "cues" to cues.size,
                "source" to source, "rememberedShiftMs" to remembered?.let { -it }))
            if (remembered != null) activity.runOnUiThread {
                if (closed || selected != revision || decided) return@runOnUiThread
                handler.removeCallbacks(automatic)
                decided = true
                val shift = -remembered
                apply(if (abs(shift) < 300) 0 else shift)
                if (abs(shift) >= 300) toast("Subtitles shifted " + String.format(Locale.ROOT, "%+.1f s", shift / 1000.0).replace("-", "\u2212"))
                Core.diagnostics.sync(engine, "applied remembered timing", mapOf("shiftMs" to shift, "source" to source))
            }
        }.apply { name = "subtitle-memory"; priority = Thread.MIN_PRIORITY }.start()
    }

    fun clear() {
        revision++
        file = null
        handler.removeCallbacks(automatic)
    }

    /** "Sync subtitles with the sound" from the player menu. */
    fun now() = attempt(auto = false)

    fun close() { closed = true; handler.removeCallbacks(automatic) }

    val isClosed get() = closed

    private fun heardCount() = synchronized(heard) { heard.size }

    private fun remember(win: AudioSpeech.Win) = synchronized(heard) {
        heard.removeAll { it.start < win.end && win.start < it.end }
        heard += win
        while (heard.size > MAX_HEARD) heard.removeAt(0)
    }

    /** Weighs the newest version of the subtitle against everything heard so far. */
    private fun weigh(subtitle: File?): AudioSpeech.Match? {
        val f = subtitle ?: return null
        val cues = runCatching { SubText.parse(f.readText()) }.getOrDefault(emptyList())
        val wins = synchronized(heard) { heard.toList() }
        weighedCues = cues
        return AudioSpeech.matchWindows(cues, wins)?.also { m ->
            Core.diagnostics.sync(engine, "weighed", mapOf("cues" to cues.size, "stretches" to wins.size,
                "spans" to wins.sumOf { it.spans.size }, "offsetMs" to m.offset, "r" to m.r, "margin" to m.margin,
                "agree" to m.agree, "accepted" to m.accepted))
        }
    }

    @Volatile private var weighedCues: List<Cue> = emptyList()

    private fun attempt(auto: Boolean) {
        if (closed || (auto && (gaveUp || decided))) return
        if (file == null) { if (!auto) toast("Choose a subtitle file first"); return }
        if (busy) {
            if (auto) handler.postDelayed(automatic, 15_000) else toast("Already listening…")
            return
        }
        if (auto && !canAuto()) { if (tries < 3) handler.postDelayed(automatic, 15_000); return }
        listener.refusal(auto)?.let { refused ->
            gaveUp = true
            refused.message?.let(::toast)
            Core.diagnostics.sync(engine, if (auto) "automatic check skipped" else "manual check refused",
                mapOf("reason" to (refused.message ?: "this stream can't be listened to")))
            return
        }
        busy = true
        if (auto) tries++ else toast("Listening to the dialogue, usually about 2 minutes. Keep watching")
        val from = position().coerceAtLeast(0)
        Core.diagnostics.sync(engine, if (auto) "automatic check started" else "manual check started",
            mapOf("fromS" to from / 1000, "try" to tries, "heardBefore" to heardCount()))
        Thread {
            var unavailable: SyncUnavailable? = null
            var match = weigh(file) // what was heard earlier may already settle it
            var chunks = 0
            var empty = 0
            val limit = if (auto) AUTO_CHUNKS else MAX_CHUNKS
            while (match?.accepted != true && chunks < limit && !closed) {
                // decoded separately and faster than real time, so the stretches can run ahead of playback
                val win = try { listener.listen(from + chunks * CHUNK_MS, CHUNK_MS, auto) }
                    catch (e: SyncUnavailable) { unavailable = e; null } catch (_: Exception) { null }
                if (unavailable != null) break
                chunks++
                Core.diagnostics.sync(engine, "listened", mapOf("fromS" to (from + (chunks - 1) * CHUNK_MS) / 1000,
                    "lengthS" to CHUNK_MS / 1000, "spans" to win?.spans?.size, "detector" to win?.let { if (it.neural) "Silero" else "energy" },
                    "noSpeech" to (win == null)))
                // three stretches in a row with too little speech to weigh: music, or an empty track
                if (win == null) { if (++empty >= 3) break } else { empty = 0; remember(win); match = weigh(file) }
            }
            val cuesUsed = weighedCues
            val source = listener.source()
            val decidedFor = revision
            val err = unavailable
            val m = match
            activity.runOnUiThread {
                busy = false
                if (closed || activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                // another subtitle was chosen meanwhile: it is weighed on its own (watch() scheduled that)
                if (decidedFor != revision) return@runOnUiThread
                when {
                    err != null -> {
                        gaveUp = true
                        Core.diagnostics.sync(engine, "cannot listen", mapOf("reason" to err.message))
                        if (!auto) err.message?.let(::toast)
                    }
                    m == null || !m.accepted -> {
                        val spans = synchronized(heard) { heard.sumOf { it.spans.size } }
                        Core.diagnostics.sync(engine, "no clear verdict yet", mapOf("try" to tries, "stretches" to heardCount(),
                            "spans" to spans, "cues" to cuesUsed.size, "retryInS" to if (auto && tries < 3) 60 else null,
                            "reason" to if (spans < AudioSpeech.MIN_POOLED_SPANS) "too little speech" else "no lag stands out"))
                        if (!auto) toast("Couldn't match the subtitle to the speech. Try again in a talkative scene.")
                        else if (tries < 3) handler.postDelayed(automatic, 60_000)
                    }
                    else -> {
                        decided = true
                        val shift = -m.offset
                        Thread { SyncMemory.put(source, cuesUsed, m.offset, m.r) }.start()
                        Core.diagnostics.sync(engine, "applied", mapOf("shiftMs" to shift, "r" to m.r, "agree" to m.agree,
                            "stretches" to m.windows, "source" to source))
                        if (abs(shift) < 300) { apply(0); if (!auto) toast("Subtitles are already in time") }
                        else {
                            apply(shift)
                            toast("Subtitles shifted " + String.format(Locale.ROOT, "%+.1f s", shift / 1000.0).replace("-", "−"))
                        }
                    }
                }
            }
        }.apply { name = "subtitle-sync"; priority = Thread.MIN_PRIORITY }.start()
    }

    private fun toast(text: String) = Toast.makeText(activity, el(text), Toast.LENGTH_LONG).show()

    companion object {
        const val MENU_LABEL = "Sync subtitles with video"
        /**
         * One listened stretch, and how many one check may listen to before it gives up for now. 6.11: 20 s stretches
         * pooled and weighed after each one (see [AudioSpeech.matchWindows]); the manual check still stops at 4
         * minutes, but usually decides in about 2.
         */
        const val CHUNK_MS = 20_000L
        const val MAX_CHUNKS = 12
        /** The automatic check keeps listening up to 8 minutes in one go. */
        const val AUTO_CHUNKS = 24
        const val START_DELAY_MS = 3_000L
        const val MAX_HEARD = 24

        /**
         * VLC and mpv: decode the same file or stream separately (neither hands over its decoded sound; the FFmpeg in
         * libmpv has no audio-analysis filters). A stream is only fetched a second time when its bitrate is
         * moderate, so playback isn't starved. Streams with unknown bitrate or non-file manifests need a manual check.
         * Some TV boxes' Dolby decoders cannot supply decoded audio to the analysis path.
         */
        /** The release being played: media id plus the stream's file name (or the downloaded file's name). */
        fun sourceOf(id: String, key: String?): String? {
            val online = PlaybackLauncher.candidate(id, key)
            val name = if (online != null) online.optString("filename").takeIf { it.isNotBlank() }
                ?: online.optString("label").lineSequence().firstOrNull()?.takeIf { it.isNotBlank() }
                ?: online.optString("url").substringBefore('?').takeIf { it.isNotBlank() }
                else runCatching { Core.library.find(id)?.video?.name }.getOrNull()
            return name?.let { "$id|$it" }
        }

        fun extractorListener(id: String, key: String?, duration: () -> Long) = object : SpeechListener {
            override fun source(): String? = sourceOf(id, key)
            override fun refusal(auto: Boolean): SyncUnavailable? {
                val online = PlaybackLauncher.candidate(id, key) ?: return null
                // 5.4.8: never read a stream a second time automatically. On the 2 GB TV boxes the extra
                // demux/decode competed with mpv and dropped ~38 frames in the first 20 s. Automatic checks
                // stay for downloaded files; a stream keeps the manual "Sync with the sound" button.
                if (auto) return SyncUnavailable(null)
                // The manual check still refuses streams whose second read would be too heavy.
                val size = online.optLong("videoSize").takeIf { it > 0 }
                    ?: online.optJSONObject("behaviorHints")?.optLong("videoSize")?.takeIf { it > 0 }
                    ?: U.parseSize(U.labelOf(online)) ?: 0L
                val dur = duration()
                val mbps = if (size > 0 && dur > 0) size * 8.0 / (dur / 1000.0) / 1e6 else -1.0
                return when {
                    mbps > 16 -> SyncUnavailable("This stream is too large (%.0f Mbit/s) to listen to alongside playback. Use Subtitle timing.".format(Locale.ROOT, mbps))
                    else -> null
                }
            }

            override fun listen(fromMs: Long, lengthMs: Long, auto: Boolean): AudioSpeech.Win? {
            val from = fromMs; val length = lengthMs
            val online = PlaybackLauncher.candidate(id, key)
            return if (online != null) {
                val headers = PlaybackLauncher.headers(online).toMutableMap()
                if (headers.keys.none { it.equals("user-agent", true) }) headers["User-Agent"] = Core.client.ua
                AudioSpeech.listen(online.getString("url"), headers, from, length, System.currentTimeMillis() + 120_000)
            } else {
                val video = Core.library.find(id)?.video ?: throw SyncUnavailable("This video isn't available to listen to.")
                AudioSpeech.listen(video.absolutePath, emptyMap(), from, length)
            }
            }
        }
    }
}
