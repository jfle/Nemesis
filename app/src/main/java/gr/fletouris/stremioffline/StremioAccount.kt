package gr.fletouris.stremioffline

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Signs in to the user's Stremio account and imports their installed addons:
 * stream addons → download sources, subtitle addons → subtitle sources.
 * Only Stremio's auth token is stored (never the password).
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
        return try {
            sync()
        } catch (e: Exception) {
            if (cfg.stremioAuthKey != key) throw e
            JSONObject().put("ok", true).put("syncPending", true)
        }
    }

    fun logout() {
        cfg.stremioAuthKey?.let { k -> runCatching { call("logout", JSONObject().put("type", "Logout").put("authKey", k)) } }
        cfg.clearAccount()
    }

    private fun resources(m: JSONObject): Set<String> {
        val a = m.optJSONArray("resources") ?: return emptySet()
        return (0 until a.length()).map { a.opt(it).let { r -> if (r is JSONObject) r.optString("name") else r.toString() } }.toSet()
    }

    /** The account's library/watch history (Stremio "libraryItem" collection). */
    fun libraryItems(): JSONArray {
        val key = cfg.stremioAuthKey ?: throw ApiError(400, "Not signed in to Stremio")
        val req = Request.Builder().url("$api/datastoreGet").header("User-Agent", client.ua)
            .post(JSONObject().put("authKey", key).put("collection", "libraryItem").put("ids", JSONArray()).put("all", true)
                .toString().toRequestBody("application/json".toMediaType())).build()
        client.http.newCall(req).execute().use { r ->
            val j = JSONObject(r.body!!.string())
            j.optJSONObject("error")?.let { throw ApiError(502, it.optString("message", "Stremio error")) }
            return j.optJSONArray("result") ?: JSONArray()
        }
    }

    /** Writes changed library items back to the account (same call Stremio itself uses). */
    fun putLibraryItems(items: List<JSONObject>) {
        val key = cfg.stremioAuthKey ?: return
        call("datastorePut", JSONObject().put("authKey", key).put("collection", "libraryItem").put("changes", JSONArray(items)))
    }

    fun sync(): JSONObject {
        val key = cfg.stremioAuthKey ?: throw ApiError(400, "Not signed in to Stremio")
        val r = try { call("addonCollectionGet", JSONObject().put("type", "AddonCollectionGet").put("authKey", key).put("update", true)) }
        catch (e: ApiError) { if (e.message?.contains("expired") == true) cfg.clearAccount(); throw e }
        val addons = r.optJSONArray("addons") ?: JSONArray()
        val imported = JSONArray()
        val sources = mutableListOf<String>(); val subs = mutableListOf<Pair<String, Boolean>>()
        for (i in 0 until addons.length()) {
            val a = addons.getJSONObject(i)
            val url = a.optString("transportUrl")
            val m = a.optJSONObject("manifest") ?: JSONObject()
            val name = m.optString("name", U.redact(url))
            // Skip Stremio's on-device "Local Files" addon and anything that isn't http(s).
            if (!Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(url) || Regex("//(127\\.0\\.0\\.1|localhost)[:/]").containsMatchIn(url)) continue
            val res = resources(m)
            val kinds = mutableListOf<String>()
            if ("stream" in res) { sources += url; kinds += "stream" }
            if ("subtitles" in res) {
                val greek = Regex("greek|ελλην|\\bgr\\b", RegexOption.IGNORE_CASE).containsMatchIn("$name ${m.optString("description")}")
                subs += url to greek; kinds += "subtitles"
            }
            if ((m.optJSONArray("catalogs")?.length() ?: 0) > 0) kinds += "catalog"
            if (kinds.isNotEmpty()) imported.put(JSONObject().put("name", name).put("url", url).put("kinds", JSONArray(kinds)))
        }
        // 3.0: real subtitles first — OpenSubtitles v3, then other subtitle addons (Greek-specific ones first), AI last
        // (Subtitles.orderedAddons applies the same order at fetch time).
        val orderedSubs = subs.sortedWith(compareBy({ if (Subtitles.isOpenSubtitles(it.first)) 0 else 1 }, { if (it.second) 0 else 1 })).map { it.first }
        cfg.setImported(sources, orderedSubs, imported)
        return JSONObject().put("ok", true).put("email", cfg.stremioEmail).put("sources", sources.size).put("subtitles", orderedSubs.size).put("addons", imported)
    }
}
