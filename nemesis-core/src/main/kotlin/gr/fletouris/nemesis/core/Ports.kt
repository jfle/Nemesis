package gr.fletouris.nemesis.core

/** Minimal HTTP port. Android and Windows implement it with OkHttp, a web player with fetch. */
data class HttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
    val timeoutMs: Int = 15_000,
)

/** Header names are lower-cased by the implementation. */
data class HttpResponse(val status: Int, val headers: Map<String, String>, val body: String)

interface HttpTransport {
    /** Throws [java.io.IOException] on network failure. Any HTTP status is a normal response. */
    fun execute(request: HttpRequest): HttpResponse
}

interface Clock { fun nowMs(): Long }

object SystemClock : Clock { override fun nowMs() = System.currentTimeMillis() }

/** Tokens are keyed by server instance and profile, never by URL. */
data class SessionKey(val instanceId: String, val profileId: String)

data class StoredSession(
    val key: SessionKey,
    val accessToken: String,
    val refreshToken: String,
    val accessIssuedAtMs: Long,
    val accessTtlMs: Long,
    val refreshExpiresAtMs: Long?,
    val profileName: String? = null,
)

/**
 * Secure storage port. Implementations must use platform secret storage (Android Keystore, Windows
 * Credential Locker/DPAPI) and the data must never be replicated or backed up with app settings.
 */
interface TokenStore {
    fun load(key: SessionKey): StoredSession?
    fun save(session: StoredSession)
    fun clear(key: SessionKey)
}
