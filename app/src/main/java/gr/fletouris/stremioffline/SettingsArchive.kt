package gr.fletouris.stremioffline

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Captures the saved settings for this installation, including the values hidden from the UI. */
internal object SettingsArchive {
    private val prefName = Regex("[A-Za-z0-9_.-]{1,128}")
    private val credentialName = Regex("[A-Za-z0-9_-]{16,64}\\.json")
    private val credentials get() = File(Core.app.filesDir, "ai-creds")
    private val prefsFolder get() = File(Core.app.applicationInfo.dataDir, "shared_prefs")
    val configExists get() = File(Core.app.filesDir, "config.json").isFile

    fun snapshot(): ByteArray {
        val prefs = JSONObject()
        prefsFolder.listFiles().orEmpty().filter { it.isFile && it.extension == "xml" }
            .map { it.nameWithoutExtension }.filter { prefName.matches(it) && it != "config-backup" }.sorted()
            .forEach { name ->
                val values = JSONObject()
                Core.app.getSharedPreferences(name, Context.MODE_PRIVATE).all.toSortedMap().forEach { (key, value) ->
                    val pref = when (value) {
                        is Boolean -> JSONArray().put("boolean").put(value)
                        is Float -> JSONArray().put("float").put(value.toString())
                        is Int -> JSONArray().put("int").put(value)
                        is Long -> JSONArray().put("long").put(value)
                        is String -> JSONArray().put("string").put(value)
                        is Set<*> -> JSONArray().put("set").put(JSONArray(value.filterIsInstance<String>().sorted()))
                        else -> error("Unknown preference type")
                    }
                    values.put(key, pref)
                }
                prefs.put(name, values)
            }
        val auth = JSONObject()
        credentials.listFiles().orEmpty().filter { it.isFile && credentialName.matches(it.name) }
            .sortedBy { it.name }.forEach { file -> auth.put(file.name, file.readText()) }
        return JSONObject().put("schema", 1).put("config", Core.cfg.toJson())
            .put("translation", Core.ai.store.backup()).put("preferences", prefs).put("signIns", auth)
            .toString().toByteArray(Charsets.UTF_8)
    }

    fun restore(bytes: ByteArray) {
        val snapshot = JSONObject(bytes.toString(Charsets.UTF_8))
        require(snapshot.getInt("schema") == 1)
        val config = snapshot.getJSONObject("config")
        val ai = snapshot.getJSONObject("translation")
        val preferences = snapshot.getJSONObject("preferences")
        val auth = snapshot.getJSONObject("signIns")
        val restoredAuth = auth.keys().asSequence().associateWith { name ->
            require(credentialName.matches(name))
            auth.getString(name).also { require(Vault.open(it).isNotBlank()) }
        }
        val edits = preferences.keys().asSequence().mapNotNull { name ->
            require(prefName.matches(name))
            // A restore must leave the current connection and backup identity available for retry.
            if (name == "config-replication" || name == "config-backup") return@mapNotNull null
            val edit = Core.app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear()
            val values = preferences.getJSONObject(name)
            values.keys().forEach { key -> write(edit, key, values.getJSONArray(key)) }
            edit
        }.toList()
        val previousAccount = Core.cfg.stremioAuthKey
        restoredAuth.forEach { (name, value) -> U.writeAtomic(File(credentials, name), value) }
        Core.ai.store.restoreBackup(ai)
        edits.forEach { check(it.commit()) }
        Core.cfg.restoreBackup(config)
        if (previousAccount != Core.cfg.stremioAuthKey) Core.history.clear()
        Core.library.invalidate()
        EpisodeAlerts.schedule(Core.app, Core.cfg.episodeAlerts)
        HomeAssistant.refreshDiscovery()
    }

    private fun write(edit: SharedPreferences.Editor, key: String, entry: JSONArray) {
        when (entry.getString(0)) {
            "boolean" -> edit.putBoolean(key, entry.getBoolean(1))
            "float" -> edit.putFloat(key, entry.getString(1).toFloat())
            "int" -> edit.putInt(key, entry.getInt(1))
            "long" -> edit.putLong(key, entry.getLong(1))
            "string" -> edit.putString(key, entry.getString(1))
            "set" -> edit.putStringSet(key, entry.getJSONArray(1).let { values ->
                (0 until values.length()).map(values::getString).toSet()
            })
            else -> error("Unknown preference type")
        }
    }
}
