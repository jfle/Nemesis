package gr.fletouris.stremioffline

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Home Assistant integration: fires "stremioffline_playback" events (playing, paused, stopped) so automations can dim
 * the lights or pause the robot vacuum. Control goes the other way through Home Assistant's Android TV integration:
 * media keys and stremioffline://play/… links.
 */
object HomeAssistant {
    private val exec = Executors.newSingleThreadExecutor()
    private val http = OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).build()
    @Volatile private var last = ""

    fun configured() = Core.cfg.homeAssistantUrl != null && Core.cfg.homeAssistantToken != null

    /**
     * Sends a stremioffline_playback event. Repeats of the same state for the same title are skipped unless [force]
     * is set (the once-a-minute heartbeat while playing, and the final "stopped").
     */
    fun playback(data: JSONObject, force: Boolean = false) {
        if (!runCatching { configured() }.getOrDefault(false)) return
        val key = data.optString("state") + "|" + data.optString("id")
        if (!force && key == last) return
        last = key
        data.put("device", Core.cfg.homeAssistantDevice.ifBlank { android.os.Build.MODEL })
            .put("player", data.optString("player").ifBlank { Core.cfg.player })
            .put("app_version", BuildConfig.VERSION_NAME)
        exec.execute { runCatching { fire("stremioffline_playback", data) }.onFailure { android.util.Log.w("HomeAssistant", "event failed: ${it.message}") } }
    }

    /** Sends a stremioffline_activity event (remote press, touch, app opened/closed). See [ActivityReporter]. */
    fun activity(data: JSONObject) {
        if (!runCatching { configured() }.getOrDefault(false)) return
        data.put("device", Core.cfg.homeAssistantDevice.ifBlank { android.os.Build.MODEL })
            .put("app_version", BuildConfig.VERSION_NAME)
        exec.execute { runCatching { fire("stremioffline_activity", data) }.onFailure { android.util.Log.w("HomeAssistant", "activity event failed: ${it.message}") } }
    }
    /** Sends a stremioffline_media event: play/pause/stop of another app's media session. See [MediaWatcher]. */
    fun media(data: JSONObject) {
        if (!runCatching { configured() }.getOrDefault(false)) return
        data.put("device", Core.cfg.homeAssistantDevice.ifBlank { android.os.Build.MODEL })
            .put("app_version", BuildConfig.VERSION_NAME)
        exec.execute { runCatching { fire("stremioffline_media", data) }.onFailure { android.util.Log.w("HomeAssistant", "media event failed: ${it.message}") } }
    }
    /** Sends one event and returns null on success or the reason it failed. */
    fun fire(event: String, data: JSONObject): String? {
        val url = Core.cfg.homeAssistantUrl ?: return "No server address"
        val token = Core.cfg.homeAssistantToken ?: return "No access token"
        val req = Request.Builder().url("$url/api/events/$event").header("Authorization", "Bearer $token")
            .post(data.toString().toRequestBody("application/json".toMediaType())).build()
        http.newCall(req).execute().use { r -> return if (r.isSuccessful) null else "Home Assistant answered ${r.code}" }
    }

    fun test(): JSONObject {
        val err = runCatching { fire("stremioffline_playback", JSONObject().put("state", "test").put("device", Core.cfg.homeAssistantDevice.ifBlank { android.os.Build.MODEL })) }
            .getOrElse { it.message ?: "Not reachable" }
        return JSONObject().put("ok", err == null).put("error", err ?: JSONObject.NULL)
    }
}
