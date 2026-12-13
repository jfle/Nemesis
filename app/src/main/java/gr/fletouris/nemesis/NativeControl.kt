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

    fun start() {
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
                        if (input.optString("command") == "browse") {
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
