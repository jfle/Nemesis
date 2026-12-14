package gr.fletouris.nemesis

import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.net.Inet4Address
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Finds Home Assistant on the home network the way its own apps do (mDNS `_home-assistant._tcp`), so the AtlasMedia
 * Server add-on on it can be offered without typing an address. The add-on answers on the same host, port 8787.
 */
internal object ServerFinder {
    private const val TYPE = "_home-assistant._tcp."
    const val ADDON_PORT = 8787

    /** Home Assistant hosts seen within [timeoutMs], as IPv4 addresses. */
    fun homeAssistantHosts(timeoutMs: Long = 3_500): List<String> {
        val nsd = Core.app.getSystemService(NsdManager::class.java) ?: return emptyList()
        val found = ConcurrentLinkedQueue<NsdServiceInfo>()
        val hosts = linkedSetOf<String>()
        val done = CountDownLatch(1)
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, code: Int) { done.countDown() }
            override fun onStopDiscoveryFailed(type: String, code: Int) = Unit
            override fun onServiceFound(info: NsdServiceInfo) { if (found.size < 6) found += info }
            override fun onServiceLost(info: NsdServiceInfo) = Unit
        }
        if (runCatching { nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }.isFailure) return emptyList()
        try {
            done.await(timeoutMs, TimeUnit.MILLISECONDS)
        } finally {
            runCatching { nsd.stopServiceDiscovery(listener) }
        }
        // One resolve at a time: older Android versions refuse a second while one is running.
        for (info in found) {
            val resolved = CountDownLatch(1)
            @Suppress("DEPRECATION")
            runCatching {
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(i: NsdServiceInfo, code: Int) { resolved.countDown() }
                    override fun onServiceResolved(i: NsdServiceInfo) {
                        (i.host as? Inet4Address)?.takeIf { it.isSiteLocalAddress }?.hostAddress?.let { synchronized(hosts) { hosts += it } }
                        resolved.countDown()
                    }
                })
            }.onFailure { resolved.countDown() }
            resolved.await(2_000, TimeUnit.MILLISECONDS)
        }
        return synchronized(hosts) { hosts.toList() }
    }
}
