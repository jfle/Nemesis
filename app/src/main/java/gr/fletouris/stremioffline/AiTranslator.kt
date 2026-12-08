package gr.fletouris.stremioffline

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Translates subtitle batches in the configured provider order. A provider that fails is skipped for a
 * few minutes so the rest of the file doesn't wait on it again.
 */
class AiTranslator(private val store: AiStore, http: OkHttpClient = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).build(), private val chatgpt: ChatGptAuth? = null, private val xai: XaiAuth? = null) {
    private val http = http.newBuilder().followRedirects(false).followSslRedirects(false).build()
    data class Prov(val id: String, val kind: String, val type: String, val model: String, val baseUrl: String, val key: String, val local: Boolean, val cred: String = "") {
        val label: String get() = if (local) "Local model" else AiKinds.all[kind]?.label ?: kind
    }
    class AiError(msg: String, val status: Int = 0, val body: String = "") : Exception(msg)
    class Result(val cues: List<Cue>, val failed: Int, val used: Map<String, Int>, val lastError: String?)
    internal var diagnostics: Diagnostics? = null

    private val cool = ConcurrentHashMap<String, Long>()
    private val coolMs = 5 * 60_000L
    @Volatile private var localCheck: Triple<String, Long, String?>? = null // url, time, error (null = fine)

    // ------------------------------------------------------------------ local model: one check per session
    // The local model can lead the provider list or serve as its fallback. A plain TCP connect to its
    // port (≤ 1.2 s) answers that once per app session: online stays online until a call fails outright, offline
    // is looked at again after 3 minutes (the PC may have been switched on). Away from home this costs one quick
    // check instead of a timeout on every batch.
    private class Session(val url: String, val up: Boolean, val why: String?, val at: Long)
    @Volatile private var session: Session? = null

    internal fun portOpen(url: String, timeoutMs: Int = 1200): Boolean = runCatching {
        val u = java.net.URI(url)
        val port = if (u.port > 0) u.port else if (u.scheme.equals("https", true)) 443 else 80
        java.net.Socket().use { it.connect(java.net.InetSocketAddress(u.host, port), timeoutMs) }
        true
    }.getOrDefault(false)

    /** Is the local model usable this session? (checked once, see above) */
    fun localUp(force: Boolean = false): Boolean {
        val url = store.localUrl.trimEnd('/')
        if (url.isBlank()) return false
        val s = session
        if (!force && s != null && s.url == url && (s.up || System.currentTimeMillis() - s.at < 3 * 60_000)) return s.up
        val up = portOpen(url)
        if (!up) diagnostics?.error("Translation: local server unreachable")
        session = Session(url, up, if (up) null else "port closed — PC off, asleep or LM Studio's server not started", System.currentTimeMillis())
        return up
    }

    private fun markLocalDown(why: String) { session = Session(store.localUrl.trimEnd('/'), false, why, System.currentTimeMillis()) }

    /** For Settings: "online" / "offline — why" for this session, or null when no local model is set. */
    fun localStatus(): String? {
        if (store.localUrl.isBlank()) return null
        val s = session ?: return "not checked yet"
        return if (s.up) {
            if (store.localModelFirst) "online, used first" else "online, used after the configured providers"
        } else "offline — ${s.why}; using the cloud providers in order"
    }

    fun chain(): List<Prov> {
        val out = mutableListOf<Prov>()
        val localFirst = store.localModelFirst
        val local = if (store.localUrl.isNotBlank() && localUp()) {
            Prov("local", "custom", "openai", store.localModel.ifBlank { AiKinds.LOCAL_MODEL }, store.localUrl.trimEnd('/'), "", true)
        } else null
        if (local != null && localFirst) out += local
        for (e in store.entries) {
            if (!e.enabled) continue
            val k = AiKinds.all[e.kind] ?: continue
            val key = store.keyOf(e)
            if (!store.usable(e)) continue
            if (e.kind == "chatgpt" && chatgpt?.summary(e.credId)?.optBoolean("needsReauth") == true) continue
            val base = if (e.kind == "chatgpt") ChatGptAuth.RESOURCE else e.baseUrl.ifBlank { k.baseUrl }.trimEnd('/')
            out += Prov(e.id, e.kind, k.type, e.model.ifBlank { k.model }, base, key, false, e.credId)
        }
        if (local != null && !localFirst) out += local
        return out
    }

