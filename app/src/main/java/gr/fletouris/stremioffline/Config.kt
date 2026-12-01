package gr.fletouris.stremioffline

import android.content.Context
import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Settings, stored privately in the app's files dir (addon URLs may contain personal keys). */
class Config(private val ctx: Context) {
    private val file = File(ctx.filesDir, "config.json")
    var downloadDir: File = defaultDir()
    var sourceAddons = mutableListOf<String>()
    var subtitleAddons = mutableListOf("https://opensubtitles-v3.strem.io/manifest.json")
    @Volatile var player = "media3"
    @Volatile var autoOnlineSubs = true
    @Volatile var seekSeconds = 10
    @Volatile var progressiveSeek = true
    @Volatile var playerFallback = true   // retry a failed stream in the next built-in player
    @Volatile var matchFrameRate = true   // switch the TV refresh rate to the video's frame rate
    @Volatile var passthrough = false     // send Dolby/DTS untouched to a soundbar or receiver
    @Volatile var stremioProgressSync = true
    @Volatile var autoUpdate = true
    @Volatile var mpvRetired = false
    // 4.0 — Stremio-style settings
    @Volatile var uiLanguage = "en"          // interface language: "en" or "el"
    @Volatile var uiZoom = 100               // interface zoom, percent
    @Volatile var showTitles = false         // show title under catalog items
    @Volatile var blurUnwatched = false      // blur unwatched episodes image
    @Volatile var autoplayNext = true        // auto-play next episode
    @Volatile var nextPopup = 15             // seconds the next-episode notice counts down (0 = off)
    @Volatile var subSize = 1                // 0 small … 4 largest
    @Volatile var subColor = "#FFFFFF"
    @Volatile var subBackground = "semi"     // none | semi | solid
    @Volatile var subOutline = "shadow"      // none | shadow | outline
    @Volatile var updateToken: String? = null   // read-only GitHub token, only needed while the repository is private
    @Volatile var introSkip = "auto"      // opening credits: "auto" (skip with Undo), "button" or "off"
    @Volatile var audioLanguage = "eng"
    var subtitleLangs = mutableListOf("ell")
    var maxSubsPerLang = 2
    var maxConcurrent = 1
    // Travel-friendly downloads
    @Volatile var wifiOnly = false            // only download on Wi-Fi / unmetered networks
    @Volatile var nightOnly = false           // only download between nightStart and nightEnd (local time)
    @Volatile var nightStart = 1
    @Volatile var nightEnd = 7
    @Volatile var storageLimitGb = 0          // 0 = no limit
    @Volatile var homeAssistantUrl: String? = null   // e.g. http://192.168.1.128:8123
    @Volatile var homeAssistantToken: String? = null // long-lived access token (kept on the device only)
    @Volatile var homeAssistantDevice = ""    // name used in Home Assistant events
    var metaUrl = "https://v3-cinemeta.strem.io"
    var quality = "auto"  // 3.0: best for this device (1080p on an 11-inch tablet)
    var preferCompatible = true
    private var v3 = false
    var smartDownloads = true
    var deleteWatched = false
    @Volatile var episodeAlerts = false
    var subtitleRetries = 15
    // Stremio account (only the auth token is kept, never the password)
    var stremioAuthKey: String? = null; private set
    var stremioEmail: String? = null; private set
    var lastSync = 0L; private set
    var importedAddons = JSONArray(); private set
    private var accountSources = mutableListOf<String>()
    private var accountSubs = mutableListOf<String>()
    var extraSources = mutableListOf<String>(); private set
    var extraSubs = mutableListOf<String>(); private set
    private var migrated = false
    val sourceTimeoutMs = 45_000L   // AIOStreams searches many scrapers; cold searches can take 20 s+
    val subtitleTimeoutMs = 300_000L

    init { load() }

