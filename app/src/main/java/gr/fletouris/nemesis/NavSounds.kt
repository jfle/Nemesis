package gr.fletouris.nemesis

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool

/**
 * The two soft remote-navigation tones of the interface: a short "tock" when focus moves to another item and a
 * gentle rising chime when OK/Enter opens it. Both are tiny synthesised WAVs in res/raw, played through SoundPool on
 * the sonification stream so they stay short, quiet and independent of media playback.
 */
internal object NavSounds {
    private var pool: SoundPool? = null
    private var moveId = 0
    private var enterId = 0

    @Synchronized fun prepare(context: Context) {
        if (pool != null) return
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val p = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(attrs).build()
        moveId = p.load(context.applicationContext, R.raw.nav_move, 1)
        enterId = p.load(context.applicationContext, R.raw.nav_enter, 1)
        pool = p
    }

    @Synchronized fun play(kind: String) {
        val p = pool ?: return
        val id = if (kind == "enter") enterId else moveId
        if (id == 0) return
        runCatching { p.play(id, 1f, 1f, 1, 0, 1f) }
    }

    @Synchronized fun release() {
        runCatching { pool?.release() }
        pool = null
        moveId = 0
        enterId = 0
    }
}
