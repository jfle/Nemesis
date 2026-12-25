package gr.fletouris.nemesis

import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.io.ByteArrayOutputStream
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

/** The built-in Greek subtitle integration. Downloads also check timing against the finished video. */
class Subtitles(private val cfg: Config, private val client: AddonClient) {
    data class Result(
        val saved: MutableList<String> = mutableListOf(), val existing: MutableList<String> = mutableListOf(),
        var found: Int = 0, val errors: MutableList<String> = mutableListOf(), val refs: MutableList<String> = mutableListOf(),
    )

    data class Match(val url: String, val lang: String, val release: String, val fps: Double?, val hash: Boolean, val score: Int,
                     val source: String = "OpenSubtitles") {
        val verified get() = hash || score >= 40
    }

    data class OnlineTrack(
        val match: Match, val source: String, val rank: Int, val reference: Match? = null, val ai: Boolean = false,
        val localSource: File? = null, val embeddedTrack: Int? = null, val translationUpdate: Boolean = false,
    ) {
        val lang get() = match.lang
        fun sourceLabel(): String? = reference?.takeIf { ai }?.let {
            translationSourceLabel(it.lang, it.release, embeddedTrack)
        }
    }
    /** [translations] are the automatic choices (your Translate from languages); [manualTranslations] lets you pick
     *  any subtitle found, in any language, as the source of a translation (your languages first). */
    data class OnlineResult(val tracks: List<OnlineTrack>, val translations: List<OnlineTrack>, val failed: Boolean,
                            val manualTranslations: List<OnlineTrack> = translations)
    data class Source(val cues: List<Cue>, val label: String)

    fun matches(type: String, id: String, filename: String?, hash: String?, size: Long, includeCatalog: Boolean = true,
                attached: org.json.JSONArray? = null, refresh: Boolean = false): List<Match> {
        val titleId = U.parseId(id).clean
        val release = Release.parse(filename)
        val validHash = hash?.takeIf(OS_HASH::matches)
        val matched = runCatching { client.subtitles(OPENSUBTITLES, type, titleId, filename, validHash, size, timeoutMs = 7_000) }
        val extras = if (includeCatalog && (filename != null || validHash != null)) runCatching {
            if (refresh) client.invalidate("os-catalog:$type:$titleId")
            catalog(type, titleId)
        } else null
        fun parse(item: JSONObject, hashQuery: Boolean, source: String, streamMatch: Boolean = false): Match? {
            val url = item.str("url") ?: return null
            if (!url.startsWith("https://", true) && !url.startsWith("http://", true)) return null
            val subName = item.optString("subtitleFileName")
            val name = listOf(item.optString("movieReleaseName"), subName).filter(String::isNotBlank).joinToString(" ")
            if (INCOMPLETE.containsMatchIn(subName.ifBlank { item.optString("movieReleaseName") })) return null
            val lang = AudioLanguages.code(item.optString("lang"))
            if (lang == "und") return null
            val fps = item.optInt("fpsMilli").takeIf { it > 0 }?.let { it / 1000.0 }
            val hashMatch = hashQuery && validHash != null && size > 0 && item.optString("m") == "h"
            val subRelease = Release.parseSubtitle(item.optString("movieReleaseName"), subName, item.optString("releaseGroup"))
            val score = if (streamMatch) 40 else ReleaseMatch.score(release, subRelease, fps, hashMatch)
            return Match(url, lang, name, fps, hashMatch, score, source)
        }
        val bundled = (0 until (attached?.length() ?: 0)).mapNotNull { attached?.optJSONObject(it) }
            .mapNotNull { parse(it, false, "Stream subtitles", streamMatch = true) }
        val native = matched.getOrDefault(emptyList()).mapNotNull { parse(it, true, "OpenSubtitles") } +
            extras?.getOrDefault(emptyList()).orEmpty().mapNotNull { parse(it, false, "OpenSubtitles") }
        val preferred = cfg.subtitleLangs + listOfNotNull(cfg.translationLanguage)
        val needFallback = preferred.any { lang -> (bundled + native).none { it.lang == lang } }
        val extra = if (needFallback) runCatching {
            // This catalog only needs the movie or episode ID.
            client.subtitles(SUBTITLE_DB, type, titleId, null, null, 0, timeoutMs = 5_000)
                .mapNotNull { parse(it, false, "The Subtitle DB") }
        } else null
        val other = if (needFallback) {
            cfg.streamProviders.filter { it != OPENSUBTITLES && it != SUBTITLE_DB }.take(4).flatMap { manifest ->
                val info = client.manifest(manifest)
                val resources = info.optJSONArray("resources")
                if ((0 until (resources?.length() ?: 0)).none {
                    resources?.optString(it) == "subtitles" || resources?.optJSONObject(it)?.optString("name") == "subtitles"
                }) return@flatMap emptyList()
                runCatching { client.subtitles(manifest, type, titleId, filename, validHash, size, timeoutMs = 5_000) }
                    .getOrDefault(emptyList()).mapNotNull { parse(it, true, info.optString("name", "Subtitle addon")) }
            }
        } else emptyList()
        if (bundled.isEmpty() && other.isEmpty() && matched.isFailure && extras?.isSuccess != true && extra?.isSuccess != true)
            throw matched.exceptionOrNull()!!
        return (bundled + native + extra?.getOrDefault(emptyList()).orEmpty() + other)
            .distinctBy { it.url to it.lang }.sortedWith(compareByDescending<Match> { it.hash }.thenByDescending { it.score })
    }

