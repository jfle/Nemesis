package gr.fletouris.nemesis

import android.Manifest
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import org.json.JSONArray
import org.json.JSONObject

/**
 * 6.14 — Remap Xiaomi Remote Buttons.
 *
 * The Xiaomi RC remote's Netflix, Prime Video, YouTube and Apps buttons arrive as global keys
 * (193 BUTTON_6, 194 BUTTON_7, 190 BUTTON_3, 284 ALL_APPS). [RemoteWatcher]'s accessibility key filter sees them
 * before mitv.service / launcherx handle them. Back and Home arrive as the standard navigation keys (4 BACK, 3 HOME).
 * When a button is mapped, the key is consumed and the chosen app is opened (or nothing is done); "default" leaves
 * the original action alone.
 */
object RemoteKeys {
    class Button(val id: String, val keyCode: Int, val labelKey: String)

    val BUTTONS = listOf(
        Button("netflix", KeyEvent.KEYCODE_BUTTON_6, "REMOTE_BUTTON_NETFLIX"), // 193; Xiaomi RC scan 416
        Button("prime", KeyEvent.KEYCODE_BUTTON_7, "REMOTE_BUTTON_PRIME"),     // 194; scan 207
        Button("youtube", KeyEvent.KEYCODE_BUTTON_3, "REMOTE_BUTTON_YOUTUBE"), // 190; scan 425
        Button("apps", KeyEvent.KEYCODE_ALL_APPS, "REMOTE_BUTTON_APPS"),       // 284; scan 216
        Button("back", KeyEvent.KEYCODE_BACK, "REMOTE_BUTTON_BACK"),           // 4; standard navigation key
        Button("home", KeyEvent.KEYCODE_HOME, "REMOTE_BUTTON_HOME"),           // 3; standard navigation key
    )

    const val DEFAULT = "default"
    const val NONE = "none"
    private const val TAG = "NemesisKeys"
    private const val DEBOUNCE_MS = 500L
    private const val LAUNCH_DELAY_MS = 120L
    private const val ACTION_ACCESS_RESTRICTED_SETTINGS = "android:access_restricted_settings"
    private const val HOME_LAUNCHER_KEY = "__home_launcher"

    private val byKey = BUTTONS.associateBy { it.keyCode }
    private val lastLaunch = HashMap<String, Long>()
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var notifiedOff = false
    @Volatile private var lastState = ""
    @Volatile private var watchdogStarted = false
    @Volatile private var restoreRunning = false
    private val restoreLock = Any()

    /** Keeps only known buttons and valid targets ("none" or a package name); "default" and junk are dropped. */
    fun clean(raw: JSONObject?): Map<String, String> {
        if (raw == null) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (button in BUTTONS) {
            val value = raw.optString(button.id, DEFAULT).trim()
            when {
                value.isEmpty() || value == DEFAULT -> {}
                value == NONE -> out[button.id] = NONE
                MyApps.validPackage(value) -> out[button.id] = value
            }
        }
        return out
    }

    /** All four buttons with their effective value: "default", "none" or a package name. */
    fun toJson(map: Map<String, String>): JSONObject = JSONObject().apply {
        for (button in BUTTONS) {
            val value = map[button.id]
            put(button.id, if (value != null && (value == NONE || MyApps.validPackage(value))) value else DEFAULT)
        }
    }

    /**
     * Called from [RemoteWatcher.onKeyEvent] for every key in the accessibility input filter.
     * Returns true when the button is mapped and the event must be consumed (DOWN, repeats and UP).
     *
     * The target opens on key release, after both DOWN and UP have been consumed by the filter. Opening it on DOWN
     * could start AtlasMedia Player's WebView on this process's main thread while the UP event was still waiting for
     * our filter decision; that delay let the stock global key handler run as well (Play Store opened too).
     */
    fun handleKeyEvent(e: KeyEvent): Boolean {
        if (!Core.cfg.remoteKeysEnabled) return false
        // When AtlasMedia is selected as the Home app, make the Home button open our home page even on Google TV
        // builds where the stock launcher still outranks third-party HOME entries in intent resolution.
        if (e.keyCode == KeyEvent.KEYCODE_HOME && HomeScreen.isSelected(Core.app)) {
            if (e.action == KeyEvent.ACTION_UP) {
                val now = SystemClock.uptimeMillis()
                val due = synchronized(lastLaunch) {
                    val last = lastLaunch[HOME_LAUNCHER_KEY] ?: 0L
                    if (now - last <= DEBOUNCE_MS) false else {
                        lastLaunch[HOME_LAUNCHER_KEY] = now
                        true
                    }
                }
                if (due) handler.postDelayed({ HomeScreen.launch(Core.app) }, LAUNCH_DELAY_MS)
            }
            return true
        }
        val button = byKey[e.keyCode] ?: return false
        val target = Core.cfg.remoteKeys[button.id] ?: return false
        if (e.action == KeyEvent.ACTION_UP) {
            val now = SystemClock.uptimeMillis()
            val due = synchronized(lastLaunch) {
                val last = lastLaunch[button.id] ?: 0L
                if (now - last <= DEBOUNCE_MS) false else {
                    lastLaunch[button.id] = now
                    true
                }
            }
            if (due) {
                // Give the input filter time to hand back "consumed" before any UI work starts on our main thread.
                handler.postDelayed({ perform(button, target) }, LAUNCH_DELAY_MS)
            }
        }
        return true
    }

