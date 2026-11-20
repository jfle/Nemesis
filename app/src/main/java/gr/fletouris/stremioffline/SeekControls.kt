package gr.fletouris.stremioffline

import android.view.KeyEvent

internal object SeekControls {
    val stepMs: Long get() = Core.cfg.seekSeconds * 1000L

    fun offset(event: KeyEvent, directional: Boolean = false): Long? {
        val direction = when (event.keyCode) {
            KeyEvent.KEYCODE_MEDIA_REWIND -> -1
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> 1
            KeyEvent.KEYCODE_DPAD_LEFT -> if (directional) -1 else return null
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (directional) 1 else return null
            else -> return null
        }
        val factor = if (!Core.cfg.progressiveSeek) 1 else when {
            event.repeatCount >= 12 -> 5
            event.repeatCount >= 6 -> 3
            event.repeatCount >= 3 -> 2
            else -> 1
        }
        return stepMs * direction * factor
    }
}
