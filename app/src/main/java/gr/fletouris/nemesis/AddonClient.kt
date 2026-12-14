package gr.fletouris.nemesis

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class HttpException(val status: Int, msg: String) : Exception(msg)

/** Talks the standard addon protocol to your addons, plus Cinemeta for titles. */
class AddonClient(private val cfg: Config) {
    val metadata = EmbeddedMetadata(cfg, this)
    val ua = "AtlasMediaPlayer/${BuildConfig.VERSION_NAME} (Android)"
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private data class Hit(val at: Long, val value: Any)
    private val cache = ConcurrentHashMap<String, Hit>()

    fun getJson(url: String, timeoutMs: Long = 12_000, bearer: String? = null, agent: String = ua): JSONObject {
        val client = http.newBuilder().callTimeout(timeoutMs, TimeUnit.MILLISECONDS).build()
        val request = Request.Builder().url(url).header("User-Agent", agent).header("Accept", "application/json")
        if (bearer != null) request.header("Authorization", "Bearer $bearer")
        client.newCall(request.build()).execute().use { r ->
            if (!r.isSuccessful) throw HttpException(r.code, "HTTP ${r.code} from ${U.redact(url)}")
            return JSONObject(r.body!!.string())
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun <T> cached(key: String, ttlMs: Long, fn: () -> T): T {
        cache[key]?.let { if (System.currentTimeMillis() - it.at < ttlMs) return it.value as T }
        val v = fn()
        if (v != null) cache[key] = Hit(System.currentTimeMillis(), v as Any)
        return v
    }

    @Suppress("UNCHECKED_CAST")
    fun <T> cachedOrNull(key: String, ttlMs: Long = Long.MAX_VALUE): T? =
        cache[key]?.takeIf { System.currentTimeMillis() - it.at < ttlMs }?.value as? T

    fun invalidate(key: String) { cache.remove(key) }
    fun invalidateAll() { cache.clear() }


    fun base(manifestUrl: String) = manifestUrl.replace(Regex("/manifest\\.json(\\?.*)?$", RegexOption.IGNORE_CASE), "")
    private fun idPart(id: String) = if (Regex("^[\\w:.-]+$").matches(id)) id else URLEncoder.encode(id, "UTF-8")

    fun sourceJson(url: String, timeoutMs: Long, agent: String = ua): JSONObject {
        if (!url.startsWith("nemesis-source://")) return getJson(url, timeoutMs, agent = agent)
        val current = cfg.serverSource ?: throw ApiError(400, "Shared source disconnected.")
        val prefix = base(current) + "/"
        require(url.startsWith(prefix)) { "Shared source changed. Search again." }
        return Core.nemesis.sourceResource(url.removePrefix(prefix), timeoutMs)
    }

    fun manifest(url: String): JSONObject = try {
        cached("manifest:$url", 3_600_000) { sourceJson(url, 8_000) }
    } catch (e: Exception) {
        JSONObject().put("name", U.redact(url)).put("_error", e.message ?: "error")
    }

    fun streams(manifestUrl: String, type: String, id: String): List<JSONObject> {
        val url = "${base(manifestUrl)}/stream/$type/${idPart(id)}.json"
        // AIOStreams adds its parsed facts (streamData) for clients whose agent starts with "AIO"; stream rules use them.
        val agent = STREAM_DATA_AGENT + ua
        val j = try { sourceJson(url, cfg.sourceTimeoutMs, agent = agent) } catch (e: java.io.IOException) {
            // one retry: a first search often times out while the addon warms its caches
            try { sourceJson(url, cfg.sourceTimeoutMs, agent = agent) } catch (e2: java.io.InterruptedIOException) { throw java.io.IOException("timed out after ${cfg.sourceTimeoutMs / 1000} s") }
        } catch (e: HttpException) {
            if (e.status >= 500 || e.status == 429) { Thread.sleep(1500); sourceJson(url, cfg.sourceTimeoutMs, agent = agent) } else throw e
        }
        val a = j.optJSONArray("streams") ?: JSONArray()
        return List(a.length()) { a.getJSONObject(it) }
    }

    /** Addon subtitles request. With the video's OpenSubtitles hash + size, addons can return subtitles made for this exact file. */
    fun subtitles(manifestUrl: String, type: String, id: String, filename: String?, videoHash: String? = null, videoSize: Long = 0, timeoutMs: Long = minOf(cfg.subtitleTimeoutMs, 60_000)): List<JSONObject> {
        val b = "${base(manifestUrl)}/subtitles/$type/${idPart(id)}"
        fun enc(v: String) = URLEncoder.encode(v, "UTF-8").replace("+", "%20")
        val extras = buildList {
            if (!videoHash.isNullOrEmpty() && videoSize > 0) add("videoHash=$videoHash&videoSize=$videoSize" + (if (!filename.isNullOrEmpty()) "&filename=${enc(filename)}" else ""))
            if (!filename.isNullOrEmpty()) add("filename=${enc(filename)}")
        }
        for (x in extras) runCatching {
            val a = sourceJson("$b/$x.json", timeoutMs).optJSONArray("subtitles")
            if (a != null && a.length() > 0) return List(a.length()) { a.getJSONObject(it) }
        }
        val a = sourceJson("$b.json", timeoutMs).optJSONArray("subtitles") ?: JSONArray()
        return List(a.length()) { a.getJSONObject(it) }
    }

    fun meta(type: String, imdbId: String): JSONObject? = metadata.meta(type, imdbId)

    companion object {
        /** Agent prefix that asks an AIOStreams instance for each stream's parsed facts (its `streamData`). */
        const val STREAM_DATA_AGENT = "AIOStreams-compatible "
    }
}
