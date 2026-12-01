package gr.fletouris.stremioffline

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import java.util.Date
import java.util.Locale

/** Interface text in the language chosen in Settings (English or Greek). */
internal fun tr(en: String, el: String): String = if (Core.cfg.uiLanguage == "el") el else en

internal const val STREMIO_ACCENT = 0xFF7B5BF5.toInt()

/** Pill-shaped text button, used for floating actions (Skip intro, Next episode, Play on TV). */
internal fun playerControl(context: Context, label: String, action: () -> Unit): Button {
    fun dp(n: Int) = (n * context.resources.displayMetrics.density).toInt()
    fun surface(fill: Int, stroke: Int, width: Int = 1) = GradientDrawable().apply {
        cornerRadius = dp(24).toFloat()
        setColor(fill)
        setStroke(dp(width).coerceAtLeast(1), stroke)
    }
    val shape = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), surface(0xFF5B45C2.toInt(), Color.WHITE))
        addState(intArrayOf(android.R.attr.state_focused), surface(STREMIO_ACCENT, Color.WHITE, 2))
        addState(intArrayOf(), surface(0xCC1B1A2B.toInt(), 0x66FFFFFF))
    }
    return Button(context).apply {
        text = label
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        minHeight = dp(44)
        minimumHeight = dp(44)
        setPadding(dp(16), 0, dp(16), 0)
        gravity = Gravity.CENTER
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(0xFFF5F8FF.toInt())
        background = shape
        setOnClickListener { action() }
    }
}

/**
 * Stremio-style player screen shared by Media3, mpv and VLC: a dark gradient at the top with Back, the title, the episode
 * and the clock; a dark gradient at the bottom with elapsed time, the progress bar and the remaining time, then a row of
 * round icon buttons. The players keep their own logic and only fill in the slots.
 */
