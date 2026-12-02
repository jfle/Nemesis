package gr.fletouris.stremioffline

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Signs in to Stremio for the user's library and watch history.
 */
class StremioAccount(private val cfg: Config, private val client: AddonClient) {
    private val api = "https://api.strem.io/api"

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

    fun logout() {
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
    fun putLibraryItems(items: List<JSONObject>) {
        val key = cfg.stremioAuthKey ?: return
        call("datastorePut", JSONObject().put("authKey", key).put("collection", "libraryItem").put("changes", JSONArray(items)))
    }

}
