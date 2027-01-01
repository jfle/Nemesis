package gr.fletouris.nemesis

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
import androidx.media3.common.TrackSelectionOverride
import android.widget.ScrollView
import android.text.TextUtils
import androidx.media3.common.text.Cue as MCue
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageButton
import android.widget.SeekBar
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
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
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
    private lateinit var introBtn: Button
    private lateinit var introCtl: IntroController
    private var introAction: (() -> Unit)? = null
    private lateinit var titleView: TextView
    private val handler = Handler(Looper.getMainLooper())
    private var trackSelector: DefaultTrackSelector? = null
    private var tunneled = false
    private var noPictureWatch: Runnable? = null
    private var pictureShown = false
    private var id = ""
    private var streamKey: String? = null
    private var nextId: String? = null
    private val onlinePlayback by lazy { OnlinePlayback(this, "media3") }
    private lateinit var ui: PlayerOverlay
    private lateinit var play: ImageButton
    private lateinit var nextIcon: ImageButton
    private lateinit var progress: SeekBar
    private var seeking = false
    private lateinit var castControls: LinearLayout
    private var inPip = false
    private var pipRequested = false
    private var casting: CastPlayback? = null
    private val playerPrefs by lazy { getSharedPreferences("player_appearance", MODE_PRIVATE) }
    private val playbackSpeeds = floatArrayOf(.75f, 1f, 1.25f, 1.5f, 2f)

    // Our own subtitle rendering (so timing can be nudged live and the best synced file is used)
    private var local: Library.Local? = null
    private var onlineSubtitles: OnlineSubtitlePicker? = null
    private var addonSubtitle: java.io.File? = null
    private var addonSubtitleLabel: String? = null
    private var addonSubtitleLanguage: String? = null
    private var subChoice: String? = null          // file name, "off" or "builtin"
    private var subOffset = 0L                      // ms; + = subtitles later
    private var cues: List<Cue> = emptyList()
    private val speechTap = SpeechTap()
    /** Speech heard during this playback (5.3.1): it belongs to the video, so every subtitle is weighed against all of it. */
    private val heard = ArrayList<AudioSpeech.Win>()
    private var listenChunks = 0
    private var emptyStretches = 0
    private val introTap = IntroTap()
    private var listening: Runnable? = null
    private var autoDone = false
    private var autoTries = 0
    /** Check sidecars without verified timing against the sound that is actually played. */
    private val autoSyncRun = object : Runnable {
        override fun run() {
            val p = player ?: return
            if (autoDone || autoTries >= 3 || cues.size < 20 || subOffset != 0L) return
            if (listening != null || !p.isPlaying) { handler.postDelayed(this, if (listening == null) 2_000 else 10_000); return }
            autoTries++
            listenAndSync(auto = true)
            handler.postDelayed(this, 100_000)
        }
    }
    private var shownKey = ""
    private lateinit var remoteSeek: RemoteSeek
    private lateinit var rootView: FrameLayout
    /** 6.11: the checklist shown over the paused video until subtitles, timing, refresh rate and intro are settled. */
    private var prep: PrepScreen? = null
    private var prepReadyAt = 0L
    private var prepSettledAt = 0L
    private var builtInCheck: Runnable? = null
    private var pendingBuiltInTarget: String? = null
    private var addonTrack: Subtitles.OnlineTrack? = null
    private val prepTick = object : Runnable {
        override fun run() { checkPrep(); if (prep != null) handler.postDelayed(this, 300) }
    }
    private var syncRec: org.json.JSONObject? = null
    private val subTicker = object : Runnable {
        override fun run() { player?.let { speechTap.position = it.currentPosition; introTap.position = it.currentPosition }; renderCues(); handler.postDelayed(this, 100) }
    }

    private val ticker = object : Runnable {
        override fun run() {
            save()
            player?.let { p ->
                val left = p.duration - p.currentPosition
                nextBtn.visibility = if ((nextId != null || streamKey != null && OnlinePlayback.isEpisode(id)) && p.duration > 0 && (left in 0..40_000 || introCtl.creditsStart().let { it > 0 && p.currentPosition >= it })) android.view.View.VISIBLE else android.view.View.GONE
            }
            handler.postDelayed(this, 5000)
        }
    }

    private val introTick = object : Runnable {
        override fun run() {
            introCtl.tick(player?.playbackState == Player.STATE_READY)
            player?.let { if (nextBtn.visibility == android.view.View.VISIBLE && it.duration > 0) nextBtn.text = nextLabel(it.duration - it.currentPosition) }
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Playing.started()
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
        rootView = root
        view = PlayerView(this).apply {
            setShowSubtitleButton(false)
            setShowNextButton(false); setShowPreviousButton(false)
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            useController = false
        }
        root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        ui = PlayerOverlay(this) { finish() }
        PlayerRemote.attach(this, { target -> player?.takeIf { it.isCurrentMediaItemSeekable }?.seekTo(target) },
            { nextId != null || streamKey != null && OnlinePlayback.isEpisode(id) }) { playNext() }
        ui.setPlayer("Media3")
        titleView = ui.title
        castControls = ui.extras
        ui.left.addView(ui.icon(R.drawable.ic_player_rewind, "−${Core.cfg.seekSeconds}s") { seekBy(-SeekControls.stepMs) })
        play = ui.icon(R.drawable.ic_player_pause, tr("Pause", "Παύση"), big = true) { togglePause() }
        ui.left.addView(play)
        ui.left.addView(ui.icon(R.drawable.ic_player_forward, "+${Core.cfg.seekSeconds}s") { seekBy(SeekControls.stepMs) })
        nextIcon = ui.icon(R.drawable.ic_player_next, tr("Next episode", "Επόμενο επεισόδιο")) { playNext() }.apply { visibility = View.GONE }
        ui.left.addView(nextIcon)
        progress = SeekBar(this).apply {
            // Remote: Left/Right seek while the bar is hidden; when it is shown they move between the buttons.
            isFocusable = false
            max = 1000
            contentDescription = tr("Playback position", "Θέση αναπαραγωγής")
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(bar: SeekBar) { seeking = true }
                override fun onStopTrackingTouch(bar: SeekBar) { seeking = false; player?.let { p -> if (p.duration > 0) p.seekTo(p.duration * bar.progress / 1000) } }
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val p = player ?: return
                    if (p.duration <= 0) return
                    if (seeking) ui.setTime(p.duration * value / 1000, p.duration) else p.seekTo(p.duration * value / 1000)
                }
            })
        }
        ui.attachSeekBar(progress)
        ui.right.addView(ui.icon(R.drawable.ic_player_subtitles, tr("Subtitles", "Υπότιτλοι")) { subtitleDialog() })
        ui.right.addView(ui.icon(R.drawable.ic_player_audio, tr("Audio", "Ήχος")) { audioDialog() })
        ui.right.addView(ui.icon(R.drawable.ic_player_settings, tr("Playback", "Αναπαραγωγή")) { playbackDialog() })
        if (canPip()) ui.right.addView(ui.icon(R.drawable.ic_player_pip, tr("Picture in picture", "Εικόνα σε εικόνα")) { enterPip() })
        ui.addTo(root)
        ui.saver.titleId = { id }
        ui.saver.resume = { togglePause() }
        ui.onVisibility = { shown -> view.subtitleView?.setBottomPaddingFraction(if (shown) 0.24f else SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION) }
        root.setOnClickListener { if (ui.visible) { handler.removeCallbacks(hideChrome); currentFocus?.clearFocus(); ui.visible = false } else showChrome() }
        nextBtn = playerButton(tr("Next episode", "Επόμενο επεισόδιο")) { playNext() }.apply {
            visibility = android.view.View.GONE
        }
        root.addView(nextBtn, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(24), dp(150)) })
        introBtn = playerButton(tr("Skip intro", "Παράλειψη εισαγωγής")) { introAction?.invoke() }.apply { visibility = android.view.View.GONE }
        root.addView(introBtn, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(24), 0, 0, dp(150)) })
        remoteSeek = RemoteSeek(this, root, { player?.currentPosition ?: 0L }, { player?.duration?.takeIf { it > 0 } ?: 0L }) { player?.seekTo(it) }
        introCtl = IntroController({ player?.currentPosition ?: 0L }, { player?.duration?.takeIf { it > 0 } ?: 0L }, { player?.seekTo(it) },
            { label, focus, action -> introAction = action; introBtn.text = el(label); introBtn.visibility = if (inPip) android.view.View.GONE else android.view.View.VISIBLE; if (focus) introBtn.requestFocus() },
            { introBtn.visibility = android.view.View.GONE },
            { if (Core.cfg.introSkip == "off") null else introTap.snapshot() })
        setContentView(root)
        handler.post(uiTick)
        handler.postDelayed(hideChrome, 6000)
        applyCaptionStyle()
        applyPlaybackPreferences()
        start(intent)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun playerButton(label: String, action: () -> Unit) = playerControl(this, label, action)

    private fun preferenceIndex(key: String, fallback: Int, count: Int): Int =
        playerPrefs.getInt(key, fallback).coerceIn(0, count - 1)

    private fun choose(title: String, labels: Array<String>, selected: Int, change: (Int) -> Unit) {
        GlassAlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(elAll(labels), selected) { dialog, index ->
            change(index)
            dialog.dismiss()
        }.setNegativeButton(el("Cancel"), null).show()
    }

    private fun applyCaptionStyle() {
        view.subtitleView?.apply {
            val c = Core.cfg
            val background = when (c.subBackground) { "none" -> Color.TRANSPARENT; "solid" -> Color.BLACK; else -> 0x80000000.toInt() }
            val edge = when (c.subOutline) {
                "none" -> CaptionStyleCompat.EDGE_TYPE_NONE
                "outline" -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
                else -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
            }
            setApplyEmbeddedStyles(false)
            setApplyEmbeddedFontSizes(false)
            setStyle(CaptionStyleCompat(runCatching { Color.parseColor(c.subColor) }.getOrDefault(Color.WHITE), background, Color.TRANSPARENT, edge, Color.BLACK, null))
            setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * Config.SUB_SCALES[c.subSize.coerceIn(0, 4)])
        }
    }

    private fun playbackDialog() {
        val options = listOf("Playback speed", "Picture fit", "Switch player") +
            (if (streamKey != null) listOf("Choose another stream") else emptyList()) +
            (if (U.parseId(id).isEpisode) listOf(IntroController.MENU_LABEL) else emptyList())
        GlassAlertDialog.Builder(this).setTitle(el("Playback")).setItems(elAll(options.toTypedArray())) { _, which ->
            if (options[which] == IntroController.MENU_LABEL) {
                introCtl.showOpeningOptions(this); return@setItems
            }
            if (options[which] == "Choose another stream") {
                streamKey?.let { onlinePlayback.recover(id, it, player?.currentPosition, automatic = false) }
                return@setItems
            }
            if (which == 2) {
                PlaybackLauncher.choose(this, id, streamKey, "media3")
                return@setItems
            }
            val key = if (which == 0) "speed" else "pictureFit"
            val labels = if (which == 0) arrayOf("0.75×", "Normal", "1.25×", "1.5×", "2×") else arrayOf("Fit screen", "Zoom to fill")
            choose(if (which == 0) "Playback speed" else "Picture fit", labels, preferenceIndex(key, if (which == 0) 1 else 0, labels.size)) {
                playerPrefs.edit().putInt(key, it).apply()
                applyPlaybackPreferences()
            }
        }.setNegativeButton(el("Close"), null).show()
    }

    private fun isTelevision() =
        (getSystemService(UI_MODE_SERVICE) as android.app.UiModeManager).currentModeType == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION

    private fun setTunneling(on: Boolean, why: String) {
        val selector = trackSelector ?: return
        if (tunneled == on) return
        tunneled = on
        android.util.Log.i("NemesisPlayer", "tunneling -> $on ($why)")
        selector.setParameters(selector.buildUponParameters().setTunnelingEnabled(on))
    }

    /**
     * Media3 sometimes plays the sound but never shows a picture. Give it a few seconds;
     * if tunneling is on, first retry without it, then hand the same stream and position to VLC.
     */
    private fun watchForPicture(pl: ExoPlayer, id: String, candidate: String?) {
        if (!pl.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) return
        val startedAt = pl.currentPosition
        val check = object : Runnable {
            override fun run() {
                if (pictureShown || player !== pl || isFinishing) { noPictureWatch = null; return }
                if (!pl.isPlaying || pl.currentPosition - startedAt < 2_000) { handler.postDelayed(this, 2_000); return }
                Core.diagnostics.error("Media3 playback", IllegalStateException("audio without picture (tunneling=$tunneled)"), 0)
                if (tunneled) {
                    setTunneling(false, "no picture")
                    handler.postDelayed(this, 6_000)
                    return
                }
                noPictureWatch = null
                if (!PlaybackLauncher.fallback(this@PlayerActivity, "media3", id, candidate, pl.currentPosition))
                    Toast.makeText(this@PlayerActivity, el("No picture from this stream. Try VLC from the player menu."), Toast.LENGTH_LONG).show()
            }
        }
        noPictureWatch = check
        handler.postDelayed(check, 6_000)
    }

    private fun applyPlaybackPreferences() {
        view.resizeMode = if (preferenceIndex("pictureFit", 0, 2) == 1) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
        val speed = playbackSpeeds[preferenceIndex("speed", 1, playbackSpeeds.size)]
        if (speed != 1f && tunneled) setTunneling(false, "playback speed changed")
        player?.setPlaybackSpeed(speed)
    }

    private fun audioDialog() {
        val current = player ?: return
        val tracks = current.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
            .flatMap { group -> (0 until group.length).filter { group.isTrackSupported(it) }.map { group to it } }
        if (tracks.isEmpty()) {
            Toast.makeText(this, el("No playable audio tracks found"), Toast.LENGTH_SHORT).show()
            return
        }
        val labels = tracks.mapIndexed { index, (group, i) ->
            val format = group.getTrackFormat(i)
            val language = AudioLanguages.display(format.language)
            listOfNotNull("Track ${index + 1} · $language", format.label?.takeUnless { it.equals(language, true) },
                format.channelCount.takeIf { it > 0 }?.let { "$it channels" }).joinToString(" · ")
        }.toTypedArray()
        val selected = tracks.indexOfFirst { (group, i) -> group.isTrackSelected(i) }
        choose("Audio tracks", labels, selected) { index ->
            val (group, i) = tracks[index]
            current.trackSelectionParameters = current.trackSelectionParameters.buildUpon()
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i)).build()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        save()
        release()
        start(intent)
    }

    private fun start(request: Intent) {
        introCtl.persist()
        prep?.dismiss(); prep = null; handler.removeCallbacks(prepTick)
        addonTrack = null
        id = request.getStringExtra("id").orEmpty()
        val candidate = request.getStringExtra("candidate")
        streamKey = candidate
        val resumed = request.getLongExtra("resumeAt", -1)
        val renewed = request.getBooleanExtra("renewed", false)
        nextBtn.visibility = View.GONE
        val online = PlaybackLauncher.candidate(id, candidate)
        val local = if (candidate == null) Core.library.find(id) else null
        if (local == null && online == null) { Toast.makeText(this, el("Not downloaded"), Toast.LENGTH_SHORT).show(); finish(); return }
        val p = U.parseId(id)
        val title = Core.library.title(p.imdbId)
        val ep = if (p.isEpisode) title?.episodes?.get("${p.season}:${p.episode}") else null
        ui.setTitles(title?.info?.optString("name")?.takeIf { it.isNotBlank() } ?: if (p.isEpisode) U.epCode(p.season!!, p.episode!!) else tr("Online playback", "Online αναπαραγωγή"),
            if (ep != null) listOf(U.epCode(ep.season, ep.episode), ep.title).filter { it.isNotEmpty() }.joinToString(" · ")
            else if (p.isEpisode) U.epCode(p.season!!, p.episode!!) else "")
        nextId = if (p.isEpisode && title != null) {
            val eps = title.episodes.values.sortedWith(compareBy({ it.season }, { it.episode }))
            val i = eps.indexOfFirst { it.season == p.season && it.episode == p.episode }
            eps.getOrNull(i + 1)?.let { "${p.imdbId}:${it.season}:${it.episode}" }
        } else null

        if (title == null) ui.loadOnlineTitles(id)
        ui.mediaId = id
        ui.isPaused = { player?.playWhenReady != true }
        ui.source = if (local != null) "downloaded" else "online"
        ui.playerKind = "media3"
        ui.subtitles = {
            when (subChoice) {
                null -> "No track selected"
                "off" -> "Off"
                "builtin" -> "Embedded"
                else -> (if (subChoice == "addon") "Online" else "Local") +
                    (if (cues.isEmpty()) " (no cues)" else " ($subOffset ms)")
            }
        }
        ui.progressProvider = { player?.let { it.currentPosition to it.duration } ?: (-1L to -1L) }
        ui.resolutionProvider = { player?.videoSize?.height ?: 0 }
        nextIcon.visibility = if (nextId != null || candidate != null && OnlinePlayback.isEpisode(id)) View.VISIBLE else View.GONE
        this.local = local
        onlineSubtitles = online?.let { OnlineSubtitlePicker(this, it) } ?: local?.let { OnlineSubtitlePicker(this, id, it) }
        onlineSubtitles?.playbackPosition = { player?.currentPosition ?: 0L }
        onlineSubtitles?.videoSize = { player?.videoSize?.let { it.width to it.height } ?: (0 to 0) }
        addonSubtitle = null
        addonSubtitleLabel = null
        addonSubtitleLanguage = null
        syncRec = local?.let { Core.library.syncInfo(it.video)?.optJSONObject("files") }
        val pref = Core.progress.get(id)
        subOffset = pref?.optLong("subOffset", 0) ?: 0
        val want = pref?.str("sub")
        val initial = initialSubtitle(want, local?.subs.orEmpty(), Core.ai.targetLang(), Core.cfg.autoOnlineSubs)
        subChoice = initial.choice
        onlineSubtitles?.onProgress = { p -> prepSubtitles(p) }
        prepTranslatingAt = 0L
        if (Core.cfg.prepareBeforePlay && !renewed) prep = PrepScreen(this,
            listOf(ui.title.text, ui.subtitle.text.takeIf { ui.subtitle.visibility == View.VISIBLE }).filter { !it.isNullOrBlank() }.joinToString(" · "),
            ::finishPrep).apply {
            step("stream", if (local != null) tr("Opening the video", "Άνοιγμα του βίντεο") else tr("Connecting to the stream", "Σύνδεση με τη ροή"))
            running("stream")
            step("audio", tr("Audio language", "Γλώσσα ήχου"))
            if (Core.cfg.matchFrameRate && isTelevision()) step("display", tr("TV refresh rate", "Συχνότητα τηλεόρασης"))
            step("subs", tr("${subtitleLanguage(Core.ai.targetLang())} subtitles", "Υπότιτλοι: ${subtitleLanguage(Core.ai.targetLang())}"))
            step("timing", tr("Subtitle timing", "Συγχρονισμός υποτίτλων"))
            if (p.isEpisode && Core.cfg.introSkip != "off") step("intro", tr("Recap and intro", "Περίληψη και εισαγωγή"))
            if (initial.fallbackLanguage == null) local?.subs?.firstOrNull { it.file.name == subChoice }?.let { done("subs", tr("Saved with the download", "Αποθηκευμένοι με τη λήψη") + " · " + subLabel(it, 0, 1)) }
            if (subChoice == "off") skipped("subs", tr("Turned off for this video", "Απενεργοποιημένοι για αυτό το βίντεο"))
            if (subChoice == "builtin" && !Core.cfg.autoOnlineSubs) running("subs", tr("Looking inside the video", "Αναζήτηση μέσα στο βίντεο"))
        }
        prepReadyAt = 0L; prepSettledAt = 0L
        loadCues()
        watchSubtitleSound()
        val url = online?.optString("url")
        configureCast(online)
        val item = MediaItem.Builder().setUri(if (local != null) Uri.fromFile(local.video) else Uri.parse(url)).build()
        val factory = object : DefaultRenderersFactory(this) {
            @Suppress("DEPRECATION")
            override fun buildAudioSink(context: android.content.Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean): androidx.media3.exoplayer.audio.AudioSink =
                // Passthrough off: always decode to PCM, which the subtitle-sync and intro taps need. 5.4.3: a sink built
                // with a Context asks the TV what it can take and ignores setAudioCapabilities, so Dolby went to the TV
                // undecoded and the taps heard nothing; without a Context the given (PCM-only) capabilities are used.
                // On: the sink sends Dolby/DTS untouched whenever the HDMI device says it can take them.
                (if (Core.cfg.passthrough) androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                    else androidx.media3.exoplayer.audio.DefaultAudioSink.Builder()
                        .setAudioCapabilities(androidx.media3.exoplayer.audio.AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES))
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioOutputPlaybackParams).setAudioProcessors(if (Core.cfg.passthrough) arrayOf(speechTap, introTap) else arrayOf(StereoDownmix(), speechTap, introTap))
                    .build()
        }.setEnableDecoderFallback(true)
            // FFmpeg decodes the sound so every channel reaches StereoDownmix: some boxes' own Dolby decoders fold to
            // stereo themselves and distort loud effects. With passthrough on, the box's decoders stay first.
            .setExtensionRendererMode(if (Core.cfg.passthrough) DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                else DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
        val selector = DefaultTrackSelector(this)
        trackSelector = selector
        pictureShown = false
        noPictureWatch?.let(handler::removeCallbacks); noPictureWatch = null
        tunneled = Core.cfg.tunneling && isTelevision() && !request.getBooleanExtra("noTunnel", false) &&
            playbackSpeeds[preferenceIndex("speed", 1, playbackSpeeds.size)] == 1f
        selector.setParameters(selector.buildUponParameters().setTunnelingEnabled(tunneled))
        val lowMemory = DeviceProbe.lowMemory(this)
        synchronized(heard) { heard.clear() }
        android.util.Log.i("NemesisPlayer", "Media3 start: tunneling=$tunneled ffmpeg=on lowMemory=$lowMemory")
        // The byte cap counts everything the allocator holds, played video included. A back buffer at 4K bitrates
        // used up the cap on its own, leaving under half a second ahead: play, stall, download, play (6.10.1).
        // So 2 GB TV boxes keep no back buffer and give the whole cap to what is coming next.
        val loadControl = androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                if (lowMemory) 15_000 else 30_000,
                if (lowMemory) 45_000 else 120_000,
                FrameRate.startupBufferMs(online != null), 4_000)
            .setBackBuffer(if (lowMemory) 0 else 10_000, true)
            .apply { if (lowMemory) setTargetBufferBytes(96 * 1024 * 1024) }
            .build()
        val builder = ExoPlayer.Builder(this, factory).setTrackSelector(selector)
            .setSeekBackIncrementMs(SeekControls.stepMs).setSeekForwardIncrementMs(SeekControls.stepMs)
            .setLoadControl(loadControl)
        if (online != null) {
            // Only our pre-playback match may change the display, not a late Surface hint.
            builder.setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
            val headers = online.optJSONObject("headers")
            val http = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(PlayerHttp.client).setUserAgent(Core.client.ua)
            if (headers != null) http.setDefaultRequestProperties(headers.keys().asSequence().associateWith { headers.optString(it) })
            builder.setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(http))
        }
        val startedAt = android.os.SystemClock.elapsedRealtime()
        val prefLang = U.lang2(Core.cfg.subtitleLangs.firstOrNull() ?: "ell")
        player = builder.build().also { pl ->
            pl.trackSelectionParameters = pl.trackSelectionParameters.buildUpon()
                .setPreferredAudioLanguages(*AudioLanguages.allowed(Core.cfg.audioLanguage).flatMap { AudioLanguages.tags(it) }.toTypedArray())
                .setPreferredTextLanguage(prefLang).setSelectUndeterminedTextLanguage(true)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, subChoice != "builtin").build()
            pl.setSeekParameters(androidx.media3.exoplayer.SeekParameters.EXACT)
            pl.setPlaybackSpeed(playbackSpeeds[preferenceIndex("speed", 1, playbackSpeeds.size)])
            view.player = pl
            pl.setMediaItem(item)
            if (resumed >= 0) pl.seekTo(resumed)
            else Resume.startMs(id).takeIf { it > 0 }?.let { pl.seekTo(it) }
            pl.addListener(object : Player.Listener {
                private var checkedAudio = false
                private var rejectedAudio = false
                private var rememberedSource = false
                private var fpsChecked = false
                private var checkedSubtitles = false
                override fun onRenderedFirstFrame() {
                    pictureShown = true
                    noPictureWatch?.let(handler::removeCallbacks); noPictureWatch = null
                    if (fpsChecked || !FrameRate.allowMatch(online != null, pictureShown)) return
                    fpsChecked = true
                    val declared = pl.videoFormat?.frameRate ?: -1f
                    if (declared > 0) FrameRate.match(this@PlayerActivity, declared)
                    else if (Core.cfg.matchFrameRate) {
                        val estimator = FrameRate.Estimator { fps -> handler.post { FrameRate.match(this@PlayerActivity, fps) } }
                        pl.setVideoFrameMetadataListener { presentationTimeUs, _, _, _ -> estimator.frame(presentationTimeUs) }
                    }
                }
                override fun onTracksChanged(tracks: Tracks) {
                    if (!checkedSubtitles && Core.cfg.autoOnlineSubs &&
                        tracks.containsType(C.TRACK_TYPE_VIDEO)) {
                        checkedSubtitles = true
                        val savedFallback = initial.fallbackLanguage.takeIf { subChoice == initial.choice }
                        if (subChoice == "builtin" || savedFallback != null) {
                            val textGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
                            val target = Core.ai.targetLang()
                            fun pick(languages: List<String>): Pair<String, TrackSelectionOverride>? =
                                languages.firstNotNullOfOrNull { language ->
                                    textGroups.firstNotNullOfOrNull { group ->
                                        (0 until group.length).firstOrNull { index ->
                                            usableBuiltInTrack(group, index) &&
                                                AudioLanguages.code(group.getTrackFormat(index).language) == language
                                        }?.let { language to TrackSelectionOverride(group.mediaTrackGroup, it) }
                                    }
                                }
                            val builtInLanguages = textGroups.flatMap { g -> (0 until g.length).filter { usableBuiltInTrack(g, it) }
                                .map { AudioLanguages.code(g.getTrackFormat(it).language) } }.distinct()
                            val targetPick = pick(listOf(target))
                            val sourcePick = if (targetPick == null && savedFallback == null) pick(Core.cfg.subtitleSources.filter { it != target }) else null
                            if (targetPick != null && savedFallback != null) applyChoice("builtin", remember = false)
                            val embedded = targetPick ?: sourcePick
                            val selection = pl.trackSelectionParameters.buildUpon()
                                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, embedded == null)
                            embedded?.let { selection.setOverrideForType(it.second) }
                            if (online != null || embedded != null) pl.trackSelectionParameters = selection.build()
                            embeddedSubtitle = sourcePick?.first
                            if (targetPick != null) {
                                pendingBuiltInTarget = target
                                prep?.running("subs", tr("Built into the video", "Ενσωματωμένοι στο βίντεο") + " · " + subtitleLanguage(target))
                                val check = Runnable {
                                    builtInCheck = null
                                    if (pendingBuiltInTarget != target) return@Runnable
                                    pendingBuiltInTarget = null
                                    if (builtInTargetSelected(target)) {
                                        prep?.done("subs", tr("Built into the video", "Ενσωματωμένοι στο βίντεο") + " · " + subtitleLanguage(target))
                                        prep?.done("timing", tr("Built into the video, no check needed", "Ενσωματωμένοι, δεν χρειάζεται έλεγχος"))
                                    } else {
                                        // The track was listed but never became the active subtitle (for example image
                                        // subtitles): let the online/translation fallback take over instead of starting empty.
                                        embeddedSubtitle = null
                                        pl.trackSelectionParameters = pl.trackSelectionParameters.buildUpon()
                                            .clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                                        onlineSubtitles?.selectPreferred({ pl.duration }, null, builtInLanguages, ::selectAddonSubtitle)
                                    }
                                }
                                builtInCheck = check
                                handler.postDelayed(check, 400)
                            } else {
                                onlineSubtitles?.selectPreferred({ pl.duration }, savedFallback ?: embedded?.first, builtInLanguages, ::selectAddonSubtitle)
                            }
                        }
                    }
                    if (prep?.state("subs") == PrepScreen.State.WAITING || prep?.state("subs") == PrepScreen.State.RUNNING && !checkedSubtitles) {
                        if (!Core.cfg.autoOnlineSubs || onlineSubtitles == null) {
                            val inside = embeddedSubtitle ?: builtinTextTracks().firstOrNull()?.let { (g, i) -> AudioLanguages.code(g.getTrackFormat(i).language) }
                            if (inside != null && subChoice == "builtin") { prep?.done("subs", tr("Built into the video", "Ενσωματωμένοι στο βίντεο") + " · " + subtitleLanguage(inside)); prep?.done("timing", tr("Built into the video", "Ενσωματωμένοι στο βίντεο")) }
                            else { prep?.skipped("subs", tr("Automatic subtitles are off", "Οι αυτόματοι υπότιτλοι είναι ανενεργοί")); prep?.skipped("timing") }
                        }
                    }
                    tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }?.let { g ->
                        (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let {
                            val fps = g.getTrackFormat(it).frameRate
                            val switched = FrameRate.allowMatch(online != null, pictureShown) && FrameRate.match(this@PlayerActivity, fps)
                            prepDisplay(fps, switched)
                        }
                        // Tunneled video gives no frame timestamps, so an undeclared frame rate (common in MKV) could not be
                        // measured and the TV would stay at 50/60 Hz. Frame-rate matching wins: play this title untunneled.
                        if (online == null && tunneled && Core.cfg.matchFrameRate && (0 until g.length).none { g.isTrackSelected(it) && g.getTrackFormat(it).frameRate > 0 })
                            setTunneling(false, "frame rate not declared")
                    }
                    if (checkedAudio || !tracks.containsType(C.TRACK_TYPE_AUDIO)) return
                    checkedAudio = true
                    val languages = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.flatMap { group ->
                        (0 until group.length).filter { group.isTrackSupported(it) }
                            .map { AudioLanguages.code(group.getTrackFormat(it).language) }
                    }
                    val allowed = AudioLanguages.allowed(Core.cfg.audioLanguage)
                    if (languages.any { it in allowed }) {
                        prep?.done("audio", languages.firstOrNull { it in allowed }?.let { AudioLanguages.display(it) })
                        return
                    }
                    if (candidate != null && online?.optString("type") in setOf("movie", "series") && languages.any { it != "und" }) {
                        rejectedAudio = true
                        prep?.failed("audio", tr("Not in your language. Trying the next stream", "Όχι στη γλώσσα σας. Δοκιμή της επόμενης ροής"))
                        pl.pause()
                        onlinePlayback.failed(id, candidate, resumePosition(pl, resumed), "No matching audio on this stream", wrongAudio = true)
                    } else if (candidate == null) {
                        prep?.failed("audio", tr("No preferred or English audio in this download", "Δεν υπάρχει ήχος στη γλώσσα σας ή στα Αγγλικά"))
                        Toast.makeText(this@PlayerActivity, el("No preferred or English audio in this download. Tap Audio to check tracks."), Toast.LENGTH_LONG).show()
                    } else prep?.done("audio", languages.firstOrNull()?.let { AudioLanguages.display(it) } ?: tr("Unknown language", "Άγνωστη γλώσσα"))
                }

                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    ui.setPlaying(play, playWhenReady)
                    // The controls stay up while paused, so whatever resumes playback (the remote, Home Assistant after
                    // a speaker announcement, the screen saver) has to start their countdown again.
                    if (playWhenReady && ui.visible) scheduleHideChrome()
                    if (playWhenReady) onlinePlayback.resume(id, streamKey, pl.currentPosition)
                    else onlinePlayback.paused()
                }

                override fun onPlaybackStateChanged(state: Int) {
                    ui.loading(state == Player.STATE_BUFFERING && prep == null)
                    if (state == Player.STATE_READY && prep?.state("stream") == PrepScreen.State.RUNNING) {
                        prep?.done("stream", if (local != null) null else tr("Ready", "Έτοιμη"))
                        prepReadyAt = android.os.SystemClock.elapsedRealtime()
                    }
                    if (state == Player.STATE_READY && online != null && !rememberedSource && !rejectedAudio) {
                        rememberedSource = true; android.util.Log.i("NemesisTiming", "online ready ${android.os.SystemClock.elapsedRealtime() - startedAt} ms")
                        OnlinePlayback.remember(online)
                    }
                    if (state == Player.STATE_READY && !pictureShown && noPictureWatch == null) watchForPicture(pl, id, candidate)
                    if (state == Player.STATE_ENDED) playNext(ended = true)
                }

                // progress is flushed when the viewer pauses, so another device resumes here.
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (!isPlaying && pl.playbackState == Player.STATE_READY && !pl.playWhenReady) reportToAccount()
                }

                override fun onPlayerError(error: PlaybackException) {
                    prep?.dismiss(); prep = null
                    NativeControl.lastError = error.errorCodeName
                    Core.diagnostics.error("Media3 playback", error, error.errorCode)
                    if (candidate == null) {
                        if (PlaybackLauncher.fallback(this@PlayerActivity, "media3", id, null, pl.currentPosition)) return
                        Toast.makeText(this@PlayerActivity, "Can't play this file: ${error.errorCodeName}", Toast.LENGTH_LONG).show()
                        return
                    }
                    // The stream itself works but Media3 cannot decode or parse it: same stream in VLC before giving up on it.
                    if (error.errorCode in 3001..3004 || error.errorCode in 4001..4005) {
                        if (PlaybackLauncher.fallback(this@PlayerActivity, "media3", id, candidate, resumePosition(pl, resumed))) return
                    }
                    val status = generateSequence<Throwable>(error) { it.cause }
                        .filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>()
                        .firstOrNull()?.responseCode
                    val position = resumePosition(pl, resumed)
                    if (!renewed && status in setOf(401, 403, 404, 410)) {
                        onlinePlayback.recover(id, candidate, position, automatic = true)
                    } else onlinePlayback.failed(id, candidate, position, "Couldn't play this stream")
                }
            })
            pl.prepare(); pl.playWhenReady = prep == null
        }
        prep?.let { ui.visible = false; it.show(rootView); handler.post(prepTick) }
        handler.removeCallbacks(ticker); handler.postDelayed(ticker, 5000)
        handler.removeCallbacks(subTicker); handler.post(subTicker)
        introCtl.load(id)
        handler.removeCallbacks(introTick); handler.post(introTick)
    }

    private fun configureCast(online: org.json.JSONObject?) {
        casting?.close()
        castControls.removeAllViews()
        val url = online?.str("url")?.takeIf { PlaybackLauncher.headers(online).isEmpty() }
        casting = CastPlayback(this, url, local?.video, { titleView.text.toString() }, { player?.currentPosition ?: 0 }, {
            if (subChoice == "addon") addonSubtitle?.let { CastPlayback.Caption(it, addonSubtitleLanguage ?: "und", subOffset) }
            else local?.subs?.firstOrNull { it.file.name == subChoice }?.let { CastPlayback.Caption(it.file, it.lang, subOffset) }
        }, { player?.pause() }).also { it.attach(castControls, ::playerButton) }
    }

    /* ---------------- subtitles ---------------- */

    private fun loadCues() {
        val f = if (subChoice == "addon") addonSubtitle else local?.subs?.firstOrNull { it.file.name == subChoice }?.file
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

    private fun selectAddonSubtitle(file: java.io.File, track: Subtitles.OnlineTrack) {
        if (streamKey == null && file.parentFile == local?.video?.parentFile && !track.translationUpdate) {
            runCatching { Core.library.find(id) }.getOrNull()?.let { local = it }
            subOffset = 0
            applyChoice(file.name)
            return
        }
        if (addonSubtitle != file && !track.translationUpdate) subOffset = 0
        val update = track.translationUpdate && addonSubtitle != null && subChoice == "addon"
        if (!track.translationUpdate) addonTrack = track
        addonSubtitle = file
        addonSubtitleLanguage = track.lang
        addonSubtitleLabel = "${AudioLanguages.display(track.lang)} · ${track.source}"
        applyChoice("addon", update)
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (::ui.isInitialized && ui.saver.intercept(event)) return true
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (prep != null) {
            if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) { if (event.action == android.view.KeyEvent.ACTION_UP) finish(); return true }
            if (event.keyCode in setOf(android.view.KeyEvent.KEYCODE_MEDIA_PLAY, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)) {
                if (event.action == android.view.KeyEvent.ACTION_UP) finishPrep(); return true
            }
            return super.dispatchKeyEvent(event)
        }
        if (::ui.isInitialized && ui.saver.intercept(event)) return true
        if (::ui.isInitialized && ui.handleKey(event, player?.isCurrentMediaItemSeekable == true, remoteSeek, ::togglePause, ::showChrome) {
                scheduleHideChrome()
            }) return true
        return super.dispatchKeyEvent(event)
    }

    private fun togglePause() {
        val p = player ?: return
        if (p.playbackState == Player.STATE_ENDED) p.seekTo(0)
        p.playWhenReady = !p.playWhenReady
        ui.setPlaying(play, p.playWhenReady)
        if (!p.playWhenReady) showChrome()
    }

    private fun seekBy(delta: Long) {
        val p = player ?: return
        if (!p.isCurrentMediaItemSeekable) return
        val end = p.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        p.seekTo((p.currentPosition + delta).coerceIn(0, end))
    }

    private val hideChrome = Runnable {
        if (!::ui.isInitialized || player?.playWhenReady == false) return@Runnable
        currentFocus?.clearFocus(); ui.visible = false
    }

    private fun showChrome() {
        if (inPip) return
        ui.visible = true
        refreshChrome()
        play.requestFocus()
        scheduleHideChrome()
    }

    private fun scheduleHideChrome() { handler.removeCallbacks(hideChrome); handler.postDelayed(hideChrome, 6000) }

    private fun refreshChrome() {
        val p = player ?: return
        val duration = p.duration.takeIf { it > 0 } ?: 0L
        if (!seeking) {
            ui.setTime(p.currentPosition, duration)
            if (duration > 0) {
                progress.progress = (p.currentPosition * 1000 / duration).toInt().coerceIn(0, 1000)
                progress.secondaryProgress = (p.bufferedPosition * 1000 / duration).toInt().coerceIn(0, 1000)
            }
        }
        progress.isEnabled = duration > 0 && p.isCurrentMediaItemSeekable
        ui.setPlaying(play, p.playWhenReady)
    }

    private val uiTick = object : Runnable {
        override fun run() {
            if (::ui.isInitialized && ui.visible) refreshChrome()
            handler.postDelayed(this, 500)
        }
    }

    /** [update]: the same add-on subtitle grew (an AI translation filling in) — keep its timing and any running check. */
    private fun applyChoice(choice: String?, update: Boolean = false, remember: Boolean = true) {
        builtInCheck?.let(handler::removeCallbacks); builtInCheck = null; pendingBuiltInTarget = null
        if (choice != "addon") onlineSubtitles?.cancelAutomatic()
        if (choice == null || choice == "off" || choice == "builtin") {
            listening?.let { handler.removeCallbacks(it) }
            listening = null
            speechTap.cancel()
        }
        val builtin = choice == "builtin"
        subChoice = choice
        if (choice == "builtin" || choice == "off") prep?.let { if (it.state("timing") == PrepScreen.State.WAITING) it.skipped("timing") }
        player?.let {
            val selection = it.trackSelectionParameters.buildUpon()
            if (!builtin) selection.clearOverridesOfType(C.TRACK_TYPE_TEXT)
            it.trackSelectionParameters = selection.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !builtin).build()
        }
        if (!builtin) view.subtitleView?.setCues(emptyList())
        loadCues(); renderCues(); if (remember) savePref()
        // a translation that started with too few lines to weigh is weighed once it has enough
        if (!update || !soundWatched && cues.size >= 20) watchSubtitleSound()
    }

    private fun watchSubtitleSound() {
        // The same subtitle attached again (a second Ready, a re-pick, the player restarting) must not restart the
        // check, reset its tries or log a second "subtitle chosen"; only a different subtitle or timing does.
        val key = "${subChoice ?: "-"}|${addonSubtitle?.absolutePath ?: "-"}|${cues.size}|$subOffset"
        if (key == timedKey) return
        timedKey = key
        handler.removeCallbacks(autoSyncRun)
        autoDone = false
        autoTries = 0
        soundWatched = false
        if (subChoice == null || subChoice == "off" || subChoice == "builtin") return
        // 6.11: a subtitle made for this release, fitted to one, or translated from one or from the video's own
        // subtitles already has the right timing: no need to listen to the dialogue at all.
        val known = if (subChoice == "addon") addonTrack?.let { t -> addonSubtitle?.let { Core.subs.knownTiming(t, it) } } else null
        if (known != null) {
            autoDone = true; soundWatched = true
            prep?.done("timing", tr("In time: ", "Σωστός: ") + el(known))
            Core.diagnostics.sync("media3", "timing already known", mapOf("reason" to known, "choice" to subChoice))
            return
        }
        if (subOffset != 0L) { soundWatched = true; prep?.done("timing", tr("Your saved adjustment", "Η αποθηκευμένη ρύθμισή σας")); return }
        if (cues.size < 20) {
            if (cues.isNotEmpty()) prep?.later("timing", tr("Checked against the dialogue once more lines are ready", "Ελέγχεται με τους διαλόγους όταν υπάρξουν περισσότερες γραμμές"))
            // Sparse-subtitle gate (issue #19): only automatic first pass, skip very sparse subtitles
            val dur = player?.duration ?: 0L
            if (dur > 0L) {
                val perMinute = cues.size * 60_000.0 / dur
                val reach = cues.maxOf { it.end }.toDouble() / dur
                if (perMinute < 2.0 || (perMinute < 4.0 && reach < 0.4)) {
                    Core.diagnostics.sync("media3", "automatic check skipped", mapOf(
                        "reason" to "sparse subtitle",
                        "cues" to cues.size,
                        "perMin" to "${cues.size * 60_000.0 / dur}"))
                    return
                }
            }
            return
        }
        soundWatched = true
        val status = subChoice?.let { syncRec?.optJSONObject(it)?.optString("status") }
        if (status in setOf("embedded", "ok", "synced", "split")) prep?.done("timing", tr("Checked when downloaded", "Ελέγχθηκε κατά τη λήψη"))
        if (status !in setOf("embedded", "ok", "synced", "split")) {
            // 5.3.2: this release was timed with this subtitle before: apply it at once
            val source = StreamSubSync.sourceOf(id, streamKey)
            val remembered = SyncMemory.get(source, cues)
            Core.diagnostics.sync("media3", "subtitle chosen", mapOf("choice" to subChoice, "cues" to cues.size,
                "source" to source, "rememberedShiftMs" to remembered?.let { -it }))
            if (remembered != null) {
                autoDone = true
                // remembered without Media3's live bias, so VLC and mpv read the same value unchanged
                val shift = -remembered
                subOffset = if (Math.abs(shift) < 300) 0 else shift
                if (subOffset != 0L) Toast.makeText(this, el("Subtitles shifted ") + "%+.1f s".format(shift / 1000.0).replace("-", "\u2212"), Toast.LENGTH_LONG).show()
                shownKey = "-"; renderCues()
                Core.diagnostics.sync("media3", "applied remembered timing", mapOf("shiftMs" to shift, "source" to source))
                prep?.done("timing", tr("Remembered from the last time", "Από την προηγούμενη φορά"))
                return
            }
            prep?.later("timing", tr("Checked against the dialogue in the first 2 minutes", "Ελέγχεται με τους διαλόγους στα πρώτα 2 λεπτά"))
            // speech heard for an earlier subtitle times this one at once
            handler.postDelayed(autoSyncRun, if (synchronized(heard) { heard.size } >= 2) 1_000 else StreamSubSync.START_DELAY_MS)
        }
    }

    private fun savePref() { if (streamKey != null || subChoice == "addon") return; val cur = id; val c = subChoice; val o = subOffset; Thread { runCatching { Core.progress.setSubPref(cur, c, o) } }.start() }

    private val imageSubtitleMimes = setOf("application/pgs", "application/vobsub", "application/dvbsubs", "application/x-rawcc")
    private val excludedBuiltInLabel = Regex("(?i)(^|[^a-z])(forced|signs?|songs?|commentary)([^a-z]|$)")

    /** A built-in subtitle track this player can actually draw as readable text (not image subtitles, signs or forced tracks). */
    private fun usableBuiltInTrack(group: androidx.media3.common.Tracks.Group, index: Int): Boolean {
        if (!group.isTrackSupported(index)) return false
        val format = group.getTrackFormat(index)
        if (format.selectionFlags and C.SELECTION_FLAG_FORCED != 0) return false
        val mime = format.sampleMimeType ?: return false
        if (!androidx.media3.common.MimeTypes.isText(mime) || mime in imageSubtitleMimes) return false
        return !excludedBuiltInLabel.containsMatchIn(format.label.orEmpty())
    }

    private fun builtInTargetSelected(target: String): Boolean {
        val p = player ?: return false
        return p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.any { group ->
            (0 until group.length).any { index ->
                group.isTrackSelected(index) && usableBuiltInTrack(group, index) &&
                    AudioLanguages.code(group.getTrackFormat(index).language) == target
            }
        }
    }

    private fun builtinTextTracks() = player?.currentTracks?.groups.orEmpty().filter { it.type == C.TRACK_TYPE_TEXT }
        .flatMap { group -> (0 until group.length).filter { usableBuiltInTrack(group, it) }.map { group to it } }

    private fun chooseBuiltinSubtitle() {
        val current = player ?: return
        val tracks = builtinTextTracks()
        if (tracks.isEmpty()) return
        val labels = tracks.mapIndexed { index, (group, i) ->
            val format = group.getTrackFormat(i)
            listOfNotNull("Track ${index + 1}", AudioLanguages.display(format.language), format.label).distinct().joinToString(" · ")
        }.toTypedArray()
        choose("Subtitles inside the video", labels, tracks.indexOfFirst { (group, i) -> group.isTrackSelected(i) }) { index ->
            val (group, i) = tracks[index]
            applyChoice("builtin")
            current.trackSelectionParameters = current.trackSelectionParameters.buildUpon()
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i)).build()
        }
    }

    private fun subtitleDialog() {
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
        val subtitles = local?.subs.orEmpty()
        val byLang = subtitles.groupBy { it.lang }
        subtitles.forEach { s ->
            val same = byLang[s.lang]?.size ?: 1
            val idx = byLang[s.lang]?.indexOf(s) ?: 0
            val o = syncRec?.optJSONObject(s.file.name)
            val source = o?.str("source") ?: local?.video?.let { SubMeta.read(it.parentFile!!, it.nameWithoutExtension).optJSONObject(s.file.name)?.str("source") }
            val provenance = when (source) { "ai" -> "AI translation"; "OpenSubtitles", "Claude" -> source; else -> null }
            add(listOfNotNull(subLabel(s, idx, same), provenance).joinToString(" · "), SubSyncer.badge(o) ?: "Timing not checked yet", s.file.name)
        }
        addonSubtitleLabel?.let { add(it, null, "addon") }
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
        fun step(label: String, d: Long) = playerButton(label) {
            subOffset = if (d == 0L) 0 else subOffset + d
            showOffset(); shownKey = "-"; renderCues(); savePref()
        }
        row.addView(step("−0.5 s", -500)); row.addView(offsetLabel); row.addView(step("+0.5 s", 500)); row.addView(step("Reset", 0))
        box.addView(row)

        group.setOnCheckedChangeListener { _, checked -> ids[checked]?.let { applyChoice(it) } }
        val picker = onlineSubtitles
        val scroll = ScrollView(this).apply { addView(box) }
        val dialog = GlassAlertDialog.Builder(this).setTitle(el("Subtitles")).setView(scroll)
            .setNeutralButton(el("Appearance")) { _, _ -> showSubtitleAppearance(this, ::applyCaptionStyle) }
            .setPositiveButton(el("Done"), null).create()
        box.addView(playerButton(el(StreamSubSync.MENU_LABEL)) { dialog.dismiss(); listenAndSync() }, 0)
        if (builtinTextTracks().isNotEmpty()) box.addView(playerButton(el("Subtitles inside the video")) {
            dialog.dismiss(); chooseBuiltinSubtitle()
        }, 0)
        if (picker != null) box.addView(playerButton(el("Find subtitles")) {
            dialog.dismiss()
            picker.show { file, track ->
                selectAddonSubtitle(file, track)
                if (!track.translationUpdate) Toast.makeText(this, el("Subtitle selected"), Toast.LENGTH_SHORT).show()
            }
        }, 0)
        dialog.show()
    }

    /**
     * "Sync with the audio" (manual) and the automatic check: hear 60 s stretches of what is playing, one after
     * another, and weigh the subtitle against everything heard (see [AudioSpeech.matchWindows]) until the verdict
     * is clear or [StreamSubSync.MAX_CHUNKS] stretches were heard.
     */
    private fun listenAndSync(auto: Boolean = false) {
        val p = player ?: return
        if (cues.size < 20 || subChoice == "off" || subChoice == "builtin") { if (!auto) Toast.makeText(this, el("Choose a subtitle file first"), Toast.LENGTH_LONG).show(); return }
        if (!p.isPlaying) { if (!auto) Toast.makeText(this, el("Start playing first, in a part with dialogue"), Toast.LENGTH_LONG).show(); return }
        listening?.let { handler.removeCallbacks(it) }
        listenChunks = 0
        emptyStretches = 0
        if (!auto) Toast.makeText(this, el("Listening to the dialogue, usually about 2 minutes. Keep watching, don't skip"), Toast.LENGTH_LONG).show()
        val token = Runnable {}
        listening = token
        Core.diagnostics.sync("media3", if (auto) "automatic check started" else "manual check started",
            mapOf("fromS" to p.currentPosition / 1000, "try" to autoTries, "heardBefore" to synchronized(heard) { heard.size }))
        weighHeard(auto, token)
    }

    /** Weighs the current subtitle against all speech heard (off the UI thread); listens to another stretch if unclear. */
    private fun weighHeard(auto: Boolean, token: Runnable) {
        val subtitle = cues
        val wins = synchronized(heard) { heard.toList() }
        Thread {
            val m = AudioSpeech.matchWindows(subtitle, wins)
            runOnUiThread {
                if (isFinishing || isDestroyed || listening !== token) return@runOnUiThread
                if (m != null) Core.diagnostics.sync("media3", "weighed", mapOf("cues" to subtitle.size, "stretches" to wins.size,
                    "spans" to wins.sumOf { it.spans.size }, "offsetMs" to m.offset, "r" to m.r, "margin" to m.margin,
                    "agree" to m.agree, "accepted" to m.accepted))
                when {
                    m?.accepted == true && cues === subtitle -> { listening = null; applyListened(m, wins, auto) }
                    m?.accepted == true -> weighHeard(auto, token) // the subtitle changed meanwhile: weigh the new one
                    listenChunks >= (if (auto) StreamSubSync.AUTO_CHUNKS else StreamSubSync.MAX_CHUNKS) -> {
                        listening = null
                        Core.diagnostics.sync("media3", "no clear verdict yet", mapOf("try" to autoTries, "stretches" to wins.size,
                            "spans" to wins.sumOf { it.spans.size }, "cues" to subtitle.size,
                            "reason" to if (wins.sumOf { it.spans.size } < AudioSpeech.MIN_POOLED_SPANS) "too little speech" else "no lag stands out"))
                        if (!auto) Toast.makeText(this@PlayerActivity, el("Couldn't match the subtitle to the speech. Try again in a talkative scene."), Toast.LENGTH_LONG).show()
                    }
                    else -> listenStretch(auto)
                }
            }
        }.apply { name = "subtitle-weigh"; priority = Thread.MIN_PRIORITY }.start()
    }

    private fun listenStretch(auto: Boolean) {
        listenChunks++
        speechTap.begin(StreamSubSync.CHUNK_MS)
        val check = object : Runnable {
            override fun run() {
                if (listening !== this) return
                when {
                    speechTap.aborted -> { Core.diagnostics.sync("media3", "stopped: playback was skipped"); if (!auto) Toast.makeText(this@PlayerActivity, el("Sync cancelled (you skipped). Try again."), Toast.LENGTH_LONG).show(); listening = null }
                    speechTap.unsupported -> { Core.diagnostics.sync("media3", "cannot listen", mapOf("reason" to "audio format")); if (!auto) Toast.makeText(this@PlayerActivity, el("This audio format can't be listened to"), Toast.LENGTH_LONG).show(); listening = null }
                    speechTap.finished -> {
                        // Silero VAD takes a moment on a TV box: work it out off the UI thread
                        val token = this
                        Thread {
                            val win = speechTap.result()
                            Core.diagnostics.sync("media3", "listened", mapOf("fromS" to win?.let { it.start / 1000 },
                                "lengthS" to StreamSubSync.CHUNK_MS / 1000, "spans" to win?.spans?.size,
                                "detector" to win?.let { if (it.neural) "Silero" else "energy" },
                                "noSpeech" to (win == null)))
                            runOnUiThread {
                                if (isFinishing || isDestroyed || listening !== token) return@runOnUiThread
                                if (win != null) synchronized(heard) {
                                    heard.removeAll { it.start < win.end && win.start < it.end }
                                    heard += win
                                    while (heard.size > StreamSubSync.MAX_HEARD) heard.removeAt(0)
                                }
                                emptyStretches = if (win == null) emptyStretches + 1 else 0
                                // three stretches in a row with too little speech to weigh: music, or an empty track
                                if (emptyStretches >= 3) {
                                    listening = null
                                    Core.diagnostics.sync("media3", "stopped: no speech heard",
                                        mapOf("stretches" to listenChunks, "reason" to "nothing to weigh against"))
                                    if (!auto) Toast.makeText(this@PlayerActivity, el("Couldn't match the subtitle to the speech. Try again in a talkative scene."), Toast.LENGTH_LONG).show()
                                } else weighHeard(auto, token)
                            }
                        }.apply { name = "subtitle-listen"; priority = Thread.MIN_PRIORITY }.start()
                    }
                    else -> {
                        waited++
                        if (waited % 20 == 0) android.util.Log.i("NemesisSync", "media3 listening: heard ${speechTap.heardMs} ms after ${waited} s, audio buffers ${speechTap.inputs}")
                        handler.postDelayed(this, 1000)
                    }
                }
            }
            private var waited = 0
        }
        listening = check; handler.postDelayed(check, 1000)
    }

    private fun applyListened(m: AudioSpeech.Match, wins: List<AudioSpeech.Win>, auto: Boolean) {
        // The audio sink runs ahead of what is heard: 0.4 s was calibrated on an in-sync title with the energy
        // detector, which itself reads speech ~0.14 s early; Silero has no such bias.
        val neural = wins.count { it.neural } * 2 >= wins.size
        autoDone = true
        val bias = SyncMemory.media3LiveBias(neural)
        val shift = -m.offset + bias
        val source = StreamSubSync.sourceOf(id, streamKey); val used = cues
        // remembered without the live bias: VLC and mpv read the same entry and apply it as it is
        Thread { SyncMemory.put(source, used, m.offset - bias, m.r) }.start()
        Core.diagnostics.sync("media3", "applied", mapOf("shiftMs" to shift, "r" to m.r, "agree" to m.agree, "stretches" to m.windows, "source" to source))
        if (Math.abs(shift) < 300) { subOffset = 0; if (!auto) Toast.makeText(this@PlayerActivity, el("Subtitles are already in time"), Toast.LENGTH_LONG).show() }
        else { subOffset = shift; Toast.makeText(this@PlayerActivity, el("Subtitles shifted ") + "%+.1f s".format(shift / 1000.0).replace("-", "−"), Toast.LENGTH_LONG).show() }
        shownKey = "-"; renderCues(); savePref()
    }

    private var embeddedSubtitle: String? = null
    private var prepTranslatingAt = 0L
    /** The subtitle the automatic check was last started (or decided) for: choice, file, cue count, offset. */
    private var timedKey: String? = null
    /** The automatic check against the dialogue was scheduled (or decided) for the current subtitle. */
    private var soundWatched = false

    /** What the automatic subtitle search is doing, on the preparation checklist. */
    private fun prepSubtitles(progress: OnlineSubtitlePicker.Progress) {
        val screen = prep ?: return
        when (progress) {
            is OnlineSubtitlePicker.Progress.Searching -> screen.running("subs", tr("Searching online", "Αναζήτηση στο διαδίκτυο"))
            is OnlineSubtitlePicker.Progress.Translating -> {
                prepTranslatingAt = android.os.SystemClock.elapsedRealtime()
                screen.running("subs", tr("Translating from ", "Μετάφραση από ") + progress.from)
            }
            is OnlineSubtitlePicker.Progress.Ready -> {
                val t = progress.track
                val target = Core.ai.targetLang()
                val detail = when {
                    t.ai -> tr("Translated from ", "Μετάφραση από ") + (t.reference?.let { listOf(subtitleLanguage(it.lang), el(it.source)).joinToString(" · ") } ?: "")
                    t.lang == target -> listOf(subtitleLanguage(t.lang), el(t.source)).joinToString(" · ")
                    else -> tr("None in ${subtitleLanguage(target)}. Showing ", "Δεν βρέθηκαν. Εμφανίζονται ") + subtitleLanguage(t.lang) + " · " + el(t.source)
                }
                if (t.ai || t.lang == target) screen.done("subs", detail) else screen.failed("subs", detail)
            }
            is OnlineSubtitlePicker.Progress.NotFound -> {
                val inside = embeddedSubtitle
                val saved = local?.subs?.firstOrNull { it.file.name == subChoice }
                if (saved != null) {
                    screen.failed("subs", tr("Showing saved subtitles", "Εμφανίζονται οι αποθηκευμένοι υπότιτλοι") + " · " + subtitleLanguage(saved.lang))
                } else if (inside != null) {
                    screen.failed("subs", tr("None in ${subtitleLanguage(Core.ai.targetLang())}. Showing the built-in ", "Δεν βρέθηκαν. Εμφανίζονται οι ενσωματωμένοι: ") + subtitleLanguage(inside))
                    screen.done("timing", tr("Built into the video", "Ενσωματωμένοι στο βίντεο"))
                } else {
                    screen.failed("subs", tr("No subtitles found", "Δεν βρέθηκαν υπότιτλοι"))
                    screen.skipped("timing")
                }
            }
        }
    }

    private fun prepDisplay(fps: Float, switched: Boolean) {
        val screen = prep ?: return
        if (!screen.has("display") || screen.state("display") != PrepScreen.State.WAITING) return
        if (fps <= 0f && streamKey != null) {
            screen.skipped("display", tr("Keeping the current refresh rate", "Διατήρηση τρέχοντος ρυθμού ανανέωσης"))
            return
        }
        if (fps <= 0f) { screen.later("display", tr("Measured in the first seconds of playback", "Μετριέται στα πρώτα δευτερόλεπτα")); return }
        val hz = String.format(java.util.Locale.ROOT, "%.3f", fps).trimEnd('0').trimEnd('.')
        if (switched) {
            screen.running("display", tr("Switching to $hz Hz", "Αλλαγή σε $hz Hz"))
            handler.postDelayed({ if (prep === screen && screen.state("display") == PrepScreen.State.RUNNING) screen.done("display", tr("Matched to $hz fps", "Ταιριάζει με $hz fps")) }, 2_500)
        } else screen.done("display", tr("$hz fps", "$hz fps"))
    }

    /** Ticks the lines that are found by asking (intro lookup) and starts the video once everything is settled. */
    private fun checkPrep() {
        val screen = prep ?: return
        val p = player ?: return
        if (prepReadyAt == 0L) return
        val now = android.os.SystemClock.elapsedRealtime()
        val readyFor = now - prepReadyAt
        if (screen.has("intro") && screen.state("intro") == PrepScreen.State.WAITING) screen.running("intro", tr("Looking up this episode", "Αναζήτηση για αυτό το επεισόδιο"))
        if (screen.state("intro") == PrepScreen.State.RUNNING) {
            if (introCtl.lookedUp) introCtl.plan()?.let { screen.done("intro", it) } ?: screen.skipped("intro", tr("None found for this episode", "Δεν βρέθηκαν για αυτό το επεισόδιο"))
            else if (readyFor > 8_000) screen.later("intro", tr("Recognised by sound while you watch", "Αναγνωρίζεται από τον ήχο όσο βλέπετε"))
        }
        if (screen.state("audio") == PrepScreen.State.WAITING && readyFor > 3_000) screen.done("audio", null)
        if (screen.state("display") == PrepScreen.State.WAITING && readyFor > 3_000) screen.skipped("display", null)
        // Someone started playback another way (remote, Home Assistant): get out of the way.
        if (p.playWhenReady) { finishPrep(); return }
        // The subtitle search gets 25 s; a translation up to 45 s for its first part. Then the video starts anyway.
        val subs = screen.state("subs")
        val translating = subs == PrepScreen.State.RUNNING && prepTranslatingAt > 0 && now - prepTranslatingAt < 45_000 && readyFor < 75_000
        if ((subs == PrepScreen.State.WAITING || subs == PrepScreen.State.RUNNING) && readyFor > 25_000 && !translating) screen.settleRest()
        val subsSettled = screen.state("subs").let { it != PrepScreen.State.WAITING && it != PrepScreen.State.RUNNING }
        if (subsSettled && screen.state("timing") == PrepScreen.State.WAITING && readyFor > 4_000) {
            if (cues.isEmpty() || subChoice == "builtin" || subChoice == "off") screen.skipped("timing")
            else screen.later("timing", tr("Checked against the dialogue once playing", "Ελέγχεται με τους διαλόγους κατά την προβολή"))
        }
        if (!screen.settled) { prepSettledAt = 0L; return }
        // let the last tick show for a moment
        if (prepSettledAt == 0L) { prepSettledAt = now; return }
        if (now - prepSettledAt >= 700 && p.playbackState == Player.STATE_READY) finishPrep()
    }

    /** Starts the video: when everything is settled, or at once from "Play now". */
    private fun finishPrep() {
        val screen = prep ?: return
        builtInCheck?.let(handler::removeCallbacks); builtInCheck = null; pendingBuiltInTarget = null
        val p = player
        screen.settleRest()
        Core.diagnostics.sync("media3", "prepared", screen.summary() + mapOf("shownMs" to screen.shownFor))
        prep = null
        handler.removeCallbacks(prepTick)
        screen.dismiss()
        if (p == null) return
        if (p.duration > 0) introCtl.startAfter(p.currentPosition, p.duration)?.let { p.seekTo(it) }
        p.playWhenReady = true
        ui.loading(p.playbackState == Player.STATE_BUFFERING)
    }

    private fun playNext(ended: Boolean = false) {
        save()
        // Settings > Player > Auto-Play: at the end of an episode, stop instead of starting the next one.
        if (ended && !Core.cfg.autoplayNext) { finish(); return }
        val key = streamKey
        if (key != null && OnlinePlayback.isEpisode(id)) {
            onlinePlayback.next(id, key, ended)
            return
        }
        val next = nextId
        if (next != null) PlaybackLauncher.replace(this, "media3", next, null, null, false)
        else if (ended) finish()
    }

    private fun resumePosition(current: Player, requested: Long): Long? =
        if (current.duration > 0 || current.currentPosition > 0) current.currentPosition.coerceAtLeast(0)
        else requested.takeIf { it >= 0 }

    private fun save() {
        val p = player ?: return
        if (p.duration <= 0 || !Regex("^tt\\d+(:\\d+:\\d+)?$").matches(id)) return
        val pos = p.currentPosition / 1000.0; val dur = p.duration / 1000.0
        val cur = id
        Thread { runCatching { Core.progress.set(cur, pos, dur) } }.start()
        Core.history.reportWhilePlaying(cur, p.currentPosition, p.duration)
    }

    private fun release() {
        handler.removeCallbacks(prepTick); builtInCheck?.let(handler::removeCallbacks); builtInCheck = null; pendingBuiltInTarget = null; prep?.dismiss(); prep = null
        noPictureWatch?.let(handler::removeCallbacks); noPictureWatch = null
        onlinePlayback.close()
        handler.removeCallbacks(ticker)
        handler.removeCallbacks(subTicker)
        handler.removeCallbacks(autoSyncRun)
        listening?.let { handler.removeCallbacks(it) }
        listening = null
        handler.removeCallbacks(introTick)
        introCtl.persist()
        player?.release()
        player = null
        casting?.close()
        casting = null
        onlineSubtitles?.close()
        onlineSubtitles = null
    }

    override fun onPause() {
        super.onPause(); save(); reportToAccount()
        if (!(pipRequested || inPip || isInPictureInPictureMode)) player?.pause() // a PiP window keeps playing
    }

    private fun canPip() = packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private fun enterPip() {
        if (!canPip() || isInPictureInPictureMode) return
        val size = player?.videoSize
        val ratio = if (size != null && size.width > 0 && size.height > 0) (size.width.toFloat() / size.height).coerceIn(0.5f, 2.39f) else 16f / 9f
        pipRequested = true
        pipRequested = try {
            enterPictureInPictureMode(android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational((ratio * 1000).toInt(), 1000)).build())
        } catch (_: Exception) { false }
    }

    /** Home / recents while playing: keep watching in a small window. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (player?.isPlaying == true) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        pipRequested = false
        if (isInPictureInPictureMode) { ui.visible = false; introBtn.visibility = android.view.View.GONE }
        else showChrome()
    }

    /** The PiP window was dismissed (its X button): stop playback and close. */
    override fun onStop() {
        super.onStop()
        if (inPip) { player?.pause(); finish() }
    }

    /** Resume point → library account (so Continue watching matches what you watched offline). */
    private fun reportToAccount() {
        val p = player ?: return
        if (p.duration <= 0 || !Regex("^tt\\d+(:\\d+:\\d+)?$").matches(id)) return
        val cur = id; val pos = p.currentPosition; val dur = p.duration
        if (pos.toDouble() / dur > 0.92) return // finished → markWatched handles it
        Thread { runCatching { Core.history.reportPosition(cur, pos, dur) } }.start()
    }
    override fun onDestroy() { PlayerRemote.detach(this); Playing.stopped(); handler.removeCallbacks(uiTick); handler.removeCallbacks(hideChrome); save(); release(); super.onDestroy() }
}

internal data class InitialSubtitle(val choice: String, val fallbackLanguage: String? = null)

internal fun initialSubtitle(want: String?, saved: List<Library.Sub>, target: String, automatic: Boolean): InitialSubtitle {
    if (want != null && (want == "off" || want == "builtin" || saved.any { it.file.name == want }))
        return InitialSubtitle(want)
    val preferred = if (automatic) saved.firstOrNull { it.lang == target } else null
    val selected = preferred ?: saved.firstOrNull() ?: return InitialSubtitle("builtin")
    // Keep an automatically chosen source visible while looking for the target language.
    return InitialSubtitle(selected.file.name, selected.lang.takeIf { automatic && it != target })
}
