package gr.fletouris.nemesis

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject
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
import android.widget.ListView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import java.util.Date
import java.util.Locale

/** Interface text in the language chosen in Settings (English or Greek). */
internal fun tr(en: String, el: String): String = if (Core.cfg.uiLanguage == "el") el else en
internal fun subtitleLanguage(lang: String?): String = when (AudioLanguages.code(lang)) {
    "ell" -> tr("Greek", "Ελληνικά")
    "eng" -> tr("English", "Αγγλικά")
    else -> AudioLanguages.display(lang)
}

/**
 * The player's menus (subtitles, sync, appearance): a dark glass panel with large rows for the remote. The focused
 * row lights up in the accent with a white edge; [details] adds a second line, [selected] marks the current choice,
 * [header] sits above the rows (the appearance preview).
 */
internal fun showSubtitleMenu(context: Context, items: List<Pair<String, () -> Unit>>, title: String = "Subtitles",
                              details: List<String?> = emptyList(), selected: Int = -1, header: View? = null) {
    fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()
    fun shape(fill: Int, stroke: Int = 0) = GradientDrawable().apply {
        cornerRadius = dp(14).toFloat(); setColor(fill); if (stroke != 0) setStroke(dp(2), stroke)
    }
    val rows = ListView(context).apply {
        divider = null; dividerHeight = dp(4)
        isVerticalScrollBarEnabled = false
        selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
        setPadding(dp(12), dp(4), dp(12), dp(8)); clipToPadding = false
        header?.let { addHeaderView(it, null, false) }
        adapter = object : android.widget.BaseAdapter() {
            override fun getCount() = items.size
            override fun getItem(position: Int) = items[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View {
                val label = el(items[position].first)
                val row = (convertView as? LinearLayout) ?: LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(18), dp(12), dp(18), dp(12))
                    minimumHeight = dp(58)
                    background = StateListDrawable().apply {
                        addState(intArrayOf(android.R.attr.state_pressed), shape(0x33FFFFFF, 0x66FFFFFF))
                        addState(intArrayOf(android.R.attr.state_focused), shape(PLAYER_ACCENT_DIM, Color.WHITE))
                        addState(intArrayOf(android.R.attr.state_selected), shape(PLAYER_ACCENT_DIM, Color.WHITE))
                        addState(intArrayOf(), shape(0x16FFFFFF, 0x24FFFFFF))
                    }
                    addView(TextView(context).apply { textSize = 17f; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) })
                    addView(TextView(context).apply { textSize = 13f; setTextColor(0xB3FFFFFF.toInt()) })
                }
                val main = row.getChildAt(0) as TextView
                val sub = row.getChildAt(1) as TextView
                main.text = if (position == selected) "✓  $label" else label
                main.setTextColor(when { position == selected -> PLAYER_ACCENT_LIGHT; label.equals(el("Off"), true) -> PLAYER_ACCENT_LIGHT; else -> Color.WHITE })
                val detail = details.getOrNull(position)
                sub.text = detail.orEmpty(); sub.visibility = if (detail.isNullOrBlank()) View.GONE else View.VISIBLE
                return row
            }
        }
    }
    val heading = TextView(context).apply {
        text = el(title); textSize = 21f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(24), dp(20), dp(24), dp(10))
    }
    val dialog = AlertDialog.Builder(context).setCustomTitle(heading)
        .setView(rows).setNegativeButton(el("Close"), null).create()
    rows.setOnItemClickListener { _, _, position, _ ->
        val index = position - rows.headerViewsCount
        if (index in items.indices) { dialog.dismiss(); items[index].second() }
    }
    dialog.show()
    dialog.window?.setBackgroundDrawable(glassPanelDrawable(context, 28, soft = true))
    dialog.window?.setDimAmount(0.42f)
    if (android.os.Build.VERSION.SDK_INT >= 31) runCatching { dialog.window?.setBackgroundBlurRadius(dp(24)) }
    dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.apply { setTextColor(Color.WHITE); isAllCaps = false; textSize = 16f }
    if (selected >= 0) rows.post { rows.setSelection(selected + rows.headerViewsCount); rows.requestFocus() }
}

