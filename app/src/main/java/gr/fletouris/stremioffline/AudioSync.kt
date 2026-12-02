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
 * Automatic subtitle timing for VLC and mpv (Media3 has its own audio tap). The speech heard is matched against the
 * add-on subtitle and [apply] receives the total subtitle delay in ms (positive = show later).
 */
internal class StreamSubSync(
    private val activity: Activity,
    private val listener: SpeechListener,
    private val lengthMs: Long,
    private val position: () -> Long,
    private val canAuto: () -> Boolean,
    private val apply: (Long) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var file: File? = null
    private var tries = 0
    private var busy = false
    private var revision = 0
    @Volatile private var closed = false
    private var gaveUp = false
    private val automatic = Runnable { attempt(auto = true) }

    /** An add-on subtitle was attached: check its timing by itself once playback has settled. */
    fun watch(subtitle: File) {
        if (file == subtitle) return
        revision++
        file = subtitle; tries = 0; gaveUp = false
        handler.removeCallbacks(automatic)
        handler.postDelayed(automatic, 20_000)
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

    private fun attempt(auto: Boolean) {
        if (closed || (auto && gaveUp)) return
        val subtitle = file
        if (subtitle == null) { if (!auto) toast("Choose a subtitle file first"); return }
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
        val selected = revision
        if (auto) tries++ else toast("Listening for about ${lengthMs / 1000} s — keep watching, don't skip")
        val from = position().coerceAtLeast(0)
        Thread {
            val cues = runCatching { SubText.parse(subtitle.readText()) }.getOrDefault(emptyList())
            var unavailable: SyncUnavailable? = null
            val win = if (cues.size < 20) null else try { listener.listen(from, lengthMs, auto) } catch (e: SyncUnavailable) { unavailable = e; null } catch (_: Exception) { null }
            val match = win?.let { AudioSpeech.matchWindow(cues, it) }
            val err = unavailable
            android.util.Log.i("StremiSync", "auto=$auto cues=${cues.size} heard=${win?.spans?.size} match=${match?.first}/${match?.second} unavailable=${err?.message}")
            activity.runOnUiThread {
                busy = false
                if (closed || selected != revision || activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                when {
                    cues.size < 20 -> if (!auto) toast("This subtitle is too short to time")
                    err != null -> { gaveUp = true; if (!auto) err.message?.let(::toast) }
                    match == null -> if (!auto) toast("Couldn't match the subtitle to the speech. Try again in a talkative scene.")
                        else if (tries < 3) handler.postDelayed(automatic, 90_000)
                    else -> {
                        val shift = -match.first
                        if (abs(shift) < 300) { if (!auto) toast("Subtitles are already in time") }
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
         * VLC and mpv: decode the same file or stream separately (neither hands over its decoded sound; the FFmpeg in
         * libmpv has no audio-analysis filters). A stream is only fetched a second time when its bitrate is
         * moderate, so playback isn't starved; a 4K remux is left to manual timing. Automatic checks run for downloads
         * only. Some TV boxes' Dolby decoders give apps no usable sound, so Dolby-only audio may not be heard there.
         */
        fun extractorListener(id: String, key: String?, duration: () -> Long) = object : SpeechListener {
            override fun refusal(auto: Boolean): SyncUnavailable? {
                val online = PlaybackLauncher.candidate(id, key) ?: return null
                // Streams: only when asked — fetching the audio a second time competes with playback for bandwidth.
                if (auto) return SyncUnavailable(null)
                val size = online.optLong("videoSize"); val dur = duration()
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
                AudioSpeech.listen(online.getString("url"), headers, from, length, System.currentTimeMillis() + 60_000)
            } else {
                val video = Core.library.find(id)?.video ?: throw SyncUnavailable("This video isn't available to listen to.")
                AudioSpeech.listen(video.absolutePath, emptyMap(), from, length)
            }
            }
        }
    }
}
