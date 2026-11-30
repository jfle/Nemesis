package gr.fletouris.stremioffline

import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.FileProvider
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/**
 * In-app updates from the project's GitHub releases: checks the latest release, downloads its APK and hands it to
 * Android's installer (the user confirms on screen). Works on TV boxes that adb can't reach.
 */
internal object Updater {
    private const val LATEST = "https://api.github.com/repos/jfle/StremiOffline/releases/latest"
    @Volatile private var release: JSONObject? = null
    @Volatile private var checkedAt = 0L
    @Volatile private var state = "idle"   // idle | downloading | ready | permission | installing | error
    @Volatile private var progress = 0
    @Volatile private var error: String? = null

    @Synchronized fun check(force: Boolean): JSONObject {
        val stale = System.currentTimeMillis() - checkedAt > 6 * 3_600_000L
        if (force || release == null || stale) {
            val req = authorized(Request.Builder().url(LATEST).header("Accept", "application/vnd.github+json")).build()
            Core.client.http.newCall(req).execute().use { r ->
                if (r.code == 404 || r.code == 401) throw ApiError(502,
                    if (Core.cfg.updateToken == null) "The release repository is private: add a read-only GitHub token under Settings → Application."
                    else "GitHub didn't accept the saved token (HTTP ${r.code}).")
                if (!r.isSuccessful) throw ApiError(502, "GitHub answered HTTP ${r.code}")
                release = JSONObject(r.body!!.string())
                checkedAt = System.currentTimeMillis()
            }
        }
        return status()
    }

    fun status(): JSONObject {
        val r = release
        val latest = r?.optString("tag_name")?.removePrefix("v")?.takeIf { it.isNotBlank() }
        return JSONObject().put("current", BuildConfig.VERSION_NAME).put("latest", latest ?: JSONObject.NULL)
            .put("available", latest != null && apkUrl(r) != null && newer(latest, BuildConfig.VERSION_NAME))
            .put("notes", r?.optString("body")?.trim()?.take(400) ?: "")
            .put("state", state).put("progress", progress).put("error", error ?: JSONObject.NULL)
            .put("auto", Core.cfg.autoUpdate)
    }

    private fun authorized(b: Request.Builder): Request.Builder {
        b.header("User-Agent", "StremiOffline/${BuildConfig.VERSION_NAME}")
        Core.cfg.updateToken?.let { b.header("Authorization", "Bearer $it") }
        return b
    }

    /** Public repositories: the browser link. Private ones: the API asset URL (GitHub redirects to a signed download). */
    private fun apkUrl(r: JSONObject?): String? {
        val assets = r?.optJSONArray("assets") ?: return null
        val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
            .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) } ?: return null
        return if (Core.cfg.updateToken != null) apk.optString("url") else apk.optString("browser_download_url")
    }

    /** True when version a (e.g. "3.5.0") is later than b. */
    fun newer(a: String, b: String): Boolean {
        val x = a.split('.', '-').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.', '-').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    /** Downloads (once) and opens the system installer. Progress is reported through [status]. */
    @Synchronized fun install() {
        if (state == "downloading") return
        val r = release ?: check(false).let { release } ?: throw ApiError(502, "Couldn't reach GitHub")
        val latest = r.optString("tag_name").removePrefix("v")
        if (!newer(latest, BuildConfig.VERSION_NAME)) throw ApiError(400, "You already have the latest version.")
        val url = apkUrl(r) ?: throw ApiError(404, "This release has no APK.")
        val dir = File(Core.app.cacheDir, "updates").apply { mkdirs() }
        val apk = File(dir, "StremiOffline-$latest.apk")
        dir.listFiles()?.filter { it != apk }?.forEach { it.delete() }
        error = null
        if (apk.isFile && apk.length() > 0) { openInstaller(apk); return }
        state = "downloading"; progress = 0
        Thread {
            val part = File(dir, apk.name + ".part")
            try {
                val req = authorized(Request.Builder().url(url).header("Accept", "application/octet-stream")).build()
                Core.client.http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("Download failed (HTTP ${resp.code})")
                    val body = resp.body ?: throw IllegalStateException("Empty download")
                    val total = body.contentLength()
                    body.byteStream().use { input -> part.outputStream().use { out ->
                        val buf = ByteArray(256 * 1024); var done = 0L
                        while (true) {
                            val n = input.read(buf); if (n < 0) break
                            out.write(buf, 0, n); done += n
                            if (total > 0) progress = (done * 100 / total).toInt()
                        }
                    } }
                    if (total > 0 && part.length() != total) throw IllegalStateException("Download was cut off")
                }
                if (!part.renameTo(apk)) throw IllegalStateException("Couldn't save the update")
                progress = 100
                openInstaller(apk)
            } catch (e: Exception) {
                part.delete(); error = e.message ?: "Update failed"; state = "error"
            }
        }.apply { name = "app-update" }.start()
    }

    private fun openInstaller(apk: File) {
        val ctx = Core.app
        Handler(Looper.getMainLooper()).post {
            try {
                if (!ctx.packageManager.canRequestPackageInstalls()) {
                    state = "permission"
                    val settings = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { ctx.startActivity(settings) }.onFailure {
                        error = "Allow StremiOffline to install apps in Android Settings → Apps → Special app access."
                    }
                    return@post
                }
                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.playback", apk)
                ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
                state = "installing"
            } catch (e: Exception) {
                error = e.message ?: "Couldn't open the installer"; state = "error"
            }
        }
    }
}
