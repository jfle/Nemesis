package gr.fletouris.stremioffline

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import java.util.Locale

/**
 * Remote-control seeking shared by all players. Presses that arrive close together are added up and applied as one seek,
 * and an on-screen readout shows where the seek will land, so the remote never feels like it is guessing.
 */
internal class RemoteSeek(
    context: Context, parent: FrameLayout,
    private val position: () -> Long, private val duration: () -> Long, private val commit: (Long) -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private var pending: Long? = null
    private var delta = 0L
    private val label = TextView(context).apply {
        setTextColor(Color.WHITE)
        textSize = 26f
        gravity = Gravity.CENTER
        setPadding(40, 20, 40, 20)
        setBackgroundColor(0xCC171420.toInt())
        visibility = View.GONE
    }
    private val hide = Runnable { label.visibility = View.GONE }
    private val fire = Runnable {
        val target = pending ?: return@Runnable
        pending = null
        delta = 0
        commit(target)
        handler.postDelayed(hide, 900)
    }

    init { parent.addView(label, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)) }

    fun press(offset: Long) {
        val length = duration()
        val base = pending ?: position()
        val target = (base + offset).coerceIn(0L, if (length > 0) length else Long.MAX_VALUE)
        delta += target - base
        pending = target
        handler.removeCallbacks(hide)
        handler.removeCallbacks(fire)
        val moved = Math.abs(delta) / 1000
        label.text = (if (delta >= 0) "▶▶  " else "◀◀  ") + clock(target) + (if (length > 0) " / " + clock(length) else "") +
            "   (" + (if (delta >= 0) "+" else "−") + moved + " s)"
        label.visibility = View.VISIBLE
        handler.postDelayed(fire, 350)
    }

    fun close() { handler.removeCallbacksAndMessages(null) }

    private fun clock(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60)
        else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
    }
}