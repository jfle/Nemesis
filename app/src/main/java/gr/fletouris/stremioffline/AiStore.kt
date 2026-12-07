package gr.fletouris.stremioffline

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** AI services available for subtitle translation. */
object AiKinds {
    const val MAX_PROVIDERS = 10
    val SIGNIN = setOf("chatgpt", "xaisignin")
    data class Kind(val label: String, val type: String, val baseUrl: String, val model: String, val keyUrl: String)
    const val LOCAL_MODEL = "llama-krikri-8b-instruct"
    val all = linkedMapOf(
        "chatgpt" to Kind("ChatGPT plan (sign in)", "chatgpt", "https://api.openai.com/v1", "", ""),
        "openai" to Kind("OpenAI (API key)", "openai", "https://api.openai.com/v1", "gpt-4.1-mini", "https://platform.openai.com/api-keys"),
        "anthropic" to Kind("Claude (API key, experimental)", "anthropic", "https://api.anthropic.com/v1", "claude-haiku-4-5", "https://console.anthropic.com/settings/keys"),
        "gemini" to Kind("Google Gemini", "gemini", "https://generativelanguage.googleapis.com/v1beta", "gemini-flash-latest", "https://aistudio.google.com/apikey"),
        "xaisignin" to Kind("Grok plan (sign in)", "xaisignin", "https://api.x.ai/v1", "grok-4.20-0309-non-reasoning", ""),
        "xai" to Kind("xAI (Grok)", "openai", "https://api.x.ai/v1", "grok-4.20-0309-non-reasoning", "https://console.x.ai"),
        "openrouter" to Kind("OpenRouter", "openai", "https://openrouter.ai/api/v1", "google/gemini-2.5-flash", "https://openrouter.ai/keys"),
        "deepseek" to Kind("DeepSeek", "openai", "https://api.deepseek.com/v1", "deepseek-flash", "https://platform.deepseek.com/api_keys"),
        "mistral" to Kind("Mistral AI", "openai", "https://api.mistral.ai/v1", "mistral-small-latest", "https://console.mistral.ai/api-keys"),
        "groq" to Kind("Groq", "openai", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile", "https://console.groq.com/keys"),
        "together" to Kind("Together AI", "openai", "https://api.together.xyz/v1", "meta-llama/Llama-3.3-70B-Instruct-Turbo", "https://api.together.ai/settings/api-keys"),
        "cerebras" to Kind("Cerebras", "openai", "https://api.cerebras.ai/v1", "llama-3.3-70b", "https://cloud.cerebras.ai"),
        "fireworks" to Kind("Fireworks AI", "openai", "https://api.fireworks.ai/inference/v1", "accounts/fireworks/models/llama-v3p3-70b-instruct", "https://fireworks.ai/account/api-keys"),
        "custom" to Kind("Custom OpenAI-compatible", "openai", "http://192.168.1.35:1234/v1", LOCAL_MODEL, ""),
    )
    val languages = mapOf("ell" to "Greek", "eng" to "English", "bul" to "Bulgarian", "hrv" to "Croatian", "cze" to "Czech", "dut" to "Dutch", "fra" to "French",
        "deu" to "German", "hun" to "Hungarian", "ita" to "Italian", "pol" to "Polish", "por" to "Portuguese", "rum" to "Romanian", "rus" to "Russian",
        "spa" to "Spanish", "swe" to "Swedish", "tur" to "Turkish", "ukr" to "Ukrainian")
}

/** API keys are encrypted with a key that lives in the Android Keystore and never leaves the device. */
object Vault {
    private const val ALIAS = "stremioffline-ai-keys"
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return gen.generateKey()
    }
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    fun seal(plain: String): String {
        if (plain.isEmpty()) return ""
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return "v1:${b64(c.iv)}:${b64(c.doFinal(plain.toByteArray(Charsets.UTF_8)))}"
    }
    fun open(sealed: String): String {
        if (!sealed.startsWith("v1:")) return ""
        return runCatching {
            val (_, iv, data) = sealed.split(':')
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP))) }
            String(c.doFinal(Base64.decode(data, Base64.NO_WRAP)), Charsets.UTF_8)
        }.getOrDefault("")
    }
}

/**
 * Settings for on-device translation: an optional local model and an ordered list of
 * cloud providers. The order of [entries] is the order they are tried.
 */
