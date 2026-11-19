package gr.fletouris.stremioffline

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.text.Html
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import androidx.appcompat.app.AlertDialog
import androidx.media3.common.Tracks
import androidx.media3.common.text.Cue as MCue
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView

/** Native ExoPlayer: plays MKV/HEVC/AC3 etc., Greek subtitles on by default, resume + next episode. */
@SuppressLint("UnsafeOptInUsageError")
class PlayerActivity : AppCompatActivity() {
    private var player: ExoPlayer? = null
    private lateinit var view: PlayerView
    private lateinit var nextBtn: Button
    private lateinit var titleView: TextView
    private val handler = Handler(Looper.getMainLooper())
    private var id = ""
    private var nextId: String? = null
    private lateinit var ccBtn: Button

    // Our own subtitle rendering (so timing can be nudged live and the best synced file is used)
    private var local: Library.Local? = null
    private var subChoice: String? = null          // file name, "off" or "builtin"
    private var subOffset = 0L                      // ms; + = subtitles later
    private var cues: List<Cue> = emptyList()
    private var shownKey = ""
    private var syncRec: org.json.JSONObject? = null
    private val subTicker = object : Runnable {
        override fun run() { renderCues(); handler.postDelayed(this, 100) }
    }

    private val ticker = object : Runnable {
        override fun run() {
            save()
            player?.let { p ->
                val left = p.duration - p.currentPosition
                nextBtn.visibility = if (nextId != null && p.duration > 0 && left in 0..40_000) android.view.View.VISIBLE else android.view.View.GONE
            }
            handler.postDelayed(this, 5000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Core.init(this)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        view = PlayerView(this).apply {
            setShowSubtitleButton(false)
            setShowNextButton(false); setShowPreviousButton(false)
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setControllerAutoShow(true)
            controllerShowTimeoutMs = 3500
        }
        root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        titleView = TextView(this).apply {
            setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f); typeface = Typeface.DEFAULT_BOLD
            setPadding(48, 36, 48, 36); setShadowLayer(6f, 0f, 0f, Color.BLACK)
        }
        root.addView(titleView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START))
        nextBtn = Button(this).apply {
            text = "▶  Next episode"; setTextColor(Color.BLACK); setBackgroundColor(Color.WHITE); isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); setPadding(48, 24, 48, 24); visibility = android.view.View.GONE
            setOnClickListener { playNext() }
        }
        root.addView(nextBtn, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, 64, 220) })
        ccBtn = Button(this).apply {
            text = "CC  Subtitles"; setTextColor(Color.WHITE); isAllCaps = false; setBackgroundColor(0x99000000.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f); setPadding(40, 20, 40, 20)
            setOnClickListener { subtitleDialog() }
        }
        root.addView(ccBtn, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply { setMargins(0, 28, 40, 0) })
        setContentView(root)
        view.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v -> titleView.visibility = v; ccBtn.visibility = v })
        view.subtitleView?.apply {
            setStyle(CaptionStyleCompat(Color.WHITE, 0x80000000.toInt(), Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW, Color.BLACK, null))
            setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * 1.15f)
        }
        start(intent.getStringExtra("id") ?: "")
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); save(); release(); start(intent.getStringExtra("id") ?: "") }

    private fun start(newId: String) {
        id = newId
        val local = Core.library.find(id)
        if (local == null) { Toast.makeText(this, "Not downloaded", Toast.LENGTH_SHORT).show(); finish(); return }
        val p = U.parseId(id)
        val title = Core.library.title(p.imdbId)
        val ep = if (p.isEpisode) title?.episodes?.get("${p.season}:${p.episode}") else null
        titleView.text = buildString {
            append(title?.info?.optString("name") ?: "")
            if (ep != null) { append(" · ${U.epCode(ep.season, ep.episode)}"); if (ep.title.isNotEmpty()) append(" · ${ep.title}") }
        }
        nextId = if (p.isEpisode && title != null) {
            val eps = title.episodes.values.sortedWith(compareBy({ it.season }, { it.episode }))
            val i = eps.indexOfFirst { it.season == p.season && it.episode == p.episode }
            eps.getOrNull(i + 1)?.let { "${p.imdbId}:${it.season}:${it.episode}" }
        } else null

        this.local = local
        syncRec = Core.library.syncInfo(local.video)?.optJSONObject("files")
        val pref = Core.progress.get(id)
        subOffset = pref?.optLong("subOffset", 0) ?: 0
        val want = pref?.str("sub")
        subChoice = when {
            want == "off" || want == "builtin" -> want
            want != null && local.subs.any { it.file.name == want } -> want
            else -> local.subs.firstOrNull()?.file?.name ?: "builtin"
        }
        loadCues()
        val item = MediaItem.Builder().setUri(Uri.fromFile(local.video)).build()
        val prefLang = U.lang2(Core.cfg.subtitleLangs.firstOrNull() ?: "ell")
        val renderers = DefaultRenderersFactory(this).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER).setEnableDecoderFallback(true)
        player = ExoPlayer.Builder(this, renderers).build().also { pl ->
            pl.trackSelectionParameters = pl.trackSelectionParameters.buildUpon().setPreferredTextLanguage(prefLang).setSelectUndeterminedTextLanguage(true)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, subChoice != "builtin").build()
            view.player = pl
            pl.setMediaItem(item)
            Core.progress.get(id)?.let { pr ->
                val pos = pr.optDouble("pos", 0.0); val dur = pr.optDouble("dur", 0.0)
                if (pos > 30 && !pr.optBoolean("finished") && (dur <= 0 || pos < dur - 20)) pl.seekTo((pos * 1000).toLong())
            }
            pl.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) { save(); if (nextId != null) playNext() else finish() } }
                override fun onPlayerError(error: PlaybackException) {
                    Toast.makeText(this@PlayerActivity, "Can't play this file: ${error.errorCodeName}", Toast.LENGTH_LONG).show()
                }
            })
            pl.prepare(); pl.playWhenReady = true
        }
        handler.removeCallbacks(ticker); handler.postDelayed(ticker, 5000)
        handler.removeCallbacks(subTicker); handler.post(subTicker)
    }

    /* ---------------- subtitles ---------------- */

    private fun loadCues() {
        val f = local?.subs?.firstOrNull { it.file.name == subChoice }?.file
        cues = if (f == null) emptyList() else runCatching { SubText.parse(f.readText()) }.getOrDefault(emptyList())
        shownKey = "-"
    }

    private fun spanned(t: String): CharSequence {
        val clean = t.replace(Regex("""\{\\[^}]*\}"""), "").trim()
        val html = clean.replace("&", "&amp;").replace(Regex("<(?!/?(i|b|u|font)\\b)"), "&lt;").replace("\n", "<br>")
        return Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY)
    }

    private fun renderCues() {
        val p = player ?: return
        val sv = view.subtitleView ?: return
        if (subChoice == "builtin") return
        val t = p.currentPosition - subOffset
        // last cue starting at or before t, then look back for overlapping ones
        var lo = 0; var hi = cues.size
        while (lo < hi) { val m = (lo + hi) ushr 1; if (cues[m].start <= t) lo = m + 1 else hi = m }
        val active = ArrayList<Cue>()
        var i = lo - 1
        while (i >= 0 && i >= lo - 8) { val c = cues[i]; if (c.end > t) active.add(0, c); i-- }
        val key = active.joinToString("|") { "${it.start}" }
        if (key == shownKey) return
        shownKey = key
        sv.setCues(active.map { MCue.Builder().setText(spanned(it.text)).build() })
    }

    private fun subLabel(s: Library.Sub, i: Int, same: Int): String {
        val lang = if (s.lang == "ell") "Ελληνικά" else U.LANG_NAMES[s.lang] ?: s.lang
        return lang + (if (same > 1) " ${i + 1}" else "")
    }

    private fun applyChoice(choice: String?) {
        val builtin = choice == "builtin"
        subChoice = choice
        player?.let { it.trackSelectionParameters = it.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !builtin).build() }
        if (!builtin) view.subtitleView?.setCues(emptyList())
        loadCues(); renderCues(); savePref()
    }

    private fun savePref() { val cur = id; val c = subChoice; val o = subOffset; Thread { runCatching { Core.progress.setSubPref(cur, c, o) } }.start() }

    private fun hasBuiltinText(): Boolean = player?.currentTracks?.groups?.any { it.type == C.TRACK_TYPE_TEXT } == true

    private fun subtitleDialog() {
        val l = local ?: return
        val pad = (16 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad * 3 / 2, pad, pad * 3 / 2, 0) }
        val group = RadioGroup(this)
        val ids = HashMap<Int, String>()
        fun add(label: String, sub: String?, value: String) {
            val rb = RadioButton(this).apply {
                id = View.generateViewId()
                text = if (sub.isNullOrEmpty()) label else Html.fromHtml("$label<br><small><font color='#9a9a9a'>${Html.escapeHtml(sub)}</font></small>", Html.FROM_HTML_MODE_LEGACY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f); setPadding(pad / 2, pad / 3, 0, pad / 3)
            }
            ids[rb.id] = value; group.addView(rb)
            if (value == subChoice) rb.isChecked = true
        }
        val byLang = l.subs.groupBy { it.lang }
        l.subs.forEach { s ->
            val same = byLang[s.lang]?.size ?: 1
            val idx = byLang[s.lang]?.indexOf(s) ?: 0
            val o = syncRec?.optJSONObject(s.file.name)
            add(subLabel(s, idx, same), SubSyncer.badge(o) ?: "Timing not checked yet", s.file.name)
        }
        if (hasBuiltinText()) add("Subtitles inside the video", null, "builtin")
        add("Off", null, "off")
        box.addView(group)

        val offsetLabel = TextView(this).apply { setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f); gravity = Gravity.CENTER; minWidth = pad * 6 }
        fun showOffset() { offsetLabel.text = if (subOffset == 0L) "In time" else "%+.1f s".format(subOffset / 1000.0).replace("-", "−") }
        showOffset()
        val title = TextView(this).apply {
            text = "Timing  ·  − earlier   + later"; setTextColor(0xFF9A9A9A.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); setPadding(0, pad, 0, pad / 3)
        }
        box.addView(title)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun step(label: String, d: Long) = Button(this).apply {
            text = label; isAllCaps = false; setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setOnClickListener { subOffset = if (d == 0L) 0 else subOffset + d; showOffset(); shownKey = "-"; renderCues(); savePref() }
        }
        row.addView(step("−0.5 s", -500)); row.addView(offsetLabel); row.addView(step("+0.5 s", 500)); row.addView(step("Reset", 0))
        box.addView(row)

        group.setOnCheckedChangeListener { _, checked -> ids[checked]?.let { applyChoice(it) } }
        AlertDialog.Builder(this).setTitle("Subtitles").setView(box).setPositiveButton("Done", null).show()
    }

    private fun playNext() { val n = nextId ?: return; save(); release(); start(n) }

    private fun save() {
        val p = player ?: return
        if (p.duration <= 0) return
        val pos = p.currentPosition / 1000.0; val dur = p.duration / 1000.0
        val cur = id
        Thread { runCatching { Core.progress.set(cur, pos, dur) } }.start()
    }

    private fun release() { handler.removeCallbacks(ticker); handler.removeCallbacks(subTicker); player?.release(); player = null }

    override fun onPause() { super.onPause(); save(); reportToStremio(); player?.pause() }

    /** Resume point → Stremio account (so Stremio's Continue Watching matches what you watched offline). */
    private fun reportToStremio() {
        val p = player ?: return
        if (p.duration <= 0) return
        val cur = id; val pos = p.currentPosition; val dur = p.duration
        if (pos.toDouble() / dur > 0.92) return // finished → markWatched handles it
        Thread { runCatching { Core.history.reportPosition(cur, pos, dur) } }.start()
    }
    override fun onDestroy() { save(); release(); super.onDestroy() }
}
