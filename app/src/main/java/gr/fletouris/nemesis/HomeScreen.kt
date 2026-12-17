package gr.fletouris.nemesis

import android.app.role.RoleManager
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

    fun isDefault(ctx: Context): Boolean = currentPackage(ctx) == ctx.packageName

    fun currentLabel(ctx: Context): String? {
        val pkg = currentPackage(ctx) ?: return null
        if (pkg == ctx.packageName) return runCatching { ctx.applicationInfo.loadLabel(ctx.packageManager).toString() }.getOrDefault(pkg)
        return runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
    }

    fun canRequest(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val rm = ctx.getSystemService(RoleManager::class.java) ?: return false
        return runCatching { rm.isRoleAvailable(RoleManager.ROLE_HOME) }.getOrDefault(false)
    }

    /** Opens Android's Home-app chooser/role request; false when no settings screen could be opened. */
    fun request(ctx: Context): Boolean {
        val app = ctx.applicationContext
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = app.getSystemService(RoleManager::class.java)
            if (rm != null && runCatching { rm.isRoleAvailable(RoleManager.ROLE_HOME) }.getOrDefault(false) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                val opened = runCatching {
                    app.startActivity(rm.createRequestRoleIntent(RoleManager.ROLE_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                }.getOrDefault(false)
                if (opened) return true
            }
        }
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

    fun status(ctx: Context): JSONObject = JSONObject()
        .put("home", isDefault(ctx))
        .put("package", currentPackage(ctx) ?: JSONObject.NULL)
        .put("label", currentLabel(ctx) ?: JSONObject.NULL)
        .put("canRequest", canRequest(ctx))
}
