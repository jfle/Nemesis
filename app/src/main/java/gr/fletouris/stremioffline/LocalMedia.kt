package gr.fletouris.stremioffline

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.util.Base64
import jcifs.CIFSContext
import jcifs.context.SingletonContext
import jcifs.smb.NtlmPasswordAuthenticator
import jcifs.smb.SmbFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * Local files and local libraries: folders on the device, on USB drives / SD cards, or on SMB network shares.
 *
 * A library is a folder plus a kind (movies, series or mixed). Scanning walks it, reads film and episode names from the
 * file and folder names, and matches them to titles through the catalogue search, so posters, watch progress, online
 * subtitles and watch-history sync work like they do for streams.
 *
 * Playback goes through the local HTTP server (`/local/file/<library>/<path>`), so every player (Media3, VLC, mpv) plays
 * device and network files the same way it plays an online stream.
 */
object LocalMedia {
    const val SOURCE = "local-library"
    private const val MAX_FILES = 20_000
    private const val MAX_DEPTH = 8

    data class Lib(
        val id: String, val name: String, val kind: String, val source: String,
        val path: String, val host: String, val share: String, val user: String, val password: String, val domain: String,
    ) {
        fun json(withSecret: Boolean = false): JSONObject = JSONObject().put("id", id).put("name", name).put("kind", kind)
            .put("source", source).put("path", path).put("host", host).put("share", share).put("user", user).put("domain", domain)
            .put("hasPassword", password.isNotEmpty()).apply { if (withSecret) put("password", password) }

        companion object {
            fun from(j: JSONObject) = Lib(
                j.optString("id"), j.optString("name"), j.optString("kind", "mixed"), j.optString("source", "device"),
                j.optString("path"), j.optString("host"), j.optString("share"), j.optString("user"), j.optString("password"), j.optString("domain"),
            )
        }
    }

    data class Entry(val name: String, val dir: Boolean, val size: Long, val modified: Long)

    private val ctx: Context get() = Core.app
    private val libsFile get() = File(ctx.filesDir, "local-libraries.json")
    private val indexFile get() = File(ctx.filesDir, "local-index.json")
    private val scanning = ConcurrentHashMap<String, String>()
    private val lock = Any()

    // ------------------------------------------------------------------ libraries

    fun libraries(): List<Lib> {
        val arr = U.readJson(libsFile)?.optJSONArray("libraries") ?: return emptyList()
        return List(arr.length()) { Lib.from(arr.getJSONObject(it)) }
    }

    private fun writeLibraries(list: List<Lib>) {
        U.writeAtomic(libsFile, JSONObject().put("libraries", JSONArray(list.map { it.json(withSecret = true) })).toString(2))
    }

    fun library(id: String): Lib = libraries().firstOrNull { it.id == id } ?: throw ApiError(404, "This library no longer exists.")

    fun save(b: JSONObject): Lib = synchronized(lock) {
        val list = libraries().toMutableList()
        val existing = b.str("id")?.let { id -> list.firstOrNull { it.id == id } }
        val source = if (b.optString("source") == "smb") "smb" else "device"
        val kind = b.optString("kind").takeIf { it in setOf("movies", "series", "mixed") } ?: "mixed"
        val name = b.optString("name").trim().take(60)
        if (name.isEmpty()) throw ApiError(400, "Give the library a name.")
        val lib = if (source == "device") {
            val dir = File(b.optString("path").trim())
            if (!dir.isDirectory || !allowedDevicePath(dir)) throw ApiError(400, "Choose a folder on this device, a USB drive or an SD card.")
            Lib(existing?.id ?: newId(), name, kind, source, dir.canonicalPath, "", "", "", "", "")
        } else {
            val host = b.optString("host").trim().removePrefix("smb://").trim('/')
            val share = b.optString("share").trim().trim('/')
            if (host.isEmpty() || share.isEmpty()) throw ApiError(400, "Enter the computer's name or address and the shared folder.")
            val password = if (b.has("password") && b.optString("password").isNotEmpty()) b.optString("password") else existing?.password.orEmpty()
            Lib(existing?.id ?: newId(), name, kind, source, cleanRel(b.optString("path")), host, share,
                b.optString("user").trim(), password, b.optString("domain").trim())
        }
        if (lib.source == "smb") runCatching { smbList(lib, lib.path) }.onFailure { throw ApiError(400, smbError(it)) }
        if (existing != null) list[list.indexOf(existing)] = lib else list += lib
        writeLibraries(list)
        lib
    }