    fun onlineTracks(stream: JSONObject, downloaded: File? = null, refresh: Boolean = false): OnlineResult {
        val type = stream.getString("type")
        val id = stream.getString("mediaId")
        if (type !in setOf("movie", "series")) return OnlineResult(emptyList(), emptyList(), false)
        val filename = stream.str("filename") ?: stream.str("label")?.lineSequence()?.firstOrNull()
        val hash = downloaded?.let { runCatching { OsHash.of(it) }.getOrNull() } ?: stream.str("videoHash")
        val matches = runCatching { matches(type, id, filename, hash, downloaded?.length() ?: stream.optLong("videoSize"),
            attached = stream.optJSONArray("subtitles"), refresh = refresh) }
        val candidates = matches.getOrDefault(emptyList())
        val ai = Core.ai
        val target = ai.targetLang()
        val sources = translationSources(candidates, target)
        val translationSource = sources.firstOrNull()
        val reference = translationSource?.takeIf { it.verified }
        val preferred = cfg.subtitleLangs.toList()
        val native = candidates.groupBy { it.lang }.values.flatMap { entries ->
            entries.take(if (entries.first().lang in preferred) 5 else 2).map {
                when {
                    it.verified -> OnlineTrack(it, it.source, 0)
                    reference != null && it.lang != reference.lang -> OnlineTrack(it, it.source, 1, reference)
                    else -> OnlineTrack(it, it.source, 3)
                }
            }
        }
        val translations = if (ai.canTranslate()) {
            val local = downloaded?.let { Core.library.find(id) }?.takeIf { it.video == downloaded }
            val saved = local?.let { savedTranslationOptions(it, target) }.orEmpty()
            saved + translationOptions(sources, target, limit = sources.size)
        } else emptyList()
        val manual = if (ai.canTranslate()) {
            val local = downloaded?.let { Core.library.find(id) }?.takeIf { it.video == downloaded }
            val saved = local?.let { savedTranslationOptions(it, target, anyLanguage = true) }.orEmpty()
            // Up to 4 subtitles per language, so a long list of English releases can't push the other languages out.
            val any = translationSources(candidates, target).groupBy { it.lang }.values.flatMap { it.take(4) }
                .sortedBy { sourceLanguageRank(it.lang) }
            saved + translationOptions(any, target, limit = 60)
        } else emptyList()
        val tracks = native.sortedWith(compareBy(
            { preferred.indexOf(it.lang).takeIf { i -> i >= 0 } ?: Int.MAX_VALUE }, { it.rank }, { -it.match.score }
        )).take(100)
        return OnlineResult(tracks, translations, matches.isFailure, manual)
    }

