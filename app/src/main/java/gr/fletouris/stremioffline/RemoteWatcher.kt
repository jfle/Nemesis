package gr.fletouris.stremioffline

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Sees every remote key press and which app is on screen, in every app (not only Nemesis Player), and passes them to
 * [ActivityReporter]. Keys are never consumed. Needs accessibility access (granted once with ADB or in Settings).
 */
class RemoteWatcher : AccessibilityService() {
    private var fg = ""

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val p = e.packageName?.toString().orEmpty()
        if (BuildConfig.DEBUG || android.util.Log.isLoggable("RemoteWatcher", android.util.Log.DEBUG)) android.util.Log.d("RemoteWatcher", "window $p (fg=$fg, launchable=${p.isNotBlank() && ActivityReporter.isLaunchable(this, p)})")
        if (p.isBlank() || p == fg || !ActivityReporter.isLaunchable(this, p)) return
        fg = p
        ActivityReporter.foreground(this, p)
    }

    override fun onKeyEvent(e: KeyEvent): Boolean {
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) ActivityReporter.key(e, "remote")
        return false
    }

    override fun onInterrupt() {}
}