package gr.fletouris.nemesis.core

import kotlinx.serialization.json.*

data class InstanceInfo(val name: String, val version: String, val instanceId: String, val metadataConfigured: Boolean)

/**
 * Authenticated AtlasMedia API client for one server instance and (once signed in) one profile.
 * Bearer auth, proactive refresh at 80% of the access TTL, single-flight refresh with rotation,
 * and error mapping per the server contract (docs/nemesis-openapi.yaml). Never logs tokens.
 */
class NemesisClient(
    private val http: HttpTransport,
    private val store: TokenStore,
    private val clock: Clock = SystemClock,
    @Volatile var baseUrl: String,
) {
    @Volatile var key: SessionKey? = null
    private val refreshLock = Any()

    /** Unauthenticated call. Returns the parsed JSON body for any 2xx; throws a mapped exception otherwise. */
    fun call(method: String, path: String, query: Map<String, String?> = emptyMap(), body: JsonElement? = null,
             auth: Boolean = true, timeoutMs: Int = 15_000): Response {
        var attempt = 0
        while (true) {
            val token = if (auth) validAccessToken() else null
            val res = send(method, path, query, body, token, timeoutMs)
            if (res.status == 401 && auth && attempt == 0) {
                val reason = errorReason(res)
                if (reason in DEAD_REASONS) throw dead(res)
                attempt++
                refresh(token)
                continue
            }
            return mapped(res)
        }
    }

    class Response(val status: Int, val json: JsonObject, val headers: Map<String, String>)

    fun instanceInfo(): InstanceInfo {
        val j = call("GET", "/api", auth = false).json
        return InstanceInfo(
            j.str("name") ?: "AtlasMedia", j.str("version") ?: "", j.str("instanceId")
                ?: throw NemesisException("Server did not report an instanceId"),
            (j["config"] as? JsonObject)?.str("metadata") == "configured",
        )
    }

    /** A current access token for a streaming request (SSE), refreshed first when it is close to expiry. */
    fun bearer(): String = validAccessToken()

    fun logout() {
        val k = key ?: return
        runCatching { call("POST", "/api/auth/logout") }
        store.clear(k)
    }

    // ---------------------------------------------------------------- internals

    private fun send(method: String, path: String, query: Map<String, String?>, body: JsonElement?, token: String?, timeoutMs: Int = 15_000): HttpResponse {
        val headers = buildMap {
            put("accept", "application/json")
            if (body != null) put("content-type", "application/json")
            if (token != null) put("authorization", "Bearer $token")
        }
        return http.execute(HttpRequest(method, joinUrl(baseUrl, path, query), headers, body?.toString(), timeoutMs))
    }

    private fun validAccessToken(): String {
        val k = key ?: throw SessionDeadException("Not paired with a server.")
        var s = store.load(k) ?: throw SessionDeadException("Not paired with a server.")
        if (clock.nowMs() >= s.accessIssuedAtMs + (s.accessTtlMs * 0.8).toLong()) {
            refresh(s.accessToken)
            s = store.load(k) ?: throw SessionDeadException("Not paired with a server.")
        }
        return s.accessToken
    }

    /** Single flight: if another caller already rotated the token, reuse it instead of refreshing again. */
    private fun refresh(usedToken: String?) {
        synchronized(refreshLock) {
            val k = key ?: throw SessionDeadException("Not paired with a server.")
            val current = store.load(k) ?: throw SessionDeadException("Not paired with a server.")
            if (usedToken != null && current.accessToken != usedToken) return
            val res = send("POST", "/api/auth/refresh", emptyMap(),
                buildJsonObject { put("refreshToken", current.refreshToken) }, null)
            if (res.status == 401 || res.status == 400) {
                store.clear(k); throw dead(res)
            }
            val ok = mapped(res).json
            store.save(sessionFrom(k, ok, current.profileName, current))
        }
    }

    internal fun sessionFrom(k: SessionKey, j: JsonObject, name: String?, previous: StoredSession? = null): StoredSession {
        val ttl = (j["expiresIn"]?.jsonPrimitive?.longOrNull ?: 900L) * 1000
        val refreshTtl = j["refreshExpiresIn"]?.jsonPrimitive?.longOrNull?.let { it * 1000 }
        val now = clock.nowMs()
        return StoredSession(
            key = k,
            accessToken = j.str("accessToken") ?: throw NemesisException("Server returned no access token"),
            refreshToken = j.str("refreshToken") ?: throw NemesisException("Server returned no refresh token"),
            accessIssuedAtMs = now, accessTtlMs = ttl,
            // Always keep the server's value per session; never assume a fixed lifetime.
            refreshExpiresAtMs = refreshTtl?.let { now + it } ?: previous?.refreshExpiresAtMs,
            profileName = (j["profile"] as? JsonObject)?.str("name") ?: name,
        )
    }

    private fun mapped(res: HttpResponse): Response {
        val json = parseObject(res.body)
        if (res.status in 200..299) return Response(res.status, json, res.headers)
        val err = json["error"] as? JsonObject
        val msg = err?.str("message") ?: "Request failed (HTTP ${res.status})"
        val reqId = json.str("requestId")
        if (res.status == 429) {
            throw RateLimitedException(res.headers["retry-after"]?.toIntOrNull() ?: 5, reqId)
        }
        throw NemesisException(msg, res.status, errorReason(res), reqId)
    }

    private fun dead(res: HttpResponse): SessionDeadException {
        val err = parseObject(res.body)["error"] as? JsonObject
        return SessionDeadException(err?.str("message") ?: "Your session has expired. Pair this device again.", errorReason(res))
    }

    /** `error.details.code` wins over `error.code` (migration doc 4.2). */
    private fun errorReason(res: HttpResponse): String? {
        val err = parseObject(res.body)["error"] as? JsonObject ?: return null
        return (err["details"] as? JsonObject)?.str("code") ?: err.str("code")
    }

    companion object {
        val DEAD_REASONS = setOf("invalid_grant", "session_revoked", "token_revoked")
        internal fun parseObject(body: String): JsonObject =
            runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: JsonObject(emptyMap())
    }
}

internal fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
