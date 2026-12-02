package gr.fletouris.stremioffline

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.SystemClock
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Window
import org.json.JSONObject

/**
 * Reports every real user interaction to Home Assistant as "stremioffline_activity" events, so automations know
 * someone is using the TV even when nothing is playing (browsing, searching, settings, menus).
 *
 * kind:
 *  - "remote": a key press from a physical remote / keyboard / game pad (at most one event every 30 s)
 *  - "touch": a screen touch (tablet; same 30 s limit)
 *  - "virtual_key": a key injected by software (ADB / Home Assistant); reported, but not proof that someone is there
 *  - "app_opened" / "app_closed": StremiOffline came to the front / left the screen (box asleep, other app, Home)
 *
 * Works for every screen without touching each activity: the window callback of each activity is wrapped once.
 */
object ActivityReporter : Application.ActivityLifecycleCallbacks {
    private const val THROTTLE_MS = 30_000L
    @Volatile private var lastSent = 0L
    @Volatile private var screen = ""
    private var visible = 0

    fun install(app: Application) = app.registerActivityLifecycleCallbacks(this)

    private fun interaction(e: InputEvent, kind: String) {
        val real = runCatching { e.device?.isVirtual == false }.getOrDefault(true)
        val k = if (real) kind else "virtual_key"
        val now = SystemClock.elapsedRealtime()
        if (real && now - lastSent < THROTTLE_MS) return
        if (!real && now - lastSent < 5_000L) return
        if (real) lastSent = now
        send(k)
    }

    private fun send(kind: String) = runCatching {
        HomeAssistant.activity(
            JSONObject().put("kind", kind).put("screen", screen)
                .put("app_state", if (visible > 0) "foreground" else "background")
        )
    }

    private fun wrap(a: Activity) {
        val w = a.window ?: return
        val cb = w.callback ?: return
        if (cb !is Tap) w.callback = Tap(cb)
    }

    override fun onActivityStarted(a: Activity) {
        screen = a.javaClass.simpleName
        if (visible++ == 0) { lastSent = SystemClock.elapsedRealtime(); send("app_opened") }
    }

    override fun onActivityResumed(a: Activity) { screen = a.javaClass.simpleName; wrap(a) }

    override fun onActivityStopped(a: Activity) {
        visible = (visible - 1).coerceAtLeast(0)
        if (visible == 0) send("app_closed")
    }

    override fun onActivityCreated(a: Activity, b: Bundle?) {}
    override fun onActivityPaused(a: Activity) {}
    override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
    override fun onActivityDestroyed(a: Activity) {}

    /** Passes everything through unchanged; only notes that the user did something. */
    private class Tap(private val d: Window.Callback) : Window.Callback by d {
        override fun dispatchKeyEvent(e: KeyEvent): Boolean {
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) interaction(e, "remote")
            return d.dispatchKeyEvent(e)
        }
        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_DOWN) interaction(e, "touch")
            return d.dispatchTouchEvent(e)
        }
        override fun dispatchGenericMotionEvent(e: MotionEvent): Boolean {
            interaction(e, "remote")
            return d.dispatchGenericMotionEvent(e)
        }
    }
}