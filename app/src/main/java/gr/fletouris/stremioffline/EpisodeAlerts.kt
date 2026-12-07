package gr.fletouris.stremioffline

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat

class EpisodeAlerts : JobService() {
    @Volatile private var worker: Thread? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val thread = Thread {
            try { runCatching { checkReleases() } }
            finally { if (worker === Thread.currentThread()) jobFinished(params, false) }
        }
        worker = thread
        thread.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        worker?.interrupt()
        worker = null
        return true
    }

    private fun checkReleases() {
        Core.init(this)
        val account = Core.cfg.accountEmail ?: return
        if (!Core.cfg.episodeAlerts || !allowed(this)) return
        val prefs = getSharedPreferences("episode-alerts", MODE_PRIVATE)
        val key = "lastCheck:$account"
        val checked = prefs.getLong(key, 0)
        val now = System.currentTimeMillis()
        val episodes = Core.browse.calendar()
        if (Thread.currentThread().isInterrupted || Core.cfg.accountEmail != account || !Core.cfg.episodeAlerts) return
        val released = (0 until episodes.length()).map { episodes.getJSONObject(it) }
            .filter { checked > 0 && it.optLong("release") in (checked + 1)..now }
        if (released.isNotEmpty()) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel("episode-releases", "New episodes", NotificationManager.IMPORTANCE_DEFAULT))
            val intent = Intent(this, MainActivity::class.java).putExtra("calendar", true)
            val pending = PendingIntent.getActivity(this, 2714, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val notification = NotificationCompat.Builder(this, "episode-releases")
                .setSmallIcon(R.drawable.ic_stat_download)
                .setContentTitle(if (released.size == 1) "New episode released" else "${released.size} new episodes")
                .setContentText(released.take(3).joinToString(" · ") { "${it.optString("show")} ${it.optString("code")}" })
                .setContentIntent(pending).setAutoCancel(true).build()
            manager.notify(2714, notification)
        }
        prefs.edit().putLong(key, now).apply()
    }

    companion object {
        private const val JOB_ID = 2714
        fun allowed(context: Context): Boolean = Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        fun schedule(context: Context, enabled: Boolean) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (!enabled) { scheduler.cancel(JOB_ID); return }
            if (scheduler.getPendingJob(JOB_ID) != null) return
            Core.cfg.accountEmail?.let { account ->
                val prefs = context.getSharedPreferences("episode-alerts", Context.MODE_PRIVATE)
                val key = "lastCheck:$account"
                prefs.edit().putLong(key, System.currentTimeMillis()).apply()
            }
            scheduler.schedule(JobInfo.Builder(JOB_ID, ComponentName(context, EpisodeAlerts::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(6 * 60 * 60 * 1000L)
                .setPersisted(true).build())
        }
    }
}
