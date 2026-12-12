package gr.fletouris.nemesis.core

import org.junit.Assert.*
import org.junit.Test

class UrlsTest {
    @Test fun keepsIngressPrefixWithOneSlash() {
        assertEquals("https://x.ui.nabu.casa/api/hassio_ingress/tok/api/auth/me",
            joinUrl("https://x.ui.nabu.casa/api/hassio_ingress/tok/", "/api/auth/me"))
        assertEquals("http://h:8787/api?a=b%20c", joinUrl("http://h:8787", "api", mapOf("a" to "b c", "n" to null)))
    }
}

class WatchedFieldTest {
    private val ids = listOf("tt1:1:1", "tt1:1:2", "tt1:1:3", "tt1:2:1", "tt1:2:2")

    @Test fun roundTrip() {
        val w = setOf("tt1:1:2", "tt1:2:1")
        assertEquals(w, WatchedField.decode(WatchedField.encode(w, ids)!!, ids))
    }
    @Test fun emptyEncodesToNull() = assertNull(WatchedField.encode(emptySet(), ids))
    @Test fun anchorRealignsWhenSpecialPrepended() {
        val w = setOf("tt1:1:1", "tt1:2:1")
        val field = WatchedField.encode(w, ids)!!
        assertEquals(w, WatchedField.decode(field, listOf("tt1:0:1") + ids))
    }
    @Test fun anchorMissingFallsBackBySeasonEpisode() {
        val field = WatchedField.encode(setOf("ttOLD:1:1", "ttOLD:1:3"), listOf("ttOLD:1:1", "ttOLD:1:2", "ttOLD:1:3"))!!
        assertEquals(setOf("tt1:1:1", "tt1:1:3"), WatchedField.decode(field, ids))
    }
    @Test fun anchorNotFoundAtAllIsEmpty() =
        assertEquals(emptySet<String>(), WatchedField.decode("zzz:3:eJwDAAAAAAE=", ids))
    @Test fun garbageIsEmpty() = assertEquals(emptySet<String>(), WatchedField.decode("nope", ids))
    @Test fun ordersSpecialsFirst() =
        assertEquals(listOf("tt1:0:1", "tt1:1:1", "tt1:1:2", "tt1:2:1"), WatchedField.order(listOf("tt1:2:1", "tt1:1:2", "tt1:0:1", "tt1:1:1")))
}

class ClientTest {
    private val key = SessionKey("inst", "p1")
    private fun session(clock: FakeClock, access: String = "A1", refresh: String = "R1") =
        StoredSession(key, access, refresh, clock.now, 900_000, null)

    private fun setup(handler: (HttpRequest) -> HttpResponse): Triple<NemesisClient, MemStore, FakeHttp> {
        val clock = FakeClock(); val store = MemStore(); store.save(session(clock))
        val http = FakeHttp(handler)
        val c = NemesisClient(http, store, clock, "https://h/prefix"); c.key = key
        return Triple(c, store, http)
    }

    @Test fun sendsBearerAndUsesPrefix() {
        val (c, _, http) = setup { ok("""{"x":1}""") }
        c.call("GET", "/api/auth/me")
        assertEquals("https://h/prefix/api/auth/me", http.requests[0].url)
        assertEquals("Bearer A1", http.requests[0].headers["authorization"])
    }

    @Test fun refreshesOn401TokenExpiredOnceAndRotates() {
        var calls = 0
        val (c, store, http) = setup { r ->
            when {
                r.url.endsWith("/auth/refresh") -> ok(login("A2", "R2"))
                r.headers["authorization"] == "Bearer A1" -> { calls++; err(401, "unauthorized", "token_expired") }
                else -> ok("""{"ok":true}""")
            }
        }
        assertEquals(200, c.call("GET", "/api/x").status)
        assertEquals(1, calls)
        assertEquals("R2", store.load(key)!!.refreshToken)
        assertEquals(1, http.requests.count { it.url.endsWith("/auth/refresh") })
    }

    @Test fun refreshesProactivelyAt80Percent() {
        val clock = FakeClock(); val store = MemStore(); store.save(session(clock))
        val http = FakeHttp { r -> if (r.url.endsWith("/auth/refresh")) ok(login("A2", "R2")) else ok("{}") }
        val c = NemesisClient(http, store, clock, "https://h"); c.key = key
        clock.now += 900_000 * 8 / 10 + 1
        c.call("GET", "/api/x")
        assertEquals("Bearer A2", http.requests.last().headers["authorization"])
    }