internal fun showSubtitleSyncOptions(context: Context, automatic: () -> Unit, manual: () -> Unit) {
    showSubtitleMenu(context, listOf("Sync automatically" to automatic, "Adjust delay manually" to manual),
        StreamSubSync.MENU_LABEL, details = listOf(tr("Matches the subtitle to the speech", "Ταιριάζει τον υπότιτλο με την ομιλία"),
            tr("Move the subtitle earlier or later yourself", "Μετακινήστε τον υπότιτλο νωρίτερα ή αργότερα")))
}

private fun dp(context: Context, value: Int) = (value * context.resources.displayMetrics.density).toInt()

/** Translucent glass panel with a bright hairline used by the players' overlays and menus. Follows the Settings glass tint and transparency. */
internal fun glassPanelDrawable(context: Context, cornerDp: Int = 24, soft: Boolean = false): GradientDrawable {
    val hex = runCatching { Core.cfg.glassColor }.getOrNull() ?: "#232646"
    val raw = runCatching { Color.parseColor(hex) }.getOrDefault(0xFF232646.toInt())
    val r = Color.red(raw); val g = Color.green(raw); val b = Color.blue(raw)
    val transparency = runCatching { Core.cfg.glassTransparency }.getOrDefault(38).coerceIn(0, 70)
    val base = (1f - transparency / 100f).coerceIn(.40f, 1f)
    fun blend(v: Int, target: Int, f: Float) = (v + (target - v) * f).toInt().coerceIn(0, 255)
    fun tint(dark: Float): Int = Color.rgb(blend(r, 0, dark), blend(g, 0, dark), blend(b, 0, dark))
    fun tinted(alpha: Float, color: Int) = Color.argb((alpha.coerceIn(0f, 1f) * 255).toInt(), Color.red(color), Color.green(color), Color.blue(color))
    val colors = if (soft)
        intArrayOf(tinted(base + .14f, tint(0f)), tinted(base + .08f, tint(.10f)), tinted(base + .02f, tint(.32f)))
    else
        intArrayOf(tinted(base * .95f, tint(0f)), tinted(base * .92f, tint(.10f)), tinted(base * .88f, tint(.32f)))
    return GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
        cornerRadius = dp(context, cornerDp).toFloat()
        setStroke(dp(context, 1).coerceAtLeast(1), Color.argb(if (soft) 0x44 else 0x38, 255, 255, 255))
    }
}

/** A sample line styled exactly like the player's subtitles, over a dark cinematic frame. */
private fun subtitlePreview(context: Context): View {
    val cfg = Core.cfg
    fun dp(v: Int) = dp(context, v)
    val sizes = floatArrayOf(16f, 19f, 23f, 27f, 31f)
    val sample = TextView(context).apply {
        text = tr("I'll be there in a minute.", "Θα είμαι εκεί σε ένα λεπτό.")
        textSize = sizes[cfg.subSize.coerceIn(0, 4)]
        setTextColor(runCatching { Color.parseColor(cfg.subColor) }.getOrDefault(Color.WHITE))
        gravity = Gravity.CENTER
        setPadding(dp(8), dp(2), dp(8), dp(2))
        when (cfg.subBackground) { "solid" -> setBackgroundColor(Color.BLACK); "semi" -> setBackgroundColor(0x99000000.toInt()); else -> background = null }
        when (cfg.subOutline) { "outline" -> setShadowLayer(4f, 0f, 0f, Color.BLACK); "shadow" -> setShadowLayer(3f, 2f, 2f, Color.BLACK); else -> setShadowLayer(0f, 0f, 0f, 0) }
    }
    return FrameLayout(context).apply {
        setPadding(dp(12), dp(4), dp(12), dp(12))
        addView(FrameLayout(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF3B2A40.toInt(), 0xFF1A2438.toInt(), 0xFF0C1220.toInt())).apply { cornerRadius = dp(16).toFloat() }
            addView(sample, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(18) })
        }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(150)))
    }
}