internal class StremioChrome(private val activity: Activity, onBack: () -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private fun dp(n: Int) = (n * activity.resources.displayMetrics.density).toInt()

    val header = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(20), dp(14), dp(24), dp(40))
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xE6000000.toInt(), 0x99000000.toInt(), 0x00000000))
    }
    val bottom = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(24), dp(48), dp(24), dp(14))
        background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xF0000000.toInt(), 0xA6000000.toInt(), 0x00000000))
    }
    val title = TextView(activity).apply {
        setTextColor(Color.WHITE); textSize = 20f; typeface = Typeface.DEFAULT_BOLD
        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
    }
    val subtitle = TextView(activity).apply {
        setTextColor(0xCCFFFFFF.toInt()); textSize = 14f
        maxLines = 1; ellipsize = TextUtils.TruncateAt.END; visibility = View.GONE
    }
    /** Room on the top bar for Cast controls and similar extras. */
    val extras = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
    private val playerName = TextView(activity).apply {
        setTextColor(0x99FFFFFF.toInt()); textSize = 12f; setPadding(dp(12), 0, dp(12), 0)
    }
    private val clock = TextView(activity).apply { setTextColor(Color.WHITE); textSize = 18f; typeface = Typeface.DEFAULT_BOLD }
    val elapsed = TextView(activity).apply { setTextColor(Color.WHITE); textSize = 14f; minWidth = dp(56); gravity = Gravity.START }
    val total = TextView(activity).apply { setTextColor(0xCCFFFFFF.toInt()); textSize = 14f; minWidth = dp(56); gravity = Gravity.END }
    private val timeline = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
    /** Left group: rewind, play/pause, forward, next. Right group: streams, subtitles, audio, settings, picture-in-picture. */
    val left = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
    val right = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
    private val clockTick = object : Runnable {
        override fun run() { updateClock(); handler.postDelayed(this, 15_000) }
    }

    init {
        header.addView(icon(R.drawable.ic_player_back, tr("Back", "Πίσω")) { onBack() })
        val titles = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, dp(14), 0)
            addView(title); addView(subtitle)
        }
        header.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(extras)
        header.addView(playerName)
        header.addView(clock)
        bottom.addView(timeline, LinearLayout.LayoutParams(-1, -2))
        timeline.addView(elapsed)
        val controls = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, 0) }
        controls.addView(left)
        controls.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
        controls.addView(right)
        bottom.addView(controls, LinearLayout.LayoutParams(-1, -2))
        header.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { handler.removeCallbacks(clockTick); clockTick.run() }
            override fun onViewDetachedFromWindow(v: View) { handler.removeCallbacks(clockTick) }
        })
    }

    fun setTitles(main: String, second: String = "") {
        title.text = main
        subtitle.text = second
        subtitle.visibility = if (second.isBlank()) View.GONE else View.VISIBLE
    }

    fun setPlayer(name: String) { playerName.text = name }

    /** Puts the player's own progress bar between the elapsed and the total time, styled like Stremio. */
    fun attachSeekBar(bar: SeekBar) {
        bar.progressTintList = ColorStateList.valueOf(STREMIO_ACCENT)
        bar.thumbTintList = ColorStateList.valueOf(Color.WHITE)
        bar.progressBackgroundTintList = ColorStateList.valueOf(0x66FFFFFF)
        bar.secondaryProgressTintList = ColorStateList.valueOf(0x99FFFFFF.toInt())
        timeline.addView(bar, 1, LinearLayout.LayoutParams(0, -2, 1f))
        timeline.addView(total)
    }

    fun addTo(root: FrameLayout) {
        root.addView(header, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
    }

    /** Called when the controls appear or hide, so players can lift subtitles above them like Stremio. */
    var onVisibility: ((Boolean) -> Unit)? = null

    var visible: Boolean
        get() = bottom.visibility == View.VISIBLE
        set(value) {
            val v = if (value) View.VISIBLE else View.GONE
            val changed = bottom.visibility != v
            bottom.visibility = v; header.visibility = v
            if (value) updateClock()
            if (changed) onVisibility?.invoke(value)
        }

    /** Online titles are not in the library: fetch the name and episode title from the metadata add-on. */
    fun loadOnlineTitles(id: String) {
        val p = U.parseId(id)
        Thread {
            runCatching {
                val meta = Core.client.meta(if (p.isEpisode) "series" else "movie", p.imdbId) ?: return@runCatching
                val name = meta.optString("name").takeIf { it.isNotBlank() } ?: return@runCatching
                var episodeTitle = ""
                if (p.isEpisode) meta.optJSONArray("videos")?.let { videos ->
                    for (i in 0 until videos.length()) {
                        val v = videos.optJSONObject(i) ?: continue
                        if (v.optInt("season") == p.season && v.optInt("episode", v.optInt("number")) == p.episode) {
                            episodeTitle = v.optString("name").ifBlank { v.optString("title") }
                            break
                        }
                    }
                }
                val second = if (p.isEpisode) listOf(U.epCode(p.season!!, p.episode!!), episodeTitle).filter { it.isNotBlank() }.joinToString(" · ") else ""
                handler.post { setTitles(name, second) }
            }
        }.start()
    }

    fun icon(res: Int, description: String, big: Boolean = false, action: () -> Unit): ImageButton {
        val size = dp(if (big) 60 else 50)
        fun circle(fill: Int, stroke: Int) = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
            if (stroke != 0) setStroke(dp(2), stroke)
        }
        return ImageButton(activity).apply {
            setImageResource(res)
            contentDescription = description
            scaleType = ImageView.ScaleType.FIT_CENTER
            val pad = dp(if (big) 14 else 12)
            setPadding(pad, pad, pad, pad)
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), circle(0x55FFFFFF, 0))
                addState(intArrayOf(android.R.attr.state_focused), circle(0x40FFFFFF, Color.WHITE))
                addState(intArrayOf(), circle(0x00000000, 0))
            }
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(size, size).apply { marginEnd = dp(6) }
            setOnClickListener { action() }
        }
    }

    fun setPlaying(button: ImageButton, playing: Boolean) {
        button.setImageResource(if (playing) R.drawable.ic_player_pause else R.drawable.ic_player_play)
        button.contentDescription = if (playing) tr("Pause", "Παύση") else tr("Play", "Αναπαραγωγή")
    }

    fun setTime(position: Long, duration: Long) {
        elapsed.text = clockText(position)
        total.text = if (duration > 0) clockText(duration) else ""
    }

    private fun updateClock() {
        val pattern = if (DateFormat.is24HourFormat(activity)) "HH:mm" else "h:mm a"
        clock.text = java.text.SimpleDateFormat(pattern, Locale.getDefault()).format(Date())
    }

    /**
     * Remote keys shared by all players. Returns true when the key was handled. While the controls are hidden Left/Right
     * seek, OK pauses and Up/Down/Menu show the controls; while they are shown the keys move between the buttons.
     */
    fun handleKey(event: KeyEvent, seekable: Boolean, remoteSeek: RemoteSeek, togglePause: () -> Unit, show: () -> Unit, keepAlive: () -> Unit): Boolean {
        val hidden = !visible
        val focus = activity.currentFocus
        // A button left focused inside the hidden bar must not swallow remote keys.
        val focusShown = focus != null && focus.isShown && (focus is Button || focus is ImageButton || focus is SeekBar)
        val offset = SeekControls.offset(event, hidden || !focusShown || focus is SeekBar)
        if (offset != null && seekable) {
            if (event.action == KeyEvent.ACTION_DOWN) { remoteSeek.press(offset); if (!hidden) keepAlive() }
            return true
        }
        if (event.action != KeyEvent.ACTION_DOWN) return false
        when (event.keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { togglePause(); return true }
        }
        if (!focusShown) when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { togglePause(); if (!hidden) keepAlive(); return true }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> { show(); return true }
        }
        if (!hidden) keepAlive()
        return false
    }

    companion object {
        fun clockText(time: Long): String {
            val s = (time / 1000).coerceAtLeast(0)
            return if (s >= 3600) "%d:%02d:%02d".format(Locale.ROOT, s / 3600, s / 60 % 60, s % 60)
            else "%d:%02d".format(Locale.ROOT, s / 60, s % 60)
        }
    }
}
