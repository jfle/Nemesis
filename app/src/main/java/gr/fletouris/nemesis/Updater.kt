package gr.fletouris.nemesis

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
    private const val LATEST = "https://api.github.com/repos/jfle/Nemesis/releases/latest"
    @Volatile private var release: JSONObject? = null
    @Volatile private var checkedAt = 0L
    @Volatile private var state = "idle"   // idle | downloading | ready | permission | installing | error
    @Volatile private var progress = 0
    @Volatile private var error: String? = null

    @Volatile var foreground = false
    @Volatile private var attempt = 0
    private val prefs by lazy { Core.app.getSharedPreferences("updates", 0) }
    private val http by lazy { Core.client.http.newBuilder().callTimeout(5, java.util.concurrent.TimeUnit.MINUTES).build() }

    @Synchronized fun maintain() {
        val now = System.currentTimeMillis()
        val target = prefs.getString("target", null)
        if (target != null) {
            val installed = Core.app.packageManager.getPackageInfo(Core.app.packageName, 0)
            if (installed.versionName == target && installed.longVersionCode == prefs.getLong("code", -1)) {
                state = "verified"
                progress = 100
                error = null
                prefs.edit().remove("target").apply()
                return
            } else if (now - prefs.getLong("opened", 0) > 600_000L) {
                state = "error"
                error = "Installation not confirmed on TV"
                prefs.edit().putLong("retry", now + 6 * 3_600_000L).apply()
                prefs.edit().remove("target").apply()
            } else { state = "installing"; return }
        }
        if (state == "downloading" || !Core.cfg.autoUpdate && state != "ready") return
        if (state == "ready" && !foreground) return
        if (state == "permission" && !Core.app.packageManager.canRequestPackageInstalls()) return
        if (state != "ready" && state != "permission" && now < prefs.getLong("retry", 0)) return
        prefs.edit().putLong("retry", now + 900_000L).apply()
        runCatching {
            if (check(false).getBoolean("available")) install(automatic = true)
            else if (state != "verified") { state = "current"; error = null }
        }.onFailure { error = "Release check failed"; state = "error" }
    }

    @Synchronized fun request() {
        if (check(true).getBoolean("available")) install(automatic = true)
        else if (state != "downloading" && state != "installing") { error = null; state = "current" }
    }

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
            .put("attempt", attempt).put("state", state).put("progress", progress).put("error", error ?: JSONObject.NULL)
            .put("auto", Core.cfg.autoUpdate)
    }

    private fun authorized(b: Request.Builder): Request.Builder {
        b.header("User-Agent", "AtlasMediaPlayer/${BuildConfig.VERSION_NAME}")
        Core.cfg.updateToken?.let { b.header("Authorization", "Bearer $it") }
        return b
    }

    /** Public repositories: the browser link. Private ones: the API asset URL (GitHub redirects to a signed download). */
    private fun asset(r: JSONObject?): JSONObject? {
        val assets = r?.optJSONArray("assets") ?: return null
        val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
            .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) } ?: return null
        return apk
    }

    private fun apkUrl(r: JSONObject?): String? {
        val apk = asset(r) ?: return null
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
    @Synchronized fun install(automatic: Boolean = false) {
        if (state == "downloading" || state == "installing") return
        val r = release ?: check(false).let { release } ?: throw ApiError(502, "Couldn't reach GitHub")
        val latest = r.optString("tag_name").removePrefix("v")
        if (!newer(latest, BuildConfig.VERSION_NAME)) throw ApiError(400, "You already have the latest version.")
        val url = apkUrl(r) ?: throw ApiError(404, "This release has no APK.")
        require(latest.matches(Regex("[0-9]+([.][0-9]+){1,3}")))
        val metadata = requireNotNull(asset(r))
        val dir = File(Core.app.cacheDir, "updates").apply { mkdirs() }
        val apk = File(dir, "AtlasMediaPlayer-$latest.apk")
        dir.listFiles()?.filter { it != apk }?.forEach { it.delete() }
        error = null
        attempt = 0
        state = "downloading"; progress = 0
        Thread {
            val part = File(dir, apk.name + ".part")
            for (i in 1..3) try {
                attempt = i
                progress = 0
                if (apk.isFile) {
                    openInstaller(apk, latest, automatic, metadata)
                    return@Thread
                }
                apk.delete()
                val req = authorized(Request.Builder().url(url).header("Accept", "application/octet-stream")).build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("Download failed (HTTP ${resp.code})")
                    val body = resp.body ?: throw IllegalStateException("Empty download")
                    val total = body.contentLength()
                    body.byteStream().use { input -> part.outputStream().use { out ->
                        val buf = ByteArray(256 * 1024); var done = 0L
                        while (true) {
                            val n = input.read(buf); if (n < 0) break
                            done += n; require(done <= metadata.getLong("size")); out.write(buf, 0, n)
                            if (total > 0) progress = (done * 100 / total).toInt()
                        }
                    } }
                    if (total > 0 && part.length() != total) throw IllegalStateException("Download was cut off")
                }
                if (!part.renameTo(apk)) throw IllegalStateException("Couldn't save the update")
                openInstaller(apk, latest, automatic, metadata)
                return@Thread
            } catch (e: Exception) {
                part.delete()
                apk.delete()
                if (i < 3) Thread.sleep(2_000L * i * i)
                else {
                    error = "Download or verification failed after 3 attempts"
                    state = "error"
                }
            }
        }.apply { name = "app-update" }.start()
    }

    private fun verify(apk: File, latest: String, asset: JSONObject): Long {
        require(apk.length() == asset.getLong("size"))
        val hash = java.security.MessageDigest.getInstance("SHA-256")
        apk.inputStream().buffered().use { input ->
            val buf = ByteArray(65536)
            while (true) {
                val count = input.read(buf)
                if (count < 0) break
                hash.update(buf, 0, count)
            }
        }
        require("sha256:" + hash.digest().joinToString("") { "%02x".format(it) } == asset.getString("digest"))
        val pm = Core.app.packageManager
        val flags = android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
        val current = pm.getPackageInfo(Core.app.packageName, flags)
        val candidate = requireNotNull(pm.getPackageArchiveInfo(apk.path, flags))
        require(candidate.packageName == current.packageName && candidate.versionName == latest)
        require(candidate.longVersionCode > current.longVersionCode)
        val trusted = requireNotNull(current.signingInfo).apkContentsSigners.toSet()
        require(trusted.isNotEmpty() && trusted == requireNotNull(candidate.signingInfo).apkContentsSigners.toSet())
        return candidate.longVersionCode
    }

    private fun openInstaller(apk: File, latest: String, automatic: Boolean, metadata: JSONObject) {
        val code = verify(apk, latest, metadata)
        progress = 100
        val ctx = Core.app
        Handler(Looper.getMainLooper()).post {
            try {
                if (!foreground) { state = "ready"; return@post }
                if (!ctx.packageManager.canRequestPackageInstalls()) {
                    if (automatic) { state = "permission"; return@post }
                    state = "permission"
                    val settings = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { ctx.startActivity(settings) }.onFailure {
                        error = "Allow AtlasMedia Player to install apps in Android Settings → Apps → Special app access."
                    }
                    return@post
                }
                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.playback", apk)
                prefs.edit().putString("target", latest).putLong("code", code)
                    .putLong("opened", System.currentTimeMillis()).commit()
                ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
                state = "installing"
            } catch (e: Exception) {
                prefs.edit().remove("target").apply()
                error = "Could not open installer"; state = "error"
            }
        }
    }
}