    // ------------------------------------------------------------------ prompt + parsing
    fun systemPrompt(lang: String, extra: String = ""): String = listOf(
        "You are a professional film and TV subtitle translator. Translate the source subtitles into natural, fluent, spoken $lang.",
        "Rules:",
        "- Translate every entry. Keep the same keys; never merge, split, skip or reorder entries.",
        "- Keep subtitles concise and natural for on-screen reading; match the tone, register and slang of the original.",
        "- Preserve line breaks inside an entry where sensible, and keep formatting tags such as <i>, </i>, <b>, {\\an8} unchanged.",
        "- Keep names of people and places as commonly rendered in the target language.",
        "- Sound effects / speaker labels in brackets, e.g. [DOOR SLAMS], should be translated too.",
        "- Use correct $lang orthography and punctuation" + (if (lang == "Greek") " (accents/τόνοι, and \";\" as the Greek question mark)." else "."),
        "- \"context\" entries are only for understanding; do not translate or return them.",
        if (extra.isNotBlank()) "Additional instructions from the user: $extra" else "",
        "Reply with ONLY a JSON object mapping each key of \"lines\" to its translation, e.g. {\"1\":\"...\",\"2\":\"...\"}. No markdown, no comments.",
    ).filter { it.isNotEmpty() }.joinToString("\n")

    companion object {
        private val THINK = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)
        private val THINK_TAIL = Regex("^[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)
        fun stripThinking(s: String) = s.replace(THINK, "").replace(THINK_TAIL, "").trim()

        /** Reads the model's JSON answer; salvages "key":"value" pairs from slightly broken JSON that small local models produce. */
        fun parseModelJson(text: String): Map<String, String> {
            val t = text.trim().replace(Regex("^```(?:json)?\\s*", RegexOption.IGNORE_CASE), "").replace(Regex("```\\s*$"), "")
            val s = t.indexOf('{'); val e = t.lastIndexOf('}')
            if (s < 0 || e <= s) {
                val a1 = t.indexOf('['); val a2 = t.lastIndexOf(']')
                if (a1 >= 0 && a2 > a1) {
                    val arr = JSONArray(t.substring(a1, a2 + 1))
                    return (0 until arr.length()).associate { (it + 1).toString() to (arr.opt(it) as? String ?: (arr.opt(it) as? JSONObject)?.optString("text").orEmpty()) }
                }
                throw AiError("Model reply did not contain JSON")
            }
            var obj: JSONObject? = runCatching { JSONObject(t.substring(s, e + 1)) }.getOrNull()
            if (obj == null) {
                val salvage = JSONObject()
                Regex("(?:^|[{,\\s])\"?(\\d+)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").findAll(t).forEach { m ->
                    salvage.put(m.groupValues[1], runCatching { JSONObject("{\"v\":\"${m.groupValues[2]}\"}").getString("v") }.getOrDefault(m.groupValues[2]))
                }
                if (salvage.length() == 0) throw AiError("Model reply was not valid JSON")
                obj = salvage
            }
            for (k in listOf("lines", "translations", "translation", "result")) obj!!.optJSONObject(k)?.let { obj = it }
            val o = obj!!
            return o.keys().asSequence().associateWith { o.opt(it)?.toString().orEmpty() }
        }

        fun makeBatches(cues: List<Cue>, size: Int = 20, maxChars: Int = 6000): List<List<Int>> {
            val out = mutableListOf<List<Int>>(); var cur = mutableListOf<Int>(); var chars = 0
            for (i in cues.indices) {
                val n = cues[i].text.length + 20
                if (cur.isNotEmpty() && (cur.size >= size || chars + n > maxChars)) { out += cur; cur = mutableListOf(); chars = 0 }
                cur += i; chars += n
            }
            if (cur.isNotEmpty()) out += cur
            return out
        }
    }

    // ------------------------------------------------------------------ HTTP
    private val JSON = "application/json; charset=utf-8".toMediaType()

