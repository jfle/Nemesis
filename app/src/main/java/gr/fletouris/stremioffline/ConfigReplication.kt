package gr.fletouris.stremioffline

import fi.iki.elonen.NanoHTTPD
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.net.NetworkInterface
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Separate LAN listener. A paired follower proves possession of the key and receives an authenticated snapshot. */
internal object ConfigReplication {
    private const val PORT = 7702
    private const val MAX_REPLY = 256 * 1024
    private val random = SecureRandom()
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()
    private val settings by lazy { Core.app.getSharedPreferences("config-replication", 0) }
    private val http = OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).followRedirects(false)
        .callTimeout(8, TimeUnit.SECONDS).build()
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    @Volatile private var listener: NanoHTTPD? = null
    private var lastApplied: String? = null
    private var lastStatus = ""

    fun start() {
        scheduler.execute { runCatching { updateListener() } }
        scheduler.scheduleWithFixedDelay({
            if (settings.getString("mode", "") == "follower") runCatching { pull() }
        }, 1, 5, TimeUnit.MINUTES)
    }

    private fun fresh(size: Int) = ByteArray(size).also(random::nextBytes)
    private fun code(key: String) = decoder.decode(key).also { require(it.size == 32) { "Enter the complete pairing key." } }
    private fun currentKey(): ByteArray = code(Vault.open(settings.getString("sealedKey", "").orEmpty()))

    private fun sign(key: ByteArray, context: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(key, "HmacSHA256"))
        doFinal(context)
    }

    private fun crypt(mode: Int, key: ByteArray, challenge: String, iv: ByteArray, bytes: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(mode, SecretKeySpec(sign(key, "Nemesis configuration v1".toByteArray()), "AES"), GCMParameterSpec(128, iv))
            updateAAD(challenge.toByteArray())
            doFinal(bytes)
        }

    private fun proof(key: ByteArray, challenge: String) = sign(key, "Nemesis configuration request v1:$challenge".toByteArray())

    private fun privateAddress(value: String): Boolean {
        val parts = value.split('.').map { it.toIntOrNull() }
        return parts.size == 4 && parts.none { it == null || it !in 0..255 } &&
            (parts[0] == 10 || parts[0] == 172 && parts[1] in 16..31 || parts[0] == 192 && parts[1] == 168)
    }

    @Synchronized fun status(includeKey: Boolean = false): JSONObject {
        val mode = settings.getString("mode", "off")
        val addresses = runCatching {
            Collections.list(NetworkInterface.getNetworkInterfaces()).flatMap { Collections.list(it.inetAddresses) }
                .mapNotNull(InetAddress::getHostAddress).filter(::privateAddress).distinct()
        }.getOrDefault(emptyList())
        return JSONObject().put("mode", mode).put("addresses", JSONArray(addresses))
            .put("server", settings.getString("server", "")).put("status", lastStatus)
            .apply { if (mode == "master" && includeKey) put("pairingKey", encoder.encodeToString(currentKey())) }
    }

    @Synchronized fun configure(body: JSONObject): JSONObject {
        val mode = body.optString("mode")
        require(mode in setOf("off", "master", "follower"))
        val oldMode = settings.getString("mode", "off")
        val edit = settings.edit().putString("mode", mode)
        when (mode) {
            "master" -> if (oldMode != "master" || body.optBoolean("rotate")) {
                edit.putString("sealedKey", Vault.seal(encoder.encodeToString(fresh(32))))
            }
            "follower" -> {
                val host = body.optString("server").trim()
                require(privateAddress(host)) { "Enter the Config Master’s private IPv4 address." }
                val entered = body.optString("pairingKey").trim()
                if (entered.isNotEmpty()) {
                    edit.putString("sealedKey", Vault.seal(encoder.encodeToString(code(entered))))
                } else require(oldMode == "follower") { "Enter the Config Master’s pairing key." }
                edit.putString("server", host)
            }
            else -> edit.remove("server").remove("sealedKey")
        }
        edit.commit()
        lastApplied = null
        lastStatus = ""
        updateListener()
        if (mode == "follower") pull()
        return status(includeKey = true)
    }

    @Synchronized private fun updateListener() {
        if (settings.getString("mode", "off") != "master") {
            listener?.stop()
            listener = null
            return
        }
        if (listener?.isAlive == true) return
        listener = object : NanoHTTPD("0.0.0.0", PORT) {
            override fun serve(session: IHTTPSession): Response {
                val reply = runCatching {
                    require(session.method == Method.GET && session.uri == "/config" && privateAddress(session.remoteIpAddress))
                    val challenge = requireNotNull(session.headers["x-nemesis-challenge"])
                    require(challenge.length == 22 && decoder.decode(challenge).size == 16)
                    val key = currentKey()
                    val claimed = decoder.decode(requireNotNull(session.headers["x-nemesis-proof"]))
                    require(MessageDigest.isEqual(proof(key, challenge), claimed))
                    val snapshot = JSONObject().put("schema", 1).put("settings", Core.cfg.sharedSnapshot())
                        .put("translation", Core.ai.store.sharedSnapshot()).toString().toByteArray()
                    val iv = fresh(12)
                    encoder.encodeToString(iv + crypt(Cipher.ENCRYPT_MODE, key, challenge, iv, snapshot))
                }.getOrNull()
                return if (reply == null) newFixedLengthResponse(Response.Status.FORBIDDEN, "text/plain", "Pairing required")
                else newFixedLengthResponse(Response.Status.OK, "text/plain", reply).apply { addHeader("Cache-Control", "no-store") }
            }
        }.also { it.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true) }
    }

    @Synchronized fun pull(): JSONObject {
        require(settings.getString("mode", "") == "follower") { "Choose Follow a Config Master first." }
        val result = runCatching {
            val host = settings.getString("server", "").orEmpty()
            require(privateAddress(host))
            val key = currentKey()
            val challenge = encoder.encodeToString(fresh(16))
            val request = Request.Builder().url("http://$host:$PORT/config")
                .header("X-Nemesis-Challenge", challenge).header("X-Nemesis-Proof", encoder.encodeToString(proof(key, challenge)))
                .build()
            val encrypted = http.newCall(request).execute().use { response ->
                require(response.isSuccessful) { "The Config Master rejected the pairing key." }
                val source = requireNotNull(response.body).source()
                require(!source.request(MAX_REPLY.toLong())) { "The Config Master settings are too large." }
                decoder.decode(source.readUtf8())
            }
            require(encrypted.size > 28)
            val raw = crypt(Cipher.DECRYPT_MODE, key, challenge, encrypted.copyOfRange(0, 12), encrypted.copyOfRange(12, encrypted.size))
            val digest = encoder.encodeToString(MessageDigest.getInstance("SHA-256").digest(raw))
            if (digest != lastApplied) {
                val snapshot = JSONObject(raw.toString(Charsets.UTF_8))
                require(snapshot.optInt("schema") == 1) { "The Config Master uses a different settings version." }
                val config = snapshot.getJSONObject("settings")
                val translation = snapshot.getJSONObject("translation")
                val oldAccount = Core.cfg.stremioAuthKey
                Core.cfg.applySharedSnapshot(config)
                Core.ai.store.applySharedSnapshot(translation)
                if (Core.cfg.stremioAuthKey != oldAccount) Core.history.clear()
                Core.library.invalidate()
                EpisodeAlerts.schedule(Core.app, Core.cfg.episodeAlerts)
                HomeAssistant.refreshDiscovery()
                lastApplied = digest
            }
        }
        lastStatus = if (result.isSuccess) "Settings synchronized" else "Could not synchronize. Check the IP and pairing key."
        return status().put("ok", result.isSuccess)
    }
}
