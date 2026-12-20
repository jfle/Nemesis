package gr.fletouris.nemesis

import android.content.pm.ActivityInfo
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageButton
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.jdtech.mpv.MPVLib
import java.io.File
import java.util.Locale

/** mpv engine (libmpv). Shares the resume store, intro/recap skip, online recovery and subtitle add-ons with the other players. */
class MpvPlayerActivity : AppCompatActivity() {
    private class Track(val id: Int, val type: String, val lang: String, val title: String, val selected: Boolean, val file: File?, val forced: Boolean) {
        val label: String get() {
            val language = lang.takeIf(String::isNotBlank)?.let(::subtitleLanguage)
            if (title.isBlank()) return language ?: "Track $id"
            return if (language == null || title.startsWith(language, ignoreCase = true)) title else "$title · $language"
        }
    }

    private var id = ""
    private var key: String? = null
    private val onlinePlayback by lazy { OnlinePlayback(this, "mpv") }
    private val subSync by lazy {
        StreamSubSync(this, StreamSubSync.extractorListener(id, key) { duration }, { lastPosition }, { loaded && !paused && duration > 0 && subDelayMs == 0L }, "mpv") { shift ->
            subDelayMs = shift
            if (mpvReady && !destroyed) m.setPropertyDouble("sub-delay", shift / 1000.0)
        }
    }
    private var nextButton: Button? = null
    private var introButton: Button? = null
    private var introAction: (() -> Unit)? = null
    private lateinit var introCtl: IntroController
    private var onlineSubtitles: OnlineSubtitlePicker? = null
    private var casting: CastPlayback? = null
    private var selectedAddonSubtitle: File? = null
    private var selectedAddonLanguage: String? = null
    private lateinit var play: ImageButton
    private lateinit var ui: PlayerOverlay
    private lateinit var progress: SeekBar
    private lateinit var elapsed: TextView
    private lateinit var chrome: LinearLayout
    private lateinit var header: LinearLayout
    private val handler = Handler(Looper.getMainLooper())
    private val preferences by lazy { getSharedPreferences("player_appearance", MODE_PRIVATE) }
    private val speeds = doubleArrayOf(.75, 1.0, 1.25, 1.5, 2.0)

    private var mpv: MPVLib? = null
    private val m: MPVLib get() = mpv!!
    private var mpvReady = false
    private var started = false
    private var destroyed = false
    private var loaded = false
    private var paused = false
    private var seekable = false
    private var inPip = false
    private var pipRequested = false
    private var seeking = false
    private var lastPosition = 0L
    private var duration = 0L
    private var resume = 0L
    private var ended = false
    private var savedAt = 0L
    private var subDelayMs = 0L
    private var pendingSubtitle: Pair<File, Subtitles.OnlineTrack>? = null
    private var onlineKey: String? = null
    private var renewed = false
    private var online: org.json.JSONObject? = null
    private var local: Library.Local? = null