    private fun perform(button: Button, target: String) {
        if (!Core.cfg.remoteKeysEnabled) return
        if (target == NONE) {
            Log.i(TAG, "button ${button.id} -> do nothing")
        } else {
            val opened = MyApps.launch(Core.app, target)
            if (opened) Log.i(TAG, "button ${button.id} -> $target")
            else Log.w(TAG, "button ${button.id} target unavailable: $target")
        }
    }

    private fun expectedComponent(ctx: Context) = ComponentName(ctx, RemoteWatcher::class.java)

    /** Re-enables our own service component when it was explicitly disabled; Android still needs the service on in Accessibility. */
    fun repairComponent(ctx: Context) {
        runCatching {
            val cn = expectedComponent(ctx)
            val state = ctx.packageManager.getComponentEnabledSetting(cn)
            if (state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
                state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER ||
                state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED) {
                ctx.packageManager.setComponentEnabledSetting(cn, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
                Log.i(TAG, "startup: re-enabled RemoteWatcher component")
            }
        }.onFailure { Log.w(TAG, "startup: could not repair RemoteWatcher component: $it") }
    }

    private fun isListed(ctx: Context): Boolean {
        val want = expectedComponent(ctx)
        val raw = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return raw.split(':').any { it.isNotBlank() && ComponentName.unflattenFromString(it.trim()) == want }
    }

    private fun componentEnabled(ctx: Context): Boolean {
        val state = ctx.packageManager.getComponentEnabledSetting(expectedComponent(ctx))
        return state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED &&
            state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER &&
            state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED
    }

    /** Android 13+ may block enabling accessibility for sideloaded apps unless this app op is allowed. */
    private fun restrictedAllowed(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33) return true
        return runCatching {
            val ops = ctx.getSystemService(AppOpsManager::class.java)
            ops.unsafeCheckOpNoThrow(ACTION_ACCESS_RESTRICTED_SETTINGS, Process.myUid(), ctx.packageName) == AppOpsManager.MODE_ALLOWED
        }.getOrDefault(true)
    }

    /** Android TV 14 / some Xiaomi builds clear accessibility on boot; putting RemoteWatcher back needs this permission. */
    fun canRestoreAccessibility(ctx: Context): Boolean =
        runCatching { ctx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)

    private fun accessibilityMasterOn(ctx: Context): Boolean =
        runCatching { Settings.Secure.getInt(ctx.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) != 0 }.getOrDefault(false)

    /**
     * Puts RemoteWatcher back on the accessibility enabled-services list when Android cleared it on boot (or when
     * the app was replaced), preserving any other enabled services. Needs WRITE_SECURE_SETTINGS granted once over adb.
     * Runs on a background thread with a short retry loop, and never runs when the user switched the Remote button
     * service off in the app.
     */
    fun restoreAfterBoot(ctx: Context, reason: String) {
        if (!Core.cfg.remoteKeysEnabled) return
        val app = ctx.applicationContext
        if (!canRestoreAccessibility(app)) {
            Log.i(TAG, "restore($reason): WRITE_SECURE_SETTINGS not granted; leaving accessibility unchanged")
            return
        }
        // Android 13+ refuses RemoteWatcher while "Allow restricted settings" is denied (it resets after a sideload
        // update). Writing the settings then only logs "Skipping enabling service disallowed by device admin policy".
        if (!restrictedAllowed(app)) {
            Log.i(TAG, "restore($reason): ACCESS_RESTRICTED_SETTINGS denied; allow restricted settings for this app first")
            return
        }
        if (runCatching { isListed(app) && accessibilityMasterOn(app) && RemoteWatcher.instance != null }.getOrDefault(false)) return
        synchronized(this) {
            if (restoreRunning) return
            restoreRunning = true
        }
        Thread {
            try {
                restoreLoop(app, reason)
            } catch (t: Throwable) {
                Log.w(TAG, "restore($reason) failed: $t")
            } finally {
                restoreRunning = false
            }
        }.apply { name = "remote-accessibility-restore"; isDaemon = true }.start()
    }

