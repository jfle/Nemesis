package gr.fletouris.stremioffline

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Signs in to Stremio for the user's library and watch history.
 */
class StremioAccount(private val cfg: Config, private val client: AddonClient) {
    private val api = "https://api.strem.io/api"
    private val linking = "https://link.stremio.com/api/v2"
    private var linkAttempt: Pair<String, Long>? = null

    private fun linkCall(method: String, code: String? = null): JSONObject {
        val url = "$linking/$method".toHttpUrl().newBuilder()
            .addQueryParameter("type", method.replaceFirstChar { it.uppercase() })
        if (code != null) url.addQueryParameter("code", code)
        val request = Request.Builder().url(url.build()).header("User-Agent", client.ua).build()
        return client.http.newCall(request).execute().use { response ->
            runCatching { JSONObject(response.body?.string().orEmpty()) }
                .getOrElse { throw ApiError(502, "Stremio linking is unavailable (HTTP ${response.code}).") }
        }
    }

    @Synchronized fun startLink(): JSONObject {
        val result = linkCall("create").optJSONObject("result")
            ?: throw ApiError(502, "Stremio could not create a sign-in code.")
        val code = result.optString("code")
        val link = result.optString("link").toHttpUrl()
        val qr = result.optString("qrcode").toHttpUrl()
        require(code.isNotBlank() && listOf(link, qr).all { it.isHttps && it.host == "link.stremio.com" })
        linkAttempt = code to (android.os.SystemClock.elapsedRealtime() + 300_000)
        return JSONObject().put("code", code).put("link", link.toString()).put("qrcode", qr.toString())
    }

    @Synchronized fun finishLink(code: String): JSONObject {
        val attempt = linkAttempt
        if (attempt?.first != code || android.os.SystemClock.elapsedRealtime() >= attempt.second) {
            return JSONObject().put("expired", true)
        }
        val response = linkCall("read", code)
        val error = response.optJSONObject("error")
        if (error != null && error.optInt("code") != 101) {
            throw ApiError(502, "Stremio could not check this sign-in.")
        }
        val key = response.optJSONObject("result")?.str("authKey")
            ?: return JSONObject().put("waiting", true)
        val user = call("getUser", JSONObject().put("type", "GetUser").put("authKey", key))
        val email = user.str("email") ?: throw ApiError(502, "Stremio did not return the linked account.")
        cfg.setAccount(key, email)
        linkAttempt = null
        return JSONObject().put("ok", true)
    }

    private fun call(method: String, body: JSONObject): JSONObject {
        val req = Request.Builder().url("$api/$method").header("User-Agent", client.ua)
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        client.http.newCall(req).execute().use { r ->
            val j = runCatching { JSONObject(r.body!!.string()) }.getOrElse { throw ApiError(502, "Stremio returned an unexpected answer (HTTP ${r.code})") }
            j.optJSONObject("error")?.let { e ->
                val msg = when {
                    e.optBoolean("wrongPass") -> "Wrong email or password."
                    e.optInt("code") == 1 -> "Your Stremio session expired — please sign in again."
                    else -> e.optString("message", "Stremio error")
                }
                throw ApiError(if (e.optBoolean("wrongPass")) 401 else 502, msg)
            }
            return j.optJSONObject("result") ?: throw ApiError(502, "Stremio returned no result")
        }
    }

    fun login(email: String, password: String): JSONObject {
        if (email.isBlank() || password.isEmpty()) throw ApiError(400, "Enter your Stremio email and password.")
        val r = call("login", JSONObject().put("type", "Login").put("email", email.trim()).put("password", password).put("facebook", false))
        val key = r.optString("authKey").ifEmpty { throw ApiError(502, "Stremio sign-in failed") }
        cfg.setAccount(key, r.optJSONObject("user")?.optString("email") ?: email.trim())
        return JSONObject().put("ok", true).put("email", cfg.stremioEmail)
    }

    @Synchronized fun logout() {
        linkAttempt = null
        cfg.stremioAuthKey?.let { k -> runCatching { call("logout", JSONObject().put("type", "Logout").put("authKey", k)) } }
        cfg.clearAccount()
    }

    /** The account's library/watch history (Stremio "libraryItem" collection). */
    fun libraryItems(): JSONArray {
        val key = cfg.stremioAuthKey ?: throw ApiError(400, "Not signed in to Stremio")
        val req = Request.Builder().url("$api/datastoreGet").header("User-Agent", client.ua)
            .post(JSONObject().put("authKey", key).put("collection", "libraryItem").put("ids", JSONArray()).put("all", true)
                .toString().toRequestBody("application/json".toMediaType())).build()
        client.http.newCall(req).execute().use { r ->
            val j = JSONObject(r.body!!.string())
            if (j.optJSONObject("error")?.optInt("code") == 1) {
                if (cfg.stremioAuthKey == key) cfg.clearAccount()
                throw ApiError(401, "Your Stremio session expired — please sign in again.")
            }
            j.optJSONObject("error")?.let { throw ApiError(502, it.optString("message", "Stremio error")) }
            return j.optJSONArray("result") ?: JSONArray()
        }
    }

    /** Writes changed library items back to the account (same call Stremio itself uses). */
    fun putLibraryItems(items: List<JSONObject>, key: String? = cfg.stremioAuthKey) {
        if (key == null) return
        if (cfg.stremioAuthKey != key) throw ApiError(409, "The Stremio account changed.")
        call("datastorePut", JSONObject().put("authKey", key).put("collection", "libraryItem").put("changes", JSONArray(items)))
    }

}