    private fun post(url: String, headers: Map<String, String>, body: JSONObject, timeoutMs: Long, retries: Int): JSONObject {
        var attempt = 0
        while (true) {
            val client = http.newBuilder().callTimeout(timeoutMs, TimeUnit.MILLISECONDS).readTimeout(timeoutMs, TimeUnit.MILLISECONDS).build()
            val req = Request.Builder().url(url).post(body.toString().toRequestBody(JSON)).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
            try {
                client.newCall(req).execute().use { r ->
                    val text = r.body?.string().orEmpty()
                    if (r.isSuccessful) return runCatching { JSONObject(text) }.getOrElse { throw AiError("Invalid JSON from ${r.request.url.host}") }
                    if ((r.code == 429 || r.code >= 500) && attempt < retries) {
                        val ra = r.header("retry-after")?.toDoubleOrNull() ?: 0.0
                        Thread.sleep(minOf(30_000L, maxOf((ra * 1000).toLong(), 2000L shl attempt)))
                        attempt++; return@use
                    }
                    val msg = runCatching { JSONObject(text).let { j -> j.optJSONObject("error")?.optString("message") ?: j.optString("message").ifBlank { j.optString("error") } } }.getOrNull()
                    throw AiError("HTTP ${r.code}: ${(msg?.takeIf { it.isNotBlank() } ?: text).take(300)}", r.code, text)
                }
            } catch (e: AiError) { throw e
            } catch (e: java.io.IOException) {
                if (attempt < retries) { Thread.sleep(1500L shl attempt); attempt++; continue }
                throw AiError("Network error contacting ${url.substringAfter("://").substringBefore('/')}: ${e.message}")
            }
        }
    }

    private fun schema(keys: List<String>) = JSONObject().put("type", "object")
        .put("properties", JSONObject().apply { keys.forEach { put(it, JSONObject().put("type", "string")) } })
        .put("required", JSONArray(keys)).put("additionalProperties", false)

    private fun chatOpenAi(p: Prov, system: String, user: String, keys: List<String>, quick: Boolean): String {
        val body = JSONObject().put("model", p.model).put("temperature", 0.3).put("messages", JSONArray()
            .put(JSONObject().put("role", "system").put("content", system)).put(JSONObject().put("role", "user").put("content", user)))
        // DeepSeek thinks before answering unless told not to (default effort: high), and that hidden reasoning is
        // billed as output. Subtitle translation needs none of it: off, so a batch costs only its translation.
        if (p.kind == "deepseek") body.put("thinking", JSONObject().put("type", "disabled"))
        if (p.local) {
            body.put("reasoning_effort", "none")
            if (keys.isNotEmpty()) body.put("response_format", JSONObject().put("type", "json_schema").put("json_schema",
                JSONObject().put("name", "subtitle_translations").put("strict", true).put("schema", schema(keys))))
        }
        val headers = mutableMapOf("Content-Type" to "application/json")
        if (p.key.isNotEmpty()) headers["Authorization"] = "Bearer ${p.key}"
        if (p.kind == "openrouter") { headers["HTTP-Referer"] = "https://github.com/jfle/Nemesis"; headers["X-Title"] = "Nemesis Player" }
        repeat(4) {
            try {
                val j = post("${p.baseUrl}/chat/completions", headers, body, if (p.local) (if (quick) 30_000 else 600_000) else 180_000, if (p.local) 0 else 3)
                j.optJSONObject("usage")?.let { u ->
                    android.util.Log.i("NemesisAI", "${p.label} tokens: in=${u.optInt("prompt_tokens")} (cached ${u.optInt("prompt_cache_hit_tokens")}) " +
                        "out=${u.optInt("completion_tokens")} (reasoning ${u.optJSONObject("completion_tokens_details")?.optInt("reasoning_tokens") ?: 0})")
                }
                val c = j.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.opt("content")
                val text = when (c) {
                    is JSONArray -> (0 until c.length()).joinToString("") { c.optJSONObject(it)?.optString("text").orEmpty() }
                    else -> c?.toString().orEmpty()
                }
                return stripThinking(text)
            } catch (e: AiError) {
                when {
                    e.status == 400 && Regex("temperature", RegexOption.IGNORE_CASE).containsMatchIn(e.body) && body.has("temperature") -> body.remove("temperature")
                    e.status == 400 && Regex("reasoning", RegexOption.IGNORE_CASE).containsMatchIn(e.body) && body.has("reasoning_effort") -> body.remove("reasoning_effort")
                    e.status == 400 && Regex("thinking", RegexOption.IGNORE_CASE).containsMatchIn(e.body) && body.has("thinking") -> body.remove("thinking")
                    e.status == 400 && Regex("response_format|json_schema|grammar|schema", RegexOption.IGNORE_CASE).containsMatchIn(e.body) && body.has("response_format") -> body.remove("response_format")
                    else -> throw e
                }
            }
        }
        throw AiError("Request failed")
    }

    private fun chatAnthropic(p: Prov, system: String, user: String): String {
        val j = post("${p.baseUrl}/messages", mapOf("x-api-key" to p.key, "anthropic-version" to "2023-06-01", "Content-Type" to "application/json"),
            JSONObject().put("model", p.model).put("max_tokens", 8192).put("temperature", 0.3).put("system", system)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", user))), 180_000, 3)
        val c = j.optJSONArray("content") ?: JSONArray()
        return (0 until c.length()).mapNotNull { c.optJSONObject(it) }.filter { it.optString("type") == "text" }.joinToString("") { it.optString("text") }
    }

    private fun chatGemini(p: Prov, system: String, user: String): String {
        val cats = listOf("HARM_CATEGORY_HARASSMENT", "HARM_CATEGORY_HATE_SPEECH", "HARM_CATEGORY_SEXUALLY_EXPLICIT", "HARM_CATEGORY_DANGEROUS_CONTENT")
        val model = p.model.removePrefix("models/")
        val j = post("${p.baseUrl}/models/${java.net.URLEncoder.encode(model, "UTF-8")}:generateContent", mapOf("x-goog-api-key" to p.key, "Content-Type" to "application/json"),
            JSONObject().put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", user)))))
                .put("generationConfig", JSONObject().put("temperature", 0.3).put("responseMimeType", "application/json"))
                .put("safetySettings", JSONArray(cats.map { JSONObject().put("category", it).put("threshold", "BLOCK_NONE") })), 180_000, 3)
        val parts = j.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            ?: throw AiError("Gemini returned no content")
        return (0 until parts.length()).joinToString("") { parts.optJSONObject(it)?.optString("text").orEmpty() }
    }

    private val gptModel = ConcurrentHashMap<String, String>()

    internal fun chatGptReconnected(credential: String) {
        gptModel.remove(credential)
        store.entries.filter { it.kind == "chatgpt" && it.credId == credential }.forEach { cool.remove(it.id) }
    }

    private fun chatGptRequest(client: OkHttpClient, request: Request, credential: String): okhttp3.Response {
        val auth = chatgpt ?: throw AiError("ChatGPT sign-in is not available")
        val token = auth.accessToken(credential)
        fun execute(bearer: String) = client.newCall(request.newBuilder().header("Authorization", "Bearer $bearer").build()).execute()
        val first = execute(token)
        if (first.code != 401) return first
        first.close()
        return execute(auth.accessToken(credential, rejectedToken = token))
    }

    /** Models the signed-in plan can use; picks a small fast one when none is chosen. */
    fun chatgptModels(p: Prov): List<String> {
        val client = http.newBuilder().callTimeout(20, TimeUnit.SECONDS).followRedirects(false).build()
        val request = Request.Builder().url("${ChatGptAuth.RESOURCE}/models").build()
        chatGptRequest(client, request, p.cred).use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw AiError("HTTP ${r.code}: ${text.take(200)}", r.code, text)
            val j = JSONObject(text)
            val a = j.optJSONArray("models") ?: j.optJSONArray("data") ?: return emptyList()
            return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("visibility", "list") == "list" }
                .mapNotNull { it.optString("slug").ifBlank { it.optString("id") }.ifBlank { null } }
        }
    }

