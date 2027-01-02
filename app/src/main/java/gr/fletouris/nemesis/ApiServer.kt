package gr.fletouris.nemesis

import android.content.Context
import android.content.Intent
import android.os.StatFs
import android.provider.Settings
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.URLDecoder

/** Local HTTP API for the app's screens (WebView). Bound to 127.0.0.1 only. */
class ApiServer(private val ctx: Context, port: Int) : NanoHTTPD("127.0.0.1", port) {

    private fun json(o: Any, status: Response.Status = Response.Status.OK): Response =
        newFixedLengthResponse(status, "application/json; charset=utf-8", o.toString()).apply { addHeader("Cache-Control", "no-store") }

    private fun err(code: Int, msg: String): Response {
        val st = Response.Status.lookup(code) ?: Response.Status.INTERNAL_ERROR
        return json(JSONObject().put("error", msg), st)
    }

    private val MIME = mapOf("html" to "text/html; charset=utf-8", "js" to "text/javascript; charset=utf-8", "css" to "text/css; charset=utf-8",
        "png" to "image/png", "jpg" to "image/jpeg", "webmanifest" to "application/manifest+json", "svg" to "image/svg+xml")

    private fun asset(path: String): Response = try {
        val bytes = ctx.assets.open("web/$path").use { it.readBytes() }
        newFixedLengthResponse(Response.Status.OK, MIME[U.ext(path)] ?: "application/octet-stream", bytes.inputStream(), bytes.size.toLong())
            .apply { addHeader("Cache-Control", "no-cache") }
    } catch (_: Exception) { err(404, "Not found") }

    private fun file(f: File, session: IHTTPSession): Response {
        if (!f.isFile) return err(404, "Not found")
        val size = f.length()
        val mime = when (U.ext(f.name)) { "jpg", "jpeg" -> "image/jpeg"; "png" -> "image/png"; "mp4", "m4v" -> "video/mp4"; "mkv" -> "video/x-matroska"; "srt" -> "application/x-subrip"; else -> "application/octet-stream" }
        val range = session.headers["range"]
        val m = range?.let { Regex("bytes=(\\d*)-(\\d*)").find(it) }
        if (m != null) {
            var start = m.groupValues[1].toLongOrNull() ?: 0; var end = m.groupValues[2].toLongOrNull() ?: (size - 1)
            if (m.groupValues[1].isEmpty() && m.groupValues[2].isNotEmpty()) { start = maxOf(0, size - m.groupValues[2].toLong()); end = size - 1 }
            end = minOf(end, size - 1)
            if (start >= size || start > end) return newFixedLengthResponse(Response.Status.RANGE_NOT_SATISFIABLE, mime, "").apply { addHeader("Content-Range", "bytes */$size") }
            val ins = FileInputStream(f); ins.skip(start)
            return newFixedLengthResponse(Response.Status.PARTIAL_CONTENT, mime, ins, end - start + 1).apply {
                addHeader("Content-Range", "bytes $start-$end/$size"); addHeader("Accept-Ranges", "bytes")
            }
        }
        return newFixedLengthResponse(Response.Status.OK, mime, FileInputStream(f), size).apply { addHeader("Accept-Ranges", "bytes"); addHeader("Cache-Control", "max-age=3600") }
    }

    /** Streams a local-library file (device or network share) with byte-range support, for the players. */
    private fun stream(src: LocalMedia.Source, session: IHTTPSession): Response {
        val size = src.size
        val mime = when (U.ext(src.name)) { "mp4", "m4v" -> "video/mp4"; "mkv" -> "video/x-matroska"; "webm" -> "video/webm"; "avi" -> "video/x-msvideo"; "ts", "m2ts" -> "video/mp2t"; "srt" -> "application/x-subrip"; else -> "application/octet-stream" }
        val m = session.headers["range"]?.let { Regex("bytes=(\\d*)-(\\d*)").find(it) }
        if (m != null) {
            var start = m.groupValues[1].toLongOrNull() ?: 0; var end = m.groupValues[2].toLongOrNull() ?: (size - 1)
            if (m.groupValues[1].isEmpty() && m.groupValues[2].isNotEmpty()) { start = maxOf(0, size - m.groupValues[2].toLong()); end = size - 1 }
            end = minOf(end, size - 1)
            if (start >= size || start > end) return newFixedLengthResponse(Response.Status.RANGE_NOT_SATISFIABLE, mime, "").apply { addHeader("Content-Range", "bytes */$size") }
            return newFixedLengthResponse(Response.Status.PARTIAL_CONTENT, mime, src.open(start), end - start + 1).apply {
                addHeader("Content-Range", "bytes $start-$end/$size"); addHeader("Accept-Ranges", "bytes")
            }
        }
        return newFixedLengthResponse(Response.Status.OK, mime, src.open(0), size).apply { addHeader("Accept-Ranges", "bytes") }
    }