    fun saveTrackForDownload(video: File, track: OnlineTrack, cached: File): File {
        require(video.isFile && U.isInside(Core.library.root, video)) { "This download is no longer available." }
        val text = cached.readText()
        val saved = Core.library.saveSubtitle(video, track.lang, text, if (track.ai) "ai" else track.source, track.sourceLabel())
        cached.delete()
        return saved
    }

    fun lastTranslationSource(video: File): String? =
        SubMeta.read(requireNotNull(video.parentFile), video.nameWithoutExtension).str("lastTranslationSource")

    private fun savedTranslationOptions(local: Library.Local, target: String, anyLanguage: Boolean = false): List<OnlineTrack> {
        fun track(file: File, lang: String, label: String, embedded: Int? = null): OnlineTrack {
            val match = Match(file.toURI().toString(), lang, label, null, false, 40)
            return OnlineTrack(match.copy(lang = target), "AI translation", if (embedded != null) EMBEDDED_TRANSLATION_RANK else 2, match, true, file, embedded)
        }
        val sidecars = local.subs.filter { it.lang != target && it.lang != "und" && it.file.isFile && U.isInside(local.video.parentFile!!, it.file) }
            .map { track(it.file, it.lang, it.file.name) }
        val embedded = runCatching { if (Mkv.isMkv(local.video)) Mkv.read(local.video, withCues = false)?.textTracks else null }.getOrNull()
            .orEmpty().filter { (anyLanguage || !it.forced) && AudioLanguages.code(it.lang) != target }
            .map { track(local.video, AudioLanguages.code(it.lang), it.name ?: "Embedded track ${it.number}", it.number) }
        return (embedded + sidecars).sortedBy { sourceLanguageRank(it.reference?.lang.orEmpty()) }
    }

    private fun checkLength(cues: List<Cue>, match: Match, durationMs: Long): List<Cue> {
        if (durationMs <= 0 || match.hash) return cues
        val fit = SyncEngine.durationOnly(cues, durationMs)
        require(fit.status != "rejected") { "This subtitle does not match the video length." }
        return if (fit.changes) fit.apply(cues) else cues
    }

    internal fun onlineTranslationSource(track: OnlineTrack, durationMs: Long): List<Cue> {
        val ref = requireNotNull(track.reference)
        val source = track.localSource
        val raw = if (source == null) usableCues(ref, 5)
            else if (track.embeddedTrack != null) Mkv.read(source)?.textTracks?.firstOrNull { it.number == track.embeddedTrack }?.cues
            else source.inputStream().use(::readBounded).let { SubText.parse(decode(it, ref.lang).first) }
        val cues = raw?.takeIf { it.size >= 5 && SubText.translationProgress(it) == null }
            ?: throw IllegalArgumentException("The source subtitle could not be loaded.")
        return checkLength(cues, ref, durationMs)
    }

    fun saveOnlineTrack(track: OnlineTrack, dir: File, verifiedOnly: Boolean = false, fresh: Boolean = false,
                        durationMs: Long = 0): File {
        var cues: List<Cue>
        var aligned = false
        if (track.ai) {
            cues = Core.ai.translateOnline(onlineTranslationSource(track, durationMs), track.lang, fresh)
        } else {
            cues = usableCues(track.match) ?: throw IllegalArgumentException("This subtitle could not be loaded.")
            if (!track.match.verified && track.reference != null) {
                val reference = usableCues(track.reference, 30)
                val fit = reference?.let {
                    val fpsRatio = track.match.fps?.let { targetFps -> track.reference.fps?.let { refFps -> targetFps / refFps } }
                    SplitSync.verdict(cues, it, "the release-matched subtitle", scaleHint = fpsRatio)
                }
                if (fit?.changes == true && fit.conf >= 0.5) cues = fit.apply(cues)
                else if (verifiedOnly && fit?.status != "ok") throw IllegalArgumentException("The subtitle could not be synchronized.")
                aligned = fit != null && fit.conf >= 0.5 && fit.status in setOf("ok", "synced", "fps", "split")
            } else if (verifiedOnly && !track.match.verified) throw IllegalArgumentException("The subtitle timing could not be verified.")
            cues = checkLength(cues, track.match, durationMs)
        }
        return writeOnlineTrack(cues, track.lang, dir).also { if (aligned) referenceTimed += it.absolutePath }
    }

