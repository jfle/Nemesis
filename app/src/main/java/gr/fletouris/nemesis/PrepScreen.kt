package gr.fletouris.nemesis

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/**
 * 6.11: the checklist shown over a paused, already loaded video while everything that used to change after the
 * picture appeared is settled first: the stream, the audio language, the TV's refresh rate, the subtitles (found,
 * translated or built in), their timing, and the recap/intro. Each line is ticked as it completes; the video starts
 * when every line is settled, or when the viewer presses "Play now". Lines that keep working after the start (a
 * timing check against the dialogue, the rest of a translation) say so instead of holding playback back.
 * 6.16: restyled as the same liquid-glass panel as the player overlays and menus.
 */
internal class PrepScreen(private val activity: Activity, title: String, onPlayNow: () -> Unit) {
    enum class State { WAITING, RUNNING, DONE, LATER, SKIPPED, FAILED }

    private class Row(val view: LinearLayout, val mark: TextView, val spinner: ProgressBar, val detail: TextView) {
        var state = State.WAITING
        var since = 0L
    }

    private fun dp(n: Int) = (n * activity.resources.displayMetrics.density).toInt()
    private val rows = LinkedHashMap<String, Row>()
    private val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val shownAt = SystemClock.elapsedRealtime()
    val playNow = playerControl(activity, el("Play now")) { onPlayNow() }

    val root: FrameLayout = FrameLayout(activity).apply {
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(
            0xB8060711.toInt(), 0x990A0C1A.toInt(), 0xCC06070F.toInt()))
        isClickable = true // touches don't reach the player underneath
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(30), dp(24), dp(30), dp(22))
            background = glassPanelDrawable(activity, 28, soft = true)
            elevation = dp(18).toFloat()
            addView(TextView(activity).apply {
                text = el("Getting ready")
                setTextColor(PLAYER_ACCENT_LIGHT); textSize = 12f; typeface = Typeface.DEFAULT_BOLD
                letterSpacing = 0.14f
            })
            addView(TextView(activity).apply {
                text = title
                setTextColor(Color.WHITE); textSize = 22f; typeface = Typeface.DEFAULT_BOLD
                maxLines = 2; ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(6), 0, dp(16))
            })
            addView(list)
            addView(LinearLayout(activity).apply {
                gravity = Gravity.END
                setPadding(0, dp(18), 0, 0)
                addView(playNow)
            }, LinearLayout.LayoutParams(-1, -2))
        }
        val width = (activity.resources.displayMetrics.widthPixels - dp(48)).coerceAtLeast(dp(280))
        addView(card, FrameLayout.LayoutParams(dp(600).coerceAtMost(width), -2, Gravity.CENTER))
    }

    /** Adds a line (waiting) in the order the lines are added. */
    fun step(key: String, label: String) {
        if (key in rows) return
        val mark = TextView(activity).apply {
            textSize = 15f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        }
        val spinner = ProgressBar(activity, null, android.R.attr.progressBarStyleSmall).apply {
            isIndeterminate = true; visibility = View.GONE
            indeterminateTintList = ColorStateList.valueOf(PLAYER_ACCENT)
        }
        val holder = FrameLayout(activity).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x1FFFFFFF); setStroke(dp(1).coerceAtLeast(1), 0x33FFFFFF)
            }
            addView(mark, FrameLayout.LayoutParams(-1, -1))
            addView(spinner, FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
        }
        val name = TextView(activity).apply { text = label; setTextColor(Color.WHITE); textSize = 16f }
        val detail = TextView(activity).apply {
            setTextColor(0xFFAAB2CA.toInt()); textSize = 13f; maxLines = 2; ellipsize = TextUtils.TruncateAt.END; visibility = View.GONE
        }
        val texts = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
            addView(name); addView(detail)
        }
        val line = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(7), 0, dp(7))
            addView(holder, LinearLayout.LayoutParams(dp(26), dp(26)))
            addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        }
        list.addView(line)
        rows[key] = Row(line, mark, spinner, detail).also { paint(it) }
    }

    fun has(key: String) = key in rows
    fun state(key: String): State? = rows[key]?.state
    /** How long (ms) the line has been in its current state. */
    fun age(key: String): Long = rows[key]?.let { SystemClock.elapsedRealtime() - it.since } ?: 0L
    val shownFor get() = SystemClock.elapsedRealtime() - shownAt

    fun running(key: String, detail: String? = null) = set(key, State.RUNNING, detail)
    fun done(key: String, detail: String? = null) = set(key, State.DONE, detail)
    /** Carries on after the video starts. */
    fun later(key: String, detail: String) = set(key, State.LATER, detail)
    fun skipped(key: String, detail: String? = null) = set(key, State.SKIPPED, detail)
    fun failed(key: String, detail: String) = set(key, State.FAILED, detail)

    /** True when no line is waiting or running. */
    val settled get() = rows.values.none { it.state == State.WAITING || it.state == State.RUNNING }

    /** Lines still open become "continues while you watch". */
    fun settleRest() {
        for ((key, row) in rows) if (row.state == State.WAITING || row.state == State.RUNNING)
            set(key, State.LATER, row.detail.text?.toString()?.takeIf { it.isNotBlank() && row.state == State.RUNNING }
                ?.let { "$it \u00b7 " + el("continues while you watch") } ?: el("Continues while you watch"))
    }

    fun summary(): Map<String, String> = rows.mapValues { (_, r) -> r.state.name.lowercase() + (r.detail.text?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "") }

    private fun set(key: String, state: State, detail: String?) {
        val row = rows[key] ?: return
        if (row.state != state) row.since = SystemClock.elapsedRealtime()
        row.state = state
        if (detail != null) row.detail.text = detail
        paint(row)
    }

    private fun paint(row: Row) {
        row.spinner.visibility = if (row.state == State.RUNNING) View.VISIBLE else View.GONE
        row.mark.visibility = if (row.state == State.RUNNING) View.GONE else View.VISIBLE
        val (glyph, color) = when (row.state) {
            State.WAITING -> "\u2022" to 0x73FFFFFF.toInt()
            State.RUNNING -> "" to Color.WHITE
            State.DONE -> "\u2713" to 0xFF58D68D.toInt()
            State.LATER -> "\u2026" to 0xFF8BD3FF.toInt()
            State.SKIPPED -> "\u2013" to 0x99FFFFFF.toInt()
            State.FAILED -> "!" to 0xFFFFC861.toInt()
        }
        row.mark.text = glyph; row.mark.setTextColor(color)
        row.detail.visibility = if (row.detail.text.isNullOrBlank()) View.GONE else View.VISIBLE
        row.view.alpha = if (row.state == State.WAITING) 0.62f else 1f
    }

    fun show(parent: ViewGroup) {
        if (root.parent == null) parent.addView(root, FrameLayout.LayoutParams(-1, -1))
        playNow.requestFocus()
    }

    fun dismiss() {
        (root.parent as? ViewGroup)?.removeView(root)
    }

    val visible get() = root.parent != null
}
