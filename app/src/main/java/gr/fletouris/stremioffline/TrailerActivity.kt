package gr.fletouris.stremioffline

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Plays a title's YouTube trailer inside Nemesis Player, full screen, with the privacy-enhanced embedded player:
 * no YouTube app, no account or profile chooser. The remote controls it: OK / Play pauses and resumes,
 * Left / Right seek 10 seconds, Back closes. If the embed refuses to play, the YouTube app is the fallback.
 */
class TrailerActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private lateinit var videoId: String

    companion object {
        private const val EXTRA_ID = "yt"
        private val VALID = Regex("^[A-Za-z0-9_-]{6,20}$")
        private const val ORIGIN = "https://www.youtube-nocookie.com"

        fun open(ctx: Context, id: String): Boolean {
            if (!VALID.matches(id)) return false
            ctx.startActivity(Intent(ctx, TrailerActivity::class.java).putExtra(EXTRA_ID, id))
            return true
        }

        /** The previous behaviour, used only when the embedded player cannot play this trailer. */
        fun openExternally(ctx: Context, id: String) {
            for (url in listOf("vnd.youtube:$id", "https://www.youtube.com/watch?v=$id")) {
                try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: Exception) { }
            }
            Toast.makeText(ctx, "No app on this device can open the trailer.", Toast.LENGTH_LONG).show()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        videoId = intent.getStringExtra(EXTRA_ID)?.takeIf { VALID.matches(it) } ?: return finish()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        web = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            isFocusable = true
            isFocusableInTouchMode = true
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                // Links inside the player (YouTube logo, "Watch on YouTube") stay out of this screen.
                override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest) = true
            }
            addJavascriptInterface(Events(), "Trailer")
        }
        root.addView(web, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        setContentView(root)
        // The embed needs a real web origin as its referrer; the player's own domain is the one YouTube accepts.
        web.loadDataWithBaseURL("$ORIGIN/", page(videoId), "text/html", "utf-8", null)
        web.requestFocus()
    }

    private fun page(id: String) = """<!doctype html><html><head>
<meta name="viewport" content="width=device-width,initial-scale=1">
<style>html,body{margin:0;height:100%;background:#000;overflow:hidden}#p{position:fixed;inset:0;width:100%;height:100%;border:0}</style>
</head><body><div id="p"></div>
<script src="https://www.youtube.com/iframe_api"></script>
<script>
var player;
function onYouTubeIframeAPIReady() {
  player = new YT.Player('p', {
    host: '$ORIGIN', videoId: '$id', width: '100%', height: '100%',
    playerVars: { autoplay: 1, controls: 1, rel: 0, playsinline: 1, modestbranding: 1, fs: 0, iv_load_policy: 3, origin: '$ORIGIN' },
    events: {
      onReady: function (e) { e.target.playVideo(); },
      onStateChange: function (e) { if (e.data === YT.PlayerState.ENDED) Trailer.ended(); },
      onError: function (e) { Trailer.failed(String(e.data)); }
    }
  });
}
function toggle() { if (!player) return; player.getPlayerState() === YT.PlayerState.PLAYING ? player.pauseVideo() : player.playVideo(); }
function seek(s) { if (player) player.seekTo(Math.max(0, player.getCurrentTime() + s), true); }
setTimeout(function () { if (!player || !player.getPlayerState) Trailer.failed('timeout'); }, 15000);
</script></body></html>"""

    private inner class Events {
        @JavascriptInterface fun ended() = runOnUiThread { finish() }
        @JavascriptInterface fun failed(code: String) = runOnUiThread {
            if (isFinishing) return@runOnUiThread
            openExternally(this@TrailerActivity, videoId)
            finish()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(event)
        val js = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_SPACE -> "toggle()"
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "seek(10)"
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> "seek(-10)"
            KeyEvent.KEYCODE_MEDIA_STOP -> { finish(); return true }
            else -> null
        } ?: return super.dispatchKeyEvent(event)
        web.evaluateJavascript(js, null)
        return true
    }

    override fun onPause() { super.onPause(); web.onPause() }
    override fun onResume() { super.onResume(); web.onResume() }
    override fun onDestroy() {
        if (::web.isInitialized) { web.loadUrl("about:blank"); web.destroy() }
        super.onDestroy()
    }

}
