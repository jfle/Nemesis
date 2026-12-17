package gr.fletouris.nemesis

import android.content.Context
import android.util.Log
import com.flyfishxu.kadb.Kadb
import com.flyfishxu.kadb.cert.KadbCert
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 6.19.2 — "Fix permissions with ADB" button on the Remap Xiaomi Remote Buttons page.
 *
 * A sideload update of AtlasMedia Player resets the ACCESS_RESTRICTED_SETTINGS app-op to deny. Android then refuses
 * RemoteWatcher ("Skipping enabling service disallowed by device admin policy") and a normal app cannot set that
 * app-op for itself. This optional repair uses the TV's own adbd (127.0.0.1:5555) through Kadb with a saved host key:
 * the first time Android asks "Allow USB debugging?", the user picks Always allow + Allow. Then it runs the shell
 * commands that allow restricted settings, flush app-ops and grant WRITE_SECURE_SETTINGS, and lets [RemoteKeys]
 * restore accessibility if the Remote button service switch is on. If USB/network debugging is off, it fails with a
 * clear message.
 */
object AdbSelfRepair {
    private const val TAG = "NemesisKeys"
    private const val HOST = "127.0.0.1"
    private const val PORT = 5555
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val SOCKET_TIMEOUT_MS = 60_000

    private val running = AtomicBoolean(false)
    private val stateLock = Any()
    @Volatile private var lastOk: Boolean? = null
    @Volatile private var lastFinishedAt = 0L
    @Volatile private var message = ""
    @Volatile private var certConfigured = false

    /** Snapshot for `/api/remote/status` and the repair button. */
    fun status(ctx: Context): JSONObject {
        val isRunning = running.get()
        val (msg, ok, finished) = synchronized(stateLock) { Triple(message, lastOk, lastFinishedAt) }
        return JSONObject().apply {
            put("running", isRunning)
            put("ok", if (isRunning) JSONObject.NULL else (ok ?: JSONObject.NULL))
            if (msg.isNotEmpty()) put("message", msg)
            if (!isRunning && finished > 0) put("finishedAt", finished)
        }
    }

    /** Starts the ADB repair job once; returns false when one is already running. */
    fun start(ctx: Context): Boolean {
        if (!running.compareAndSet(false, true)) return false
        val app = ctx.applicationContext
        synchronized(stateLock) {
            lastOk = null
            lastFinishedAt = 0L
            message = tr(app, "Connecting to this TV's ADB… If a USB debugging prompt appears, choose Always allow and Allow.",
                "Σύνδεση στο ADB της συσκευής… Αν εμφανιστεί προειδοποίηση USB debugging, επιλέξτε «Να επιτρέπεται πάντα» και «Επιτρέψτε».")
        }
        Thread {
            var ok = false
            var text: String
            try {
                runRepair(app)
                ok = true
                text = if (!Core.cfg.remoteKeysEnabled) tr(app, "Permissions fixed. The Remote button service is switched off.",
                    "Οι άδειες διορθώθηκαν. Η υπηρεσία κουμπιών τηλεχειριστηρίου είναι ανενεργή.")
                else tr(app, "Permissions fixed. Remote buttons are active.", "Οι άδειες διορθώθηκαν. Τα κουμπιά τηλεχειριστηρίου είναι ενεργά.")
                Log.i(TAG, "adb repair: success")
            } catch (t: Throwable) {
                ok = false
                val detail = t.message?.replace('\n', ' ')?.take(160)
                text = tr(app, "ADB repair failed. Make sure USB debugging / network debugging is on for this TV, then try again and allow the USB debugging prompt.",
                    "Η διόρθωση μέσω ADB απέτυχε. Βεβαιωθείτε ότι το USB debugging / network debugging είναι ενεργό στη συσκευή και δοκιμάστε ξανά, επιτρέποντας την προειδοποίηση USB debugging.")
                if (!detail.isNullOrBlank()) text += " ($detail)"
                Log.w(TAG, "adb repair failed: $t")
            }
            synchronized(stateLock) {
                lastOk = ok
                message = text
                lastFinishedAt = System.currentTimeMillis()
            }
            running.set(false)
        }.apply { name = "adb-self-repair"; isDaemon = true }.start()
        return true
    }

    private fun runRepair(app: Context) {
        ensureCert(app)
        val pkg = app.packageName
        Kadb.create(HOST, PORT, connectTimeout = CONNECT_TIMEOUT_MS, socketTimeout = SOCKET_TIMEOUT_MS).use { kadb ->
            // Kadb connects lazily on the first shell call; a new host key makes Android show the USB debugging prompt.
            runCommand(kadb, "appops set $pkg ACCESS_RESTRICTED_SETTINGS allow")
            runCommand(kadb, "appops write-settings")
            runCommand(kadb, "pm grant $pkg android.permission.WRITE_SECURE_SETTINGS")
        }
        if (Core.cfg.remoteKeysEnabled) {
            setRunningMessage(app, "Permissions granted. Restoring the remote button service…", "Οι άδειες παραχωρήθηκαν. Επαναφορά της υπηρεσίας κουμπιών τηλεχειριστηρίου…")
            var tries = 0
            while (tries++ < 10 && Core.cfg.remoteKeysEnabled) {
                RemoteKeys.restoreAfterBoot(app, "adb-repair")
                Thread.sleep(600L)
                if (RemoteKeys.audit(app).optString("service") == "on") return
            }
            if (Core.cfg.remoteKeysEnabled) throw IllegalStateException("permissions granted, but accessibility is still off")
        }
    }

    private fun runCommand(kadb: Kadb, command: String) {
        val response = kadb.shell(command)
        Log.i(TAG, "adb repair: `$command` -> exit ${response.exitCode} ${response.allOutput.trim().take(120)}")
        if (response.exitCode != 0) throw IllegalStateException("`$command` exited ${response.exitCode}: ${response.allOutput.trim().take(120)}")
    }

    private fun ensureCert(ctx: Context) {
        if (certConfigured) return
        synchronized(this) {
            if (certConfigured) return
            val dir = File(ctx.noBackupFilesDir, "adb").apply { mkdirs() }
            val certFile = File(dir, "adb-cert.pem")
            val keyFile = File(dir, "adb-key.pem")
            try {
                if (certFile.isFile && keyFile.isFile) {
                    val cert = certFile.readBytes()
                    val key = keyFile.readBytes()
                    if (cert.isNotEmpty() && key.isNotEmpty()) {
                        KadbCert.set(cert, key)
                        certConfigured = true
                        return
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "adb cert load failed; generating a new identity: $t")
            }
            // Ten-year validity means the saved ADB key does not expire and the user approves the TV prompt once.
            val (cert, key) = KadbCert.get(notAfter = System.currentTimeMillis() + 10L * 365 * 24 * 3600 * 1000)
            certFile.writeBytes(cert)
            keyFile.writeBytes(key)
            certConfigured = true
        }
    }

    private fun setRunningMessage(app: Context, en: String, el: String) {
        synchronized(stateLock) { if (running.get()) message = tr(app, en, el) }
    }

    private fun tr(ctx: Context, en: String, el: String): String =
        if (runCatching { Core.cfg.uiLanguage == "el" }.getOrDefault(false)) el else en
}
