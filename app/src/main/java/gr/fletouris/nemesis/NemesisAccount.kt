package gr.fletouris.nemesis

import android.content.Context
import gr.fletouris.nemesis.core.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** OkHttp implementation of the core HTTP port. Cleartext only reaches private (LAN) addresses. */
class OkHttpTransport(private val base: OkHttpClient, private val ua: String,
                      private val pins: () -> Map<String, String> = { emptyMap() }) : HttpTransport {
    override fun execute(request: HttpRequest): HttpResponse {
        if (request.url.startsWith("http://", true) && !EndpointSelector.isPrivate(request.url))
            throw IOException("Plain HTTP is only used on the local network. Use the server's HTTPS address.")
        val client = base.newBuilder().callTimeout(request.timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            .connectTimeout(minOf(request.timeoutMs.toLong(), 3_000), TimeUnit.MILLISECONDS)
            .also { CertPins.apply(it, request.url, pins()) }.build()
        val body = request.body?.toRequestBody("application/json".toMediaType())
        val builder = Request.Builder().url(request.url).header("User-Agent", ua)
        request.headers.forEach { (k, v) -> builder.header(k, v) }
        builder.method(request.method, body ?: if (request.method in setOf("POST", "PUT", "PATCH")) ByteArray(0).toRequestBody() else null)
        client.newCall(builder.build()).execute().use { r ->
            return HttpResponse(r.code, r.headers.toMultimap().mapKeys { it.key.lowercase() }.mapValues { it.value.firstOrNull().orEmpty() },
                r.body?.string().orEmpty())
        }
    }
}

/** Server-Sent Events over OkHttp for the change feed. Same cleartext rule as [OkHttpTransport]. */
class OkHttpStreamTransport(private val base: OkHttpClient, private val ua: String,
                            private val pins: () -> Map<String, String> = { emptyMap() }) : StreamTransport {
    @Volatile private var call: okhttp3.Call? = null
    override fun stream(request: HttpRequest, onLine: (String) -> Boolean): Int {
        if (request.url.startsWith("http://", true) && !EndpointSelector.isPrivate(request.url))
            throw IOException("Plain HTTP is only used on the local network.")
        // The server sends a heartbeat every 25 s: a silent minute means the connection is gone.
        val client = base.newBuilder().callTimeout(0, TimeUnit.MILLISECONDS).readTimeout(70, TimeUnit.SECONDS)
            .connectTimeout(10, TimeUnit.SECONDS).also { CertPins.apply(it, request.url, pins()) }.build()
        val builder = Request.Builder().url(request.url).header("User-Agent", ua)
        request.headers.forEach { (k, v) -> builder.header(k, v) }
        val c = client.newCall(builder.get().build()).also { call = it }
        try {
            c.execute().use { r ->
                if (!r.isSuccessful) return r.code
                val source = r.body?.source() ?: return r.code
                while (true) {
                    val line = source.readUtf8Line() ?: break
                    if (!onLine(line)) break
                }
                return r.code
            }
        } finally { if (call === c) call = null }
    }
    override fun cancel() { call?.cancel() }
}

/**
 * Device-local storage under no-backup files: never part of Config Master replication, settings backups or
 * Android backup. Values marked secret are sealed with a key that lives in the Android Keystore.
 */
class LocalStore(private val dir: File, private val secret: Set<String>) : KeyValueStore {
    init { dir.mkdirs() }
    private fun file(name: String) = File(dir, name.replace(Regex("[^A-Za-z0-9_.-]"), "_"))
    override fun read(name: String): String? = runCatching {
        val f = file(name); if (!f.isFile) return null
        val text = f.readText()
        if (isSecret(name)) Vault.open(text).ifEmpty { null } else text
    }.getOrNull()
    override fun write(name: String, value: String?) {
        val f = file(name)
        if (value == null) { f.delete(); return }
        U.writeAtomic(f, if (isSecret(name)) Vault.seal(value) else value)
    }
    private fun isSecret(name: String) = secret.any { name == it || name.startsWith("$it:") }
}

class KeystoreTokenStore(private val kv: KeyValueStore) : TokenStore {
    private fun name(k: SessionKey) = "session:${k.instanceId}:${k.profileId}"
    // Library/episode rendering needs identity hundreds of times, never the token itself.
    // Cache only the verified session key. All credential reads still use the keystore.
    @Volatile private var present: SessionKey? = null
    fun contains(key: SessionKey): Boolean = present == key || synchronized(this) {
        if (present == key) true
        else if (load(key) == null) false
        else { present = key; true }
    }
    @Synchronized override fun load(key: SessionKey): StoredSession? = kv.read(name(key))?.let { runCatching {
        val j = JSONObject(it)
        StoredSession(key, j.getString("a"), j.getString("r"), j.getLong("at"), j.getLong("ttl"),
            if (j.isNull("rexp")) null else j.getLong("rexp"), j.str("name"))
    }.getOrNull() }
    @Synchronized override fun save(session: StoredSession) {
        kv.write(name(session.key), JSONObject().put("a", session.accessToken)
        .put("r", session.refreshToken).put("at", session.accessIssuedAtMs).put("ttl", session.accessTtlMs)
        .put("rexp", session.refreshExpiresAtMs ?: JSONObject.NULL).put("name", session.profileName ?: JSONObject.NULL).toString())
        present = session.key
    }
    @Synchronized override fun clear(key: SessionKey) {
        if (present == key) present = null
        kv.write(name(key), null)
    }
}

/**
 * The player's connection to its AtlasMedia Server: server profile, endpoint choice, device pairing and library sync.
 * The library account. Addon URLs, debrid keys and Home Assistant tokens never go to the server.
 */
class NemesisAccount(private val context: Context, private val client: AddonClient) {
    private val kv = LocalStore(File(context.noBackupFilesDir, "nemesis"), setOf("server", "session"))
    private val syncKv = LocalStore(File(context.noBackupFilesDir, "nemesis-sync"), emptySet())
    private val tokens = KeystoreTokenStore(kv)
    /** Certificates the user is confirming right now (before the server profile exists). */
    @Volatile private var pendingPins: Map<String, String> = emptyMap()
    private fun pins(): Map<String, String> = (profile?.pins.orEmpty()) + pendingPins
    private val transport = OkHttpTransport(client.http, client.ua, ::pins)
    private val selector = EndpointSelector(transport)
    @Volatile private var profile: ServerProfile? = kv.read("server")?.let { runCatching { ServerProfile.fromJson(Json.parseToJsonElement(it) as JsonObject) }.getOrNull() }
    @Volatile private var lastProbes: List<EndpointSelector.Probe> = emptyList()
    @Volatile private var pairing: Pair<PairingChallenge, Long>? = null
    @Volatile private var nextPollAt = 0L
    private val api = NemesisClient(transport, tokens, SystemClock, profile?.lastGood ?: profile?.baseUrls?.firstOrNull() ?: "http://invalid")
        .also { c -> profile?.let { p -> p.profileId?.let { c.key = SessionKey(p.instanceId, it) } } }
    private val sync = NemesisSync(api, syncKv, ::videoIds, ::titleMeta, SystemClock) { android.util.Log.i("NemesisSync", it) }
        .also { it.metadataConfigured = profile?.metadataConfigured == true }
    @Volatile private var connectedAt = 0L
    @Volatile private var uploadedLogSignature = ""
    private val features = NemesisFeatures(api, sync)
    private val feed = ChangeFeed(api, OkHttpStreamTransport(client.http, client.ua, ::pins), { onRemoteChange() },
        { android.util.Log.i("NemesisSync", it) })
    @Volatile private var changeListener: (() -> Boolean)? = null
    /** Bumped on every change the server reports; the web UI compares it to refetch what it shows. */
    @Volatile var changeSeq = 0L; private set

    /** Identity of the signed-in server profile ("instance:profile"); null when not paired. */
    val accountId: String? get() = profile?.let { p -> p.profileId?.takeIf { tokens.contains(SessionKey(p.instanceId, it)) }?.let { "${p.instanceId}:$it" } }
    val signedIn: Boolean get() = accountId != null
    val profileName: String? get() = profile?.profileName

    @Synchronized private fun saveProfile(p: ServerProfile?) {
        if (p?.instanceId != profile?.instanceId || p?.profileId != profile?.profileId) {
            Core.cfg.serverSource = null
            NativeControl.disconnect()
        }
        profile = p
        kv.write("server", p?.toJson()?.toString())
    }

    /** Picks the base URL for this session (last good, LAN, cloud, manual), at most once a minute unless forced. */
    @Synchronized fun connect(force: Boolean = false): String {
        val p = profile ?: throw ApiError(400, "Add your AtlasMedia Server first.")
        if (!force && System.currentTimeMillis() - connectedAt < 60_000) return api.baseUrl
        val probes = selector.race(EndpointSelector.ordered(p), p.instanceId)
        lastProbes = probes
        val win = probes.firstOrNull { it.ok } ?: throw ApiError(503, "Your AtlasMedia Server is not reachable on any of its addresses.")
        api.baseUrl = win.baseUrl
        connectedAt = System.currentTimeMillis()
        val meta = win.instance?.metadataConfigured ?: p.metadataConfigured
        sync.metadataConfigured = meta
        if (p.lastGood != win.baseUrl || p.metadataConfigured != meta) saveProfile(p.copy(lastGood = win.baseUrl, metadataConfigured = meta))
        if (signedIn && System.currentTimeMillis() - learnedAt > 3_600_000) Thread { runCatching { learnAddresses() } }.start()
        return win.baseUrl
    }

    /**
     * Adds a server address: home network (http://192.168.x.x:8787), Home Assistant Cloud, or a remote address such as
     * a DynDNS name or public IP (https only). The same server reached by another address keeps its pairing (keyed by
     * instanceId). When a remote address presents a certificate the system does not trust (self-signed), nothing is
     * saved: the answer carries the certificate's fingerprint, and the address is added only when it is sent back as
     * [trust] after the user compared it with the one the server shows. That exact certificate is then pinned.
     */
    @Synchronized fun addServer(raw: String, trust: String? = null): JSONObject {
        val url = normalize(raw)
        val key = ServerProfile.hostKey(url)
        val confirmed = trust?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        if (confirmed != null && key != null) {
            val seen = CertPins.inspect(url) ?: throw ApiError(503, "The server did not answer at this address.")
            if (seen.fingerprint != confirmed) throw ApiError(409, "The certificate changed while you were checking it. Try again.")
            pendingPins = mapOf(key to confirmed)
        }
        try {
            val probe = selector.probe(url, null)
            val info = probe.instance ?: run {
                if (probe.error == EndpointSelector.CERT_ERROR && confirmed == null && url.startsWith("https://")) {
                    val seen = CertPins.inspect(url) ?: throw ApiError(400, "This address did not complete a secure connection.")
                    return status().put("certificate", JSONObject().put("address", describe(url))
                        .put("fingerprint", seen.fingerprint).put("subject", seen.subject).put("expires", seen.notAfter))
                }
                throw ApiError(400, "No AtlasMedia Server answered at this address (${probe.error ?: "unknown error"}).")
            }
            val current = profile
            val pinned = if (confirmed != null && key != null) mapOf(key to confirmed) else emptyMap()
            val next = if (current != null && current.instanceId == info.instanceId)
                current.copy(baseUrls = (current.baseUrls + url).distinct(), lastGood = url, name = info.name,
                    metadataConfigured = info.metadataConfigured, pins = current.pins + pinned)
            else {
                if (current != null) signOut()
                ServerProfile(info.instanceId, info.name, listOf(url), url, null, null, info.metadataConfigured, pinned)
            }
            saveProfile(next)
            api.baseUrl = url; connectedAt = System.currentTimeMillis()
            return status()
        } finally { pendingPins = emptyMap() }
    }

    /**
     * Looks for the AtlasMedia Server add-on next to Home Assistant on this network. A server this player already uses
     * gets the found home address added by itself; any other is listed so it can be connected with one tap.
     */
    fun discover(): JSONObject {
        val found = JSONArray()
        for (host in ServerFinder.homeAssistantHosts()) {
            val url = "http://$host:${ServerFinder.ADDON_PORT}"
            val info = selector.probe(url, null).instance ?: continue
            val p = profile
            val known = p != null && p.instanceId == info.instanceId
            if (known && url !in p!!.baseUrls) synchronized(this) {
                profile?.let { cur -> saveProfile(cur.copy(baseUrls = (cur.baseUrls + url).distinct())) }
            }
            found.put(JSONObject().put("url", url).put("host", host).put("name", info.name).put("known", known))
        }
        return JSONObject().put("servers", found).put("status", status())
    }

    @Volatile private var learnedAt = 0L

    /**
     * Adds the remote (HTTPS) address the server reports for itself, with its certificate fingerprint, so a paired
     * player keeps working away from home without typing anything. The answer comes over the already trusted,
     * signed-in connection, so the reported certificate is pinned without asking again. Checked at most hourly.
     */
    fun learnAddresses(force: Boolean = false) {
        if (!signedIn || (!force && System.currentTimeMillis() - learnedAt < 3_600_000)) return
        learnedAt = System.currentTimeMillis()
        val remote = runCatching { org(api.call("GET", "/api/server/remote").json).optJSONObject("remote") }.getOrNull() ?: return
        val url = runCatching { normalize(remote.optString("url")) }.getOrNull()?.takeIf { it.startsWith("https://") } ?: return
        val pin = remote.optString("fingerprint").uppercase().takeIf { remote.optString("trust") == "pinned" && it.length > 60 }
        synchronized(this) {
            val p = profile ?: return
            if (url in p.baseUrls) return
            val key = ServerProfile.hostKey(url)
            saveProfile(p.copy(baseUrls = p.baseUrls + url, pins = if (pin != null && key != null) p.pins + (key to pin) else p.pins))
            android.util.Log.i("NemesisSync", "Added the server's remote address (${describe(url)})")
        }
    }

    /** Forgets a pinned certificate (for example after the server got a new one); the address asks again. */
    @Synchronized fun forgetCertificate(id: String): JSONObject {
        val p = profile ?: return status()
        val url = p.baseUrls.firstOrNull { it.hashCode().toString(16) == id } ?: return status()
        ServerProfile.hostKey(url)?.let { k -> saveProfile(p.copy(pins = p.pins - k)) }
        return status()
    }

    @Synchronized fun removeAddress(url: String): JSONObject {
        val p = profile ?: return status()
        val rest = p.baseUrls.filter { it != url }
        if (rest.isEmpty()) throw ApiError(400, "A server needs at least one address. Sign out to remove the server.")
        saveProfile(p.copy(baseUrls = rest, lastGood = p.lastGood.takeIf { it != url }))
        return status()
    }

    /** Starts pairing: the TV shows a QR code of the approval page and the code as text. */
    @Synchronized fun startPairing(): JSONObject {
        val p = profile ?: throw ApiError(400, "Add your AtlasMedia Server first.")
        connect(force = true)
        val challenge = try { Pairing(api, tokens).start(deviceName(), platform()) }
            catch (e: RateLimitedException) { throw ApiError(429, "Too many attempts. Try again in ${e.retryAfterSec} seconds.") }
            catch (e: NemesisException) { throw ApiError(502, e.message ?: "Pairing could not start.") }
            catch (e: IOException) { throw ApiError(503, "Your AtlasMedia Server is not reachable.") }
        pairing = challenge to System.currentTimeMillis()
        nextPollAt = System.currentTimeMillis() + challenge.intervalSec * 1000L
        return pairingJson(challenge).put("server", p.name)
    }

    private fun pairingJson(c: PairingChallenge) = JSONObject().put("userCode", c.userCode)
        .put("verificationUri", c.verificationUri).put("expiresAt", c.expiresAtMs).put("interval", c.intervalSec)
        .put("qr", runCatching { RemoteSetup.qrSvg(c.verificationUriComplete) }.getOrNull() ?: JSONObject.NULL)
        .put("link", c.verificationUriComplete)

    /** One poll, respecting the server's interval and 429 back-off. The UI may call it as often as it likes. */
    @Synchronized fun pollPairing(): JSONObject {
        val (challenge, _) = pairing ?: return JSONObject().put("state", "none")
        val p = profile ?: return JSONObject().put("state", "none")
        val now = System.currentTimeMillis()
        if (now >= challenge.expiresAtMs) { pairing = null; return JSONObject().put("state", "expired") }
        if (now < nextPollAt) return JSONObject().put("state", "pending").put("expiresAt", challenge.expiresAtMs)
        return try {
            when (val r = Pairing(api, tokens).poll(challenge, p.instanceId)) {
                is PairingPoll.Pending -> { nextPollAt = now + r.intervalSec * 1000L; JSONObject().put("state", "pending").put("expiresAt", challenge.expiresAtMs) }
                is PairingPoll.Approved -> {
                    pairing = null
                    // Show the profile that was granted, as the server sees it.
                    val me = runCatching { api.call("GET", "/api/auth/me").json }.getOrNull()
                    val name = (me?.get("profile") as? JsonObject)?.get("name")?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                        ?: r.session.profileName
                    sync.clear()
                    saveProfile(p.copy(profileId = r.session.key.profileId, profileName = name))
                    if (changeListener != null) feed.start()
                    Thread { runCatching { refreshSource() }; runCatching { learnAddresses(force = true) } }.start()
                    JSONObject().put("state", "approved").put("profile", name ?: JSONObject.NULL)
                }
            }
        } catch (e: RateLimitedException) {
            nextPollAt = now + e.retryAfterSec * 1000L
            JSONObject().put("state", "pending").put("expiresAt", challenge.expiresAtMs)
        } catch (e: PairingEndedException) {
            pairing = null; JSONObject().put("state", "expired")
        } catch (e: IOException) {
            nextPollAt = now + 5_000; JSONObject().put("state", "pending").put("offline", true).put("expiresAt", challenge.expiresAtMs)
        }
    }

    fun cancelPairing() { pairing = null }

    /** Signs out: revokes this device's session on the server (best effort) and forgets the local tokens and sync state. */
    @Synchronized fun signOut() {
        feed.stop()
        runCatching { if (signedIn) { connect(); api.logout() } }
        profile?.let { p -> p.profileId?.let { tokens.clear(SessionKey(p.instanceId, it)) } }
        api.key = null
        sync.clear()
        profile?.let { saveProfile(it.copy(profileId = null, profileName = null)) }
    }

    /** Forgets the server entirely. */
    @Synchronized fun forgetServer() { signOut(); saveProfile(null); lastProbes = emptyList() }

    /** True when the last library sync had to fall back to the device cache. */
    fun offline(): Boolean = sync.status().offline

    fun status(): JSONObject {
        val p = profile
        val s = sync.status()
        return JSONObject().put("configured", p != null).put("signedIn", signedIn).put("offline", s.offline)
            .put("server", p?.name ?: JSONObject.NULL).put("instanceId", p?.instanceId ?: JSONObject.NULL)
            .put("profile", p?.profileName ?: JSONObject.NULL).put("profileId", p?.profileId ?: JSONObject.NULL)
            // Addresses can hold an ingress capability token: only their kind and host are shown.
            .put("addresses", JSONArray(p?.baseUrls.orEmpty().map { url ->
                val probe = lastProbes.firstOrNull { it.baseUrl == url.trimEnd('/') }
                JSONObject().put("id", url.hashCode().toString(16)).put("label", describe(url)).put("current", url == api.baseUrl && p?.lastGood == url)
                    .put("kind", when { EndpointSelector.isPrivate(url) -> "lan"; url.contains("/api/hassio_ingress/") -> "cloud"; else -> "remote" })
                    .put("pinned", ServerProfile.hostKey(url)?.let { p?.pins?.containsKey(it) } == true)
                    .put("state", when { probe == null -> "untested"; probe.ok -> "ok"; else -> probe.error ?: "failed" })
            }))
            .put("pendingChanges", s.pending).put("lastError", s.lastError ?: JSONObject.NULL)
            .put("skippedTitles", s.skippedNoImdb).put("lastSync", if (s.lastPullMs > 0) s.lastPullMs else JSONObject.NULL)
            .put("pairing", pairing?.first?.let(::pairingJson) ?: JSONObject.NULL)
            .put("live", feed.isRunning).put("changeSeq", changeSeq)
    }

    /** Removes the address whose [status] id matches (so the UI never holds the full ingress URL). */
    fun removeAddressById(id: String): JSONObject =
        profile?.baseUrls?.firstOrNull { it.hashCode().toString(16) == id }?.let(::removeAddress) ?: status()

    /** Diagnostics for support: no tokens, no full addresses. */
    fun diagnostics(): JSONObject = status().apply { remove("pairing") }
        .put("probes", JSONArray(lastProbes.map { JSONObject().put("address", describe(it.baseUrl)).put("ok", it.ok).put("error", it.error ?: JSONObject.NULL) }))

    // ---------------------------------------------------------------- library (the old datastore calls)

    /** The library as libraryItem documents. */
    fun libraryItems(onLibrary: ((JSONArray) -> Unit)? = null): JSONArray {
        if (!signedIn) throw ApiError(400, "Pair this player with your AtlasMedia Server first.")
        try {
            // Offline: keep going so sync.pull can return the saved library cache.
            runCatching { connect() }
            val items = withFailover {
                if (onLibrary == null) sync.pull()
                else sync.pull { rows -> onLibrary(JSONArray(rows.joinToString(",", "[", "]"))) }
            }
            return JSONArray(items.joinToString(",", "[", "]") { it.toString() })
        } catch (e: SessionDeadException) {
            signOutLocally()
            throw ApiError(401, "Your server session ended. Pair this player again.")
        } catch (e: NemesisException) {
            throw ApiError(502, e.message ?: "The server could not be read.")
        } catch (e: IOException) {
            throw ApiError(503, "Your AtlasMedia Server is not reachable.")
        }
    }

    /** Sends changed libraryItems. Network failures are queued and replayed later; never throws for them. */
    fun putLibraryItems(items: List<JSONObject>) {
        if (!signedIn || items.isEmpty()) return
        runCatching { connect() }
        sync.push(items.map { Json.parseToJsonElement(it.toString()) as JsonObject })
    }

    /** Sends queued changes (on app start, foreground and network return). */
    fun flushSoon() { if (signedIn) Thread { runCatching { connect(); sync.flush() } }.apply { name = "nemesis-flush" }.start() }

    private fun signOutLocally() {
        feed.stop()
        profile?.let { p -> p.profileId?.let { tokens.clear(SessionKey(p.instanceId, it)) } }
        api.key = null
        profile?.let { saveProfile(it.copy(profileId = null, profileName = null)) }
    }

    // ---------------------------------------------------------------- live updates

    /**
     * Follows the server's change feed while the player is on screen. [onChange] runs (debounced) after the server
     * reports a change and after every reconnect, on a background thread.
     */
    fun startLive(onChange: () -> Boolean) {
        changeListener = onChange
        liveWanted = true
        if (signedIn) Thread {
            runCatching { connect() }
            synchronized(liveLock) { if (signedIn && liveWanted) feed.restart() }
        }.apply { name = "nemesis-live" }.start()
    }

    private val liveLock = Any()
    @Volatile private var liveWanted = false

    fun stopLive() { liveWanted = false; synchronized(liveLock) { if (!liveWanted) feed.stop() } }

    /** False when the new state could not be fetched, so the feed asks again. */
    private fun onRemoteChange(): Boolean {
        changeSeq++
        runCatching { sync.flush() }
        return changeListener?.invoke() ?: true
    }

    // ---------------------------------------------------------------- ratings, favorites, Watchlist, notifications

    /** The address in use stopped answering (left home, router restarted): switch to another one and retry once. */
    private fun <T> withFailover(block: () -> T): T = try { block() } catch (e: IOException) {
        val before = api.baseUrl
        runCatching { connect(force = true) }
        if (api.baseUrl == before) throw e
        android.util.Log.i("NemesisSync", "switched to ${describe(api.baseUrl)}")
        block()
    }

    private fun <T> guard(retryOnConnectionFailure: Boolean = true, block: () -> T): T {
        if (!signedIn) throw ApiError(400, "Pair this player with your AtlasMedia Server first.")
        return try { connect(); if (retryOnConnectionFailure) withFailover(block) else block() }
        catch (e: SessionDeadException) { signOutLocally(); throw ApiError(401, "Your server session ended. Pair this player again.") }
        catch (e: RateLimitedException) { throw ApiError(429, "Too many requests. Try again in ${e.retryAfterSec} seconds.") }
        catch (e: NemesisException) { throw ApiError(if (e.status in 400..499) e.status else 502, e.message ?: "The server refused the change.") }
        catch (e: IOException) { throw ApiError(503, "Your AtlasMedia Server is not reachable.") }
    }

    /** Search 2.0 runs on the server; titles the Catalogue content rules of this device hide are left out here. */
    fun explore(method: String, path: String, query: Map<String, String?> = emptyMap(), body: JSONObject? = null): JSONObject = try {
        ContentFilter.cleanExplore(guard {
            org(api.call(method, path, query, body?.let { Json.parseToJsonElement(it.toString()) }, timeoutMs = 70_000).json)
        })
    } catch (e: ApiError) {
        if (e.status == 404) throw ApiError(404, "Search 2.0 needs AtlasMedia Server 1.25.0 or newer.")
        throw e
    }

    private fun org(j: kotlinx.serialization.json.JsonElement) = JSONObject(j.toString())

    fun controlRequest(): Pair<OkHttpClient, Request>? {
        val url = connect().trimEnd('/') + "/api/player/control/" + HomeAssistantDiscovery.id
        if (!EndpointSelector.isPrivate(url)) return null
        val http = client.http.newBuilder().followRedirects(false).pingInterval(20, TimeUnit.SECONDS)
            .connectTimeout(6, TimeUnit.SECONDS).also { CertPins.apply(it, url, pins()) }.build()
        return http to Request.Builder().url(url).header("Authorization", "Bearer " + api.bearer()).build()
    }

    fun refreshSource() {
        val id = accountId ?: return
        val response = guard { org(api.call("GET", "/api/player/source").json) }
        if (!response.has("source")) return
        val key = response.str("source")?.takeIf { it.matches(Regex("[a-f0-9]{64}")) }
        val url = key?.let { "nemesis-source://$it/manifest.json" }
        synchronized(this) {
            if (accountId == id && Core.cfg.serverSource != url) {
                Core.cfg.serverSource = url
                Core.library.invalidate()
                changeSeq++
            }
        }
    }

    fun sourceResource(resource: String, timeoutMs: Long): JSONObject = guard {
        org(api.call("POST", "/api/player/source", body = buildJsonObject { put("resource", resource) },
            timeoutMs = timeoutMs.toInt()).json)
    }

    fun translationStatus(): JSONObject = guard {
        org(api.call("GET", "/api/ai").json)
            .put("serverPage", api.baseUrl.trimEnd('/') + "/web-player")
    }

    /**
     * Sends the player's bounded diagnostic journals (errors, subtitle sync steps, translation history)
     * to AtlasMedia Server so they are kept for five days and readable over the LAN log link.
     * The server deduplicates entries; only a changed snapshot is uploaded.
     */
    fun uploadPlayerLogs() {
        if (!signedIn) return
        val entries = JSONArray()
        fun add(category: String, journal: Diagnostics.Journal) {
            val items = journal.snapshot()
            for (i in 0 until items.length()) {
                entries.put(JSONObject().put("category", category).put("data", items.getJSONObject(i)))
            }
        }
        runCatching {
            add("player", Core.diagnostics.errors)
            add("sync", Core.diagnostics.syncs)
            add("translation", Core.diagnostics.translations)
        }.onFailure { return }
        if (entries.length() == 0) return
        val payload = JSONObject()
            .put("player", HomeAssistantDiscovery.id)
            .put("name", Core.cfg.homeAssistantDevice.ifBlank { android.os.Build.MODEL })
            .put("version", BuildConfig.VERSION_NAME)
            .put("entries", entries)
        val text = payload.toString()
        if (text == uploadedLogSignature) return
        runCatching {
            guard(retryOnConnectionFailure = false) {
                api.call("POST", "/api/logs/player", body = Json.parseToJsonElement(text), timeoutMs = 30_000)
            }
            uploadedLogSignature = text
        }
    }

    fun translateLines(lines: List<String>, language: String): List<String> = guard(retryOnConnectionFailure = false) {
        val body = buildJsonObject {
            put("lines", kotlinx.serialization.json.JsonArray(lines.map { kotlinx.serialization.json.JsonPrimitive(it) }))
            put("language", language)
        }
        val translations = api.call("POST", "/api/ai/translate", body = body, timeoutMs = 115_000)
            .json["lines"] as? kotlinx.serialization.json.JsonArray ?: error("Server returned no translated lines.")
        translations.map {
            (it as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { value -> value.isString }?.content
                ?: error("Server returned an invalid subtitle line.")
        }
    }

    fun titleState(type: String, imdbId: String): JSONObject = guard {
        val s = features.titleState(type, imdbId)
        JSONObject().put("rating", s.rating ?: JSONObject.NULL).put("favorite", s.favorite).put("watchlist", s.inWatchlist)
    }

    fun rate(type: String, imdbId: String, rating: Double?) = guard { features.rate(type, imdbId, rating) }
    fun favorite(type: String, imdbId: String, on: Boolean) = guard { features.favorite(type, imdbId, on) }
    fun watchlist(type: String, imdbId: String, on: Boolean, title: String?, poster: String?) =
        guard { features.watchlist(type, imdbId, on, title, poster) }

    /** Watchlist items with the player's IMDb id where known (titles the server only knows by TMDB id are kept). */
    fun watchlistItems(): JSONArray = guard {
        val list = features.watchlist() ?: return@guard JSONArray()
        val items = (list["items"] as? kotlinx.serialization.json.JsonArray).orEmpty()
        JSONArray(items.mapNotNull { e ->
            val o = org(e)
            val type = o.optString("mediaType"); val tmdb = o.optString("tmdbId")
            o.put("imdbId", sync.imdbFor(type, tmdb) ?: JSONObject.NULL)
        })
    }

    fun notifications(unreadOnly: Boolean): JSONObject = guard { org(features.notifications(unreadOnly)) }
    fun markRead(id: String?) = guard { features.markRead(id) }

    /** Server calendar in the player's shape, or null when the server can't provide one (no TMDB key, offline). */
    fun calendar(days: Int): JSONArray? {
        if (!signedIn) return null
        return runCatching {
            connect()
            val events = features.calendar(days) ?: return null
            JSONArray(events.map(::org).mapNotNull { e ->
                val imdb = e.str("imdbId") ?: return@mapNotNull null
                val season = e.optInt("season"); val number = e.optInt("episode")
                val release = runCatching { java.time.LocalDate.parse(e.str("airDate")).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() }
                    .getOrNull() ?: return@mapNotNull null
                JSONObject().put("id", "$imdb:$season:$number").put("showId", imdb).put("show", e.str("seriesTitle") ?: imdb)
                    .put("title", e.str("episodeTitle") ?: "Episode $number").put("code", U.epCode(season, number)).put("release", release)
            }.sortedBy { it.optLong("release") })
        }.getOrNull()
    }

    // ---------------------------------------------------------------- ports

    /** Ordered episode ids from Cinemeta's batch call (100 per request), with the per-title meta as fallback. */
    private fun videoIds(ids: List<String>): Map<String, List<String>> {
        val out = HashMap<String, List<String>>()
        val missing = ids.filter { id -> client.cachedOrNull<List<String>>("video-ids:$id")?.also { out[id] = it } == null }
        for (chunk in missing.chunked(100)) runCatching {
            val j = client.getJson("https://v3-cinemeta.strem.io/catalog/series/video-ids/imdbIds=${chunk.joinToString(",")}.json", 20_000)
            val arr = j.optJSONArray("metasDetailed") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val v = m.optJSONArray("videos") ?: continue
                val list = (0 until v.length()).mapNotNull { k -> v.opt(k).let { e -> (e as? JSONObject)?.str("id") ?: (e as? String) } }
                if (list.isNotEmpty()) { out[m.optString("id")] = list; client.cached("video-ids:${m.optString("id")}", 6 * 3_600_000L) { list } }
            }
        }
        for (id in ids.filter { it !in out }.take(40)) runCatching {
            val videos = client.meta("series", id)?.optJSONArray("videos") ?: return@runCatching
            val list = (0 until videos.length()).mapNotNull { videos.optJSONObject(it)?.str("id") }
            if (list.isNotEmpty()) out[id] = list
        }
        return out
    }

    private fun titleMeta(type: String, imdbId: String): TitleMeta? = client.meta(type, imdbId)?.let { TitleMeta(it.optString("name").ifBlank { imdbId }, it.str("poster")) }

    private fun deviceName(): String = runCatching {
        android.provider.Settings.Global.getString(context.contentResolver, "device_name")
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim()

    private fun platform(): String {
        val ui = context.getSystemService(Context.UI_MODE_SERVICE) as? android.app.UiModeManager
        return if (ui?.currentModeType == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION) "androidtv" else "android"
    }

    companion object {
        fun normalize(raw: String): String {
            var u = raw.trim().trimEnd('/')
            if (u.isEmpty()) throw ApiError(400, "Enter the server address.")
            if (!u.contains("://")) u = if (EndpointSelector.isPrivate("http://$u")) "http://$u" else "https://$u"
            if (!u.startsWith("http://") && !u.startsWith("https://")) throw ApiError(400, "Enter an http or https address.")
            val uri = runCatching { java.net.URI(u) }.getOrNull() ?: throw ApiError(400, "This address is not valid.")
            if (uri.host.isNullOrBlank()) throw ApiError(400, "This address is not valid.")
            if (u.startsWith("http://") && !EndpointSelector.isPrivate(u)) throw ApiError(400, "Use https for addresses outside your home network.")
            // A LAN address without a port is the add-on's direct port.
            if (u.startsWith("http://") && uri.port < 0 && (uri.path.isNullOrEmpty() || uri.path == "/")) u = "$u:8787"
            return u
        }

        /** "Home network · 192.168.1.5" or "Home Assistant Cloud · …nabu.casa"; never the ingress token. */
        fun describe(url: String): String {
            val host = runCatching { java.net.URI(url).host }.getOrNull() ?: "unknown"
            return when {
                host.endsWith("ui.nabu.casa") -> "Home Assistant Cloud"
                EndpointSelector.isPrivate(url) -> "Home network · $host"
                else -> "Remote · $host" + (java.net.URI(url).port.takeIf { it > 0 }?.let { ":$it" } ?: "")
            }
        }
    }
}