    private fun chatChatgpt(p: Prov, system: String, user: String, keys: List<String>): String {
        fun automaticModel(exclude: String? = null): String = gptModel.computeIfAbsent(p.cred) {
            val models = chatgptModels(p).filter { it != exclude }
            models.firstOrNull { Regex("mini|luna|flash", RegexOption.IGNORE_CASE).containsMatchIn(it) }
                ?: models.firstOrNull() ?: throw AiError("No model available on this ChatGPT plan")
        }
        val model = p.model.ifBlank { automaticModel() }
        val body = JSONObject().put("model", model).put("instructions", system).put("store", false).put("stream", true)
            .put("input", JSONArray().put(JSONObject().put("type", "message").put("role", "user").put("content", JSONArray().put(JSONObject().put("type", "input_text").put("text", user)))))
            .put("reasoning", JSONObject().put("effort", "low"))
        if (keys.isNotEmpty()) body.put("text", JSONObject().put("format", JSONObject().put("type", "json_schema").put("name", "subtitle_translations").put("strict", true).put("schema", schema(keys))))
        val client = http.newBuilder().callTimeout(90, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).followRedirects(false).build()
        var attempt = 0
        var rediscoveredModel = false
        while (attempt < 6) {
            val req = Request.Builder().url("${ChatGptAuth.RESOURCE}/responses").header("Accept", "text/event-stream")
                .post(body.toString().toRequestBody(JSON)).build()
            try {
                chatGptRequest(client, req, p.cred).use { r ->
                    if (r.isSuccessful) return readResponsesStream(r.body!!.source())
                    val text = r.body?.string().orEmpty()
                    when {
                        r.code == 429 && text.contains("usage_limit") -> throw AiError("Your ChatGPT plan usage limit for this app is reached. Check ChatGPT settings or try later.", 429, text)
                        p.model.isBlank() && !rediscoveredModel &&
                            (r.code == 404 || (r.code == 400 && text.contains("model_not_found"))) -> {
                            val rejected = body.getString("model")
                            gptModel.remove(p.cred, rejected)
                            body.put("model", automaticModel(rejected))
                            rediscoveredModel = true
                        }
                        r.code == 400 && Regex("reasoning", RegexOption.IGNORE_CASE).containsMatchIn(text) && body.has("reasoning") -> body.remove("reasoning")
                        r.code == 400 && Regex("text\\.format|json_schema|response_format", RegexOption.IGNORE_CASE).containsMatchIn(text) && body.has("text") -> body.remove("text")
                        (r.code == 429 || r.code >= 500) && attempt < 2 -> Thread.sleep(2000L shl attempt)
                        else -> throw AiError("HTTP ${r.code}: ${text.take(300)}", r.code, text)
                    }
                }
            } catch (e: java.io.IOException) {
                if (attempt >= 2) throw AiError("Network error contacting OpenAI: ${e.message}", 503)
                Thread.sleep(1500L shl attempt)
            }
            attempt++
        }
        throw AiError("OpenAI request failed")
    }

