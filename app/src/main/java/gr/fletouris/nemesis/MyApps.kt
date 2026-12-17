package gr.fletouris.nemesis

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * 4.1 — My Apps: other Android apps (for example Greek TV Lite) that the user adds in Settings › My Apps
 * and opens from AtlasMedia Player's My Apps page. Only package names are stored (Config.myApps, in the user's order).
 */
object MyApps {
    const val MAX = 40
    private val PACKAGE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")
    private val icons = ConcurrentHashMap<String, ByteArray>()

    fun validPackage(pkg: String) = pkg.length <= 200 && PACKAGE.matches(pkg)

    /** True when the package is installed and has a launcher activity that can be opened. */
    fun isLaunchable(c: Context, pkg: String): Boolean = validPackage(pkg) && launchIntent(c, pkg) != null

    private fun launchIntent(c: Context, pkg: String): Intent? {
        val pm = c.packageManager
        val tv = pm.hasSystemFeature("android.software.leanback")
        return if (tv) pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
        else pm.getLaunchIntentForPackage(pkg) ?: pm.getLeanbackLaunchIntentForPackage(pkg)
    }

    private fun label(c: Context, pkg: String): String? = runCatching {
        val pm = c.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))).toString()
    }.getOrNull()

    // ---- Hidden apps: shown only after the 4-digit PIN. The unlock lasts 15 minutes or until the screen locks it again.
    private const val UNLOCK_MS = 15 * 60_000L
    private val sessions = ConcurrentHashMap<String, Long>()
    private var failures = 0
    private var blockedUntil = 0L

    fun unlocked(token: String?): Boolean {
        if (token.isNullOrEmpty()) return false
        val until = sessions[token] ?: return false
        if (until < System.currentTimeMillis()) { sessions.remove(token); return false }
        return true
    }

    /** Checks the PIN; after 5 wrong tries further tries wait 60 seconds. Returns an unlock token. */
    @Synchronized fun unlock(pin: String): String {
        val now = System.currentTimeMillis()
        if (now < blockedUntil) throw ApiError(429, "Too many wrong tries. Try again in ${(blockedUntil - now + 999) / 1000} s.")
        if (!Core.cfg.hasAppsPin) throw ApiError(400, "No PIN is set.")
        if (!Core.cfg.checkAppsPin(pin)) {
            if (++failures >= 5) { failures = 0; blockedUntil = now + 60_000L }
            throw ApiError(403, "Wrong PIN.")
        }
        failures = 0
        return newSession()
    }

    fun newSession(): String {
        val token = java.util.UUID.randomUUID().toString().replace("-", "")
        val now = System.currentTimeMillis()
        sessions.entries.removeIf { it.value < now }
        sessions[token] = now + UNLOCK_MS
        return token
    }

    fun lock(token: String?) { if (token != null) sessions.remove(token) }
    fun lockAll() = sessions.clear()

    /** Every app on this device that can be opened (phone/tablet launcher or Google TV launcher), except AtlasMedia Player itself.
     *  Hidden apps are left out entirely unless unlocked, so this list never gives them away. */
    fun installed(c: Context, unlocked: Boolean, includeSelf: Boolean = false): JSONArray {
        val pm = c.packageManager
        val chosen = Core.cfg.myApps.toSet()
        val hidden = Core.cfg.myAppsHidden
        val pkgs = linkedSetOf<String>()
        for (category in listOf(Intent.CATEGORY_LAUNCHER, Intent.CATEGORY_LEANBACK_LAUNCHER)) {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(category)
            runCatching { pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0)) }.getOrDefault(emptyList())
                .forEach { pkgs += it.activityInfo.packageName }
        }
        if (includeSelf) pkgs += c.packageName else pkgs.remove(c.packageName)
        if (!unlocked) pkgs.removeAll(hidden)
        val rows = pkgs.mapNotNull { pkg -> label(c, pkg)?.let { pkg to it } }.sortedBy { it.second.lowercase() }
        return JSONArray().apply {
            rows.forEach { (pkg, name) -> put(JSONObject().put("pkg", pkg).put("label", name).put("added", pkg in chosen).put("hidden", pkg in hidden)) }
        }
    }

    /** The user's apps in their order (hidden ones only when unlocked); an uninstalled app stays listed (installed=false) so it can be removed. */
    fun mine(c: Context, unlocked: Boolean): JSONArray = JSONArray().apply {
        val hidden = Core.cfg.myAppsHidden
        Core.cfg.myApps.forEach { pkg ->
            if (pkg in hidden && !unlocked) return@forEach
            val name = label(c, pkg)
            put(JSONObject().put("pkg", pkg).put("label", name ?: pkg).put("installed", name != null && launchIntent(c, pkg) != null).put("hidden", pkg in hidden))
        }
    }

    /** The app's icon as a PNG (cached in memory), or null when the app is not installed or is hidden and locked. */
    fun icon(c: Context, pkg: String, unlocked: Boolean): ByteArray? {
        if (!validPackage(pkg) || (pkg in Core.cfg.myAppsHidden && !unlocked)) return null
        icons[pkg]?.let { return it }
        val drawable = runCatching { c.packageManager.getApplicationIcon(pkg) }.getOrNull() ?: return null
        val png = toPng(drawable, 192) ?: return null
        icons[pkg] = png
        return png
    }

    private fun toPng(d: Drawable, size: Int): ByteArray? = runCatching {
        val bmp = if (d is BitmapDrawable && d.bitmap != null) Bitmap.createScaledBitmap(d.bitmap, size, size, true)
        else Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { b ->
            val canvas = Canvas(b); d.setBounds(0, 0, size, size); d.draw(canvas)
        }
        ByteArrayOutputStream().use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out); out.toByteArray() }
    }.getOrNull()

    /** Opens the app; false when it is no longer installed or cannot be opened. */
    fun launch(c: Context, pkg: String): Boolean {
        if (!validPackage(pkg)) return false
        val intent = launchIntent(c, pkg) ?: return false
        val opened = runCatching { c.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false)
        if (opened) rememberRecent(c, pkg)
        return opened
    }

    /** 6.17: opens any installed launchable app (for the All Apps grid); hidden apps stay locked behind the PIN. */
    fun launchAny(c: Context, pkg: String, unlocked: Boolean): Boolean {
        if (!validPackage(pkg) || pkg == c.packageName) return false
        if (pkg in Core.cfg.myAppsHidden && !unlocked) return false
        return launch(c, pkg)
    }

    // ---- 6.17: Recently opened apps (from AtlasMedia's My Apps / All Apps grids), kept on this device.
    private const val RECENT_LIMIT = 12

    private fun recentPrefs(c: Context) = c.applicationContext.getSharedPreferences("myapps-recent", Context.MODE_PRIVATE)

    private fun rememberRecent(c: Context, pkg: String) {
        if (!validPackage(pkg) || pkg == c.packageName) return
        val prefs = recentPrefs(c)
        val kept = prefs.getString("order", "").orEmpty().split(',').filter { it.isNotBlank() && it != pkg }
        prefs.edit().putString("order", (listOf(pkg) + kept).take(RECENT_LIMIT).joinToString(",")).apply()
    }

    /** Recently opened apps, newest first; uninstalled or hidden-and-locked apps are left out. */
    fun recent(c: Context, unlocked: Boolean): JSONArray {
        val hidden = Core.cfg.myAppsHidden
        val rows = recentPrefs(c).getString("order", "").orEmpty().split(',').filter { it.isNotBlank() }
            .filter { it != c.packageName && (unlocked || it !in hidden) }
            .mapNotNull { pkg -> if (launchIntent(c, pkg) == null) null else label(c, pkg)?.let { pkg to it } }
        return JSONArray().apply {
            rows.forEach { (pkg, name) -> put(JSONObject().put("pkg", pkg).put("label", name).put("hidden", pkg in hidden)) }
        }
    }

    fun forget(pkg: String) { icons.remove(pkg) }
}