    fun delete(id: String) = synchronized(lock) {
        writeLibraries(libraries().filter { it.id != id })
        val index = readIndex()
        val items = index.optJSONArray("items") ?: JSONArray()
        val kept = JSONArray()
        for (i in 0 until items.length()) items.getJSONObject(i).takeIf { it.optString("lib") != id }?.let { kept.put(it) }
        writeIndex(index.put("items", kept))
    }

    private fun newId(): String = ByteArray(5).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

    // ------------------------------------------------------------------ device storage

    /** Internal storage plus every mounted USB drive and SD card. */
    fun volumes(): JSONArray {
        val out = JSONArray()
        val seen = HashSet<String>()
        val sm = ctx.getSystemService(StorageManager::class.java)
        for (v in sm.storageVolumes) {
            if (v.state != Environment.MEDIA_MOUNTED && v.state != Environment.MEDIA_MOUNTED_READ_ONLY) continue
            val dir = when {
                Build.VERSION.SDK_INT >= 30 -> v.directory
                v.isPrimary -> Environment.getExternalStorageDirectory()
                v.uuid != null -> File("/storage/${v.uuid}")
                else -> null
            } ?: continue
            if (!dir.isDirectory || !seen.add(dir.canonicalPath)) continue
            out.put(JSONObject().put("name", v.getDescription(ctx)).put("path", dir.canonicalPath)
                .put("removable", v.isRemovable).put("primary", v.isPrimary))
        }
        if (out.length() == 0) Environment.getExternalStorageDirectory().takeIf { it.isDirectory }?.let {
            out.put(JSONObject().put("name", "Internal storage").put("path", it.canonicalPath).put("removable", false).put("primary", true))
        }
        return out
    }

    private fun deviceRoots(): List<File> {
        val v = volumes()
        return List(v.length()) { File(v.getJSONObject(it).getString("path")) }
    }

    private fun allowedDevicePath(f: File): Boolean = deviceRoots().any { U.isInside(it, f) }

    /** Folders and videos in a device folder (any mounted volume). Used when choosing a library folder. */
    fun browseDevice(path: String): JSONObject {
        if (!Core.cfg.hasAllFiles()) throw ApiError(403, "Allow All files access for Nemesis Player to browse folders.")
        val dir = File(path)
        if (!dir.isDirectory || !allowedDevicePath(dir)) throw ApiError(400, "This folder isn't available.")
        val entries = (dir.listFiles() ?: emptyArray()).filter { !it.name.startsWith(".") }
            .map { Entry(it.name, it.isDirectory, if (it.isFile) it.length() else 0, it.lastModified()) }
        return listing(dir.canonicalPath, entries).put("parent", dir.parentFile?.takeIf { allowedDevicePath(it) }?.canonicalPath ?: JSONObject.NULL)
    }

    // ------------------------------------------------------------------ SMB network shares

    private fun smbContext(lib: Lib): CIFSContext {
        val base = SingletonContext.getInstance()
        return if (lib.user.isEmpty()) base.withGuestCrendentials()
        else base.withCredentials(NtlmPasswordAuthenticator(lib.domain.ifEmpty { null }, lib.user, lib.password))
    }

    private fun smbUrl(lib: Lib, rel: String, dir: Boolean): String {
        val parts = rel.split('/').filter { it.isNotEmpty() }
        val tail = parts.joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        return "smb://${lib.host}/${lib.share}/" + tail + if (dir && tail.isNotEmpty()) "/" else ""
    }

    private fun smbList(lib: Lib, rel: String): List<Entry> {
        val f = SmbFile(smbUrl(lib, rel, true), smbContext(lib))
        return f.listFiles().filter { !it.name.startsWith(".") && !it.name.endsWith("$/") }.map {
            val isDir = it.isDirectory
            Entry(it.name.trimEnd('/'), isDir, if (isDir) 0 else it.length(), it.lastModified())
        }
    }

