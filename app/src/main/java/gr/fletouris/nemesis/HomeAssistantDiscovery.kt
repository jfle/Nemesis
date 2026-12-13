package gr.fletouris.nemesis

import android.provider.Settings
import android.os.SystemClock
import org.eclipse.paho.client.mqttv3.IMqttMessageListener
import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant

/**
 * Publishes discovery and state through the Home Assistant reporting worker, and takes commands from Home Assistant.
 *
 * Topics under nemesis/player/<id>/: availability (online/offline, last will), playback (playing, paused, buffering,
 * stopped), details (JSON: what is playing, position, duration…), volume (JSON), info (JSON: device and what it can
 * do), command (JSON from Home Assistant: {"command": "pause"}). The Nemesis integration in Home Assistant discovers
 * players from their availability topic and builds a media player on top of these.
 *
 * The broker is the one set in Settings, or else the login the paired Nemesis Server add-on hands out.
 */
internal object HomeAssistantDiscovery {
    private data class Broker(val url: String, val user: String?, val password: String?)
    private var broker: Broker? = null
    private var client: MqttClient? = null
    private var advertisedDevice: String? = null
    val id by lazy {
        val device = Settings.Secure.getString(Core.app.contentResolver, Settings.Secure.ANDROID_ID) ?: android.os.Build.MODEL
        "nemesis_${OnlinePlayback.sourceKey(device).take(16)}"
    }
    private val base get() = "nemesis/player/$id"
    private val sensors = mapOf("playback" to "Playback status", "title" to "Current title",
        "foreground" to "Foreground app", "activity" to "Last remote or touch activity")
    private val state = linkedMapOf<String, String>()
    private var details = JSONObject()
    private val lastRest = mutableMapOf<String, Pair<String, Long>>()
    private var restServer: String? = null
    private var restRetryAt = 0L
    private var lastVolume: String? = null
    private var lastInfo: String? = null

    /** Fields of a playback event that Home Assistant shows as sensors and on the media player. */
    private val detailKeys = listOf("id", "imdb_id", "media_type", "title", "episode", "episode_title", "season",
        "episode_number", "position", "duration", "progress", "resolution", "source", "player", "poster")

    @Synchronized fun report(event: String, message: JSONObject) {
        when (event) {
            "nemesis_playback" -> {
                if (message.optString("state") == "test") return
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
                if (message.optString("kind") in setOf("remote", "touch")) state["activity"] = Instant.now().toString()
            }
        }
        publish()
    }

    // ------------------------------------------------------------------ the server's broker
    private val autoFile by lazy { File(Core.app.noBackupFilesDir, "nemesis/home-assistant-mqtt.json") }
    @Volatile private var auto: Broker? = null
    private var autoLoaded = false
    private var autoCheckedAt = 0L

    /** Asks the paired server for its MQTT login: at start, then every six hours (every ten minutes while it has none). */
    private fun refreshAuto() {
        if (!autoLoaded) {
            autoLoaded = true
            auto = runCatching { autoFile.readText() }.getOrNull()?.let(::parseAuto)
        }
        val now = SystemClock.elapsedRealtime()
        val every = if (auto == null) 10 * 60_000L else 6 * 3_600_000L
        if (autoCheckedAt != 0L && now - autoCheckedAt < every) return
        autoCheckedAt = now
        if (!Core.nemesis.signedIn) return
        val answer = runCatching { Core.nemesis.homeAssistantMqtt() }
        if (answer.isFailure) return   // server unreachable: keep what we had
        val json = answer.getOrNull()
        val parsed = json?.let { parseAuto(it.toString()) }
        if (parsed != auto) {
            auto = parsed
            runCatching {
                autoFile.parentFile?.mkdirs()
                if (parsed == null) autoFile.delete() else autoFile.writeText(json.toString())
            }
        }
    }

    private fun parseAuto(text: String): Broker? = runCatching {
        val j = JSONObject(text)
        val url = j.optString("broker")
        val uri = java.net.URI(url)
        if (uri.scheme !in setOf("tcp", "ssl") || uri.host == null || uri.port !in 1..65535) return null
        Broker(url, j.str("username"), j.str("password"))
    }.getOrNull()

    // ------------------------------------------------------------------ MQTT
    @Synchronized fun sendNativeState() {
        if (!NativeControl.connected) return
        val volume = PlayerRemote.volume()
        val commands = listOf("play","pause","toggle","stop","seek","next","play_media","open","browse") +
            if (volume != null) listOf("volume_set","volume_up","volume_down","mute") else emptyList()
        NativeControl.state(JSONObject().put("event", "state")
            .put("name", Core.cfg.homeAssistantDevice.ifBlank { android.os.Build.MODEL })
            .put("commands", JSONArray(commands)).put("volume", volume)
            .put("playback", state["playback"] ?: "stopped")
            .put("details", JSONObject(details.toString()).put("app_version", BuildConfig.VERSION_NAME)
                .put("updated_at", Instant.now().toString()).put("can_next", PlayerRemote.canNext)))
    }

