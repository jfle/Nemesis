package gr.fletouris.stremioffline

import fi.iki.elonen.NanoHTTPD
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.math.BigInteger
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * "Sign in with ChatGPT": use a ChatGPT Plus/Pro plan instead of a paid API key (OpenAI's open-source app flow:
 * dynamic client, PKCE, rotating refresh tokens). The browser is redirected to http://127.0.0.1:1455/auth/callback,
 * which on the tablet is this app, so the sign-in finishes by itself. Tokens are stored encrypted on the device.
 */
class ChatGptAuth(private val dir: File, private val http: OkHttpClient, private val seal: (String) -> String = Vault::seal,
                  private val unseal: (String) -> String = Vault::open, private val appName: String = "Nemesis Player") {
    companion object {
        const val REDIRECT = "http://127.0.0.1:1455/auth/callback"
        const val AUTH = "https://auth.openai.com"
        const val ISSUER = "https://auth.openai.com"
        const val RESOURCE = "https://api.openai.com/v1"
        const val SCOPES = "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct"
        private const val PLAN_SCOPE = "chatgpt.tokens.use.direct"
        private const val SIGN_IN_LIFETIME = 10 * 60_000L
        private const val REFRESH_MARGIN = 120_000L
        private val REAUTH = listOf("invalid_grant", "invalid_refresh_token", "token_expired", "refresh_token_expired", "refresh_token_invalidated", "refresh_token_reused")
    }
    class AuthError(msg: String, val oauth: String? = null, val fatal: Boolean = false, val status: Int = 0) : Exception(msg) {
        val temporary get() = status == 429 || status >= 500
    }
    private class Pending(val verifier: String, val nonce: String, val clientId: String, val reauth: String?,
                          val at: Long, val redirect: String) {
        var tokens: JSONObject? = null
    }

    private val pending = ConcurrentHashMap<String, Pending>()
    private val results = ConcurrentHashMap<String, Pair<Long, JSONObject>>()
    private val codes = ConcurrentHashMap<String, Map<String, String>>() // state -> redirect parameters waiting to be exchanged
    private val automaticallyOffered = HashSet<String>()
    private val authHttp = http.newBuilder().callTimeout(20, TimeUnit.SECONDS)
        .followRedirects(false).retryOnConnectionFailure(false).build()
    private var signingKeys: Pair<Long, org.json.JSONArray>? = null
    internal var onReauthorized: (String) -> Unit = {}
    private val rnd = SecureRandom()
    private var server: Callback? = null

    private fun rand(n: Int) = ByteArray(n).also { rnd.nextBytes(it) }.let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    // ------------------------------------------------------------------ storage
    private fun file(id: String): File {
        require(Regex("^[\\w-]{16,64}$").matches(id)) { "Invalid sign-in id" }
        return File(dir, "$id.json")
    }
    private fun load(id: String): JSONObject? = runCatching { JSONObject(unseal(file(id).readText())) }.getOrNull()
    private fun save(id: String, j: JSONObject) {
        val encrypted = seal(j.toString())
        check(encrypted.isNotEmpty()) { "ChatGPT credentials could not be encrypted." }
        val destination = file(id).toPath()
        dir.mkdirs()
        val temporary = Files.createTempFile(dir.toPath(), "chatgpt-", ".tmp")
        try {
            Files.write(temporary, encrypted.toByteArray(Charsets.UTF_8))
            try {
                Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    @Synchronized fun delete(id: String) {
        pending.entries.removeIf { it.value.reauth == id }
        automaticallyOffered.remove(id)
        runCatching { file(id).delete() }
    }

    fun summary(id: String): JSONObject? {
        val c = load(id)?.takeIf { it.optString("client_id").isNotBlank() } ?: return null
        return JSONObject().put("email", c.optString("email")).put("needsReauth", c.optBoolean("needsReauth"))
    }

    internal fun singleSavedRegistration(): String? = dir.listFiles().orEmpty().filter {
        it.isFile && it.extension == "json"
    }.mapNotNull { candidate ->
        candidate.nameWithoutExtension.takeIf { id ->
            val saved = load(id)
            saved != null && saved.optString("subject").isNotBlank() &&
                saved.optString("client_id").isNotBlank() &&
                PLAN_SCOPE in saved.optString("scope").split(Regex("\\s+"))
        }
    }.singleOrNull()

    private fun hostId(): String {
        val f = File(dir, "host-id"); dir.mkdirs()
        if (f.exists()) return f.readText().trim()
        return "urn:uuid:${UUID.randomUUID()}".also { f.writeText(it) }
    }

    // ------------------------------------------------------------------ sign-in
    /** Returns {url, state, listening}. Opens the local callback listener (port 1455) so the browser redirect is caught here. */
    @Synchronized fun start(reauthId: String? = null): JSONObject {
        val verifier = rand(48)
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val state = rand(16); val nonce = rand(16)
        val prev = reauthId?.let { id ->
            load(id)?.takeIf { it.optString("client_id").isNotBlank() && it.optString("subject").isNotBlank() }
                ?: throw AuthError("This ChatGPT account must be added again.")
        }
        val clientId = prev?.optString("client_id") ?: "dynamic_agent_client"
        val now = System.currentTimeMillis()
        pending.entries.removeIf { now - it.value.at >= SIGN_IN_LIFETIME }
        codes.keys.retainAll(pending.keys)
        results.entries.removeIf { now - it.value.first >= SIGN_IN_LIFETIME }
        val port = listen()
        val redirect = port?.let { "http://127.0.0.1:$it/auth/callback" } ?: REDIRECT
        pending[state] = Pending(verifier, nonce, clientId, reauthId, now, redirect)
        val q = linkedMapOf("client_id" to clientId)
        if (prev == null) q["agent_name_hint"] = appName
        q["ext_agent_host_id"] = hostId()
        prev?.optString("id_token")?.takeIf { it.isNotEmpty() }?.let { q["id_token_hint"] = it }
        prev?.optString("email")?.takeIf { it.isNotEmpty() }?.let { q["login_hint"] = it }
        q["response_type"] = "code"; q["redirect_uri"] = redirect; q["scope"] = SCOPES; q["resource"] = RESOURCE
        q["state"] = state; q["nonce"] = nonce; q["code_challenge_method"] = "S256"; q["code_challenge"] = challenge
        val url = "$AUTH/api/accounts/authorize?" + q.entries.joinToString("&") { "${it.key}=${enc(it.value)}" }
        val listening = port != null
        // Keep the app (and its 127.0.0.1:1455 listener) running while the user signs in in the browser.
        if (listening) runCatching { Core.keepAwakeForSignIn(10) }
        return JSONObject().put("url", url).put("state", state).put("listening", listening)
    }

    /** A returning account gets one automatic browser attempt per process, with manual retry available. */
    @Synchronized fun startAutomatic(id: String): JSONObject? {
        if (id in automaticallyOffered || summary(id)?.optBoolean("needsReauth") != true) return null
        if (pending.values.any { System.currentTimeMillis() - it.at < SIGN_IN_LIFETIME }) return null
        automaticallyOffered += id
        return start(id)
    }

    private inner class Callback(port: Int) : NanoHTTPD("127.0.0.1", port) {
        override fun serve(session: IHTTPSession): Response {
            if (session.method != Method.GET || session.uri != "/auth/callback") {
                return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Not found")
            }
            val params = session.parameters.mapValues { it.value.firstOrNull().orEmpty() }
            val state = params["state"].orEmpty()
            val attempt = pending[state]
            if (attempt == null || System.currentTimeMillis() - attempt.at >= SIGN_IN_LIFETIME ||
                (params["code"].isNullOrBlank() && params["error"].isNullOrBlank())) {
                return newFixedLengthResponse(Response.Status.BAD_REQUEST, "text/plain", "This ChatGPT sign-in is unknown or expired.")
            }
            if (codes.putIfAbsent(state, params) == null) {
                Thread({
                    repeat(3) { retry ->
                        if (!status(state).optBoolean("waiting")) return@Thread
                        if (retry < 2) Thread.sleep(1000L shl retry)
                    }
                }, "chatgpt-callback").apply { isDaemon = true }.start()
            }
            val message = if (params.containsKey("error")) "ChatGPT sign-in was not completed."
                else "Return to Nemesis Player to continue."
            val html = "<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'><body style='font-family:sans-serif;background:#0a1322;color:#fff;text-align:center;padding:48px 20px'>" +
                "<h2>$message</h2>"
            return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", html).apply { addHeader("Cache-Control", "no-store") }
        }
    }

    @Synchronized private fun listen(): Int? {
        server?.takeIf { it.isAlive }?.let { return it.listeningPort }
        fun bind(port: Int): Callback? {
            val listener = Callback(port)
            return runCatching { listener.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true); listener }.getOrNull()
        }
        val s = bind(1455) ?: bind(0) ?: return null
        server = s
        Thread({
            Thread.sleep(SIGN_IN_LIFETIME)
            synchronized(this) {
                if (server === s) {
                    val now = System.currentTimeMillis()
                    pending.entries.removeIf { now - it.value.at >= SIGN_IN_LIFETIME }
                    codes.keys.retainAll(pending.keys)
                    if (pending.isEmpty()) stopListening()
                }
            }
        }, "chatgpt-listener").apply { isDaemon = true }.start()
        return s.listeningPort
    }
    @Synchronized fun stopListening() { runCatching { server?.stop() }; server = null }

    /** Polled by the screen while the user approves in the browser. */
    @Synchronized fun status(state: String): JSONObject {
        results[state]?.let { return it.second }
        val q = codes[state] ?: return JSONObject().put("waiting", pending[state]?.let { System.currentTimeMillis() - it.at < SIGN_IN_LIFETIME } == true)
        return complete(state, q)
    }

    /** Fallback when the callback port was busy: the user pastes the address the browser ended on. */
    @Synchronized fun finishPasted(pasted: String): JSONObject {
        val uri = URI(pasted.trim())
        if (uri.scheme != "http" || uri.host != "127.0.0.1" || uri.rawUserInfo != null ||
            uri.port !in 1..65535 || uri.path != "/auth/callback") {
            throw AuthError("Paste the full ChatGPT callback address from your browser.")
        }
        val query = uri.rawQuery ?: throw AuthError("The address is missing the sign-in result.")
        val params = query.split('&').filter { it.contains('=') }.associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        val state = params["state"].orEmpty()
        if (!pending.containsKey(state) && !results.containsKey(state)) {
            throw AuthError("That sign-in attempt is unknown or expired. Start it again.")
        }
        if (pending[state]?.let { it.redirect != "http://127.0.0.1:${uri.port}/auth/callback" } == true) {
            throw AuthError("The address does not match the current ChatGPT sign-in.")
        }
        codes.putIfAbsent(state, params)
        return status(state)
    }

    private fun complete(state: String, params: Map<String, String>): JSONObject {
        val result = try {
            finishWith(params).put("done", true)
        } catch (error: Exception) {
            if (error is IOException || (error is AuthError && error.temporary)) {
                return JSONObject().put("waiting", true).put("note", "Waiting for OpenAI…")
            }
            JSONObject().put("error", error.message ?: "ChatGPT sign-in failed.")
        }
        pending.remove(state)
        codes.remove(state)
        results[state] = System.currentTimeMillis() to result
        if (pending.isEmpty()) {
            runCatching { Core.signInFinished() }
            Thread({
                Thread.sleep(1500)
                synchronized(this) { if (pending.isEmpty()) stopListening() }
            }, "chatgpt-listener-close").apply { isDaemon = true }.start()
        }
        return result
    }

    private fun finishWith(q: Map<String, String>): JSONObject {
        val state = q["state"].orEmpty()
        val p = pending[state]?.takeIf { System.currentTimeMillis() - it.at < SIGN_IN_LIFETIME }
            ?: throw AuthError("That sign-in attempt is unknown or expired. Start it again.")
        q["error"]?.let { pending.remove(state); throw AuthError("Sign-in was not completed ($it).") }
        val code = q["code"] ?: throw AuthError("The address has no \"code\" in it. Copy the full address.")
        var clientId = p.clientId
        val returned = q["client_id"]
        if (clientId == "dynamic_agent_client") clientId = returned?.takeIf { it.isNotBlank() && it != "dynamic_agent_client" }
            ?: throw AuthError("OpenAI did not finish registering this app (no client_id returned). Try again.")
        else if (returned != null && returned != clientId) { pending.remove(state); throw AuthError("Client ID mismatch. Start the sign-in again.") }
        val tok = p.tokens ?: tokenRequest(mapOf("grant_type" to "authorization_code", "client_id" to clientId, "code" to code,
            "code_verifier" to p.verifier, "redirect_uri" to p.redirect, "resource" to RESOURCE)).also { p.tokens = it }
        val scopes = tok.optString("scope").trim().split(Regex("\\s+"))
        if (PLAN_SCOPE !in scopes) throw AuthError("ChatGPT plan usage was not granted. Allow plan usage to connect ChatGPT.")
        val claims = idClaims(tok.optString("id_token"), clientId, p.nonce)
        val prev = p.reauth?.let { load(it) ?: throw AuthError("This ChatGPT connection was removed.") }
        if (prev != null && (prev.optString("subject") != claims.optString("sub") || prev.optString("client_id") != clientId)) {
            throw AuthError("You signed in with a different ChatGPT account than before.")
        }
        if (tok.optString("access_token").isBlank() || tok.optString("refresh_token").isBlank()) {
            throw AuthError("OpenAI did not return a renewable ChatGPT session.")
        }
        val id = p.reauth ?: rand(18)
        save(id, JSONObject().put("email", claims.optString("email")).put("subject", claims.optString("sub")).put("client_id", clientId)
            .put("id_token", tok.optString("id_token")).put("access_token", tok.optString("access_token")).put("refresh_token", tok.optString("refresh_token"))
            .put("expires_at", System.currentTimeMillis() + tok.optLong("expires_in", 3600) * 1000)
            .put("scope", tok.optString("scope")).put("needsReauth", false))
        automaticallyOffered.remove(id)
        if (p.reauth != null) onReauthorized(id)
        return JSONObject().put("credId", id).put("email", claims.optString("email"))
    }

    private fun signingKey(kid: String): java.security.PublicKey {
        fun find(keys: org.json.JSONArray): JSONObject? = (0 until keys.length()).firstNotNullOfOrNull { i ->
            keys.optJSONObject(i)?.takeIf { it.optString("kid") == kid && it.optString("kty") == "RSA" }
        }
        val now = System.currentTimeMillis()
        val entry = signingKeys?.takeIf { now - it.first < 60 * 60_000L }?.second?.let(::find)
            ?: authHttp.newCall(Request.Builder().url("$ISSUER/.well-known/jwks.json").build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("OpenAI signing keys are unavailable.")
                val keys = JSONObject(r.body?.string().orEmpty()).getJSONArray("keys")
                signingKeys = now to keys
                find(keys)
            } ?: throw AuthError("OpenAI returned an unknown ID-token signing key.")
        val decoder = Base64.getUrlDecoder()
        val modulus = BigInteger(1, decoder.decode(entry.getString("n")))
        val exponent = BigInteger(1, decoder.decode(entry.getString("e")))
        return KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(modulus, exponent))
    }

    private fun idClaims(idToken: String, audience: String, nonce: String): JSONObject {
        val segments = idToken.split('.')
        if (segments.size != 3 || segments.any(String::isEmpty)) throw AuthError("OpenAI returned an unreadable ID token.")
        val decoder = Base64.getUrlDecoder()
        val header = JSONObject(String(decoder.decode(segments[0]), Charsets.UTF_8))
        val kid = header.str("kid") ?: throw AuthError("The OpenAI ID token has no signing key.")
        if (header.optString("alg") != "RS256") throw AuthError("The OpenAI ID token uses an unsupported signature.")
        val signature = Signature.getInstance("SHA256withRSA")
        signature.initVerify(signingKey(kid))
        signature.update("${segments[0]}.${segments[1]}".toByteArray(Charsets.US_ASCII))
        if (!signature.verify(decoder.decode(segments[2]))) throw AuthError("The OpenAI ID token signature is invalid.")
        val claims = JSONObject(String(decoder.decode(segments[1]), Charsets.UTF_8))
        if (claims.optString("iss") != ISSUER) throw AuthError("ID token issuer mismatch")
        val aud = claims.opt("aud").let { a -> if (a is org.json.JSONArray) (0 until a.length()).map { a.optString(it) } else listOf(a?.toString().orEmpty()) }
        if (audience !in aud || (aud.size > 1 && claims.optString("azp") != audience)) throw AuthError("ID token audience mismatch")
        if (claims.optLong("exp") * 1000 < System.currentTimeMillis() - 60_000) throw AuthError("ID token expired")
        if (claims.optString("nonce") != nonce) throw AuthError("ID token nonce mismatch")
        if (claims.optString("sub").isBlank()) throw AuthError("OpenAI returned no ChatGPT account identity.")
        return claims
    }

    private fun tokenRequest(params: Map<String, String>): JSONObject {
        val body = FormBody.Builder().apply { params.forEach { (k, v) -> add(k, v) } }.build()
        authHttp.newCall(Request.Builder().url("$AUTH/api/accounts/oauth/token").post(body).build()).execute().use { r ->
            val text = r.body?.string().orEmpty()
            val j = runCatching { JSONObject(text) }.getOrDefault(JSONObject())
            if (!r.isSuccessful) {
                val detail = j.optJSONObject("error")
                val code = detail?.str("code") ?: detail?.str("type") ?: (j.opt("error") as? String)
                val message = j.str("error_description") ?: detail?.str("message") ?: code ?: "HTTP ${r.code}"
                throw AuthError("OpenAI sign-in error: $message", code, status = r.code)
            }
            return j
        }
    }

    // ------------------------------------------------------------------ tokens
    @Synchronized fun accessToken(id: String, rejectedToken: String? = null): String {
        val c = load(id)?.takeIf { it.optString("client_id").isNotBlank() }
            ?: throw AuthError("ChatGPT sign-in not found. Sign in under Settings → AI subtitles.", fatal = true)
        if (c.optBoolean("needsReauth")) throw reconnectError()
        val current = c.optString("access_token")
        val refresh = c.optString("refresh_token")
        val expiry = c.optLong("expires_at")
        val now = System.currentTimeMillis()
        if (current.isNotBlank() && expiry > now &&
            (if (rejectedToken == null) expiry - now > REFRESH_MARGIN else current != rejectedToken)) return current
        if (refresh.isBlank()) {
            markForReconnect(id, c)
            throw reconnectError()
        }
        try {
            val tok = tokenRequest(mapOf("grant_type" to "refresh_token", "client_id" to c.optString("client_id"),
                "refresh_token" to refresh, "resource" to RESOURCE))
            val scope = tok.str("scope")
            if (scope != null && PLAN_SCOPE !in scope.trim().split(Regex("\\s+"))) {
                markForReconnect(id, c)
                throw reconnectError()
            }
            val access = tok.optString("access_token").takeIf(String::isNotBlank)
                ?: throw AuthError("OpenAI did not return a refreshed ChatGPT access token.")
            c.put("access_token", access).put("refresh_token", tok.optString("refresh_token").ifBlank { refresh })
                .put("expires_at", System.currentTimeMillis() + tok.optLong("expires_in", 3600) * 1000).put("needsReauth", false)
            scope?.let { c.put("scope", it) }
            save(id, c)
            runCatching { android.util.Log.i("NemesisAuth", "ChatGPT session refreshed") }
            return access
        } catch (e: IOException) {
            if (rejectedToken == null && current.isNotBlank() && expiry > System.currentTimeMillis()) return current
            throw e
        } catch (e: AuthError) {
            if (e.oauth in REAUTH) {
                markForReconnect(id, c)
                throw reconnectError()
            }
            if (e.temporary && rejectedToken == null && current.isNotBlank() && expiry > System.currentTimeMillis()) return current
            throw e
        }
    }

    private fun markForReconnect(id: String, credentials: JSONObject) {
        credentials.remove("access_token")
        credentials.remove("refresh_token")
        credentials.remove("expires_at")
        save(id, credentials.put("needsReauth", true))
    }

    private fun reconnectError() = AuthError("ChatGPT needs to reconnect in your browser.", fatal = true)
}
