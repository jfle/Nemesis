package gr.fletouris.nemesis

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import org.json.JSONObject

/** 6.17: lets AtlasMedia Player act as the Android TV home screen and reports which app currently is Home. */
object HomeScreen {
    private fun homeIntent() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)

    fun currentPackage(ctx: Context): String? = runCatching {
        ctx.packageManager.resolveActivity(homeIntent(), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    }.getOrNull()

    /**
     * True when the user chose AtlasMedia Player as the home app: either it holds the HOME role (changed through the
     * system "Default home app" page even on Google TV builds where launcherx still wins HOME resolution) or it is
     * the resolved HOME activity. [RemoteWatcher] redirects the physical Home button while this is true.
     */
    fun isSelected(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = ctx.getSystemService(RoleManager::class.java)
            if (rm != null && runCatching { rm.isRoleHeld(RoleManager.ROLE_HOME) }.getOrDefault(false)) return true
        }
        return runCatching { currentPackage(ctx) == ctx.packageName }.getOrDefault(false)
    }

    fun isDefault(ctx: Context): Boolean = isSelected(ctx)

    fun currentLabel(ctx: Context): String? {
        if (isSelected(ctx)) return runCatching { ctx.applicationInfo.loadLabel(ctx.packageManager).toString() }.getOrDefault(ctx.packageName)
        val pkg = currentPackage(ctx) ?: return null
        return runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
    }

    fun canRequest(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val rm = ctx.getSystemService(RoleManager::class.java) ?: return false
        return runCatching { rm.isRoleAvailable(RoleManager.ROLE_HOME) }.getOrDefault(true)
    }

    /**
     * Opens Android's "Default home app" chooser. RoleManager.createRequestRoleIntent needs startActivityForResult from
     * an Activity without NEW_TASK; starting it from the local API/application context silently finishes with
     * "Package name cannot be null or empty", which made the Home screen row do nothing. The system Home settings page
     * works from any context and lists AtlasMedia Player alongside Google TV.
     */
    fun request(ctx: Context): Boolean {
        val app = ctx.applicationContext
        val opened = runCatching {
            app.startActivity(Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
        if (opened) return true
        return runCatching {
            app.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
    }

    /**
     * Brings AtlasMedia Player's own home screen to the front. The intent is explicitly addressed to our MainActivity
     * with CATEGORY_HOME, so its onNewIntent treats it as Home even though Google TV's launcher would win normal HOME
     * resolution.
     */
    fun launch(ctx: Context): Boolean {
        val app = ctx.applicationContext
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .setComponent(ComponentName(app, MainActivity::class.java))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return runCatching { app.startActivity(intent); true }.getOrDefault(false)
    }

    fun status(ctx: Context): JSONObject {
        val selected = isSelected(ctx)
        return JSONObject()
            .put("home", selected)
            .put("package", if (selected) ctx.packageName else (currentPackage(ctx) ?: JSONObject.NULL))
            .put("label", currentLabel(ctx) ?: JSONObject.NULL)
            .put("canRequest", canRequest(ctx))
    }
}
