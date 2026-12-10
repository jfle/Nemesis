package gr.fletouris.stremioffline

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Offline library on disk — same layout as the Termux version, so existing downloads carry over:
 *   Movies/<Title (Year)>/<Title (Year)>.mkv + .el.srt + poster.jpg + background.jpg + info.json
 *   Series/<Show (Year)>/info.json, Season 01/<Show - S01E01 - Title>.mkv (+ .el.srt, .thumb.jpg)
 */
class Library(private val cfg: Config, private val client: AddonClient) {
    data class Sub(val file: File, val lang: String, val n: Int)
    data class Episode(val season: Int, val episode: Int, val title: String, val overview: String, val released: String?,
                       val video: File, val size: Long, val subs: List<Sub>, val thumb: File?)
    data class Title(val type: String, val imdbId: String, val dir: File, val info: JSONObject,
                     val video: File? = null, val size: Long = 0, val subs: List<Sub> = emptyList(),
                     val episodes: Map<String, Episode> = emptyMap())

    private var cache: Pair<Map<String, Title>, Map<String, Title>>? = null
    private var cacheAt = 0L

    val root: File get() = cfg.downloadDir

    @Synchronized fun invalidate() { cache = null }

    @Synchronized fun saveSubtitle(video: File, lang: String, text: String, source: String, translationSource: String? = null): File {
        val saved = ClaudeSubtitleExchange.writeTranslation(video, text, lang)
        val dir = saved.parentFile!!
        val base = video.nameWithoutExtension
        val meta = SubMeta.read(dir, base)
        meta.put(saved.name, (meta.optJSONObject(saved.name) ?: JSONObject()).put("source", source))
        SubMeta.write(dir, base, meta)
        if (translationSource != null) SubMeta.recordTranslation(dir, base, saved.name, translationSource)
        invalidate()
        return saved
    }

    private fun info(dir: File) = U.readJson(File(dir, "info.json"))
    private fun writeInfo(dir: File, j: JSONObject) = U.writeAtomic(File(dir, "info.json"), j.toString(2))

    private fun subsFor(dir: File, files: Array<String>, video: String): List<Sub> {
        val base = video.substringBeforeLast('.')
        val fallback = cfg.subtitleLangs.firstOrNull() ?: "ell"
        val preferred = (listOfNotNull("ell", cfg.translationLanguage) + cfg.subtitleLangs).distinct()
        return files.filter { U.isSub(it) && it.startsWith("$base.") }.map { f ->
            val middle = f.substring(base.length + 1, f.length - U.ext(f).length - 1)
            val parts = middle.split('.')
            val lang = if (parts[0].isEmpty()) fallback else U.normLang(parts[0]).let { if (it == "und") fallback else it }
            Sub(File(dir, f), lang, parts.getOrNull(1)?.toIntOrNull() ?: 1)
        }.sortedWith(compareBy({ preferred.indexOf(it.lang).takeIf { rank -> rank >= 0 } ?: Int.MAX_VALUE },
            { it.lang }, { it.n }))
    }

