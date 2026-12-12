package gr.fletouris.stremioffline

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import java.io.File

/** App-wide singletons. */
object Core {
    const val PORT = 7700
    lateinit var app: Context; private set
    lateinit var cfg: Config; private set
    lateinit var client: AddonClient; private set
    lateinit var library: Library; private set
    lateinit var genres: Genres; private set
    lateinit var subs: Subtitles; private set
    lateinit var cands: Candidates; private set
    lateinit var dl: Downloader; private set
    lateinit var browse: Browse; private set
    lateinit var progress: Progress; private set
    lateinit var account: LibraryAccount; private set
    lateinit var nemesis: NemesisAccount; private set
    lateinit var syncer: SubSyncer; private set
    lateinit var history: History; private set
    lateinit var intros: IntroSkip; private set
    lateinit var ai: AiSubs; private set
    internal lateinit var diagnostics: Diagnostics; private set
    internal lateinit var claudeSubtitles: ClaudeSubtitleExchange; private set
    lateinit var gpt: ChatGptAuth
    lateinit var xai: XaiAuth; private set
    private var server: ApiServer? = null
    /** The app's API, also used by [RemoteSetup] for paired phone and computer browsers. */
    fun api(): ApiServer? = server
    @Volatile private var ready = false

    /** Loads Silero VAD (pure Kotlin) and proves it runs; the energy speech detector stays in use if it can't. */
    private fun loadSilero() {
        runCatching {
            val vad = SileroVad(app.assets.open("silero_vad.bin").use { it.readBytes() })
            vad.probabilities(FloatArray(SileroVad.RATE)) // one second of silence: proves it works here
            AudioSpeech.silero = vad
            android.util.Log.i("NemesisSync", "Silero VAD ready")
        }.onFailure { android.util.Log.w("NemesisSync", "Silero VAD unavailable: $it") }
    }

    @Synchronized fun init(ctx: Context) {
        if (ready) return
        app = ctx.applicationContext
        val data = File(app.filesDir, "data").apply { mkdirs() }
        Categories.init(data)
        diagnostics = Diagnostics(File(data, "diagnostics")).also { it.installCrashLogger() }
        cfg = Config(app)
        client = AddonClient(cfg)
        library = Library(cfg, client)
        genres = Genres(client, library, data)
        subs = Subtitles(cfg, client)
        claudeSubtitles = ClaudeSubtitleExchange(library, subs, File(data, "claude-exports"))
        cands = Candidates(data)
        dl = Downloader(data, cfg, client, library, subs) { startService() }
        syncer = SubSyncer(cfg, subs, library).also { dl.syncer = it }
        dl.cands = cands
        val aiStore = AiStore(File(app.filesDir, "ai-providers.json"))
        gpt = ChatGptAuth(File(app.filesDir, "ai-creds"), client.http)
        xai = XaiAuth(File(app.filesDir, "ai-creds"), client.http)
        aiStore.describe = { entry -> if (entry.kind == "chatgpt") gpt.summary(entry.credId) else xai.summary(entry.credId) }
        aiStore.restoreChatGptSlot(gpt.singleSavedRegistration())
        ai = AiSubs(cfg, subs, aiStore, AiTranslator(aiStore, client.http, gpt, xai).also { it.diagnostics = diagnostics }, library, syncer,
            File(app.cacheDir, "ai-subtitles")) { dl.notice(it) }.also { dl.ai = it }
        gpt.onReauthorized = ai.translator::chatGptReconnected
        browse = Browse(cfg, client, library, cands, dl, genres)
        progress = Progress(data) { id -> Thread { onFinished(id) }.start() }
        nemesis = NemesisAccount(app, client)
        account = LibraryAccount(nemesis)
        nemesis.flushSoon()
        history = History(cfg, account, client, data) { progress }
        browse.history = history
        intros = IntroSkip(data, client, library)
        dl.onDownloaded = { id -> intros.analyze(id) }
        // Silero VAD for timing subtitles against the speech (falls back to the energy detector when it can't load)
        Thread { loadSilero() }.apply { name = "vad-load"; priority = Thread.MIN_PRIORITY }.start()
        ready = true
        ConfigReplication.start()
        RemoteSetup.init(data)
        // 3.0.1: every download is (re)synced once by the current engine — audio-based, split-aware
        Thread {
            Thread.sleep(20_000)
            syncer.resyncLibrary { n, fixed -> dl.notice("Subtitles re-synced for $n download(s) with the 3.0 engine" + if (fixed > 0) " · $fixed corrected" else " · all in sync") }
        }.apply { priority = Thread.MIN_PRIORITY; name = "subtitle-resync" }.start()
        // 3.2: find the opening credits of downloaded episodes in the background
        Thread { Thread.sleep(90_000); intros.sweep() }.apply { priority = Thread.MIN_PRIORITY; name = "intro-sweep" }.start()
        // Test streams: anything played under three minutes should not count as watched anywhere.
        Thread { Thread.sleep(12_000); runCatching { purgeShortPlays() }.onFailure { android.util.Log.w("NemesisSync", "test stream cleanup: $it") } }
            .apply { priority = Thread.MIN_PRIORITY; name = "test-stream-cleanup" }.start()
        startServer()
    }

