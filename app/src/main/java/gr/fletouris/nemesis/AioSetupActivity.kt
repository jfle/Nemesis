package gr.fletouris.nemesis

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject

/**
 * Sets up the stream source without copying links: the configure page of the AIOStreams instance the user names
 * (any instance; ElfHosted's public one is only the example) opens inside AtlasMedia Player. When the user presses Install (or Copy URL) at the end, the install link is caught
 * here, saved as the stream source and the page closes. Nothing else from the page is kept.
 */
class AioSetupActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private var done = false

    companion object {
        private const val EXTRA_URL = "instance"

        fun open(ctx: Context, instance: String) = ctx.startActivity(Intent(ctx, AioSetupActivity::class.java).putExtra(EXTRA_URL, instance))

        /** An AIOStreams instance address the user typed, as an https page to open, or null. */
        internal fun instancePage(raw: String?): String? {
            val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val withScheme = if (Regex("^[a-z][a-z0-9+.-]*://", RegexOption.IGNORE_CASE).containsMatchIn(value)) value else "https://$value"
            val uri = runCatching { java.net.URI(withScheme) }.getOrNull() ?: return null
            if (!uri.scheme.equals("https", true) || uri.host.isNullOrBlank() || uri.userInfo != null) return null
            return withScheme
        }

        /** The manifest link inside what the configure page tries to open or copy, or null. */
        internal fun installLink(raw: String?): String? {
            val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            // Stremio Web install links carry the manifest as a parameter: …/#/addons?addon=<encoded manifest url>
            Regex("[?&]addon=([^&#]+)").find(value)?.groupValues?.get(1)
                ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() }
                ?.let { return installLink(it) }
            if (!Regex("/manifest\\.json(\\?|$)", RegexOption.IGNORE_CASE).containsMatchIn(value)) return null
            return EmbeddedStreams.manifestUrl(value)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.rgb(16, 16, 22)); setPadding(pad, pad / 2, pad, pad / 2)
            addView(TextView(this@AioSetupActivity).apply {
                setTextColor(Color.WHITE); textSize = 15f
                text = el("Set up AIOStreams, then press Install at the end. AtlasMedia saves the link by itself.")
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(Button(this@AioSetupActivity).apply { text = el("Cancel"); setOnClickListener { finish() } })
        }
        web = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            addJavascriptInterface(Bridge(), "NemesisAio")
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val url = request.url.toString()
                    installLink(url)?.let { capture(it); return true }
                    // Other apps' links (stremio://… without a manifest, intent://, mailto:) are not opened from here.
                    return request.url.scheme?.lowercase() !in setOf("http", "https")
                }
                override fun onPageFinished(view: WebView, url: String?) {
                    // "Copy URL" buttons write the link to the clipboard; pass a copy to AtlasMedia as well.
                    view.evaluateJavascript("""(function(){try{var c=navigator.clipboard;if(!c||c.__nemesis)return;var w=c.writeText.bind(c);
                        c.writeText=function(t){try{NemesisAio.copied(String(t))}catch(e){}return w(t)};c.__nemesis=1;}catch(e){}})();""", null)
                }
            }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(web, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        })
        val page = instancePage(intent.getStringExtra(EXTRA_URL)) ?: run {
            Toast.makeText(this, el("Enter the https address of an AIOStreams instance."), Toast.LENGTH_LONG).show(); finish(); return
        }
        web.loadUrl(page)
    }

    private inner class Bridge {
        @JavascriptInterface fun copied(text: String) { installLink(text)?.let { runOnUiThread { capture(it) } } }
    }

    private fun capture(manifest: String) {
        if (done) return
        done = true
        val saved = runCatching { Core.cfg.update(JSONObject().put("streamProviders", JSONArray(listOf(manifest)))) }
        if (saved.isSuccess) {
            Core.library.invalidate()
            Toast.makeText(this, el("AIOStreams link saved. Your stream rules apply to its results."), Toast.LENGTH_LONG).show()
            finish()
        } else {
            done = false
            Toast.makeText(this, saved.exceptionOrNull()?.message ?: el("This link could not be saved."), Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Back navigates inside the configure page first.")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }
}
