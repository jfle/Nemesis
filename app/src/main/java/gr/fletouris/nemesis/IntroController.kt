package gr.fletouris.nemesis

import android.os.SystemClock
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

/**
 * Drives the recap and opening skip for one player screen. The screen supplies the position, a seek, and a button;
 * call [load] for each episode and [tick] a couple of times a second while it plays.
 * Mode "auto" skips each part once per playback with a short "Undo"; "button" shows "Skip recap" / "Skip intro".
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
    @Volatile private var recap: IntroSkip.Seg? = null
    @Volatile private var credits = 0L
    @Volatile private var generation = 0
    private var id = ""
    @Volatile private var refreshed = false
    private var refreshTries = 0
    private var nextRefresh = 0L
    private var liveBusy = false
    private var lastLive = 0L
    private var persistedId = ""
    private val done = mutableSetOf<String>()
    private var undoUntil = 0L
    private var state = 0 // 0 nothing shown, 1 "Skip …" button, 2 "Skipped … · Undo"
    private var shown = ""

    /** Where the end credits start in this episode (0 = not known): the player offers "Next episode" from there. */
    fun creditsStart(): Long = credits

    /** True once the first online lookup for this episode has answered (or none is needed). */
    @Volatile var lookedUp = false; private set

    /** What will be skipped in this episode, for the player's preparation checklist (6.11), or null if nothing. */
    fun plan(): String? {
        val parts = listOfNotNull(recap?.let { el("recap") }, seg?.let { el("intro") })
        if (parts.isEmpty()) return null
        val what = parts.joinToString(if (Core.cfg.uiLanguage == "el") " και " else " and ")
        return if (Core.cfg.introSkip == "auto") tr("Will skip the $what automatically", "Θα παραλειφθεί αυτόματα: $what")
            else tr("A Skip button will be shown for the $what", "Θα εμφανιστεί κουμπί παράλειψης: $what")
    }

    /**
     * 6.11: before the first frame plays, start after a recap or intro that begins where playback starts, so it is
     * never shown and then jumped over. Returns the new start, or null to start at [from].
     */
    fun startAfter(from: Long, length: Long): Long? {
        if (Core.cfg.introSkip != "auto") return null
        var at = from
        for ((kind, s) in listOf("recap" to recap, "opening" to seg)) {
            if (s == null || kind in done || s.end >= length) continue
            if (at >= s.start - 2_000 && at < s.end - 1_500) { done += kind; at = s.end }
        }
        return at.takeIf { it != from }
    }

    fun load(id: String) {
        generation++
        this.id = id
        refreshed = !U.parseId(id).isEpisode; refreshTries = 0; nextRefresh = 0; lastLive = 0
        lookedUp = refreshed || Core.cfg.introSkip == "off"
        seg = null; recap = null; credits = 0; done.clear(); undoUntil = 0; reset()
        if (Core.cfg.introSkip != "off" && !refreshed) pull(id, Core.intros.known(id))
    }

    fun showOpeningOptions(activity: AppCompatActivity) {
        val modes = listOf("auto", "button", "off")
        val labels = arrayOf(el("Skip automatically"), el("Show Skip intro button"), el("Off"))
        val title = if (seg == null) el("Opening titles") else el("Opening titles detected")
        val dialog = GlassAlertDialog.Builder(activity).setTitle(title)
            .setSingleChoiceItems(labels, modes.indexOf(Core.cfg.introSkip)) { popup, index ->
                val changed = modes[index] != Core.cfg.introSkip
                Core.cfg.update(JSONObject().put("introSkip", modes[index]))
                if (changed) load(id)
                popup.dismiss()
            }.setNegativeButton(el("Close"), null)
        val opening = seg
        if (opening != null && inSegment(opening, position(), duration())) {
            dialog.setNeutralButton(el("Skip intro")) { _, _ ->
                if (inSegment(opening, position(), duration())) { done += "opening"; seek(opening.end); reset() }
            }
        }
        dialog.show()
    }

    /** Takes what is stored for this episode (the lookups write there) into the live state. */
    private fun pull(cur: String, found: IntroSkip.Seg?) {
        if (found != null) seg = found
        recap = Core.intros.recap(cur)
        credits = Core.intros.creditsStart(cur)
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

    private fun reset() { if (state != 0) { state = 0; shown = ""; hide() } }

    fun tick(ready: Boolean) {
        val len = duration()
        if (!refreshed && len > 0 && id.isNotEmpty() && Core.cfg.introSkip != "off" && SystemClock.elapsedRealtime() >= nextRefresh) {
            // the video's length is known now: let the online database pick the matching cut
            refreshed = true
            val g = generation; val cur = id
            Thread {
                val r = runCatching { Core.intros.refreshOnline(cur, len) }.getOrNull()
                if (g == generation) {
                    pull(cur, r)
                    lookedUp = true
                    if (!Core.intros.lastReachable && refreshTries < 3) { refreshTries++; nextRefresh = SystemClock.elapsedRealtime() + 20_000; refreshed = false } // a slow or failed lookup: ask again
                }
            }.start()
        }
        liveCheck(ready)
        val mode = Core.cfg.introSkip
        if (mode == "off" || !ready) { reset(); return }
        val pos = position()
        val now = SystemClock.elapsedRealtime()
        if (state == 2 && now > undoUntil) reset()
        var active: Pair<String, IntroSkip.Seg>? = null
        for ((kind, s) in listOf("recap" to recap, "opening" to seg)) {
            if (s != null && inSegment(s, pos, len)) { active = kind to s; break }
        }
        if (active == null) { if (state == 1) reset(); return }
        val (kind, s) = active
        if (kind in done) return
        if (mode == "auto") {
            done += kind; seek(s.end); state = 2; shown = kind; undoUntil = now + 7000
            android.util.Log.d("IntroSkip", "$id: auto-skip $kind ${pos / 1000}s -> ${s.end / 1000}s (${s.src})")
            show(if (Core.cfg.uiLanguage == "el") "Παραλείφθηκε · Αναίρεση" else "Skipped $kind · Undo", false) { seek(s.start); reset() }
        } else if (state != 1 || shown != kind) {
            state = 1; shown = kind
            show(if (kind == "recap") "Skip recap" else "Skip intro", true) { done += kind; seek(s.end); reset() }
        }
    }

    companion object {
        const val MENU_LABEL = "Opening titles"

        internal fun inSegment(seg: IntroSkip.Seg, position: Long, length: Long): Boolean =
            length > 0 && seg.end < length && position >= seg.start - 300 && position < seg.end - 1500
    }
}