    @Synchronized fun startServer() {
        if (server?.isAlive == true) return
        server = ApiServer(app, PORT).also {
            runCatching { it.start(fi.iki.elonen.NanoHTTPD.SOCKET_READ_TIMEOUT, true) }
                .onFailure { error -> diagnostics.error("Local server startup", error) }
        }
    }

    /**
     * While a browser sign-in is waiting for its redirect to http://127.0.0.1:1455, the app must stay awake: Android
     * freezes background apps after a few seconds, and the browser then cannot reach the page.
     */
    @Volatile var signInUntil = 0L
    fun keepAwakeForSignIn(minutes: Int) { signInUntil = System.currentTimeMillis() + minutes * 60_000L; startService() }
    fun signInFinished() { signInUntil = 0L }

    fun startService() {
        runCatching { ContextCompat.startForegroundService(app, Intent(app, DownloadService::class.java)) }
    }

    /**
     * Test streams: a title played for less than three minutes is not something the user watched. Local resume
     * points are dropped on every start; the account is cleaned once, because that is a write to the cloud.
     */
    private fun purgeShortPlays() {
        val prefs = app.getSharedPreferences("library-cleanup", Context.MODE_PRIVATE)
        val local = history.purgeLocalShortPlays()
        if (local > 0) dl.notice("Ignored $local test stream${if (local == 1) "" else "s"} watched for under three minutes")
        if (!account.signedIn || prefs.getBoolean("test-streams-v1", false)) return
        val removed = history.purgeShortPlays().optInt("account")
        if (removed > 0) dl.notice("Removed $removed test stream${if (removed == 1) "" else "s"} from your account history")
        prefs.edit().putBoolean("test-streams-v1", true).apply()
    }

    /** Smart Downloads: finished an episode → download the next one (and optionally delete the watched one). */
    private fun onFinished(id: String) {
        runCatching { history.markWatched(id) }
        val p = U.parseId(id)
        if (!p.isEpisode) return
        if (cfg.smartDownloads) runCatching {
            val next = browse.nextEpisodeId(id)
            if (next != null && library.find(next) == null && dl.activeFor(next) == null) {
                browse.downloadAuto("series", next)
                val n = U.parseId(next)
                dl.notice("Smart Downloads: downloading ${U.epCode(n.season!!, n.episode!!)}")
            }
        }.onFailure { dl.notice("Smart Downloads: ${it.message}") }
        if (cfg.deleteWatched && library.find(id) != null) runCatching {
            library.delete(id); progress.clear(id)
            dl.notice("Smart Downloads: removed watched ${U.epCode(p.season!!, p.episode!!)}")
        }
    }
}

class NemesisApp : Application() {
    override fun onCreate() { super.onCreate(); Core.init(this); ActivityReporter.install(this) }
}
