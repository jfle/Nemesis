package gr.fletouris.nemesis

import android.content.Context
import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** Settings, stored privately in the app's files dir (addon URLs may contain personal keys). */
class Config(private val ctx: Context) {
    private val file = File(ctx.filesDir, "config.json")
    var downloadDir: File = defaultDir()
    @Volatile private var localProviders = emptyList<String>()
    @Volatile var serverSource: String? = null
    val streamProviders get() = serverSource?.let { listOf(it) } ?: localProviders
    @Volatile var tmdbKey: String? = null; private set
    @Volatile var catalogRegion = deviceRegion(); private set
    @Volatile var catalogLanguage = deviceCatalogLanguage(); private set
    @Volatile var player = "media3"
    @Volatile var autoOnlineSubs = true
    @Volatile var safeAutoStreams = true
    @Volatile var seekSeconds = 10
    @Volatile var progressiveSeek = true
    @Volatile var playerFallback = true   // retry a failed stream in the next built-in player
    @Volatile var matchFrameRate = true   // switch the TV refresh rate to the video's frame rate
    @Volatile var tunneling = true        // tunneled video on TVs: smoother 4K/HDR (Media3 only)
    @Volatile var passthrough = false     // send Dolby/DTS untouched to a soundbar or receiver
    @Volatile var progressSync = true
    @Volatile var autoUpdate = true
    @Volatile var mpvRetired = false
    // 4.0 — settings
    @Volatile var uiLanguage = deviceUiLanguage()   // interface language: "en" or "el"
    @Volatile var uiZoom = 100               // interface zoom, percent
    @Volatile var glassTransparency = 38     // 6.16: liquid glass transparency, percent (0 solid .. 100 fully clear)
    @Volatile var glassColor = "#232646"     // 6.16: liquid glass tint, #RRGGBB
    @Volatile var myAppsShowRecent = true    // 6.18: show the Recent apps section on My Apps
    @Volatile var myAppsShowAll = true       // 6.18: show every installed launchable app on My Apps
    @Volatile var homeReturnHome = true      // 6.18: Home button returns to the Home page
    @Volatile var homeBackStays = true       // 6.18: Back at the root stays when AtlasMedia is the home screen
    @Volatile var wifiLockEnabled = false    // 6.19: optional Wi-Fi access point lock (BSSID pin, device only)
    @Volatile var wifiLockSsid = ""; private set
    @Volatile var wifiLockBssid = ""; private set
    @Volatile private var wifiLockPassword = ""   // kept sealed in config.json, never shared
    val wifiLockConfigured: Boolean get() = wifiLockSsid.isNotEmpty() && wifiLockBssid.isNotEmpty() && wifiLockPassword.isNotEmpty()
    val hasWifiLockPassword: Boolean get() = wifiLockPassword.isNotEmpty()
    fun wifiLockPassphrase(): String = wifiLockPassword
    @Volatile var showTitles = false         // show title under catalog items
    @Volatile var blurUnwatched = false      // blur unwatched episodes image
    @Volatile var navSounds = true           // soft move/enter tones while navigating the interface
    @Volatile var autoplayNext = true        // auto-play next episode
    @Volatile var prepareBeforePlay = true   // 6.11: settle subtitles, timing, refresh rate and intro before the video starts
    @Volatile var nextPopup = 15             // seconds the next-episode notice counts down (0 = off)
    @Volatile var subSize = 1                // 0 small … 4 largest
    @Volatile var subColor = "#FFFFFF"
    @Volatile var subBackground = "semi"     // none | semi | solid
    @Volatile var subOutline = "shadow"      // none | shadow | outline
    @Volatile var updateToken: String? = null   // read-only GitHub token, only needed while the repository is private
    @Volatile var introSkip = "auto"      // opening credits: "auto" (skip with Undo), "button" or "off"
    @Volatile var audioLanguage = "eng"
    @Volatile var streamRules = StreamRules()
    @Volatile var contentRules = ContentRules()
    /**
     * Subtitles: [translationLanguage] is the subtitle language (stored under its old name; the device language when unset), the only
     * language looked for and shown. [subtitleSources] are the preferred languages to translate from, in order,
     * used only when no subtitle in the subtitle language exists. Any other language is still used after them. [showSourceFallback]: show the source subtitle
     * untranslated when no translation can be made.
     */
    @Volatile var translationLanguage: String? = null
    @Volatile var subtitleSources: List<String> = listOf("eng")
    @Volatile var showSourceFallback = true
    val subtitleLanguage: String get() = translationLanguage ?: deviceSubtitleLanguage()
    /** The subtitle language first, then the source languages: what players and downloads look for. */
    val subtitleLangs: List<String> get() = (listOf(subtitleLanguage) + subtitleSources).distinct()
    @Volatile var launchOnBoot = false
    // 6.8: screen saver. null = the device default (on for a TV, off on phones and tablets).
    @Volatile var screenSaver: Boolean? = null
    @Volatile var saverDelay = 5               // minutes without input before it starts while browsing
    @Volatile var saverContent = "smart"       // smart | library | clock
    @Volatile var saverDim = 15                // minutes before it fades to a near-black clock (0 = never)
    @Volatile var saverSleep = 15              // minutes after dimming before the TV may sleep (0 = never)
    val isTelevision: Boolean get() = ctx.packageManager.hasSystemFeature("android.software.leanback")
    val screenSaverOn: Boolean get() = screenSaver ?: isTelevision
    /** The screen stays on while the app is open on a TV, or wherever the screen saver protects it. */
    val keepScreenOn: Boolean get() = isTelevision || screenSaverOn
    var maxSubsPerLang = 2
    var maxConcurrent = 1
    // Travel-friendly downloads
    @Volatile var wifiOnly = false            // only download on Wi-Fi / unmetered networks
    @Volatile var nightOnly = false           // only download between nightStart and nightEnd (local time)
    @Volatile var nightStart = 1
    @Volatile var nightEnd = 7
    @Volatile var storageLimitGb = 0          // 0 = no limit
    @Volatile var homeAssistantUrl: String? = null   // e.g. http://192.168.1.10:8123
    @Volatile var homeAssistantToken: String? = null // long-lived access token (kept on the device only)
    @Volatile var homeAssistantDevice = ""    // name used in Home Assistant events
    @Volatile var myApps = emptyList<String>(); private set   // 4.1: package names shown on My Apps, in order
    @Volatile var myAppsHidden = emptySet<String>(); private set   // 4.1: apps in myApps shown only after the PIN
    @Volatile var remoteKeys: Map<String, String> = emptyMap(); private set   // 6.14: button id -> "none" or package (absent = default)
    @Volatile var remoteKeysEnabled = true; private set   // 6.14: user switch for the remote-button accessibility service (survives boot)
    private var appsPinSalt: String? = null
    private var appsPinHash: String? = null   // SHA-256(salt + PIN); the PIN itself is never stored
    val hasAppsPin get() = appsPinHash != null
    var quality = "auto"  // 3.0: best for this device (1080p on an 11-inch tablet)
    var preferCompatible = true
    private var v3 = false
    var smartDownloads = true
    var deleteWatched = false
    @Volatile var episodeAlerts = false
    // The library account is the paired AtlasMedia Server (NemesisAccount). Its tokens live in the Keystore-sealed
    // no-backup store and are never part of these settings, Config Master replication or backups.
    val sourceTimeoutMs = 45_000L   // aggregator addons search many scrapers; cold searches can take 20 s+
    val subtitleTimeoutMs = 300_000L

