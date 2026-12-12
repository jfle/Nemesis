package gr.fletouris.stremioffline

import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.AfterClass
import org.junit.Assert.*
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.security.KeyStore
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket

/** Remote access (6.0.2): DynDNS names and public IPs over HTTPS, with a pinned self-signed certificate. */
class RemoteServerTest {
    companion object {
        private lateinit var server: SSLServerSocket
        private lateinit var fingerprint: String
        private var port = 0
        @Volatile private var running = true

        /** A tiny HTTPS server with a freshly generated self-signed certificate (keytool from the JDK). */
        @BeforeClass @JvmStatic fun start() {
            val dir = File(System.getProperty("java.io.tmpdir"), "nemesis-tls-${System.nanoTime()}").apply { mkdirs() }
            val ks = File(dir, "server.p12")
            val keytool = File(System.getProperty("java.home"), "bin/keytool").takeIf { it.exists() }?.path ?: "keytool"
            val p = ProcessBuilder(keytool, "-genkeypair", "-alias", "s", "-keyalg", "RSA", "-keysize", "2048", "-validity", "30",
                "-dname", "CN=nemesis", "-ext", "SAN=ip:127.0.0.1", "-storetype", "PKCS12", "-keystore", ks.path,
                "-storepass", "secret", "-keypass", "secret").redirectErrorStream(true).start()
            p.inputStream.readBytes(); assertEquals(0, p.waitFor())
            val store = KeyStore.getInstance("PKCS12").apply { ks.inputStream().use { load(it, "secret".toCharArray()) } }
            fingerprint = CertPins.fingerprint(store.getCertificate("s") as X509Certificate)
            val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, "secret".toCharArray()) }
            val ctx = SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }
            server = ctx.serverSocketFactory.createServerSocket(0) as SSLServerSocket
            port = server.localPort
            Thread {
                while (running) runCatching {
                    server.accept().use { s ->
                        val reader = s.getInputStream().bufferedReader()
                        while (reader.readLine()?.isNotEmpty() == true) Unit
                        val body = """{"status":"ok"}"""
                        s.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray())
                    }
                }
            }.apply { isDaemon = true }.start()
        }

        @AfterClass @JvmStatic fun stop() { running = false; runCatching { server.close() } }
    }

    private val url get() = "https://127.0.0.1:$port"
    private fun get(pins: Map<String, String>): Int {
        val b = OkHttpClient.Builder()
        CertPins.apply(b, url, pins)
        return b.build().newCall(Request.Builder().url("$url/health").build()).execute().use { it.code }
    }

    @Test fun inspectReadsTheCertificateFingerprint() {
        val seen = CertPins.inspect(url)!!
        assertEquals(fingerprint, seen.fingerprint)
        assertTrue(seen.subject.contains("CN=nemesis"))
        assertTrue(Regex("^([0-9A-F]{2}:){31}[0-9A-F]{2}$").matches(seen.fingerprint))
    }

    @Test fun selfSignedIsRefusedWithoutAPin() {
        assertThrows(javax.net.ssl.SSLException::class.java) { get(emptyMap()) }
    }

    @Test fun pinnedCertificateIsAccepted() {
        assertEquals(200, get(mapOf("127.0.0.1:$port" to fingerprint)))
    }

    @Test fun aDifferentCertificateIsRefused() {
        val wrong = fingerprint.replaceRange(0, 2, if (fingerprint.startsWith("00")) "11" else "00")
        assertThrows(javax.net.ssl.SSLException::class.java) { get(mapOf("127.0.0.1:$port" to wrong)) }
    }

    @Test fun aPinOnlyAppliesToItsOwnHostAndPort() {
        assertThrows(javax.net.ssl.SSLException::class.java) { get(mapOf("127.0.0.1:${port + 1}" to fingerprint)) }
    }

    @Test fun remoteAddressesNeedHttps() {
        assertEquals("https://home.dyndns.org:8443", NemesisAccount.normalize("home.dyndns.org:8443"))
        assertEquals("https://203.0.113.7:8443", NemesisAccount.normalize("203.0.113.7:8443/"))
        assertEquals("http://192.168.1.20:8787", NemesisAccount.normalize("192.168.1.20"))
        val e = assertThrows(ApiError::class.java) { NemesisAccount.normalize("http://203.0.113.7:8787") }
        assertTrue(e.message!!.contains("https"))
    }
}