class AiStore(private val file: File, private val seal: (String) -> String = Vault::seal, private val unseal: (String) -> String = Vault::open) {
    data class Entry(val id: String, val kind: String, val model: String, val baseUrl: String, val sealedKey: String, val enabled: Boolean, val credId: String = "")

    /** fallback = translate when a usable original track is unavailable; manual = only when you tap the button; off = never */
    @Volatile var mode = "fallback"
    @Volatile var localUrl = ""
    @Volatile var localModel = AiKinds.LOCAL_MODEL
    /** false = the local model (Krikri) is only a backup after the cloud providers (default since 4.8.2). */
    @Volatile var localModelFirst = false
    @Volatile var entries: List<Entry> = emptyList()

    @Volatile private var migrated = false

    init { load(); if (migrated) save() }

    fun keyOf(e: Entry): String = unseal(e.sealedKey)
    /** Shows who is signed in for sign-in providers (set by Core). */
    @Volatile var describe: (Entry) -> JSONObject? = { null }
    fun usable(e: Entry): Boolean = e.enabled && (e.kind == "custom" || (e.kind in AiKinds.SIGNIN && e.credId.isNotEmpty()) || keyOf(e).isNotEmpty())
    fun hasAnyProvider(): Boolean = localUrl.isNotBlank() || entries.any { usable(it) }

    @Synchronized private fun load() {
        val j = U.readJson(file) ?: return
        mode = j.optString("mode", "fallback").takeIf { it in listOf("fallback", "manual", "off") } ?: "fallback"
        localUrl = j.optString("localUrl"); localModel = j.optString("localModel").ifBlank { AiKinds.LOCAL_MODEL }
        // 4.8.2: a side-by-side test showed DeepSeek translating far better than Krikri, so existing settings
        // switch once to cloud providers first with the local model as backup; later choices are kept.
        if (j.has("orderV2")) localModelFirst = j.optBoolean("localModelFirst", false)
        else { localModelFirst = false; migrated = true }
        val a = j.optJSONArray("providers") ?: JSONArray()
        entries = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull {
            val kind = it.optString("kind"); if (kind !in AiKinds.all) null
            else Entry(it.optString("id").ifBlank { UUID.randomUUID().toString() }, kind, it.optString("model"), it.optString("baseUrl"), it.optString("key"), it.optBoolean("enabled", true), it.optString("credId"))
        }
    }

    @Synchronized internal fun backup() = JSONObject().put("mode", mode).put("localUrl", localUrl).put("localModel", localModel)
        .put("localModelFirst", localModelFirst).put("orderV2", true)
        .put("providers", JSONArray(entries.map { JSONObject().put("id", it.id).put("kind", it.kind).put("model", it.model).put("baseUrl", it.baseUrl).put("key", it.sealedKey).put("enabled", it.enabled).put("credId", it.credId) }))

    @Synchronized fun save() = U.writeAtomic(file, backup().toString(2))

    @Synchronized internal fun restoreBackup(snapshot: JSONObject) {
        U.writeAtomic(file, snapshot.toString(2))
        load()
    }

    /** What the UI may see: never a key, only its last four characters. */
    fun publicJson(): JSONObject = JSONObject().put("mode", mode).put("localUrl", localUrl).put("localModel", localModel)
        .put("localModelFirst", localModelFirst)
        .put("providers", JSONArray(entries.map { e ->
            val k = keyOf(e)
            val kind = AiKinds.all[e.kind]!!
            val connection = if (e.kind in AiKinds.SIGNIN && e.credId.isNotBlank()) describe(e) else null
            JSONObject().put("id", e.id).put("kind", e.kind).put("label", kind.label).put("model", e.model).put("baseUrl", e.baseUrl).put("enabled", e.enabled)
                .put("hasKey", k.isNotEmpty() || connection != null).put("keyTail", if (k.length >= 4) k.takeLast(4) else "").put("credId", e.credId)
                .put("account", connection?.str("email") ?: JSONObject.NULL)
                .put("needsReauth", connection?.optBoolean("needsReauth") == true)
                .put("defaultModel", kind.model).put("defaultBaseUrl", kind.baseUrl)
        }))
        .put("kinds", JSONArray(AiKinds.all.map { (id, k) -> JSONObject().put("id", id).put("label", k.label).put("model", k.model).put("baseUrl", k.baseUrl).put("keyUrl", k.keyUrl) }))

