package gr.fletouris.stremioffline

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
    fun watch(subtitle: File, update: Boolean = false) {
        if (file == subtitle) return
        val had = file
        file = subtitle
        if (update && had != null) return
        revision++
        tries = 0; gaveUp = false; decided = false
        apply(0) // the previous subtitle's delay does not belong to this one
        handler.removeCallbacks(automatic)
        handler.postDelayed(automatic, if (heardCount() >= 2) 1_000 else 20_000)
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
        return AudioSpeech.matchWindows(cues, wins)?.also {
            android.util.Log.i("NemesisSync", "cues=${cues.size} heard=${wins.size} (${wins.sumOf { w -> w.spans.size }} spans) $it")
        }
    }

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
            if (!auto) refused.message?.let(::toast)
            return
        }
        busy = true
        if (auto) tries++ else toast("Listening for up to 4 minutes — keep watching")
        val from = position().coerceAtLeast(0)
        Thread {
            var unavailable: SyncUnavailable? = null
            var match = weigh(file) // what was heard earlier may already settle it
            var chunks = 0
            while (match?.accepted != true && chunks < MAX_CHUNKS && !closed) {
                // decoded separately and faster than real time, so the stretches can run ahead of playback
                val win = try { listener.listen(from + chunks * CHUNK_MS, CHUNK_MS, auto) }
                    catch (e: SyncUnavailable) { unavailable = e; null } catch (_: Exception) { null }
                if (unavailable != null) break
                chunks++
                if (win != null) { remember(win); match = weigh(file) }
            }
            val decidedFor = revision
            val err = unavailable
            val m = match
            activity.runOnUiThread {
                busy = false
                if (closed || activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                // another subtitle was chosen meanwhile: it is weighed on its own (watch() scheduled that)
                if (decidedFor != revision) return@runOnUiThread
                when {
                    err != null -> { gaveUp = true; if (!auto) err.message?.let(::toast) }
                    m == null || !m.accepted ->
                        if (!auto) toast("Couldn't match the subtitle to the speech. Try again in a talkative scene.")
                        else if (tries < 3) handler.postDelayed(automatic, 60_000)
                    else -> {
                        decided = true
                        val shift = -m.offset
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
        /** One listened stretch, and how many one check may listen to before it gives up for now. */
        const val CHUNK_MS = 60_000L
        const val MAX_CHUNKS = 4
        private const val MAX_HEARD = 8

        /**
         * VLC and mpv: decode the same file or stream separately (neither hands over its decoded sound; the FFmpeg in
         * libmpv has no audio-analysis filters). A stream is only fetched a second time when its bitrate is
         * moderate, so playback isn't starved. Streams with unknown bitrate or non-file manifests need a manual check.
         * Some TV boxes' Dolby decoders cannot supply decoded audio to the analysis path.
         */
        fun extractorListener(id: String, key: String?, duration: () -> Long) = object : SpeechListener {
            override fun refusal(auto: Boolean): SyncUnavailable? {
                val online = PlaybackLauncher.candidate(id, key) ?: return null
                val size = online.optLong("videoSize"); val dur = duration()
                val mbps = if (size > 0 && dur > 0) size * 8.0 / (dur / 1000.0) / 1e6 else -1.0
                if (auto && (mbps !in 0.1..8.0 || !U.isDownloadable(online))) return SyncUnavailable(null)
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
