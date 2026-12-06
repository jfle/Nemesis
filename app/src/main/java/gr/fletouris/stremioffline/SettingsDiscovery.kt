package gr.fletouris.stremioffline

import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Local DNS-SD only supplies addresses. ConfigReplication authenticates every candidate before use. */
@Suppress("DEPRECATION")
internal class SettingsDiscovery(private val port: Int, private val onFound: () -> Unit) {
    private val type = "_nemesiscfg._tcp."
    private val nsd by lazy { Core.app.getSystemService(NsdManager::class.java) }
    private val worker = Executors.newSingleThreadScheduledExecutor()
    private val hosts = ConcurrentHashMap<String, String>()
    private val broadcastHosts = ConcurrentHashMap<String, Long>()
    private var responder: DatagramSocket? = null
    private var broadcastSearch: ScheduledFuture<*>? = null
    private val pending = ArrayDeque<NsdServiceInfo>()
    private val visible = mutableSetOf<String>()
    private var registration: NsdManager.RegistrationListener? = null
    private var discovery: NsdManager.DiscoveryListener? = null
    private var resolving = false
    private var generation = 0

    fun addresses(): List<String> {
        val now = SystemClock.elapsedRealtime()
        return (hosts.values + broadcastHosts.filterValues { now - it < 45_000 }.keys).distinct().sorted().take(6)
    }

    fun setMode(mode: String) = worker.execute {
        if (mode == "master") {
            broadcastSearch?.cancel(false)
            broadcastSearch = null
            broadcastHosts.clear()
            if (responder == null) runCatching { startResponder() }
        } else {
            responder?.close()
            responder = null
            if (broadcastSearch == null) {
                broadcastSearch = worker.scheduleWithFixedDelay({ runCatching { searchBroadcast() } }, 0, 15, TimeUnit.SECONDS)
            }
        }
        if (mode != "master") {
            registration?.let { runCatching { nsd.unregisterService(it) } }
            registration = null
        } else if (registration == null) {
            val listener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(info: NsdServiceInfo) = Unit
                override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
                override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) = Unit
                override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) {
                    worker.execute { if (registration === this) registration = null }
                }
            }
            registration = listener
            val info = NsdServiceInfo().apply {
                serviceName = "Nemesis Settings"
                serviceType = type
                port = this@SettingsDiscovery.port
            }
            runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }.onFailure { registration = null }
        }

        if (mode == "master") {
            discovery?.let { runCatching { nsd.stopServiceDiscovery(it) } }
            discovery = null
            generation++
            visible.clear()
            pending.clear()
            hosts.clear()
        } else if (discovery == null) {
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(type: String) = Unit
                override fun onDiscoveryStopped(type: String) = Unit
                override fun onStopDiscoveryFailed(type: String, code: Int) = Unit
                override fun onStartDiscoveryFailed(type: String, code: Int) {
                    worker.execute { if (discovery === this) discovery = null }
                }
                override fun onServiceFound(info: NsdServiceInfo) {
                    worker.execute {
                        if (discovery === this && visible.size < 12 && visible.add(info.serviceName)) {
                            pending.addLast(info)
                            resolveNext()
                        }
                    }
                }
                override fun onServiceLost(info: NsdServiceInfo) {
                    worker.execute {
                        if (discovery === this) {
                            visible.remove(info.serviceName)
                            pending.removeAll { it.serviceName == info.serviceName }
                            hosts.remove(info.serviceName)
                        }
                    }
                }
            }
            discovery = listener
            runCatching { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener) }.onFailure { discovery = null }
        }
    }

    // Some access points suppress multicast DNS. A subnet broadcast query still gets a unicast reply.
    private val queryPrefix = "NEMESIS_SETTINGS_QUERY_1:"
    private val replyPrefix = "NEMESIS_SETTINGS_REPLY_1:"
    private val noncePattern = Regex("[a-f0-9-]{36}")

    private fun startResponder() {
        val socket = DatagramSocket(port)
        val wifi = runCatching {
            Core.app.getSystemService(WifiManager::class.java)?.createMulticastLock("Nemesis settings discovery")
                ?.apply { setReferenceCounted(false); acquire() }
        }.getOrNull()
        responder = socket
        Thread({
            try {
                val packet = DatagramPacket(ByteArray(96), 96)
                while (!socket.isClosed) {
                    packet.length = packet.data.size
                    socket.receive(packet)
                    if (packet.address !is Inet4Address || !packet.address.isSiteLocalAddress) continue
                    val query = String(packet.data, 0, packet.length, Charsets.US_ASCII)
                    val nonce = query.removePrefix(queryPrefix)
                    if (!query.startsWith(queryPrefix) || !noncePattern.matches(nonce)) continue
                    val reply = (replyPrefix + nonce).toByteArray(Charsets.US_ASCII)
                    socket.send(DatagramPacket(reply, reply.size, packet.address, packet.port))
                }
            } catch (_: java.io.IOException) {
                // Closing the socket switches roles and unblocks receive.
            } finally {
                socket.close()
                wifi?.release()
            }
        }, "nemesis-settings-discovery").apply { isDaemon = true; start() }
    }

    private fun searchBroadcast() {
        val targets = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().filter { it.isUp && !it.isLoopback }
            .flatMap { it.interfaceAddresses }.mapNotNull { it.broadcast }.distinct()
        if (targets.isEmpty()) return
        val now = SystemClock.elapsedRealtime()
        broadcastHosts.entries.removeIf { now - it.value >= 45_000 }
        val nonce = UUID.randomUUID().toString()
        val query = (queryPrefix + nonce).toByteArray(Charsets.US_ASCII)
        var changed = false
        DatagramSocket().use { socket ->
            socket.broadcast = true
            targets.forEach { runCatching { socket.send(DatagramPacket(query, query.size, it, port)) } }
            val expires = now + 1200
            val packet = DatagramPacket(ByteArray(96), 96)
            while (SystemClock.elapsedRealtime() < expires && broadcastHosts.size < 12) {
                socket.soTimeout = (expires - SystemClock.elapsedRealtime()).coerceAtLeast(1).toInt()
                packet.length = packet.data.size
                try { socket.receive(packet) } catch (_: SocketTimeoutException) { break }
                val message = String(packet.data, 0, packet.length, Charsets.US_ASCII)
                if (packet.address !is Inet4Address || !packet.address.isSiteLocalAddress || packet.port != port || message != replyPrefix + nonce) continue
                val address = packet.address.hostAddress ?: continue
                if (broadcastHosts.put(address, now) == null) changed = true
            }
        }
        if (changed) onFound()
    }

    private fun resolveNext() {
        if (resolving) return
        val service = pending.removeFirstOrNull() ?: return
        val session = generation
        resolving = true
        fun resolved(info: NsdServiceInfo?) = worker.execute {
            val address = info?.takeIf { it.port == port }?.let {
                val addresses = if (Build.VERSION.SDK_INT >= 34) it.hostAddresses.ifEmpty { listOfNotNull(it.host) } else listOfNotNull(it.host)
                addresses.filterIsInstance<Inet4Address>().firstOrNull()?.hostAddress
            }
            if (session == generation && service.serviceName in visible && address != null) {
                hosts[service.serviceName] = address
                onFound()
            }
            resolving = false
            resolveNext()
        }
        runCatching {
            nsd.resolveService(service, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, code: Int) = resolved(null)
                override fun onServiceResolved(info: NsdServiceInfo) = resolved(info)
            })
        }.onFailure { resolved(null) }
    }
}
