package gr.fletouris.stremioffline

import android.provider.Settings
import android.os.SystemClock
import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/** Publishes discovery and state through the Home Assistant reporting worker. */
internal object HomeAssistantDiscovery {
    private data class Broker(val url: String, val user: String?, val password: String?)
    private var broker: Broker? = null
    private var client: MqttClient? = null
    private var advertisedDevice: String? = null
    private val id by lazy {
        val device = Settings.Secure.getString(Core.app.contentResolver, Settings.Secure.ANDROID_ID) ?: android.os.Build.MODEL
        "nemesis_${OnlinePlayback.sourceKey(device).take(16)}"
    }
    private val base get() = "nemesis/player/$id"
    private val sensors = mapOf("playback" to "Playback status", "title" to "Current title",
        "foreground" to "Foreground app", "activity" to "Last remote or touch activity")
    private val state = linkedMapOf<String, String>()
    private val lastRest = mutableMapOf<String, Pair<String, Long>>()
    private var restServer: String? = null
    private var restRetryAt = 0L

    fun report(event: String, message: JSONObject) {
        when (event) {
            "stremioffline_playback" -> {
                if (message.optString("state") == "test") return
                state["playback"] = message.optString("state")
                val stopped = state["playback"] == "stopped"
                state["title"] = if (stopped) "Idle" else message.optString("title").ifBlank { "Idle" }
                state["poster"] = if (stopped) "" else message.optString("poster")
            }
            "stremioffline_activity" -> {
                message.str("app_name")?.let { state["foreground"] = it }
                if (message.optString("kind") in setOf("remote", "touch")) state["activity"] = Instant.now().toString()
            }
        }
        publish()
    }

    fun publish() {
        val cfg = Core.cfg
        val target = cfg.mqttBroker?.let { Broker(it, cfg.mqttUser, cfg.mqttPassword) }
        if (target != broker) {
            client?.let {
                runCatching { if (it.isConnected) { send(it, "$base/availability", "offline"); it.disconnect(1000) } }
                runCatching { it.close() }
            }
            client = null
            advertisedDevice = null
            broker = target
        }
        if (state["playback"] == null) state["playback"] = "stopped"
        if (target == null) {
            publishRest()
            return
        }
        val active = client ?: MqttClient(target.url, id, MemoryPersistence()).also { client = it }
        if (!active.isConnected) {
            advertisedDevice = null
            active.connect(MqttConnectOptions().apply {
                connectionTimeout = 5
                keepAliveInterval = 30
                isCleanSession = true
                target.user?.let { userName = it }
                target.password?.let { password = it.toCharArray() }
                setWill("$base/availability", "offline".toByteArray(), 1, true)
            })
        }
        val device = JSONObject().put("identifiers", JSONArray().put(id))
            .put("name", cfg.homeAssistantDevice.ifBlank { "StremiOffline · ${android.os.Build.MODEL}" })
            .put("manufacturer", android.os.Build.MANUFACTURER).put("model", android.os.Build.MODEL)
            .put("sw_version", BuildConfig.VERSION_NAME)
        val deviceSignature = device.toString()
        if (advertisedDevice != deviceSignature) {
            for ((key, name) in sensors) {
                val discovery = JSONObject().put("unique_id", "${id}_$key").put("name", name).put("device", device)
                    .put("state_topic", "$base/$key").put("availability_topic", "$base/availability")
                if (key == "activity") discovery.put("device_class", "timestamp")
                send(active, "homeassistant/sensor/$id/$key/config", discovery.toString())
            }
            val availability = JSONArray().put(JSONObject().put("topic", "$base/availability"))
                .put(JSONObject().put("topic", "$base/poster_available"))
            val poster = JSONObject().put("unique_id", "${id}_poster").put("name", "Current media poster")
                .put("device", device).put("url_topic", "$base/poster").put("availability", availability)
                .put("availability_mode", "all")
            send(active, "homeassistant/image/$id/poster/config", poster.toString())
            advertisedDevice = deviceSignature
        }
        for (key in sensors.keys) {
            state[key]?.let { send(active, "$base/$key", it) }
        }
        val poster = state["poster"].orEmpty()
        if (poster.isNotEmpty()) send(active, "$base/poster", poster)
        send(active, "$base/poster_available", if (poster.isEmpty()) "offline" else "online")
        send(active, "$base/availability", "online")
    }

    private fun publishRest() {
        val server = Core.cfg.homeAssistantUrl ?: return
        if (!HomeAssistant.configured()) return
        if (restServer != server) {
            restServer = server
            lastRest.clear()
            restRetryAt = 0L
        }
        val now = SystemClock.elapsedRealtime()
        if (now < restRetryAt) return
        val deviceName = Core.cfg.homeAssistantDevice.ifBlank { android.os.Build.MODEL }
        for ((key, name) in sensors) {
            val value = state[key] ?: if (key == "title") "Idle" else "unknown"
            val attrs = JSONObject().put("friendly_name", "StremiOffline · $deviceName · $name")
            if (key == "activity") attrs.put("device_class", "timestamp")
            if (key == "title" || key == "playback") {
                state["poster"]?.takeIf(String::isNotBlank)?.let { attrs.put("entity_picture", it) }
            }
            val payload = JSONObject().put("state", value.take(255)).put("attributes", attrs)
            val json = payload.toString()
            val previous = lastRest[key]
            if (previous?.first == json && now - previous.second < 120_000L) continue
            if (!runCatching { HomeAssistant.setSensor("sensor.${id}_$key", payload) }.getOrDefault(false)) {
                restRetryAt = now + 60_000L
                android.util.Log.w("HomeAssistant", "Could not publish StremiOffline sensor state")
                return
            }
            lastRest[key] = json to now
        }
    }

    private fun send(client: MqttClient, topic: String, value: String) =
        client.publish(topic, value.toByteArray(Charsets.UTF_8), 1, true)
}