    private val xaiBaseOk = ConcurrentHashMap<String, String>()
    private fun responsesText(j: JSONObject): String {
        j.optString("output_text").takeIf { it.isNotEmpty() }?.let { return it }
        val out = j.optJSONArray("output") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until out.length()) { val o = out.optJSONObject(i) ?: continue
            if (o.optString("type") != "message") continue
            val c = o.optJSONArray("content") ?: continue
            for (k in 0 until c.length()) { val t = c.optJSONObject(k) ?: continue
                if (t.optString("type") == "output_text" || t.optString("type") == "text") sb.append(t.optString("text")) } }
        return sb.toString()
    }

    /** Grok through sign-in: xAI Responses API, public API first, then the Grok CLI proxy. */
    private fun chatXaiSignin(p: Prov, system: String, user: String, keys: List<String>): String {
        val auth = xai ?: throw AiError("Grok sign-in is not available")
        val body = JSONObject().put("model", p.model).put("store", false).put("temperature", 0.2)
            .put("input", JSONArray().put(JSONObject().put("role", "system").put("content", system)).put(JSONObject().put("role", "user").put("content", user)))
        if (keys.isNotEmpty()) body.put("text", JSONObject().put("format", JSONObject().put("type", "json_schema").put("name", "subtitle_translations").put("strict", true).put("schema", schema(keys))))
        val all = listOf("https://api.x.ai/v1", "https://cli-chat-proxy.grok.com/v1")
        val known = xaiBaseOk[p.cred]
        val bases = if (known != null) listOf(known) + all.filter { it != known } else all
        var refreshed = false; var last: AiError? = null
        for (base in bases) {
            var attempt = 0
            while (attempt < 6) {
                attempt++
                val token = try { auth.accessToken(p.cred) } catch (e: XaiAuth.AuthError) { throw AiError(e.message ?: "Grok sign-in failed") }
                val client = http.newBuilder().callTimeout(300, TimeUnit.SECONDS).readTimeout(300, TimeUnit.SECONDS).build()
                val req = Request.Builder().url("$base/responses").header("Authorization", "Bearer $token").post(body.toString().toRequestBody(JSON)).build()
                try {
                    client.newCall(req).execute().use { r ->
                        val text = r.body?.string().orEmpty()
                        if (r.isSuccessful) { xaiBaseOk[p.cred] = base; return responsesText(JSONObject(text)) }
                        last = AiError("HTTP ${r.code}: ${text.take(300)}", r.code, text)
                        when {
                            r.code == 401 && !refreshed -> { refreshed = true; try { auth.accessToken(p.cred, force = true) } catch (e: XaiAuth.AuthError) { throw AiError(e.message ?: "Grok sign-in failed") } }
                            r.code == 400 && Regex("temperature", RegexOption.IGNORE_CASE).containsMatchIn(text) && body.has("temperature") -> body.remove("temperature")
                            r.code == 400 && Regex("text\\.format|json_schema|response_format|structured", RegexOption.IGNORE_CASE).containsMatchIn(text) && body.has("text") -> body.remove("text")
                            (r.code == 429 || r.code >= 500) && attempt < 5 -> Thread.sleep(minOf(30_000L, 2000L shl attempt))
                            else -> attempt = 99
                        }
                    }
                } catch (e: java.io.IOException) {
                    if (attempt >= 3) throw AiError("Network error contacting xAI: ${e.message}")
                    Thread.sleep(1500L shl attempt)
                }
            }
        }
        val l = last
        if (l != null && (l.status == 401 || l.status == 403))
            throw AiError("xAI did not allow this account to use Grok through sign-in (it needs an active SuperGrok or X Premium plan that xAI has enabled for apps). Use an xAI API key instead.", l.status, l.body)
        throw l ?: AiError("xAI request failed")
    }

    private fun readResponsesStream(src: okio.BufferedSource): String {
        val text = StringBuilder(); var completed: JSONObject? = null; var failed: String? = null
        val block = StringBuilder()
        fun handle() {
            val data = block.lines().filter { it.startsWith("data:") }.joinToString("\n") { it.substring(5).trim() }
            block.setLength(0)
            if (data.isEmpty() || data == "[DONE]") return
            val j = runCatching { JSONObject(data) }.getOrNull() ?: return
            when (j.optString("type")) {
                "response.output_text.delta" -> text.append(j.optString("delta"))
                "response.completed" -> completed = j.optJSONObject("response") ?: JSONObject()
                "response.failed", "response.incomplete", "error" -> failed = j.optJSONObject("response")?.optJSONObject("error")?.optString("message")
                    ?: j.optJSONObject("response")?.optJSONObject("incomplete_details")?.optString("reason") ?: j.optJSONObject("error")?.optString("message") ?: j.optString("message").ifBlank { j.optString("type") }
            }
        }
        while (completed == null && failed == null) {
            val line = src.readUtf8Line() ?: break
            if (line.isEmpty()) handle() else block.append(line).append('\n')
        }
        if (block.isNotBlank()) handle()
        failed?.let { throw AiError("ChatGPT: $it") }
        val done = completed ?: throw AiError("ChatGPT response ended before it completed")
        if (text.isEmpty()) {
            val out = done.optJSONArray("output")
            for (i in 0 until (out?.length() ?: 0)) { val c = out!!.optJSONObject(i)?.optJSONArray("content") ?: continue
                for (k in 0 until c.length()) if (c.optJSONObject(k)?.optString("type") == "output_text") text.append(c.getJSONObject(k).optString("text")) }
        }
        return text.toString()
    }

    private fun chat(p: Prov, system: String, user: String, keys: List<String>, quick: Boolean = false): String {
        val endpoint = p.baseUrl.toHttpUrlOrNull() ?: throw AiError("Enter a valid translation provider URL")
        val loopback = endpoint.host in setOf("localhost", "127.0.0.1", "::1")
        if (endpoint.username.isNotEmpty() || endpoint.password.isNotEmpty()) throw AiError("Enter credentials in the provider settings")
        if (!p.local && !endpoint.isHttps && !loopback) throw AiError("Cloud translation providers require HTTPS")
        return when (p.type) {
            "chatgpt" -> chatChatgpt(p, system, user, keys)
            "xaisignin" -> chatXaiSignin(p, system, user, keys)
            "anthropic" -> chatAnthropic(p, system, user)
            "gemini" -> chatGemini(p, system, user)
            else -> chatOpenAi(p, system, user, keys, quick)
        }
    }

    /** The home model server answers and has the model loaded (LM Studio lists loaded models at /models). */
    private fun localReady(p: Prov): String? {
        val c = localCheck
        if (c != null && c.first == p.baseUrl && System.currentTimeMillis() - c.second < 20_000) return c.third
        val err = try {
            val client = http.newBuilder().callTimeout(10, TimeUnit.SECONDS).build()
            client.newCall(Request.Builder().url("${p.baseUrl}/models").build()).execute().use { r ->
                if (!r.isSuccessful) "HTTP ${r.code}"
                else {
                    val ids = runCatching { JSONObject(r.body?.string().orEmpty()).optJSONArray("data") }.getOrNull()
                    val found = ids == null || ids.length() == 0 || (0 until ids.length()).any { ids.optJSONObject(it)?.optString("id").equals(p.model, true) }
                    if (found) null else "model ${p.model} not loaded"
                }
            }
        } catch (e: Exception) { "not reachable (${e.javaClass.simpleName}: ${e.message})" }
        localCheck = Triple(p.baseUrl, System.currentTimeMillis(), err)
        return err
    }

    // ------------------------------------------------------------------ translation
    /**
     * Small models (Krikri) often number a later batch from 1 again ("1".."20" instead of "21".."40").
     * When none of the asked keys came back but the answer has exactly as many lines, map them back in order.
     */
    internal fun renumbered(res: Map<String, String>, keys: List<String>): Map<String, String> {
        if (res.isEmpty() || res.size != keys.size || res.keys.any { it in keys }) return res
        val ordered = res.entries.sortedWith(compareBy({ it.key.toIntOrNull() ?: Int.MAX_VALUE }, { it.key })).map { it.value }
        return keys.zip(ordered).toMap()
    }

    private fun translateLines(lines: Map<String, String>, context: List<String>, chain: List<Prov>, lang: String, extra: String,
                               used: MutableMap<String, Int>, errors: MutableList<String>, run: Diagnostics.TranslationRun): Map<String, String> {
        val system = systemPrompt(lang, extra)
        val translated = linkedMapOf<String, String>()
        var last: Exception? = null
        val now = System.currentTimeMillis()
        val ready = chain.filter { (cool[it.id] ?: 0) <= now }.ifEmpty { chain }
        for (p in ready) {
            val pending = lines.filterKeys { it !in translated }
            val keys = pending.keys.toList()
            val user = JSONObject().put("context", JSONArray(context)).put("lines", JSONObject(pending)).toString()
            val start = System.nanoTime()
            var got = 0
            try {
                if (p.local) localReady(p)?.let { why -> cool[p.id] = now + 60_000; throw AiError("Local model: $why") }
                val res = renumbered(parseModelJson(chat(p, system, user, keys, quick = p.local)), keys)
                val completed = res.filter { (key, text) -> key in pending && text.isNotBlank() }
                got = completed.size
                translated.putAll(completed)
                if (got > 0) synchronized(used) { used.merge(p.label, 1, Int::plus) }
                if (got == keys.size) { cool.remove(p.id); return translated }
                last = AiError("${p.label}: incomplete answer ($got/${keys.size} lines)")
                diagnostics?.error("Translation: ${p.label} returned an incomplete batch")
            } catch (e: Exception) {
                last = e
                diagnostics?.error("Translation: ${p.label} request failed", e, (e as? AiError)?.status?.takeIf { it > 0 })
                // the local server stopped answering (not just a bad answer): offline for the rest of the session check
                if (p.local && e is java.io.IOException) markLocalDown("stopped answering (${e.javaClass.simpleName})")
                val reconnect = e is ChatGptAuth.AuthError && e.fatal
                if (!reconnect && !(p.local && e is AiError && e.message?.startsWith("Local model") == true)) {
                    cool[p.id] = System.currentTimeMillis() + coolMs
                }
                synchronized(errors) { if (errors.size < 20) errors += "${p.label}: ${e.message}" }
            } finally {
                run.attempt(p.local, got, System.nanoTime() - start)
            }
        }
        if (translated.isNotEmpty()) return translated
        throw last ?: AiError("No AI provider is set up.")
    }

    private fun translateBatch(cues: List<Cue>, out: Array<String?>, idxs: List<Int>, chain: List<Prov>, lang: String, extra: String,
                               used: MutableMap<String, Int>, errors: MutableList<String>, failed: AtomicInteger,
                               run: Diagnostics.TranslationRun, depth: Int = 0) {
        val lines = LinkedHashMap<String, String>(); idxs.forEachIndexed { k, ci -> lines[(k + 1).toString()] = cues[ci].text }
        val first = idxs.first()
        val context = cues.subList(maxOf(0, first - 3), first).map { it.text }
        val result = try {
            translateLines(lines, context, chain, lang, extra, used, errors, run)
        } catch (e: Exception) {
            val unavailable = e is ChatGptAuth.AuthError || e is AiError && e.status in setOf(401, 403, 404, 429, 503)
            if (!unavailable && depth < 2 && idxs.size > 4) {
                val mid = (idxs.size + 1) / 2
                translateBatch(cues, out, idxs.subList(0, mid), chain, lang, extra, used, errors, failed, run, depth + 1)
                translateBatch(cues, out, idxs.subList(mid, idxs.size), chain, lang, extra, used, errors, failed, run, depth + 1)
            } else failed.addAndGet(idxs.size)
            return
        }
        val missing = mutableListOf<Int>()
        idxs.forEachIndexed { k, ci -> result[(k + 1).toString()]?.takeIf { it.isNotBlank() }?.let { out[ci] = it.replace("\\n", "\n").trim() } ?: missing.add(ci) }
        if (missing.isNotEmpty()) {
            if (depth < 2 && missing.size < idxs.size) translateBatch(cues, out, missing, chain, lang, extra, used, errors, failed, run, depth + 1) else failed.addAndGet(missing.size)
        }
    }

    /** Translates [cues] into [lang] ("Greek", …). Lines that couldn't be translated keep the source text. */
    fun translate(cues: List<Cue>, lang: String, extra: String = "", cancelled: () -> Boolean = { false }, progress: (done: Int, total: Int) -> Unit = { _, _ -> }): Result {
        val run = Diagnostics.TranslationRun(cues.size)
        var status = "Failed"
        var stopped = false
        try {
            return translateRun(cues, lang, extra, cancelled, progress, run) { stopped = true }.also {
                status = if (it.failed == 0) "Completed" else "Incomplete"
            }
        } catch (e: Exception) {
            if (stopped) status = "Cancelled"
            else diagnostics?.error("Subtitle translation failed", e)
            throw e
        } finally {
            diagnostics?.translations?.add(run.entry(status))
        }
    }

    private fun translateRun(cues: List<Cue>, lang: String, extra: String, cancelled: () -> Boolean,
                             progress: (Int, Int) -> Unit, run: Diagnostics.TranslationRun, onCancelled: () -> Unit): Result {
        val chain = chain()
        if (chain.isEmpty()) throw AiError("No AI provider is set up. Add one under Settings → AI subtitles.")
        val out = arrayOfNulls<String>(cues.size)
        val batches = makeBatches(cues)
        val used = HashMap<String, Int>(); val errors = ArrayList<String>(); val failed = AtomicInteger(0); val done = AtomicInteger(0)
        val threads = minOf(batches.size, if (chain.any { !it.local }) 4 else 2).coerceAtLeast(1)
        val pool = Executors.newFixedThreadPool(threads)
        try {
            val next = AtomicInteger(0)
            val workers = (0 until threads).map {
                Callable {
                    while (!cancelled()) {
                        val b = next.getAndIncrement(); if (b >= batches.size) break
                        translateBatch(cues, out, batches[b], chain, lang, extra, used, errors, failed, run)
                        progress(done.addAndGet(batches[b].size), cues.size)
                    }
                }
            }
            pool.invokeAll(workers).forEach { it.get() }
        } finally { pool.shutdownNow() }
        if (cancelled()) {
            onCancelled()
            throw AiError("Cancelled")
        }
        if (failed.get() >= cues.size) throw AiError(errors.firstOrNull() ?: "Every batch failed")
        return Result(cues.mapIndexed { i, c -> c.copy(text = out[i] ?: c.text) }, failed.get(), used, errors.lastOrNull())
    }

    /** One short request to check a provider works; returns the reply and how long it took. */
    fun test(p: Prov): Pair<String, Long> {
        val t0 = System.currentTimeMillis()
        if (p.local) { if (!localUp(force = true)) throw AiError("Local model: ${session?.why ?: "not reachable"}"); localReady(p)?.let { throw AiError("Local model: $it") } }
        val res = parseModelJson(chat(p, systemPrompt("Greek"), JSONObject().put("context", JSONArray()).put("lines", JSONObject().put("1", "Good evening, how are you?")).toString(), listOf("1")))
        return (res["1"] ?: throw AiError("The model answered without the translation")) to (System.currentTimeMillis() - t0)
    }
}
