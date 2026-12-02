package gr.fletouris.stremioffline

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
 * and opens from StremiOffline's My Apps page. Only package names are stored (Config.myApps, in the user's order).
 */
object MyApps {
    const val MAX = 40
    private val PACKAGE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")
    private val icons = ConcurrentHashMap<String, ByteArray>()

    fun validPackage(pkg: String) = pkg.length <= 200 && PACKAGE.matches(pkg)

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

    /** Every app on this device that can be opened (phone/tablet launcher or Google TV launcher), except StremiOffline itself. */
    fun installed(c: Context): JSONArray {
        val pm = c.packageManager
        val chosen = Core.cfg.myApps.toSet()
        val pkgs = linkedSetOf<String>()
        for (category in listOf(Intent.CATEGORY_LAUNCHER, Intent.CATEGORY_LEANBACK_LAUNCHER)) {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(category)
            runCatching { pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0)) }.getOrDefault(emptyList())
                .forEach { pkgs += it.activityInfo.packageName }
        }
        pkgs.remove(c.packageName)
        val rows = pkgs.mapNotNull { pkg -> label(c, pkg)?.let { pkg to it } }.sortedBy { it.second.lowercase() }
        return JSONArray().apply {
            rows.forEach { (pkg, name) -> put(JSONObject().put("pkg", pkg).put("label", name).put("added", pkg in chosen)) }
        }
    }

    /** The user's apps in their order; an app that was uninstalled stays listed (installed=false) so it can be removed. */
    fun mine(c: Context): JSONArray = JSONArray().apply {
        Core.cfg.myApps.forEach { pkg ->
            val name = label(c, pkg)
            put(JSONObject().put("pkg", pkg).put("label", name ?: pkg).put("installed", name != null && launchIntent(c, pkg) != null))
        }
    }

    /** The app's icon as a PNG (cached in memory), or null when the app is not installed. */
    fun icon(c: Context, pkg: String): ByteArray? {
        if (!validPackage(pkg)) return null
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
        return runCatching { c.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false)
    }

    fun forget(pkg: String) { icons.remove(pkg) }
}