internal fun showSubtitleAppearance(context: Context, changed: () -> Unit) {
    val cfg = Core.cfg
    data class Choice(val title: String, val key: String, val labels: Array<String>, val values: List<Any>, val selected: Any)
    val choices = listOf(
        Choice("Size", "subSize", arrayOf("Small", "Medium", "Large", "Extra large", "Largest"), (0..4).toList(), cfg.subSize),
        Choice("Text color", "subColor", arrayOf("White", "Yellow", "Cyan", "Green", "Magenta"),
            listOf("#FFFFFF", "#FFFF00", "#00FFFF", "#00FF00", "#FF00FF"), cfg.subColor.uppercase()),
        Choice("Background", "subBackground", arrayOf("None", "Semi-transparent", "Black"), listOf("none", "semi", "solid"), cfg.subBackground),
        Choice("Outline", "subOutline", arrayOf("None", "Shadow", "Outline"), listOf("none", "shadow", "outline"), cfg.subOutline)
    )
    fun current(c: Choice) = c.values.indexOf(c.selected).takeIf { it >= 0 }?.let { el(c.labels[it]) }
    showSubtitleMenu(context, choices.map { choice ->
        choice.title to {
            // Each choice reopens the appearance menu, so the preview shows the result straight away.
            showSubtitleMenu(context, choice.labels.mapIndexed { index, label -> label to {
                cfg.update(JSONObject().put(choice.key, choice.values[index]))
                changed()
                showSubtitleAppearance(context, changed)
            } }, choice.title, selected = choice.values.indexOf(choice.selected), header = subtitlePreview(context))
        }
    } + ("Reset appearance" to {
        cfg.update(JSONObject().put("subSize", 1).put("subColor", "#FFFFFF").put("subBackground", "semi").put("subOutline", "shadow"))
        changed()
        showSubtitleAppearance(context, changed)
    }), "Subtitle appearance", details = choices.map(::current) + tr("Medium, white, semi-transparent, shadow", "Μεσαίο, λευκό, ημιδιαφανές, σκιά"),
        header = subtitlePreview(context))
}

internal const val PLAYER_ACCENT = 0xFF8B6CFF.toInt()
internal const val PLAYER_ACCENT_DIM = 0x668B6CFF
internal const val PLAYER_ACCENT_LIGHT = 0xFFC2B0FF.toInt()

/** Pill-shaped text button, used for floating actions (Skip intro, Next episode, Play on TV). */
internal fun playerControl(context: Context, label: String, action: () -> Unit): Button {
    fun dp(n: Int) = (n * context.resources.displayMetrics.density).toInt()
    fun surface(fill: Int, stroke: Int, width: Int = 1) = GradientDrawable().apply {
        cornerRadius = dp(24).toFloat()
        setColor(fill)
        setStroke(dp(width).coerceAtLeast(1), stroke)
    }
    val shape = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), surface(0xE6DADAE6.toInt(), Color.WHITE))
        addState(intArrayOf(android.R.attr.state_focused), surface(Color.WHITE, Color.WHITE, 2))
        addState(intArrayOf(), surface(0xAD191A2E.toInt(), 0x59FFFFFF))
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
        setTextColor(ColorStateList(arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf(android.R.attr.state_pressed), intArrayOf()),
            intArrayOf(0xFF0B0B10.toInt(), 0xFF0B0B10.toInt(), 0xFFF5F8FF.toInt())))
        background = shape
        setOnClickListener { action() }
    }
}

/**
 * Player screen shared by Media3, mpv and VLC: a dark gradient at the top with Back, the title, the episode
 * and the clock; a dark gradient at the bottom with elapsed time, the progress bar and the remaining time, then a row of
 * round icon buttons. The players keep their own logic and only fill in the slots.
 */
