package gr.fletouris.stremioffline

/**
 * Whether a player screen (Media3, VLC or mpv) is open. Background work that can wait — Silero speech detection for
 * subtitle timing — runs on one throttled thread while it is, so playback stays smooth on the 2 GB TV boxes.
 */
object Playing {
    private val open = java.util.concurrent.atomic.AtomicInteger()
    val now: Boolean get() = open.get() > 0
    fun started() { open.incrementAndGet() }
    fun stopped() { if (open.decrementAndGet() < 0) open.set(0) }
}
