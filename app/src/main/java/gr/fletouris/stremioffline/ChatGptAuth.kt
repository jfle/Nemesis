package gr.fletouris.stremioffline

import fi.iki.elonen.NanoHTTPD
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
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
                  private val unseal: (String) -> String = Vault::open, private val appName: String = "StremiOffline") {
    companion object {
        const val REDIRECT = "http://127.0.0.1:1455/auth/callback"
        const val AUTH = "https://auth.openai.com"
        const val ISSUER = "https://auth.openai.com"
        const val RESOURCE = "https://api.openai.com/v1"
        const val SCOPES = "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct"
        private val REAUTH = listOf("invalid_grant", "invalid_refresh_token", "token_expired", "refresh_token_expired", "refresh_token_invalidated", "refresh_token_reused")
    }
    class AuthError(msg: String, val oauth: String? = null, val fatal: Boolean = false) : Exception(msg)
    private class Pending(val verifier: String, val nonce: String, val clientId: String, val reauth: String?, val at: Long)

    private val pending = ConcurrentHashMap<String, Pending>()
    private val results = ConcurrentHashMap<String, JSONObject>() // state -> {done,credId,email} | {error}
    private val codes = ConcurrentHashMap<String, Map<String, String>>() // state -> redirect parameters waiting to be exchanged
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
    private fun save(id: String, j: JSONObject) { dir.mkdirs(); U.writeAtomic(file(id), seal(j.toString())) }
    fun delete(id: String) { runCatching { file(id).delete() } }
    fun summary(id: String): JSONObject? { val c = load(id) ?: return null; return JSONObject().put("email", c.optString("email")).put("needsReauth", c.optBoolean("needsReauth")) }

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
        val prev = reauthId?.let { load(it) }?.takeIf { it.optString("client_id").isNotEmpty() }
        val clientId = prev?.optString("client_id") ?: "dynamic_agent_client"
        val now = System.currentTimeMillis()
        pending.entries.removeIf { now - it.value.at > 15 * 60_000 }
        pending[state] = Pending(verifier, nonce, clientId, if (prev != null) reauthId else null, now)
        val q = linkedMapOf("client_id" to clientId)
        if (prev == null) q["agent_name_hint"] = appName
        q["ext_agent_host_id"] = hostId()
        prev?.optString("id_token")?.takeIf { it.isNotEmpty() }?.let { q["id_token_hint"] = it }
        prev?.optString("email")?.takeIf { it.isNotEmpty() }?.let { q["login_hint"] = it }
        q["response_type"] = "code"; q["redirect_uri"] = REDIRECT; q["scope"] = SCOPES; q["resource"] = RESOURCE
        q["state"] = state; q["nonce"] = nonce; q["code_challenge_method"] = "S256"; q["code_challenge"] = challenge
        val url = "$AUTH/api/accounts/authorize?" + q.entries.joinToString("&") { "${it.key}=${enc(it.value)}" }
        val listening = listen()
        // Keep the app (and its 127.0.0.1:1455 listener) running while the user signs in in the browser.
        if (listening) runCatching { Core.keepAwakeForSignIn(10) }
        return JSONObject().put("url", url).put("state", state).put("listening", listening)
    }

    private inner class Callback : NanoHTTPD("127.0.0.1", 1455) {
        override fun serve(session: IHTTPSession): Response {
            if (session.uri != "/auth/callback") return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Not found")
            val params = session.parameters.mapValues { it.value.firstOrNull().orEmpty() }
            codes[params["state"].orEmpty()] = params
            val html = "<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'><body style='font-family:sans-serif;background:#0a1322;color:#fff;text-align:center;padding:48px 20px'>" +
                "<h2>✓ Approved</h2><p>Go back to <b>StremiOffline</b> — it finishes the sign-in there.</p>"
            runCatching { Core.signInFinished() }
            Thread { Thread.sleep(1500); stopListening() }.start()
            return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", html)
        }
    }

    @Synchronized private fun listen(): Boolean {
        if (server?.isAlive == true) return true
        val s = Callback()
        return runCatching { s.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true); server = s; Thread { Thread.sleep(10 * 60_000); stopListening() }.start(); true }.getOrDefault(false)
    }
    @Synchronized fun stopListening() { runCatching { server?.stop() }; server = null }

    /** Polled by the screen while the user approves in the browser. */
    @Synchronized fun status(state: String): JSONObject {
        results[state]?.let { return it }
        val q = codes[state] ?: return JSONObject().put("waiting", pending.containsKey(state))
        return try {
            finishWith(q).put("done", true).also { results[state] = it; codes.remove(state) }
        } catch (e: java.io.IOException) {
            JSONObject().put("waiting", true).put("note", "Waiting for the network…") // retried on the next poll; the code is still unused
        } catch (e: Exception) {
            JSONObject().put("error", e.message ?: "Sign-in failed").also { results[state] = it; codes.remove(state) }
        }
    }

    /** Fallback when the callback port was busy: the user pastes the address the browser ended on. */
    fun finishPasted(pasted: String): JSONObject {
        val raw = pasted.trim()
        val query = if (raw.contains('?')) raw.substringAfter('?') else raw
        val params = query.split('&').filter { it.contains('=') }.associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        return finishWith(params).put("done", true)
    }

    private fun finishWith(q: Map<String, String>): JSONObject {
        val state = q["state"].orEmpty()
        val p = pending[state] ?: throw AuthError("That sign-in attempt is unknown or expired. Start it again.")
        q["error"]?.let { pending.remove(state); throw AuthError("Sign-in was not completed ($it).") }
        val code = q["code"] ?: throw AuthError("The address has no \"code\" in it. Copy the full address.")
        var clientId = p.clientId
        val returned = q["client_id"]
        if (clientId == "dynamic_agent_client") clientId = returned ?: throw AuthError("OpenAI did not finish registering this app (no client_id returned). Try again.")
        else if (returned != null && returned != clientId) { pending.remove(state); throw AuthError("Client ID mismatch. Start the sign-in again.") }
        val tok = tokenRequest(mapOf("grant_type" to "authorization_code", "client_id" to clientId, "code" to code, "code_verifier" to p.verifier, "redirect_uri" to REDIRECT, "resource" to RESOURCE))
        pending.remove(state) // the code is used up now
        val scopes = (tok.optString("scope").ifBlank { q["scope"].orEmpty() }).split(Regex("\\s+")).filter { it.isNotEmpty() }
        if ("chatgpt.tokens.use.direct" !in scopes) throw AuthError("ChatGPT plan usage was not granted. It needs an eligible ChatGPT Plus or Pro plan and the plan-usage permission must be allowed.")
        val claims = idClaims(tok.optString("id_token"), clientId, p.nonce)
        val prev = p.reauth?.let { load(it) }
        if (prev != null && prev.optString("subject").isNotEmpty() && prev.optString("subject") != claims.optString("sub")) throw AuthError("You signed in with a different ChatGPT account than before.")
        val id = p.reauth ?: rand(18)
        save(id, JSONObject().put("email", claims.optString("email")).put("subject", claims.optString("sub")).put("client_id", clientId)
            .put("id_token", tok.optString("id_token")).put("access_token", tok.optString("access_token")).put("refresh_token", tok.optString("refresh_token"))
            .put("expires_at", System.currentTimeMillis() + tok.optLong("expires_in", 3600) * 1000).put("needsReauth", false))
        return JSONObject().put("credId", id).put("email", claims.optString("email"))
    }

    /** The ID token comes straight from OpenAI's token endpoint over TLS; its claims are checked (issuer, audience, nonce, expiry). */
    private fun idClaims(idToken: String, audience: String, nonce: String): JSONObject {
        if (idToken.isEmpty()) throw AuthError("OpenAI returned no ID token")
        val claims = runCatching { JSONObject(String(Base64.getUrlDecoder().decode(idToken.split('.')[1]), Charsets.UTF_8)) }.getOrElse { throw AuthError("OpenAI returned an unreadable ID token") }
        if (claims.optString("iss") != ISSUER) throw AuthError("ID token issuer mismatch")
        val aud = claims.opt("aud").let { a -> if (a is org.json.JSONArray) (0 until a.length()).map { a.optString(it) } else listOf(a?.toString().orEmpty()) }
        if (audience !in aud) throw AuthError("ID token audience mismatch")
        if (claims.optLong("exp") * 1000 < System.currentTimeMillis() - 60_000) throw AuthError("ID token expired")
        if (claims.optString("nonce") != nonce) throw AuthError("ID token nonce mismatch")
        return claims
    }

    private fun tokenRequest(params: Map<String, String>): JSONObject {
        val body = FormBody.Builder().apply { params.forEach { (k, v) -> add(k, v) } }.build()
        val client = http.newBuilder().callTimeout(20, TimeUnit.SECONDS).build()
        client.newCall(Request.Builder().url("$AUTH/api/accounts/oauth/token").post(body).build()).execute().use { r ->
            val text = r.body?.string().orEmpty()
            val j = runCatching { JSONObject(text) }.getOrDefault(JSONObject())
            if (!r.isSuccessful) throw AuthError("OpenAI sign-in error: ${j.optString("error_description").ifBlank { j.optString("error").ifBlank { "HTTP ${r.code}" } }}", j.optString("error"))
            return j
        }
    }

    // ------------------------------------------------------------------ tokens
    @Synchronized fun accessToken(id: String, force: Boolean = false): String {
        val c = load(id) ?: throw AuthError("ChatGPT sign-in not found. Sign in again under Settings → AI subtitles.", fatal = true)
        if (c.optBoolean("needsReauth")) throw AuthError("ChatGPT sign-in has expired. Sign in again under Settings → AI subtitles.", fatal = true)
        if (!force && c.optLong("expires_at") - System.currentTimeMillis() > 120_000) return c.optString("access_token")
        try {
            val tok = tokenRequest(mapOf("grant_type" to "refresh_token", "client_id" to c.optString("client_id"), "refresh_token" to c.optString("refresh_token"), "resource" to RESOURCE))
            c.put("access_token", tok.optString("access_token")).put("refresh_token", tok.optString("refresh_token").ifBlank { c.optString("refresh_token") })
                .put("expires_at", System.currentTimeMillis() + tok.optLong("expires_in", 3600) * 1000).put("needsReauth", false)
            tok.optString("id_token").takeIf { it.isNotEmpty() }?.let { c.put("id_token", it) }
            save(id, c)
            return c.optString("access_token")
        } catch (e: AuthError) {
            if (e.oauth in REAUTH) { save(id, c.put("needsReauth", true)); throw AuthError("ChatGPT sign-in has expired. Sign in again under Settings → AI subtitles.", fatal = true) }
            throw e
        }
    }
}
