package gr.fletouris.stremioffline

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
 *  - "app_opened" / "app_closed": Nemesis Player came to the front / left the screen (box asleep, other app, Home)
 *
 * Works for every screen without touching each activity: the window callback of each activity is wrapped once.
 */
object ActivityReporter : Application.ActivityLifecycleCallbacks {
    private const val THROTTLE_MS = 30_000L
    @Volatile private var lastSent = 0L
    @Volatile private var screen = ""
    private var visible = 0
    /** Package on screen: from [RemoteWatcher] when it runs, otherwise Nemesis Player while it is in front. */
    @Volatile var foregroundApp = ""
    private val launchable = HashMap<String, Boolean>()
    private val labels = HashMap<String, String>()

    fun isLaunchable(c: Context, pkg: String): Boolean = synchronized(launchable) {
        launchable.getOrPut(pkg) {
            val pm = c.packageManager
            pm.getLeanbackLaunchIntentForPackage(pkg) != null || pm.getLaunchIntentForPackage(pkg) != null ||
                pm.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == pkg
        }
    }

    fun label(c: Context, pkg: String): String = synchronized(labels) {
        labels.getOrPut(pkg) {
            runCatching { c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))).toString() }.getOrDefault(pkg)
        }
    }

    /** Another app (or Nemesis Player) came to the front. Reported at once; not proof that someone pressed a key. */
    fun foreground(c: Context, pkg: String) {
        if (pkg == foregroundApp) return
        foregroundApp = pkg
        runCatching { HomeAssistant.activity(JSONObject().put("kind", "foreground_app").put("app", pkg).put("app_name", label(c, pkg))) }
    }

    @Volatile private var appCtx: Context? = null

    fun install(app: Application) { appCtx = app; app.registerActivityLifecycleCallbacks(this) }

    /** A key press or touch, from any app ([RemoteWatcher]) or from Nemesis Player's own screens. */
    fun key(e: InputEvent, kind: String) {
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
            JSONObject().put("kind", kind).put("screen", screen).put("app", foregroundApp)
                .put("app_name", appCtx?.let { label(it, foregroundApp) } ?: foregroundApp)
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
        foreground(a, a.packageName)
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
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) key(e, "remote")
            return d.dispatchKeyEvent(e)
        }
        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_DOWN) key(e, "touch")
            return d.dispatchTouchEvent(e)
        }
        override fun dispatchGenericMotionEvent(e: MotionEvent): Boolean {
            key(e, "remote")
            return d.dispatchGenericMotionEvent(e)
        }
    }
}