package gr.fletouris.nemesis

import fi.iki.elonen.NanoHTTPD
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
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
        .connectTimeout(1500, TimeUnit.MILLISECONDS).callTimeout(8, TimeUnit.SECONDS).build()
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private val discovery = SettingsDiscovery(PORT) {
        scheduler.execute { if (settings.getString("mode", "") == "follower") runCatching { pull() } }
    }
    @Volatile private var listener: NanoHTTPD? = null
    private var lastApplied: String? = null
    private var lastStatus = ""
    /** Called after replicated settings change, so the foreground UI can apply them at once. */
    @Volatile var onApplied: (() -> Unit)? = null

    fun start() {
        scheduler.execute { runCatching { updateListener() } }
        scheduler.scheduleWithFixedDelay({
            runCatching {
                when (settings.getString("mode", "off")) {
                    "master" -> SettingsBackups.saveServer()
                    "follower" -> pull()
                }
            }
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
            .put("server", settings.getString("activeServer", settings.getString("server", ""))).put("status", lastStatus)
            .put("preferredServer", settings.getString("server", ""))
            .put("discovered", JSONArray(discovery.addresses().filter(::privateAddress)))
            .put("deviceBackups", settings.getBoolean("deviceBackups", false))
            .apply {
                if (mode == "master") {
                    put("backupFolder", SettingsBackups.directory.absolutePath)
                    put("serverBackup", SettingsBackups.serverBackupExists)
                    put("clientBackups", SettingsBackups.clientCount)
                }
            }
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
                require(host.isEmpty() || privateAddress(host)) { "Enter the Config Master’s private IPv4 address." }
                val entered = body.optString("pairingKey").trim()
                if (entered.isNotEmpty()) {
                    val normalized = encoder.encodeToString(code(entered))
                    if (normalized != Vault.open(settings.getString("sealedKey", "").orEmpty())) {
                        edit.remove("deviceBackups").remove("activeServer")
                        edit.putString("sealedKey", Vault.seal(normalized))
                    }
                } else require(oldMode == "follower") { "Enter the Config Master’s pairing key." }
                if (host != settings.getString("server", "")) edit.remove("activeServer")
                edit.putString("server", host)
            }
            else -> edit.remove("server").remove("sealedKey").remove("deviceBackups").remove("activeServer")
        }
        check(edit.commit())
        lastApplied = null
        lastStatus = ""
        updateListener()
        if (mode == "follower") pull()
        return status(includeKey = true)
    }

    @Synchronized private fun updateListener() {
        val mode = settings.getString("mode", "off").orEmpty()
        if (mode != "master") {
            listener?.stop()
            listener = null
            discovery.setMode(mode)
            return
        }
        SettingsBackups.saveServer()
        discovery.setMode(mode)
        if (listener?.isAlive == true) return
        listener = object : NanoHTTPD("0.0.0.0", PORT) {
            override fun serve(session: IHTTPSession): Response {
                val reply = runCatching {
                    require(privateAddress(session.remoteIpAddress))
                    val key = currentKey()
                    val challenge = requireNotNull(session.headers["x-nemesis-challenge"])
                    require(challenge.length == 22 && decoder.decode(challenge).size == 16)
                    if (session.method == Method.GET && session.uri == "/backup") {
                        val context = "$challenge:GET:/backup"
                        verifyProof(session, key, context)
                        return@runCatching seal(key, "$context:response", JSONObject().put("serverId", SettingsBackups.id))
                    }
                    if (session.uri.startsWith("/backup/")) return@runCatching serveBackup(session, key, challenge)
                    require(session.method == Method.GET && session.uri == "/config")
                    verifyProof(session, key, challenge)
                    val snapshot = JSONObject().put("schema", 1)
                        .put("settings", Core.cfg.sharedSnapshot()).put("translation", JSONObject())
                    seal(key, challenge, snapshot)
                }.getOrNull()
                return if (reply == null) newFixedLengthResponse(Response.Status.FORBIDDEN, "text/plain", "Pairing required")
                else newFixedLengthResponse(Response.Status.OK, "text/plain", reply).apply { addHeader("Cache-Control", "no-store") }
            }
        }.also { it.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true) }
    }

    private fun verifyProof(session: NanoHTTPD.IHTTPSession, key: ByteArray, context: String) {
        val claimed = decoder.decode(requireNotNull(session.headers["x-nemesis-proof"]))
        require(MessageDigest.isEqual(proof(key, context), claimed))
    }

    private fun seal(key: ByteArray, context: String, data: JSONObject): String {
        val iv = fresh(12)
        return encoder.encodeToString(iv + crypt(Cipher.ENCRYPT_MODE, key, context, iv, data.toString().toByteArray(Charsets.UTF_8)))
    }

    private fun open(key: ByteArray, context: String, body: String, limit: Int): ByteArray {
        require(body.length <= limit)
        val encrypted = decoder.decode(body)
        require(encrypted.size > 28)
        return crypt(Cipher.DECRYPT_MODE, key, context, encrypted.copyOfRange(0, 12), encrypted.copyOfRange(12, encrypted.size))
    }

    private fun serveBackup(session: NanoHTTPD.IHTTPSession, key: ByteArray, challenge: String): String {
        require(session.method == NanoHTTPD.Method.GET || session.method == NanoHTTPD.Method.POST)
        val context = "$challenge:${session.method}:${session.uri}"
        verifyProof(session, key, context)
        val body = if (session.method == NanoHTTPD.Method.POST) {
            val length = session.headers["content-length"]?.toIntOrNull() ?: 0
            require(length in 1..SettingsBackups.MAX_MESSAGE)
            val bytes = ByteArray(length)
            java.io.DataInputStream(session.inputStream).readFully(bytes)
            JSONObject(open(key, "$context:request", bytes.toString(Charsets.UTF_8), SettingsBackups.MAX_MESSAGE).toString(Charsets.UTF_8))
        } else null
        return seal(key, "$context:response", SettingsBackups.serve(session.uri.removePrefix("/backup/"), body))
    }

    @Synchronized fun pull(restore: Boolean = false, download: Boolean = false): JSONObject {
        require(settings.getString("mode", "") == "follower") { "Choose Follow a Config Master first." }
        val result = runCatching {
            val key = currentKey()
            val manual = settings.getString("server", "").orEmpty()
            val candidates = (listOf(manual, settings.getString("activeServer", "").orEmpty()) + discovery.addresses())
                .distinct().filter(::privateAddress)
            for (host in candidates) {
                if (download) {
                    if (manual.isNotEmpty() && host != manual) continue
                    val raw = runCatching { request(host, "/config", key, MAX_REPLY) }.getOrNull() ?: continue
                    applySharedSettings(raw, force = true)
                    check(settings.edit().putString("activeServer", host).commit())
                    return@runCatching "Latest settings downloaded from $host"
                }
                val server = runCatching {
                    JSONObject(request(host, "/backup", key, 4096).toString(Charsets.UTF_8)).getString("serverId")
                }.getOrNull()
                val v2 = server != null
                val status = if (v2) {
                    val backupStatus = SettingsBackups.synchronize(requireNotNull(server), restore) { data ->
                        val path = "/backup/${SettingsBackups.id}"
                        JSONObject(request(host, path, key, SettingsBackups.MAX_MESSAGE, data).toString(Charsets.UTF_8))
                    }
                    // Every sync also applies the master's shared settings (the backup only covers this device's own archive).
                    val raw = runCatching { request(host, "/config", key, MAX_REPLY) }.getOrNull()
                    if (raw != null) { applySharedSettings(raw); "Settings synchronized" } else backupStatus
                } else {
                    if (host != manual || restore || settings.getBoolean("deviceBackups", false)) continue
                    val raw = runCatching { request(host, "/config", key, MAX_REPLY) }.getOrNull() ?: continue
                    applySharedSettings(raw)
                    "Settings synchronized"
                }
                check(settings.edit().putString("activeServer", host).putBoolean("deviceBackups", v2).commit())
                return@runCatching status
            }
            error(if (candidates.isEmpty()) "Looking for a Config Master on the local network." else "Could not synchronize. Check that the Config Master is online and the pairing key is correct.")
        }
        val safeErrors = setOf("The server has no backup for this device.", "The backup changed during sync. Try again.",
            "The server backup folder has reached its device limit.", "Settings exceed the backup size limit.",
            "Looking for a Config Master on the local network.", "Could not synchronize. Check that the Config Master is online and the pairing key is correct.")
        lastStatus = result.getOrElse { it.message?.takeIf(safeErrors::contains) ?: "Device settings sync failed. Try again." }
        return status().put("ok", result.isSuccess)
    }

    private fun request(host: String, path: String, key: ByteArray, limit: Int, data: JSONObject? = null): ByteArray {
        val challenge = encoder.encodeToString(fresh(16))
        val method = if (data == null) "GET" else "POST"
        val context = if (path == "/config") challenge else "$challenge:$method:$path"
        val builder = Request.Builder().url("http://$host:$PORT$path")
            .header("X-Nemesis-Challenge", challenge).header("X-Nemesis-Proof", encoder.encodeToString(proof(key, context)))
        if (data != null) builder.post(seal(key, "$context:request", data).toRequestBody("text/plain".toMediaType()))
        val body = http.newCall(builder.build()).execute().use { response ->
            require(response.isSuccessful)
            val source = requireNotNull(response.body).source()
            val buffer = Buffer()
            while (buffer.size <= limit) {
                if (source.read(buffer, (limit + 1L) - buffer.size) == -1L) break
            }
            require(buffer.size <= limit)
            buffer.readUtf8()
        }
        return open(key, if (path == "/config") context else "$context:response", body, limit)
    }

    private fun applySharedSettings(raw: ByteArray, force: Boolean = false) {
        val snapshot = JSONObject(raw.toString(Charsets.UTF_8))
        require(snapshot.getInt("schema") == 1)
        val config = snapshot.getJSONObject("settings")
        val digest = SettingsBackups.digest(raw)
        if (force || digest != lastApplied) {
            val remoteKeysBefore = Core.cfg.remoteKeys
            val remoteEnabledBefore = Core.cfg.remoteKeysEnabled
            Core.cfg.applySharedSnapshot(config)
            Core.library.invalidate()
            EpisodeAlerts.schedule(Core.app, Core.cfg.episodeAlerts)
            HomeAssistant.refreshDiscovery()
            if (!Core.cfg.remoteKeysEnabled) {
                if (remoteEnabledBefore) RemoteWatcher.disableSelfForUser()
            } else if (!remoteEnabledBefore) {
                RemoteKeys.startupCheck(Core.app)
            } else if (remoteKeysBefore != Core.cfg.remoteKeys) {
                RemoteKeys.onForeground(Core.app)
            }
            lastApplied = digest
            onApplied?.invoke()
        }
    }
}
