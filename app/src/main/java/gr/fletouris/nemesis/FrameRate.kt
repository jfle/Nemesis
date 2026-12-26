package gr.fletouris.nemesis

import android.app.Activity
import android.os.Build
import android.view.Display
import kotlin.math.abs

/**
 * Frame-rate matching, as Kodi does on Android TV: when a film is 23.976/24/25/29.97/50 fps, the window asks
 * for the display mode at the same resolution whose refresh rate is that frame rate (or an exact multiple of it),
 * so pans don't judder. The system restores the normal mode when the player closes.
 */
internal object FrameRate {
    internal fun startupBufferMs(streaming: Boolean) = if (streaming) 8_000 else 1_500
    internal fun allowMatch(streaming: Boolean, pictureShown: Boolean) = !streaming || !pictureShown
    /** Switches the display to a refresh rate that fits [fps]; returns true when a switch was requested. */
    fun match(activity: Activity, fps: Float): Boolean {
        android.util.Log.i("NemesisFrameRate", "video reports $fps fps (matching ${if (Core.cfg.matchFrameRate) "on" else "off"})")
        if (!Core.cfg.matchFrameRate || fps.isNaN() || fps < 10f || fps > 121f) return false
        if (activity.isFinishing || activity.isDestroyed) return false
        val display = (if (Build.VERSION.SDK_INT >= 30) activity.display else null)
            ?: @Suppress("DEPRECATION") activity.windowManager.defaultDisplay ?: return false
        val current = display.mode
        val sameSize = display.supportedModes.filter {
            it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight
        }
        val best = pick(sameSize, fps) ?: return false
        val attrs = activity.window.attributes
        if (best.modeId == current.modeId && attrs.preferredDisplayModeId in setOf(0, best.modeId)) return false
        if (attrs.preferredDisplayModeId == best.modeId) return false
        attrs.preferredDisplayModeId = best.modeId
        activity.window.attributes = attrs
        android.util.Log.i("NemesisFrameRate", "video %.3f fps → display mode %d (%.3f Hz)".format(fps, best.modeId, best.refreshRate))
        return true
    }

    /**
     * Measures the frame rate from decoded frame timestamps when the file doesn't declare it (common in MKV):
     * ~5 s of frames, averaged over the whole span so millisecond-rounded timestamps still tell 23.976 from 24.
     */
    class Estimator(private val onFps: (Float) -> Unit) {
        private val pts = ArrayList<Long>(160)
        @Volatile private var done = false

        fun frame(ptsUs: Long) {
            if (done) return
            synchronized(pts) {
                pts += ptsUs
                if (pts.size < 130) return
                done = true
                val t = pts.distinct().sorted()
                val deltas = t.zipWithNext { a, b -> b - a }.sorted()
                val median = deltas[deltas.size / 2].coerceAtLeast(1)
                // a seek or dropped frames in the sample would skew the average
                if (deltas.last() > median * 2.5) { pts.clear(); done = false; return }
                val fps = (t.size - 1) * 1_000_000f / (t.last() - t.first())
                val standard = floatArrayOf(23.976f, 24f, 25f, 29.97f, 30f, 47.952f, 48f, 50f, 59.94f, 60f)
                val snapped = standard.minByOrNull { abs(it - fps) }!!
                if (abs(snapped - fps) / snapped < 0.0006f) onFps(snapped)
                else android.util.Log.i("NemesisFrameRate", "measured %.3f fps, not a standard rate".format(fps))
            }
        }
    }

    /** The lowest refresh rate that is the frame rate or an exact multiple of it (24 → 24 Hz, else 48, else 72…). */
    private fun pick(modes: List<Display.Mode>, fps: Float): Display.Mode? {
        for (multiple in 1..5) {
            val target = fps * multiple
            if (target > 125f) break
            modes.filter { abs(it.refreshRate - target) <= 0.01f * multiple + 0.005f }
                .minByOrNull { abs(it.refreshRate - target) }?.let { return it }
        }
        return null
    }
}