    private fun smbError(e: Throwable): String {
        val m = (e.message ?: e.javaClass.simpleName).lowercase()
        return when {
            "logon" in m || "access" in m || "denied" in m || "password" in m -> "The computer refused the user name or password."
            "unknown" in m || "resolve" in m || "host" in m || "timed out" in m || "timeout" in m || "connect" in m -> "Couldn't reach that computer. Check its name or address."
            "bad network name" in m || "not found" in m -> "That shared folder wasn't found on the computer."
            else -> "Couldn't open the network share. Check the computer's name or address, the shared folder and the login."
        }
    }

    /** Lists shares (no share given) or a folder of a share, for choosing a library folder. */
    fun browseSmb(b: JSONObject): JSONObject {
        val existing = b.str("id")?.let { id -> libraries().firstOrNull { it.id == id } }
        val host = b.optString("host").trim().removePrefix("smb://").trim('/')
        if (host.isEmpty()) throw ApiError(400, "Enter the computer's name or address.")
        val lib = Lib("browse", "", "mixed", "smb", cleanRel(b.optString("path")), host, b.optString("share").trim().trim('/'),
            b.optString("user").trim(), b.optString("password").ifEmpty { existing?.password.orEmpty() }, b.optString("domain").trim())
        return try {
            if (lib.share.isEmpty()) {
                val shares = SmbFile("smb://$host/", smbContext(lib)).listFiles()
                    .map { it.name.trimEnd('/') }.filter { !it.endsWith("$") }
                JSONObject().put("shares", JSONArray(shares))
            } else listing(lib.path, smbList(lib, lib.path)).put("parent", if (lib.path.isEmpty()) JSONObject.NULL else lib.path.substringBeforeLast('/', ""))
        } catch (e: ApiError) { throw e } catch (e: Exception) { throw ApiError(400, smbError(e)) }
    }

    private fun listing(path: String, entries: List<Entry>): JSONObject {
        val dirs = entries.filter { it.dir }.sortedBy { it.name.lowercase() }
        val videos = entries.filter { !it.dir && U.isVideo(it.name) }.sortedBy { it.name.lowercase() }
        return JSONObject().put("path", path)
            .put("folders", JSONArray(dirs.map { it.name }))
            .put("videos", JSONArray(videos.map { JSONObject().put("name", it.name).put("size", it.size) }))
    }

    // ------------------------------------------------------------------ files of a library

