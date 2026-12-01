package gr.fletouris.stremioffline

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.content.pm.PackageManager
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

class MainActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private val surfaceColor = Color.rgb(17, 16, 28)

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
            webChromeClient = WebChromeClient()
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
        // the screen never dims or sleeps while StremiOffline is open (downloads and browsing, as well as the player)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(b.left, b.top, b.right, b.bottom); insets
        }
        openStart(intent)
        EpisodeAlerts.schedule(this, Core.cfg.episodeAlerts)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                web.evaluateJavascript("(window.appBack && window.appBack()) ? 'handled' : 'exit'") { r ->
                    if (r?.contains("exit") == true) { isEnabled = false; onBackPressedDispatcher.onBackPressed(); isEnabled = true }
                }
            }
        })

    }

    private fun openStart(intent: Intent) {
        val entry = playLink(intent) ?: if (intent.getBooleanExtra("calendar", false)) "calendar" else "home"
        web.loadUrl("http://127.0.0.1:${Core.PORT}/#/$entry")
    }

    /** stremioffline://play/<movie|series>/<id> (Google TV row, Home Assistant, adb): start playback straight away. */
    private fun playLink(intent: Intent): String? {
        val data = intent.data ?: return null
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
        Core.startServer()
        Core.cfg.refreshDir(); Core.library.invalidate()
        web.evaluateJavascript("window.appResume && window.appResume()", null)
    }

    private fun openStorageSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))) }
            .onFailure { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
    }

    inner class Bridge {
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
            if (!Regex("^[A-Za-z0-9_-]{6,20}$").matches(ytId)) return@runOnUiThread
            for (url in listOf("vnd.youtube:$ytId", "https://www.youtube.com/watch?v=$ytId")) {
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return@runOnUiThread } catch (_: Exception) { }
            }
            android.widget.Toast.makeText(this@MainActivity, "No app on this device can open the trailer.", android.widget.Toast.LENGTH_LONG).show()
        }
        @JavascriptInterface fun isTelevision(): Boolean = packageManager.hasSystemFeature("android.software.leanback")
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
    }
}