    /** /storage/emulated/0/StremiOffline when "All files access" is granted, else the app's own folder. */
    fun defaultDir(): File {
        val shared = File(Environment.getExternalStorageDirectory(), "StremiOffline")
        if (hasAllFiles() && (shared.exists() || shared.mkdirs())) return shared
        return File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "StremiOffline").apply { mkdirs() }
    }

    fun hasAllFiles(): Boolean = Environment.isExternalStorageManager()

    @Synchronized fun load() {
        val j = U.readJson(file) ?: return
        j.str("downloadDir")?.let { downloadDir = File(it) }
        j.optJSONArray("sourceAddons")?.let { a -> sourceAddons = MutableList(a.length()) { a.getString(it) } }
        j.optJSONArray("subtitleAddons")?.let { a -> subtitleAddons = MutableList(a.length()) { a.getString(it) } }
        player = PlaybackLauncher.preference(j.optString("player"))
        autoOnlineSubs = j.optBoolean("autoOnlineSubs", true)
        seekSeconds = j.optInt("seekSeconds", 10).takeIf { it in listOf(1, 2, 5, 10, 15, 20, 30) } ?: 10
        progressiveSeek = j.optBoolean("progressiveSeek", true)
        playerFallback = j.optBoolean("playerFallback", true)
        matchFrameRate = j.optBoolean("matchFrameRate", true)
        passthrough = j.optBoolean("passthrough", false)
        stremioProgressSync = j.optBoolean("stremioProgressSync", true)
        autoUpdate = j.optBoolean("autoUpdate", true)
        updateToken = j.str("updateToken")
        uiLanguage = j.optString("uiLanguage", "en").takeIf { it in UI_LANGUAGES } ?: "en"
        uiZoom = j.optInt("uiZoom", 100).takeIf { it in UI_ZOOMS } ?: 100
        showTitles = j.optBoolean("showTitles", false)
        blurUnwatched = j.optBoolean("blurUnwatched", false)
        autoplayNext = j.optBoolean("autoplayNext", true)
        nextPopup = j.optInt("nextPopup", 15).takeIf { it in NEXT_POPUPS } ?: 15
        subSize = j.optInt("subSize", 1).coerceIn(0, 4)
        subColor = j.optString("subColor", "#FFFFFF").takeIf { it in SUB_COLORS } ?: "#FFFFFF"
        subBackground = j.optString("subBackground", "semi").takeIf { it in SUB_BACKGROUNDS } ?: "semi"
        subOutline = j.optString("subOutline", "shadow").takeIf { it in SUB_OUTLINES } ?: "shadow"
        introSkip = j.optString("introSkip", "auto").takeIf { it in setOf("auto", "button", "off") } ?: "auto"
        audioLanguage = AudioLanguages.preference(j.optString("audioLanguage"))
        j.optJSONArray("subtitleLangs")?.let { a -> subtitleLangs = MutableList(a.length()) { a.getString(it) } }
        maxSubsPerLang = j.optInt("maxSubsPerLang", maxSubsPerLang)
        maxConcurrent = j.optInt("maxConcurrent", maxConcurrent)
        wifiOnly = j.optBoolean("wifiOnly", false); nightOnly = j.optBoolean("nightOnly", false)
        nightStart = j.optInt("nightStart", 1).coerceIn(0, 23); nightEnd = j.optInt("nightEnd", 7).coerceIn(0, 23)
        storageLimitGb = j.optInt("storageLimitGb", 0).coerceIn(0, 4000)
        homeAssistantUrl = j.str("homeAssistantUrl"); homeAssistantToken = j.str("homeAssistantToken"); homeAssistantDevice = j.optString("homeAssistantDevice", "")
        metaUrl = j.optString("metaUrl", metaUrl)
        quality = j.optString("quality", quality)
        // 3.0: the old default (1080p) becomes "best for this device"; a choice made on purpose (720p / 4K) stays
        if (!j.optBoolean("v3", false)) { if (quality == "1080p") quality = "auto"; v3 = true }
        preferCompatible = j.optBoolean("preferCompatible", preferCompatible)
        smartDownloads = j.optBoolean("smartDownloads", smartDownloads)
        episodeAlerts = j.optBoolean("episodeAlerts", false)
        deleteWatched = j.optBoolean("deleteWatched", deleteWatched)
        stremioAuthKey = j.str("stremioAuthKey"); stremioEmail = j.str("stremioEmail"); lastSync = j.optLong("lastSync")
        importedAddons = j.optJSONArray("importedAddons") ?: JSONArray()
        fun l(k: String) = j.optJSONArray(k)?.let { a -> MutableList(a.length()) { a.getString(it) } }
        accountSources = l("accountSources") ?: mutableListOf(); accountSubs = l("accountSubs") ?: mutableListOf()
        if (j.has("extraSources")) { extraSources = l("extraSources")!!; extraSubs = l("extraSubs") ?: mutableListOf() }
        else { extraSources = sourceAddons.toMutableList(); extraSubs = subtitleAddons.toMutableList() } // first run after upgrade
        recompute()
    }

    /** Effective lists = imported from the Stremio account + extra links added by hand. */
    private fun recompute() {
        sourceAddons = (accountSources + extraSources).distinct().toMutableList()
        val subs = (accountSubs + extraSubs).distinct().toMutableList()
        subtitleAddons = subs.ifEmpty { mutableListOf("https://opensubtitles-v3.strem.io/manifest.json") }
    }

    @Synchronized fun setAccount(key: String, email: String) { stremioAuthKey = key; stremioEmail = email; save() }
    @Synchronized fun clearAccount() {
        stremioAuthKey = null; stremioEmail = null; lastSync = 0; importedAddons = JSONArray()
        accountSources.clear(); accountSubs.clear(); recompute(); save()
    }
    @Synchronized fun setImported(sources: List<String>, subs: List<String>, addons: JSONArray) {
        accountSources = sources.toMutableList(); accountSubs = subs.toMutableList(); importedAddons = addons
        lastSync = System.currentTimeMillis(); recompute(); save()
    }

    /** Re-evaluate the folder after the user grants storage access. */
    @Synchronized fun refreshDir() {
        val shared = File(Environment.getExternalStorageDirectory(), "StremiOffline")
        if (hasAllFiles() && !downloadDir.absolutePath.startsWith(shared.absolutePath) && downloadDir.absolutePath.contains("/Android/data/")) {
            downloadDir = defaultDir(); save()
        }
    }

    @Synchronized fun toJson(): JSONObject = JSONObject().apply {
        put("downloadDir", downloadDir.absolutePath)
        put("sourceAddons", JSONArray(sourceAddons))
        put("subtitleAddons", JSONArray(subtitleAddons))
        put("player", player)
        put("autoOnlineSubs", autoOnlineSubs)
        put("seekSeconds", seekSeconds)
        put("progressiveSeek", progressiveSeek)
        put("playerFallback", playerFallback); put("matchFrameRate", matchFrameRate); put("passthrough", passthrough)
        put("stremioProgressSync", stremioProgressSync); put("autoUpdate", autoUpdate); put("mpvRetired", mpvRetired);
        put("uiLanguage", uiLanguage); put("uiZoom", uiZoom); put("showTitles", showTitles); put("blurUnwatched", blurUnwatched)
        put("autoplayNext", autoplayNext); put("nextPopup", nextPopup)
        put("subSize", subSize); put("subColor", subColor); put("subBackground", subBackground); put("subOutline", subOutline); put("updateToken", updateToken ?: JSONObject.NULL)
        put("introSkip", introSkip)
        put("episodeAlerts", episodeAlerts)
        put("audioLanguage", audioLanguage)
        put("subtitleLangs", JSONArray(subtitleLangs))
        put("maxSubsPerLang", maxSubsPerLang); put("maxConcurrent", maxConcurrent)
        put("wifiOnly", wifiOnly); put("nightOnly", nightOnly); put("nightStart", nightStart); put("nightEnd", nightEnd); put("storageLimitGb", storageLimitGb)
        put("homeAssistantUrl", homeAssistantUrl ?: JSONObject.NULL); put("homeAssistantToken", homeAssistantToken ?: JSONObject.NULL); put("homeAssistantDevice", homeAssistantDevice)
        put("metaUrl", metaUrl); put("quality", quality); put("v3", true)
        put("preferCompatible", preferCompatible); put("smartDownloads", smartDownloads); put("deleteWatched", deleteWatched)
        put("stremioAuthKey", stremioAuthKey ?: JSONObject.NULL); put("stremioEmail", stremioEmail ?: JSONObject.NULL); put("lastSync", lastSync)
        put("importedAddons", importedAddons); put("accountSources", JSONArray(accountSources)); put("accountSubs", JSONArray(accountSubs))
        put("extraSources", JSONArray(extraSources)); put("extraSubs", JSONArray(extraSubs))
    }

    /** What the UI may see (no auth token). */
    @Synchronized fun publicJson(): JSONObject = toJson().apply { remove("stremioAuthKey"); remove("updateToken"); remove("homeAssistantToken"); put("hasUpdateToken", updateToken != null); put("hasHomeAssistantToken", homeAssistantToken != null); put("signedIn", stremioAuthKey != null); put("audioOptions", JSONObject(AudioLanguages.options)) }

    @Synchronized fun save() = U.writeAtomic(file, toJson().toString(2))

    private fun list(v: Any?): List<String> = when (v) {
        is JSONArray -> List(v.length()) { v.optString(it) }
        null -> emptyList()
        else -> v.toString().split(Regex("[\\n,]+"))
    }

    fun normalizeAddon(u: String): String? {
        var s = u.trim()
        if (s.isEmpty()) return null
        s = s.replace(Regex("^stremio://", RegexOption.IGNORE_CASE), "https://")
        if (!Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(s)) return null
        s = s.trimEnd('/')
        if (!Regex("/manifest\\.json(\\?.*)?$", RegexOption.IGNORE_CASE).containsMatchIn(s)) s += "/manifest.json"
        return s
    }

    @Synchronized fun update(p: JSONObject) {
        if (p.has("extraSources")) extraSources = list(p.get("extraSources")).mapNotNull { normalizeAddon(it) }.distinct().toMutableList()
        if (p.has("extraSubs")) extraSubs = list(p.get("extraSubs")).mapNotNull { normalizeAddon(it) }.distinct().toMutableList()
        if (p.has("sourceAddons")) extraSources = list(p.get("sourceAddons")).mapNotNull { normalizeAddon(it) }.distinct().toMutableList()
        if (p.has("subtitleAddons")) extraSubs = list(p.get("subtitleAddons")).mapNotNull { normalizeAddon(it) }.distinct().toMutableList()
        recompute()
        if (p.has("player")) player = PlaybackLauncher.preference(p.optString("player"))
        if (p.has("autoOnlineSubs")) autoOnlineSubs = p.optBoolean("autoOnlineSubs", autoOnlineSubs)
        if (p.has("seekSeconds")) p.optInt("seekSeconds").takeIf { it in listOf(1, 2, 5, 10, 15, 20, 30) }?.let { seekSeconds = it }
        if (p.has("progressiveSeek")) progressiveSeek = p.optBoolean("progressiveSeek", progressiveSeek)
        if (p.has("playerFallback")) playerFallback = p.optBoolean("playerFallback", playerFallback)
        if (p.has("matchFrameRate")) matchFrameRate = p.optBoolean("matchFrameRate", matchFrameRate)
        if (p.has("passthrough")) passthrough = p.optBoolean("passthrough", passthrough)
        if (p.has("stremioProgressSync")) stremioProgressSync = p.optBoolean("stremioProgressSync", stremioProgressSync)
        if (p.has("autoUpdate")) autoUpdate = p.optBoolean("autoUpdate", autoUpdate)
        if (p.has("updateToken")) updateToken = p.optString("updateToken").trim().takeIf { it.isNotEmpty() && it != "null" }
        if (p.has("introSkip") && p.optString("introSkip") in setOf("auto", "button", "off")) introSkip = p.optString("introSkip")
        if (p.has("uiLanguage") && p.optString("uiLanguage") in UI_LANGUAGES) uiLanguage = p.optString("uiLanguage")
        if (p.has("uiZoom") && p.optInt("uiZoom") in UI_ZOOMS) uiZoom = p.optInt("uiZoom")
        if (p.has("showTitles")) showTitles = p.optBoolean("showTitles", showTitles)
        if (p.has("blurUnwatched")) blurUnwatched = p.optBoolean("blurUnwatched", blurUnwatched)
        if (p.has("autoplayNext")) autoplayNext = p.optBoolean("autoplayNext", autoplayNext)
        if (p.has("nextPopup") && p.optInt("nextPopup") in NEXT_POPUPS) nextPopup = p.optInt("nextPopup")
        if (p.has("subSize")) subSize = p.optInt("subSize", subSize).coerceIn(0, 4)
        if (p.has("subColor") && p.optString("subColor") in SUB_COLORS) subColor = p.optString("subColor")
        if (p.has("subBackground") && p.optString("subBackground") in SUB_BACKGROUNDS) subBackground = p.optString("subBackground")
        if (p.has("subOutline") && p.optString("subOutline") in SUB_OUTLINES) subOutline = p.optString("subOutline")
        if (p.has("audioLanguage")) audioLanguage = AudioLanguages.preference(p.optString("audioLanguage"))
        if (p.has("subtitleLangs")) subtitleLangs = list(p.get("subtitleLangs")).map { U.normLang(it) }.filter { it != "und" }.distinct().toMutableList().ifEmpty { mutableListOf("ell") }
        if (p.has("maxSubsPerLang")) maxSubsPerLang = p.optInt("maxSubsPerLang", 2).coerceIn(1, 5)
        if (p.has("maxConcurrent")) maxConcurrent = p.optInt("maxConcurrent", 1).coerceIn(1, 4)
        if (p.has("wifiOnly")) wifiOnly = p.optBoolean("wifiOnly")
        if (p.has("nightOnly")) nightOnly = p.optBoolean("nightOnly")
        if (p.has("nightStart")) nightStart = p.optInt("nightStart", 1).coerceIn(0, 23)
        if (p.has("nightEnd")) nightEnd = p.optInt("nightEnd", 7).coerceIn(0, 23)
        if (p.has("storageLimitGb")) storageLimitGb = p.optInt("storageLimitGb", 0).coerceIn(0, 4000)
        if (p.has("homeAssistantUrl")) homeAssistantUrl = p.optString("homeAssistantUrl").trim().trimEnd('/').takeIf { Regex("^https?://[^\\s]+$").matches(it) }
        if (p.has("homeAssistantToken")) homeAssistantToken = p.optString("homeAssistantToken").trim().takeIf { it.isNotEmpty() && it != "null" }
        if (p.has("homeAssistantDevice")) homeAssistantDevice = p.optString("homeAssistantDevice").trim().take(40)
        if (p.has("quality") && p.optString("quality") in U.RES) quality = p.optString("quality")
        if (p.has("preferCompatible")) preferCompatible = p.optBoolean("preferCompatible")
        if (p.has("smartDownloads")) smartDownloads = p.optBoolean("smartDownloads")
        if (p.has("episodeAlerts")) episodeAlerts = p.optBoolean("episodeAlerts")
        if (p.has("deleteWatched")) deleteWatched = p.optBoolean("deleteWatched")
        save()
    }

    companion object {
        val UI_LANGUAGES = setOf("en", "el")
        val UI_ZOOMS = setOf(90, 100, 115, 130)
        val NEXT_POPUPS = setOf(0, 10, 15, 20, 30)
        val SUB_COLORS = setOf("#FFFFFF", "#FFFF00", "#00FFFF", "#00FF00", "#FF00FF", "#FF0000", "#0000FF", "#000000")
        val SUB_BACKGROUNDS = setOf("none", "semi", "solid")
        val SUB_OUTLINES = setOf("none", "shadow", "outline")
        /** Text size factor per subSize step (Small … Largest), shared by all three players. */
        val SUB_SCALES = floatArrayOf(.85f, 1.15f, 1.4f, 1.7f, 2f)
    }
}
