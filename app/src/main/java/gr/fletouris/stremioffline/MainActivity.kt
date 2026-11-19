package gr.fletouris.stremioffline

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

class MainActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private var askedStorage = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Core.init(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        web = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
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
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(b.left, b.top, b.right, b.bottom); insets
        }
        web.loadUrl("http://127.0.0.1:${Core.PORT}/#/downloads")

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                web.evaluateJavascript("(window.appBack && window.appBack()) ? 'handled' : 'exit'") { r ->
                    if (r?.contains("exit") == true) { isEnabled = false; onBackPressedDispatcher.onBackPressed(); isEnabled = true }
                }
            }
        })

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    override fun onResume() {
        super.onResume()
        Core.startServer()
        Core.cfg.refreshDir(); Core.library.invalidate()
        web.evaluateJavascript("window.appResume && window.appResume()", null)
        if (!Core.cfg.hasAllFiles() && !askedStorage) { askedStorage = true; askStorage() }
    }

    private fun askStorage() {
        AlertDialog.Builder(this)
            .setTitle("Allow file access")
            .setMessage("StremiOffline saves downloads to Internal storage › StremiOffline so they survive reinstalls and you can see them in My Files. Please allow \"All files access\" on the next screen.")
            .setPositiveButton("Continue") { _, _ -> openStorageSettings() }
            .setNegativeButton("Not now", null)
            .show()
    }

    private fun openStorageSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))) }
            .onFailure { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
    }

    inner class Bridge {
        @JavascriptInterface fun play(id: String) = runOnUiThread { startActivity(Intent(this@MainActivity, PlayerActivity::class.java).putExtra("id", id)) }
        @JavascriptInterface fun hasStorage(): Boolean = Core.cfg.hasAllFiles()
        @JavascriptInterface fun requestStorage() = runOnUiThread { openStorageSettings() }
        @JavascriptInterface fun version(): String = BuildConfig.VERSION_NAME
    }
}
