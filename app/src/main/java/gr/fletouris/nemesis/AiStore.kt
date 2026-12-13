package gr.fletouris.nemesis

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
    data class Kind(val label: String, val type: String, val baseUrl: String, val model: String, val keyUrl: String)
    const val LOCAL_MODEL = "llama-krikri-8b-instruct"
    val all = linkedMapOf(
        "openai" to Kind("OpenAI (API key)", "openai", "https://api.openai.com/v1", "gpt-4.1-mini", "https://platform.openai.com/api-keys"),
        "anthropic" to Kind("Claude (API key, experimental)", "anthropic", "https://api.anthropic.com/v1", "claude-haiku-4-5", "https://console.anthropic.com/settings/keys"),
        "gemini" to Kind("Google Gemini", "gemini", "https://generativelanguage.googleapis.com/v1beta", "gemini-flash-latest", "https://aistudio.google.com/apikey"),
        "xai" to Kind("xAI (Grok)", "openai", "https://api.x.ai/v1", "grok-4.20-0309-non-reasoning", "https://console.x.ai"),
        "openrouter" to Kind("OpenRouter", "openai", "https://openrouter.ai/api/v1", "google/gemini-2.5-flash", "https://openrouter.ai/keys"),
        "deepseek" to Kind("DeepSeek", "openai", "https://api.deepseek.com/v1", "deepseek-flash", "https://platform.deepseek.com/api_keys"),
        "mistral" to Kind("Mistral AI", "openai", "https://api.mistral.ai/v1", "mistral-small-latest", "https://console.mistral.ai/api-keys"),
        "groq" to Kind("Groq", "openai", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile", "https://console.groq.com/keys"),
        "together" to Kind("Together AI", "openai", "https://api.together.xyz/v1", "meta-llama/Llama-3.3-70B-Instruct-Turbo", "https://api.together.ai/settings/api-keys"),
        "cerebras" to Kind("Cerebras", "openai", "https://api.cerebras.ai/v1", "llama-3.3-70b", "https://cloud.cerebras.ai"),
        "fireworks" to Kind("Fireworks AI", "openai", "https://api.fireworks.ai/inference/v1", "accounts/fireworks/models/llama-v3p3-70b-instruct", "https://fireworks.ai/account/api-keys"),
        "custom" to Kind("Own server (OpenAI-compatible)", "openai", "http://192.168.1.10:1234/v1", LOCAL_MODEL, ""),
    )
    val languages = mapOf("ell" to "Greek", "eng" to "English", "bul" to "Bulgarian", "hrv" to "Croatian", "cze" to "Czech", "dut" to "Dutch", "fra" to "French",
        "deu" to "German", "hun" to "Hungarian", "ita" to "Italian", "pol" to "Polish", "por" to "Portuguese", "rum" to "Romanian", "rus" to "Russian",
        "spa" to "Spanish", "swe" to "Swedish", "tur" to "Turkish", "ukr" to "Ukrainian")
}

/** API keys are encrypted with a key that lives in the Android Keystore and never leaves the device. */
object Vault {
    private const val ALIAS = "nemesis-ai-keys"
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
    data class Entry(val id: String, val kind: String, val model: String, val baseUrl: String, val sealedKey: String, val enabled: Boolean)

    /** fallback = translate when a usable original track is unavailable; manual = only when you tap the button; off = never */
    @Volatile var mode = "fallback"
    @Volatile var localUrl = ""
    @Volatile var localModel = AiKinds.LOCAL_MODEL
    /**
     * 6.3: the local model is switched on or off. When on it is always tried first, above the cloud providers;
     * when off it is not used at all. (Earlier versions could also use it as a backup after the cloud providers.)
     */
    @Volatile var localEnabled = false
    /** Older players and settings files read this name; it now follows [localEnabled]. */
    val localModelFirst get() = localEnabled
    @Volatile var entries: List<Entry> = emptyList()

    @Volatile private var migrated = false

    init { load(); if (migrated) save() }

    fun keyOf(e: Entry): String = unseal(e.sealedKey)
    fun usable(e: Entry): Boolean = e.enabled && (e.kind == "custom" || keyOf(e).isNotEmpty())
    fun hasAnyProvider(): Boolean = localActive() || entries.any { usable(it) }
    fun localActive(): Boolean = localEnabled && localUrl.isNotBlank()

    @Synchronized private fun load() {
        val j = U.readJson(file) ?: return
        mode = j.optString("mode", "fallback").takeIf { it in listOf("fallback", "manual", "off") } ?: "fallback"
        localUrl = j.optString("localUrl"); localModel = j.optString("localModel").ifBlank { AiKinds.LOCAL_MODEL }
        // 4.8.2: a side-by-side test showed DeepSeek translating far better than Krikri, so existing settings
        // switch once to cloud providers first with the local model as backup; later choices are kept.
        // 6.3: an explicit switch. A local model that was tried first stays on (and first); one that was only a
        // backup after the cloud providers is switched off, so nothing changes until the user turns it on.
        localEnabled = when {
            j.has("localEnabled") -> j.optBoolean("localEnabled")
            j.has("orderV2") -> { migrated = true; j.optBoolean("localModelFirst", false) && localUrl.isNotBlank() }
            else -> { migrated = true; false }
        }
        val a = j.optJSONArray("providers") ?: JSONArray()
        entries = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull {
            // Kinds that no longer exist (such as the sign-in providers removed in 6.1.1) are dropped.
            val kind = it.optString("kind"); if (kind !in AiKinds.all) null
            else Entry(it.optString("id").ifBlank { UUID.randomUUID().toString() }, kind, it.optString("model"), it.optString("baseUrl"), it.optString("key"), it.optBoolean("enabled", true))
        }
    }

