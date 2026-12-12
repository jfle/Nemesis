package gr.fletouris.nemesis.core

class FakeClock(var now: Long = 1_000_000L) : Clock { override fun nowMs() = now }

class MemStore : TokenStore {
    val map = mutableMapOf<SessionKey, StoredSession>()
    override fun load(key: SessionKey) = map[key]
    override fun save(session: StoredSession) { map[session.key] = session }
    override fun clear(key: SessionKey) { map.remove(key) }
}

/** Scripted transport: handler gets each request and returns a response; all requests are recorded. */
class FakeHttp(val handler: (HttpRequest) -> HttpResponse) : HttpTransport {
    val requests = mutableListOf<HttpRequest>()
    override fun execute(request: HttpRequest): HttpResponse { requests += request; return handler(request) }
}

fun ok(body: String, status: Int = 200, headers: Map<String, String> = emptyMap()) = HttpResponse(status, headers, body)
fun err(status: Int, code: String, detail: String? = null, headers: Map<String, String> = emptyMap()) = HttpResponse(status, headers,
    """{"error":{"code":"$code","message":"m"${if (detail != null) ""","details":{"code":"$detail"}""" else ""}},"requestId":"r"}""")
fun login(access: String, refresh: String, profile: String = "p1", ttl: Int = 900) =
    """{"accessToken":"$access","refreshToken":"$refresh","tokenType":"Bearer","expiresIn":$ttl,"refreshExpiresIn":15552000,"profile":{"id":"$profile","name":"Living room"}}"""