    override fun serve(session: IHTTPSession): Response = try {
        route(session)
    } catch (e: ApiError) {
        if (e.status >= 500) Core.diagnostics.error("Local API", e, e.status)
        err(e.status, e.message ?: "error")
    }
    catch (e: HttpException) {
        Core.diagnostics.error("Upstream HTTP request", e, e.status)
        err(502, e.message ?: "error")
    }
    catch (e: IllegalArgumentException) { err(400, e.message ?: "error") }
    catch (e: Exception) {
        Core.diagnostics.error("Local API", e, 500)
        err(500, e.message ?: e.javaClass.simpleName)
    }

    private fun body(session: IHTTPSession): JSONObject {
        val len = session.headers["content-length"]?.toIntOrNull() ?: 0
        if (len <= 0) return JSONObject()
        val buf = ByteArray(minOf(len, 256 * 1024))
        var read = 0
        while (read < buf.size) { val n = session.inputStream.read(buf, read, buf.size - read); if (n < 0) break; read += n }
        return runCatching { JSONObject(String(buf, 0, read, Charsets.UTF_8)) }.getOrDefault(JSONObject())
    }

    private fun checkPost(session: IHTTPSession) {
        if (session.headers["x-nemesis"] != "1") throw ApiError(403, "Forbidden")
        val origin = session.headers["origin"]
        val remoteOk = RemoteSetup.remoteRequest.get() == true && origin?.substringAfter("//") == session.headers["host"]
        if (origin != null && origin != "null" && !remoteOk && !origin.endsWith("//127.0.0.1:${Core.PORT}") && !origin.endsWith("//localhost:${Core.PORT}")) throw ApiError(403, "Forbidden origin")
    }

    private fun libraryState(): JSONObject {
        val c = Core.cfg
        val dir = c.downloadDir.apply { mkdirs() }
        val disk = runCatching { StatFs(dir.absolutePath).let { JSONObject().put("free", it.availableBytes).put("total", it.totalBytes) } }.getOrNull()
        return JSONObject().put("library", Core.library.summary()).put("jobs", Core.dl.list()).put("progress", Core.progress.all())
            .put("notices", Core.dl.notices()).put("disk", disk ?: JSONObject.NULL).put("downloadDir", dir.absolutePath)
            .put("settings", c.publicJson().put("quality", c.quality).put("smartDownloads", c.smartDownloads).put("deleteWatched", c.deleteWatched)
                .put("player", c.player).put("autoOnlineSubs", c.autoOnlineSubs).put("safeAutoStreams", c.safeAutoStreams).put("seekSeconds", c.seekSeconds).put("progressiveSeek", c.progressiveSeek).put("introSkip", c.introSkip).put("episodeAlerts", c.episodeAlerts).put("audioLanguage", c.audioLanguage).put("audioOptions", JSONObject(AudioLanguages.options))
                .put("audioOrder", JSONArray(AudioLanguages.allowed(c.audioLanguage)))
                .put("preferCompatible", c.preferCompatible).put("deviceCaps", runCatching { DeviceProbe.describe(DeviceProbe.caps(Core.app)) }.getOrNull() ?: JSONObject.NULL).put("hasSources", c.streamProviders.isNotEmpty()).put("signedIn", Core.account.signedIn).put("accountEmail", Core.nemesis.profileName ?: JSONObject.NULL).put("allFiles", c.hasAllFiles()))
    }

