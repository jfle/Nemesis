package gr.fletouris.stremioffline

import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class ChatGptAuthTest {
    @get:Rule val folder = TemporaryFolder()
    private val id = "test-credential-0001"
    private val registration = "oaiapp_fixture"
    private val subject = "fixture-account"
    private val permission = "openid chatgpt.tokens.use.direct"

    private fun credentials(dir: File, expiresInMs: Long = -1): File = File(dir, "$id.json").apply {
        writeText(JSONObject().put("client_id", registration).put("subject", subject)
            .put("email", "fixture@example.test").put("id_token", "prior-identity")
            .put("access_token", "old-access").put("refresh_token", "old-refresh").put("scope", permission)
            .put("expires_at", System.currentTimeMillis() + expiresInMs).toString())
    }

    private fun client(handler: (Request) -> Pair<Int, JSONObject>): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val request = chain.request()
            val (code, json) = handler(request)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("fixture")
                .body(json.toString().toResponseBody("application/json".toMediaType())).build()
        }.build()

    private fun form(request: Request): Map<String, String> {
        val body = request.body as FormBody
        return (0 until body.size).associate { body.name(it) to body.value(it) }
    }

    @Test fun expiredTokenIsRenewedOnceAndStoredWithItsReplacement() {
        val dir = folder.newFolder()
        val file = credentials(dir)
        val calls = AtomicInteger()
        val auth = ChatGptAuth(dir, client { request ->
            calls.incrementAndGet()
            val fields = form(request)
            assertEquals("refresh_token", fields["grant_type"])
            assertEquals(registration, fields["client_id"])
            assertEquals("old-refresh", fields["refresh_token"])
            assertFalse(fields.containsKey("scope"))
            200 to JSONObject().put("access_token", "new-access").put("refresh_token", "new-refresh").put("expires_in", 3600)
        }, { it }, { it })
        val workers = Executors.newFixedThreadPool(4)
        try {
            val results = (1..4).map { workers.submit<String> { auth.accessToken(id, rejectedToken = "old-access") } }
            assertEquals(List(4) { "new-access" }, results.map { it.get() })
        } finally {
            workers.shutdownNow()
        }
        assertEquals(1, calls.get())
        val saved = JSONObject(file.readText())
        assertEquals("new-refresh", saved.getString("refresh_token"))
        assertEquals(permission, saved.getString("scope"))
        assertEquals("new-access", auth.accessToken(id))
        assertEquals(1, calls.get())
    }

    @Test fun anAccessTokenRejectedBeforeExpiryIsReplaced() {
        val dir = folder.newFolder()
        credentials(dir, expiresInMs = 3_600_000)
        val calls = AtomicInteger()
        val auth = ChatGptAuth(dir, client {
            calls.incrementAndGet()
            200 to JSONObject().put("access_token", "fresh-access").put("expires_in", 3600)
        }, { it }, { it })
        assertEquals("old-access", auth.accessToken(id))
        assertEquals(0, calls.get())
        assertEquals("fresh-access", auth.accessToken(id, rejectedToken = "old-access"))
        assertEquals("fresh-access", auth.accessToken(id, rejectedToken = "old-access"))
        assertEquals(1, calls.get())
    }

    @Test fun modelDiscoveryRefreshesAndRetriesAfterAnUnauthorizedResponse() {
        val dir = folder.newFolder()
        credentials(dir, expiresInMs = 3_600_000)
        val attempted = mutableListOf<String>()
        val http = client { request ->
            when (request.url.encodedPath) {
                "/api/accounts/oauth/token" ->
                    200 to JSONObject().put("access_token", "fresh-access").put("expires_in", 3600)
                "/v1/models" -> {
                    assertEquals("api.openai.com", request.url.host)
                    val token = requireNotNull(request.header("Authorization"))
                    attempted += token
                    if (token == "Bearer old-access") 401 to JSONObject()
                    else 200 to JSONObject().put("models", JSONArray().put(JSONObject().put("slug", "fixture-model")))
                }
                else -> error("Unexpected request")
            }
        }
        val auth = ChatGptAuth(dir, http, { it }, { it })
        val translator = AiTranslator(AiStore(File(dir, "providers.json"), { it }, { it }), http, auth)
        val provider = AiTranslator.Prov("slot", "chatgpt", "chatgpt", "", "https://fixture.invalid/v1", "", false, id)
        assertEquals(listOf("fixture-model"), translator.chatgptModels(provider))
        assertEquals(listOf("Bearer old-access", "Bearer fresh-access"), attempted)
    }

    @Test fun translationRefreshesAnUnauthorizedSessionAndStreamsFromAReplacementModel() {
        val dir = folder.newFolder()
        val saved = credentials(dir, expiresInMs = 3_600_000)
        val models = AtomicInteger()
        val attempted = mutableListOf<Pair<String, String>>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val token = request.header("Authorization").orEmpty()
            val (code, response) = when (request.url.encodedPath) {
                "/api/accounts/oauth/token" -> 200 to """{"access_token":"fresh-access","refresh_token":"fresh-refresh"}"""
                "/v1/models" -> if (models.incrementAndGet() == 1) 200 to """{"models":[{"slug":"old-mini"}]}"""
                    else 200 to """{"models":[{"slug":"new-mini"}]}"""
                "/v1/responses" -> {
                    val buffer = okio.Buffer()
                    request.body!!.writeTo(buffer)
                    val payload = JSONObject(buffer.readUtf8())
                    val model = payload.getString("model")
                    assertTrue(payload.getBoolean("stream"))
                    assertFalse(payload.getBoolean("store"))
                    attempted += model to token
                    when {
                        token == "Bearer old-access" -> 401 to "{}"
                        model == "old-mini" -> 404 to """{"error":{"code":"model_not_found"}}"""
                        else -> {
                            val text = JSONObject().put("1", "Καλησπέρα").toString()
                            val delta = JSONObject().put("type", "response.output_text.delta").put("delta", text)
                            200 to "data: $delta\n\ndata: {\"type\":\"response.completed\",\"response\":{}}\n\n"
                        }
                    }
                }
                else -> error("Unexpected request")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("Fixture")
                .body(response.toResponseBody()).build()
        }.build()
        val auth = ChatGptAuth(dir, http, { it }, { it })
        val translator = AiTranslator(AiStore(File(dir, "providers.json"), { it }, { it }), http, auth)
        val provider = AiTranslator.Prov("slot", "chatgpt", "chatgpt", "", ChatGptAuth.RESOURCE, "", false, id)
        assertEquals("Καλησπέρα", translator.test(provider).first)
        assertEquals(listOf("old-mini" to "Bearer old-access", "old-mini" to "Bearer fresh-access",
            "new-mini" to "Bearer fresh-access"), attempted)
        assertEquals("fresh-refresh", JSONObject(saved.readText()).getString("refresh_token"))
        assertEquals("fresh-access", ChatGptAuth(dir, http, { it }, { it }).accessToken(id))
    }

    @Test fun sharedProviderSettingsPreserveAndRecoverDeviceLocalChatGpt() {
        val dir = folder.newFolder()
        credentials(dir, expiresInMs = 3_600_000)
        val auth = ChatGptAuth(dir, client { error("Unexpected request") }, { it }, { it })
        val settings = File(dir, "providers.json")
        val store = AiStore(settings, { it }, { it })
        store.describe = { auth.summary(it.credId) }
        fun update(vararg entries: JSONObject) = JSONObject().put("providers", JSONArray(entries.toList()))
        fun chatgpt() = JSONObject().put("kind", "chatgpt")
        store.update(update(chatgpt()))
        store.restoreChatGptSlot(auth.singleSavedRegistration())
        val slot = store.entries.single()
        assertEquals(id, slot.credId)

        val offline = chatgpt().put("model", "updated-model").put("credId", "remote-credential")
        store.applySharedSnapshot(update(offline))
        assertEquals(slot.id, store.entries.single().id)
        assertEquals(id, store.entries.single().credId)
        assertEquals("updated-model", store.entries.single().model)
        val differentAccount = chatgpt().put("account", "another@example.test").put("credId", "remote-credential")
        store.applySharedSnapshot(update(differentAccount))
        assertEquals(id, store.entries.single().credId)
        store.applySharedSnapshot(update(differentAccount, chatgpt().put("account", "fixture@example.test")))
        assertEquals(listOf("", id), store.entries.map { it.credId })
        val reloaded = AiStore(settings, { it }, { it })
        assertEquals(id, reloaded.entries.last().credId)
        store.applySharedSnapshot(update())
        assertEquals(id, store.entries.single().credId)
    }

    @Test fun aTemporaryNetworkFailurePreservesTheExistingSession() {
        val dir = folder.newFolder()
        val file = credentials(dir, expiresInMs = 60_000)
        val auth = ChatGptAuth(dir, client { throw IOException("offline") }, { it }, { it })
        assertEquals("old-access", auth.accessToken(id))
        assertFalse(requireNotNull(auth.summary(id)).optBoolean("needsReauth"))
        assertEquals("old-refresh", JSONObject(file.readText()).getString("refresh_token"))
    }

    @Test fun expiredRefreshGrantAutomaticallyReusesRegistrationAndCredentialSlot() {
        val dir = folder.newFolder()
        val file = credentials(dir)
        val key = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val public = key.public as RSAPublicKey
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val jwks = JSONObject().put("keys", JSONArray().put(JSONObject().put("kid", "fixture").put("kty", "RSA")
            .put("n", encoder.encodeToString(public.modulus.toByteArray()))
            .put("e", encoder.encodeToString(public.publicExponent.toByteArray()))))
        var nonce = ""
        var redirect = ""
        var returnedSubject = "different-account"
        var exchangeCount = 0
        var returnedScope = permission
        val auth = ChatGptAuth(dir, client { request ->
            if (request.url.encodedPath.endsWith("/jwks.json")) 200 to jwks
            else {
                val fields = form(request)
                assertEquals(registration, fields["client_id"])
                if (fields["grant_type"] == "refresh_token") {
                    400 to JSONObject().put("error", "invalid_refresh_token")
                } else {
                    exchangeCount++
                    assertEquals(redirect, fields["redirect_uri"])
                    assertFalse(fields["code_verifier"].isNullOrEmpty())
                    val header = encoder.encodeToString(JSONObject().put("alg", "RS256").put("kid", "fixture").toString().toByteArray())
                    val claims = encoder.encodeToString(JSONObject().put("iss", ChatGptAuth.ISSUER).put("aud", registration)
                        .put("nonce", nonce).put("sub", returnedSubject).put("email", "fixture@example.test")
                        .put("exp", System.currentTimeMillis() / 1000 + 300).toString().toByteArray())
                    val input = "$header.$claims"
                    val signed = Signature.getInstance("SHA256withRSA").apply { initSign(key.private); update(input.toByteArray(Charsets.US_ASCII)) }
                    200 to JSONObject().put("id_token", "$input.${encoder.encodeToString(signed.sign())}")
                        .put("scope", returnedScope).put("access_token", "reconnected-access").put("refresh_token", "reconnected-refresh")
                }
            }
        }, { it }, { it })
        val occupied = runCatching { ServerSocket(1455, 1, InetAddress.getByName("127.0.0.1")) }.getOrNull()
        try {
            val expired = assertThrows(ChatGptAuth.AuthError::class.java) { auth.accessToken(id) }
            assertTrue(expired.fatal)
            val saved = JSONObject(file.readText())
            assertTrue(saved.getBoolean("needsReauth"))
            assertFalse(saved.has("access_token"))
            assertFalse(saved.has("refresh_token"))
            assertEquals(registration, saved.getString("client_id"))
            fun callback(attempt: JSONObject): String {
                val url = attempt.getString("url").toHttpUrl()
                assertEquals(registration, url.queryParameter("client_id"))
                assertEquals("prior-identity", url.queryParameter("id_token_hint"))
                assertNotNull(url.queryParameter("ext_agent_host_id"))
                nonce = requireNotNull(url.queryParameter("nonce"))
                redirect = requireNotNull(url.queryParameter("redirect_uri"))
                if (occupied != null) assertNotEquals(ChatGptAuth.REDIRECT, redirect)
                return "$redirect?code=fixture-code&state=${attempt.getString("state")}&scope=chatgpt.tokens.use.direct"
            }

            val automatic = requireNotNull(auth.startAutomatic(id))
            assertNull(auth.startAutomatic(id))
            val mismatch = auth.finishPasted(callback(automatic))
            assertTrue(mismatch.getString("error").contains("different ChatGPT account"))
            assertTrue(requireNotNull(auth.summary(id)).getBoolean("needsReauth"))

            returnedSubject = subject
            returnedScope = "openid"
            val denied = auth.finishPasted(callback(auth.start(id)))
            assertTrue(denied.getString("error").contains("plan usage was not granted"))

            returnedScope = permission
            var reconnected: String? = null
            auth.onReauthorized = { reconnected = it }
            val finalAttempt = auth.start(id)
            assertTrue(finalAttempt.getBoolean("listening"))
            OkHttpClient().newCall(Request.Builder().url(callback(finalAttempt)).build()).execute().use {
                assertEquals(200, it.code)
            }
            val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5)
            while (requireNotNull(auth.summary(id)).optBoolean("needsReauth") && System.nanoTime() < deadline) Thread.sleep(25)
            val success = auth.status(finalAttempt.getString("state"))
            assertEquals(3, exchangeCount)
            assertTrue(success.getBoolean("done"))
            assertEquals(id, success.getString("credId"))
            assertEquals(id, reconnected)
            assertEquals("reconnected-access", auth.accessToken(id))
            assertFalse(requireNotNull(auth.summary(id)).getBoolean("needsReauth"))
        } finally {
            auth.stopListening()
            occupied?.close()
        }
    }
}