    @Synchronized internal fun backup() = JSONObject().put("mode", mode).put("localUrl", localUrl).put("localModel", localModel)
        .put("localEnabled", localEnabled).put("localModelFirst", localEnabled).put("orderV2", true)
        .put("providers", JSONArray(entries.map { JSONObject().put("id", it.id).put("kind", it.kind).put("model", it.model).put("baseUrl", it.baseUrl).put("key", it.sealedKey).put("enabled", it.enabled) }))

    @Synchronized fun save() = U.writeAtomic(file, backup().toString(2))

    @Synchronized internal fun restoreBackup(snapshot: JSONObject) {
        U.writeAtomic(file, snapshot.toString(2))
        load()
    }

    /** What the UI may see: never a key, only its last four characters. */
    fun publicJson(): JSONObject = JSONObject().put("mode", mode).put("localUrl", localUrl).put("localModel", localModel)
        .put("localEnabled", localEnabled)
        .put("providers", JSONArray(entries.map { e ->
            val k = keyOf(e)
            val kind = AiKinds.all[e.kind]!!
            JSONObject().put("id", e.id).put("kind", e.kind).put("label", kind.label).put("model", e.model).put("baseUrl", e.baseUrl).put("enabled", e.enabled)
                .put("hasKey", k.isNotEmpty()).put("keyTail", if (k.length >= 4) k.takeLast(4) else "")
                .put("defaultModel", kind.model).put("defaultBaseUrl", kind.baseUrl)
        }))
        .put("kinds", JSONArray(AiKinds.all.map { (id, k) -> JSONObject().put("id", id).put("label", k.label).put("model", k.model).put("baseUrl", k.baseUrl).put("keyUrl", k.keyUrl) }))

    @Synchronized fun sharedSnapshot(): JSONObject = JSONObject().put("mode", mode).put("localUrl", localUrl)
        .put("localModel", localModel).put("localEnabled", localEnabled).put("localModelFirst", localEnabled)
        .put("providers", JSONArray(entries.map { e ->
            JSONObject().put("kind", e.kind).put("model", e.model).put("baseUrl", e.baseUrl).put("enabled", e.enabled)
                .put("key", keyOf(e))
        }))

    @Synchronized fun applySharedSnapshot(shared: JSONObject) {
        val providers = shared.optJSONArray("providers") ?: return
        val unmatched = entries.toMutableList()
        val merged = mutableListOf<JSONObject>()
        for (slot in (0 until providers.length()).mapNotNull { providers.optJSONObject(it) }) {
            val provider = JSONObject(slot.toString())
            val kind = provider.optString("kind")
            if (kind !in AiKinds.all) continue
            provider.remove("id")
            val existing = unmatched.firstOrNull {
                it.kind == kind && it.baseUrl == provider.optString("baseUrl") && it.model == provider.optString("model")
            }
            if (existing != null) {
                unmatched.remove(existing)
                provider.put("id", existing.id)
            }
            merged += provider
        }
        update(JSONObject(shared.toString()).put("providers", JSONArray(merged.take(AiKinds.MAX_PROVIDERS))))
    }

    /**
     * Replaces the whole list in the order given. A provider sent with an existing id and no "key" keeps its stored key;
     * a "key" value replaces it.
     */
    @Synchronized fun update(p: JSONObject) {
        if (p.has("mode")) mode = p.optString("mode").takeIf { it in listOf("fallback", "manual", "off") } ?: mode
        if (p.has("localUrl")) localUrl = p.optString("localUrl").trim().trimEnd('/').let { if (it.isEmpty() || Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(it)) it else "http://$it" }
        if (p.has("localModel")) localModel = p.optString("localModel").trim().ifBlank { AiKinds.LOCAL_MODEL }
        if (p.has("localEnabled")) localEnabled = p.optBoolean("localEnabled", localEnabled)
        else if (p.has("localModelFirst")) localEnabled = p.optBoolean("localModelFirst", localEnabled) // an older player's settings
        p.optJSONArray("providers")?.let { a ->
            val old = entries.associateBy { it.id }
            entries = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.take(AiKinds.MAX_PROVIDERS).mapNotNull { o ->
                val kind = o.optString("kind"); if (kind !in AiKinds.all) return@mapNotNull null
                val id = o.optString("id").takeIf { old.containsKey(it) } ?: UUID.randomUUID().toString()
                val sealedKey = if (o.has("key")) seal(o.optString("key").trim()) else old[id]?.sealedKey ?: ""
                Entry(id, kind, o.optString("model").trim(), o.optString("baseUrl").trim().trimEnd('/'), sealedKey, o.optBoolean("enabled", true))
            }
        }
        save()
    }
}