    @Test fun deadSessionClearsTokens() {
        val (c, store, _) = setup { r ->
            if (r.url.endsWith("/auth/refresh")) err(401, "unauthorized", "invalid_grant") else err(401, "unauthorized", "token_expired")
        }
        assertThrows { c.call("GET", "/api/x") }.let { assertTrue(it is SessionDeadException) }
        assertNull(store.load(key))
    }

    @Test fun revokedSessionIsDeadWithoutRefreshAttempt() {
        val (c, _, http) = setup { err(401, "unauthorized", "session_revoked") }
        assertTrue(assertThrows { c.call("GET", "/api/x") } is SessionDeadException)
        assertEquals(1, http.requests.size)
    }

    @Test fun rateLimitCarriesRetryAfter() {
        val (c, _, _) = setup { err(429, "too_many_requests", null, mapOf("retry-after" to "7")) }
        assertEquals(7, (assertThrows { c.call("GET", "/api/x") } as RateLimitedException).retryAfterSec)
    }

    @Test fun refreshIsSingleFlightAcrossThreads() {
        val clock = FakeClock(); val store = MemStore(); store.save(session(clock))
        var refreshes = 0
        val http = object : HttpTransport {
            override fun execute(request: HttpRequest): HttpResponse {
                if (request.url.endsWith("/auth/refresh")) { synchronized(this) { refreshes++ }; Thread.sleep(50); return ok(login("A2", "R2")) }
                return if (request.headers["authorization"] == "Bearer A1") err(401, "unauthorized", "token_expired") else ok("{}")
            }
        }
        val c = NemesisClient(http, store, clock, "https://h"); c.key = key
        val ts = (1..6).map { Thread { c.call("GET", "/api/x") }.also { it.start() } }
        ts.forEach { it.join() }
        assertEquals(1, refreshes)
    }

    private fun assertThrows(f: () -> Unit): Throwable = try { f(); fail("expected exception"); error("") } catch (e: Throwable) { e }
}

class PairingTest {
    @Test fun pendingThenApprovedSavesSessionOnceUnderInstanceAndProfile() {
        var polls = 0
        val http = FakeHttp { r ->
            when {
                r.url.endsWith("/device/start") -> ok("""{"deviceCode":"dc","userCode":"ABCD-1234","verificationUri":"https://h/device","verificationUriComplete":"https://h/device?code=ABCD-1234","interval":2,"expiresIn":600}""", 201)
                else -> if (++polls < 2) ok("""{"status":"pending","interval":3}""", 202) else ok(login("A", "R", "profX"))
            }
        }
        val store = MemStore(); val clock = FakeClock()
        val client = NemesisClient(http, store, clock, "https://h")
        val pairing = Pairing(client, store, clock)
        val ch = pairing.start("Living room TV", "androidtv")
        assertEquals("https://h/device?code=ABCD-1234", ch.verificationUriComplete)
        assertEquals(PairingPoll.Pending(3), pairing.poll(ch, "inst"))
        val done = pairing.poll(ch, "inst") as PairingPoll.Approved
        assertEquals(SessionKey("inst", "profX"), done.session.key)
        assertEquals(SessionKey("inst", "profX"), client.key)
        assertNotNull(store.load(SessionKey("inst", "profX")))
    }

    @Test fun secondApprovedPollIs409AndEndsPairing() {
        val http = FakeHttp { err(409, "conflict") }
        val client = NemesisClient(http, MemStore(), FakeClock(), "https://h")
        val ch = PairingChallenge("dc", "U", "u", "u", 2, Long.MAX_VALUE)
        try { Pairing(client, MemStore(), FakeClock()).poll(ch, "inst"); fail() } catch (e: PairingEndedException) { assertEquals(409, e.status) }
    }

    @Test fun expiredChallengeEndsWithoutNetwork() {
        val http = FakeHttp { fail("no request expected"); ok("") }
        val clock = FakeClock()
        val ch = PairingChallenge("dc", "U", "u", "u", 2, clock.now - 1)
        try { Pairing(NemesisClient(http, MemStore(), clock, "https://h"), MemStore(), clock).poll(ch, "i"); fail() } catch (e: PairingEndedException) { assertEquals(410, e.status) }
    }
}
