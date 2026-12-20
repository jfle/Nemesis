package gr.fletouris.nemesis

import android.content.pm.ActivityInfo
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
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
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File
import java.util.Locale

/** VLC engine for saved video and direct URLs. Both built-in engines write to the same resume store. */
class VlcPlayerActivity : AppCompatActivity() {
    private var engine: LibVLC? = null
    private var player: MediaPlayer? = null
    private var id = ""
    private var key: String? = null
    private val onlinePlayback by lazy { OnlinePlayback(this, "vlc") }
    private val subSync by lazy {
        StreamSubSync(this, StreamSubSync.extractorListener(id, key) { duration }, { lastPosition }, { playbackReady && player?.isPlaying == true && duration > 0 && subDelayMs == 0L }, "vlc") { shift ->
            subDelayMs = shift
            player?.setSpuDelay(shift * 1000)
        }
    }
    private var nextButton: Button? = null
    private var introButton: Button? = null
    private var introAction: (() -> Unit)? = null
    private lateinit var introCtl: IntroController
    private var onlineSubtitles: OnlineSubtitlePicker? = null
    private var casting: CastPlayback? = null
    private val attachedSubtitles = mutableMapOf<File, Int>()
    private var selectedAddonSubtitle: java.io.File? = null
    private var selectedAddonLanguage: String? = null
    private var playbackReady = false
    private var pendingSubtitle: Pair<java.io.File, Subtitles.OnlineTrack>? = null
    private lateinit var play: ImageButton
    private lateinit var ui: PlayerOverlay
    private lateinit var progress: SeekBar
    private lateinit var elapsed: TextView
    private lateinit var chrome: LinearLayout
    private var inPip = false
    private var pipRequested = false
    private lateinit var header: LinearLayout
    private val handler = Handler(Looper.getMainLooper())
    private var seeking = false
    private var lastPosition = 0L
    private var duration = 0L
    private var resume = 0L
    private var ended = false
    private var savedAt = 0L
    private val preferences by lazy { getSharedPreferences("player_appearance", MODE_PRIVATE) }
    private val speeds = floatArrayOf(.75f, 1f, 1.25f, 1.5f, 2f)
    private val ticker = object : Runnable {
        override fun run() {
            val current = player ?: return
            if (current.length > 0) duration = current.length
            if (!ended && current.time >= 0) lastPosition = current.time
            if (!seeking && duration > 0) progress.progress = (lastPosition * 1000 / duration).toInt().coerceIn(0, 1000)
            progress.isEnabled = duration > 0 && current.isSeekable
            showTime(lastPosition)
            introCtl.tick(duration > 0 && current.isPlaying)
            nextButton?.visibility = if (duration > 0 && ((duration - lastPosition) in 0..40_000 || introCtl.creditsStart().let { it > 0 && lastPosition >= it })) android.view.View.VISIBLE else android.view.View.GONE
            nextButton?.text = nextLabel(duration - lastPosition)
            if (current.isPlaying && android.os.SystemClock.elapsedRealtime() - savedAt >= 5000) save(false)
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Playing.started()
        super.onCreate(savedInstanceState)
        Core.init(this)
        id = intent.getStringExtra("id").orEmpty()
        key = intent.getStringExtra("candidate")
        val online = PlaybackLauncher.candidate(id, key)
        val onlineKey = key
        val renewed = intent.getBooleanExtra("renewed", false)
        val local = if (key == null) Core.library.find(id) else null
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
        val video = VLCVideoLayout(this)
        root.addView(video, FrameLayout.LayoutParams(-1, -1))
        val parsed = U.parseId(id)
        val title = Core.library.title(parsed.imdbId)?.info?.optString("name").orEmpty()
        val episode = if (parsed.isEpisode) U.epCode(parsed.season!!, parsed.episode!!) else ""
        val episodeInfo = if (parsed.isEpisode) Core.library.title(parsed.imdbId)?.episodes?.get("${parsed.season}:${parsed.episode}") else null
        ui = PlayerOverlay(this) { finish() }
        PlayerRemote.attach(this, { seek(it) }, { onlineKey != null && OnlinePlayback.isEpisode(id) }) {
            if (onlineKey != null) { save(false); onlinePlayback.next(id, onlineKey, ended = false) }
        }
        ui.mediaId = id
        ui.source = if (onlineKey == null) "downloaded" else "online"
        ui.playerKind = "vlc"
        ui.subtitles = {
            val track = runCatching { player?.spuTrack }.getOrNull()
            if (track == null || track < 0) "Off"
            else (selectedAddonLanguage ?: "Track $track") + " ($subDelayMs ms)"
        }
        ui.progressProvider = { lastPosition to duration }
        ui.resolutionProvider = { runCatching { player?.currentVideoTrack?.height ?: 0 }.getOrDefault(0) }
        ui.setTitles(title.ifBlank { tr("Online playback", "Online αναπαραγωγή") }, listOf(episode, episodeInfo?.title.orEmpty()).filter { it.isNotBlank() }.joinToString(" · "))
        ui.setPlayer("VLC")
        header = ui.header
        if (title.isBlank()) ui.loadOnlineTitles(id)
        val castControls = ui.extras
        val url = online?.str("url")?.takeIf { PlaybackLauncher.headers(online).isEmpty() }
        casting = CastPlayback(this, url, local?.video, { title.ifBlank { "AtlasMedia Player" } }, { player?.time ?: 0 }, {
            selectedAddonSubtitle?.let { CastPlayback.Caption(it, selectedAddonLanguage ?: "und", subDelayMs) }
                ?: local?.subs?.firstOrNull()?.let { CastPlayback.Caption(it.file, it.lang) }
        }, { player?.pause() }).also { it.attach(castControls, ::button) }

        chrome = ui.bottom
        ui.left.addView(ui.icon(R.drawable.ic_player_rewind, "−${Core.cfg.seekSeconds}s") { seek(lastPosition - SeekControls.stepMs) })
        play = ui.icon(R.drawable.ic_player_pause, tr("Pause", "Παύση"), big = true) { togglePlayback() }
        ui.left.addView(play)
        ui.left.addView(ui.icon(R.drawable.ic_player_forward, "+${Core.cfg.seekSeconds}s") { seek(lastPosition + SeekControls.stepMs) })
        if (onlineKey != null && OnlinePlayback.isEpisode(id)) ui.left.addView(ui.icon(R.drawable.ic_player_next, tr("Next episode", "Επόμενο επεισόδιο")) {
            save(false); onlinePlayback.next(id, onlineKey, ended = false)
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
        ui.saver.resume = { togglePlayback() }
        if (onlineKey != null && OnlinePlayback.isEpisode(id)) {
            nextButton = button(tr("Next episode", "Επόμενο επεισόδιο")) {
                save(false)
                onlinePlayback.next(id, onlineKey, ended = false)
            }.also { next ->
                next.visibility = android.view.View.GONE
                root.addView(next, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply {
                    bottomMargin = dp(150)
                    marginEnd = dp(8)
                })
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
        video.setOnClickListener {
            if (chrome.visibility == android.view.View.VISIBLE) { handler.removeCallbacks(hideChrome); hideChrome.run() } else showChrome()


        }

        setContentView(root)
        handler.postDelayed(hideChrome, 6000)
        val requested = intent.getLongExtra("resumeAt", -1)
        if (requested >= 0) resume = requested
        else resume = Resume.startMs(id)
        showTime(0)
        try {
            val vlc = LibVLC(this, subtitleStyleOptions())
            engine = vlc
            val controller = MediaPlayer(vlc)
            player = controller
            controller.attachViews(video, null, true, true)
            if (Core.cfg.passthrough) runCatching { controller.setAudioDigitalOutputEnabled(true) }
            val uri = local?.video?.let(Uri::fromFile) ?: Uri.parse(online!!.getString("url"))
            val media = Media(vlc, uri)
            try {
                // Hardware decoding: fast HEVC and clean frames after a seek (VLC falls back to software by itself).
                media.setHWDecoderEnabled(true, false)
                media.addOption(":no-avcodec-corrupted")
                // High-bitrate streams arrive in bursts over Wi-Fi. A 2 GB box needs a deeper network buffer to
                // ride them out, and a longer file cache for local UHD files.
                val lowMemory = DeviceProbe.lowMemory(this@VlcPlayerActivity)
                media.addOption(":network-caching=${if (lowMemory) 4000 else 2000}")
                media.addOption(":file-caching=${if (lowMemory) 1500 else 800}")
                if (local != null) media.addOption(":no-sub-autodetect-file")
                media.addOption(":audio-language=${AudioLanguages.allowed(Core.cfg.audioLanguage).joinToString(",")}")
                media.addOption(":sub-language=${Core.cfg.subtitleLangs.joinToString(",")}")
                for ((name, value) in PlaybackLauncher.headers(online)) {
                    when (name.lowercase(Locale.ROOT)) {
                        "user-agent" -> media.addOption(":http-user-agent=$value")
                        "referer" -> media.addOption(":http-referrer=$value")
                    }
                }
                controller.media = media
            } finally {
                media.release()
            }
            controller.setEventListener { event ->
                when (event.type) {
                    MediaPlayer.Event.Buffering -> ui.loading(event.buffering < 100f)
                    MediaPlayer.Event.Playing -> {
                        onlinePlayback.resume(id, onlineKey, lastPosition)
                        ui.loading(false)
                        if (!playbackReady && online != null && onlineKey != null) {
                            val media = controller.media
                            val audio = try {
                                (0 until (media?.trackCount ?: 0)).mapNotNull { media?.getTrack(it) as? IMedia.AudioTrack }
                            } finally {
                                media?.release()
                            }
                            val allowed = AudioLanguages.allowed(Core.cfg.audioLanguage)
                            val track = allowed.firstNotNullOfOrNull { lang -> audio.firstOrNull { AudioLanguages.code(it.language) == lang } }
                            if (track != null) controller.setAudioTrack(track.id)
                            if (track == null && online.optString("type") in setOf("movie", "series") &&
                                audio.any { AudioLanguages.code(it.language) != "und" }) {
                                controller.pause()
                                onlinePlayback.failed(id, onlineKey, lastPosition.takeIf { it > 0 } ?: resume, "No matching audio on this stream", wrongAudio = true)
                                return@setEventListener
                            }
                            OnlinePlayback.remember(online)
                        }
                        ui.setPlaying(play, true)
                        val firstStart = !playbackReady
                        playbackReady = true
                        var saved = local?.subs?.firstOrNull()
                        if (firstStart && Core.cfg.autoOnlineSubs && pendingSubtitle == null) {
                            val media = controller.media
                            val embeddedTracks = try {
                                (0 until (media?.trackCount ?: 0)).mapNotNull { media?.getTrack(it) as? IMedia.SubtitleTrack }
                            } finally { media?.release() }
                            val embedded = Core.cfg.subtitleLangs.firstNotNullOfOrNull { language ->
                                embeddedTracks.firstOrNull { AudioLanguages.code(it.language) == language }
                            }
                            val target = Core.ai.targetLang()
                            if (saved?.lang != target && embedded != null && AudioLanguages.code(embedded.language) == target)
                                saved = null
                            if (saved == null && (embedded != null || online != null)) controller.setSpuTrack(embedded?.id ?: -1)
                            onlineSubtitles?.selectPreferred({ duration.takeIf { it > 0 } ?: controller.length },
                                saved?.lang ?: embedded?.let { AudioLanguages.code(it.language) },
                                embeddedTracks.map { AudioLanguages.code(it.language) }.distinct()) { file, track ->
                                attachSubtitle(controller, file, track, false)
                            }
                        }
                        if (firstStart) saved?.let { attachSubtitleFile(controller, it.file, it.lang, false) }
                        pendingSubtitle?.let { (file, track) -> attachSubtitle(controller, file, track, false) }
                        pendingSubtitle = null
                        if (resume > 0 && controller.isSeekable) {
                            controller.setTime(resume)
                            resume = 0
                        }
                        applyPlayback()
                    }
                    MediaPlayer.Event.Paused -> {
                        onlinePlayback.paused()
                        ui.setPlaying(play, false)
                    }
                    MediaPlayer.Event.Vout -> controller.currentVideoTrack?.let { v ->
                        if (v.frameRateDen > 0 && v.frameRateNum > 0) FrameRate.match(this, v.frameRateNum.toFloat() / v.frameRateDen)
                    }
                    MediaPlayer.Event.EndReached -> {
                        ended = true
                        if (duration <= 0) duration = controller.length
                        lastPosition = duration
                        save(false)
                        if (onlineKey != null && OnlinePlayback.isEpisode(id) && Core.cfg.autoplayNext) onlinePlayback.next(id, onlineKey, ended = true)
                        else finish()
                    }
                    MediaPlayer.Event.EncounteredError -> {
                        Core.diagnostics.error("VLC playback")
                        val position = lastPosition.takeIf { it > 0 } ?: resume.takeIf { it > 0 }
                        if (onlineKey == null && PlaybackLauncher.fallback(this, "vlc", id, null, position)) Unit
                        else if (onlineKey == null) GlassAlertDialog.Builder(this).setTitle(el("VLC couldn't play this video"))
                            .setPositiveButton(el("Switch player")) { _, _ -> choosePlayer() }
                            .setNegativeButton(el("Close")) { _, _ -> finish() }.show()
                        else if (!renewed) onlinePlayback.recover(id, onlineKey, position, automatic = true)
                        else onlinePlayback.failed(id, onlineKey, position, "VLC couldn't play this stream")
                    }
                }
            }
            controller.play()
            handler.post(ticker)
            introCtl.load(id)
        } catch (e: RuntimeException) {
            Core.diagnostics.error("VLC startup", e)
            if (!PlaybackLauncher.fallback(this, "vlc", id, key, resume)) {
                Toast.makeText(this, el("VLC could not start. Try Media3."), Toast.LENGTH_LONG).show()
                finish()
            }
        } catch (e: LinkageError) {
            Core.diagnostics.error("VLC unavailable", e)
            if (!PlaybackLauncher.fallback(this, "vlc", id, key, resume)) {
                Toast.makeText(this, el("VLC is unavailable on this device. Try Media3."), Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    /** Settings > Player > Subtitles (size, colour, background, outline), the same in all three players. */
    private fun subtitleStyleOptions(): ArrayList<String> {
        val c = Core.cfg
        val rgb = runCatching { android.graphics.Color.parseColor(c.subColor) and 0xFFFFFF }.getOrDefault(0xFFFFFF)
        return arrayListOf(
            "--sub-text-scale=${(100 * Config.SUB_SCALES[c.subSize.coerceIn(0, 4)] / 1.15f).toInt()}",
            "--freetype-color=$rgb",
            "--freetype-background-color=0",
            "--freetype-background-opacity=${when (c.subBackground) { "none" -> 0; "solid" -> 255; else -> 150 }}",
            "--freetype-outline-color=0",
            "--freetype-outline-thickness=${when (c.subOutline) { "none" -> 0; "outline" -> 4; else -> 2 }}",
            "--freetype-shadow-opacity=${if (c.subOutline == "shadow") 160 else 0}",
        )
    }

    private fun bar() = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(4), dp(8), dp(4))
        setBackgroundColor(0xEE171420.toInt())
    }

    private fun button(label: String, onClick: () -> Unit) = playerControl(this, label, onClick)

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun startPlayback(current: MediaPlayer) {
        onlinePlayback.resume(id, key, lastPosition)
        current.play()
    }

    private fun togglePlayback() {
        val current = player ?: return
        if (current.isPlaying) current.pause() else startPlayback(current)
    }

    private fun seek(target: Long) {
        val current = player ?: return
        if (duration <= 0 || !current.isSeekable) return
        lastPosition = target.coerceIn(0, duration)
        current.setTime(lastPosition)
    }

    private fun showTime(position: Long) {
        fun clock(time: Long): String {
            val seconds = time / 1000
            return "%d:%02d".format(Locale.ROOT, seconds / 60, seconds % 60)
        }
        ui.setTime(position, duration)
    }

    private fun tracks(audio: Boolean) {
        val current = player ?: return
        val choices = (if (audio) current.audioTracks else current.spuTracks).orEmpty()
        if (!audio) {
            showSubtitleMenu(this, buildList {
                onlineSubtitles?.let { picker -> add("Find subtitles" to {
                    pendingSubtitle = null
                    picker.show { file, track -> attachSubtitle(current, file, track, true) }
                }) }
                add(StreamSubSync.MENU_LABEL to {
                    showSubtitleSyncOptions(this@VlcPlayerActivity, { subSync.now() }, ::subtitleTiming)
                })
                add("Appearance" to {
                    showSubtitleAppearance(this@VlcPlayerActivity) {
                        android.widget.Toast.makeText(this@VlcPlayerActivity,
                            el("VLC applies subtitle appearance the next time playback opens."), android.widget.Toast.LENGTH_LONG).show()
                    }
                })
                val local = if (key == null) Core.library.find(id) else null
                val saved = local?.subs.orEmpty()
                for (sub in saved) {
                    val prefix = if (selectedAddonSubtitle == sub.file) "✓ " else ""
                    add((prefix + subtitleLanguage(sub.lang) + " · ${sub.n}") to {
                        onlineSubtitles?.cancelAutomatic()
                        attachSubtitleFile(current, sub.file, sub.lang, true)
                    })
                }
                for (track in choices.filter { it.id >= 0 && (it.id !in supersededSubtitleIds || it.id == current.spuTrack) &&
                    it.id !in attachedSubtitles.filterKeys { file -> saved.any { it.file == file } }.values }) {
                    add((if (track.id == current.spuTrack) "✓ ${track.name}" else track.name) to { selectNativeSubtitle(current, track.id) })
                }
                add("Off" to { selectNativeSubtitle(current, -1) })
            })
            return
        }
        if (choices.isEmpty()) {
            Toast.makeText(this, "No audio tracks available", Toast.LENGTH_SHORT).show()
            return
        }
        GlassAlertDialog.Builder(this).setTitle("Audio tracks")
            .setSingleChoiceItems(elAll(choices.map { it.name }.toTypedArray()), choices.indexOfFirst { it.id == current.audioTrack }) { dialog, index ->
                current.setAudioTrack(choices[index].id)
                dialog.dismiss()
            }.setNegativeButton(el("Close"), null).show()
    }

    private fun selectNativeSubtitle(current: MediaPlayer, track: Int) {
        onlineSubtitles?.cancelAutomatic()
        pendingSubtitle = null
        current.setSpuTrack(track)
        val file = attachedSubtitles.entries.firstOrNull { it.value == track }?.key
        selectedAddonSubtitle = file
        selectedAddonLanguage = file?.let { attachedLanguages[it] }
        if (file != null) subSync.watch(file) else subSync.clear()
    }

    private val attachedLanguages = mutableMapOf<File, String>()
    private val supersededSubtitleIds = mutableSetOf<Int>()

    private fun attachSubtitle(current: MediaPlayer, file: java.io.File, track: Subtitles.OnlineTrack, manual: Boolean) {
        if (!playbackReady && !manual) {
            pendingSubtitle = file to track
            return
        }
        val previous = current.spuTrack
        attachSubtitleFile(current, file, track.lang, manual && !track.translationUpdate, update = track.translationUpdate,
            knownTiming = Core.subs.knownTiming(track, file))
        if (track.translationUpdate && selectedAddonSubtitle == file && previous >= 0) supersededSubtitleIds.add(previous)
    }

    private fun attachSubtitleFile(current: MediaPlayer, file: File, lang: String, manual: Boolean, update: Boolean = false, knownTiming: String? = null) {
        val known = attachedSubtitles[file]
        val before = current.spuTrack
        val loaded = if (known == null) current.addSlave(IMedia.Slave.Type.Subtitle, Uri.fromFile(file), true)
            else current.setSpuTrack(known)
        if (loaded) {
            val after = current.spuTrack
            if (after >= 0 && after != before) attachedSubtitles[file] = after
            attachedLanguages[file] = lang
            selectedAddonSubtitle = file
            selectedAddonLanguage = lang
            subSync.watch(file, update, knownTiming)
            if (manual) Toast.makeText(this, el("Subtitle selected"), Toast.LENGTH_SHORT).show()
        } else if (manual) {
            Toast.makeText(this, el("VLC couldn’t load that subtitle."), Toast.LENGTH_LONG).show()
        }
    }

    private val hideChrome = Runnable { if (::chrome.isInitialized) { currentFocus?.clearFocus(); chrome.visibility = android.view.View.GONE; header.visibility = android.view.View.GONE } }
    private lateinit var remoteSeek: RemoteSeek

    private fun showChrome() {
        chrome.visibility = android.view.View.VISIBLE; header.visibility = android.view.View.VISIBLE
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
        if (offset != null && player?.isSeekable == true) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN) { remoteSeek.press(offset); if (!hidden) { handler.removeCallbacks(hideChrome); handler.postDelayed(hideChrome, 6000) } }
            return true
        }
        if (event.action == android.view.KeyEvent.ACTION_DOWN && ::chrome.isInitialized) {
            if (event.keyCode == android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) { togglePlayback(); return true }
            if (event.keyCode == android.view.KeyEvent.KEYCODE_MEDIA_PLAY) { player?.let(::startPlayback); return true }
            if (event.keyCode == android.view.KeyEvent.KEYCODE_MEDIA_PAUSE) { player?.pause(); return true }
            if (event.keyCode == android.view.KeyEvent.KEYCODE_MEDIA_STOP) { finish(); return true }
            if (!focusShown) when (event.keyCode) {
                android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER -> { togglePlayback(); return true }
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
        GlassAlertDialog.Builder(this).setTitle(el("Playback")).setItems(elAll(options.toTypedArray())) { _, index ->
            if (options[index] == IntroController.MENU_LABEL) { introCtl.showOpeningOptions(this); return@setItems }
            if (options[index] == "Choose another stream") {
                key?.let { onlinePlayback.recover(id, it, lastPosition, automatic = false) }
                return@setItems
            }
            if (index == 2) { choosePlayer(); return@setItems }
            val setting = if (index == 0) "speed" else "pictureFit"
            val options = if (index == 0) arrayOf("0.75×", "Normal", "1.25×", "1.5×", "2×") else arrayOf("Fit screen", "Zoom to fill")
            val preset = preferences.getInt(setting, if (index == 0) 1 else 0).coerceIn(options.indices)
            GlassAlertDialog.Builder(this).setTitle(if (index == 0) "Playback speed" else "Picture fit")
                .setSingleChoiceItems(elAll(options), preset) { dialog, value ->
                    preferences.edit().putInt(setting, value).apply()
                    applyPlayback()
                    dialog.dismiss()
                }.setNegativeButton(el("Cancel"), null).show()
        }.setNegativeButton(el("Close"), null).show()
    }

    private var subDelayMs = 0L

    private fun subtitleTiming() {
        fun label() = "Subtitle delay: %+.1f s".format(Locale.ROOT, subDelayMs / 1000.0)
        val dialog = GlassAlertDialog.Builder(this).setTitle(label())
            .setPositiveButton(el("Later +0.5 s"), null)
            .setNegativeButton(el("Earlier −0.5 s"), null)
            .setNeutralButton(el("Done"), null).create()
        dialog.setOnShowListener {
            fun change(delta: Long) {
                subDelayMs += delta
                player?.setSpuDelay(subDelayMs * 1000)
                dialog.setTitle(label())
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { change(500) }
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { change(-500) }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { dialog.dismiss() }
        }
        dialog.show()
    }

    private fun applyPlayback() {
        player?.apply {
            rate = speeds[preferences.getInt("speed", 1).coerceIn(speeds.indices)]
            videoScale = if (preferences.getInt("pictureFit", 0) == 1) MediaPlayer.ScaleType.SURFACE_FIT_SCREEN
                else MediaPlayer.ScaleType.SURFACE_BEST_FIT
        }
    }

    private fun choosePlayer() {
        PlaybackLauncher.choose(this, id, key, "vlc")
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
        player?.let { current ->
            if (!ended && current.time >= 0) lastPosition = current.time
            if (current.length > 0) duration = current.length
            if (!(pipRequested || inPip || isInPictureInPictureMode)) current.pause() // a PiP window keeps playing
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

    /** Home / recents while playing: keep watching in a small window. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (player?.isPlaying == true) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        pipRequested = false
        ui.visible = !isInPictureInPictureMode
        if (isInPictureInPictureMode) introButton?.visibility = android.view.View.GONE
    }

    /** The PiP window was dismissed (its X button): stop playback and close. */
    override fun onStop() {
        super.onStop()
        if (inPip) { player?.pause(); finish() }
    }

    override fun onDestroy() {
        PlayerRemote.detach(this)
        Playing.stopped()
        subSync.close()
        onlinePlayback.close()
        handler.removeCallbacks(ticker)
        player?.apply { setEventListener(null); stop(); detachViews(); release() }
        player = null
        engine?.release()
        engine = null
        casting?.close()
        onlineSubtitles?.close()
        super.onDestroy()
    }
}
