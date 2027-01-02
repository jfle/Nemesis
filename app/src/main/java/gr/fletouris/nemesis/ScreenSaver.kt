package gr.fletouris.nemesis

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.net.HttpURLConnection
import java.net.URL
import java.util.Date
import java.util.Locale
import kotlin.random.Random

/**
 * 6.8: screen saver for a paused video, shared by the three players. After a few minutes paused with no input it
 * covers the frozen frame with the title's backdrop and logo and "Paused at 42:10 · S02E05 · 18 min left". Later it
 * fades to a dim clock that wanders across the screen, and finally lets the screen sleep. Never shown while playing,
 * buffering or in picture-in-picture. Any key returns to the paused video; OK or Play resumes playback at once.
 */
internal class PlayerScreenSaver(
    private val activity: Activity,
    private val paused: () -> Boolean,
    private val progress: () -> Pair<Long, Long>,
) {
    private val handler = Handler(Looper.getMainLooper())
    private fun dp(n: Int) = (n * activity.resources.displayMetrics.density).toInt()

    /** Set by the player: resumes playback (only called while paused). */
    var resume: (() -> Unit)? = null
    /** The title being played (tt…, or tt…:season:episode), used to find its backdrop and logo. */
    var titleId: () -> String = { "" }
    private var artId = ""
    /** The title's name, shown when there is no logo. */
    var titleName: () -> String = { "" }

    private var lastInput = SystemClock.elapsedRealtime()
    private var pausedSince = 0L
    private var shownAt = 0L
    private var dimmed = false
    private var sleeping = false
    private var swallowUp = -1
    private var art: Pair<Bitmap?, Bitmap?>? = null
    private var artLoading = false

    private val root = FrameLayout(activity).apply {
        setBackgroundColor(Color.BLACK); visibility = View.GONE; isClickable = true; isFocusable = false
    }
    private val backdrop = ImageView(activity).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }
    private val shade = View(activity).apply {
        background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xE0000000.toInt(), 0x66000000, 0x00000000))
    }
    private val logo = ImageView(activity).apply { adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_START }
    private val name = TextView(activity).apply {
        setTextColor(Color.WHITE); textSize = 34f; typeface = Typeface.DEFAULT_BOLD; maxLines = 2; ellipsize = TextUtils.TruncateAt.END
        setShadowLayer(14f, 0f, 2f, 0xB3000000.toInt())
    }
    private val line = TextView(activity).apply { setTextColor(0xE6FFFFFF.toInt()); textSize = 20f; typeface = Typeface.DEFAULT_BOLD; setPadding(0, dp(12), 0, 0) }
    private val hint = TextView(activity).apply { setTextColor(0x80FFFFFF.toInt()); textSize = 14f; setPadding(0, dp(8), 0, 0) }
    private val info = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        addView(logo, LinearLayout.LayoutParams(dp(420), dp(130)))
        addView(name); addView(line); addView(hint)
    }
    private val clock = TextView(activity).apply {
        setTextColor(Color.WHITE); textSize = 40f; typeface = Typeface.DEFAULT_BOLD
        setShadowLayer(12f, 0f, 2f, 0xB3000000.toInt())
    }

    private val tick = object : Runnable {
        override fun run() { update(); handler.postDelayed(this, 5_000) }
    }

    fun attach(parent: FrameLayout) {
        root.addView(backdrop, FrameLayout.LayoutParams(-1, -1))
        root.addView(shade, FrameLayout.LayoutParams(-1, -1))
        root.addView(info, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(56), 0, dp(56), dp(56)) })
        root.addView(clock, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(dp(48), dp(40), dp(48), dp(40)) })
        parent.addView(root, FrameLayout.LayoutParams(-1, -1))
        root.setOnClickListener { hide() }
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { handler.removeCallbacks(tick); handler.postDelayed(tick, 5_000) }
            override fun onViewDetachedFromWindow(v: View) { handler.removeCallbacks(tick) }
        })
    }

    val showing get() = root.visibility == View.VISIBLE

    /** Called by PlayerOverlay when playback starts or pauses. */
    fun playing(playing: Boolean) {
        if (playing) { pausedSince = 0L; if (showing) hide() }
        else if (pausedSince == 0L) pausedSince = SystemClock.elapsedRealtime()
    }

    /** Every remote key goes through here first. Returns true when the screen saver used the key. */
    fun intercept(event: KeyEvent): Boolean {
        lastInput = SystemClock.elapsedRealtime()
        if (event.action == KeyEvent.ACTION_UP && event.keyCode == swallowUp) { swallowUp = -1; return true }
        if (!showing) return false
        if (event.action == KeyEvent.ACTION_DOWN) {
            swallowUp = event.keyCode
            hide()
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
                KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> if (paused()) resume?.invoke()
            }
        }
        return true
    }

    /** Touches: the first one only closes the screen saver. */
    fun intercept(event: MotionEvent): Boolean {
        lastInput = SystemClock.elapsedRealtime()
        if (!showing) return false
        if (event.actionMasked == MotionEvent.ACTION_UP) hide()
        return true
    }

    private fun inPip() = android.os.Build.VERSION.SDK_INT >= 24 && activity.isInPictureInPictureMode

    private fun update() {
        val cfg = Core.cfg
        val now = SystemClock.elapsedRealtime()
        if (!showing) {
            if (!cfg.screenSaverOn || !paused() || pausedSince == 0L || inPip() || activity.isFinishing) return
            val delay = minOf(3, cfg.saverDelay) * 60_000L
            if (now - maxOf(lastInput, pausedSince) >= delay) show()
            return
        }
        if (!paused()) { hide(); return }
        clock.text = clockText()
        val elapsed = now - shownAt
        if (!dimmed && cfg.saverDim > 0 && elapsed >= cfg.saverDim * 60_000L) dim()
        // Never dimming must not mean never sleeping: the wait then counts from the start.
        if ((dimmed || cfg.saverDim == 0) && !sleeping && cfg.saverSleep > 0 && elapsed >= (cfg.saverDim + cfg.saverSleep) * 60_000L) {
            if (!dimmed) dim()
            sleeping = true
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        if ((elapsed / 5_000) % 12 == 0L) shift()   // about once a minute
        if (!dimmed) line.text = pausedLine()
    }

    private fun show() {
        shownAt = SystemClock.elapsedRealtime()
        dimmed = false; sleeping = false
        clock.text = clockText()
        clock.alpha = 1f; clock.translationX = 0f; clock.translationY = 0f
        info.alpha = 1f; info.visibility = View.VISIBLE
        name.text = titleName(); line.text = pausedLine()
        hint.text = tr("OK resumes · any other key returns", "OK συνεχίζει · οποιοδήποτε άλλο πλήκτρο επιστρέφει")
        logo.visibility = View.GONE; name.visibility = View.VISIBLE
        val clockOnly = Core.cfg.saverContent == "clock"
        if (clockOnly) { info.visibility = View.GONE; backdrop.alpha = 0f; shade.visibility = View.GONE }
        else {
            shade.visibility = View.VISIBLE
            if (artId != titleId()) { art = null; artId = titleId() }
            art?.let(::applyArt) ?: loadArt()
        }
        root.alpha = 0f; root.visibility = View.VISIBLE; root.bringToFront()
        root.animate().alpha(1f).setDuration(1200).start()
        if (clockOnly) shift()
    }

    fun hide() {
        if (!showing) return
        root.animate().cancel(); backdrop.animate().cancel()
        root.visibility = View.GONE
        lastInput = SystemClock.elapsedRealtime()
        if (sleeping) activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        sleeping = false; dimmed = false
    }

    private fun dim() {
        dimmed = true
        info.animate().alpha(0f).setDuration(1500).start()
        backdrop.animate().alpha(0f).setDuration(3000).start()
        shade.visibility = View.GONE
        clock.animate().alpha(0.28f).setDuration(1500).start()
        shift()
    }

    /** Moves the text a little every minute; once dimmed, or with the clock only, the clock wanders over the screen. */
    private fun shift() {
        if (dimmed || Core.cfg.saverContent == "clock") {
            val w = (root.width - clock.width - dp(96)).coerceAtLeast(0)
            val h = (root.height - clock.height - dp(80)).coerceAtLeast(0)
            clock.animate().translationX(-Random.nextInt(w + 1).toFloat()).translationY(Random.nextInt(h + 1).toFloat()).setDuration(6000).start()
        } else {
            info.animate().translationX(Random.nextInt(-dp(24), dp(24)).toFloat()).translationY(Random.nextInt(-dp(16), dp(16)).toFloat()).setDuration(3000).start()
            clock.animate().translationX(Random.nextInt(-dp(24), dp(24)).toFloat()).translationY(Random.nextInt(-dp(16), dp(16)).toFloat()).setDuration(3000).start()
            // slow pan across the backdrop, alternating direction
            val big = backdrop.scaleX < 1.04f
            backdrop.animate().scaleX(if (big) 1.08f else 1f).scaleY(if (big) 1.08f else 1f)
                .translationX(if (big) -dp(20).toFloat() else 0f).setDuration(58_000).start()
        }
    }

    private fun pausedLine(): String {
        val (pos, dur) = progress()
        val parts = mutableListOf<String>()
        if (pos >= 0) parts += tr("Paused at %s", "Σε παύση στο %s").format(PlayerOverlay.clockText(pos))
        val p = runCatching { U.parseId(titleId()) }.getOrNull()
        if (p?.isEpisode == true) parts += U.epCode(p.season!!, p.episode!!)
        if (dur > 0 && pos >= 0) {
            val left = ((dur - pos) / 60_000).coerceAtLeast(0)
            parts += if (left >= 1) tr("%d min left", "απομένουν %d λεπτά").format(left) else tr("Almost done", "Σχεδόν τέλος")
        }
        return parts.joinToString(" · ")
    }

    private fun clockText(): String {
        val pattern = if (DateFormat.is24HourFormat(activity)) "HH:mm" else "h:mm a"
        return java.text.SimpleDateFormat(pattern, Locale.getDefault()).format(Date())
    }

    private fun applyArt(a: Pair<Bitmap?, Bitmap?>) {
        val (bg, lg) = a
        if (bg != null) {
            backdrop.setImageBitmap(bg); backdrop.scaleX = 1f; backdrop.scaleY = 1f; backdrop.translationX = 0f
            backdrop.animate().alpha(0.75f).setDuration(2000).start()
            shift()
        }
        if (lg != null) { logo.setImageBitmap(lg); logo.visibility = View.VISIBLE; name.visibility = View.GONE }
    }

    private fun loadArt() {
        val id = titleId()
        if (artLoading || id.isBlank()) return
        artLoading = true
        Thread {
            val result = runCatching {
                val p = U.parseId(id)
                val t = Core.browse.title(if (p.isEpisode) "series" else "movie", p.imdbId, summary = true)
                bitmap(t.str("background"), 1280) to bitmap(t.str("logo"), 640)
            }.getOrDefault(null to null)
            handler.post {
                artLoading = false
                if (id != titleId()) return@post
                art = result
                if (showing && !dimmed && Core.cfg.saverContent != "clock") applyArt(result)
            }
        }.start()
    }

    private fun bitmap(url: String?, maxWidth: Int): Bitmap? {
        if (url.isNullOrBlank()) return null
        val full = if (url.startsWith("/")) "http://127.0.0.1:${Core.PORT}$url" else url
        if (!full.startsWith("http")) return null
        return runCatching {
            val bytes = (URL(full).openConnection() as HttpURLConnection).run {
                connectTimeout = 8_000; readTimeout = 15_000
                try { inputStream.use { it.readBytes() } } finally { disconnect() }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= maxWidth) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }.getOrNull()
    }
}
