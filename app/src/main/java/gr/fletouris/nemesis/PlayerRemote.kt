package gr.fletouris.nemesis

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import org.json.JSONObject

/**
 * Home Assistant control of the player on screen. Commands arrive over MQTT (see [HomeAssistantDiscovery]) and are
 * applied on the main thread: Play, Pause and Stop go through the same media keys the remote sends, so every player
 * (Media3, VLC, mpv) behaves exactly as with a key press. Seeking and Next episode use what each player registers.
 */
internal object PlayerRemote {
    private class Session(val activity: Activity, val seekTo: (Long) -> Unit, val hasNext: () -> Boolean, val next: () -> Unit)

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var session: Session? = null

    /** Whether the player on screen can jump to the next episode. */
    val canNext: Boolean get() = session?.let { runCatching { it.hasNext() }.getOrDefault(false) } == true

    fun attach(activity: Activity, seekTo: (Long) -> Unit, hasNext: () -> Boolean = { false }, next: () -> Unit = {}) {
        session = Session(activity, seekTo, hasNext, next)
        HomeAssistant.refreshDiscovery()
    }

    fun detach(activity: Activity) {
        if (session?.activity === activity) session = null
    }

    private val audio get() = Core.app.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    /** Volume of the media stream, 0..1, and whether it is muted. Null when the device has fixed volume. */
    fun volume(): JSONObject? = runCatching {
        val a = audio
        if (a.isVolumeFixed) return null
        val max = a.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        JSONObject().put("level", a.getStreamVolume(AudioManager.STREAM_MUSIC).toDouble() / max)
            .put("muted", a.isStreamMute(AudioManager.STREAM_MUSIC)).put("steps", max)
    }.getOrNull()

    private val IMDB = Regex("tt[0-9]{1,10}(:[0-9]{1,4}:[0-9]{1,5})?")
    private var lastCommand = 0L

    /** Applies one command: {"command": "pause"}, {"command": "seek", "position": 120}, … Unknown ones are ignored. */
    fun handle(command: JSONObject) {
        // A flood of retained or repeated messages must not hammer the player.
        val now = SystemClock.elapsedRealtime()
        if (now - lastCommand < 100) return
        lastCommand = now
        when (command.optString("command")) {
            "play" -> key(KeyEvent.KEYCODE_MEDIA_PLAY)
            "pause" -> key(KeyEvent.KEYCODE_MEDIA_PAUSE)
            "toggle" -> key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            "stop" -> key(KeyEvent.KEYCODE_MEDIA_STOP)
            "seek" -> {
                val seconds = command.optDouble("position", Double.NaN)
                if (seconds.isFinite() && seconds >= 0) session?.let { s -> main.post { if (!s.activity.isDestroyed) s.seekTo((seconds * 1000).toLong()) } }
            }
            "next" -> session?.takeIf { canNext }?.let { s -> main.post { if (!s.activity.isDestroyed) s.next() } }
            "volume_set" -> {
                val level = command.optDouble("level", Double.NaN)
                if (level.isFinite()) runCatching {
                    val a = audio
                    val max = a.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    a.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(level.coerceIn(0.0, 1.0) * max).toInt(), 0)
                }
            }
            "volume_up" -> adjust(AudioManager.ADJUST_RAISE)
            "volume_down" -> adjust(AudioManager.ADJUST_LOWER)
            "mute" -> adjust(if (command.optBoolean("muted", true)) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE)
            "play_media" -> {
                val id = command.optString("id")
                if (!IMDB.matches(id)) return
                val type = if (id.contains(':') || command.optString("type") == "series") "series" else "movie"
                open(Uri.parse("nemesis://play/$type/$id"))
            }
            "open" -> open(null)
        }
        // Volume changes show up in Home Assistant at once.
        if (command.optString("command").startsWith("volume") || command.optString("command") == "mute") HomeAssistant.refreshDiscovery()
    }

    private fun adjust(direction: Int) {
        runCatching { audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0) }
    }

    private fun key(code: Int) {
        val s = session ?: return
        main.post {
            if (s.activity.isFinishing || s.activity.isDestroyed) return@post
            val time = SystemClock.uptimeMillis()
            s.activity.dispatchKeyEvent(KeyEvent(time, time, KeyEvent.ACTION_DOWN, code, 0))
            s.activity.dispatchKeyEvent(KeyEvent(time, time, KeyEvent.ACTION_UP, code, 0))
        }
    }

    /** Opens the app, or a title straight into playback. Android may refuse while another app is in front. */
    private fun open(uri: Uri?) {
        val ctx = Core.app
        val intent = (if (uri != null) Intent(Intent.ACTION_VIEW, uri) else Intent(ctx, MainActivity::class.java))
            .setPackage(ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        main.post { runCatching { ctx.startActivity(intent) }.onFailure { android.util.Log.w("HomeAssistant", "Could not open from Home Assistant: $it") } }
    }
}
