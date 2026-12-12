package gr.fletouris.nemesis

import fi.iki.elonen.NanoHTTPD
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A tiny OpenAI-compatible server: GET /v1/models and POST /v1/chat/completions. */
private class MockLlm(val prefix: String) : NanoHTTPD("127.0.0.1", 0) {
    @Volatile var chatStatus = 200
    @Volatile var modelsStatus = 200
    @Volatile var chatCalls = 0
    @Volatile var maxLines = Int.MAX_VALUE
    @Volatile var requestedLines = 0
    override fun serve(session: IHTTPSession): Response {
        if (session.uri.endsWith("/models")) {
            return newFixedLengthResponse(Response.Status.lookup(modelsStatus), "application/json", """{"data":[{"id":"llama-krikri-8b-instruct"}]}""")
        }
        chatCalls++
        if (chatStatus != 200) return newFixedLengthResponse(Response.Status.lookup(chatStatus), "application/json", """{"error":{"message":"nope"}}""")
        val files = HashMap<String, String>(); session.parseBody(files)
        val msgs = JSONObject(files["postData"]).getJSONArray("messages")
        val lines = JSONObject(msgs.getJSONObject(msgs.length() - 1).getString("content")).getJSONObject("lines")
        requestedLines = lines.length()
        val out = JSONObject()
        lines.keys().asSequence().take(maxLines).forEach { out.put(it, "$prefix ${lines.getString(it)}") }
        val reply = JSONObject().put("choices", org.json.JSONArray().put(JSONObject().put("message", JSONObject().put("content", out.toString()))))
        return newFixedLengthResponse(Response.Status.OK, "application/json", reply.toString())
    }
    val base get() = "http://127.0.0.1:$listeningPort/v1"
}

class AiTranslatorTest {
    private val cues = (1..8).map { Cue(it * 3000L, it * 3000L + 2000, "Line $it") }
    private fun store(local: String, vararg cloud: Pair<String, String>): AiStore {
        val f = File.createTempFile("aistore", ".json").apply { delete(); deleteOnExit() }
        val s = AiStore(f, { it }, { it })
        s.update(JSONObject().put("localUrl", local).put("providers", org.json.JSONArray().apply {
            cloud.forEach { (url, key) -> put(JSONObject().put("kind", "custom").put("baseUrl", url).put("key", key)) }
        }))
        return s
    }

    @Test fun parsesFencedBrokenAndArrayAnswers() {
        assertEquals("α", AiTranslator.parseModelJson("```json\n{\"1\":\"α\"}\n```")["1"])
        assertEquals("β", AiTranslator.parseModelJson("{\"lines\":{\"1\":\"β\"}}")["1"])
        val broken = AiTranslator.parseModelJson("{\"1\":\"α\",6\":\"ζ\", \"7\":\"η\"}")
        assertEquals("η", broken["7"])
        assertEquals("x", AiTranslator.parseModelJson("[\"x\",\"y\"]")["1"])
        assertEquals("ok", AiTranslator.stripThinking("<think>hmm</think> ok"))
    }

    @Test fun batchesRespectSizeAndLength() {
        val many = (1..45).map { Cue(it * 1000L, it * 1000L + 500, "x") }
        assertEquals(listOf(20, 20, 5), AiTranslator.makeBatches(many).map { it.size })
        val long = (1..4).map { Cue(it * 1000L, it * 1000L + 500, "y".repeat(3500)) }
        assertEquals(listOf(1, 1, 1, 1), AiTranslator.makeBatches(long).map { it.size })
    }

    @Test fun configuredProviderCanRunBeforeLocalModel() {
        val local = MockLlm("LOCAL").also { it.start() }
        val provider = MockLlm("PROVIDER").also { it.start() }
        try {
            val settings = store(local.base, provider.base to "key")
            settings.update(JSONObject().put("localModelFirst", false))
            val translator = AiTranslator(settings)
            assertEquals("PROVIDER Line 1", translator.translate(cues, "Greek").cues.first().text)
            assertEquals(0, local.chatCalls)
            provider.chatStatus = 401
            assertEquals("LOCAL Line 1", translator.translate(cues, "Greek").cues.first().text)
        } finally {
            local.stop()
            provider.stop()
        }
    }

