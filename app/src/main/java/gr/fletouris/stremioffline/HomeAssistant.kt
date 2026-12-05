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
    private var artworkId = ""
    private var mediaInfo: JSONObject? = null

    fun configured() = Core.cfg.homeAssistantUrl != null && Core.cfg.homeAssistantToken != null
    private fun reporting() = configured() || Core.cfg.mqttBroker != null

    private fun report(event: String, data: JSONObject) {
        if (configured()) runCatching { fire(event, data) }
            .onFailure { android.util.Log.w("HomeAssistant", "Could not report $event", it) }
        if (event != "stremioffline_media") runCatching { HomeAssistantDiscovery.report(event, data) }
            .onFailure { android.util.Log.w("HomeAssistant", "MQTT publishing failed", it) }
    }

    fun refreshDiscovery() {
        exec.execute { runCatching { HomeAssistantDiscovery.publish() }
            .onFailure { android.util.Log.w("HomeAssistant", "MQTT discovery failed", it) } }
    }

    /**
     * Sends a stremioffline_playback event. Repeats of the same state for the same title are skipped unless [force]
     * is set (the once-a-minute heartbeat while playing, and the final "stopped").
     */
    fun playback(data: JSONObject, force: Boolean = false) {
        if (!runCatching { reporting() }.getOrDefault(false)) return
        val key = data.optString("state") + "|" + data.optString("id")
        if (!force && key == last) return
        last = key
        data.put("device", Core.cfg.homeAssistantDevice.ifBlank { android.os.Build.MODEL })
            .put("player", data.optString("player").ifBlank { Core.cfg.player })
            .put("app_version", BuildConfig.VERSION_NAME)
        exec.execute {
            val id = data.optString("imdb_id")
            if (data.optString("state") != "stopped" && Regex("tt[0-9]+").matches(id)) {
                if (artworkId != id) {
                    artworkId = id
                    val type = if (data.optString("media_type") == "episode") "series" else "movie"
                    mediaInfo = Core.library.title(id)?.info ?: Core.history.snapshot()[id]
                        ?: runCatching { Core.client.meta(type, id) }.getOrNull()
                }
                mediaInfo?.str("poster")?.takeIf { it.startsWith("https://", ignoreCase = true) }?.let { data.put("poster", it) }
                mediaInfo?.str("name")?.let { data.put("title", it) }
            }
            report("stremioffline_playback", data)
        }
    }

    /** Sends a stremioffline_activity event (remote press, touch, app opened/closed). See [ActivityReporter]. */
    fun activity(data: JSONObject) {
        if (!runCatching { reporting() }.getOrDefault(false)) return
        data.put("device", Core.cfg.homeAssistantDevice.ifBlank { android.os.Build.MODEL })
            .put("app_version", BuildConfig.VERSION_NAME)
        exec.execute { report("stremioffline_activity", data) }
    }
    /** Sends a stremioffline_media event: play/pause/stop of another app's media session. See [MediaWatcher]. */
    fun media(data: JSONObject) {
        if (!runCatching { configured() }.getOrDefault(false)) return
        data.put("device", Core.cfg.homeAssistantDevice.ifBlank { android.os.Build.MODEL })
            .put("app_version", BuildConfig.VERSION_NAME)
        exec.execute { runCatching { fire("stremioffline_media", data) }.onFailure { android.util.Log.w("HomeAssistant", "media event failed: ${it.message}") } }
    }
    /** Sends one event and returns null on success or the reason it failed. */
    fun fire(event: String, data: JSONObject): String? = post("events/$event", data)

    internal fun setSensor(entity: String, state: JSONObject): Boolean = post("states/$entity", state) == null

    private fun post(path: String, data: JSONObject): String? {
        val url = Core.cfg.homeAssistantUrl ?: return "No server address"
        val token = Core.cfg.homeAssistantToken ?: return "No access token"
        val req = Request.Builder().url("$url/api/$path").header("Authorization", "Bearer $token")
            .post(data.toString().toRequestBody("application/json".toMediaType())).build()
        http.newCall(req).execute().use { r -> return if (r.isSuccessful) null else "Home Assistant answered ${r.code}" }
    }

    fun test(): JSONObject {
        val err = runCatching { fire("stremioffline_playback", JSONObject().put("state", "test").put("device", Core.cfg.homeAssistantDevice.ifBlank { android.os.Build.MODEL })) }
            .getOrElse { it.message ?: "Not reachable" }
        return JSONObject().put("ok", err == null).put("error", err ?: JSONObject.NULL)
    }
}
