package gr.fletouris.stremioffline

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class LaunchOnBoot : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED || !Core.cfg.launchOnBoot) return
        val launch = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(launch) }
            .onFailure { android.util.Log.w("LaunchOnBoot", "Android did not allow the launch", it) }
    }
}
