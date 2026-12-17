package gr.fletouris.nemesis

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class LaunchOnBoot : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> {
                // 6.19.2: Android TV 14 / some Xiaomi builds clear accessibility on boot. Put RemoteWatcher back on
                // the accessibility list when WRITE_SECURE_SETTINGS was granted once over adb (and the user's
                // Remote button service switch is on).
                RemoteKeys.restoreAfterBoot(context, "boot")
                if (!Core.cfg.launchOnBoot) return
                val launch = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(launch) }
                    .onFailure { android.util.Log.w("LaunchOnBoot", "Android did not allow the launch", it) }
            }
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                // Some firmwares drop the accessibility service when the APK is replaced.
                RemoteKeys.restoreAfterBoot(context, "package-replaced")
            }
        }
    }
}