    @Test fun fallbackProviderOnlyReceivesMissingTranslations() {
        val first = MockLlm("FIRST").also { it.maxLines = 4; it.start() }
        val fallback = MockLlm("SECOND").also { it.start() }
        try {
            val translator = AiTranslator(store("", first.base to "key", fallback.base to "key"))
            val result = translator.translate(cues, "Greek")
            assertEquals(0, result.failed)
            assertEquals(8, first.requestedLines)
            assertEquals(4, fallback.requestedLines)
            assertEquals(4, result.cues.count { it.text.startsWith("FIRST") })
            assertEquals(4, result.cues.count { it.text.startsWith("SECOND") })
        } finally {
            first.stop()
            fallback.stop()
        }
    }

    @Test fun cloudRequestsRejectCleartextEndpoints() {
        val translator = AiTranslator(store(""))
        val provider = AiTranslator.Prov("test", "custom", "openai", "", "http://192.0.2.1/v1", "fixture-key", false)
        val error = runCatching { translator.test(provider) }.exceptionOrNull()
        assertEquals("Cloud translation providers require HTTPS", error?.message)
    }

    @Test fun localFirstThenProvidersInOrderAndFailedOnesAreSkipped() {
        val local = MockLlm("LOC").also { it.start() }; val a = MockLlm("A").also { it.start() }; val b = MockLlm("B").also { it.start() }
        try {
            val st = store(local.base, a.base to "ka", b.base to "kb").apply { localModelFirst = true }   // optional order since 4.8.2
            val tr = AiTranslator(st)
            assertEquals(listOf("Local model", "AI add-on or own server (OpenAI-compatible)", "AI add-on or own server (OpenAI-compatible)"), tr.chain().map { it.label })

            var r = tr.translate(cues, "Greek")
            assertEquals("LOC Line 1", r.cues[0].text); assertEquals(0, a.chatCalls)

            local.modelsStatus = 500                      // home server unreachable -> first cloud provider answers
            Thread.sleep(21_000)                            // the availability check is cached for 20 s
            r = tr.translate(cues, "Greek")
            assertEquals("A Line 3", r.cues[2].text); assertEquals(0, b.chatCalls)

            a.chatStatus = 401                              // bad key -> next one, and A is skipped afterwards
            r = tr.translate(cues, "Greek")
            assertEquals("B Line 2", r.cues[1].text)
            val aCalls = a.chatCalls
            tr.translate(cues, "Greek")
            assertEquals(aCalls, a.chatCalls)
            assertEquals(0, r.failed)
        } finally { local.stop(); a.stop(); b.stop() }
    }

    @Test fun noProviderIsAClearError() {
        val tr = AiTranslator(store(""))
        try { tr.translate(cues, "Greek"); throw AssertionError("expected an error") } catch (e: AiTranslator.AiError) { assertTrue(e.message!!.contains("No AI provider")) }
    }
}

class LocalSessionTest {
    @Test fun closedPortSkipsTheLocalModelForTheSession() {
        val s = java.net.ServerSocket(0); val port = s.localPort; s.close()          // nothing listens here: PC switched off
        val cloud = MockLlm("CLOUD").also { it.start() }
        try {
            val f = File.createTempFile("aistore", ".json").apply { delete(); deleteOnExit() }
            val st = AiStore(f, { it }, { it })
            st.update(JSONObject().put("localUrl", "http://127.0.0.1:$port/v1").put("providers", org.json.JSONArray().put(JSONObject().put("kind", "custom").put("baseUrl", cloud.base).put("key", "k"))))
            val tr = AiTranslator(st)
            val t0 = System.currentTimeMillis()
            assertEquals(listOf("AI add-on or own server (OpenAI-compatible)"), tr.chain().map { it.label })
            val r = tr.translate((1..8).map { Cue(it * 3000L, it * 3000L + 2000, "Line $it") }, "Greek")
            assertEquals("CLOUD Line 1", r.cues[0].text)
            assertTrue("took ${System.currentTimeMillis() - t0} ms", System.currentTimeMillis() - t0 < 5000)
            assertTrue(tr.localStatus()!!.startsWith("offline"))
        } finally { cloud.stop() }
    }
}