    private fun route(s: IHTTPSession): Response {
        val p = s.uri
        val get = s.method == Method.GET || s.method == Method.HEAD
        if (get) {
            when {
                p == "/" || p == "/index.html" -> return asset("index.html")
                p in listOf("/glass.js", "/i18n.js", "/navigation.js", "/explore.js", "/app.js", "/saver.js", "/app.css", "/icon-192.png", "/icon-512.png") -> return asset(p.drop(1))
                p == "/api/build-info" -> return json(JSONObject()
                    .put("version", BuildConfig.VERSION_NAME).put("build", BuildConfig.VERSION_CODE)
                    .put("buildType", BuildConfig.BUILD_TYPE))
                p == "/api/intros" -> {
                // diagnostics: ?id=tt…:S:E[&dur=ms] looks the episode up now and shows what was stored for it
                val q = s.parameters["id"]?.firstOrNull()
                if (q != null) Core.intros.refreshOnline(q, (s.parameters["dur"]?.firstOrNull()?.toLongOrNull() ?: 2_400_000L))
                val all = Core.intros.debugJson()
                return json(if (q != null) JSONObject().put("id", q).put("stored", all.getJSONObject("store").opt(q) ?: JSONObject.NULL) else all)
            }
            p == "/api/library" -> return json(libraryState())
                p == "/api/config" -> return json(Core.cfg.publicJson().put("signedIn", Core.account.signedIn))
                p == "/api/categories" -> return json(JSONObject().put("categories",
                    JSONArray(Categories.all().map { it.json() })))
                p == "/api/config-replication" -> return json(ConfigReplication.status())
                p == "/api/update" -> return json(Updater.check(s.parameters["force"] != null))
                p == "/api/ai/config" -> return json(Core.ai.settings())
            p == "/api/remote" -> return json(RemoteSetup.status())
            p == "/api/sources/aiostreams" -> {
                // QR code of the AIOStreams instance address the user typed, so it opens on a phone.
                val page = AioSetupActivity.instancePage(s.parameters["url"]?.firstOrNull()) ?: EmbeddedStreams.EXAMPLE_AIOSTREAMS
                return json(JSONObject().put("example", EmbeddedStreams.EXAMPLE_AIOSTREAMS).put("url", page)
                    .put("qr", runCatching { RemoteSetup.qrSvg(page) }.getOrNull() ?: JSONObject.NULL))
            }
            p == "/api/rules/options" -> return json(StreamRules.options())
                p == "/api/ai/history" -> return json(Core.diagnostics.translations.snapshot())
                p == "/api/diagnostics/errors" -> return json(Core.diagnostics.errors.snapshot())
            p == "/api/diagnostics/sync" -> return json(Core.diagnostics.syncs.snapshot())
                p == "/api/discover/filters" -> return json(JSONObject().put("catalogs", Core.browse.discoverFilters()))
                p == "/api/discover/page" -> {
                    fun param(key: String) = s.parameters[key]?.firstOrNull().orEmpty()
                    val filters = EmbeddedMetadata.DiscoverFilters(param("years"), param("minRating").toIntOrNull(),
                        param("genre").take(40), param("sort").take(10))
                    return json(Core.browse.discoverPage(
                        param("type"), param("catalog"), param("filter"), param("skip").toIntOrNull() ?: 0, filters,
                        detail = param("detail") == "1",
                    ))
                }
                p == "/api/library/watched-downloads" -> return json(JSONObject().put("items", Core.browse.watchedDownloads()))
                p == "/api/discover" -> return json(JSONObject().put("rows", Core.browse.discover()))
                p == "/api/discover/availability" -> {
                    val type = s.parameters["type"]?.firstOrNull().takeIf { it == "movie" || it == "series" } ?: "movie"
                    val ids = s.parameters["ids"]?.firstOrNull().orEmpty().split(',')
                        .filter { Regex("tt\\d{1,10}").matches(it) }.distinct().take(24)
                    return json(Core.browse.instantAvailability(type, ids))
                }
                p == "/api/server/status" -> return json(Core.nemesis.status())
                p == "/api/explore/options" || p == "/api/explore/home" || p == "/api/explore/suggest" ->
                    return json(Core.nemesis.explore("GET", p, listOf("type", "q").associateWith { s.parameters[it]?.firstOrNull() }))
                p == "/api/server/discover" -> return json(Core.nemesis.discover())
                p == "/api/server/diagnostics" -> return json(Core.nemesis.diagnostics())
                p == "/api/server/title" -> {
                    val type = s.parameters["type"]?.firstOrNull().orEmpty()
                    val id = s.parameters["id"]?.firstOrNull().orEmpty()
                    if (type !in setOf("movie", "series") || !Regex("tt\\d{1,10}").matches(id)) throw ApiError(400, "Unknown title.")
                    return json(Core.nemesis.titleState(type, id))
                }
                p == "/api/server/watchlist" -> return json(JSONObject().put("items", Core.nemesis.watchlistItems()))
                p == "/api/server/notifications" -> return json(Core.nemesis.notifications(s.parameters["unread"]?.firstOrNull() == "true"))
                p == "/api/account-library" -> return json(JSONObject()
                    .put("items", if (s.parameters["preview"] != null) Core.browse.accountLibraryPreview()
                        else Core.browse.accountLibrary(s.parameters["refresh"] != null))
                    .put("signedIn", Core.account.signedIn))
                p == "/api/calendar" -> return json(JSONObject().put("items", Core.browse.calendar()))
                p == "/api/continue" -> return json(JSONObject().put("items", Core.browse.continueWatching()))
                p == "/api/screensaver" -> return json(JSONObject().put("slides",
                    if (Core.cfg.saverContent == "clock") JSONArray() else Core.browse.screenSaverSlides(Core.cfg.saverContent)))
                p == "/api/apps" -> {
                    val open = MyApps.unlocked(s.parameters["token"]?.firstOrNull())
                    return json(JSONObject().put("apps", MyApps.mine(ctx, open)).put("recent", MyApps.recent(ctx, open)).put("hasPin", Core.cfg.hasAppsPin).put("unlocked", open))
                }
                p == "/api/apps/installed" -> return json(JSONObject().put("apps", MyApps.installed(ctx, MyApps.unlocked(s.parameters["token"]?.firstOrNull()))))
                p == "/api/home/status" -> return json(HomeScreen.status(ctx))
                p == "/api/wifi/lock" -> return json(WifiPinner.status(ctx))
                p == "/api/remote/status" -> return json(RemoteKeys.statusJson(ctx, MyApps.unlocked(s.parameters["token"]?.firstOrNull())))
                p == "/api/search" -> return json(JSONObject().put("results", Core.browse.search(s.parameters["q"]?.firstOrNull() ?: "")))
                p == "/api/local" -> return json(LocalMedia.state())
                p == "/api/local/volumes" -> return json(JSONObject().put("volumes", LocalMedia.volumes()).put("allFiles", Core.cfg.hasAllFiles()))
                p == "/api/local/browse-device" -> return json(LocalMedia.browseDevice(s.parameters["path"]?.firstOrNull().orEmpty()))
                p == "/api/local/browse" -> return json(LocalMedia.browseLibrary(s.parameters["lib"]?.firstOrNull().orEmpty(), s.parameters["path"]?.firstOrNull().orEmpty()))
            }
            Regex("^/local/file/([0-9a-f]{10})/([A-Za-z0-9_-]+)$").find(p)?.let { m ->
                val rel = runCatching { LocalMedia.decodeRel(m.groupValues[2]) }.getOrNull() ?: return err(400, "Bad path")
                val src = runCatching { LocalMedia.source(m.groupValues[1], rel) }.getOrNull() ?: return err(404, "Not found")
                return stream(src, s)
            }
            Regex("^/api/title/(movie|series)/(tt\\d+)$").find(p)?.let { return json(Core.browse.title(it.groupValues[1], it.groupValues[2])) }
            Regex("^/api/person/(\\d{1,10})$").find(p)?.let {
                if (Core.cfg.tmdbKey == null) throw ApiError(400, "Add your TMDB API key in Account & sources to see cast pages.")
                return json(Core.client.metadata.person(it.groupValues[1].toInt()))
            }
            Regex("^/api/prefetch/(movie|series)/([\\w:]+)$").find(p)?.let { m -> Core.history.refreshSoon(); Thread { runCatching { Core.browse.streamsCached(m.groupValues[1], m.groupValues[2], true, true) } }.start(); return json(JSONObject()) }
        Regex("^/api/streams/(movie|series)/([\\w:]+)$").find(p)?.let { return json(Core.browse.streamsCached(it.groupValues[1], it.groupValues[2], s.parameters["online"] != null, s.parameters["fast"] != null)) }
            Regex("^/art/(tt\\d+)/(poster|background)\\.jpg$").find(p)?.let {
                val t = Core.library.title(it.groupValues[1]) ?: return err(404, "Not found")
                return file(File(t.dir, "${it.groupValues[2]}.jpg"), s)
            }
            Regex("^/api/apps/icon/([\\w.]+)\\.png$").find(p)?.let {
                val pkg = it.groupValues[1]
                val png = MyApps.icon(ctx, pkg, MyApps.unlocked(s.parameters["token"]?.firstOrNull())) ?: return err(404, "Not found")
                val cache = if (pkg in Core.cfg.myAppsHidden) "no-store" else "max-age=86400"
                return newFixedLengthResponse(Response.Status.OK, "image/png", png.inputStream(), png.size.toLong()).apply { addHeader("Cache-Control", cache) }
            }
            if (p.startsWith("/media/")) {
                val root = Core.cfg.downloadDir
                val rel = p.removePrefix("/media/").split('/').joinToString("/") { URLDecoder.decode(it, "UTF-8") }
                val f = File(root, rel)
                if (!U.isInside(root, f)) return err(403, "Forbidden")
                return file(f, s)
            }
            return err(404, "Not found")
        }
        if (s.method != Method.POST) return err(405, "Method not allowed")
        checkPost(s)
        val b = body(s)
        when (p) {
            "/api/library/clean-adult-history" -> return json(Core.history.cleanAdultHistory())
            "/api/library/purge-short-plays" -> return json(Core.history.purgeShortPlays())
            "/api/library/item" -> {
                val id = b.optString("id")
                if (!Regex("^tt\\d+(:\\d+:\\d+)?$").matches(id)) throw ApiError(400, "Invalid title.")
                Core.history.editItem(id, b.optString("type"), b.optString("action"), b.optInt("season", -1))
                return json(JSONObject().put("ok", true))
            }
            "/api/get" -> {
                val type = if (b.optString("type") == "series") "series" else "movie"
                val id = b.optString("id")
                if (!Regex("^tt\\d+(:\\d+:\\d+)?$").matches(id)) throw ApiError(400, "Bad id")
                val cid = b.str("cid")
                return if (cid != null) {
                    val c = Core.cands.get(cid)?.takeIf { it.optString("mediaId") == id && it.optString("type") == type }
                        ?: throw ApiError(410, "Stream link expired, reopen the title")
                    if (!U.isDownloadable(c)) throw ApiError(400, "This source supports online playback only.")
                    json(JSONObject().put("ok", true).put("already", Core.dl.enqueue(c) ?: JSONObject.NULL))
                } else json(Core.browse.downloadAuto(type, id))
            }
            "/api/ha/test" -> return json(HomeAssistant.test())
            "/api/local/save" -> {
                val lib = LocalMedia.save(b)
                LocalMedia.scan(lib.id)
                return json(JSONObject().put("library", lib.json()))
            }
            "/api/local/delete" -> { LocalMedia.delete(b.optString("id")); return json(JSONObject().put("ok", true)) }
            "/api/local/scan" -> { LocalMedia.scan(b.str("id")); return json(JSONObject().put("ok", true)) }
            "/api/local/smb" -> return json(LocalMedia.browseSmb(b))
            "/api/local/play" -> return json(LocalMedia.play(b.optString("lib"), b.optString("rel")))
            "/api/local/rematch" -> {
                val imdb = b.str("imdbId")?.takeIf { Regex("^tt\\d+$").matches(it) }
                LocalMedia.rematch(b.optString("lib"), b.optString("rel"), imdb, b.str("name"), b.str("poster"),
                    if (b.optString("type") == "series") "series" else "movie")
                return json(JSONObject().put("ok", true))
            }
            "/api/apps/open" -> {
                val pkg = b.optString("pkg")
                val open = MyApps.unlocked(b.str("token"))
                if (pkg !in Core.cfg.myApps || (pkg in Core.cfg.myAppsHidden && !open)) throw ApiError(404, "This app is not in My Apps.")
                if (!MyApps.launch(ctx, pkg)) throw ApiError(404, "This app is not installed on this device.")
                return json(JSONObject().put("ok", true))
            }
            "/api/apps/save" -> {
                val order = b.optJSONArray("apps") ?: throw ApiError(400, "Missing apps.")
                val hidden = b.optJSONArray("hidden")?.let { a -> List(a.length()) { a.optString(it) } }
                Core.cfg.setMyApps(List(order.length()) { order.optString(it) }, hidden, MyApps.unlocked(b.str("token")))
                return json(JSONObject().put("ok", true))
            }
            "/api/apps/play-store" -> {
                if (!MyApps.launch(ctx, "com.android.vending"))
                    throw ApiError(404, "Google Play Store is not installed on this device.")
                return json(JSONObject().put("ok", true))
            }
            "/api/apps/launch" -> {
                val pkg = b.optString("pkg")
                val open = MyApps.unlocked(b.str("token"))
                if (!MyApps.launchAny(ctx, pkg, open)) throw ApiError(404, "This app is not installed on this device.")
                return json(JSONObject().put("ok", true))
            }
            "/api/home/request" -> {
                if (!HomeScreen.request(ctx)) throw ApiError(400, "Open Settings > Apps > Home app to choose AtlasMedia Player.")
                return json(JSONObject().put("ok", true))
            }
            "/api/wifi/lock" -> {
                Core.cfg.setWifiLock(
                    if (b.has("enabled")) b.optBoolean("enabled") else null,
                    if (b.has("ssid")) b.optString("ssid") else null,
                    if (b.has("bssid")) b.optString("bssid") else null,
                    if (b.has("password")) b.optString("password") else null,
                )
                WifiPinner.sync(ctx)
                return json(WifiPinner.status(ctx))
            }
            "/api/wifi/lock/settings" -> {
                WifiPinner.openSettings(ctx)
                return json(JSONObject().put("ok", true))
            }
            "/api/apps/restart" -> { DeviceControls.restart(ctx); return json(JSONObject().put("ok", true)) }
            "/api/apps/reboot" -> {
                val problem = DeviceControls.reboot(ctx)
                if (problem != null) throw ApiError(409, problem)
                return json(JSONObject().put("ok", true))
            }
            "/api/apps/accessibility" -> {
                runCatching { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                return json(JSONObject().put("ok", true))
            }
            "/api/remote/service" -> {
                // User's master switch for the remote-button accessibility service. Off persists across boots and
                // auto-start; it also disables the accessibility service itself, not just the mapping.
                val enabled = b.optBoolean("enabled", true)
                val was = Core.cfg.remoteKeysEnabled
                Core.cfg.setRemoteKeysEnabled(enabled)
                if (!enabled) RemoteWatcher.disableSelfForUser()
                else if (!was) RemoteKeys.startupCheck(ctx)
                return json(RemoteKeys.statusJson(ctx, MyApps.unlocked(b.str("token"))))
            }
            "/api/remote/repair" -> {
                // On-device ADB repair of the restricted-settings app-op and WRITE_SECURE_SETTINGS grant
                // (needed when a sideload update resets ACCESS_RESTRICTED_SETTINGS to deny).
                AdbSelfRepair.start(ctx)
                return json(RemoteKeys.statusJson(ctx, MyApps.unlocked(b.str("token"))))
            }
            "/api/apps/unlock" -> return json(JSONObject().put("token", MyApps.unlock(b.optString("pin"))))
            "/api/apps/lock" -> { MyApps.lock(b.str("token")); return json(JSONObject().put("ok", true)) }
            "/api/apps/pin" -> {
                // First PIN: anyone at the screen may set it. Changing or removing it needs the current PIN (an unlocked session).
                if (Core.cfg.hasAppsPin && !MyApps.unlocked(b.str("token"))) throw ApiError(403, "Enter the current PIN first.")
                val pin = b.str("pin")?.trim()?.takeIf { it.isNotEmpty() }
                Core.cfg.setAppsPin(pin)
                MyApps.lockAll()
                return json(JSONObject().put("ok", true).put("hasPin", pin != null).put("token", if (pin != null) MyApps.newSession() else JSONObject.NULL))
            }
            "/api/trip" -> return json(Core.browse.prepareTrip(b.optInt("episodes", 3).coerceIn(1, 10), b.optInt("titles", 10)))
            "/api/get-next" -> return json(Core.browse.downloadNext(b.optString("imdbId"), b.optInt("count", 1)))
            "/api/get-season" -> return json(Core.browse.downloadSeason(b.optString("imdbId"), b.optInt("season"), b.optBoolean("unwatchedOnly", true)))
            "/api/progress" -> return json(Core.progress.set(b.optString("id"), b.optDouble("pos", 0.0), b.optDouble("dur", 0.0)))
            "/api/categories/save" -> {
                val name = b.optString("name").trim()
                if (name.isEmpty()) throw ApiError(400, "Give the category a name.")
                val keywords = b.optJSONArray("keywords")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()
                val category = Categories.save(b.str("id"), name, b.optString("description"), keywords)
                Core.client.invalidateAll()
                return json(category.json())
            }
            "/api/categories/delete" -> {
                val id = b.str("id") ?: throw ApiError(400, "Missing category.")
                if (!Categories.delete(id)) throw ApiError(404, "This category no longer exists.")
                Core.client.invalidateAll()
                return json(JSONObject().put("ok", true))
            }
            "/api/categories/titles" -> {
                val id = b.str("id") ?: throw ApiError(400, "Missing category.")
                val category = Categories.find(id) ?: throw ApiError(404, "This category no longer exists.")
                return json(JSONObject().put("items", Core.client.metadata.titleCards(category.titles)))
            }
            "/api/categories/title" -> {
                val id = b.str("id") ?: throw ApiError(400, "Missing category.")
                val imdbId = b.optString("imdbId")
                val add = b.optBoolean("add", true)
                val ok = if (add) Categories.addTitle(id, imdbId) else Categories.removeTitle(id, imdbId)
                if (!ok) throw ApiError(400, "This category cannot be changed.")
                Core.client.invalidateAll()
                return json(JSONObject().put("ok", true))
            }
            "/api/config" -> {
                Core.cfg.update(b)
                EpisodeAlerts.schedule(ctx, Core.cfg.episodeAlerts)
                Core.library.invalidate()
                if (listOf("homeAssistantDevice", "homeAssistantUrl", "homeAssistantToken").any(b::has)) {
                    HomeAssistant.refreshDiscovery()
                }
                return json(Core.cfg.publicJson())
            }
            "/api/config-replication" -> return json(ConfigReplication.configure(b))
            "/api/config-replication/status" -> return json(ConfigReplication.status(includeKey = true))
            "/api/config-replication/pull" -> return json(ConfigReplication.pull(
                restore = b.optBoolean("restore"), download = b.optBoolean("download")))
            "/api/update/install" -> { Updater.install(); return json(Updater.status()) }
            // AtlasMedia Server: address, pairing and sign-out.
            "/api/server/add" -> return json(Core.nemesis.addServer(b.optString("url"), b.str("trust")))
            "/api/server/address/forget-certificate" -> return json(Core.nemesis.forgetCertificate(b.optString("id")))
            "/api/server/address/remove" -> return json(Core.nemesis.removeAddressById(b.optString("id")))
            "/api/server/connect" -> { runCatching { Core.nemesis.connect(force = true) }; return json(Core.nemesis.status()) }
            "/api/server/pair/start" -> return json(Core.nemesis.startPairing())
            "/api/server/pair/status" -> {
                val result = Core.nemesis.pollPairing()
                if (result.optString("state") == "approved") { Core.history.clear(); Core.history.schedule(force = true) }
                return json(result)
            }
            "/api/server/rate", "/api/server/favorite", "/api/server/watchlist" -> {
                val type = b.optString("type"); val id = b.optString("id")
                if (type !in setOf("movie", "series") || !Regex("tt\\d{1,10}").matches(id)) throw ApiError(400, "Unknown title.")
                when (p) {
                    "/api/server/rate" -> Core.nemesis.rate(type, id, if (b.isNull("rating")) null else b.optDouble("rating").takeIf { it in 0.5..10.0 }
                        ?: throw ApiError(400, "Ratings go from half a star to 10."))
                    "/api/server/favorite" -> Core.nemesis.favorite(type, id, b.optBoolean("on"))
                    else -> Core.nemesis.watchlist(type, id, b.optBoolean("on"), b.str("title"), b.str("poster"))
                }
                return json(Core.nemesis.titleState(type, id))
            }
            "/api/explore/search", "/api/explore/ask" -> return json(Core.nemesis.explore("POST", p, body = b))
            "/api/explore/feedback", "/api/explore/shelves", "/api/explore/people" -> return json(Core.nemesis.explore("PUT", p, body = b))
            "/api/server/notifications/read" -> { Core.nemesis.markRead(b.str("id")); return json(Core.nemesis.notifications(false)) }
            "/api/server/pair/cancel" -> { Core.nemesis.cancelPairing(); return json(Core.nemesis.status()) }
            "/api/server/signout" -> { Core.nemesis.signOut(); Core.history.clear(); return json(Core.nemesis.status()) }
            "/api/server/forget" -> { Core.nemesis.forgetServer(); Core.history.clear(); return json(Core.nemesis.status()) }
            "/api/plugins/streams/test" -> {
                val urls = b.optJSONArray("urls") ?: JSONArray()
                val out = JSONArray()
                for (i in 0 until minOf(EmbeddedStreams.MAX_PROVIDERS, urls.length())) {
                    val u = EmbeddedStreams.manifestUrl(urls.optString(i))
                    if (u == null) {
                        out.put(JSONObject().put("ok", false).put("name", "Provider ${i + 1}").put("detail", "Enter a direct stream provider link."))
                        continue
                    }
                    val m = Core.client.manifest(u)
                    val resources = m.optJSONArray("resources") ?: JSONArray()
                    val hasStreams = (0 until resources.length()).any { i ->
                        val res = resources.opt(i)
                        res == "stream" || (res is JSONObject && res.optString("name") == "stream")
                    }
                    val issue = when {
                        m.has("_error") -> "Provider could not be reached."
                        EmbeddedStreams.isWrapper(m) -> "Metadata and subtitle wrappers serve no streams: add a stream add-on instead."
                        !hasStreams -> "This provider does not serve streams."
                        else -> null
                    }
                    out.put(JSONObject().put("ok", issue == null).put("name", m.optString("name", U.redact(u)))
                        .put("detail", issue ?: "Stream provider is available."))
                }
                return json(JSONObject().put("results", out))
            }
            "/api/plugins/metadata/test" -> {
                val key = b.str("key")?.trim() ?: Core.cfg.tmdbKey ?: throw ApiError(400, "Enter a TMDB API key.")
                Core.client.metadata.testKey(key)
                return json(JSONObject().put("ok", true))
            }
            "/api/clear-finished" -> { Core.dl.clearFinished(); return json(JSONObject().put("ok", true)) }
            "/api/library/delete-watched" -> {
                val requested = b.optJSONArray("ids") ?: throw ApiError(400, "Select watched downloads to delete.")
                val ids = (0 until requested.length()).map { requested.getString(it) }.toSet()
                val watched = Core.browse.watchedDownloads(ids)
                var deleted = 0
                for (i in 0 until watched.length()) {
                    val id = watched.getJSONObject(i).getString("id")
                    if (Core.dl.activeFor(id) == null && runCatching { Core.library.delete(id) }.isSuccess) deleted++
                }
                return json(JSONObject().put("deleted", deleted).put("skipped", ids.size - deleted))
            }
            "/api/library/delete" -> {
                val id = b.optString("mediaId")
                if (Core.dl.activeFor(id) != null) throw ApiError(409, "It is still downloading — cancel it first.")
                Core.library.delete(id); return json(JSONObject().put("ok", true))
            }
            "/api/ai/config" -> {
                Core.ai.setMode(b.getString("mode"))
                return json(Core.ai.settings())
            }
            "/api/remote/code" -> { RemoteSetup.newCode(); return json(RemoteSetup.status()) }
            "/api/remote/revoke" -> { RemoteSetup.revoke(b.str("id")); return json(RemoteSetup.status()) }
            "/api/remote/enabled" -> {
                if (RemoteSetup.remoteRequest.get() == true) throw ApiError(403, "Turn this on or off on the TV itself.")
                RemoteSetup.setEnabled(b.optBoolean("enabled", true)); return json(RemoteSetup.status())
            }
            "/api/library/ai-subs" -> { Core.ai.retryFor(b.optString("mediaId")); return json(JSONObject().put("ok", true)) }
            "/api/library/subsync" -> { Core.dl.refreshSubs(b.optString("mediaId"), b.optBoolean("audio")); return json(JSONObject().put("ok", true)) }
            "/api/library/subs" -> { Core.dl.refreshSubs(b.optString("mediaId"), b.optBoolean("audio")); return json(JSONObject().put("ok", true)) }
        }
        Regex("^/api/jobs/([a-f0-9]+)/(pause|resume|cancel)$").find(p)?.let {
            when (it.groupValues[2]) { "pause" -> Core.dl.pause(it.groupValues[1]); "resume" -> Core.dl.resume(it.groupValues[1]); else -> Core.dl.cancel(it.groupValues[1]) }
            return json(JSONObject().put("ok", true))
        }
        return err(404, "Unknown API route")
    }
}
