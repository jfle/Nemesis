package gr.fletouris.stremioffline

import gr.fletouris.nemesis.core.ServerProfile
import okhttp3.OkHttpClient
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/**
 * Self-signed certificates for a Nemesis Server reached over the internet (DynDNS name or public IP). The user confirms
 * the certificate's fingerprint once; from then on only that exact certificate is accepted for that host and port, and
 * a changed certificate is refused. Other hosts keep the normal system trust. Plain HTTP is never used off the LAN.
 */
object CertPins {
    data class Seen(val fingerprint: String, val subject: String, val notAfter: Long)

    fun fingerprint(cert: X509Certificate): String =
        MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString(":") { "%02X".format(it) }

    private class PinnedTrust(private val pin: String) : X509TrustManager {
        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
            if (chain.isEmpty() || fingerprint(chain[0]) != pin) throw CertificateException("The server's certificate changed.")
        }
        override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) = throw CertificateException("Not used")
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    /** Uses the pinned certificate for [url]'s host and port, when the user pinned one. */
    fun apply(builder: OkHttpClient.Builder, url: String, pins: Map<String, String>) {
        if (!url.startsWith("https://", true)) return
        val key = ServerProfile.hostKey(url) ?: return
        val pin = pins[key] ?: return
        val host = key.substringBeforeLast(':')
        val trust = PinnedTrust(pin)
        val ctx = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
        // The exact certificate is checked above, so its name need not match (self-signed certificates for an IP).
        builder.sslSocketFactory(ctx.socketFactory, trust).hostnameVerifier { h, _ -> h.equals(host, true) }
    }

    /** Fetches the certificate [url] presents, without sending any request. */
    fun inspect(url: String): Seen? = runCatching {
        val u = java.net.URI(url)
        val host = u.host ?: return null
        val port = if (u.port > 0) u.port else 443
        var chain: Array<out X509Certificate> = emptyArray()
        val capture = object : X509TrustManager {
            override fun checkServerTrusted(c: Array<out X509Certificate>, authType: String) { chain = c }
            override fun checkClientTrusted(c: Array<out X509Certificate>, authType: String) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val ctx = SSLContext.getInstance("TLS").apply { init(null, arrayOf(capture), null) }
        java.net.Socket().use { s ->
            s.connect(java.net.InetSocketAddress(host, port), 5_000)
            s.soTimeout = 5_000
            // Layered with the host name, so the server sees SNI.
            (ctx.socketFactory.createSocket(s, host, port, true) as SSLSocket).use { it.startHandshake() }
        }
        val leaf = chain.firstOrNull() ?: return null
        Seen(fingerprint(leaf), leaf.subjectX500Principal.name, leaf.notAfter.time)
    }.getOrNull()
}
