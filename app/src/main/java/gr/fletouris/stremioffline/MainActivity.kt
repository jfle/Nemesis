package gr.fletouris.stremioffline

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ContentValues
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.content.pm.PackageManager
import android.provider.MediaStore
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import android.app.SearchManager
import android.speech.RecognizerIntent
import org.json.JSONObject
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

class MainActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private val surfaceColor = Color.rgb(17, 16, 28)
    @Volatile private var foreground = false
    private val checkingChatGpt = java.util.concurrent.atomic.AtomicBoolean()
    private val chatGptHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val chatGptCheck = object : Runnable {
        override fun run() {
            renewChatGpt()
            chatGptHandler.postDelayed(this, 60_000)
        }
    }
    private var selectedFile: ValueCallback<Array<Uri>>? = null
    private val openFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        selectedFile?.onReceiveValue(uri?.let { arrayOf(it) })
        selectedFile = null
    }
    private var subtitleImportId: String? = null
    private val openSubtitle = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val id = subtitleImportId
        subtitleImportId = null
        if (uri != null && id != null) importClaudeSubtitle(id) {
            val stream = contentResolver.openInputStream(uri) ?: error("The subtitle could not be opened.")
            stream.use(ClaudeSubtitleExchange::readBounded)
        }
    }
    private val speech = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
        if (!text.isNullOrEmpty()) web.evaluateJavascript("window.voiceSearchResult && window.voiceSearchResult(${JSONObject.quote(text)})", null)
    }

    /** Voice search with the remote's microphone or the tablet's, in the interface language. */
    private fun startVoiceSearch() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (Core.cfg.uiLanguage == "el") "el-GR" else "en-US")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, tr("Say a movie or series", "Πείτε μια ταινία ή σειρά"))
        runCatching { speech.launch(intent) }.onFailure {
            android.widget.Toast.makeText(this, tr("Voice search isn't available on this device", "Η φωνητική αναζήτηση δεν είναι διαθέσιμη σε αυτή τη συσκευή"), android.widget.Toast.LENGTH_LONG).show()
        }
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_SEARCH || event.keyCode == android.view.KeyEvent.KEYCODE_VOICE_ASSIST) {
            if (event.action == android.view.KeyEvent.ACTION_UP) startVoiceSearch()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        subtitleImportId = savedInstanceState?.getString("claudeSubtitleId")
        Core.init(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = surfaceColor
        window.navigationBarColor = surfaceColor

        val root = FrameLayout(this).apply { setBackgroundColor(surfaceColor) }
        web = WebView(this).apply {
            setBackgroundColor(surfaceColor)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(message: android.webkit.ConsoleMessage): Boolean {
                    if (message.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR) {
                        val file = Uri.parse(message.sourceId().orEmpty()).lastPathSegment
                        if (file in setOf("app.js", "navigation.js", "i18n.js")) {
                            Core.diagnostics.error("Interface error in $file (line)", code = message.lineNumber())
                        }
                    }
                    return super.onConsoleMessage(message)
                }

                override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                    if (Uri.parse(view.url.orEmpty()).host != "127.0.0.1" ||
                        params.acceptTypes.none { "application/json" in it || ".json" in it }) return false
                    selectedFile?.onReceiveValue(null)
                    selectedFile = callback
                    runCatching { openFile.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }.onFailure {
                        selectedFile = null
                        callback.onReceiveValue(null)
                        android.widget.Toast.makeText(this@MainActivity, el("File selection is unavailable on this device."), android.widget.Toast.LENGTH_LONG).show()
                    }
                    return true
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                    val u = req.url
                    if (u.host == "127.0.0.1") return false
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, u)) }
                    return true
                }
            }
            addJavascriptInterface(Bridge(), "Android")
        }
        root.addView(web, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        // the screen never dims or sleeps while Nemesis Player is open (downloads and browsing, as well as the player)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(b.left, b.top, b.right, b.bottom); insets
        }
        // Android may close the app while the player runs (low-memory TV boxes): reopen the page that was showing,
        // which is the title's details page after playback was started, instead of Home.
        val restored = savedInstanceState?.getString("webPage")?.takeIf { Regex("^#/[A-Za-z0-9/:._%-]*$").matches(it) && !it.startsWith("#/play/") && !it.startsWith("#/launch/") }
        if (restored != null) web.loadUrl("http://127.0.0.1:${Core.PORT}/$restored") else openStart(intent)
        EpisodeAlerts.schedule(this, Core.cfg.episodeAlerts)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                web.evaluateJavascript("(window.appBack && window.appBack()) ? 'handled' : 'exit'") { r ->
                    if (r?.contains("exit") == true) { isEnabled = false; onBackPressedDispatcher.onBackPressed(); isEnabled = true }
                }
            }
        })

    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("claudeSubtitleId", subtitleImportId)
        Uri.parse(web.url.orEmpty()).takeIf { it.host == "127.0.0.1" }?.fragment?.let { outState.putString("webPage", "#$it") }
    }

    private fun openStart(intent: Intent) {
        val entry = playLink(intent) ?: if (intent.getBooleanExtra("calendar", false)) "calendar" else "home"
        web.loadUrl("http://127.0.0.1:${Core.PORT}/#/$entry")
    }

    /** stremioffline://play/<movie|series>/<id> (Google TV row, Home Assistant, adb): start playback straight away. */
    private fun playLink(intent: Intent): String? {
        // "Search for … on Nemesis Player" from Google Assistant or the system search.
        if (intent.action == Intent.ACTION_SEARCH || intent.action == "com.google.android.gms.actions.SEARCH_ACTION") {
            val q = intent.getStringExtra(SearchManager.QUERY)?.trim().orEmpty().take(100)
            return if (q.isEmpty()) "search" else "search/${Uri.encode(q)}"
        }
        val data = intent.data ?: return null
        if (data.scheme == "stremioffline" && data.host == "open") {
            // stremioffline://open/title/series/tt123 opens a page (Home Assistant, tests).
            val path = data.path.orEmpty()
            return if (Regex("^/[a-z]+(/[A-Za-z0-9:._-]+){0,3}$").matches(path)) path.removePrefix("/") else null
        }
        if (data.scheme != "stremioffline" || data.host != "play") return null
        val id = data.lastPathSegment ?: return null
        if (!Regex("^tt\\d+(:\\d+:\\d+)?$").matches(id)) return null
        val type = data.pathSegments.firstOrNull()?.takeIf { it == "movie" || it == "series" } ?: if (':' in id) "series" else "movie"
        return "launch/$type/$id"
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val link = playLink(intent)
        if (link != null) web.evaluateJavascript("location.hash = '#/$link'", null)
        else if (intent.getBooleanExtra("calendar", false)) openStart(intent)
    }

    override fun onResume() {
        super.onResume()
        showFullscreen()
        foreground = true
        Core.startServer()
        Core.cfg.refreshDir(); Core.library.invalidate()
        web.evaluateJavascript("window.appResume && window.appResume()", null)
        HomeChannel.refresh(this)
        chatGptHandler.post(chatGptCheck)
        // Live updates from the Nemesis Server while the player is on screen: refetch, then let the page redraw.
        Core.nemesis.flushSoon()
        Core.nemesis.startLive {
            runCatching { Core.browse.accountLibrary(force = true) }
            runOnUiThread { if (foreground) web.evaluateJavascript("window.serverChanged && window.serverChanged()", null) }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) showFullscreen()
    }

    private fun showFullscreen() {
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onPause() {
        foreground = false
        Core.nemesis.stopLive()
        chatGptHandler.removeCallbacks(chatGptCheck)
        // 4.1: hidden apps lock again as soon as Nemesis Player leaves the screen (including after opening one of them)
        MyApps.lockAll()
        web.evaluateJavascript("window.appsRelock && window.appsRelock()", null)
        super.onPause()
    }

    private fun renewChatGpt() {
        val store = Core.ai.store
        val accounts = store.entries.filter { it.enabled && it.kind == "chatgpt" && it.credId.isNotBlank() }
            .map { it.credId }.distinct()
        if (accounts.isEmpty() || !checkingChatGpt.compareAndSet(false, true)) return
        Thread({
            try {
                for (id in accounts) {
                    if (!foreground) break
                    runCatching { Core.gpt.accessToken(id) }
                    if (!foreground || store.mode == "off" ||
                        store.entries.none { it.enabled && it.kind == "chatgpt" && it.credId == id }) continue
                    val reconnect = runCatching { Core.gpt.startAutomatic(id) }.getOrNull() ?: continue
                    if (reconnect.optBoolean("listening")) runOnUiThread {
                        if (!foreground || isFinishing || isDestroyed) return@runOnUiThread
                        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(reconnect.getString("url")))) }.onFailure {
                            android.widget.Toast.makeText(this, el("Reconnect ChatGPT in Settings → AI subtitles."), android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                    break
                }
            } finally {
                checkingChatGpt.set(false)
            }
        }, "chatgpt-renew").start()
    }

    override fun onDestroy() {
        selectedFile?.onReceiveValue(null)
        selectedFile = null
        super.onDestroy()
    }

    private fun openStorageSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))) }
            .onFailure { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
    }

    private fun exportClaudeSubtitle(id: String) {
        Toast.makeText(this, el("Preparing subtitle…"), Toast.LENGTH_SHORT).show()
        Thread({
            val result = runCatching {
                val export = Core.claudeSubtitles.prepare(id)
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, export.name)
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("Could not save the export in Downloads.")
                try {
                    val stream = contentResolver.openOutputStream(uri) ?: error("Could not open the export file.")
                    stream.use { it.write(export.text.toByteArray(Charsets.UTF_8)) }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    check(contentResolver.update(uri, values, null, null) == 1) { "Could not finish saving the export." }
                    Core.claudeSubtitles.rememberExport(id, export)
                    uri
                } catch (error: Exception) {
                    runCatching { contentResolver.delete(uri, null, null) }
                    throw error
                }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onFailure { Toast.makeText(this, it.message ?: "Subtitle export failed.", Toast.LENGTH_LONG).show() }
                    .onSuccess(::showClaudeExport)
            }
        }, "claude-subtitle-export").start()
    }

    private fun showClaudeExport(uri: Uri) {
        AlertDialog.Builder(this)
            .setTitle(tr("Subtitle saved in Downloads", "Ο υπότιτλος αποθηκεύτηκε στις Λήψεις"))
            .setMessage(tr("Attach the text file in Claude and ask it to follow the instructions in the file.",
                "Επισυνάψτε το αρχείο κειμένου στο Claude και ζητήστε του να ακολουθήσει τις οδηγίες του αρχείου."))
            .setPositiveButton(tr("Open Claude", "Άνοιγμα Claude")) { _, _ ->
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://claude.ai/new"))) }
                    .onFailure { Toast.makeText(this, tr("Open claude.ai on another device.", "Ανοίξτε το claude.ai σε άλλη συσκευή."), Toast.LENGTH_LONG).show() }
            }
            .setNeutralButton(tr("Share file", "Κοινοποίηση αρχείου")) { _, _ ->
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newRawUri("Subtitle", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching { startActivity(Intent.createChooser(send, tr("Share subtitle", "Κοινοποίηση υποτίτλου"))) }
                    .onFailure { Toast.makeText(this, tr("Find the file in Downloads.", "Βρείτε το αρχείο στις Λήψεις."), Toast.LENGTH_LONG).show() }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun importClaudeSubtitle(id: String, read: () -> ByteArray) {
        Thread({
            val result = runCatching { Core.claudeSubtitles.importTranslation(id, read()) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val message = result.fold(
                    { tr("Greek subtitle added to this download.", "Ο ελληνικός υπότιτλος προστέθηκε στη λήψη.") },
                    { it.message ?: "Subtitle import failed." },
                )
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                if (result.isSuccess) web.evaluateJavascript("window.appResume && window.appResume()", null)
            }
        }, "claude-subtitle-import").start()
    }

    private fun pasteClaudeSubtitle(id: String) {
        val field = EditText(this).apply {
            hint = tr("Paste SRT text", "Επικόλληση κειμένου SRT")
            minLines = 4
            maxLines = 10
        }
        AlertDialog.Builder(this)
            .setTitle(tr("Import Greek subtitle", "Εισαγωγή ελληνικού υποτίτλου"))
            .setView(field)
            .setPositiveButton(tr("Import", "Εισαγωγή")) { _, _ ->
                val text = field.text.toString()
                importClaudeSubtitle(id) { text.toByteArray(Charsets.UTF_8) }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    inner class Bridge {
        @JavascriptInterface fun exportSubtitleForClaude(id: String) = runOnUiThread { exportClaudeSubtitle(id) }

        @JavascriptInterface fun importSubtitleFromClaude(id: String, paste: Boolean) = runOnUiThread {
            if (paste) {
                pasteClaudeSubtitle(id)
            } else if (subtitleImportId == null) {
                subtitleImportId = id
                runCatching { openSubtitle.launch(arrayOf("*/*")) }.onFailure {
                    subtitleImportId = null
                    pasteClaudeSubtitle(id)
                }
            }
        }

        @JavascriptInterface fun play(id: String) = runOnUiThread {
            PlaybackLauncher.open(this@MainActivity, id)
        }

        @JavascriptInterface fun playOnline(id: String, candidate: String) = runOnUiThread {
            PlaybackLauncher.open(this@MainActivity, id, candidate)
        }

        @JavascriptInterface fun choosePlayer(id: String) = runOnUiThread {
            PlaybackLauncher.choose(this@MainActivity, id)
        }
        @JavascriptInterface fun openTrailer(ytId: String) = runOnUiThread {
            // Play inside Nemesis Player; the YouTube app (with its profile chooser) is only a fallback.
            if (!runCatching { TrailerActivity.open(this@MainActivity, ytId) }.getOrDefault(false)) TrailerActivity.openExternally(this@MainActivity, ytId)
        }
        @JavascriptInterface fun isTelevision(): Boolean = packageManager.hasSystemFeature("android.software.leanback")
        @JavascriptInterface fun setScreenPinned(pin: Boolean) = runOnUiThread {
            runCatching { if (pin) startLockTask() else stopLockTask() }
                .onFailure { Toast.makeText(this@MainActivity, "Screen pinning is unavailable on this device.", Toast.LENGTH_SHORT).show() }
        }
        @JavascriptInterface fun isScreenPinned(): Boolean =
            getSystemService(android.app.ActivityManager::class.java).lockTaskModeState != android.app.ActivityManager.LOCK_TASK_MODE_NONE
        @JavascriptInterface fun hasStorage(): Boolean = Core.cfg.hasAllFiles()
        @JavascriptInterface fun requestStorage() = runOnUiThread { openStorageSettings() }
        @JavascriptInterface fun canRequestNotifications(): Boolean =
            Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        @JavascriptInterface fun requestNotifications() = runOnUiThread {
            if (canRequestNotifications()) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            }
        }
        @JavascriptInterface fun version(): String = BuildConfig.VERSION_NAME
        @JavascriptInterface fun voiceSearch() = runOnUiThread { startVoiceSearch() }
    }
}
