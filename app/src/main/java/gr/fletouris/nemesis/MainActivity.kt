package gr.fletouris.nemesis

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

private const val LIBRARY_POLL_MS = 60_000L

class MainActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private lateinit var root: FrameLayout
    private val surfaceColor = Color.rgb(6, 7, 17)          // matches the web canvas (#060711) in dark theme
    private val surfaceLight = Color.rgb(238, 240, 250)     // matches the light canvas (#EEF0FA)
    @Volatile private var foreground = false
    // On a TV the soft keyboard never opens just because a text field gained focus: the field is reached with the
    // remote like any other control, and OK/Enter opens the keyboard when the user actually wants to type.
    @Volatile private var tvKeyboard = false
    @Volatile private var editableFocused = false
    @Volatile private var imeVisible = false
    @Volatile private var keyboardRequested = false
    @Volatile private var navSoundsOn = true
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

    /** 6.20: keep the Android system bars and WebView canvas in step with the interface light/dark theme. */
    private fun applySystemTheme(light: Boolean) {
        val color = if (light) surfaceLight else surfaceColor
        window.statusBarColor = color
        window.navigationBarColor = color
        root.setBackgroundColor(color)
        web.setBackgroundColor(color)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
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
        val code = event.keyCode
        // Back pressed while the player was still closing belongs to the player. Without this the extra press
        // left the title page as soon as it appeared.
        if (code == android.view.KeyEvent.KEYCODE_BACK && event.downTime < backFrom) return true
        if (code == android.view.KeyEvent.KEYCODE_SEARCH || code == android.view.KeyEvent.KEYCODE_VOICE_ASSIST) {
            if (event.action == android.view.KeyEvent.ACTION_UP) startVoiceSearch()
            return true
        }
        if (tvKeyboard && editableFocused && !imeVisible &&
            (code == android.view.KeyEvent.KEYCODE_DPAD_CENTER || code == android.view.KeyEvent.KEYCODE_ENTER || code == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER)) {
            if (event.action == android.view.KeyEvent.ACTION_UP && event.repeatCount == 0) showKeyboardForField()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** TV remote OK/Enter on a focused text field: open the Android keyboard now (and only now). */
    private fun showKeyboardForField() {
        if (!tvKeyboard || !editableFocused) return
        NavSounds.play("enter")
        keyboardRequested = true
        val imm = getSystemService(android.view.inputmethod.InputMethodManager::class.java)
        web.requestFocus()
        web.post {
            if (!(tvKeyboard && editableFocused && keyboardRequested)) return@post
            val asked = runCatching { imm.showSoftInput(web, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT) }.getOrDefault(false)
            if (!asked) refocusField()
            else web.postDelayed({ if (keyboardRequested && editableFocused && !imeVisible) refocusField() }, 220)
        }
    }

    /** WebView reliably raises its keyboard when an editable field takes focus again. */
    private fun refocusField() {
        if (tvKeyboard && editableFocused && keyboardRequested) {
            web.evaluateJavascript("window.__atlasRefocusField && window.__atlasRefocusField()", null)
        }
    }

    /** After the field is left the keyboard must not stay around; the next field starts silent again. */
    private fun resetFieldKeyboard() {
        keyboardRequested = false
        if (!tvKeyboard) return
        val imm = getSystemService(android.view.inputmethod.InputMethodManager::class.java)
        runCatching { imm.hideSoftInputFromWindow(web.windowToken, 0) }
    }

    /** True while the keyboard is showing because the user asked for it in a text field with OK/Enter. */
    private fun keyboardAllowed(): Boolean = !tvKeyboard || (editableFocused && keyboardRequested)

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        subtitleImportId = savedInstanceState?.getString("claudeSubtitleId")
        Core.init(this)
        tvKeyboard = packageManager.hasSystemFeature("android.software.leanback")
        NavSounds.prepare(applicationContext)
        navSoundsOn = Core.cfg.navSounds
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = surfaceColor
        window.navigationBarColor = surfaceColor

        root = FrameLayout(this).apply { setBackgroundColor(surfaceColor) }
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
        // On a TV, or wherever the screen saver is on, the screen stays on while the app is open; the screen saver
        // protects it from burn-in and lets it sleep after a while. Phones and tablets lock normally otherwise.
        applyKeepScreenOn(false)
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            val shown = insets.isVisible(WindowInsetsCompat.Type.ime())
            imeVisible = shown
            if (shown && !keyboardAllowed()) {
                // WebView raises the keyboard whenever a text field gains focus. On a TV focus is just remote
                // navigation, so put it straight back down; OK/Enter on the field sets keyboardRequested first.
                val imm = getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                v.post { if (imeVisible && !keyboardAllowed()) runCatching { imm.hideSoftInputFromWindow(web.windowToken, 0) } }
            } else if (!shown && keyboardRequested && !editableFocused) {
                keyboardRequested = false
            }
            insets
        }
        // Android may close the app while the player runs (low-memory TV boxes): reopen the page that was showing,
        // which is the title's details page after playback was started, instead of Home.
        val restored = savedInstanceState?.getString("webPage")?.takeIf { Regex("^#/[A-Za-z0-9/:._%-]*$").matches(it) && !it.startsWith("#/play/") && !it.startsWith("#/launch/") }
        if (restored != null) web.loadUrl("http://127.0.0.1:${Core.PORT}/$restored") else openStart(intent)
        EpisodeAlerts.schedule(this, Core.cfg.episodeAlerts)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // When AtlasMedia is the home app, Back navigates inside the app and never exits it at the top level.
                val asHome = Core.cfg.homeBackStays && HomeScreen.isSelected(this@MainActivity)
                web.evaluateJavascript("(window.appBack && window.appBack()) ? 'handled' : 'exit'") { r ->
                    if (r?.contains("exit") == true && !asHome) {
                        isEnabled = false; onBackPressedDispatcher.onBackPressed(); isEnabled = true
                    }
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

    /** nemesis://play/<movie|series>/<id> (Google TV row, Home Assistant, adb): start playback straight away. */
    private fun playLink(intent: Intent): String? {
        // "Search for … on AtlasMedia Player" from Google Assistant or the system search.
        if (intent.action == Intent.ACTION_SEARCH || intent.action == "com.google.android.gms.actions.SEARCH_ACTION") {
            val q = intent.getStringExtra(SearchManager.QUERY)?.trim().orEmpty().take(100)
            return if (q.isEmpty()) "search" else "search/${Uri.encode(q)}"
        }
        val data = intent.data ?: return null
        if (data.scheme == "nemesis" && data.host == "open") {
            // nemesis://open/title/series/tt123 opens a page (Home Assistant, tests).
            val path = data.path.orEmpty()
            return if (Regex("^/[a-z]+(/[A-Za-z0-9:._-]+){0,3}$").matches(path)) path.removePrefix("/") else null
        }
        if (data.scheme != "nemesis" || data.host != "play") return null
        val id = data.lastPathSegment ?: return null
        if (!Regex("^tt\\d+(:\\d+:\\d+)?$").matches(id)) return null
        val type = data.pathSegments.firstOrNull()?.takeIf { it == "movie" || it == "series" } ?: if (':' in id) "series" else "movie"
        return "launch/$type/$id"
    }

    private fun isHomeIntent(intent: Intent): Boolean =
        intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (isHomeIntent(intent)) {
            // Pressing Home while another app (or a player) was in front returns to AtlasMedia's home page (optional).
            if (Core.cfg.homeReturnHome) web.evaluateJavascript("window.launcherHome && window.launcherHome()", null)
            return
        }
        val link = playLink(intent)
        if (link != null) web.evaluateJavascript("location.hash = '#/$link'", null)
        else if (intent.getBooleanExtra("calendar", false)) openStart(intent)
    }

    /** Set when another screen (a player, a trailer) covers this one, until this window has focus again. */
    private var returning = false
    /** Back presses that started before this time (uptime) are ignored. */
    private var backFrom = 0L

    private fun followServer() = Core.nemesis.startLive {
        runCatching { Core.browse.refreshHistory() }
        runOnUiThread { if (foreground) web.evaluateJavascript("window.serverChanged && window.serverChanged()", null) }
    }

    private val networkBack = object : android.net.ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: android.net.Network) { runOnUiThread { if (foreground) followServer() } }
    }

    /** Asks the server for changes every minute on screen, in case the live connection missed one. */
    private val libraryPoll = object : Runnable {
        override fun run() {
            if (!foreground) return
            Core.history.schedule(force = true)
            web.postDelayed(this, LIBRARY_POLL_MS)
        }
    }

    override fun onResume() {
        super.onResume()
        // Undo the pause from onPause before the page draws again.
        web.onResume()
        showFullscreen()
        foreground = true
        Updater.foreground = true
        Core.history.onRefresh = {
            runOnUiThread { if (foreground) web.evaluateJavascript("window.serverChanged && window.serverChanged()", null) }
        }
        ConfigReplication.onApplied = {
            runOnUiThread { if (foreground) web.evaluateJavascript("window.settingsChanged && window.settingsChanged()", null) }
        }
        Core.history.schedule()
        Core.startServer()
        RemoteKeys.onForeground(this)
        Core.cfg.refreshDir(); Core.library.invalidate()
        web.evaluateJavascript("window.appResume && window.appResume()", null)
        web.evaluateJavascript("window.saverSuspend && window.saverSuspend(false)", null)
        applyKeepScreenOn(false)
        HomeChannel.refresh(this)
        // Live updates from the AtlasMedia Server while the player is on screen: refetch, then let the page redraw.
        Core.nemesis.flushSoon()
        followServer()
        // After standby the network often returns later than the screen: connect again as soon as it does.
        runCatching { getSystemService(android.net.ConnectivityManager::class.java).registerDefaultNetworkCallback(networkBack) }
        web.removeCallbacks(libraryPoll)
        web.postDelayed(libraryPoll, LIBRARY_POLL_MS)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) showFullscreen()
        if (hasFocus && returning) {
            returning = false
            backFrom = android.os.SystemClock.uptimeMillis() + 400
        }
    }

    private fun showFullscreen() {
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onPause() {
        foreground = false
        returning = true
        Updater.foreground = false
        Core.history.onRefresh = null
        ConfigReplication.onApplied = null
        Core.nemesis.stopLive()
        web.removeCallbacks(libraryPoll)
        runCatching { getSystemService(android.net.ConnectivityManager::class.java).unregisterNetworkCallback(networkBack) }
        // 4.1: hidden apps lock again as soon as AtlasMedia Player leaves the screen (including after opening one of them)
        MyApps.lockAll()
        web.evaluateJavascript("window.appsRelock && window.appsRelock()", null)
        web.evaluateJavascript("window.saverSuspend && window.saverSuspend(true)", null)
        // The page is off screen but its renderer is not: it keeps its compositor, its animations and the textures
        // of the whole library page alive, and on a 2 GB box that is taken from whatever is in front — a video in
        // another app, or Greek TV Lite opened from My Apps. Same pairing as TrailerActivity; onResume() undoes it.
        web.onPause()
        super.onPause()
    }

    /** Keeps the screen on as the settings ask, unless the screen saver has reached its "let the TV sleep" step. */
    private fun applyKeepScreenOn(sleeping: Boolean) {
        val flag = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (Core.cfg.keepScreenOn && !sleeping) window.addFlags(flag) else window.clearFlags(flag)
    }

    override fun onDestroy() {
        selectedFile?.onReceiveValue(null)
        selectedFile = null
        if (isFinishing) NavSounds.release()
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
        GlassAlertDialog.Builder(this)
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
        GlassAlertDialog.Builder(this)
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
        /** The page tells us when a text field is focused or left, so TV OK/Enter knows when to open the keyboard. */
        @JavascriptInterface fun editableFocus(focused: Boolean) = runOnUiThread {
            editableFocused = focused
            if (!focused) resetFieldKeyboard()
        }

        @JavascriptInterface fun setNavSounds(enabled: Boolean) = runOnUiThread { navSoundsOn = enabled }

        /** 6.20: match Android system bars to the web interface theme. */
        @JavascriptInterface fun setChromeTheme(light: Boolean) = runOnUiThread { applySystemTheme(light) }

        /** Short interface tones: "move" when focus changes item, "enter" when OK opens it. */
        @JavascriptInterface fun navSound(kind: String) = runOnUiThread { if (navSoundsOn) NavSounds.play(kind) }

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
            // Play inside AtlasMedia Player; the YouTube app (with its profile chooser) is only a fallback.
            if (!runCatching { TrailerActivity.open(this@MainActivity, ytId) }.getOrDefault(false)) TrailerActivity.openExternally(this@MainActivity, ytId)
        }
        @JavascriptInterface fun isTelevision(): Boolean = packageManager.hasSystemFeature("android.software.leanback")
        @JavascriptInterface fun isHomeApp(): Boolean = HomeScreen.isDefault(this@MainActivity)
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
        /** Opens the AIOStreams configure page inside the app; its install link is saved as the stream source. */
        @JavascriptInterface fun setupAioStreams(instance: String) = runOnUiThread { AioSetupActivity.open(this@MainActivity, instance) }
        @JavascriptInterface fun voiceSearch() = runOnUiThread { startVoiceSearch() }
        /** Screen saver: true once it has reached its last step, so Android may turn the screen off. */
        @JavascriptInterface fun screenSleep(sleeping: Boolean) = runOnUiThread { applyKeepScreenOn(sleeping) }
    }
}
