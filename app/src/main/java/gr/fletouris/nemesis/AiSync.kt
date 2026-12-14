package gr.fletouris.nemesis

import org.json.JSONArray
import org.json.JSONObject

/**
 * The subtitle translation providers live on the paired AtlasMedia Server, so a
 * key is entered once and every device and the browser player use it.
 */
internal object AiSync {
    @Volatile private var pulling = false

    /** Reads the server's providers and applies them on this device. */
    fun pull() {
        if (pulling || !Core.nemesis.signedIn) return
        pulling = true
        try {
            val config = Core.nemesis.aiConfig() ?: return
            val providers = config.optJSONArray("providers") ?: return
            if (providers.length() == 0) {
                // Nothing on the server yet: publish what this device already has.
                pulling = false
                if (Core.ai.store.hasAnyProvider()) push()
                return
            }
            Core.ai.store.applySharedSnapshot(config)
        } catch (e: Exception) {
            android.util.Log.w("AiSync", "Could not read the server translation settings: ${e.message}")
        } finally {
            pulling = false
        }
    }

    /** Writes this device's providers to the server so every other client uses them. */
    fun push() {
        if (!Core.nemesis.signedIn) return
        runCatching {
            val shared = Core.ai.store.sharedSnapshot()
            val providers = shared.optJSONArray("providers") ?: return
            val out = JSONArray()
            for (i in 0 until providers.length()) {
                val p = providers.optJSONObject(i) ?: continue
                val kind = p.optString("kind")
                if (kind.isBlank()) continue
                out.put(JSONObject().put("id", kind).put("model", p.optString("model"))
                    .put("baseUrl", p.optString("baseUrl")).put("key", p.optString("key"))
                    .put("enabled", p.optBoolean("enabled", true)))
            }
            if (out.length() == 0) return
            Core.nemesis.putAiConfig(JSONObject().put("providers", out))
        }.onFailure {
            android.util.Log.w("AiSync", "Could not save the server translation settings: ${it.message}")
        }
    }

    fun start() {
        Thread { pull() }.apply { name = "ai-sync"; priority = Thread.MIN_PRIORITY }.start()
    }
}