    private fun restoreLoop(ctx: Context, reason: String) {
        val component = expectedComponent(ctx)
        var attempt = 0
        // If Android already has RemoteWatcher enabled in settings, give it a few seconds to bind before forcing a
        // re-bind by toggling the enabled-services list (the app process often starts just before the service binds).
        if (isListed(ctx) && accessibilityMasterOn(ctx) && RemoteWatcher.instance == null) {
            val deadline = SystemClock.elapsedRealtime() + 6_000L
            while (SystemClock.elapsedRealtime() < deadline) {
                if (!Core.cfg.remoteKeysEnabled) return
                if (RemoteWatcher.instance != null) break
                Thread.sleep(250L)
            }
            if (RemoteWatcher.instance != null) {
                Thread.sleep(2_000L)
                if (Core.cfg.remoteKeysEnabled && isListed(ctx) && accessibilityMasterOn(ctx) && RemoteWatcher.instance != null) {
                    Log.i(TAG, "restore($reason): RemoteWatcher accessibility is on and bound")
                    return
                }
            }
        }
        // Up to ~25 s: the boot can keep AccessibilityManagerService busy for a while.
        while (attempt < 6) {
            if (!Core.cfg.remoteKeysEnabled) {
                Log.i(TAG, "restore($reason): cancelled (Remote button service is off)")
                return
            }
            val listed = isListed(ctx)
            val masterOn = accessibilityMasterOn(ctx)
            val bound = RemoteWatcher.instance != null
            if (listed && masterOn && bound) {
                Thread.sleep(2_000L)
                if (Core.cfg.remoteKeysEnabled && isListed(ctx) && accessibilityMasterOn(ctx) && RemoteWatcher.instance != null) {
                    Log.i(TAG, "restore($reason): RemoteWatcher accessibility is on and bound")
                    return
                }
            }
            attempt++
            Log.i(TAG, "restore($reason): attempt $attempt (listed=$listed masterOn=$masterOn bound=$bound) writing accessibility settings")
            writeAccessibilitySettings(ctx, component)
            val waitUntil = SystemClock.elapsedRealtime() + 2_500L
            while (SystemClock.elapsedRealtime() < waitUntil) {
                if (!Core.cfg.remoteKeysEnabled) return
                if (isListed(ctx) && accessibilityMasterOn(ctx) && RemoteWatcher.instance != null) break
                Thread.sleep(200L)
            }
            Thread.sleep(750L)
        }
        if (Core.cfg.remoteKeysEnabled) Log.w(TAG, "restore($reason): accessibility service is still not bound after $attempt attempt(s)")
    }

