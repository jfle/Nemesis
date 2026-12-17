package gr.fletouris.nemesis

import android.content.Context
import android.content.Intent
import android.net.MacAddress
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.provider.Settings
import java.security.MessageDigest
import java.util.concurrent.Executors
import org.json.JSONObject

/**
 * 6.19: optional Wi-Fi access point lock. A WifiNetworkSuggestion pinned to one BSSID makes Android
 * associate only with that access point for the chosen SSID. Android still prefers a user-saved
 * network with the same SSID, so the saved network has to be forgotten on the TV for this to win.
 */
object WifiPinner {
    private const val PREFS = "wifi_pinner"
    private const val KEY_SIG = "sig"
    private const val KEY_APPROVAL = "approval"
    private val BSSID = Regex("^([0-9A-F]{2}:){5}[0-9A-F]{2}$")
    private val executor = Executors.newSingleThreadExecutor()

    @Volatile private var lastError = ""
    @Volatile private var registered = false
    @Volatile private var approval = WifiManager.STATUS_SUGGESTION_APPROVAL_UNKNOWN

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun manager(ctx: Context): WifiManager? =
        runCatching { ctx.applicationContext.getSystemService(WifiManager::class.java) }.getOrNull()

    private fun signature(cfg: Config): String {
        val raw = "${cfg.wifiLockSsid}\n${cfg.wifiLockBssid}\n${cfg.wifiLockPassphrase()}"
        return MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(24)
    }

    private fun desired(cfg: Config): WifiNetworkSuggestion? {
        if (!cfg.wifiLockConfigured) return null
        return runCatching {
            WifiNetworkSuggestion.Builder()
                .setSsid(cfg.wifiLockSsid)
                .setBssid(MacAddress.fromString(cfg.wifiLockBssid))
                .setWpa2Passphrase(cfg.wifiLockPassphrase())
                .setIsInitialAutojoinEnabled(true)
                .setCredentialSharedWithUser(true)
                .build()
        }.onFailure { lastError = it.message ?: "Invalid Wi-Fi lock settings." }.getOrNull()
    }

    private fun register(ctx: Context) {
        if (registered || Build.VERSION.SDK_INT < 30) return
        val wm = manager(ctx) ?: return
        runCatching {
            wm.addSuggestionUserApprovalStatusListener(executor) { status ->
                approval = status
                runCatching { prefs(ctx).edit().putInt(KEY_APPROVAL, status).apply() }
            }
            registered = true
        }
    }

    private fun errorText(code: Int): String = when (code) {
        WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_APP_DISALLOWED -> "Wi-Fi suggestions are blocked for AtlasMedia Player in Android settings."
        WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_ADD_INVALID -> "Android rejected the Wi-Fi lock settings."
        WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_ADD_NOT_ALLOWED -> "Android does not allow this Wi-Fi suggestion."
        WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_RESTRICTED_BY_ADMIN -> "Wi-Fi changes are restricted by a device administrator."
        else -> "Could not update the Wi-Fi suggestion (code $code)."
    }

    /** Adds, updates or removes our network suggestion to match the saved settings. Safe to call often. */
    @Synchronized fun sync(ctx: Context) {
        val app = ctx.applicationContext
        val cfg = Core.cfg
        val wm = manager(app) ?: run { lastError = "Wi-Fi is not available on this device."; return }
        register(app)
        lastError = ""
        try {
            val current = runCatching { wm.networkSuggestions }.getOrDefault(emptyList())
            val want = if (cfg.wifiLockEnabled) desired(cfg) else null
            if (want == null) {
                if (current.isNotEmpty()) {
                    val code = wm.removeNetworkSuggestions(current)
                    if (code != WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS && code != WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_REMOVE_INVALID) lastError = errorText(code)
                }
                prefs(app).edit().remove(KEY_SIG).apply()
                return
            }
            val sig = signature(cfg)
            val same = current.size == 1 && current[0].ssid == want.ssid && current[0].bssid == want.bssid &&
                prefs(app).getString(KEY_SIG, null) == sig
            if (same) return
            if (current.isNotEmpty()) runCatching { wm.removeNetworkSuggestions(current) }
            val code = wm.addNetworkSuggestions(listOf(want))
            when (code) {
                WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS,
                WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_ADD_DUPLICATE -> prefs(app).edit().putString(KEY_SIG, sig).apply()
                else -> lastError = errorText(code)
            }
        } catch (e: SecurityException) {
            lastError = "Wi-Fi access is not granted to AtlasMedia Player."
        } catch (e: Exception) {
            lastError = e.message ?: "Could not update the network suggestion."
        }
    }