    init { load() }

    /** The shared downloads folder when "All files access" is granted, else the app's own folder. */
    fun defaultDir(): File {
        val shared = File(Environment.getExternalStorageDirectory(), "Nemesis")
        if (hasAllFiles() && (shared.exists() || shared.mkdirs())) return shared
        return File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "Nemesis").apply { mkdirs() }
    }

    fun hasAllFiles(): Boolean = Environment.isExternalStorageManager()

    @Synchronized fun load() {
        val j = U.readJson(file) ?: return
        read(j)
    }

    @Synchronized internal fun restoreBackup(snapshot: JSONObject) {
        read(snapshot)
        save()
    }

    private fun read(j: JSONObject) {
        j.str("downloadDir")?.let { downloadDir = File(it) }
        localProviders = list(j.optJSONArray("streamProviders")).mapNotNull(EmbeddedStreams::manifestUrl).distinct().take(EmbeddedStreams.MAX_PROVIDERS)
        tmdbKey = j.str("tmdbKey")
        catalogRegion = j.optString("catalogRegion").takeIf { REGION.matches(it) } ?: deviceRegion()
        catalogLanguage = j.optString("catalogLanguage").takeIf { LANGUAGE.matches(it) } ?: deviceCatalogLanguage()
        // 6.3: Media3 is the default player. Settings saved before then switch to it once; a later choice is kept.
        player = if (j.optBoolean("playerDefaultV2")) PlaybackLauncher.preference(j.optString("player")) else "media3"
        autoOnlineSubs = j.optBoolean("autoOnlineSubs", true)
        safeAutoStreams = j.optBoolean("safeAutoStreams", true)
        seekSeconds = j.optInt("seekSeconds", 10).takeIf { it in listOf(1, 2, 5, 10, 15, 20, 30) } ?: 10
        progressiveSeek = j.optBoolean("progressiveSeek", true)
        playerFallback = j.optBoolean("playerFallback", true)
        matchFrameRate = j.optBoolean("matchFrameRate", true)
        passthrough = j.optBoolean("passthrough", false)
        tunneling = j.optBoolean("tunneling", true)
        progressSync = j.optBoolean("progressSync", true)
        autoUpdate = j.optBoolean("autoUpdate", true)
        updateToken = j.str("updateToken")
        uiLanguage = j.optString("uiLanguage", deviceUiLanguage()).takeIf { it in UI_LANGUAGES } ?: deviceUiLanguage()
        uiZoom = j.optInt("uiZoom", 100).takeIf { it in UI_ZOOMS } ?: 100
        glassTransparency = GlassMaterial.clampTransparency(j.optInt("glassTransparency", 38))
        glassColor = j.optString("glassColor", "#232646").takeIf { GLASS_COLOR.matches(it) }?.uppercase() ?: "#232646"
        myAppsShowRecent = j.optBoolean("myAppsShowRecent", true)
        myAppsShowAll = j.optBoolean("myAppsShowAll", true)
        homeReturnHome = j.optBoolean("homeReturnHome", true)
        homeBackStays = j.optBoolean("homeBackStays", true)
        wifiLockEnabled = j.optBoolean("wifiLockEnabled", false)
        wifiLockSsid = j.optString("wifiLockSsid", "").takeIf { it.toByteArray(Charsets.UTF_8).size <= 32 } ?: ""
        wifiLockBssid = j.optString("wifiLockBssid", "").uppercase().takeIf { WIFI_BSSID.matches(it) } ?: ""
        wifiLockPassword = Vault.open(j.optString("wifiLockPassword", ""))
        showTitles = j.optBoolean("showTitles", false)
        blurUnwatched = j.optBoolean("blurUnwatched", false)
        navSounds = j.optBoolean("navSounds", true)
        autoplayNext = j.optBoolean("autoplayNext", true)
        prepareBeforePlay = j.optBoolean("prepareBeforePlay", true)
        nextPopup = j.optInt("nextPopup", 15).takeIf { it in NEXT_POPUPS } ?: 15
        subSize = j.optInt("subSize", 1).coerceIn(0, 4)
        subColor = j.optString("subColor", "#FFFFFF").takeIf { it in SUB_COLORS } ?: "#FFFFFF"
        subBackground = j.optString("subBackground", "semi").takeIf { it in SUB_BACKGROUNDS } ?: "semi"
        subOutline = j.optString("subOutline", "shadow").takeIf { it in SUB_OUTLINES } ?: "shadow"
        introSkip = j.optString("introSkip", "auto").takeIf { it in setOf("auto", "button", "off") } ?: "auto"
        audioLanguage = AudioLanguages.preference(j.optString("audioLanguage"))
        streamRules = StreamRules.from(j.optJSONObject("streamRules"))
        contentRules = ContentRules.from(j.optJSONObject("contentRules"))
        translationLanguage = j.str("translationLanguage")?.takeIf { it in AiKinds.languages }
        subtitleSources = j.optJSONArray("subtitleSources")?.let { sources(list(it)) }
            ?: j.optJSONArray("subtitleLangs")?.let { legacySources(list(it)) } ?: listOf("eng")
        showSourceFallback = j.optBoolean("showSourceFallback", true)
        launchOnBoot = j.optBoolean("launchOnBoot")
        screenSaver = if (j.has("screenSaver") && !j.isNull("screenSaver")) j.optBoolean("screenSaver") else null
        saverDelay = j.optInt("saverDelay", 5).takeIf { it in SAVER_DELAYS } ?: 5
        saverContent = j.optString("saverContent", "smart").takeIf { it in SAVER_CONTENT } ?: "smart"
        saverDim = j.optInt("saverDim", 15).takeIf { it in SAVER_DIMS } ?: 15
        saverSleep = j.optInt("saverSleep", 15).takeIf { it in SAVER_SLEEPS } ?: 15
        maxSubsPerLang = j.optInt("maxSubsPerLang", maxSubsPerLang)
        maxConcurrent = j.optInt("maxConcurrent", maxConcurrent)
        wifiOnly = j.optBoolean("wifiOnly", false); nightOnly = j.optBoolean("nightOnly", false)
        nightStart = j.optInt("nightStart", 1).coerceIn(0, 23); nightEnd = j.optInt("nightEnd", 7).coerceIn(0, 23)
        storageLimitGb = j.optInt("storageLimitGb", 0).coerceIn(0, 4000)
        homeAssistantUrl = j.str("homeAssistantUrl"); homeAssistantToken = j.str("homeAssistantToken"); homeAssistantDevice = j.optString("homeAssistantDevice", "")
        myApps = list(j.optJSONArray("myApps")).filter(MyApps::validPackage).distinct().take(MyApps.MAX)
        appsPinSalt = j.str("appsPinSalt"); appsPinHash = j.str("appsPinHash")
        if (appsPinSalt == null) appsPinHash = null
        myAppsHidden = if (appsPinHash == null) emptySet() else list(j.optJSONArray("myAppsHidden")).filter { it in myApps }.toSet()
        remoteKeys = RemoteKeys.clean(j.optJSONObject("remoteKeys"))
        remoteKeysEnabled = j.optBoolean("remoteKeysEnabled", true)
        quality = j.optString("quality", quality)
        // 3.0: the old default (1080p) becomes "best for this device"; a choice made on purpose (720p / 4K) stays
        if (!j.optBoolean("v3", false)) { if (quality == "1080p") quality = "auto"; v3 = true }
        preferCompatible = j.optBoolean("preferCompatible", preferCompatible)
        smartDownloads = j.optBoolean("smartDownloads", smartDownloads)
        episodeAlerts = j.optBoolean("episodeAlerts", false)
        deleteWatched = j.optBoolean("deleteWatched", deleteWatched)
    }

    @Synchronized fun sharedSnapshot(): JSONObject = withoutDeviceSettings(toJson())

    @Synchronized fun applySharedSnapshot(shared: JSONObject) {
        read(mergeShared(toJson(), shared))
        save()
    }


    /** Re-evaluate the folder after the user grants storage access. */
    @Synchronized fun refreshDir() {
        val shared = File(Environment.getExternalStorageDirectory(), "Nemesis")
        if (hasAllFiles() && !downloadDir.absolutePath.startsWith(shared.absolutePath) && downloadDir.absolutePath.contains("/Android/data/")) {
            downloadDir = defaultDir(); save()
        }
    }

    @Synchronized fun toJson(): JSONObject = JSONObject().apply {
        put("downloadDir", downloadDir.absolutePath)
        put("streamProviders", JSONArray(localProviders))
        put("tmdbKey", tmdbKey ?: JSONObject.NULL)
        put("catalogRegion", catalogRegion); put("catalogLanguage", catalogLanguage)
        put("player", player); put("playerDefaultV2", true)
        put("autoOnlineSubs", autoOnlineSubs)
        put("safeAutoStreams", safeAutoStreams)
        put("seekSeconds", seekSeconds)
        put("progressiveSeek", progressiveSeek)
        put("playerFallback", playerFallback); put("matchFrameRate", matchFrameRate); put("passthrough", passthrough); put("tunneling", tunneling)
        put("progressSync", progressSync); put("autoUpdate", autoUpdate); put("mpvRetired", mpvRetired);
        put("uiLanguage", uiLanguage); put("uiZoom", uiZoom); put("glassTransparency", glassTransparency); put("glassColor", glassColor); put("showTitles", showTitles); put("blurUnwatched", blurUnwatched); put("navSounds", navSounds)
        put("myAppsShowRecent", myAppsShowRecent); put("myAppsShowAll", myAppsShowAll); put("homeReturnHome", homeReturnHome); put("homeBackStays", homeBackStays)
        put("wifiLockEnabled", wifiLockEnabled); put("wifiLockSsid", wifiLockSsid); put("wifiLockBssid", wifiLockBssid); put("wifiLockPassword", Vault.seal(wifiLockPassword))
        put("autoplayNext", autoplayNext); put("nextPopup", nextPopup); put("prepareBeforePlay", prepareBeforePlay)
        put("subSize", subSize); put("subColor", subColor); put("subBackground", subBackground); put("subOutline", subOutline); put("updateToken", updateToken ?: JSONObject.NULL)
        put("introSkip", introSkip)
        put("episodeAlerts", episodeAlerts)
        put("audioLanguage", audioLanguage)
        put("streamRules", streamRules.toJson()); put("contentRules", contentRules.toJson())
        put("subtitleLangs", JSONArray(subtitleLangs)) // read by players on older versions
        put("subtitleSources", JSONArray(subtitleSources)); put("showSourceFallback", showSourceFallback)
        put("translationLanguage", translationLanguage ?: JSONObject.NULL); put("subtitleLanguage", subtitleLanguage)
        put("translationLanguages", JSONObject(AiKinds.languages))
        put("launchOnBoot", launchOnBoot)
        put("screenSaver", screenSaver ?: JSONObject.NULL); put("saverDelay", saverDelay); put("saverContent", saverContent)
        put("saverDim", saverDim); put("saverSleep", saverSleep)
        put("maxSubsPerLang", maxSubsPerLang); put("maxConcurrent", maxConcurrent)
        put("wifiOnly", wifiOnly); put("nightOnly", nightOnly); put("nightStart", nightStart); put("nightEnd", nightEnd); put("storageLimitGb", storageLimitGb)
        put("homeAssistantUrl", homeAssistantUrl ?: JSONObject.NULL); put("homeAssistantToken", homeAssistantToken ?: JSONObject.NULL); put("homeAssistantDevice", homeAssistantDevice)
        put("myApps", JSONArray(myApps)); put("myAppsHidden", JSONArray(myAppsHidden.toList()))
        put("remoteKeys", RemoteKeys.toJson(remoteKeys))
        put("remoteKeysEnabled", remoteKeysEnabled)
        put("appsPinSalt", appsPinSalt ?: JSONObject.NULL); put("appsPinHash", appsPinHash ?: JSONObject.NULL)
        put("quality", quality); put("v3", true)
        put("preferCompatible", preferCompatible); put("smartDownloads", smartDownloads); put("deleteWatched", deleteWatched)
    }

    /** What the UI may see (no auth token). */
    private fun sources(values: List<String>) = values.map { U.normLang(it) }.filter { it in AiKinds.languages }.distinct().take(8)
    /** Before 5.4 one list held the languages to show; everything but the subtitle language becomes a source. */
    private fun legacySources(values: List<String>) = sources(values).filter { it != subtitleLanguage }.ifEmpty { listOf("eng") }

    @Synchronized fun publicJson(): JSONObject = toJson().apply {
        put("serverSource", serverSource != null)
        put("nativeControl", NativeControl.connected)
        put("screenSaver", screenSaverOn); put("isTelevision", isTelevision)
        remove("updateToken"); remove("homeAssistantToken"); remove("tmdbKey"); remove("wifiLockPassword")
        remove("myApps"); remove("myAppsHidden"); remove("appsPinSalt"); remove("appsPinHash")   // only through /api/apps
        put("hasAppsPin", appsPinHash != null)
        put("hasUpdateToken", updateToken != null); put("hasHomeAssistantToken", homeAssistantToken != null)
        put("hasTmdbKey", tmdbKey != null)
        put("audioOptions", JSONObject(AudioLanguages.options))
        put("audioOrder", JSONArray(AudioLanguages.allowed(audioLanguage)))
    }

    @Synchronized fun save() = U.writeAtomic(file, toJson().toString(2))

    // ---- 4.1 My Apps: list, hidden apps and their 4-digit PIN
    private fun pinHash(salt: String, pin: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest("$salt:$pin".toByteArray()).joinToString("") { "%02x".format(it) }

    @Synchronized fun checkAppsPin(pin: String): Boolean {
        val salt = appsPinSalt ?: return false; val hash = appsPinHash ?: return false
        return java.security.MessageDigest.isEqual(pinHash(salt, pin).toByteArray(), hash.toByteArray())
    }

    /** Sets a new 4-digit PIN, or removes it (null): without a PIN nothing can stay hidden, so every app becomes visible. */
    @Synchronized fun setAppsPin(pin: String?) {
        if (pin == null) { appsPinSalt = null; appsPinHash = null; myAppsHidden = emptySet() }
        else {
            if (!Regex("^\\d{4}$").matches(pin)) throw ApiError(400, "The PIN must be 4 digits.")
            val salt = java.util.UUID.randomUUID().toString()
            appsPinSalt = salt; appsPinHash = pinHash(salt, pin)
        }
        save()
    }

    /**
     * Saves the My Apps order. Unlocked (PIN entered): [order] and [hidden] replace everything.
     * Locked: hidden apps are not shown to the screen, so they are kept as they are and only the visible ones change.
     */
    @Synchronized fun setMyApps(order: List<String>, hidden: Collection<String>?, unlocked: Boolean) {
        val apps = order.map(String::trim).distinct()
        if (apps.any { !MyApps.validPackage(it) }) throw ApiError(400, "Unknown app.")
        val next: List<String>; val nextHidden: Set<String>
        if (unlocked) {
            next = apps
            nextHidden = (hidden?.toSet() ?: myAppsHidden).filter { it in apps }.toSet()
        } else {
            next = (apps.filter { it !in myAppsHidden } + myApps.filter { it in myAppsHidden }).distinct()
            nextHidden = myAppsHidden
        }
        if (next.size > MyApps.MAX) throw ApiError(400, "Add up to ${MyApps.MAX} apps.")
        if (nextHidden.isNotEmpty() && appsPinHash == null) throw ApiError(400, "Set a PIN before hiding apps.")
        myApps = next; myAppsHidden = nextHidden
        save()
    }

    /** 6.19: Wi-Fi access point lock settings. Device only; the passphrase is stored sealed. */
    @Synchronized fun setWifiLock(enabled: Boolean?, ssid: String?, bssid: String?, password: String?) {
        var nextSsid = wifiLockSsid
        var nextBssid = wifiLockBssid
        var nextPassword = wifiLockPassword
        var nextEnabled = if (enabled != null) enabled else wifiLockEnabled
        if (ssid != null) {
            val s = ssid.trim()
            if (s.toByteArray(Charsets.UTF_8).size > 32) throw ApiError(400, "The Wi-Fi name can be at most 32 characters.")
            nextSsid = s
        }
        if (bssid != null) {
            val raw = bssid.trim()
            if (raw.isEmpty()) nextBssid = ""
            else {
                val b = raw.replace('-', ':').uppercase()
                if (!WIFI_BSSID.matches(b)) throw ApiError(400, "Enter the access point BSSID like F4:2D:06:7F:E1:28.")
                nextBssid = b
            }
        }
        if (password != null && password.isNotEmpty()) {
            if (password.length !in 8..63 || password.any { it.code !in 32..126 }) throw ApiError(400, "The Wi-Fi password must be 8 to 63 characters.")
            nextPassword = password
        }
        if (nextEnabled && (nextSsid.isEmpty() || nextBssid.isEmpty() || nextPassword.isEmpty())) {
            throw ApiError(400, "Enter the Wi-Fi name, access point BSSID and password before turning on the lock.")
        }
        wifiLockSsid = nextSsid; wifiLockBssid = nextBssid; wifiLockPassword = nextPassword; wifiLockEnabled = nextEnabled
        save()
    }

    /** 6.14: the user's master switch for the remote-button accessibility service. Kept on this device only. */
    @Synchronized fun setRemoteKeysEnabled(enabled: Boolean) {
        if (remoteKeysEnabled == enabled) return
        remoteKeysEnabled = enabled
        save()
    }

    private fun list(v: Any?): List<String> = when (v) {
        is JSONArray -> List(v.length()) { v.optString(it) }
        null -> emptyList()
        else -> v.toString().split(Regex("[\\n,]+"))
    }

    @Synchronized fun update(p: JSONObject) {
        if (p.has("streamProviders")) {
            val entries = list(p.get("streamProviders")).map(String::trim).filter(String::isNotEmpty)
            val providers = entries.map {
                EmbeddedStreams.manifestUrl(it) ?: throw ApiError(400, "Enter direct stream provider links. Pi and Nabu Casa add-on links cannot be used here.")
            }.distinct()
            if (providers.size > EmbeddedStreams.MAX_PROVIDERS) throw ApiError(400, "Use one stream source: your AIOStreams link.")
            localProviders = providers
        }
        if (p.has("tmdbKey")) tmdbKey = p.str("tmdbKey")?.trim()?.takeIf(String::isNotEmpty)
        if (p.has("catalogRegion")) p.optString("catalogRegion").uppercase().takeIf(REGION::matches)?.let { catalogRegion = it }
        if (p.has("catalogLanguage")) p.optString("catalogLanguage").takeIf(LANGUAGE::matches)?.let { catalogLanguage = it }
        if (p.has("player")) player = PlaybackLauncher.preference(p.optString("player"))
        if (p.has("autoOnlineSubs")) autoOnlineSubs = p.optBoolean("autoOnlineSubs", autoOnlineSubs)
        if (p.has("safeAutoStreams")) safeAutoStreams = p.optBoolean("safeAutoStreams", safeAutoStreams)
        if (p.has("seekSeconds")) p.optInt("seekSeconds").takeIf { it in listOf(1, 2, 5, 10, 15, 20, 30) }?.let { seekSeconds = it }
        if (p.has("progressiveSeek")) progressiveSeek = p.optBoolean("progressiveSeek", progressiveSeek)
        if (p.has("playerFallback")) playerFallback = p.optBoolean("playerFallback", playerFallback)
        if (p.has("matchFrameRate")) matchFrameRate = p.optBoolean("matchFrameRate", matchFrameRate)
        if (p.has("passthrough")) passthrough = p.optBoolean("passthrough", passthrough)
        if (p.has("tunneling")) tunneling = p.optBoolean("tunneling", tunneling)
        if (p.has("progressSync")) progressSync = p.optBoolean("progressSync", progressSync)
        if (p.has("autoUpdate")) autoUpdate = p.optBoolean("autoUpdate", autoUpdate)
        if (p.has("updateToken")) updateToken = p.optString("updateToken").trim().takeIf { it.isNotEmpty() && it != "null" }
        if (p.has("introSkip") && p.optString("introSkip") in setOf("auto", "button", "off")) introSkip = p.optString("introSkip")
        if (p.has("uiLanguage") && p.optString("uiLanguage") in UI_LANGUAGES) uiLanguage = p.optString("uiLanguage")
        if (p.has("uiZoom") && p.optInt("uiZoom") in UI_ZOOMS) uiZoom = p.optInt("uiZoom")
        if (p.has("glassTransparency")) glassTransparency = GlassMaterial.clampTransparency(p.optInt("glassTransparency", glassTransparency))
        if (p.has("glassColor")) {
            val color = p.optString("glassColor").trim()
            if (color.isEmpty()) glassColor = "#232646"
            else if (GLASS_COLOR.matches(color)) glassColor = color.uppercase()
            else throw ApiError(400, "Choose a glass color like #232646.")
        }
        if (p.has("myAppsShowRecent")) myAppsShowRecent = p.optBoolean("myAppsShowRecent", myAppsShowRecent)
        if (p.has("myAppsShowAll")) myAppsShowAll = p.optBoolean("myAppsShowAll", myAppsShowAll)
        if (p.has("homeReturnHome")) homeReturnHome = p.optBoolean("homeReturnHome", homeReturnHome)
        if (p.has("homeBackStays")) homeBackStays = p.optBoolean("homeBackStays", homeBackStays)
        if (p.has("showTitles")) showTitles = p.optBoolean("showTitles", showTitles)
        if (p.has("blurUnwatched")) blurUnwatched = p.optBoolean("blurUnwatched", blurUnwatched)
        if (p.has("navSounds")) navSounds = p.optBoolean("navSounds", navSounds)
        if (p.has("autoplayNext")) autoplayNext = p.optBoolean("autoplayNext", autoplayNext)
        if (p.has("prepareBeforePlay")) prepareBeforePlay = p.optBoolean("prepareBeforePlay", prepareBeforePlay)
        if (p.has("nextPopup") && p.optInt("nextPopup") in NEXT_POPUPS) nextPopup = p.optInt("nextPopup")
        if (p.has("subSize")) subSize = p.optInt("subSize", subSize).coerceIn(0, 4)
        if (p.has("subColor") && p.optString("subColor") in SUB_COLORS) subColor = p.optString("subColor")
        if (p.has("subBackground") && p.optString("subBackground") in SUB_BACKGROUNDS) subBackground = p.optString("subBackground")
        if (p.has("subOutline") && p.optString("subOutline") in SUB_OUTLINES) subOutline = p.optString("subOutline")
        if (p.has("audioLanguage")) audioLanguage = AudioLanguages.preference(p.optString("audioLanguage"))
        if (p.has("streamRules")) streamRules = StreamRules.from(p.optJSONObject("streamRules"))
        if (p.has("contentRules")) contentRules = ContentRules.from(p.optJSONObject("contentRules"))
        if (p.has("translationLanguage")) translationLanguage = p.str("translationLanguage")?.takeIf { it in AiKinds.languages }
        if (p.has("subtitleSources")) subtitleSources = sources(list(p.get("subtitleSources")))
        else if (p.has("subtitleLangs")) subtitleSources = legacySources(list(p.get("subtitleLangs"))) // an older player's settings
        if (p.has("showSourceFallback")) showSourceFallback = p.optBoolean("showSourceFallback")
        if (p.has("launchOnBoot")) launchOnBoot = p.optBoolean("launchOnBoot")
        if (p.has("screenSaver")) screenSaver = if (p.isNull("screenSaver")) null else p.optBoolean("screenSaver")
        if (p.optInt("saverDelay") in SAVER_DELAYS) saverDelay = p.optInt("saverDelay")
        if (p.optString("saverContent") in SAVER_CONTENT) saverContent = p.optString("saverContent")
        if (p.has("saverDim") && p.optInt("saverDim") in SAVER_DIMS) saverDim = p.optInt("saverDim")
        if (p.has("saverSleep") && p.optInt("saverSleep") in SAVER_SLEEPS) saverSleep = p.optInt("saverSleep")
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
        if (p.has("remoteKeys")) {
            val requested = p.optJSONObject("remoteKeys") ?: JSONObject()
            val next = LinkedHashMap<String, String>()
            for (button in RemoteKeys.BUTTONS) {
                if (!requested.has(button.id)) continue
                val value = requested.optString(button.id, RemoteKeys.DEFAULT).trim()
                when {
                    value.isEmpty() || value == RemoteKeys.DEFAULT -> {}
                    value == RemoteKeys.NONE -> next[button.id] = value
                    !MyApps.validPackage(value) -> throw ApiError(400, "Unknown app.")
                    remoteKeys[button.id] != value && !MyApps.isLaunchable(ctx, value) ->
                        throw ApiError(400, "This app is not installed on this device.")
                    else -> next[button.id] = value
                }
            }
            remoteKeys = next
        }
        save()
    }

    companion object {
        /**
         * Never sent by a Config Master and ignored when an older one still sends them. The Home Assistant address and
         * access token belong together on one device: a master with an old token must not replace a working one, and
         * clearing them on a follower must last.
         */
        private val DEVICE_SETTINGS = setOf("downloadDir", "translationLanguages",
            "homeAssistantUrl", "homeAssistantToken",
            "wifiLockEnabled", "wifiLockSsid", "wifiLockBssid", "wifiLockPassword")

        /** What a Config Master sends: every setting except the ones that belong to one device. */
        internal fun withoutDeviceSettings(settings: JSONObject): JSONObject =
            settings.apply { DEVICE_SETTINGS.forEach(::remove) }

        /** [own] with the Config Master's [shared] values, leaving this device's own settings alone. */
        internal fun mergeShared(own: JSONObject, shared: JSONObject): JSONObject = own.apply {
            shared.keys().forEach { key -> if (key !in DEVICE_SETTINGS && has(key)) put(key, shared.get(key)) }
        }

        private val WIFI_BSSID = Regex("^([0-9A-F]{2}:){5}[0-9A-F]{2}$")
        private val REGION = Regex("[A-Z]{2}")
        private val GLASS_COLOR = Regex("^#[0-9A-Fa-f]{6}$")
        private val LANGUAGE = Regex("[a-z]{2}-[A-Z]{2}")
        val UI_LANGUAGES = setOf("en", "el")
        val UI_ZOOMS = setOf(60, 70, 80, 90, 100, 115, 130)
        val NEXT_POPUPS = setOf(0, 10, 15, 20, 30)
        val SAVER_DELAYS = setOf(2, 5, 10, 15)
        val SAVER_CONTENT = setOf("smart", "library", "clock")
        val SAVER_DIMS = setOf(0, 5, 15, 30, 60)
        val SAVER_SLEEPS = setOf(0, 5, 15, 30, 60, 120)
        val SUB_COLORS = setOf("#FFFFFF", "#FFFF00", "#00FFFF", "#00FF00", "#FF00FF", "#FF0000", "#0000FF", "#000000")
        val SUB_BACKGROUNDS = setOf("none", "semi", "solid")
        val SUB_OUTLINES = setOf("none", "shadow", "outline")
        /** Text size factor per subSize step (Small … Largest), shared by all three players. */
        val SUB_SCALES = floatArrayOf(.85f, 1.15f, 1.4f, 1.7f, 2f)
    }
}

// First-run defaults follow the device's language and country; every one can be changed in Settings.
private fun deviceRegion(): String = Locale.getDefault().country.uppercase().takeIf { Regex("^[A-Z]{2}$").matches(it) } ?: "US"
private fun deviceCatalogLanguage(): String {
    val l = Locale.getDefault()
    return if (l.language.length == 2 && l.country.length == 2) "${l.language}-${l.country.uppercase()}" else "en-US"
}
private fun deviceUiLanguage(): String = if (Locale.getDefault().language == "el") "el" else "en"
private fun deviceSubtitleLanguage(): String {
    val iso3 = runCatching { Locale.getDefault().isO3Language }.getOrDefault("eng")
    // Android's ISO 639-2/T codes where the list uses the /B form.
    val code = mapOf("ces" to "cze", "nld" to "dut", "fra" to "fra", "ron" to "rum").getOrDefault(iso3, iso3)
    return code.takeIf { it in AiKinds.languages } ?: "eng"
}