internal class PlayerOverlay(private val activity: Activity, onBack: () -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private fun dp(n: Int) = (n * activity.resources.displayMetrics.density).toInt()

    val header = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), dp(8), dp(16), dp(10))
        background = glassPanelDrawable(activity, 24)
    }
    val bottom = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(12), dp(16), dp(10))
        background = glassPanelDrawable(activity, 24)
    }
    val title = TextView(activity).apply {
        setTextColor(Color.WHITE); textSize = 19f; typeface = Typeface.DEFAULT_BOLD
        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
    }
    val subtitle = TextView(activity).apply {
        setTextColor(0xCCFFFFFF.toInt()); textSize = 13f
        maxLines = 1; ellipsize = TextUtils.TruncateAt.END; visibility = View.GONE
    }
    /** Room on the top bar for Cast controls and similar extras. */
    val extras = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
    private val playerName = TextView(activity).apply {
        setTextColor(0x99FFFFFF.toInt()); textSize = 12f; setPadding(dp(12), 0, dp(12), 0)
    }
    private val clock = TextView(activity).apply { setTextColor(Color.WHITE); textSize = 17f; typeface = Typeface.DEFAULT_BOLD }
    val elapsed = TextView(activity).apply { setTextColor(Color.WHITE); textSize = 13f; minWidth = dp(56); gravity = Gravity.START }
    val total = TextView(activity).apply { setTextColor(0xCCFFFFFF.toInt()); textSize = 13f; minWidth = dp(56); gravity = Gravity.END }
    private val timeline = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
    /** Left group: rewind, play/pause, forward, next. Right group: streams, subtitles, audio, settings, picture-in-picture. */
    val left = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
    val right = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
    private val clockTick = object : Runnable {
        override fun run() { updateClock(); heartbeat(); handler.postDelayed(this, 15_000) }
    }

    init {
        StreamStats.launchedAt = android.os.SystemClock.elapsedRealtime()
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
        val controls = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, 0) }
        controls.addView(left)
        controls.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
        controls.addView(right)
        bottom.addView(controls, LinearLayout.LayoutParams(-1, -2))
        header.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { handler.removeCallbacks(clockTick); clockTick.run() }
            override fun onViewDetachedFromWindow(v: View) {
                handler.removeCallbacks(clockTick)
                StreamStats.end()
                if (started) report("stopped", force = true)
            }
        })
    }

    fun setTitles(main: String, second: String = "") {
        title.text = main
        subtitle.text = second
        subtitle.visibility = if (second.isBlank()) View.GONE else View.VISIBLE
    }

    fun setPlayer(name: String) { playerName.text = name }

    /** Puts the player's own progress bar between the elapsed and the total time, styled in the app's colours. */
    fun attachSeekBar(bar: SeekBar) {
        bar.progressTintList = ColorStateList.valueOf(PLAYER_ACCENT)
        bar.thumbTintList = ColorStateList.valueOf(Color.WHITE)
        bar.progressBackgroundTintList = ColorStateList.valueOf(0x66FFFFFF)
        bar.secondaryProgressTintList = ColorStateList.valueOf(0x99FFFFFF.toInt())
        timeline.addView(bar, 1, LinearLayout.LayoutParams(0, -2, 1f))
        timeline.addView(total)
    }

    /** Loading circle while the stream opens or buffers. */
    private val spinner = android.widget.ProgressBar(activity).apply {
        isIndeterminate = true
        indeterminateTintList = ColorStateList.valueOf(PLAYER_ACCENT)
        visibility = View.GONE
    }
    fun loading(on: Boolean) {
        spinner.visibility = if (on) View.VISIBLE else View.GONE
        if (on) StreamStats.buffering()
        if (started && on != buffering) { buffering = on; report(currentState()) }
    }

    fun addTo(root: FrameLayout) {
        root.addView(spinner, FrameLayout.LayoutParams(dp(72), dp(72), Gravity.CENTER))
        root.addView(header, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { setMargins(dp(16), dp(14), dp(16), 0) })
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(dp(16), 0, dp(16), dp(14)) })
        saver.attach(root)
    }

    /** 6.8: covers a video left paused for a few minutes. Players pass every key and touch to it first. */
    val saver = PlayerScreenSaver(activity, paused = { started && !reportedPlaying && !buffering },
        progress = { progressProvider?.invoke() ?: (-1L to -1L) }).also { s -> s.titleName = { title.text.toString() } }

    /** Called when the controls appear or hide, so players can lift subtitles above them. */
    var onVisibility: ((Boolean) -> Unit)? = null
    /** Lets separate Play and Pause keys know the current state. */
    var isPaused: (() -> Boolean)? = null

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
                addState(intArrayOf(android.R.attr.state_pressed), circle(0x4DFFFFFF, 0x66FFFFFF))
                addState(intArrayOf(android.R.attr.state_focused), circle(0xF2FFFFFF.toInt(), 0))
                addState(intArrayOf(), circle(0x1FFFFFFF, 0x33FFFFFF))
            }
            imageTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()), intArrayOf(0xFF0B0B10.toInt(), Color.WHITE))
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(size, size).apply { marginEnd = dp(6) }
            setOnClickListener { action() }
        }
    }

    // ---------------------------------------------------------------- Home Assistant reporting
    /** The episode or movie on screen, for Home Assistant events. */
    var mediaId = ""
    /** "downloaded" or "online". */
    var source = ""
    var playerKind = ""
    var subtitles: () -> String = { "Unknown" }
    /** Current position and duration in ms, read when an event is sent. */
    var progressProvider: (() -> Pair<Long, Long>)? = null
    /** Video height in pixels (1080, 2160…), 0 when unknown. */
    var resolutionProvider: (() -> Int)? = null
    private var reportedPlaying = false
    private var started = false
    private var buffering = false
    private var lastHeartbeat = 0L

    private fun report(state: String, force: Boolean = false) {
        if (mediaId.isEmpty()) return
        runCatching {
            val p = U.parseId(mediaId)
            val (pos, dur) = progressProvider?.invoke() ?: (-1L to -1L)
            val line = subtitle.text?.toString().orEmpty()
            val data = JSONObject().put("state", state).put("id", mediaId).put("imdb_id", p.imdbId)
                .put("media_type", if (p.isEpisode) "episode" else "movie")
                .put("title", title.text.toString()).put("episode", line)
                .put("episode_title", line.substringAfter(" · ", "").trim())
                .put("source", source).put("player", playerKind).put("subtitles", subtitles())
            if (p.isEpisode) data.put("season", p.season).put("episode_number", p.episode)
            if (pos >= 0) data.put("position", pos / 1000)
            if (dur > 0) data.put("duration", dur / 1000).put("progress", (pos.coerceAtLeast(0) * 1000 / dur) / 10.0)
            resolutionProvider?.invoke()?.takeIf { it > 0 }?.let { data.put("resolution", "${it}p") }
            HomeAssistant.playback(data, force)
            lastHeartbeat = SystemClock.elapsedRealtime()
        }
    }

    private fun currentState() = if (buffering) "buffering" else if (reportedPlaying) "playing" else "paused"

    /** Called about every 15 s: refresh active sessions including pause, so Home Assistant sees the position move. */
    private fun heartbeat() {
        if (started && SystemClock.elapsedRealtime() - lastHeartbeat >= 15_000) report(currentState(), force = true)
    }

    fun setPlaying(button: ImageButton, playing: Boolean) {
        if (playing) started = true
        val changed = playing != reportedPlaying
        reportedPlaying = playing
        saver.playing(playing)
        if (started && changed) report(currentState())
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
            // Home Assistant's Android TV integration and some remotes send separate Play, Pause and Stop keys.
            KeyEvent.KEYCODE_MEDIA_PLAY -> { if (isPaused?.invoke() == true) togglePause(); return true }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { if (isPaused?.invoke() == false) togglePause(); return true }
            KeyEvent.KEYCODE_MEDIA_STOP -> { activity.finish(); return true }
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

/** Greek for the players' menus, buttons and messages; unknown text (track names, titles) passes through. */
private val EL_PLAYER = mapOf(
    "Set up AIOStreams, then press Install at the end. AtlasMedia saves the link by itself." to "Ρυθμίστε το AIOStreams και πατήστε Install στο τέλος. Το AtlasMedia αποθηκεύει μόνο του τον σύνδεσμο.",
    "AIOStreams link saved. Your stream rules apply to its results." to "Ο σύνδεσμος AIOStreams αποθηκεύτηκε. Οι κανόνες ροών σας ισχύουν στα αποτελέσματά του.",
    "Enter the https address of an AIOStreams instance." to "Πληκτρολογήστε τη διεύθυνση https μιας υπηρεσίας AIOStreams.",
    "This link could not be saved." to "Ο σύνδεσμος δεν αποθηκεύτηκε.",
    "Close" to "Κλείσιμο", "Cancel" to "Άκυρο", "Done" to "Τέλος", "Try again" to "Δοκιμάστε ξανά", "Playback" to "Αναπαραγωγή",
    "Playback speed" to "Ταχύτητα αναπαραγωγής", "Picture fit" to "Προσαρμογή εικόνας", "Switch player" to "Αλλαγή προγράμματος αναπαραγωγής",
    "Subtitle timing" to "Χρονισμός υποτίτλων", "Choose another stream" to "Επιλογή άλλης ροής", "Choose a stream" to "Επιλογή ροής",
    "Subtitles" to "Υπότιτλοι", "Audio" to "Ήχος", "Off" to "Ανενεργοί", "Subtitle appearance" to "Εμφάνιση υποτίτλων", "Appearance" to "Εμφάνιση",
    "Size" to "Μέγεθος", "Subtitle size" to "Μέγεθος υποτίτλων", "Text color" to "Χρώμα κειμένου", "Background" to "Φόντο", "Outline" to "Περίγραμμα", "Reset appearance" to "Επαναφορά εμφάνισης",
    "Small" to "Μικρό", "Medium" to "Μεσαίο", "Large" to "Μεγάλο", "Extra large" to "Πολύ μεγάλο", "Largest" to "Μέγιστο",
    "White" to "Λευκό", "Yellow" to "Κίτρινο", "Cyan" to "Κυανό", "Green" to "Πράσινο", "Magenta" to "Ματζέντα", "None" to "Κανένα",
    "Semi-transparent" to "Ημιδιαφανές", "Black" to "Μαύρο", "Shadow" to "Σκιά", "Later +0.5 s" to "Αργότερα +0,5 δ", "Earlier −0.5 s" to "Νωρίτερα −0,5 δ",
    "Online subtitles" to "Διαδικτυακοί υπότιτλοι", "Looking for subtitles…" to "Αναζήτηση υποτίτλων…",
    "Find subtitles" to "Εύρεση υποτίτλων", "Translate a source subtitle" to "Μετάφραση υποτίτλου πηγής",
    "AI translation" to "Μετάφραση AI", "Use saved translation" to "Χρήση αποθηκευμένης μετάφρασης", "Translate again" to "Επανάληψη μετάφρασης",
    "File match" to "Αντιστοιχεί στο αρχείο", "Refresh" to "Ανανέωση", "Subtitle unavailable" to "Ο υπότιτλος δεν είναι διαθέσιμος",
    "Choose another" to "Επιλογή άλλου", "Back" to "Πίσω", "Subtitles inside the video" to "Ενσωματωμένοι υπότιτλοι", "Track" to "Κομμάτι", "Forced" to "Αναγκαστικοί",
    "Sync subtitles with video" to "Συγχρονισμός υποτίτλων με το βίντεο",
    "Getting ready" to "Προετοιμασία", "Play now" to "Αναπαραγωγή τώρα",
    "continues while you watch" to "συνεχίζεται όσο βλέπετε", "Continues while you watch" to "Συνεχίζεται όσο βλέπετε",
    "recap" to "περίληψη", "intro" to "εισαγωγή",
    "made for this exact file" to "φτιαγμένοι για αυτό ακριβώς το αρχείο", "made for this release" to "φτιαγμένοι για αυτή την έκδοση",
    "fitted to a subtitle made for this release" to "προσαρμοσμένοι σε υπότιτλο αυτής της έκδοσης",
    "translated from the subtitles built into the video" to "μετάφραση των ενσωματωμένων υποτίτλων",
    "translated from a subtitle made for this release" to "μετάφραση υποτίτλου αυτής της έκδοσης",
    "Built-in subtitles" to "Ενσωματωμένοι υπότιτλοι",
    "Sync automatically" to "Αυτόματος συγχρονισμός", "Adjust delay manually" to "Χειροκίνητη ρύθμιση καθυστέρησης",
    "Opening titles" to "Τίτλοι αρχής", "Opening titles detected" to "Εντοπίστηκαν τίτλοι αρχής",
    "Skip automatically" to "Αυτόματη παράλειψη", "Show Skip intro button" to "Εμφάνιση παράλειψης εισαγωγής",
    "No subtitles found" to "Δεν βρέθηκαν υπότιτλοι", "Subtitle selected" to "Επιλέχθηκε υπότιτλος", "Open with" to "Άνοιγμα με",
    "External player" to "Εξωτερικό πρόγραμμα", "Use Media3" to "Χρήση Media3", "Fit" to "Προσαρμογή", "Fill" to "Γέμισμα", "Zoom" to "Μεγέθυνση", "Stretch" to "Τέντωμα",
    "Sync subtitles with the sound" to "Συγχρονισμός υποτίτλων με τον ήχο", "Choose online subtitles" to "Επιλογή διαδικτυακών υποτίτλων",
    "Play without online subtitles" to "Αναπαραγωγή χωρίς υπότιτλο πρόσθετου", "Not downloaded" to "Δεν έχει ληφθεί",
    "This video is unavailable." to "Το βίντεο δεν είναι διαθέσιμο.", "No playable audio tracks found" to "Δεν βρέθηκαν κομμάτια ήχου",
    "Choose a subtitle file first" to "Επιλέξτε πρώτα αρχείο υποτίτλων", "Start playing first, in a part with dialogue" to "Ξεκινήστε την αναπαραγωγή σε σημείο με διάλογο",
    "Listening for about 90 s — keep watching, don't skip" to "Ακρόαση για περίπου 90 δ — συνεχίστε, μην προχωράτε",
    "Listening to the dialogue, usually about 2 minutes. Keep watching, don't skip" to "Ακρόαση των διαλόγων, συνήθως περίπου 2 λεπτά. Συνεχίστε, μην προχωράτε",
    "Listening to the dialogue, usually about 2 minutes. Keep watching" to "Ακρόαση των διαλόγων, συνήθως περίπου 2 λεπτά. Συνεχίστε την προβολή",
    "Subtitles are already in time" to "Οι υπότιτλοι είναι ήδη συγχρονισμένοι", "Skip intro" to "Παράλειψη εισαγωγής", "Skip recap" to "Παράλειψη ανακεφαλαίωσης",
    "Skip credits" to "Παράλειψη τίτλων τέλους", "Next episode" to "Επόμενο επεισόδιο", "Play on TV" to "Αναπαραγωγή στην TV",
    "mpv couldn't play this video" to "Το mpv δεν μπόρεσε να παίξει το βίντεο", "VLC couldn't play this video" to "Το VLC δεν μπόρεσε να παίξει το βίντεο",
    "This stream needs the built-in player" to "Αυτή η ροή χρειάζεται το ενσωματωμένο πρόγραμμα",
    "mpv is unavailable on this device. Try Media3." to "Το mpv δεν είναι διαθέσιμο σε αυτή τη συσκευή. Δοκιμάστε Media3.",
    "VLC is unavailable on this device. Try Media3." to "Το VLC δεν είναι διαθέσιμο σε αυτή τη συσκευή. Δοκιμάστε Media3.",
)

/** "Next episode", with a countdown in the last seconds when Auto-Play is on (Settings → Player → next episode popup). */
internal fun nextLabel(leftMs: Long): String {
    val popup = Core.cfg.nextPopup
    val s = ((leftMs + 999) / 1000).toInt()
    return if (Core.cfg.autoplayNext && popup > 0 && leftMs in 0..popup * 1000L) tr("Next episode in $s s", "Επόμενο επεισόδιο σε $s δ") else el("Next episode")
}

internal fun el(en: String): String = if (Core.cfg.uiLanguage == "el") EL_PLAYER[en] ?: en else en
internal fun elAll(items: Array<out CharSequence>): Array<CharSequence> = Array(items.size) { el(items[it].toString()) }