    /** Periodic watchdog: re-add the suggestion if Android dropped it. */
    fun audit(ctx: Context) {
        val cfg = Core.cfg
        if (!cfg.wifiLockEnabled || !cfg.wifiLockConfigured) return
        sync(ctx)
    }

    fun openSettings(ctx: Context) {
        val app = ctx.applicationContext
        val opened = runCatching {
            app.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
        if (!opened) runCatching { app.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    fun status(ctx: Context): JSONObject {
        val app = ctx.applicationContext
        val cfg = Core.cfg
        val wm = manager(app)
        register(app)
        val p = prefs(app)
        if (approval == WifiManager.STATUS_SUGGESTION_APPROVAL_UNKNOWN) {
            approval = p.getInt(KEY_APPROVAL, WifiManager.STATUS_SUGGESTION_APPROVAL_UNKNOWN)
        }
        val current = runCatching { wm?.networkSuggestions }.getOrNull().orEmpty()
        val present = cfg.wifiLockConfigured && current.any {
            it.ssid == cfg.wifiLockSsid && it.bssid?.toString()?.equals(cfg.wifiLockBssid, ignoreCase = true) == true
        }
        val ci = runCatching { wm?.connectionInfo }.getOrNull()
        val connectedSsid = ci?.ssid?.trim('"')?.takeIf { it.isNotEmpty() && it != WifiManager.UNKNOWN_SSID }
        val connectedBssid = ci?.bssid?.uppercase()?.takeIf { BSSID.matches(it) && it != "00:00:00:00:00:00" && it != "02:00:00:00:00:00" }
        val locked = cfg.wifiLockConfigured && connectedSsid == cfg.wifiLockSsid &&
            connectedBssid?.equals(cfg.wifiLockBssid, ignoreCase = true) == true
        val approved = approval == WifiManager.STATUS_SUGGESTION_APPROVAL_APPROVED_BY_USER ||
            approval == WifiManager.STATUS_SUGGESTION_APPROVAL_APPROVED_BY_CARRIER_PRIVILEGE
        val state = when {
            !cfg.wifiLockEnabled -> "off"
            !cfg.wifiLockConfigured -> "incomplete"
            lastError.isNotEmpty() -> "error"
            locked -> "locked"
            connectedSsid == cfg.wifiLockSsid -> "other_ap"
            approval == WifiManager.STATUS_SUGGESTION_APPROVAL_REJECTED_BY_USER -> "rejected"
            !present -> "missing"
            !approved -> "pending_approval"
            // The connected SSID/BSSID are hidden from apps without a location grant, so an approved,
            // present suggestion is reported as active instead of pretending the TV is disconnected.
            connectedSsid == null -> "active"
            else -> "waiting"
        }
        return JSONObject()
            .put("supported", wm != null)
            .put("enabled", cfg.wifiLockEnabled)
            .put("configured", cfg.wifiLockConfigured)
            .put("ssid", cfg.wifiLockSsid)
            .put("bssid", cfg.wifiLockBssid)
            .put("hasPassword", cfg.hasWifiLockPassword)
            .put("suggestionPresent", present)
            .put("approved", approved)
            .put("approval", when (approval) {
                WifiManager.STATUS_SUGGESTION_APPROVAL_APPROVED_BY_USER,
                WifiManager.STATUS_SUGGESTION_APPROVAL_APPROVED_BY_CARRIER_PRIVILEGE -> "approved"
                WifiManager.STATUS_SUGGESTION_APPROVAL_PENDING -> "pending"
                WifiManager.STATUS_SUGGESTION_APPROVAL_REJECTED_BY_USER -> "rejected"
                else -> "unknown"
            })
            .put("connectedSsid", connectedSsid ?: JSONObject.NULL)
            .put("connectedBssid", connectedBssid ?: JSONObject.NULL)
            .put("rssi", ci?.rssi ?: JSONObject.NULL)
            .put("locked", locked)
            .put("state", state)
            .put("error", if (lastError.isEmpty()) JSONObject.NULL else lastError)
    }
}
