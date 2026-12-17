package gr.fletouris.nemesis

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject

/** Outbound device channel. It stays connected when the main activity pauses for playback. */
internal object NativeControl {
    private val worker = Executors.newSingleThreadScheduledExecutor()
    @Volatile private var socket: WebSocket? = null
    @Volatile private var owner: String? = null
    @Volatile var connected = false
        private set
    private var retry = 2L

    @Volatile var lastError = ""
    @Volatile private var diagnosticsAt = 0L
    @Volatile private var freeMb = 0L
    @Volatile private var ack = ""
    private val tasks = Executors.newSingleThreadScheduledExecutor()
    private val logWorker = Executors.newSingleThreadScheduledExecutor()

    fun telemetry(): JSONObject {
        val u = Updater.status()
        return Core.history.health().put("freeMb", freeMb).put("diagnosticsAt", diagnosticsAt)
            .put("ack", ack).put("update", u.getString("state")).put("progress", u.getInt("progress"))
            .put("latest", u.optString("latest", "")).put("attempt", u.optInt("attempt"))
            .put("error", when {
                u.getString("state") == "error" -> u.optString("error", "Update failed")
                Core.history.refreshFailed -> "Library refresh failed"
                else -> lastError
            })
    }

    private fun diagnose() {
        freeMb = Core.app.filesDir.usableSpace / 1048576
        diagnosticsAt = System.currentTimeMillis()
    }

    fun start() {
        tasks.scheduleWithFixedDelay({
            runCatching { diagnose(); Core.history.schedule(); Updater.maintain() }
            runCatching { WifiPinner.audit(Core.app) }
        }, 5, 60, TimeUnit.SECONDS)
        logWorker.scheduleWithFixedDelay({
            runCatching { Core.nemesis.uploadPlayerLogs() }
        }, 8, 20, TimeUnit.SECONDS)
        worker.scheduleWithFixedDelay({
            runCatching {
                if (connected) HomeAssistantDiscovery.sendNativeState()
                else if (socket == null) connect()
            }
        }, 1, 15, TimeUnit.SECONDS)
    }

    @Synchronized fun disconnect() {
        val old = socket
        socket = null
        owner = null
        connected = false
        old?.cancel()
    }

    @Synchronized private fun ended(ws: WebSocket) {
        if (ws !== socket) return
        disconnect()
        worker.schedule({ runCatching { connect() }; Unit }, retry, TimeUnit.SECONDS)
        retry = (retry * 2).coerceAtMost(30L)
    }

    private fun connect() {
        if (socket != null) return
        val id = Core.nemesis.accountId ?: return
        val (client, request) = Core.nemesis.controlRequest() ?: return
        synchronized(this) {
            if (socket != null || id != Core.nemesis.accountId) return
            owner = id
            socket = client.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    synchronized(this@NativeControl) {
                        if (webSocket !== socket) return
                        connected = true
                        retry = 2
                    }
                    HomeAssistantDiscovery.sendNativeState()
                }
                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (webSocket !== socket || owner != Core.nemesis.accountId || text.length > 4096) return
                    runCatching {
                        val input = JSONObject(text)
                        if (input.optString("command") == "operations") {
                            if (webSocket !== socket) return
                            ack = input.optString("request").take(40)
                            HomeAssistantDiscovery.sendNativeState()
                            tasks.execute {
                                if (webSocket !== socket) return@execute
                                runCatching {
                                    when (input.optString("action")) {
                                        "diagnose" -> diagnose()
                                        "sync" -> Core.history.schedule(true)
                                        "check" -> Updater.check(true)
                                        "update" -> Updater.request()
                                    }
                                }.onFailure { lastError = "Remote operation failed" }
                                HomeAssistantDiscovery.sendNativeState()
                            }
                        } else if (input.optString("command") == "browse") {
                            HomeAssistantBrowse.request(input) { reply ->
                                if (webSocket === socket) webSocket.send(JSONObject(reply).put("event","browse").toString())
                            }
                        } else PlayerRemote.handle(input)
                    }
                }
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = ended(webSocket)
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = ended(webSocket)
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = ended(webSocket)
            })
        }
    }

    fun state(data: JSONObject) {
        if (connected && owner == Core.nemesis.accountId) socket?.send(data.toString())
    }
}