    /** Subtitle files whose timing was fitted to a subtitle made for this exact release (6.11). */
    private val referenceTimed: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())

    /**
     * How this subtitle's timing is already known, so it needs no check against the dialogue (6.11), or null.
     * Made for this release (OpenSubtitles file hash or release name), fitted to such a subtitle, or translated
     * line by line from one of those or from the subtitles built into the video: translation keeps every timing.
     */
    fun knownTiming(track: OnlineTrack, file: File): String? = timingReason(track, file.absolutePath in referenceTimed)

    internal fun writeOnlineTrack(cues: List<Cue>, language: String, dir: File): File {
        check(dir.isDirectory || dir.mkdirs()) { "Couldn't open the subtitle cache." }
        val target = File.createTempFile("online-$language-", ".srt", dir)
        try {
            target.writeText(SubText.toSrt(cues), Charsets.UTF_8)
            return target
        } catch (error: Exception) {
            target.delete()
            throw error
        }
    }

    fun usableCues(match: Match, minLines: Int = 5): List<Cue>? =
        downloadText(match.url, match.lang, 12_000)?.let(SubText::parse)
            ?.takeIf { it.size >= minLines && SubText.translationProgress(it) == null }

    /** A subtitle saved with the download to translate from, or else a text track inside the video. */
    fun localTranslationSource(local: Library.Local, target: String): Source? {
        val saved = local.subs.asSequence().filter { it.lang != target && it.lang != "und" }
            .sortedBy { sourceLanguageRank(it.lang) }.firstNotNullOfOrNull { sidecar ->
            runCatching {
                if (!U.isInside(local.video.parentFile!!, sidecar.file)) return@runCatching null
                val data = sidecar.file.inputStream().use(::readBounded)
                SubText.parse(decode(data, sidecar.lang).first)
                    .takeIf { it.size >= 5 && SubText.translationProgress(it) == null }
                    ?.let { Source(it, translationSourceLabel(sidecar.lang, sidecar.file.name)) }
            }.getOrNull()
        }
        if (saved != null) return saved

        return runCatching {
            if (!Mkv.isMkv(local.video)) return@runCatching null
            Mkv.read(local.video)?.textTracks.orEmpty().filter {
                !it.forced && it.cues.size >= 5 && AudioLanguages.code(it.lang) != target &&
                    SubText.translationProgress(it.cues) == null
            }.minWithOrNull(compareBy<MkvTextTrack> { sourceLanguageRank(AudioLanguages.code(it.lang)) }
                .thenByDescending { it.cues.size })?.let {
                Source(it.cues, translationSourceLabel(AudioLanguages.code(it.lang), it.name ?: "Embedded track ${it.number}", it.number))
            }
        }.getOrNull()
    }

    /** Subtitles a translation may be made from, in any language. See [rankTranslationSources] for the order. */
    fun translationSources(matches: List<Match>, target: String): List<Match> =
        rankTranslationSources(matches, target, cfg.subtitleSources)

    private fun sourceLanguageRank(language: String) = cfg.subtitleSources.indexOf(language).takeIf { it >= 0 } ?: Int.MAX_VALUE

    private fun readBounded(input: InputStream): ByteArray {
        val buffer = ByteArray(8192)
        val result = ByteArrayOutputStream()
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return result.toByteArray()
            require(result.size() + read <= 10 * 1024 * 1024) { "Subtitle is too large." }
            result.write(buffer, 0, read)
        }
    }

    private fun utf8Strict(b: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(b)).toString()
    } catch (_: CharacterCodingException) { null }

    private fun legacy(b: ByteArray, lang: String): String {
        if (lang == "ell") {
            // 'Ά' is 0xA2 in Windows-1253 but 0xB6 in ISO-8859-7 (where 0xB6 would be '¶').
            var a2 = 0; var b6 = 0
            for (x in b) { if (x == 0xA2.toByte()) a2++ else if (x == 0xB6.toByte()) b6++ }
            return String(b, Charset.forName(if (b6 > a2) "ISO-8859-7" else "windows-1253"))
        }
        return String(b, Charset.forName(legacyCharset(lang)))
    }

    /** Returns text + format ("srt" / "vtt") or null format if not a subtitle. */
    fun decode(input: ByteArray, lang: String): Pair<String, String?> {
        var b = input
        if (b.size > 2 && b[0] == 0x1f.toByte() && b[1] == 0x8b.toByte()) b = GZIPInputStream(ByteArrayInputStream(b)).use(::readBounded)
        if (b.size > 2 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()) return "" to null
        var text = when {
            b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte() -> String(b, 3, b.size - 3, Charsets.UTF_8)
            b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16LE)
            b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16BE)
            else -> utf8Strict(b) ?: legacy(b, lang)
        }
        text = text.removePrefix("﻿").replace("\r\n", "\n").replace('\r', '\n').trimStart()
        val fmt = when {
            text.startsWith("WEBVTT") -> "vtt"
            Regex("\\d{1,2}:\\d{2}:\\d{2}[,.]\\d{1,3}\\s*-->\\s*\\d{1,2}:\\d{2}:\\d{2}").containsMatchIn(text) -> "srt"
            else -> null
        }
        return text to fmt
    }

    private fun cues(t: String) = Regex("-->").findAll(t).count()
    private fun hash(t: String): String = MessageDigest.getInstance("SHA-1").digest(t.replace(Regex("\\s+"), " ").trim().toByteArray())
        .joinToString("") { "%02x".format(it) }

    private fun download(url: String, timeoutMs: Long = cfg.subtitleTimeoutMs): ByteArray {
        val c = client.http.newBuilder().callTimeout(timeoutMs, TimeUnit.MILLISECONDS).build()
        c.newCall(Request.Builder().url(url).header("User-Agent", client.ua).build()).execute().use { r ->
            if (!r.isSuccessful) throw HttpException(r.code, "HTTP ${r.code}")
            return r.body!!.byteStream().use(::readBounded)
        }
    }

    /** Downloads and decodes one subtitle. */
    fun downloadText(url: String, lang: String, timeoutMs: Long = 20_000): String? =
        runCatching { decode(download(url, timeoutMs), lang).let { (text, format) -> text.takeIf { format != null } } }.getOrNull()

    /**
     * The OpenSubtitles v3 list for a title (release names, fps, hash flags), cached for 30 minutes — used to rank
     * streams by whether a subtitle fits them *before* downloading.
     */
    fun catalog(type: String, mediaId: String): List<JSONObject> = client.cached("os-catalog:$type:$mediaId", 300_000) {
        org.json.JSONArray(client.subtitles(OPENSUBTITLES, type, mediaId, null, null, 0, timeoutMs = 8_000))
    }.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }

    fun fetchFor(type: String, mediaId: String, dir: File, baseName: String, filename: String?,
                 videoHash: String? = null, videoSize: Long = 0, extraSlots: Int = 0,
                 attached: org.json.JSONArray? = null): Result {
        val res = Result()
        val wanted = cfg.subtitleLangs.toList()
        val matches = runCatching { matches(type, mediaId, filename, videoHash, videoSize, attached = attached) }
            .onFailure { res.errors += "OpenSubtitles could not be reached." }.getOrDefault(emptyList())
        res.refs += matches.filter { it.lang == "eng" }.map { it.url }.distinct()
        val candidates = matches.filter { it.lang in wanted }
        res.found = candidates.size
        val metaOut = SubMeta.read(dir, baseName)

        val hashes = HashSet<String>()
        val count = HashMap<String, Int>()
        dir.list()?.filter { U.isSub(it) && it.startsWith("$baseName.") }?.forEach { f ->
            val lang = U.normLang(f.substring(baseName.length + 1).substringBefore('.'))
            count[lang] = (count[lang] ?: 0) + 1
            if (lang in wanted) res.existing += f
            runCatching { hashes += hash(File(dir, f).readText()) }
        }
        for (lang in wanted) {
            var have = count[lang] ?: 0
            for (c in candidates.filter { it.lang == lang }.take(12)) {
                if (have >= cfg.maxSubsPerLang + extraSlots) break
                try {
                    val (text, fmt) = decode(download(c.url, 20_000), lang)
                    if (fmt == null || cues(text) < 5 || SubText.translationProgress(SubText.parse(text)) != null) continue
                    val h = hash(text)
                    if (!hashes.add(h)) continue
                    val code = U.lang2(lang)
                    var name = "$baseName.$code.$fmt"
                    var i = 2
                    while (File(dir, name).exists()) name = "$baseName.$code.${i++}.$fmt"
                    File(dir, name).writeText(text, Charsets.UTF_8)
                    metaOut.put(name, JSONObject().put("release", c.release).put("fps", c.fps ?: JSONObject.NULL)
                        .put("hash", c.hash).put("score", c.score).put("addon", c.source))
                    have++
                    res.saved += name
                } catch (e: Exception) { res.errors += "${U.redact(c.url)}: ${e.message}" }
            }
        }
        // Preferred source languages set the order, they don't limit: with nothing in your languages, the best
        // subtitle in any other language is kept, so the download can still be translated offline.
        if (res.saved.isEmpty() && res.existing.isEmpty() && cfg.showSourceFallback) {
            val other = translationSources(matches.filter { it.lang !in wanted }, cfg.subtitleLanguage)
            for (c in other.take(4)) {
                val saved = runCatching {
                    val (text, fmt) = decode(download(c.url, 20_000), c.lang)
                    if (fmt == null || cues(text) < 5 || SubText.translationProgress(SubText.parse(text)) != null) return@runCatching null
                    val name = "$baseName.${U.lang2(c.lang)}.$fmt"
                    if (File(dir, name).exists()) return@runCatching null
                    File(dir, name).writeText(text, Charsets.UTF_8)
                    metaOut.put(name, JSONObject().put("release", c.release).put("fps", c.fps ?: JSONObject.NULL)
                        .put("hash", c.hash).put("score", c.score).put("addon", c.source))
                    name
                }.getOrNull()
                if (saved != null) { res.saved += saved; break }
            }
        }
        if (res.saved.isNotEmpty()) SubMeta.write(dir, baseName, metaOut)
        return res
    }

    companion object {
        /** See [knownTiming]; [fitted]: the file was fitted to a release-matched subtitle. */
        internal fun timingReason(track: OnlineTrack, fitted: Boolean): String? {
            val ref = track.reference
            return when {
                !track.ai && track.match.hash -> "made for this exact file"
                !track.ai && track.match.verified -> "made for this release"
                !track.ai && fitted -> "fitted to a subtitle made for this release"
                track.ai && (track.embeddedTrack != null || ref?.url?.startsWith("builtin:") == true) -> "translated from the subtitles built into the video"
                track.ai && ref?.verified == true -> "translated from a subtitle made for this release"
                else -> null
            }
        }

        /**
         * The automatic order for each language: subtitles made for this release, then other subtitles in that
         * language (the automatic sync times them to the audio), then AI translations of subtitle files, best source
         * first, then AI translations of the tracks inside the video. A human subtitle reads better than a machine
         * translation; a translation is made only when there is none.
         * The pair's second value asks for a release-verified file only.
         */
        internal fun automaticAttempts(result: OnlineResult, languages: List<String>, translate: Boolean): List<Pair<OnlineTrack, Boolean>> =
            languages.flatMap { language ->
                val originals = result.tracks.filter { !it.ai && it.lang == language }
                val translations = if (translate) result.translations.filter { it.lang == language } else emptyList()
                val verified = originals.filter { it.rank < 2 }
                verified.map { it to true } +
                    originals.filter { it.rank > 0 }.map { it to false } +
                    translations.sortedBy { it.rank }.partition { it.embeddedTrack == null }.toList().flatMap { ranked ->
                        // Keep the best alternatives plus a candidate for each remaining source language.
                        val seen = mutableSetOf<String?>()
                        ranked.filterIndexed { i, t -> seen.add(t.reference?.lang) || i < 4 }
                    }.map { it to false }
            }

        fun translationSourceLabel(language: String, release: String, embedded: Int? = null): String =
            listOfNotNull(language, embedded?.let { "embedded $it" }, release.trim().takeIf(String::isNotBlank)).joinToString(" · ")

        /**
         * Orders subtitles a translation may be made from. Any language qualifies except the target itself: a subtitle
         * made for this exact release first (its timing carries over), then one whose frame rate fits the release,
         * then your preferred source languages in order, then every other language, best match first. A subtitle with
         * a negative fit score is a known mismatch and is dropped, never repaired.
         */
        internal fun rankTranslationSources(matches: List<Match>, target: String, preferred: List<String>): List<Match> {
            val releaseFps = matches.firstOrNull { it.hash && it.fps != null }?.fps
                ?: matches.firstOrNull { it.verified && it.fps != null }?.fps
            fun languageRank(lang: String) = preferred.indexOf(lang).takeIf { it >= 0 } ?: preferred.size
            return matches.filter { it.lang != target && it.lang != "und" && it.lang.isNotBlank() && it.score >= 0 }
                .sortedWith(compareByDescending<Match> { it.hash }.thenByDescending { it.verified }
                    .thenByDescending { fpsFit(it.fps, releaseFps) }
                    .thenBy { languageRank(it.lang) }.thenByDescending { it.score })
        }

        /** 2: same frame rate as the release, 1: unknown, 0: a different frame rate (it would need rescaling). */
        internal fun fpsFit(fps: Double?, releaseFps: Double?): Int = when {
            fps == null || releaseFps == null -> 1
            kotlin.math.abs(fps - releaseFps) < 0.05 -> 2
            else -> 0
        }

        internal fun translationOptions(sources: List<Match>, target: String, limit: Int = 12): List<OnlineTrack> =
            sources.distinctBy { it.url }.take(limit).map { source ->
                OnlineTrack(source.copy(lang = target), "AI translation", if (source.verified) 2 else 4, source, ai = true)
            }

        /** The usual pre-Unicode encoding of subtitles in [lang], so any source language decodes cleanly. */
        internal fun legacyCharset(lang: String): String = when (lang) {
            "rus", "bul", "srp", "ukr", "bel", "mkd", "scc" -> "windows-1251"
            "pol", "hrv", "ron", "rum", "sqi", "alb", "cze", "ces", "slo", "slk", "hun", "slv", "bos", "scr" -> "windows-1250"
            "tur" -> "windows-1254"
            "heb" -> "windows-1255"
            "ara", "per", "fas", "urd" -> "windows-1256"
            "lit", "lav", "est" -> "windows-1257"
            "vie" -> "windows-1258"
            "tha" -> "x-windows-874"
            "chi", "zho", "zht", "zhe" -> "GBK"
            "jpn" -> "Shift_JIS"
            "kor" -> "EUC-KR"
            else -> "windows-1252"
        }.takeIf { runCatching { Charset.isSupported(it) }.getOrDefault(false) } ?: "windows-1252"

        /** After every translation of a subtitle file (ranks 2 and 4). */
        private const val EMBEDDED_TRANSLATION_RANK = 5
        const val OPENSUBTITLES = "https://opensubtitles-v3.strem.io/manifest.json"
        private const val SUBTITLE_DB = "https://api.thesubtitledb.org/integrations/stremio/manifest.json"
        private val OS_HASH = Regex("[0-9a-f]{16}", RegexOption.IGNORE_CASE)
        private val INCOMPLETE = Regex("""(?:^|[. _-])(?:forced|(?:cd|disc)[ ._-]*[12])(?:$|[. _-])""", RegexOption.IGNORE_CASE)
    }
}

/** "<base>.subsmeta.json": where each saved subtitle came from (release name, fps, hash match, fit score). */
object SubMeta {
    private fun file(dir: File, base: String) = File(dir, "$base.subsmeta.json")
    fun read(dir: File, base: String): JSONObject = U.readJson(file(dir, base)) ?: JSONObject()
    @Synchronized fun write(dir: File, base: String, j: JSONObject) { runCatching { U.writeAtomic(file(dir, base), j.toString()) } }

    @Synchronized fun recordTranslation(dir: File, base: String, name: String, label: String) {
        val metadata = read(dir, base)
        metadata.put("lastTranslationSource", label)
        metadata.put(name, (metadata.optJSONObject(name) ?: JSONObject()).put("source", "ai").put("translationSource", label))
        write(dir, base, metadata)
    }
}