    @Synchronized fun publish() {
        sendNativeState()
        val cfg = Core.cfg
        if (cfg.mqttBroker == null && cfg.mqttAuto) refreshAuto()
        val target = cfg.mqttBroker?.let { Broker(it, cfg.mqttUser, cfg.mqttPassword) } ?: auto.takeIf { cfg.mqttAuto }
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
            lastVolume = null
            lastInfo = null
            active.connect(MqttConnectOptions().apply {
                connectionTimeout = 5
                keepAliveInterval = 30
                isCleanSession = true
                target.user?.let { userName = it }
                target.password?.let { password = it.toCharArray() }
                setWill("$base/availability", "offline".toByteArray(), 1, true)
            })
            // Commands from Home Assistant. Old retained commands are ignored so a reconnect never replays one.
            active.subscribe("$base/command", 1, IMqttMessageListener { _, message ->
                if (message.isRetained || message.payload.size > 4096) return@IMqttMessageListener
                runCatching {
                    val command = JSONObject(String(message.payload, Charsets.UTF_8))
                    if (command.optString("command") == "browse") {
                        HomeAssistantBrowse.request(command) { data ->
                            active.publish("$base/browse", data.toByteArray(Charsets.UTF_8), 1, false)
                        }
                    } else PlayerRemote.handle(command)
                }
                    .onFailure { android.util.Log.w("HomeAssistant", "Ignored a Home Assistant command: ${it.message}") }
            })
        }
        val name = cfg.homeAssistantDevice.ifBlank { "Nemesis Player · ${android.os.Build.MODEL}" }
        val device = JSONObject().put("identifiers", JSONArray().put(id))
            .put("name", name)
            .put("manufacturer", android.os.Build.MANUFACTURER).put("model", android.os.Build.MODEL)
            .put("sw_version", BuildConfig.VERSION_NAME)
        val deviceSignature = device.toString()
        if (advertisedDevice != deviceSignature) {
            for ((key, label) in sensors) {
                val discovery = JSONObject().put("unique_id", "${id}_$key").put("name", label).put("device", device)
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
        val volume = PlayerRemote.volume()
        val info = JSONObject().put("name", name).put("manufacturer", android.os.Build.MANUFACTURER)
            .put("model", android.os.Build.MODEL).put("sw_version", BuildConfig.VERSION_NAME)
            .put("commands", JSONArray(listOf("play", "pause", "toggle", "stop", "seek", "next", "play_media", "open", "browse") +
                if (volume != null) listOf("volume_set", "volume_up", "volume_down", "mute") else emptyList()))
            .toString()
        if (info != lastInfo) { send(active, "$base/info", info); lastInfo = info }
        for (key in sensors.keys) {
            state[key]?.let { send(active, "$base/$key", it) }
        }
        val poster = state["poster"].orEmpty()
        if (poster.isNotEmpty()) send(active, "$base/poster", poster)
        send(active, "$base/poster_available", if (poster.isEmpty()) "offline" else "online")
        val body = JSONObject(details.toString()).put("app_version", BuildConfig.VERSION_NAME)
            .put("updated_at", Instant.now().toString()).put("can_next", state["playback"] != "stopped" && PlayerRemote.canNext)
        send(active, "$base/details", body.toString())
        volume?.toString()?.let { if (it != lastVolume) { send(active, "$base/volume", it); lastVolume = it } }
        send(active, "$base/availability", "online")
    }

    /** Called every 30 s: reconnects after a dropped link and reports volume changes made with the remote. */
    @Synchronized fun tick() {
        if (Core.cfg.mqttBroker == null) {
            if (!Core.cfg.mqttAuto) return
            refreshAuto()
            if (auto == null && broker == null) return
        }
        val connected = client?.isConnected == true
        val volume = PlayerRemote.volume()?.toString()
        if (!connected || volume != lastVolume) publish()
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
            val attrs = JSONObject().put("friendly_name", "Nemesis Player · $deviceName · $name")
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
                android.util.Log.w("HomeAssistant", "Could not publish Nemesis sensor state")
                return
            }
            lastRest[key] = json to now
        }
    }

    private fun send(client: MqttClient, topic: String, value: String) =
        client.publish(topic, value.toByteArray(Charsets.UTF_8), 1, true)
}
