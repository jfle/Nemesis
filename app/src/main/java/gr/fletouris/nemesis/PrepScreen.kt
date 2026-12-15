package gr.fletouris.nemesis

import android.app.Activity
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
        setBackgroundColor(0xCC000000.toInt())
        isClickable = true // touches don't reach the player underneath
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), dp(22), dp(28), dp(20))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat(); setColor(0xF0101018.toInt()); setStroke(dp(1).coerceAtLeast(1), 0x33FFFFFF)
            }
            addView(TextView(activity).apply {
                text = el("Getting ready")
                setTextColor(0xB3FFFFFF.toInt()); textSize = 13f; typeface = Typeface.DEFAULT_BOLD; letterSpacing = 0.08f
            })
            addView(TextView(activity).apply {
                text = title
                setTextColor(Color.WHITE); textSize = 20f; typeface = Typeface.DEFAULT_BOLD
                maxLines = 2; ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(2), 0, dp(14))
            })
            addView(list)
            addView(LinearLayout(activity).apply {
                gravity = Gravity.END
                setPadding(0, dp(16), 0, 0)
                addView(playNow)
            }, LinearLayout.LayoutParams(-1, -2))
        }
        addView(card, FrameLayout.LayoutParams(dp(560).coerceAtMost(activity.resources.displayMetrics.widthPixels - dp(32)), -2, Gravity.CENTER))
    }

    /** Adds a line (waiting) in the order the lines are added. */
    fun step(key: String, label: String) {
        if (key in rows) return
        val mark = TextView(activity).apply {
            textSize = 16f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        }
        val spinner = ProgressBar(activity, null, android.R.attr.progressBarStyleSmall).apply {
            isIndeterminate = true; visibility = View.GONE
        }
        val holder = FrameLayout(activity).apply {
            addView(mark, FrameLayout.LayoutParams(-1, -1))
            addView(spinner, FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
        }
        val name = TextView(activity).apply { text = label; setTextColor(Color.WHITE); textSize = 16f }
        val detail = TextView(activity).apply {
            setTextColor(0xA6FFFFFF.toInt()); textSize = 13f; maxLines = 2; ellipsize = TextUtils.TruncateAt.END; visibility = View.GONE
        }
        val texts = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
            addView(name); addView(detail)
        }
        val line = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(7), 0, dp(7))
            addView(holder, LinearLayout.LayoutParams(dp(24), dp(24)))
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
                ?.let { "$it · " + el("continues while you watch") } ?: el("Continues while you watch"))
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
            State.WAITING -> "○" to 0x66FFFFFF
            State.RUNNING -> "" to Color.WHITE
            State.DONE -> "✓" to 0xFF4ADE80.toInt()
            State.LATER -> "◔" to 0xFF7DD3FC.toInt()
            State.SKIPPED -> "–" to 0x80FFFFFF.toInt()
            State.FAILED -> "!" to 0xFFFBBF24.toInt()
        }
        row.mark.text = glyph; row.mark.setTextColor(color)
        row.detail.visibility = if (row.detail.text.isNullOrBlank()) View.GONE else View.VISIBLE
        row.view.alpha = if (row.state == State.WAITING) 0.6f else 1f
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