    @Synchronized fun sharedSnapshot(): JSONObject = JSONObject().put("mode", mode).put("localUrl", localUrl)
        .put("localModel", localModel).put("localModelFirst", localModelFirst)
        .put("providers", JSONArray(entries.map { e ->
            JSONObject().put("kind", e.kind).put("model", e.model).put("baseUrl", e.baseUrl).put("enabled", e.enabled)
                .apply {
                    if (e.kind in AiKinds.SIGNIN) put("account", describe(e)?.str("email"))
                    else put("key", keyOf(e))
                }
        }))

    @Synchronized fun applySharedSnapshot(shared: JSONObject) {
        val providers = shared.optJSONArray("providers") ?: return
        val unmatched = entries.toMutableList()
        val merged = mutableListOf<JSONObject>()
        val sharedSlots = (0 until providers.length()).mapNotNull { providers.optJSONObject(it) }
        val kindCounts = sharedSlots.groupingBy { it.optString("kind") }.eachCount()
        for (slot in sharedSlots) {
            val provider = JSONObject(slot.toString())
            val kind = provider.optString("kind")
            if (kind !in AiKinds.all) continue
            provider.remove("id")
            provider.remove("credId")
            val wanted = provider.str("account")
            val existing = unmatched.firstOrNull {
                it.kind == kind && if (kind in AiKinds.SIGNIN) {
                    wanted != null && wanted.equals(describe(it)?.str("email"), ignoreCase = true)
                } else it.baseUrl == provider.optString("baseUrl") && it.model == provider.optString("model")
            } ?: if (kind in AiKinds.SIGNIN && kindCounts[kind] == 1)
                entries.filter { it.kind == kind }.singleOrNull() else null
            if (existing != null) {
                unmatched.remove(existing)
                provider.put("id", existing.id)
                if (kind in AiKinds.SIGNIN) provider.put("credId", existing.credId)
            }
            merged += provider
        }
        // A shared configuration cannot sign out an account on this device.
        val local = unmatched.filter { it.kind in AiKinds.SIGNIN && it.credId.isNotBlank() }.map {
            JSONObject().put("id", it.id).put("kind", it.kind).put("model", it.model)
                .put("baseUrl", it.baseUrl).put("enabled", it.enabled).put("credId", it.credId)
        }
        val slots = (merged + local).toMutableList()
        while (slots.size > AiKinds.MAX_PROVIDERS) {
            slots.removeAt(slots.indexOfLast { it.optString("credId").isBlank() })
        }
        update(JSONObject(shared.toString()).put("providers", JSONArray(slots)))
    }

    @Synchronized fun restoreChatGptSlot(savedId: String?) {
        val slot = entries.filter { it.kind == "chatgpt" }.singleOrNull() ?: return
        if (savedId == null || slot.credId.isNotBlank()) return
        entries = entries.map { if (it.id == slot.id) it.copy(credId = savedId) else it }
        save()
    }

    /**
     * Replaces the whole list in the order given. A provider sent with an existing id and no "key" keeps its stored key;
     * a "key" value replaces it.
     */
    @Synchronized fun update(p: JSONObject) {
        if (p.has("mode")) mode = p.optString("mode").takeIf { it in listOf("fallback", "manual", "off") } ?: mode
        if (p.has("localUrl")) localUrl = p.optString("localUrl").trim().trimEnd('/').let { if (it.isEmpty() || Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(it)) it else "http://$it" }
        if (p.has("localModel")) localModel = p.optString("localModel").trim().ifBlank { AiKinds.LOCAL_MODEL }
        if (p.has("localModelFirst")) localModelFirst = p.optBoolean("localModelFirst", localModelFirst)
        p.optJSONArray("providers")?.let { a ->
            val old = entries.associateBy { it.id }
            entries = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.take(AiKinds.MAX_PROVIDERS).mapNotNull { o ->
                val kind = o.optString("kind"); if (kind !in AiKinds.all) return@mapNotNull null
                val id = o.optString("id").takeIf { old.containsKey(it) } ?: UUID.randomUUID().toString()
                val sealedKey = if (o.has("key")) seal(o.optString("key").trim()) else old[id]?.sealedKey ?: ""
                val cred = if (kind !in AiKinds.SIGNIN) "" else if (o.has("credId")) {
                    o.optString("credId").takeIf { Regex("^[\\w-]{16,64}$").matches(it) }.orEmpty()
                } else old[id]?.takeIf { it.kind == kind }?.credId.orEmpty()
                Entry(id, kind, o.optString("model").trim(), o.optString("baseUrl").trim().trimEnd('/'), sealedKey, o.optBoolean("enabled", true), cred)
            }
        }
        save()
    }
}