    @Synchronized fun index(): Pair<Map<String, Title>, Map<String, Title>> {
        cache?.let { if (System.currentTimeMillis() - cacheAt < 10_000) return it }
        val movies = LinkedHashMap<String, Title>()
        val series = LinkedHashMap<String, Title>()
        File(root, "Movies").listFiles()?.filter { it.isDirectory }?.forEach { dir ->
            val inf = info(dir) ?: return@forEach
            val id = inf.optString("imdbId").ifEmpty { return@forEach }
            val files = dir.list() ?: return@forEach
            val v = files.filter { U.isVideo(it) }.maxByOrNull { File(dir, it).length() } ?: return@forEach
            movies[id] = Title("movie", id, dir, inf, File(dir, v), File(dir, v).length(), subsFor(dir, files, v))
        }
        File(root, "Series").listFiles()?.filter { it.isDirectory }?.forEach { dir ->
            val inf = info(dir) ?: return@forEach
            val id = inf.optString("imdbId").ifEmpty { return@forEach }
            val eps = LinkedHashMap<String, Episode>()
            val epInfo = inf.optJSONObject("episodes") ?: JSONObject()
            fun scan(d: File) {
                val files = d.list() ?: return
                for (f in files) {
                    if (!U.isVideo(f)) continue
                    val m = Regex("S(\\d{1,3})E(\\d{1,4})", RegexOption.IGNORE_CASE).find(f) ?: continue
                    val s = m.groupValues[1].toInt(); val e = m.groupValues[2].toInt()
                    val key = "$s:$e"
                    val vf = File(d, f)
                    if (eps[key] != null && eps[key]!!.size >= vf.length()) continue
                    val ei = epInfo.optJSONObject(key) ?: JSONObject()
                    val thumb = File(d, "${f.substringBeforeLast('.')}.thumb.jpg")
                    eps[key] = Episode(s, e, ei.optString("title"), ei.optString("overview"), ei.str("released"), vf, vf.length(),
                        subsFor(d, files, f), thumb.takeIf { it.exists() })
                }
            }
            scan(dir)
            dir.listFiles()?.filter { it.isDirectory }?.forEach { scan(it) }
            if (eps.isNotEmpty()) series[id] = Title("series", id, dir, inf, episodes = eps)
        }
        val r = movies to series
        cache = r; cacheAt = System.currentTimeMillis()
        return r
    }

    /** Video for "tt123" or "tt123:1:2". Returns (file, size, subs). */
    data class Local(val video: File, val size: Long, val subs: List<Sub>)
    fun find(mediaId: String): Local? {
        val id = U.parseId(mediaId)
        val (movies, series) = index()
        return if (id.isEpisode) series[id.imdbId]?.episodes?.get("${id.season}:${id.episode}")?.let { Local(it.video, it.size, it.subs) }
        else movies[id.imdbId]?.let { Local(it.video!!, it.size, it.subs) }
    }

    /** The stream's file name recorded when it was downloaded (release name: group, source, edition…). */
    fun sourceFilename(mediaId: String): String? {
        val id = U.parseId(mediaId)
        val inf = title(id.imdbId)?.info ?: return null
        val o = if (id.isEpisode) inf.optJSONObject("episodes")?.optJSONObject("${id.season}:${id.episode}") else inf
        return o?.str("sourceFilename")
    }

    fun title(imdbId: String): Title? = index().let { it.first[imdbId] ?: it.second[imdbId] }

    private fun findTitleDir(type: String, imdbId: String): File? =
        File(root, if (type == "movie") "Movies" else "Series").listFiles()?.firstOrNull { it.isDirectory && info(it)?.optString("imdbId") == imdbId }