    private fun cleanRel(rel: String): String {
        val parts = rel.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.any { it == ".." }) throw ApiError(400, "Invalid path.")
        return parts.joinToString("/")
    }

    private fun deviceFile(lib: Lib, rel: String): File {
        val root = File(lib.path)
        val f = File(root, cleanRel(rel))
        if (!U.isInside(root, f)) throw ApiError(403, "Forbidden")
        return f
    }

    /** Lists a folder of a library (relative path), for the folder view of the Local page. */
    fun browseLibrary(libId: String, rel: String): JSONObject {
        val lib = library(libId)
        val path = cleanRel(rel)
        val entries = if (lib.source == "smb") {
            try { smbList(lib, path) } catch (e: Exception) { throw ApiError(502, smbError(e)) }
        } else {
            val dir = deviceFile(lib, path)
            if (!dir.isDirectory) throw ApiError(404, "This folder isn't available. Is the drive connected?")
            (dir.listFiles() ?: emptyArray()).filter { !it.name.startsWith(".") }
                .map { Entry(it.name, it.isDirectory, if (it.isFile) it.length() else 0, it.lastModified()) }
        }
        return listing(path, entries).put("lib", lib.json()).put("parent", if (path.isEmpty()) JSONObject.NULL else path.substringBeforeLast('/', ""))
    }

    /** Size and stream of a library file, for the local HTTP server. Opens at [offset]. */
    class Source(val size: Long, val name: String, val open: (Long) -> InputStream)

    fun source(libId: String, rel: String): Source? {
        val lib = libraries().firstOrNull { it.id == libId } ?: return null
        val path = cleanRel(rel)
        if (!U.isVideo(path) && !U.isSub(path)) return null
        return if (lib.source == "smb") {
            val f = SmbFile(smbUrl(lib, path, false), smbContext(lib))
            if (!f.isFile) return null
            Source(f.length(), f.name) { offset -> f.openInputStream().also { if (offset > 0) it.skipFully(offset) } }
        } else {
            val f = deviceFile(lib, path)
            if (!f.isFile) return null
            Source(f.length(), f.name) { offset -> f.inputStream().also { if (offset > 0) it.skipFully(offset) } }
        }
    }

    private fun InputStream.skipFully(n: Long) {
        var left = n
        while (left > 0) {
            val skipped = skip(left)
            if (skipped <= 0) { if (read() < 0) return; left-- } else left -= skipped
        }
    }

    fun fileUrl(libId: String, rel: String): String {
        val token = Base64.encodeToString(rel.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        return "http://127.0.0.1:${Core.PORT}/local/file/$libId/$token"
    }

    fun decodeRel(token: String): String = String(Base64.decode(token, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING), Charsets.UTF_8)

    fun isLocal(candidate: JSONObject): Boolean =
        candidate.optString("sourceManifest") == SOURCE && candidate.optString("url").startsWith("http://127.0.0.1:${Core.PORT}/local/file/")

    // ------------------------------------------------------------------ scanning and matching

    private fun readIndex(): JSONObject = U.readJson(indexFile) ?: JSONObject()
    private fun writeIndex(j: JSONObject) = U.writeAtomic(indexFile, j.toString())

    fun isScanning() = scanning.isNotEmpty()

    /** Scans one library, or all of them, in the background. */
    fun scan(id: String?) {
        val targets = if (id != null) listOf(library(id)) else libraries()
        for (lib in targets) {
            if (scanning.putIfAbsent(lib.id, "Starting…") != null) continue
            Thread({
                try { scanNow(lib) }
                catch (e: Exception) { Core.diagnostics.error("Local library scan: ${lib.name}", e) }
                finally { scanning.remove(lib.id) }
            }, "local-scan-${lib.id}").start()
        }
    }

    private data class Found(val rel: String, val size: Long, val modified: Long)

    private fun walk(lib: Lib): List<Found> {
        val out = ArrayList<Found>()
        fun visit(rel: String, depth: Int) {
            if (out.size >= MAX_FILES || depth > MAX_DEPTH) return
            val entries = if (lib.source == "smb") runCatching { smbList(lib, rel) }.getOrDefault(emptyList())
            else (deviceFile(lib, rel).listFiles() ?: emptyArray()).filter { !it.name.startsWith(".") }
                .map { Entry(it.name, it.isDirectory, if (it.isFile) it.length() else 0, it.lastModified()) }
            for (e in entries) {
                val child = if (rel.isEmpty()) e.name else "$rel/${e.name}"
                if (e.dir) { if (!e.name.equals("sample", true) && !e.name.equals("extras", true)) visit(child, depth + 1) }
                else if (U.isVideo(e.name) && !Regex("(^|[ ._-])sample([ ._-]|$)", RegexOption.IGNORE_CASE).containsMatchIn(e.name)) {
                    out += Found(child, e.size, e.modified)
                }
                if (out.size >= MAX_FILES) return
            }
            scanning[lib.id] = "${out.size} videos found…"
        }
        visit(if (lib.source == "smb") lib.path else "", 0)
        return out
    }

    private fun scanNow(lib: Lib) {
        val found = walk(lib)
        val index = synchronized(lock) { readIndex() }
        val matches = index.optJSONObject("matches") ?: JSONObject()
        val previous = HashMap<String, JSONObject>()
        index.optJSONArray("items")?.let { arr -> for (i in 0 until arr.length()) arr.getJSONObject(i).let { previous["${it.optString("lib")}|${it.optString("rel")}"] = it } }
        val items = JSONArray()
        found.forEachIndexed { n, f ->
            scanning[lib.id] = "Matching ${n + 1} of ${found.size}…"
            val old = previous["${lib.id}|${f.rel}"]
            if (old != null && old.optLong("size") == f.size && old.optBoolean("manual")) { items.put(old); return@forEachIndexed }
            val p = parse(f.rel, lib.kind)
            val item = JSONObject().put("lib", lib.id).put("rel", f.rel).put("file", f.rel.substringAfterLast('/'))
                .put("size", f.size).put("modified", f.modified).put("type", p.type).put("query", p.title)
                .put("year", p.year ?: JSONObject.NULL)
            if (p.season != null) item.put("season", p.season).put("episode", p.episode)
            if (p.title.isNotEmpty()) {
                val key = "${p.type}|${norm(p.title)}|${p.year ?: ""}"
                val meta = matches.optJSONObject(key) ?: match(p.type, p.title, p.year)?.also { matches.put(key, it) }
                if (meta == null && !matches.has(key)) matches.put(key, JSONObject())
                if (meta != null && meta.optString("id").startsWith("tt")) {
                    item.put("imdbId", meta.getString("id")).put("name", meta.optString("name")).put("poster", meta.opt("poster") ?: JSONObject.NULL)
                        .put("titleYear", meta.optString("year"))
                }
            }
            items.put(item)
        }
        synchronized(lock) {
            val latest = readIndex()
            val kept = JSONArray()
            latest.optJSONArray("items")?.let { arr -> for (i in 0 until arr.length()) arr.getJSONObject(i).takeIf { it.optString("lib") != lib.id }?.let { kept.put(it) } }
            for (i in 0 until items.length()) kept.put(items.get(i))
            val scans = latest.optJSONObject("scanned") ?: JSONObject()
            scans.put(lib.id, System.currentTimeMillis())
            writeIndex(latest.put("items", kept).put("matches", matches).put("scanned", scans))
        }
    }

    data class Parsed(val type: String, val title: String, val year: String?, val season: Int?, val episode: Int?)

    private val episodeRe = Regex("(?i)(?:^|[ ._\\-\\[(])s(\\d{1,2})[ ._-]?e(\\d{1,3})|(?:^|[ ._\\-\\[(])(\\d{1,2})x(\\d{2,3})(?:[ ._\\-\\])]|$)")
    private val seasonFolderRe = Regex("(?i)^(season|series|staffel|saison|temporada|σεζόν|κύκλος)?[ ._-]*s?\\d{1,2}$|^(season|σεζόν|κύκλος)[ ._-]*\\d{1,2}.*$")
    private val yearRe = Regex("(?<![0-9])(19[2-9]\\d|20[0-4]\\d)(?![0-9])")
    private val junkRe = Regex("(?i)(?<![a-z])(2160p|1080p|1080i|720p|576p|480p|4k|uhd|hdr10?\\+?|hdr|dv|dovi|bluray|blu-ray|bdrip|brrip|web[ .-]?dl|webrip|web|hdtv|dvdrip|dvd|remux|x26[45]|h[ .]?26[45]|hevc|avc|xvid|divx|aac|ac3|eac3|dts|ddp?5[ .]1|atmos|10bit|proper|repack|extended|unrated|remastered|multi|dual|greek|ell|subs?|imax)(?![a-z])")

    fun parse(rel: String, kind: String): Parsed {
        val parts = rel.split('/')
        val file = parts.last().substringBeforeLast('.')
        val folders = parts.dropLast(1).reversed()
        val ep = if (kind != "movies") episodeRe.find(file) else null
        if (ep != null) {
            val season = (ep.groupValues[1].ifEmpty { ep.groupValues[3] }).toInt()
            val episode = (ep.groupValues[2].ifEmpty { ep.groupValues[4] }).toInt()
            var show = clean(file.substring(0, ep.range.first))
            if (show.isEmpty()) show = folders.firstOrNull { !seasonFolderRe.matches(it.trim()) }?.let { clean(it) }.orEmpty()
            val year = yearRe.find(file.substring(0, ep.range.first))?.value
            return Parsed("series", show, year, season, episode)
        }
        if (kind == "series") {
            // "Show/Season 1/01 - Pilot.mkv": episode number alone, season from the folder.
            val seasonFolder = folders.firstOrNull { seasonFolderRe.matches(it.trim()) }
            val num = Regex("^\\D{0,3}(\\d{1,3})(?!\\d)").find(file)?.groupValues?.get(1)?.toInt()
            val season = seasonFolder?.let { Regex("\\d{1,2}").find(it)?.value?.toInt() }
            val show = folders.firstOrNull { !seasonFolderRe.matches(it.trim()) }?.let { clean(it) }.orEmpty()
            if (num != null && season != null && show.isNotEmpty()) return Parsed("series", show, null, season, num)
        }
        var title = clean(file)
        var year = yearRe.findAll(file).lastOrNull()?.value
        val generic = title.length < 2 || title.lowercase() in setOf("movie", "film", "video", "main", "feature")
        if (generic && folders.isNotEmpty()) {
            title = clean(folders.first())
            year = yearRe.findAll(folders.first()).lastOrNull()?.value ?: year
        }
        return Parsed(if (kind == "series") "series" else "movie", title, year, null, null)
    }

    /** "The.Matrix.1999.1080p.BluRay.x264-GRP" → "The Matrix". */
    fun clean(raw: String): String {
        var s = raw.replace(Regex("\\[[^\\]]*\\]|\\{[^}]*\\}"), " ")
        s = s.replace(Regex("[._]+"), " ")
        yearRe.findAll(s).lastOrNull()?.let { m -> if (m.range.first > 0) s = s.substring(0, m.range.first) }
        junkRe.find(s)?.let { m -> if (m.range.first > 0) s = s.substring(0, m.range.first) }
        s = s.replace(Regex("\\([^)]*\\)"), " ").replace(Regex("\\s+-\\s*\\S*$"), " ")
        return s.replace(Regex("[\\s\\-]+"), " ").trim(' ', '-', '(', '[')
    }

    private fun norm(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}"), "").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    private fun match(type: String, title: String, year: String?): JSONObject? {
        val results = runCatching { Core.client.metadata.search(type, title) }.getOrDefault(emptyList())
            .filter { it.optString("id").startsWith("tt") }.take(10)
        if (results.isEmpty()) return null
        val want = norm(title)
        fun yearOf(m: JSONObject) = U.yearOf(m).toIntOrNull()
        val y = year?.toIntOrNull()
        val best = results.firstOrNull { y != null && yearOf(it)?.let { ry -> kotlin.math.abs(ry - y) <= 1 } == true && norm(it.optString("name")) == want }
            ?: results.firstOrNull { y != null && yearOf(it)?.let { ry -> kotlin.math.abs(ry - y) <= 1 } == true }
            ?: results.firstOrNull { norm(it.optString("name")) == want }
            ?: results.first().takeIf { y == null }
            ?: return null
        return JSONObject().put("id", best.optString("id")).put("name", best.optString("name"))
            .put("poster", best.str("poster") ?: JSONObject.NULL).put("year", U.yearOf(best))
    }

    /** Fixes a wrong or missing match by hand (from the Local page). */
    fun rematch(libId: String, rel: String, imdbId: String?, name: String?, poster: String?, type: String) = synchronized(lock) {
        val index = readIndex()
        val items = index.optJSONArray("items") ?: return@synchronized
        for (i in 0 until items.length()) {
            val it = items.getJSONObject(i)
            if (it.optString("lib") != libId || it.optString("rel") != rel) continue
            if (imdbId == null) { it.remove("imdbId"); it.remove("name"); it.remove("poster") }
            else it.put("imdbId", imdbId).put("name", name ?: "").put("poster", poster ?: JSONObject.NULL).put("type", type)
            it.put("manual", true)
        }
        writeIndex(index)
    }

    // ------------------------------------------------------------------ the Local page

    private fun mediaId(item: JSONObject): String {
        val imdb = item.optString("imdbId")
        if (!imdb.startsWith("tt")) return "lf" + sha(item.optString("lib") + "|" + item.optString("rel"))
        return if (item.optString("type") == "series" && item.has("season")) "$imdb:${item.optInt("season")}:${item.optInt("episode")}" else imdb
    }

    private fun sha(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    fun state(): JSONObject {
        val libs = libraries()
        val index = synchronized(lock) { readIndex() }
        val scanned = index.optJSONObject("scanned") ?: JSONObject()
        val items = index.optJSONArray("items") ?: JSONArray()
        val counts = HashMap<String, Int>()
        val titles = LinkedHashMap<String, JSONObject>()
        val unmatched = JSONArray()
        for (i in 0 until items.length()) {
            val it = items.getJSONObject(i)
            val libId = it.optString("lib")
            if (libs.none { l -> l.id == libId }) continue
            counts[libId] = (counts[libId] ?: 0) + 1
            val id = mediaId(it)
            val progress = Core.progress.get(id)
            val entry = JSONObject().put("id", id).put("lib", libId).put("rel", it.optString("rel")).put("file", it.optString("file"))
                .put("size", it.optLong("size")).put("pos", progress?.optDouble("pos", 0.0) ?: 0.0).put("dur", progress?.optDouble("dur", 0.0) ?: 0.0)
            if (it.has("season")) entry.put("season", it.optInt("season")).put("episode", it.optInt("episode"))
            val imdb = it.optString("imdbId")
            if (!imdb.startsWith("tt")) { unmatched.put(entry.put("query", it.optString("query")).put("type", it.optString("type"))); continue }
            val type = it.optString("type")
            val t = titles.getOrPut("$type:$imdb") {
                JSONObject().put("imdbId", imdb).put("type", type).put("name", it.optString("name")).put("year", it.optString("titleYear"))
                    .put("poster", it.opt("poster") ?: JSONObject.NULL).put("lib", libId).put("items", JSONArray()).put("added", 0L)
            }
            t.getJSONArray("items").put(entry)
            t.put("added", maxOf(t.optLong("added"), it.optLong("modified")))
        }
        for (t in titles.values) {
            val arr = t.getJSONArray("items")
            val sorted = List(arr.length()) { arr.getJSONObject(it) }.sortedWith(compareBy({ it.optInt("season") }, { it.optInt("episode") }, { -it.optLong("size") }))
            t.put("items", JSONArray(sorted)).put("size", sorted.sumOf { it.optLong("size") })
        }
        return JSONObject()
            .put("libraries", JSONArray(libs.map { l ->
                l.json().put("count", counts[l.id] ?: 0).put("scannedAt", scanned.optLong(l.id).takeIf { it > 0 } ?: JSONObject.NULL)
                    .put("scanning", scanning[l.id] ?: JSONObject.NULL)
            }))
            .put("titles", JSONArray(titles.values.sortedByDescending { it.optLong("added") }))
            .put("unmatched", unmatched)
            .put("scanning", isScanning())
            .put("allFiles", Core.cfg.hasAllFiles())
    }

    /** Creates a playable stream for a library file. Returns the media id and the candidate key for the players. */
    fun play(libId: String, rel: String): JSONObject {
        val lib = library(libId)
        val path = cleanRel(rel)
        if (!U.isVideo(path)) throw ApiError(400, "This isn't a video file.")
        val index = synchronized(lock) { readIndex() }
        var item: JSONObject? = null
        index.optJSONArray("items")?.let { arr -> for (i in 0 until arr.length()) arr.getJSONObject(i).takeIf { it.optString("lib") == libId && it.optString("rel") == path }?.let { item = it } }
        val it = item ?: JSONObject().put("lib", libId).put("rel", path).put("type", "movie")
        val id = mediaId(it)
        val size = it.optLong("size").takeIf { s -> s > 0 } ?: runCatching { source(libId, path)?.size }.getOrNull() ?: 0L
        val stream = JSONObject().put("url", fileUrl(libId, path)).put("name", lib.name).put("title", path.substringAfterLast('/'))
            .put("behaviorHints", JSONObject().put("filename", path.substringAfterLast('/')).put("videoSize", size))
        val type = if (it.optString("type") == "series" && id.contains(':')) "series" else "movie"
        val cid = Core.cands.create(stream, type, id, SOURCE, lib.name)
        return JSONObject().put("id", id).put("cid", cid).put("type", type)
    }
}
