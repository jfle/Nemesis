package gr.fletouris.stremioffline

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*

/** Keeps downloads running with the screen off, with a Netflix-like progress notification. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wake: PowerManager.WakeLock? = null
    private var loop: kotlinx.coroutines.Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Core.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Downloads", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        wake = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NemesisPlayer:download").apply { setReferenceCounted(false) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = build("Preparing download…", 0, true)
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(ID, n)
        wake?.acquire(6 * 3600_000L)
        if (loop?.isActive != true) loop = scope.launch {
            var idle = 0
            while (isActive) {
                delay(1000)
                val jobs = Core.dl.activeJobs()
                val running = jobs.filter { it.status == "downloading" }
                val queued = jobs.count { it.status == "queued" }
                if (running.isEmpty() && queued == 0) {
                    if (System.currentTimeMillis() < Core.signInUntil) {
                        idle = 0
                        getSystemService(NotificationManager::class.java).notify(ID, build("Waiting for the sign-in to finish…", 0, true, "Approve in the browser, then return to Nemesis Player"))
                        continue
                    }
                    if (++idle >= 3) { finish(); break }
                    continue
                }
                idle = 0
                val j = running.firstOrNull()
                val text = if (j != null) {
                    val pct = if (j.total > 0) (j.bytes * 100 / j.total).toInt() else 0
                    val more = (running.size - 1) + queued
                    getSystemService(NotificationManager::class.java).notify(ID, build(
                        "${j.j.optString("name")}", pct, j.total <= 0,
                        "$pct% · ${U.fmtBytes(j.bytes)} of ${U.fmtBytes(j.total)}${if (j.speed > 0) " · ${U.fmtBytes(j.speed)}/s" else ""}${if (more > 0) " · $more more" else ""}"))
                } else getSystemService(NotificationManager::class.java).notify(ID, build("Waiting to download ($queued)", 0, true))
            }
        }
        return START_STICKY
    }

    private fun finish() {
        wake?.let { if (it.isHeld) it.release() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun build(title: String, pct: Int, indeterminate: Boolean, text: String? = null): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(title)
            .setContentText(text)
            .setProgress(100, pct, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    override fun onDestroy() { scope.cancel(); wake?.let { if (it.isHeld) it.release() }; super.onDestroy() }

    companion object { const val CH = "downloads"; const val ID = 42 }
}
