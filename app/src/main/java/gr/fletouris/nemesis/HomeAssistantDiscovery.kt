package gr.fletouris.nemesis

import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/**
 * What the player reports to Home Assistant.
 *
 * The paired AtlasMedia Server keeps an authenticated WebSocket open with this app
 * and relays playback, title, episode, progress and activity to Home Assistant.
 * Nothing here talks to a broker: the server's integration owns the Home
 * Assistant entities.
 */
internal object HomeAssistantDiscovery {
    val id by lazy {
        val device = Settings.Secure.getString(Core.app.contentResolver, Settings.Secure.ANDROID_ID) ?: android.os.Build.MODEL
        "nemesis_${OnlinePlayback.sourceKey(device).take(16)}"
    }

    private val state = linkedMapOf<String, String>()
    private var details = JSONObject()

    /** Fields of a playback event that Home Assistant shows as sensors and on the media player. */
    private val detailKeys = listOf("id", "imdb_id", "media_type", "title", "episode", "episode_title", "season",
        "episode_number", "position", "duration", "progress", "resolution", "source", "player", "poster", "subtitles")

    private var playbackAt = 0L
    @Synchronized fun report(event: String, message: JSONObject) {
        when (event) {
            "nemesis_playback" -> {
                if (message.optString("state") == "test") return
                playbackAt = android.os.SystemClock.elapsedRealtime()
                state["playback"] = message.optString("state")
                val stopped = state["playback"] == "stopped"
                state["title"] = if (stopped) "Idle" else message.optString("title").ifBlank { "Idle" }
                state["poster"] = if (stopped) "" else message.optString("poster")
                details = JSONObject()
                if (!stopped) for (key in detailKeys) message.opt(key)?.takeIf { it != JSONObject.NULL && it != "" }?.let { details.put(key, it) }
                val position = message.optLong("position", -1)
                val duration = message.optLong("duration", -1)
                if (!stopped && position >= 0 && duration > 0) details.put("remaining", (duration - position).coerceAtLeast(0))
            }
            "nemesis_activity" -> {
                message.str("app_name")?.let { state["foreground"] = it }
                if (message.optString("kind") in setOf("foreground_app", "remote", "touch")) {
                    state["activity"] = Instant.now().toString()
                }
            }
        }
        sendNativeState()
    }

    /** Reports the current state to AtlasMedia Server, which Home Assistant reads over its local socket. */
    @Synchronized fun sendNativeState() {
        if (!NativeControl.connected) return
        if (state["playback"] != "stopped" && android.os.SystemClock.elapsedRealtime() - playbackAt > 60_000) {
            state["playback"] = "stopped"
            state["title"] = "Idle"
            state["poster"] = ""
            details = JSONObject()
        }
        val volume = PlayerRemote.volume()
        val commands = listOf("play", "pause", "toggle", "stop", "seek", "next", "play_media", "open", "browse") +
            if (volume != null) listOf("volume_set", "volume_up", "volume_down", "mute") else emptyList()
        val body = JSONObject(details.toString())
            .put("app_version", BuildConfig.VERSION_NAME)
            .put("updated_at", Instant.now().toString())
            .put("can_next", state["playback"] != "stopped" && PlayerRemote.canNext)
            .put("title", state["title"] ?: "Idle")
            .put("poster", state["poster"] ?: "")
            .put("foreground", state["foreground"] ?: "")
            .put("activity", state["activity"] ?: "")
        NativeControl.state(JSONObject().put("event", "state")
            .put("name", Core.cfg.homeAssistantDevice.ifBlank { "AtlasMedia Player · ${android.os.Build.MODEL}" })
            .put("commands", JSONArray(commands)).put("volume", volume)
            .put("playback", state["playback"] ?: "stopped")
            .put("operations", NativeControl.telemetry()).put("details", body))
    }

    @Synchronized fun publish() = sendNativeState()
}
