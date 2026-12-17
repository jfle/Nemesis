package gr.fletouris.nemesis

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process

/** Reboot, restart and app housekeeping for the My Apps page. */
object DeviceControls {
    /**
     * System and vendor apps that must stay running: Google TV, Google Play services, the launchers, the
     * settings and anything Android itself needs. Everything else is another app the user opened.
     */
    private val KEEP = listOf(
        "android", "com.android.", "com.google.", "com.xiaomi.", "com.mi.", "com.miui.",
        "mitv.", "com.droidlogic", "com.dlg.", "com.amlogic.", "com.dolby.", "com.mdnsoffload",
        "com.droid.",
    )

    private fun keep(pkg: String): Boolean = pkg == "android" || KEEP.any { pkg == it || pkg.startsWith(it) }

    /** Closes every other user app (not Google/system apps) by killing its background processes. */
    fun killOtherApps(ctx: Context) {
        val am = ctx.getSystemService(ActivityManager::class.java) ?: return
        val pm = ctx.packageManager
        val pkgs = LinkedHashSet<String>()
        for (category in listOf(Intent.CATEGORY_LAUNCHER, Intent.CATEGORY_LEANBACK_LAUNCHER)) {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(category)
            runCatching { pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0)) }
                .getOrDefault(emptyList()).forEach { pkgs += it.activityInfo.packageName }
        }
        runCatching { pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0)) }
            .getOrDefault(emptyList()).forEach { pkgs += it.packageName }
        val me = ctx.packageName
        val targets = pkgs.filter { it != me && !keep(it) }
        var closed = 0
        targets.forEach { pkg ->
            runCatching { am.killBackgroundProcesses(pkg) }
            closed++
        }
        android.util.Log.i("NemesisApps", "Restart: closing $closed app(s): ${targets.joinToString()}")
    }

    /**
     * Closes all other apps, then restarts AtlasMedia Player with a fresh process. [RestartActivity] runs in its
     * own process and becomes visible before it brings the main screen back, so Android allows the launch after
     * this process has been killed.
     */
    fun restart(ctx: Context) {
        killOtherApps(ctx)
        val app = ctx.applicationContext
        val splash = Intent(app, RestartActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val launched = runCatching { app.startActivity(splash); true }.getOrDefault(false)
        if (!launched) {
            runCatching {
                app.startActivity(Intent(app, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            }
            return
        }
        Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 650)
    }

    /**
     * Reboots the whole device. Returns null when a reboot was started, or a message for the user when this
     * installation cannot reboot on its own.
     */
    fun reboot(ctx: Context): String? {
        try {
            ctx.getSystemService(PowerManager::class.java).reboot("AtlasMedia Player")
            return null
        } catch (_: Throwable) {}
        if (ctx.checkSelfPermission("android.permission.READ_PRIVILEGED_PHONE_STATE") == PackageManager.PERMISSION_GRANTED) {
            val sent = runCatching {
                ctx.sendBroadcast(Intent("com.android.tv.settings.REBOOT_DEVICE").setComponent(ComponentName(
                    "com.android.tv.settings", "com.android.tv.settings.DeviceSettingBroadcastReceiver")))
                true
            }.getOrDefault(false)
            if (sent) return null
        }
        if (RemoteWatcher.reboot()) return null
        return "To reboot from here, turn on AtlasMedia Player in Settings > Accessibility (once)."
    }
}
