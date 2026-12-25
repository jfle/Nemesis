package gr.fletouris.nemesis

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Home Assistant integration: optional "nemesis_playback" and "nemesis_activity"
 * events over the Home Assistant REST API, and the player state that the
 * AtlasMedia Server relays to Home Assistant's AtlasMedia Player integration.
 *
 * The server keeps an authenticated WebSocket to this app, so no broker is
 * involved. See [HomeAssistantDiscovery] and [PlayerRemote].
 *
 * The REST events need a Home Assistant access token on this device. The server
 * connection does not, so a paired player works without one.
 */
object HomeAssistant {
    private val exec = Executors.newSingleThreadScheduledExecutor()
    private val http = OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).build()
    @Volatile private var last = ""
    /** A token Home Assistant answered 401 to. It is not sent again, so a dead token cannot flood Home Assistant's log. */
    @Volatile private var rejectedToken: String? = null
    private var artworkId = ""
    private var mediaInfo: JSONObject? = null

    fun configured() = Core.cfg.homeAssistantUrl != null && Core.cfg.homeAssistantToken != null
    private fun reporting() = configured() || Core.nemesis.signedIn

    /** Starts the connection to the paired AtlasMedia Server. */
    fun start() {
        NativeControl.start()
    }

    private fun report(event: String, data: JSONObject) {
        direct(event, data)
        if (event != "nemesis_media") runCatching { HomeAssistantDiscovery.report(event, data) }
            .onFailure { android.util.Log.w("HomeAssistant", "State reporting failed", it) }
    }

    fun refreshDiscovery() {
        exec.execute { runCatching { HomeAssistantDiscovery.publish() }
            .onFailure { android.util.Log.w("HomeAssistant", "State reporting failed", it) } }
    }

    /**
     * Sends a nemesis_playback event. Repeats of the same state for the same title are skipped unless [force]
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
            report("nemesis_playback", data)
        }
    }

    /** Sends a nemesis_activity event (remote press, touch, app opened/closed). See [ActivityReporter]. */
    fun activity(data: JSONObject) {
        if (!runCatching { reporting() }.getOrDefault(false)) return
        data.put("device", Core.cfg.homeAssistantDevice.ifBlank { android.os.Build.MODEL })
            .put("app_version", BuildConfig.VERSION_NAME)
        exec.execute { report("nemesis_activity", data) }
    }

    /** Sends a nemesis_media event: play/pause/stop of another app's media session. See [MediaWatcher]. */
    fun media(data: JSONObject) {
        if (!runCatching { configured() }.getOrDefault(false)) return
        data.put("device", Core.cfg.homeAssistantDevice.ifBlank { android.os.Build.MODEL })
            .put("app_version", BuildConfig.VERSION_NAME)
        exec.execute { direct("nemesis_media", data) }
    }

    /**
     * Sends an event with this device's own access token, if it has one. Home Assistant answers 401 only when the
     * token no longer exists, so it is not used again; a player connected through AtlasMedia Server then forgets it.
     */
    private fun direct(event: String, data: JSONObject) {
        val url = Core.cfg.homeAssistantUrl ?: return
        val token = Core.cfg.homeAssistantToken ?: return
        if (token == rejectedToken) return
        runCatching {
            if (post(url, token, event, data) != 401) return
            rejectedToken = token
            android.util.Log.w("HomeAssistant", "Home Assistant no longer accepts the access token")
            if (NativeControl.connected && Core.cfg.homeAssistantToken == token) {
                Core.cfg.update(JSONObject().put("homeAssistantUrl", "").put("homeAssistantToken", ""))
            }
        }.onFailure { android.util.Log.w("HomeAssistant", "Could not report $event", it) }
    }

    /** Sends one event and returns null on success or the reason it failed. */
    fun fire(event: String, data: JSONObject): String? {
        val url = Core.cfg.homeAssistantUrl ?: return "No server address"
        val token = Core.cfg.homeAssistantToken ?: return "No access token"
        val code = post(url, token, event, data)
        return if (code in 200..299) null else "Home Assistant answered $code"
    }

    /** Posts one event and returns the HTTP status. */
    private fun post(url: String, token: String, event: String, data: JSONObject): Int {
        val req = Request.Builder().url("$url/api/events/$event").header("Authorization", "Bearer $token")
            .post(data.toString().toRequestBody("application/json".toMediaType())).build()
        return http.newCall(req).execute().use { it.code }
    }

    fun test(): JSONObject {
        val err = runCatching { fire("nemesis_playback", JSONObject().put("state", "test").put("device", Core.cfg.homeAssistantDevice.ifBlank { android.os.Build.MODEL })) }
            .getOrElse { it.message ?: "Not reachable" }
        return JSONObject().put("ok", err == null).put("error", err ?: JSONObject.NULL)
    }
}
