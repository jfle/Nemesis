package gr.fletouris.stremioffline

import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * "Sign in with Grok": xAI's OAuth device-code flow. The user opens a short link on x.ai (any device), types the code
 * shown here and approves; this class polls until the tokens arrive. Tokens are stored encrypted on the device.
 */
class XaiAuth(private val dir: File, private val http: OkHttpClient, private val seal: (String) -> String = Vault::seal,
              private val unseal: (String) -> String = Vault::open) {
    companion object {
        const val AUTH = "https://auth.x.ai"
        const val CLIENT_ID = "b1a00492-073a-47ea-816f-4c329264a828"
        const val SCOPES = "openid profile email offline_access grok-cli:access api:access"
        const val REFERRER = "grok-cli"
    }
    class AuthError(msg: String, val fatal: Boolean = false) : Exception(msg)
    private class Pending(val deviceCode: String, var interval: Long, var nextPoll: Long, val expiresAt: Long)

    private val pending = ConcurrentHashMap<String, Pending>()
    private val rnd = SecureRandom()
    private fun rand(n: Int) = ByteArray(n).also { rnd.nextBytes(it) }.let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }

    private fun file(id: String): File {
        require(Regex("^[\\w-]{16,64}$").matches(id)) { "Invalid sign-in id" }
        return File(dir, "$id.json")
    }
    private fun load(id: String): JSONObject? = runCatching { JSONObject(unseal(file(id).readText())) }.getOrNull()
    private fun save(id: String, j: JSONObject) { dir.mkdirs(); U.writeAtomic(file(id), seal(j.toString())) }
    fun delete(id: String) { runCatching { file(id).delete() } }
    fun summary(id: String): JSONObject? { val c = load(id) ?: return null; return JSONObject().put("email", c.optString("email")).put("needsReauth", c.optBoolean("needsReauth")) }

    private class Resp(val ok: Boolean, val code: Int, val j: JSONObject)
    private fun form(path: String, params: Map<String, String>): Resp {
        val body = FormBody.Builder().apply { params.forEach { (k, v) -> add(k, v) } }.build()
        val client = http.newBuilder().callTimeout(20, TimeUnit.SECONDS).build()
        try {
            client.newCall(Request.Builder().url("$AUTH$path").post(body).build()).execute().use { r ->
                val j = runCatching { JSONObject(r.body?.string().orEmpty()) }.getOrDefault(JSONObject())
                return Resp(r.isSuccessful, r.code, j)
            }
        } catch (e: java.io.IOException) { throw AuthError("Could not reach xAI sign-in: ${e.message}") }
    }
    private fun claims(token: String): JSONObject =
        runCatching { JSONObject(String(Base64.getUrlDecoder().decode(token.split('.')[1]), Charsets.UTF_8)) }.getOrDefault(JSONObject())

    fun start(): JSONObject {
        val r = form("/oauth2/device/code", mapOf("client_id" to CLIENT_ID, "scope" to SCOPES, "referrer" to REFERRER))
        val j = r.j
        if (!r.ok || j.optString("device_code").isEmpty() || j.optString("user_code").isEmpty())
            throw AuthError("xAI sign-in could not start: ${j.optString("error_description").ifBlank { j.optString("error").ifBlank { "HTTP ${r.code}" } }}")
        val uri = j.optString("verification_uri_complete").ifBlank { j.optString("verification_uri") }
        if (!Regex("^https://([\\w-]+\\.)*x\\.ai/", RegexOption.IGNORE_CASE).containsMatchIn(uri)) throw AuthError("xAI returned an unexpected sign-in address")
        val interval = maxOf(2L, j.optLong("interval", 5)) * 1000
        val id = rand(18)
        pending[id] = Pending(j.optString("device_code"), interval, System.currentTimeMillis() + interval, System.currentTimeMillis() + j.optLong("expires_in", 900) * 1000)
        return JSONObject().put("state", id).put("userCode", j.optString("user_code")).put("url", uri).put("interval", interval / 1000)
    }

    /** One poll step; the page calls this every few seconds (while the app is in the foreground, so DNS works). */
    @Synchronized fun status(state: String): JSONObject {
        val p = pending[state] ?: return JSONObject().put("error", "This sign-in attempt has expired. Start it again.")
        if (System.currentTimeMillis() > p.expiresAt) { pending.remove(state); return JSONObject().put("error", "The code expired before it was approved. Start again.") }
        if (System.currentTimeMillis() < p.nextPoll) return JSONObject().put("pending", true)
        val r = try { form("/oauth2/token", mapOf("grant_type" to "urn:ietf:params:oauth:grant-type:device_code", "client_id" to CLIENT_ID, "device_code" to p.deviceCode)) }
            catch (e: AuthError) { return JSONObject().put("pending", true).put("note", e.message) }
        p.nextPoll = System.currentTimeMillis() + p.interval
        val j = r.j
        if (r.ok && j.optString("access_token").isNotEmpty()) {
            pending.remove(state)
            val c = claims(j.optString("id_token"))
            val id = rand(18)
            save(id, JSONObject().put("access_token", j.optString("access_token")).put("refresh_token", j.optString("refresh_token"))
                .put("expires_at", System.currentTimeMillis() + j.optLong("expires_in", 3600) * 1000).put("email", c.optString("email")).put("needsReauth", false))
            return JSONObject().put("done", true).put("credId", id).put("email", c.optString("email"))
        }
        when (j.optString("error")) {
            "authorization_pending" -> return JSONObject().put("pending", true)
            "slow_down" -> { p.interval += 5000; p.nextPoll = System.currentTimeMillis() + p.interval; return JSONObject().put("pending", true) }
            "access_denied", "authorization_denied" -> { pending.remove(state); return JSONObject().put("error", "The sign-in was declined on x.ai.") }
            "expired_token" -> { pending.remove(state); return JSONObject().put("error", "The code expired before it was approved. Start again.") }
        }
        pending.remove(state)
        return JSONObject().put("error", "xAI sign-in failed: ${j.optString("error_description").ifBlank { j.optString("error").ifBlank { "HTTP ${r.code}" } }}")
    }

    @Synchronized fun accessToken(id: String, force: Boolean = false): String {
        val c = load(id) ?: throw AuthError("Grok sign-in not found. Sign in again under Settings → AI subtitles.", true)
        if (c.optBoolean("needsReauth")) throw AuthError("Grok sign-in has expired. Sign in again under Settings → AI subtitles.", true)
        if (!force && c.optLong("expires_at") - System.currentTimeMillis() > 120_000) return c.optString("access_token")
        if (c.optString("refresh_token").isEmpty()) { save(id, c.put("needsReauth", true)); throw AuthError("Grok sign-in has expired. Sign in again under Settings → AI subtitles.", true) }
        val r = form("/oauth2/token", mapOf("grant_type" to "refresh_token", "client_id" to CLIENT_ID, "refresh_token" to c.optString("refresh_token")))
        if (!r.ok || r.j.optString("access_token").isEmpty()) {
            if (r.code in 400..499) { save(id, c.put("needsReauth", true)); throw AuthError("Grok sign-in has expired. Sign in again under Settings → AI subtitles.", true) }
            throw AuthError("xAI token refresh failed: ${r.j.optString("error_description").ifBlank { r.j.optString("error").ifBlank { "HTTP ${r.code}" } }}")
        }
        c.put("access_token", r.j.optString("access_token")).put("refresh_token", r.j.optString("refresh_token").ifBlank { c.optString("refresh_token") })
            .put("expires_at", System.currentTimeMillis() + r.j.optLong("expires_in", 3600) * 1000).put("needsReauth", false)
        save(id, c)
        return c.optString("access_token")
    }
}
