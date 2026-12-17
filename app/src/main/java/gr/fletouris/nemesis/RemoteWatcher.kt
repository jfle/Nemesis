package gr.fletouris.nemesis

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Sees every remote key press and which app is on screen, in every app (not only AtlasMedia Player), and passes them to
 * [ActivityReporter]. Keys are never consumed. Needs accessibility access (granted once with ADB or in Settings).
 * Also used by the Reboot button: opens the system power menu and chooses Restart.
 */
class RemoteWatcher : AccessibilityService() {
    private var fg = ""
    private val handler = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        handler.removeCallbacksAndMessages(null)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val p = e.packageName?.toString().orEmpty()
        if (BuildConfig.DEBUG || android.util.Log.isLoggable("RemoteWatcher", android.util.Log.DEBUG)) android.util.Log.d("RemoteWatcher", "window $p (fg=$fg, launchable=${p.isNotBlank() && ActivityReporter.isLaunchable(this, p)})")
        if (p.isBlank() || p == fg || !ActivityReporter.isLaunchable(this, p)) return
        fg = p
        ActivityReporter.foreground(this, p)
    }

    override fun onKeyEvent(e: KeyEvent?): Boolean {
        if (e != null && e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) ActivityReporter.key(e, "remote")
        return false
    }

    override fun onInterrupt() {}

    private fun clickRestart(attempt: Int) {
        val root = runCatching { rootInActiveWindow }.getOrNull()
        val target = findRestart(root, 0)
        if (target != null) {
            val clicked = runCatching { target.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)
            android.util.Log.i("NemesisApps", "Reboot: clicked restart ($clicked)")
            if (clicked) return
        }
        if (attempt < 25) handler.postDelayed({ clickRestart(attempt + 1) }, 250)
        else android.util.Log.w("NemesisApps", "Reboot: restart button not found in the power menu")
    }

    private fun findRestart(node: AccessibilityNodeInfo?, depth: Int): AccessibilityNodeInfo? {
        if (node == null || depth > 20) return null
        val label = listOfNotNull(node.text?.toString(), node.contentDescription?.toString()).joinToString(" ")
        if (RESTART_WORD.containsMatchIn(label)) clickable(node)?.let { return it }
        for (i in 0 until node.childCount) {
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            findRestart(child, depth + 1)?.let { return it }
        }
        return null
    }

    private fun clickable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        var steps = 0
        while (current != null && steps < 5) {
            if (current.isClickable) return current
            current = runCatching { current?.parent }.getOrNull()
            steps++
        }
        return null
    }

    companion object {
        @Volatile var instance: RemoteWatcher? = null
            private set
        private val RESTART_WORD = Regex("(?i)\\brestart\\b|\\breboot\\b|επανεκκ|επαναεκκ|επανεκίνηση")

        /** Opens the system power menu and clicks Restart; false when accessibility access is not on. */
        fun reboot(): Boolean {
            val service = instance ?: return false
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                val opened = service.performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
                android.util.Log.i("NemesisApps", "Reboot: power dialog opened ($opened)")
                if (opened) service.handler.postDelayed({ service.clickRestart(0) }, 350)
                return opened
            }
            val opened = java.util.concurrent.atomic.AtomicBoolean(false)
            val done = java.util.concurrent.CountDownLatch(1)
            service.handler.post {
                val ok = runCatching { service.performGlobalAction(GLOBAL_ACTION_POWER_DIALOG) }.getOrDefault(false)
                android.util.Log.i("NemesisApps", "Reboot: power dialog opened ($ok)")
                opened.set(ok)
                if (ok) service.handler.postDelayed({ service.clickRestart(0) }, 350)
                done.countDown()
            }
            runCatching { done.await(2, java.util.concurrent.TimeUnit.SECONDS) }
            return opened.get()
        }
    }
}