    private val observer = object : MPVLib.EventObserver {
        override fun eventProperty(property: String) {}
        override fun eventProperty(property: String, value: Long) {}
        override fun eventProperty(property: String, value: Double) {}
        override fun eventProperty(property: String, value: String) {}
        override fun eventProperty(property: String, value: Boolean) {
            handler.post {
                when (property) {
                    "pause" -> { paused = value; if (::play.isInitialized) ui.setPlaying(play, !value) }
                    "seekable" -> seekable = value
                    "paused-for-cache" -> if (::ui.isInitialized) ui.loading(value)
                }
            }
        }
        override fun event(eventId: Int) {
            handler.post {
                if (destroyed) return@post
                when (eventId) {
                    MPVLib.MpvEvent.MPV_EVENT_START_FILE -> { loaded = false; if (::ui.isInitialized) ui.loading(true); timing("start-file") }
                    MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED -> { timing("file-loaded"); onLoaded() }
                    MPVLib.MpvEvent.MPV_EVENT_PLAYBACK_RESTART -> {
                        timing("playing"); if (::ui.isInitialized) ui.loading(false)
                        // After the first frame, seeks with the remote are exact again.
                        if (mpvReady) runCatching { m.setPropertyString("hr-seek", "default") }
                    }
                    MPVLib.MpvEvent.MPV_EVENT_END_FILE -> onEnd()
                }
            }
        }
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (destroyed) return
            if (mpvReady && loaded) {
                num("duration")?.let { if (it > 0) duration = (it * 1000).toLong() }
                if (!ended) num("time-pos")?.let { if (it >= 0) lastPosition = (it * 1000).toLong() }
            }
            if (!seeking && duration > 0) progress.progress = (lastPosition * 1000 / duration).toInt().coerceIn(0, 1000)
            progress.isEnabled = duration > 0 && seekable
            showTime(lastPosition)
            introCtl.tick(duration > 0 && loaded && !paused)
            nextButton?.visibility = if (duration > 0 && ((duration - lastPosition) in 0..40_000 || introCtl.creditsStart().let { it > 0 && lastPosition >= it })) android.view.View.VISIBLE else android.view.View.GONE
            nextButton?.text = nextLabel(duration - lastPosition)
            if (loaded && !paused && android.os.SystemClock.elapsedRealtime() - savedAt >= 5000) save(false)
            if (mpvReady && loaded && !paused && android.os.SystemClock.elapsedRealtime() - statsAt >= 20_000) logStats()
            handler.postDelayed(this, 500)
        }
    }

    private val createdAt = android.os.SystemClock.elapsedRealtime()
    private fun timing(stage: String) = android.util.Log.i("NemesisTiming", "mpv $stage ${android.os.SystemClock.elapsedRealtime() - createdAt} ms")

    private fun num(name: String): Double? = try { m.getPropertyDouble(name) } catch (_: Throwable) { null }
    private fun str(name: String): String? = try { m.getPropertyString(name) } catch (_: Throwable) { null }

    /** Smoothness counters every 20 s in the log ("NemesisMpv"): dropped, late and mistimed frames, sync mode, display rate. */
    private var statsAt = 0L
    private fun logStats() {
        statsAt = android.os.SystemClock.elapsedRealtime()
        android.util.Log.i("NemesisMpv", "pos=${lastPosition / 1000}s drop=${str("frame-drop-count")} decdrop=${str("decoder-frame-drop-count")} " +
            "delayed=${str("vo-delayed-frame-count")} mistimed=${str("mistimed-frame-count")} sync=${str("video-sync")} " +
            "display-fps=${str("display-fps")} est=${str("estimated-display-fps")} vfps=${str("estimated-vf-fps")} avsync=${str("avsync")}")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Playing.started()
        super.onCreate(savedInstanceState)
        Core.init(this)
        id = intent.getStringExtra("id").orEmpty()
        key = intent.getStringExtra("candidate")
        online = PlaybackLauncher.candidate(id, key)
        onlineKey = key
        renewed = intent.getBooleanExtra("renewed", false)
        local = if (key == null) Core.library.find(id) else null
        if (local == null && online == null) {
            Toast.makeText(this, el("This video is unavailable."), Toast.LENGTH_LONG).show()
            finish()
            return
        }
        onlineSubtitles = online?.let { OnlineSubtitlePicker(this, it) } ?: local?.let { OnlineSubtitlePicker(this, id, it) }
        onlineSubtitles?.playbackPosition = { lastPosition }
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val surface = SurfaceView(this)
        root.addView(surface, FrameLayout.LayoutParams(-1, -1))
        val parsed = U.parseId(id)
        val title = Core.library.title(parsed.imdbId)?.info?.optString("name").orEmpty()
        val episode = if (parsed.isEpisode) U.epCode(parsed.season!!, parsed.episode!!) else ""
        val episodeInfo = if (parsed.isEpisode) Core.library.title(parsed.imdbId)?.episodes?.get("${parsed.season}:${parsed.episode}") else null
        ui = PlayerOverlay(this) { finish() }
        PlayerRemote.attach(this, { seek(it) })
        ui.mediaId = id
        ui.source = if (onlineKey == null) "downloaded" else "online"
        ui.playerKind = "mpv"
        ui.subtitles = {
            val track = runCatching { if (mpvReady) mpv?.getPropertyInt("sid") else null }.getOrNull()
            if (track == null || track < 0) "Off"
            else (selectedAddonLanguage ?: "Track $track") + " ($subDelayMs ms)"
        }
        ui.progressProvider = { lastPosition to duration }
        ui.resolutionProvider = { if (mpvReady) runCatching { m.getPropertyInt("height") ?: 0 }.getOrDefault(0) else 0 }
        ui.setTitles(title.ifBlank { tr("Online playback", "Online αναπαραγωγή") }, listOf(episode, episodeInfo?.title.orEmpty()).filter { it.isNotBlank() }.joinToString(" · "))
        ui.setPlayer("mpv")
        header = ui.header
        if (title.isBlank()) ui.loadOnlineTitles(id)
        val castControls = ui.extras
        val url = online?.str("url")?.takeIf { PlaybackLauncher.headers(online).isEmpty() }
        casting = CastPlayback(this, url, local?.video, { title.ifBlank { "AtlasMedia Player" } }, { lastPosition }, {
            selectedAddonSubtitle?.let { CastPlayback.Caption(it, selectedAddonLanguage ?: "und", subDelayMs) }
                ?: local?.subs?.firstOrNull()?.let { CastPlayback.Caption(it.file, it.lang) }
        }, { setPause(true) }).also { it.attach(castControls, ::button) }

        chrome = ui.bottom
        ui.left.addView(ui.icon(R.drawable.ic_player_rewind, "−${Core.cfg.seekSeconds}s") { seek(lastPosition - SeekControls.stepMs) })
        play = ui.icon(R.drawable.ic_player_pause, tr("Pause", "Παύση"), big = true) { togglePause() }
        ui.left.addView(play)
        ui.left.addView(ui.icon(R.drawable.ic_player_forward, "+${Core.cfg.seekSeconds}s") { seek(lastPosition + SeekControls.stepMs) })
        if (onlineKey != null && OnlinePlayback.isEpisode(id)) ui.left.addView(ui.icon(R.drawable.ic_player_next, tr("Next episode", "Επόμενο επεισόδιο")) {
            save(false); onlinePlayback.next(id, onlineKey!!, ended = false)
        })
        progress = SeekBar(this).apply {
            // Remote: Left/Right seek while the bar is hidden; when it is shown they move between the buttons.
            isFocusable = false
            max = 1000
            contentDescription = "Playback position"
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(bar: SeekBar) { seeking = true }
                override fun onStopTrackingTouch(bar: SeekBar) { seeking = false; seek(duration * bar.progress / 1000) }
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    if (seeking) showTime(duration * value / 1000) else seek(duration * value / 1000)
                }
            })
        }
        ui.attachSeekBar(progress)
        elapsed = ui.elapsed
        ui.right.addView(ui.icon(R.drawable.ic_player_subtitles, tr("Subtitles", "Υπότιτλοι")) { tracks(false) })
        ui.right.addView(ui.icon(R.drawable.ic_player_audio, tr("Audio", "Ήχος")) { tracks(true) })
        ui.right.addView(ui.icon(R.drawable.ic_player_settings, tr("Playback", "Αναπαραγωγή")) { playbackMenu() })
        if (packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) ui.right.addView(ui.icon(R.drawable.ic_player_pip, tr("Picture in picture", "Εικόνα σε εικόνα")) { enterPip() })
        ui.addTo(root)
        ui.saver.titleId = { id }
        ui.saver.resume = { togglePause() }
        if (onlineKey != null && OnlinePlayback.isEpisode(id)) {
            nextButton = button(tr("Next episode", "Επόμενο επεισόδιο")) {
                save(false)
                onlinePlayback.next(id, onlineKey!!, ended = false)
            }.also { next ->
                next.visibility = android.view.View.GONE
                root.addView(next, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { bottomMargin = dp(150); marginEnd = dp(8) })
            }
        }
        introButton = button(tr("Skip intro", "Παράλειψη εισαγωγής")) { introAction?.invoke() }.also { b ->
            b.visibility = android.view.View.GONE
            root.addView(b, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { bottomMargin = dp(150); marginStart = dp(8) })
        }
        introCtl = IntroController({ lastPosition }, { duration }, { target -> seek(target) },
            { label, focus, action -> introAction = action; introButton?.text = el(label); introButton?.visibility = if (inPip) android.view.View.GONE else android.view.View.VISIBLE; if (focus) introButton?.requestFocus() },
            { introButton?.visibility = android.view.View.GONE })
        remoteSeek = RemoteSeek(this, root, { lastPosition }, { duration }) { seek(it) }
        surface.setOnClickListener {
            if (chrome.visibility == android.view.View.VISIBLE) { handler.removeCallbacks(hideChrome); hideChrome.run() } else showChrome()


        }
        setContentView(root)
        handler.postDelayed(hideChrome, 6000)

        val requested = intent.getLongExtra("resumeAt", -1)
        if (requested >= 0) resume = requested
        else resume = Resume.startMs(id)
        lastPosition = resume
        showTime(0)
        try {
            initMpv()
        } catch (_: Throwable) {
            if (!PlaybackLauncher.fallback(this, "mpv", id, key, resume)) {
                Toast.makeText(this, el("mpv is unavailable on this device. Try Media3."), Toast.LENGTH_LONG).show()
                finish()
            }
            return
        }
        surface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                if (destroyed) return
                m.attachSurface(holder.surface)
                m.setOptionString("force-window", "yes")
                m.setPropertyString("vo", "gpu")
                if (!started) { started = true; startPlayback() }
            }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                if (!destroyed) m.setPropertyString("android-surface-size", "${width}x$height")
            }
            override fun surfaceDestroyed(holder: SurfaceHolder) {
                if (destroyed) return
                m.setPropertyString("vo", "null")
                m.setOptionString("force-window", "no")
                m.detachSurface()
            }
        })
    }

    /** Settings > Player > Subtitles (size, colour, background, outline), the same in all three players. */
    private fun applySubtitleStyle() {
        val c = Core.cfg
        // Before start these are options; while playing they are properties, so a change shows at once.
        val m = object { fun setOptionString(k: String, v: String) { if (mpvReady) runCatching { this@MpvPlayerActivity.m.setPropertyString(k, v) } else this@MpvPlayerActivity.m.setOptionString(k, v) } }
        m.setOptionString("sub-scale", "%.2f".format(Locale.ROOT, 0.6f * Config.SUB_SCALES[c.subSize.coerceIn(0, 4)] / 1.15f))
        m.setOptionString("sub-color", c.subColor)
        when (c.subBackground) {
            "none" -> m.setOptionString("sub-border-style", "outline-and-shadow")
            else -> { m.setOptionString("sub-border-style", "background-box"); m.setOptionString("sub-back-color", if (c.subBackground == "solid") "#FF000000" else "#99000000") }
        }
        m.setOptionString("sub-border-color", "#000000"); m.setOptionString("sub-shadow-color", "#000000")
        when (c.subOutline) {
            "none" -> { m.setOptionString("sub-border-size", "0"); m.setOptionString("sub-shadow-offset", "0") }
            "outline" -> { m.setOptionString("sub-border-size", "3"); m.setOptionString("sub-shadow-offset", "0") }
            else -> { m.setOptionString("sub-border-size", "1.5"); m.setOptionString("sub-shadow-offset", "2") }
        }
    }

    private fun initMpv() {
        mpv = MPVLib.create(applicationContext)
        m.setOptionString("vo", "gpu")
        m.setOptionString("gpu-context", "android")
        m.setOptionString("opengl-es", "yes")
        // mpv-android defaults: direct MediaCodec first — frames go to the GPU with
        // no copy (AImageReader) — then the copying path, then software.
        m.setOptionString("hwdec", "mediacodec,mediacodec-copy,no")
        m.setOptionString("hwdec-codecs", "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1")
        m.setOptionString("profile", "fast")
        // 5.4.8: keep mpv on its audio clock, as 4.2 did. Forcing video-sync=display-resample relies on Android's
        // display refresh estimate, which on some Xiaomi/Amlogic boxes reports 23.976 Hz while actually presenting
        // at 23.3-23.8 Hz; mpv then mistimes frames and audio, especially on the first 20 s of a 4K stream.
        m.setOptionString("video-sync", "audio")
        m.setOptionString("ao", "audiotrack,opensles")
        m.setOptionString("audio-buffer", "0.5")
        if (Core.cfg.passthrough) m.setOptionString("audio-spdif", "ac3,eac3,dts,dts-hd,truehd")
        m.setOptionString("keep-open", "yes")
        m.setOptionString("cache", "yes")
        // Low-memory TV boxes (Mi Box S 2nd gen, 2 GB): a smaller cache leaves room for the decoder, and late
        // frames are dropped at the output instead of stalling the whole pipeline.
        val lowEnd = DeviceProbe.lowMemory(this)
        m.setOptionString("demuxer-max-bytes", if (lowEnd) "32MiB" else "64MiB")
        m.setOptionString("demuxer-max-back-bytes", if (lowEnd) "8MiB" else "32MiB")
        if (lowEnd) m.setOptionString("framedrop", "vo")
        m.setOptionString("alang", AudioLanguages.allowed(Core.cfg.audioLanguage).joinToString(","))
        m.setOptionString("slang", Core.cfg.subtitleLangs.joinToString(","))
        m.setOptionString("sub-auto", "no")
        applySubtitleStyle()
        prepareFonts()
        caBundle()?.let { m.setOptionString("tls-ca-file", it.absolutePath) }
        val extra = mutableListOf<String>()
        for ((name, value) in PlaybackLauncher.headers(online)) {
            when (name.lowercase(Locale.ROOT)) {
                "user-agent" -> m.setOptionString("user-agent", value)
                "referer" -> m.setOptionString("referrer", value)
                else -> extra += "$name: $value"
            }
        }
        if (extra.isNotEmpty()) m.setOptionString("http-header-fields", extra.joinToString(","))
        if (resume > 0) {
            m.setOptionString("start", "%.3f".format(Locale.ROOT, resume / 1000.0))
            // Resume at the nearest keyframe: an exact seek decodes several seconds of video before the first frame.
            m.setOptionString("hr-seek", "no")
        }
        // Open streams faster: probe less before starting (the stream info comes from the container anyway).
        m.setOptionString("demuxer-lavf-analyzeduration", "1")
        m.setOptionString("demuxer-lavf-probesize", "1000000")
        m.init()
        m.addObserver(observer)
        m.observeProperty("pause", 3)    // MPV_FORMAT_FLAG
        m.observeProperty("seekable", 3)
        m.observeProperty("paused-for-cache", 3)
        mpvReady = true
    }

    /** libass needs a font with Greek glyphs: hand it one of the system fonts. */
    private fun prepareFonts() {
        try {
            val dir = File(filesDir, "mpvfonts").apply { mkdirs() }
            val target = File(dir, "font.ttf")
            if (!target.exists()) {
                val source = File("/system/fonts").listFiles { f -> f.name.startsWith("Roboto") && f.name.endsWith(".ttf") }?.minByOrNull { it.name.length }
                    ?: File("/system/fonts").listFiles { f -> f.name.endsWith(".ttf") && f.name.startsWith("NotoSans") }?.firstOrNull()
                source?.copyTo(target, overwrite = true)
            }
            if (target.exists()) {
                m.setOptionString("sub-fonts-dir", dir.absolutePath)
                m.setOptionString("osd-fonts-dir", dir.absolutePath)
                m.setOptionString("sub-font", "Roboto")
            }
        } catch (_: Exception) {}
    }

    /** ffmpeg inside libmpv wants a single PEM bundle; build it once from the system trust store. */
    private fun caBundle(): File? {
        return try {
            val out = File(filesDir, "mpv-cacert.pem")
            if (out.length() > 10_000) return out
            val dirs = listOf("/apex/com.android.conscrypt/cacerts", "/system/etc/security/cacerts").map(::File).filter { it.isDirectory }
            val files = dirs.firstOrNull()?.listFiles()?.filter { it.isFile } ?: return null
            out.bufferedWriter().use { w ->
                for (f in files) {
                    val text = f.readText()
                    val start = text.indexOf("-----BEGIN CERTIFICATE-----")
                    if (start >= 0) w.write(text.substring(start).trim() + "\n")
                }
            }
            out.takeIf { it.length() > 10_000 }
        } catch (_: Exception) { null }
    }

    private fun startPlayback() {
        val path = local?.video?.absolutePath ?: online!!.getString("url")
        m.command(arrayOf("loadfile", path))
        handler.post(ticker)
        introCtl.load(id)
    }

    private fun onLoaded() {
        loaded = true
        local?.subs?.forEachIndexed { i, subtitle ->
            m.command(arrayOf("sub-add", subtitle.file.absolutePath, if (i == 0) "select" else "auto",
                subtitleLanguage(subtitle.lang) + " · ${subtitle.n}", subtitle.lang))
        }
        local?.subs?.firstOrNull()?.file?.let(subSync::watch)
        applyPlayback()
        (num("container-fps") ?: num("estimated-vf-fps"))?.let { FrameRate.match(this, it.toFloat()) }
        val audio = trackList().filter { it.type == "audio" }
        val allowed = AudioLanguages.allowed(Core.cfg.audioLanguage)
        val pick = allowed.firstNotNullOfOrNull { lang -> audio.firstOrNull { AudioLanguages.code(it.lang) == lang } }
        if (pick != null && !pick.selected) m.setPropertyInt("aid", pick.id)
        val onl = online
        if (onl != null && onlineKey != null) {
            if (pick == null && onl.optString("type") in setOf("movie", "series") && audio.any { AudioLanguages.code(it.lang) != "und" }) {
                setPause(true)
                onlinePlayback.failed(id, onlineKey!!, lastPosition.takeIf { it > 0 } ?: resume, "No matching audio on this stream", wrongAudio = true)
                return
            }
            OnlinePlayback.remember(onl)
        }
        if (Core.cfg.autoOnlineSubs && pendingSubtitle == null) {
            val embeddedTracks = trackList().filter { it.type == "sub" && it.file == null && !it.forced }
            val embedded = Core.cfg.subtitleLangs.firstNotNullOfOrNull { language ->
                embeddedTracks.firstOrNull { AudioLanguages.code(it.lang) == language }
            }
            val target = Core.ai.targetLang()
            val saved = local?.subs?.firstOrNull()?.takeUnless {
                it.lang != target && embedded != null && AudioLanguages.code(embedded.lang) == target
            }
            if (saved == null) {
                if (embedded != null) m.setPropertyInt("sid", embedded.id) else if (onl != null) m.setPropertyString("sid", "no")
            }
            onlineSubtitles?.selectPreferred({ duration }, saved?.lang ?: embedded?.let { AudioLanguages.code(it.lang) },
                embeddedTracks.map { AudioLanguages.code(it.lang) }.distinct()) { file, track ->
                attachSubtitle(file, track, false)
            }
        }
        pendingSubtitle?.let { (file, track) -> attachSubtitle(file, track, false) }
        pendingSubtitle = null
        savedAt = android.os.SystemClock.elapsedRealtime()
    }

    private fun onEnd() {
        if (!loaded) {
            Core.diagnostics.error("mpv playback stopped before loading")
            val position = lastPosition.takeIf { it > 0 } ?: resume.takeIf { it > 0 }
            val k = onlineKey
            if (k == null && PlaybackLauncher.fallback(this, "mpv", id, null, position)) return
            if (k == null) GlassAlertDialog.Builder(this).setTitle(el("mpv couldn't play this video"))
                .setPositiveButton(el("Switch player")) { _, _ -> choosePlayer() }
                .setNegativeButton(el("Close")) { _, _ -> finish() }.show()
            else if (!renewed) onlinePlayback.recover(id, k, position, automatic = true)
            else onlinePlayback.failed(id, k, position, "mpv couldn't play this stream")
            return
        }
        if (ended) return
        if (duration > 0 && lastPosition < duration - 5000) return // stopped or replaced, not finished
        ended = true
        lastPosition = duration
        save(false)
        val k = onlineKey
        if (k != null && OnlinePlayback.isEpisode(id) && Core.cfg.autoplayNext) onlinePlayback.next(id, k, ended = true) else finish()
    }

    private fun trackList(): List<Track> {
        val count = try { m.getPropertyInt("track-list/count") ?: 0 } catch (_: Throwable) { 0 }
        return (0 until count).mapNotNull { i ->
            try {
                val type = m.getPropertyString("track-list/$i/type") ?: return@mapNotNull null
                Track(
                    m.getPropertyInt("track-list/$i/id") ?: return@mapNotNull null, type,
                    m.getPropertyString("track-list/$i/lang").orEmpty(),
                    m.getPropertyString("track-list/$i/title").orEmpty(),
                    m.getPropertyBoolean("track-list/$i/selected") == true,
                    runCatching { m.getPropertyString("track-list/$i/external-filename") }.getOrNull()?.let(::File),
                    m.getPropertyBoolean("track-list/$i/forced") == true,
                )
            } catch (_: Throwable) { null }
        }
    }

    private fun bar() = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(4), dp(8), dp(4))
        setBackgroundColor(0xEE171420.toInt())
    }

    private fun button(label: String, onClick: () -> Unit) = playerControl(this, label, onClick)

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun setPause(value: Boolean) {
        if (!mpvReady || destroyed) return
        if (value) onlinePlayback.paused() else onlinePlayback.resume(id, key, lastPosition)
        m.setPropertyBoolean("pause", value)
        paused = value
        if (::play.isInitialized) ui.setPlaying(play, !value)
    }

    // Read mpv's live state so a missed property event can never make a key press do nothing.
    private fun togglePause() {
        if (!mpvReady || destroyed) return
        val current = try { m.getPropertyBoolean("pause") } catch (_: Throwable) { null } ?: paused
        setPause(!current)
    }

    private fun seek(target: Long) {
        if (!mpvReady || destroyed || duration <= 0 || !seekable) return
        lastPosition = target.coerceIn(0, duration)
        m.command(arrayOf("seek", "%.3f".format(Locale.ROOT, lastPosition / 1000.0), "absolute+exact"))
    }

    private fun showTime(position: Long) {
        fun clock(time: Long): String {
            val seconds = time / 1000
            return "%d:%02d".format(Locale.ROOT, seconds / 60, seconds % 60)
        }
        ui.setTime(position, duration)
    }

    private fun tracks(audio: Boolean) {
        if (!mpvReady) return
        val choices = trackList().filter { it.type == if (audio) "audio" else "sub" }
        if (!audio) {
            showSubtitleMenu(this, buildList {
                onlineSubtitles?.let { picker -> add("Find subtitles" to {
                    pendingSubtitle = null
                    picker.show { file, track -> attachSubtitle(file, track, true) }
                }) }
                add(StreamSubSync.MENU_LABEL to {
                    showSubtitleSyncOptions(this@MpvPlayerActivity, ::syncSelectedSubtitle, ::subtitleTiming)
                })
                add("Appearance" to { showSubtitleAppearance(this@MpvPlayerActivity, ::applySubtitleStyle) })
                for (track in choices) add((if (track.selected) "✓ " else "") + track.label to { selectSubtitleTrack(track) })
                add("Off" to { selectSubtitleTrack(null) })
            })
            return
        }
        if (choices.isEmpty()) {
            Toast.makeText(this, "No audio tracks available", Toast.LENGTH_SHORT).show()
            return
        }
        GlassAlertDialog.Builder(this).setTitle("Audio tracks")
            .setSingleChoiceItems(elAll(choices.map { it.label }.toTypedArray()), choices.indexOfFirst { it.selected }) { d, index ->
                m.setPropertyInt("aid", choices[index].id)
                d.dismiss()
            }.setNegativeButton(el("Close"), null).show()
    }

    private fun selectSubtitleTrack(track: Track?) {
        onlineSubtitles?.cancelAutomatic()
        pendingSubtitle = null
        if (track == null) m.setPropertyString("sid", "no") else m.setPropertyInt("sid", track.id)
        selectedAddonSubtitle = track?.file
        selectedAddonLanguage = track?.lang
        val file = track?.file
        if (file != null && file.isFile) subSync.watch(file) else subSync.clear()
    }

    private fun syncSelectedSubtitle() {
        val file = trackList().firstOrNull { it.type == "sub" && it.selected }?.file?.takeIf { it.isFile }
            ?: selectedAddonSubtitle
        if (file != null) subSync.watch(file) else subSync.clear()
        subSync.now()
    }

    private fun attachSubtitle(file: File, track: Subtitles.OnlineTrack, manual: Boolean) {
        if (!loaded) {
            pendingSubtitle = file to track
            return
        }
        val tracks = trackList()
        val previous = selectedAddonSubtitle
        val superseded = tracks.firstOrNull {
            track.translationUpdate && previous != null && previous != file && it.type == "sub" && it.file == previous
        }
        val existing = tracks.firstOrNull { it.type == "sub" && it.file == file }
        if (existing != null) m.setPropertyInt("sid", existing.id)
        else m.command(arrayOf("sub-add", file.absolutePath, "select", "${subtitleLanguage(track.lang)} · ${el(track.source)}", track.lang))
        superseded?.let { m.command(arrayOf("sub-remove", it.id.toString())) }
        selectedAddonSubtitle = file
        selectedAddonLanguage = track.lang
        subSync.watch(file, update = track.translationUpdate, knownTiming = Core.subs.knownTiming(track, file))
        if (manual && !track.translationUpdate) Toast.makeText(this, el("Subtitle selected"), Toast.LENGTH_SHORT).show()
    }

    private val hideChrome = Runnable { if (::chrome.isInitialized) { currentFocus?.clearFocus(); chrome.visibility = android.view.View.GONE; header.visibility = android.view.View.GONE; liftSubtitles(false) } }

    /** Subtitles move up while the controls are on screen. */
    private fun liftSubtitles(up: Boolean) { if (mpvReady) runCatching { m.setPropertyString("sub-pos", if (up) "80" else "100") } }
    private lateinit var remoteSeek: RemoteSeek

    private fun showChrome() {
        chrome.visibility = android.view.View.VISIBLE; header.visibility = android.view.View.VISIBLE
        liftSubtitles(true)
        play.requestFocus()
        handler.removeCallbacks(hideChrome); handler.postDelayed(hideChrome, 6000)
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (::ui.isInitialized && ui.saver.intercept(event)) return true
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (::ui.isInitialized && ui.saver.intercept(event)) return true
        val hidden = ::chrome.isInitialized && chrome.visibility != android.view.View.VISIBLE
        // A button left focused inside the hidden bar must not swallow remote keys.
        val focusShown = currentFocus.let { it != null && it.isShown && (it is Button || it is ImageButton || it is SeekBar) }
        val offset = SeekControls.offset(event, hidden || !focusShown || currentFocus is SeekBar)
        if (offset != null && seekable) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN) { remoteSeek.press(offset); if (!hidden) { handler.removeCallbacks(hideChrome); handler.postDelayed(hideChrome, 6000) } }
            return true
        }
        if (event.action == android.view.KeyEvent.ACTION_DOWN && ::chrome.isInitialized) {
            if (event.keyCode == android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) { togglePause(); return true }
            if (event.keyCode == android.view.KeyEvent.KEYCODE_MEDIA_PLAY) { if (paused) togglePause(); return true }
            if (event.keyCode == android.view.KeyEvent.KEYCODE_MEDIA_PAUSE) { if (!paused) togglePause(); return true }
            if (event.keyCode == android.view.KeyEvent.KEYCODE_MEDIA_STOP) { finish(); return true }
            if (!focusShown) when (event.keyCode) {
                android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER -> { togglePause(); return true }
                android.view.KeyEvent.KEYCODE_DPAD_UP, android.view.KeyEvent.KEYCODE_DPAD_DOWN, android.view.KeyEvent.KEYCODE_MENU, android.view.KeyEvent.KEYCODE_INFO -> { showChrome(); return true }
            }
            if (!hidden) { handler.removeCallbacks(hideChrome); handler.postDelayed(hideChrome, 6000) }
        }
        return super.dispatchKeyEvent(event)
    }
    private fun playbackMenu() {
        val options = listOf("Playback speed", "Picture fit", "Switch player") +
            (if (key != null) listOf("Choose another stream") else emptyList()) +
            (if (U.parseId(id).isEpisode) listOf(IntroController.MENU_LABEL) else emptyList())
        GlassAlertDialog.Builder(this).setTitle(el("Playback")).setItems(elAll(options.toTypedArray())) { _, picked ->
            when (options[picked]) {
                IntroController.MENU_LABEL -> { introCtl.showOpeningOptions(this); return@setItems }
                "Choose another stream" -> { key?.let { onlinePlayback.recover(id, it, lastPosition, automatic = false) }; return@setItems }
                "Switch player" -> { choosePlayer(); return@setItems }
            }
            val index = picked
            val setting = if (index == 0) "speed" else "pictureFit"
            val choices = if (index == 0) arrayOf("0.75×", "Normal", "1.25×", "1.5×", "2×") else arrayOf("Fit screen", "Zoom to fill")
            val preset = preferences.getInt(setting, if (index == 0) 1 else 0).coerceIn(choices.indices)
            GlassAlertDialog.Builder(this).setTitle(if (index == 0) "Playback speed" else "Picture fit")
                .setSingleChoiceItems(elAll(choices), preset) { d, value ->
                    preferences.edit().putInt(setting, value).apply()
                    applyPlayback()
                    d.dismiss()
                }.setNegativeButton(el("Cancel"), null).show()
        }.setNegativeButton(el("Close"), null).show()
    }

    private fun subtitleTiming() {
        fun label() = "Subtitle delay: %+.1f s".format(Locale.ROOT, subDelayMs / 1000.0)
        val dialog = GlassAlertDialog.Builder(this).setTitle(label())
            .setPositiveButton(el("Later +0.5 s"), null)
            .setNegativeButton(el("Earlier −0.5 s"), null)
            .setNeutralButton(el("Done"), null).create()
        dialog.setOnShowListener {
            fun change(delta: Long) {
                subDelayMs += delta
                m.setPropertyDouble("sub-delay", subDelayMs / 1000.0)
                dialog.setTitle(label())
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { change(500) }
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { change(-500) }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { dialog.dismiss() }
        }
        dialog.show()
    }

    private fun applyPlayback() {
        if (!mpvReady || destroyed) return
        m.setPropertyDouble("speed", speeds[preferences.getInt("speed", 1).coerceIn(speeds.indices)])
        m.setPropertyDouble("panscan", if (preferences.getInt("pictureFit", 0) == 1) 1.0 else 0.0)
    }

    private fun choosePlayer() {
        PlaybackLauncher.choose(this, id, key, "mpv")
    }

    private fun save(sync: Boolean) {
        if (duration <= 0 || !Regex("""^tt\d+(:\d+:\d+)?$""").matches(id)) return
        val position = lastPosition
        val length = duration
        savedAt = android.os.SystemClock.elapsedRealtime()
        Thread {
            runCatching { Core.progress.set(id, position / 1000.0, length / 1000.0) }
            if (sync && position.toDouble() / length <= .92) Core.history.reportPosition(id, position, length)
            else if (!sync) Core.history.reportWhilePlaying(id, position, length)
        }.start()
    }

    override fun onPause() {
        super.onPause()
        if (mpvReady && loaded && !destroyed) {
            if (!ended) num("time-pos")?.let { if (it >= 0) lastPosition = (it * 1000).toLong() }
            if (!(pipRequested || inPip || isInPictureInPictureMode)) setPause(true) // a PiP window keeps playing
        }
        save(true)
    }

    private fun enterPip() {
        if (isInPictureInPictureMode) return
        pipRequested = true
        pipRequested = try {
            enterPictureInPictureMode(android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(16, 9)).build())
        } catch (_: Exception) { false }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (loaded && !paused) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        pipRequested = false
        ui.visible = !isInPictureInPictureMode
        if (isInPictureInPictureMode) introButton?.visibility = android.view.View.GONE
    }

    override fun onStop() {
        super.onStop()
        if (inPip) { setPause(true); finish() }
    }

    override fun onDestroy() {
        PlayerRemote.detach(this)
        Playing.stopped()
        destroyed = true
        subSync.close()
        onlinePlayback.close()
        handler.removeCallbacksAndMessages(null)
        if (mpvReady) {
            mpvReady = false
            try {
                m.removeObserver(observer)
                m.destroy()
            } catch (_: Throwable) {}
        }
        casting?.close()
        onlineSubtitles?.close()
        super.onDestroy()
    }
}