    fun downloadImage(url: String?, f: File) {
        if (url.isNullOrEmpty() || f.exists()) return
        runCatching {
            client.http.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful || r.header("Content-Type")?.startsWith("image/") != true) return
                val b = r.body!!.bytes()
                if (b.size in 65 until 8 * 1024 * 1024) f.writeBytes(b)
            }
        }
    }

    data class Target(val titleDir: File, val dir: File, val baseName: String, val displayName: String)

    @Synchronized fun prepareTarget(type: String, imdbId: String, season: Int?, episode: Int?, meta: JSONObject?): Target {
        val name = meta?.str("name") ?: imdbId
        val year = U.yearOf(meta)
        val folderTitle = U.sanitize(if (year.isNotEmpty()) "$name ($year)" else name, 100)
        val top = File(root, if (type == "movie") "Movies" else "Series")
        var titleDir = findTitleDir(type, imdbId)
        if (titleDir == null) {
            titleDir = File(top, folderTitle)
            val other = info(titleDir)
            if (other != null && other.optString("imdbId") != imdbId) titleDir = File(top, U.sanitize("$folderTitle [$imdbId]", 120))
        }
        titleDir.mkdirs()
        val inf = info(titleDir) ?: JSONObject()
        inf.put("imdbId", imdbId).put("type", type)
        inf.put("name", meta?.str("name") ?: inf.optString("name", imdbId))
        inf.put("year", year.ifEmpty { inf.optString("year") })
        meta?.str("description")?.let { inf.put("description", it) }
        meta?.optJSONArray("genres")?.let { inf.put("genres", it) }
        meta?.str("imdbRating")?.let { inf.put("imdbRating", it) }
        meta?.str("runtime")?.let { inf.put("runtime", it) }
        meta?.str("logo")?.let { inf.put("logoUrl", it) }
        if (!inf.has("addedAt")) inf.put("addedAt", System.currentTimeMillis())

        var dir = titleDir
        var baseName = folderTitle
        var display = if (year.isNotEmpty()) "$name ($year)" else name
        var thumbUrl: String? = null
        if (type == "series" && season != null && episode != null) {
            val vids = meta?.optJSONArray("videos") ?: JSONArray()
            var ep: JSONObject? = null
            for (i in 0 until vids.length()) {
                val v = vids.getJSONObject(i)
                val e = if (v.has("episode")) v.optInt("episode") else v.optInt("number")
                if (v.optInt("season", -1) == season && e == episode) { ep = v; break }
            }
            val epTitle = ep?.str("name") ?: ep?.str("title") ?: ""
            val code = U.epCode(season, episode)
            dir = File(titleDir, "Season ${U.pad2(season)}").apply { mkdirs() }
            baseName = U.sanitize("${U.sanitize(name, 80)} - $code${if (epTitle.isNotEmpty()) " - $epTitle" else ""}", 150)
            display = "$name $code${if (epTitle.isNotEmpty()) " · $epTitle" else ""}"
            val eps = inf.optJSONObject("episodes") ?: JSONObject().also { inf.put("episodes", it) }
            val e = eps.optJSONObject("$season:$episode") ?: JSONObject()
            e.put("title", epTitle).put("released", ep?.str("released") ?: JSONObject.NULL).put("overview", ep?.str("overview") ?: ep?.str("description") ?: "")
            eps.put("$season:$episode", e)
            thumbUrl = ep?.str("thumbnail")
        }
        writeInfo(titleDir, inf)
        val td = titleDir; val d = dir; val bn = baseName
        Thread {
            downloadImage(meta?.str("poster"), File(td, "poster.jpg"))
            downloadImage(meta?.str("background"), File(td, "background.jpg"))
            downloadImage(thumbUrl, File(d, "$bn.thumb.jpg"))
            invalidate()
        }.start()
        return Target(titleDir, dir, baseName, display)
    }

    @Synchronized fun recordDownload(type: String, season: Int?, episode: Int?, titleDir: File, finalFile: File, sourceFilename: String?) {
        val inf = info(titleDir) ?: return
        val now = System.currentTimeMillis()
        if (type == "series") {
            val eps = inf.optJSONObject("episodes") ?: JSONObject().also { inf.put("episodes", it) }
            val e = eps.optJSONObject("$season:$episode") ?: JSONObject()
            e.put("file", finalFile.name).put("sourceFilename", sourceFilename ?: JSONObject.NULL).put("completedAt", now)
            eps.put("$season:$episode", e)
        } else {
            inf.put("file", finalFile.name).put("sourceFilename", sourceFilename ?: JSONObject.NULL).put("completedAt", now)
        }
        inf.put("updatedAt", now)
        writeInfo(titleDir, inf)
        invalidate()
    }

    private fun rmSafe(f: File) {
        if (!U.isInside(root, f) || f.canonicalPath == root.canonicalPath) throw IllegalStateException("Refusing to delete outside the library")
        if (!f.deleteRecursively() && f.exists()) throw IllegalStateException("Could not delete the downloaded file")
    }

    private fun hasVideo(d: File): Boolean = d.listFiles()?.any { (it.isFile && (U.isVideo(it.name) || it.name.endsWith(".part"))) || (it.isDirectory && hasVideo(it)) } == true

    @Synchronized fun cleanupTitleIfEmpty(titleDir: File?, type: String) {
        if (titleDir == null || !titleDir.exists()) return
        if (!hasVideo(titleDir)) rmSafe(titleDir)
        else if (type == "series") titleDir.listFiles()?.filter { it.isDirectory && !hasVideo(it) }?.forEach { rmSafe(it) }
        invalidate()
    }

    @Synchronized fun delete(mediaId: String) {
        val id = U.parseId(mediaId)
        val (movies, series) = index()
        if (id.isEpisode) {
            val t = series[id.imdbId] ?: throw IllegalArgumentException("Not found")
            val ep = t.episodes["${id.season}:${id.episode}"] ?: throw IllegalArgumentException("Episode not found")
            ep.subs.forEach { rmSafe(it.file) }
            ep.thumb?.let { rmSafe(it) }
            rmSafe(ep.video)
            t.info.optJSONObject("episodes")?.remove("${id.season}:${id.episode}")
            writeInfo(t.dir, t.info)
            cleanupTitleIfEmpty(t.dir, "series")
        } else {
            val t = movies[id.imdbId] ?: series[id.imdbId] ?: throw IllegalArgumentException("Not found")
            rmSafe(t.dir)
        }
        invalidate()
    }

    fun rel(f: File): String = f.canonicalPath.removePrefix(root.canonicalPath).trimStart('/')

    /** Sync results written by SubSyncer, keyed by subtitle file name. */
    fun syncInfo(video: File): JSONObject? = U.readJson(File(video.parentFile, "${video.nameWithoutExtension}.subsync.json"))

    private fun subsJson(video: File?, subs: List<Sub>): JSONArray {
        val rec = video?.let { syncInfo(it) }?.optJSONObject("files")
        return JSONArray().apply {
            subs.forEach {
                val o = rec?.optJSONObject(it.file.name)
                put(JSONObject().put("lang", it.lang).put("code", U.lang2(it.lang).uppercase()).put("path", rel(it.file)).put("name", it.file.name)
                    .put("sync", o?.optString("status") ?: JSONObject.NULL).put("badge", SubSyncer.badge(o) ?: JSONObject.NULL)
                    .put("note", o?.optString("note") ?: JSONObject.NULL))
            }
        }
    }

    fun summary(): JSONArray {
        val (movies, series) = index()
        val out = mutableListOf<Pair<Long, JSONObject>>()
        for (m in movies.values) {
            val genres = m.info.optJSONArray("genres")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()
            val j = JSONObject().put("id", m.imdbId).put("imdbId", m.imdbId).put("type", "movie")
                .put("name", m.info.optString("name")).put("year", m.info.optString("year")).put("description", m.info.optString("description"))
                .put("categories", JSONArray(Categories.forTitle(m.imdbId, m.info.optString("name"), genres)))
                .put("runtime", m.info.optString("runtime")).put("size", m.size)
                .put("poster", File(m.dir, "poster.jpg").exists()).put("background", File(m.dir, "background.jpg").exists())
                .put("path", rel(m.video!!)).put("subs", subsJson(m.video, m.subs))
            out += m.info.optLong("completedAt", m.info.optLong("addedAt")) to j
        }
        for (s in series.values) {
            val eps = s.episodes.values.sortedWith(compareBy({ it.season }, { it.episode }))
            val arr = JSONArray()
            eps.forEach { e ->
                arr.put(JSONObject().put("id", "${s.imdbId}:${e.season}:${e.episode}").put("season", e.season).put("episode", e.episode)
                    .put("title", e.title).put("overview", e.overview).put("size", e.size).put("path", rel(e.video))
                    .put("thumb", e.thumb?.let { rel(it) } ?: JSONObject.NULL).put("subs", subsJson(e.video, e.subs)))
            }
            val genres = s.info.optJSONArray("genres")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()
            val j = JSONObject().put("id", s.imdbId).put("imdbId", s.imdbId).put("type", "series")
                .put("name", s.info.optString("name")).put("year", s.info.optString("year")).put("description", s.info.optString("description"))
                .put("categories", JSONArray(Categories.forTitle(s.imdbId, s.info.optString("name"), genres)))
                .put("size", eps.sumOf { it.size })
                .put("poster", File(s.dir, "poster.jpg").exists()).put("background", File(s.dir, "background.jpg").exists())
                .put("episodes", arr)
            out += s.info.optLong("updatedAt", s.info.optLong("addedAt")) to j
        }
        return JSONArray(out.sortedByDescending { it.first }.map { it.second })
    }
}
