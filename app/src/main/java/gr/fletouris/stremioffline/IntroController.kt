package gr.fletouris.stremioffline

import android.os.SystemClock

/**
 * Drives the opening skip for one player screen. The screen supplies the position, a seek, and a button;
 * call [load] for each episode and [tick] a couple of times a second while it plays.
 * Mode "auto" skips once per playback with a short "Undo"; "button" shows "Skip intro" during the opening.
 */
class IntroController(
    private val position: () -> Long,
    private val duration: () -> Long,
    private val seek: (Long) -> Unit,
    private val show: (label: String, focus: Boolean, action: () -> Unit) -> Unit,
    private val hide: () -> Unit,
    private val live: (() -> IntroDetector.Print?)? = null, // what the player has heard so far (null when it can't listen)
) {
    @Volatile private var seg: IntroSkip.Seg? = null
    @Volatile private var generation = 0
    private var id = ""
    private var refreshed = false
    private var liveBusy = false
    private var lastLive = 0L
    private var persistedId = ""
    private var done = false
    private var undoUntil = 0L
    private var state = 0 // 0 nothing shown, 1 "Skip intro", 2 "Skipped · Undo"

    fun load(id: String) {
        val g = ++generation
        this.id = id; refreshed = false
        seg = null; done = false; undoUntil = 0; reset()
        if (Core.cfg.introSkip == "off" || !U.parseId(id).isEpisode) return
        Thread {
            val s = runCatching { Core.intros.known(id) ?: Core.intros.lookupOnline(id) }.getOrNull()
            if (g == generation) seg = s
        }.start()
    }

    /** No timestamps yet: listen to the opening as it plays and compare it with earlier episodes, skipping once it is recognised. */
    private fun liveCheck(ready: Boolean) {
        val l = live ?: return
        if (seg != null || !ready || liveBusy || id.isEmpty() || Core.cfg.introSkip == "off") return
        val now = SystemClock.elapsedRealtime()
        val pos = position()
        if (now - lastLive < 5_000 || pos < 15_000 || pos > IntroDetector.WINDOW_MS) return
        lastLive = now; liveBusy = true
        val g = generation; val cur = id
        Thread {
            try {
                val snap = l()
                if (snap != null && snap.bits.size >= 100) Core.intros.liveMatch(cur, snap)?.let { if (g == generation) seg = it }
            } catch (_: Throwable) {
            } finally { liveBusy = false }
        }.apply { priority = Thread.MIN_PRIORITY }.start()
    }

    /** Keep what was heard (so the next episode can be recognised) and learn from it if the opening has passed. */
    fun persist() {
        val l = live ?: return
        val cur = id
        if (cur.isEmpty() || persistedId == cur || Core.cfg.introSkip == "off") return
        persistedId = cur
        val snap = l() ?: return
        Thread { runCatching { Core.intros.saveLivePrint(cur, snap); Core.intros.liveMatch(cur, snap) } }.apply { priority = Thread.MIN_PRIORITY }.start()
    }

    private fun reset() { if (state != 0) { state = 0; hide() } }

    fun tick(ready: Boolean) {
        val len = duration()
        if (!refreshed && len > 0 && id.isNotEmpty() && Core.cfg.introSkip != "off") {
            // the video's length is known now: let the online database pick the matching cut
            refreshed = true
            val g = generation; val cur = id
            Thread { val r = runCatching { Core.intros.refreshOnline(cur, len) }.getOrNull(); if (g == generation && r != null) seg = r }.start()
        }
        liveCheck(ready)
        val s = seg ?: return
        val mode = Core.cfg.introSkip
        if (mode == "off" || !ready) { reset(); return }
        val pos = position()
        val now = SystemClock.elapsedRealtime()
        if (state == 2 && now > undoUntil) reset()
        val inside = pos >= s.start - 300 && pos < s.end - 1500
        if (inside && !done) {
            if (mode == "auto") {
                done = true; seek(s.end); state = 2; undoUntil = now + 7000
                show("Skipped opening · Undo", false) { seek(s.start); reset() }
            } else if (state != 1) {
                state = 1
                show("Skip intro", true) { done = true; seek(s.end); reset() }
            }
        } else if (state == 1 && !inside) reset()
    }
}