    private fun writeAccessibilitySettings(ctx: Context, component: ComponentName) {
        synchronized(restoreLock) {
            if (!Core.cfg.remoteKeysEnabled) return
            val cr = ctx.contentResolver
            val want = component.flattenToString()
            val raw = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            val others = raw.split(':').map { it.trim() }.filter { it.isNotEmpty() && ComponentName.unflattenFromString(it) != component }
            val listed = isListed(ctx)
            val masterOn = accessibilityMasterOn(ctx)
            try {
                if (listed) {
                    // Toggle our entry out and back in: a service whose binding was refused or crashed binds again only
                    // after the enabled-services list changes.
                    Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, others.joinToString(":"))
                    if (masterOn) Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 0)
                    Thread.sleep(250L)
                }
                if (!Core.cfg.remoteKeysEnabled) return
                Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, (others + want).joinToString(":"))
                Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            } catch (t: Throwable) {
                Log.w(TAG, "writing accessibility settings failed: $t")
            }
        }
    }

    /**
     * Live check of everything the remapping needs: the accessibility master switch, RemoteWatcher's entry in the
     * enabled services list, the component itself, its bound instance ([RemoteWatcher.instance]), the restricted
     * settings app op, and whether each mapped app is still installed.
     * service = "on" (bound and working), "starting" (enabled, waiting for Android to bind) or "off".
     */
    fun audit(ctx: Context): JSONObject {
        val masterOn = runCatching { Settings.Secure.getInt(ctx.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) != 0 }.getOrDefault(false)
        val listed = runCatching { isListed(ctx) }.getOrDefault(false)
        val enabled = runCatching { componentEnabled(ctx) }.getOrDefault(true)
        val bound = RemoteWatcher.instance != null
        val service = when {
            masterOn && listed && enabled && bound -> "on"
            masterOn && listed && enabled -> "starting"
            else -> "off"
        }
        val mappings = Core.cfg.remoteKeys
        val missing = JSONArray()
        for ((id, value) in mappings) {
            if (value == NONE) continue
            if (!runCatching { MyApps.isLaunchable(ctx, value) }.getOrDefault(false)) missing.put(id)
        }
        return JSONObject()
            .put("enabled", Core.cfg.remoteKeysEnabled)
            .put("service", service)
            .put("masterOn", masterOn)
            .put("listed", listed)
            .put("componentEnabled", enabled)
            .put("bound", bound)
            .put("restrictedAllowed", restrictedAllowed(ctx))
            .put("active", mappings.isNotEmpty())
            .put("missing", missing)
    }

    /** Everything the "Remap Xiaomi Remote Buttons" page needs in one call. */
    fun statusJson(ctx: Context, unlocked: Boolean): JSONObject {
        val out = audit(ctx)
        val buttons = JSONArray()
        for (button in BUTTONS) {
            buttons.put(JSONObject()
                .put("id", button.id)
                .put("keyCode", button.keyCode)
                .put("value", Core.cfg.remoteKeys[button.id] ?: DEFAULT))
        }
        return out.put("canRestore", canRestoreAccessibility(ctx))
            .put("repair", AdbSelfRepair.status(ctx))
            .put("buttons", buttons).put("apps", MyApps.installed(ctx, unlocked, includeSelf = true))
    }

    /** Start-up checks: re-arm our component if needed, then audit early and again once Android has had time to bind. */
    fun startupCheck(ctx: Context) {
        val app = ctx.applicationContext
        if (!Core.cfg.remoteKeysEnabled) {
            Log.i(TAG, "startup: remote buttons disabled by user; skipping service checks")
            return
        }
        repairComponent(app)
        restoreAfterBoot(app, "startup")
        handler.postDelayed({ evaluate(app, final = false) }, 1_500L)
        handler.postDelayed({ evaluate(app, final = false) }, 5_000L)
        handler.postDelayed({ evaluate(app, final = true) }, 10_000L)
        // Keep watching while the process lives: if the service drops while mapped buttons are active, warn once.
        if (!watchdogStarted) {
            watchdogStarted = true
            val watchdog = object : Runnable {
                override fun run() {
                    evaluate(app, final = true)
                    handler.postDelayed(this, 60_000L)
                }
            }
            handler.postDelayed(watchdog, 60_000L)
        }
    }

    /** Re-check whenever the main screen comes back (for example after changing Accessibility settings). */
    fun onForeground(ctx: Context) {
        val app = ctx.applicationContext
        if (!Core.cfg.remoteKeysEnabled) return
        repairComponent(app)
        handler.postDelayed({ evaluate(app, final = false) }, 700L)
    }

    private fun evaluate(ctx: Context, final: Boolean) {
        runCatching {
            if (!Core.cfg.remoteKeysEnabled) {
                notifiedOff = false
                val changed = synchronized(this) {
                    if (lastState == "disabled") false else {
                        lastState = "disabled"
                        true
                    }
                }
                if (changed) Log.i(TAG, "check: remote buttons disabled by user")
                return
            }
            val a = audit(ctx)
            val service = a.optString("service")
            val active = a.optBoolean("active")
            val missing = a.optJSONArray("missing")?.length() ?: 0
            val key = "$service|$active|$missing"
            val changed = synchronized(this) {
                if (key == lastState) false else {
                    lastState = key
                    true
                }
            }
            if (!active) {
                if (service == "on") notifiedOff = false
                if (changed) Log.i(TAG, "check: service=$service (no mapped buttons)")
                return
            }
            if (service == "on") {
                notifiedOff = false
                if (changed) Log.i(TAG, "check: service=on mapped buttons ready" + if (missing > 0) " ($missing target(s) missing)" else "")
                return
            }
            if (changed) {
                Log.w(TAG, "check: accessibility service is $service; masterOn=${a.optBoolean("masterOn")} listed=${a.optBoolean("listed")} " +
                    "componentEnabled=${a.optBoolean("componentEnabled")} bound=${a.optBoolean("bound")} restrictedAllowed=${a.optBoolean("restrictedAllowed")}")
            }
            if (final && !notifiedOff) {
                notifiedOff = true
                val el = Core.cfg.uiLanguage == "el"
                Core.dl.notice(if (el) "Τα κουμπιά του τηλεχειριστηρίου δεν είναι διαθέσιμα: ανοίξτε το AtlasMedia Player στις Ρυθμίσεις → Προσβασιμότητα."
                    else "Remote buttons are unavailable: open AtlasMedia Player in Settings → Accessibility.")
            }
        }.onFailure { Log.w(TAG, "check failed: $it") }
    }
}
