package gr.fletouris.nemesis

import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/** One subtitle line, times in milliseconds. Pure Kotlin – no Android dependencies (unit-tested on the JVM). */
data class Cue(val start: Long, val end: Long, val text: String)

/* ------------------------------------------------------------------ text formats */

object SubText {
    private const val T = """(?:\d{1,3}:)?\d{1,2}:\d{2}[,.]\d{1,3}"""
    private val ARROW = Regex("""^\s*($T)\s*-->\s*($T)""")
    private val TIME = Regex("""^(?:(\d{1,3}):)?(\d{1,2}):(\d{2})[,.](\d{1,3})$""")
    private val NUM = Regex("""^\s*\d+\s*$""")

    fun parseTime(s: String): Long? {
        val m = TIME.find(s.trim()) ?: return null
        val (h, mi, se, ms) = m.destructured
        return (h.ifEmpty { "0" }.toLong() * 3600 + mi.toLong() * 60 + se.toLong()) * 1000 + ms.padEnd(3, '0').toLong()
    }

    /** SRT, WebVTT or ASS/SSA → cues sorted by start. */
    fun parse(text: String): List<Cue> {
        val t = text.removePrefix("﻿").replace("\r\n", "\n").replace('\r', '\n')
        if (t.contains("[Events]") && t.contains("Dialogue:")) return parseAss(t)
        val lines = t.split('\n')
        val out = ArrayList<Cue>()
        var i = 0
        while (i < lines.size) {
            val m = ARROW.find(lines[i])
            if (m == null) { i++; continue }
            val s = parseTime(m.groupValues[1]); val e = parseTime(m.groupValues[2]); i++
            val sb = StringBuilder()
            while (i < lines.size && lines[i].isNotBlank()) {
                if (ARROW.containsMatchIn(lines[i])) break
                // malformed SRT without blank separator: "12" followed by a timing line
                if (NUM.matches(lines[i]) && i + 1 < lines.size && ARROW.containsMatchIn(lines[i + 1])) { i++; break }
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(lines[i].trimEnd()); i++
            }
            if (s != null && e != null && sb.isNotBlank()) out += Cue(s, max(e, s + 1), sb.toString())
        }
        out.sortBy { it.start }
        return out
    }

    private fun assTime(s: String): Long? {
        val p = s.trim().split(':', '.')
        if (p.size != 4) return null
        return runCatching { (p[0].toLong() * 3600 + p[1].toLong() * 60 + p[2].toLong()) * 1000 + p[3].padEnd(3, '0').take(3).toLong() }.getOrNull()
    }

    fun assText(raw: String): String = raw.replace(Regex("""\{[^}]*\}"""), "")
        .replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ").trim()

    fun parseAss(t: String): List<Cue> {
        var fmt = listOf("Layer", "Start", "End", "Style", "Name", "MarginL", "MarginR", "MarginV", "Effect", "Text")
        var inEvents = false
        val out = ArrayList<Cue>()
        for (line in t.split('\n')) {
            val l = line.trim()
            if (l.startsWith("[")) { inEvents = l.equals("[Events]", true); continue }
            if (!inEvents) continue
            if (l.startsWith("Format:", true)) { fmt = l.substringAfter(':').split(',').map { it.trim() }; continue }
            if (!l.startsWith("Dialogue:", true)) continue
            val parts = l.substringAfter(':').split(',', limit = fmt.size)
            if (parts.size < fmt.size) continue
            val s = assTime(parts[fmt.indexOf("Start")]) ?: continue
            val e = assTime(parts[fmt.indexOf("End")]) ?: continue
            val txt = assText(parts[fmt.size - 1])
            if (txt.isNotBlank()) out += Cue(s, max(e, s + 1), txt)
        }
        out.sortBy { it.start }
        return out
    }

    private fun fmt(ms: Long): String {
        val v = max(0, ms)
        return "%02d:%02d:%02d,%03d".format(v / 3600000, v / 60000 % 60, v / 1000 % 60, v % 1000)
    }

    private val KEEP_TAGS = Regex("""</?(?:i|b|u|font)(?:\s[^>]*)?>""", RegexOption.IGNORE_CASE)
    private val ANY_TAG = Regex("""<[^>]+>""")
    fun cleanText(s: String): String = ANY_TAG.replace(s) { if (KEEP_TAGS.matches(it.value)) it.value else "" }

    fun toSrt(cues: List<Cue>): String {
        val sb = StringBuilder()
        var n = 1
        for (c in cues) {
            val txt = cleanText(c.text).trim()
            if (txt.isEmpty()) continue
            sb.append(n++).append('\n').append(fmt(c.start)).append(" --> ").append(fmt(c.end)).append('\n').append(txt).append("\n\n")
        }
        return sb.toString()
    }

    // AI translation addons mark unfinished files: "⏳ Μετάφραση AI: 78%", "[⏳ 78% · OFF/ON για ελληνικά]"
    private val PROGRESS = Regex("""⏳[^\d\n]{0,40}(\d{1,3})\s*%""")
    /** Percentage if this is an unfinished AI translation, else null. */
    fun translationProgress(cues: List<Cue>): Int? = cues.firstNotNullOfOrNull { c -> PROGRESS.find(c.text)?.groupValues?.get(1)?.toIntOrNull() }
    fun stripProgress(cues: List<Cue>): List<Cue> = cues.mapNotNull { c ->
        val lines = c.text.split('\n').filterNot { PROGRESS.containsMatchIn(it) || it.contains("OFF/ON") || it.contains("υπότιτλοι OFF") }
        if (lines.all { it.isBlank() }) null else c.copy(text = lines.joinToString("\n"))
    }

    /** t' = a·t + b ; cues pushed before 0 are dropped. */
    fun transform(cues: List<Cue>, a: Double, b: Long): List<Cue> = cues.mapNotNull {
        val s = (it.start * a).roundToLong() + b
        val e = (it.end * a).roundToLong() + b
        if (e <= 0) null else Cue(max(0, s), e, it.text)
    }
}

/* ------------------------------------------------------------------ OpenSubtitles hash */

object OsHash {
    /** OpenSubtitles "moviehash": size + 64-bit LE word sums of the first and last 64 KiB. */
    fun of(f: File): String {
        val size = f.length()
        val chunk = 65536L
        var h = size
        RandomAccessFile(f, "r").use { raf ->
            fun sum(pos: Long, len: Int) {
                if (len <= 0) return
                val b = ByteArray(len); raf.seek(pos); raf.readFully(b)
                val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
                repeat(len / 8) { h += bb.long }
            }
            val n = min(chunk, size).toInt()
            sum(0, n - n % 8)
            sum(max(0, size - chunk), n - n % 8)
        }
        return "%016x".format(h)
    }
}

/* ------------------------------------------------------------------ Matroska text tracks */

class MkvTextTrack(val number: Int, val codec: String, val lang: String, val name: String?, val forced: Boolean) {
    val cues = ArrayList<Cue>()
}
class MkvInfo(val durationMs: Long, val fps: Double?, val textTracks: List<MkvTextTrack>)

/** Random-access bytes: a local file, or a video on a web server read with range requests. */
internal interface Bytes : Closeable {
    val len: Long
    fun read(pos: Long, buf: ByteArray, off: Int, n: Int): Int
}

private class FileBytes(f: File) : Bytes {
    private val raf = RandomAccessFile(f, "r")
    override val len = raf.length()
    override fun read(pos: Long, buf: ByteArray, off: Int, n: Int): Int { raf.seek(pos); return raf.read(buf, off, n) }
    override fun close() = raf.close()
}

/**
 * A video on a web server, read forward through one open response: a short jump ahead is read through, anything else
 * opens a new range request. Used to read built-in subtitles while the video streams.
 */
internal class HttpBytes(private val url: String, private val headers: Map<String, String>,
                         private val userAgent: String = Core.client.ua) : Bytes {
    private class StatusException(val status: Int) : IOException("HTTP $status")
    private val client = PlayerHttp.client.newBuilder().readTimeout(30, java.util.concurrent.TimeUnit.SECONDS).build()
    private var body: okhttp3.ResponseBody? = null
    private var stream: java.io.InputStream? = null
    private var streamPos = 0L
    var sequentialOnly = false; private set
    override val len: Long = openRetrying(0).also { if (it <= 0) throw IOException("The server did not report the video size.") }
    var transferred = 0L; private set

    /** Opens a response at [pos]; returns the total size from Content-Range. */
    private fun open(pos: Long): Long {
        close()
        val request = okhttp3.Request.Builder().url(url).header("Range", "bytes=$pos-").header("User-Agent", userAgent)
        headers.forEach { (k, v) -> if (!k.equals("range", true)) request.header(k, v) }
        val response = client.newCall(request.build()).execute()
        if (response.code != 206 && response.code != 200) { response.close(); throw StatusException(response.code) }
        sequentialOnly = response.code == 200
        body = response.body; stream = response.body?.byteStream()
        streamPos = if (sequentialOnly) 0L else pos
        val range = response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
        return range ?: response.body?.contentLength()?.takeIf { it > 0 }?.plus(pos) ?: -1
    }

    private fun pause(attempt: Int) {
        val wait = minOf(250L shl (attempt - 1), 1_500L)
        try { Thread.sleep(wait) } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw java.io.InterruptedIOException("Video read cancelled.").also { it.initCause(e) }
        }
    }

    private fun transient(error: IOException): Boolean = when (error) {
        is StatusException -> error.status in setOf(408, 425, 429, 500, 502, 503, 504)
        else -> true
    }

    private fun openRetrying(pos: Long): Long {
        var attempt = 0
        while (true) {
            try { return open(pos) }
            catch (e: IOException) {
                close()
                if (Thread.currentThread().isInterrupted) throw e
                if (!transient(e) || ++attempt >= 4) throw e
                pause(attempt)
            }
        }
    }

    override fun read(pos: Long, buf: ByteArray, off: Int, n: Int): Int {
        if (pos >= len) return -1
        var attempt = 0
        while (true) {
            try {
                if (stream == null || pos < streamPos || (!sequentialOnly && pos - streamPos > 8L * 1024 * 1024)) openRetrying(pos)
                val input = stream!!
                while (streamPos < pos) {
                    val skipped = input.skip(pos - streamPos)
                    if (skipped <= 0) {
                        if (input.read() < 0) throw IOException("Video stream ended early")
                        streamPos++; transferred++
                    } else { streamPos += skipped; transferred += skipped }
                }
                val read = input.read(buf, off, n)
                if (read > 0) { streamPos += read; transferred += read; return read }
                if (read < 0) {
                    if (pos >= len) return -1
                    throw IOException("Video stream ended early")
                }
                throw IOException("Video stream returned no bytes")
            } catch (e: IOException) {
                close()
                if (Thread.currentThread().isInterrupted) throw e
                if (++attempt >= 4 || (e is StatusException && !transient(e))) throw e
                pause(attempt)
            }
        }
    }

    override fun close() { runCatching { body?.close() }; body = null; stream = null }
}

/** Adaptive buffered reader: big reads while streaming forward, small reads after a long jump. */
private class Src(private val raf: Bytes) : Closeable {
    constructor(f: File) : this(FileBytes(f))
    val len = raf.len
    private val buf = ByteArray(1 shl 16)
    private var bufPos = -1L
    private var bufLen = 0
    var pos = 0L
    var bytesRead = 0L

    private fun fill() {
        if (pos >= len) throw EOFException()
        val sequential = pos == bufPos + bufLen
        val want = if (sequential) buf.size else 4096
        val n = raf.read(pos, buf, 0, min(want.toLong(), len - pos).toInt())
        if (n <= 0) throw EOFException()
        bufPos = pos; bufLen = n; bytesRead += n
    }
    fun byte(): Int {
        if (pos < bufPos || pos >= bufPos + bufLen) fill()
        return buf[(pos++ - bufPos).toInt()].toInt() and 0xff
    }
    fun bytes(n: Int): ByteArray {
        val out = ByteArray(n); var i = 0
        while (i < n) {
            if (pos < bufPos || pos >= bufPos + bufLen) fill()
            val off = (pos - bufPos).toInt(); val c = min(n - i, bufLen - off)
            System.arraycopy(buf, off, out, i, c); i += c; pos += c
        }
        return out
    }
    fun id(): Long {
        val b0 = byte()
        val l = when { b0 and 0x80 != 0 -> 1; b0 and 0x40 != 0 -> 2; b0 and 0x20 != 0 -> 3; b0 and 0x10 != 0 -> 4; else -> throw IOException("bad EBML id") }
        var v = b0.toLong(); repeat(l - 1) { v = (v shl 8) or byte().toLong() }
        return v
    }
    /** EBML size; -1 = unknown size. */
    fun size(): Long {
        val b0 = byte()
        var mask = 0x80; var l = 1
        while (l <= 8 && b0 and mask == 0) { mask = mask shr 1; l++ }
        if (l > 8) throw IOException("bad EBML size")
        var v = (b0 and (mask - 1)).toLong()
        var ones = v == (mask - 1).toLong()
        repeat(l - 1) { val b = byte(); if (b != 0xff) ones = false; v = (v shl 8) or b.toLong() }
        return if (ones) -1 else v
    }
    fun uint(n: Long): Long { var v = 0L; repeat(n.toInt()) { v = (v shl 8) or byte().toLong() }; return v }
    fun float(n: Long): Double = when (n.toInt()) {
        4 -> java.lang.Float.intBitsToFloat(uint(4).toInt()).toDouble()
        8 -> java.lang.Double.longBitsToDouble(uint(8))
        else -> { pos += n; 0.0 }
    }
    fun str(n: Long) = String(bytes(n.toInt()), Charsets.UTF_8).trimEnd('\u0000')
    override fun close() = raf.close()
}

object Mkv {
    private const val EBML = 0x1A45DFA3L; private const val SEGMENT = 0x18538067L
    private const val INFO = 0x1549A966L; private const val TIMECODESCALE = 0x2AD7B1L; private const val DURATION = 0x4489L
    private const val TRACKS = 0x1654AE6BL; private const val TRACKENTRY = 0xAEL; private const val TRACKNUMBER = 0xD7L
    private const val TRACKTYPE = 0x83L; private const val CODECID = 0x86L; private const val LANGUAGE = 0x22B59CL
    private const val LANGUAGE_BCP47 = 0x22B59DL; private const val NAME = 0x536EL; private const val DEFAULTDURATION = 0x23E383L
    private const val FLAGFORCED = 0x55AAL
    private const val CLUSTER = 0x1F43B675L; private const val TIMECODE = 0xE7L; private const val SIMPLEBLOCK = 0xA3L
    private const val BLOCKGROUP = 0xA0L; private const val BLOCK = 0xA1L; private const val BLOCKDURATION = 0x9BL
    private val LEVEL1 = setOf(CLUSTER, 0x1C53BB6BL, 0x1254C367L, 0x1043A770L, 0x1941A469L, 0x114D9B74L, INFO, TRACKS)
    private val TEXT_CODECS = setOf("S_TEXT/UTF8", "S_TEXT/ASS", "S_TEXT/SSA", "S_ASS", "S_SSA", "S_TEXT/WEBVTT")

    fun isMkv(f: File): Boolean = runCatching { Src(f).use { it.id() == EBML } }.getOrDefault(false)

    /** Reads duration, video fps and (optionally) every cue of every text subtitle track. */
    fun read(f: File, withCues: Boolean = true): MkvInfo? = try {
        Src(f).use { s ->
            if (s.id() != EBML) return null
            val hs = s.size(); s.pos += hs
            while (s.pos < s.len) {
                val id = s.id(); val sz = s.size()
                if (id == SEGMENT) return segment(s, if (sz < 0) s.len else min(s.len, s.pos + sz), withCues)
                if (sz < 0) break
                s.pos += sz
            }
            null
        }
    } catch (e: IOException) { null }

    private fun segment(s: Src, end: Long, withCues: Boolean): MkvInfo {
        var scale = 1_000_000L; var dur = 0.0; var fps: Double? = null
        val tracks = LinkedHashMap<Int, MkvTextTrack>()
        var sawTracks = false
        try {
            while (s.pos < end) {
                val id = s.id(); val sz = s.size()
                val dEnd = if (sz < 0) end else s.pos + sz
                when (id) {
                    INFO -> while (s.pos < dEnd) {
                        val c = s.id(); val cs = s.size()
                        when (c) { TIMECODESCALE -> scale = s.uint(cs); DURATION -> dur = s.float(cs); else -> s.pos += cs }
                    }
                    TRACKS -> {
                        sawTracks = true
                        while (s.pos < dEnd) {
                            val c = s.id(); val cs = s.size()
                            if (c != TRACKENTRY) { s.pos += cs; continue }
                            val e = s.pos + cs
                            var num = 0; var type = 0; var codec = ""; var lang = "eng"; var bcp: String? = null
                            var name: String? = null; var defDur = 0L; var forced = false
                            while (s.pos < e) {
                                val t = s.id(); val ts = s.size()
                                when (t) {
                                    TRACKNUMBER -> num = s.uint(ts).toInt(); TRACKTYPE -> type = s.uint(ts).toInt()
                                    CODECID -> codec = s.str(ts); LANGUAGE -> lang = s.str(ts); LANGUAGE_BCP47 -> bcp = s.str(ts)
                                    NAME -> name = s.str(ts); DEFAULTDURATION -> defDur = s.uint(ts); FLAGFORCED -> forced = s.uint(ts) != 0L
                                    else -> s.pos += ts
                                }
                            }
                            s.pos = e
                            if (type == 0x11 && codec in TEXT_CODECS) tracks[num] = MkvTextTrack(num, codec, bcp ?: lang, name, forced)
                            if (type == 1 && defDur > 0 && fps == null) fps = 1e9 / defDur
                        }
                    }
                    CLUSTER -> {
                        if (!withCues || (sawTracks && tracks.isEmpty())) break
                        cluster(s, dEnd, scale, tracks)
                        continue
                    }
                    else -> if (sz < 0) break
                }
                s.pos = dEnd
            }
        } catch (_: EOFException) { }
        for (t in tracks.values) {
            t.cues.sortBy { it.start }
            // blocks without BlockDuration: end at next cue (max 5 s)
            for (i in t.cues.indices) {
                val c = t.cues[i]
                if (c.end <= c.start) {
                    val nx = t.cues.getOrNull(i + 1)?.start ?: (c.start + 3000)
                    t.cues[i] = c.copy(end = min(nx, c.start + 5000).coerceAtLeast(c.start + 500))
                }
            }
        }
        return MkvInfo((dur * scale / 1e6).roundToLong(), fps, tracks.values.toList())
    }

    /** Reads one cluster's text blocks into [tracks]; returns the cluster timecode (in timecode-scale units). */
    private fun cluster(s: Src, end: Long, scale: Long, tracks: Map<Int, MkvTextTrack>): Long {
        var ctc = 0L
        while (s.pos < end) {
            val elStart = s.pos
            val id = s.id(); val sz = s.size()
            if (id in LEVEL1) { s.pos = elStart; return ctc }
            if (sz < 0) throw IOException("unknown-size child")
            val dEnd = s.pos + sz
            when (id) {
                TIMECODE -> ctc = s.uint(sz)
                SIMPLEBLOCK -> block(s, dEnd, ctc, null, scale, tracks)
                BLOCKGROUP -> {
                    var bStart = -1L; var bEnd = 0L; var d: Long? = null
                    while (s.pos < dEnd) {
                        val c = s.id(); val cs = s.size()
                        when (c) { BLOCK -> { bStart = s.pos; bEnd = s.pos + cs; s.pos = bEnd }; BLOCKDURATION -> d = s.uint(cs); else -> s.pos += cs }
                    }
                    if (bStart >= 0) { s.pos = bStart; block(s, bEnd, ctc, d, scale, tracks) }
                }
            }
            s.pos = dEnd
        }
        return ctc
    }

    private fun block(s: Src, end: Long, ctc: Long, dur: Long?, scale: Long, tracks: Map<Int, MkvTextTrack>) {
        val tn = s.size().toInt()
        val t = tracks[tn] ?: return
        val rel = ((s.byte() shl 8) or s.byte()).toShort().toLong()
        s.byte() // flags (subtitles are never laced)
        val n = (end - s.pos).toInt()
        if (n <= 0 || n > 1 shl 20) return
        var txt = String(s.bytes(n), Charsets.UTF_8).trimEnd('\u0000')
        if (t.codec.contains("ASS") || t.codec.contains("SSA")) txt = SubText.assText(txt.split(',', limit = 9).last())
        if (txt.isBlank()) return
        val start = ((ctc + rel) * scale / 1_000_000.0).roundToLong()
        val e = if (dur != null) start + (dur * scale / 1_000_000.0).roundToLong() else start
        t.cues += Cue(start, e, txt.trim())
    }

    private const val SEEKHEAD = 0x114D9B74L; private const val SEEK = 0x4DBBL; private const val SEEKID = 0x53ABL
    private const val SEEKPOSITION = 0x53ACL; private const val CUES = 0x1C53BB6BL; private const val CUEPOINT = 0xBBL
    private const val CUETIME = 0xB3L; private const val CUETRACKPOSITIONS = 0xB7L; private const val CUECLUSTERPOSITION = 0xF1L

    /**
     * Reads one text track of a Matroska video cluster by cluster, from any point: the header and the keyframe index
     * (Cues) say where each part of the video starts, so reading can begin at the viewer's position. Used to translate
     * built-in subtitles of a streaming video, which are spread through the whole file between the video frames.
     */
    internal class Stream private constructor(private val s: Src, private val bytes: Bytes, val track: MkvTextTrack, private val scale: Long,
                                     private val firstCluster: Long, private val index: List<Pair<Long, Long>>) : Closeable {
        private var ended = false
        /** Downloaded so far, in bytes (web videos). */
        val transferred get() = (bytes as? HttpBytes)?.transferred ?: 0L

        /** Starts reading at the last part of the video that begins at or before [ms]. */
        fun seek(ms: Long) {
            s.pos = index.lastOrNull { it.first <= ms }?.second ?: firstCluster
            ended = false
        }

        /** The next cluster's cues and its start time in ms, or null at the end of the video. */
        fun next(): Pair<List<Cue>, Long>? {
            var failures = 0
            while (!ended && s.pos < s.len) {
                val elStart = s.pos
                try {
                    val id = s.id()
                    val sz = s.size()
                    if (id == CLUSTER) {
                        val end = if (sz < 0) s.len else min(s.len, s.pos + sz)
                        val collector = MkvTextTrack(track.number, track.codec, track.lang, track.name, track.forced)
                        var ctc = 0L
                        try { ctc = cluster(s, end, scale, mapOf(track.number to collector)) }
                        catch (_: EOFException) {
                            if (s.pos < end && s.pos < s.len) throw IOException("Video stream ended inside a cluster")
                            ended = true
                        }
                        if (sz >= 0) s.pos = end
                        else if (s.pos == elStart) { ended = true; return null }
                        return collector.cues.toList() to (ctc * scale / 1_000_000.0).roundToLong()
                    }
                    if (sz < 0) { ended = true; return null }
                    s.pos += sz
                } catch (e: EOFException) {
                    if (s.pos >= s.len || elStart >= s.len) { ended = true; return null }
                    s.pos = elStart
                    if (Thread.currentThread().isInterrupted || ++failures >= 6) throw e
                    pause(failures)
                } catch (e: IOException) {
                    s.pos = elStart
                    if (Thread.currentThread().isInterrupted || e is java.io.InterruptedIOException || ++failures >= 6) throw e
                    pause(failures)
                }
            }
            ended = true
            return null
        }

        private fun pause(attempt: Int) {
            val wait = minOf(150L shl (attempt - 1), 1_500L)
            try { Thread.sleep(wait) } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw java.io.InterruptedIOException("Video read cancelled.").also { it.initCause(e) }
            }
        }

        override fun close() = s.close()

        companion object {
            /** Opens [bytes] and picks the first full (not forced) text track in [language]; null when there is none. */
            fun open(bytes: Bytes, language: String): Stream? = open(bytes) { tracks ->
                tracks.firstOrNull {
                    !it.forced && AudioLanguages.code(it.lang) == language &&
                        !Regex("(?i)forced|signs|songs").containsMatchIn(it.name.orEmpty())
                }
            }

            /** The text subtitle tracks in the video's header (no cues read); empty when it isn't an MKV or has none. */
            fun textTracks(bytes: Bytes): List<MkvTextTrack> {
                var found: List<MkvTextTrack> = emptyList()
                open(bytes) { tracks -> found = tracks.toList(); null }
                return found
            }

            /** Opens [bytes] and reads the track [pick] chooses from the header's text tracks; null when it picks none. */
            fun open(bytes: Bytes, pick: (List<MkvTextTrack>) -> MkvTextTrack?): Stream? {
                val s = Src(bytes)
                try {
                    if (s.id() != EBML) return null.also { s.close() }
                    val header = s.size(); s.pos += header
                    var segStart = -1L; var segEnd = s.len
                    while (s.pos < s.len) {
                        val id = s.id(); val sz = s.size()
                        if (id == SEGMENT) { segStart = s.pos; if (sz >= 0) segEnd = min(s.len, s.pos + sz); break }
                        if (sz < 0) break
                        s.pos += sz
                    }
                    if (segStart < 0) return null.also { s.close() }
                    var scale = 1_000_000L; var cuesAt = -1L; var firstCluster = -1L
                    val tracks = ArrayList<MkvTextTrack>()
                    while (s.pos < segEnd && firstCluster < 0) {
                        val elStart = s.pos
                        val id = s.id(); val sz = s.size()
                        val end = if (sz < 0) segEnd else s.pos + sz
                        when (id) {
                            CLUSTER -> { firstCluster = elStart; break }
                            SEEKHEAD -> while (s.pos < end) {
                                val c = s.id(); val cs = s.size()
                                if (c != SEEK) { s.pos += cs; continue }
                                val e = s.pos + cs; var target = 0L; var at = -1L
                                while (s.pos < e) {
                                    val t = s.id(); val ts = s.size()
                                    when (t) { SEEKID -> target = s.uint(ts); SEEKPOSITION -> at = s.uint(ts); else -> s.pos += ts }
                                }
                                if (target == CUES && at >= 0) cuesAt = segStart + at
                            }
                            INFO -> while (s.pos < end) {
                                val c = s.id(); val cs = s.size()
                                if (c == TIMECODESCALE) scale = s.uint(cs) else s.pos += cs
                            }
                            TRACKS -> while (s.pos < end) {
                                val c = s.id(); val cs = s.size()
                                if (c != TRACKENTRY) { s.pos += cs; continue }
                                val e = s.pos + cs
                                var num = 0; var type = 0; var codec = ""; var lang = "eng"; var bcp: String? = null
                                var name: String? = null; var forced = false
                                while (s.pos < e) {
                                    val t = s.id(); val ts = s.size()
                                    when (t) {
                                        TRACKNUMBER -> num = s.uint(ts).toInt(); TRACKTYPE -> type = s.uint(ts).toInt()
                                        CODECID -> codec = s.str(ts); LANGUAGE -> lang = s.str(ts); LANGUAGE_BCP47 -> bcp = s.str(ts)
                                        NAME -> name = s.str(ts); FLAGFORCED -> forced = s.uint(ts) != 0L
                                        else -> s.pos += ts
                                    }
                                }
                                s.pos = e
                                if (type == 0x11 && codec in TEXT_CODECS) tracks += MkvTextTrack(num, codec, bcp ?: lang, name, forced)
                            }
                        }
                        if (sz < 0) break
                        s.pos = end
                    }
                    val track = pick(tracks) ?: return null.also { s.close() }
                    if (firstCluster < 0) return null.also { s.close() }
                    val index = ArrayList<Pair<Long, Long>>()
                    // Do not consume a sequential response looking for the seek table at EOF.
                    if (cuesAt in 0 until s.len && (bytes as? HttpBytes)?.sequentialOnly != true) runCatching {
                        s.pos = cuesAt
                        if (s.id() == CUES) {
                            val cs = s.size(); val end = if (cs < 0) s.len else min(s.len, s.pos + cs)
                            while (s.pos < end) {
                                val c = s.id(); val ps = s.size()
                                if (c != CUEPOINT) { s.pos += ps; continue }
                                val e = s.pos + ps; var time = -1L; var cluster = -1L
                                while (s.pos < e) {
                                    val t = s.id(); val ts = s.size()
                                    when (t) {
                                        CUETIME -> time = s.uint(ts)
                                        CUETRACKPOSITIONS -> {
                                            val pe = s.pos + ts
                                            while (s.pos < pe) {
                                                val q = s.id(); val qs = s.size()
                                                if (q == CUECLUSTERPOSITION && cluster < 0) cluster = s.uint(qs) else s.pos += qs
                                            }
                                        }
                                        else -> s.pos += ts
                                    }
                                }
                                if (time >= 0 && cluster >= 0) index += (time * scale / 1_000_000.0).roundToLong() to segStart + cluster
                            }
                        }
                    }
                    index.sortBy { it.first }
                    s.pos = firstCluster
                    return Stream(s, bytes, track, scale, firstCluster, index.distinctBy { it.second })
                } catch (e: IOException) {
                    s.close(); return null
                }
            }
        }
    }

    /** Best reference track: longest non-forced text track, English first, never the wanted language. */
    fun referenceTrack(info: MkvInfo, avoidLang: Set<String> = setOf("gre", "ell", "el")): MkvTextTrack? =
        info.textTracks.filter { !it.forced && it.cues.size >= 20 && it.lang.lowercase().substringBefore('-') !in avoidLang }
            .maxWithOrNull(compareBy<MkvTextTrack> { if (it.lang.lowercase().startsWith("en")) 1 else 0 }.thenBy { it.cues.size })
}

/* ------------------------------------------------------------------ alignment */

object Aligner {
    val FPS = doubleArrayOf(23.976, 24.0, 25.0, 29.97, 30.0)
    /** 1.0 plus every ratio between common frame rates (both directions). */
    val SCALES: List<Double> = (listOf(1.0) + FPS.flatMap { a -> FPS.map { b -> a / b } })
        .filter { it in 0.79..1.26 }.distinctBy { (it * 2000).roundToLong() }

    data class Fit(val a: Double, val b: Long, val score: Double, val conf: Double, val baseScore: Double, val baseConf: Double)

    private class Spans(val s: LongArray, val e: LongArray) { val total = s.indices.sumOf { e[it] - s[it] } }

    private fun union(cues: List<Cue>, a: Double = 1.0, b: Long = 0): Spans {
        val iv = cues.map { Pair((it.start * a).roundToLong() + b, (it.end * a).roundToLong() + b) }.sortedBy { it.first }
        val s = ArrayList<Long>(); val e = ArrayList<Long>()
        for ((x, y) in iv) {
            if (s.isNotEmpty() && x <= e.last()) { if (y > e.last()) e[e.size - 1] = y }
            else { s += x; e += y }
        }
        return Spans(s.toLongArray(), e.toLongArray())
    }

    private fun intersect(p: Spans, q: Spans): Long {
        var i = 0; var j = 0; var tot = 0L
        while (i < p.s.size && j < q.s.size) {
            val lo = max(p.s[i], q.s[j]); val hi = min(p.e[i], q.e[j])
            if (hi > lo) tot += hi - lo
            if (p.e[i] < q.e[j]) i++ else j++
        }
        return tot
    }

    private fun score(ref: Spans, tgt: List<Cue>, a: Double, b: Long): Double {
        val t = union(tgt, a, b)
        val d = min(ref.total, t.total)
        return if (d <= 0) 0.0 else intersect(ref, t).toDouble() / d
    }

    private val NOISE_OFFSETS = longArrayOf(23_000, -41_000, 67_000, -97_000, 131_000, -173_000)
    /** Normalised confidence: how far above the random-offset overlap the score sits (0…1). */
    private fun conf(ref: Spans, tgt: List<Cue>, a: Double, b: Long, s: Double): Double {
        val noise = NOISE_OFFSETS.map { score(ref, tgt, a, b + it) }.average()
        return if (noise >= 0.999) 0.0 else ((s - noise) / (1 - noise)).coerceIn(0.0, 1.0)
    }

    private fun lowerBound(a: LongArray, x: Double): Int { var lo = 0; var hi = a.size; while (lo < hi) { val m = (lo + hi) ushr 1; if (a[m] < x) lo = m + 1 else hi = m }; return lo }

    /** Offset histogram (100 ms bins, ±300 s): returns the best few bin centres. */
    private fun vote(refStarts: LongArray, tgt: List<Cue>, a: Double): List<Long> {
        val w = 300_000L; val bin = 100L; val n = (2 * w / bin + 1).toInt()
        val cnt = IntArray(n)
        for (c in tgt) {
            val x = c.start * a
            var j = lowerBound(refStarts, x - w)
            while (j < refStarts.size && refStarts[j] <= x + w) {
                val k = ((refStarts[j] - x + w) / bin).toInt()
                if (k in 0 until n) cnt[k]++
                j++
            }
        }
        val sm = IntArray(n) { i -> cnt[i] + (if (i > 0) cnt[i - 1] else 0) + (if (i < n - 1) cnt[i + 1] else 0) }
        val order = sm.indices.sortedByDescending { sm[it] }
        val picks = ArrayList<Int>()
        for (i in order) { if (picks.size >= 3) break; if (picks.all { abs(it - i) > 10 }) picks += i }
        return picks.map { it * bin - w + bin / 2 }
    }

    private fun refine(ref: Spans, tgt: List<Cue>, a: Double, b0: Long, span: Long, step: Long): Pair<Long, Double> {
        var best = b0; var bs = score(ref, tgt, a, b0)
        var b = b0 - span
        while (b <= b0 + span) { val sc = score(ref, tgt, a, b); if (sc > bs) { bs = sc; best = b }; b += step }
        return best to bs
    }

    /** Finds t' = a·t + b mapping [tgt] onto [ref]. */
    fun align(ref: List<Cue>, tgt: List<Cue>): Fit {
        val r = union(ref)
        val refStarts = ref.map { it.start }.sorted().toLongArray()
        val baseScore = score(r, tgt, 1.0, 0)
        val baseConf = conf(r, tgt, 1.0, 0, baseScore)
        var bestA = 1.0; var bestB = 0L; var bestS = baseScore
        fun tryScale(a: Double) {
            for (b0 in vote(refStarts, tgt, a)) {
                val (b1, _) = refine(r, tgt, a, b0, 300, 50)
                val (b2, s2) = refine(r, tgt, a, b1, 50, 10)
                if (s2 > bestS + 1e-9) { bestS = s2; bestA = a; bestB = b2 }
            }
        }
        for (a in SCALES) tryScale(a)
        // fine drift search around the winner (non-standard conversions) – only if clearly better
        val (ca, cb, cs) = Triple(bestA, bestB, bestS)
        for (k in -6..6) if (k != 0) tryScale(ca * (1 + k * 0.0005))
        if (bestS < cs + 0.01) { bestA = ca; bestB = cb; bestS = cs }
        val c = conf(r, tgt, bestA, bestB, bestS)
        return Fit(bestA, bestB, bestS, c, baseScore, baseConf)
    }
}

/* ------------------------------------------------------------------ verdict */

data class SyncVerdict(
    /** ok | synced | fps | split | lengthok | unverified | rejected */
    val status: String,
    val a: Double = 1.0, val b: Long = 0, val conf: Double = 0.0,
    val reference: String? = null, val note: String = "",
    /** split: (original start time of the part's first line, delay in ms), in time order */
    val segments: List<Pair<Long, Long>>? = null,
) {
    val changes get() = status == "synced" || status == "fps" || status == "split"
    fun apply(cues: List<Cue>): List<Cue> {
        if (!changes) return cues
        val segs = segments
        if (segs.isNullOrEmpty()) return SubText.transform(cues, a, b)
        return cues.mapNotNull { c ->
            var d = segs[0].second
            for ((at, delay) in segs) { if (c.start >= at - 1) d = delay else break }
            val s = (c.start * a).roundToLong() + d; val e = (c.end * a).roundToLong() + d
            if (e <= 0) null else Cue(max(0, s), e, c.text)
        }.sortedBy { it.start }
    }
}

object SyncEngine {
    const val MIN_CONF = 0.30

    /** a = source fps / video fps, e.g. 25/23.976 → "25→23.976". */
    fun fpsLabel(a: Double): String? {
        var best: Pair<Double, Double>? = null; var err = 0.002
        for (x in Aligner.FPS) for (y in Aligner.FPS) if (x != y && abs(x / y - a) < err) { err = abs(x / y - a); best = x to y }
        return best?.let { "${fmtFps(it.first)}→${fmtFps(it.second)} fps" }
    }
    private fun fmtFps(f: Double) = if (f % 1.0 == 0.0) f.toInt().toString() else f.toString()

    /** Compare a subtitle against a trusted reference (embedded or file-hash-matched track). */
    fun withReference(tgt: List<Cue>, ref: List<Cue>, refName: String, durationMs: Long = 0): SyncVerdict {
        if (tgt.size < 5) return SyncVerdict("rejected", note = "Almost empty subtitle")
        val f = Aligner.align(ref, tgt)
        val identity = abs(f.a - 1) < 1e-4 && abs(f.b) < 150
        if (f.conf < MIN_CONF) {
            // can't place it on the reference at all: wrong film / different cut — or a reference that doesn't fit
            return if (f.baseConf >= MIN_CONF) SyncVerdict("ok", conf = f.baseConf, reference = refName)
            else durationOnly(tgt, durationMs).copy(reference = refName, note = "Didn't match $refName; " + durationOnly(tgt, durationMs).note)
        }
        if (identity || f.conf - f.baseConf < 0.10) return SyncVerdict("ok", conf = max(f.baseConf, f.conf), reference = refName, note = "Matches $refName")
        val fps = abs(f.a - 1) > 0.001
        val note = if (fps) "Frame rate fixed ${fpsLabel(f.a) ?: "×%.4f".format(f.a)}" + (if (abs(f.b) >= 150) ", shifted " + "%+.1f s".format(f.b / 1000.0).replace("-", "−") else "")
                   else "Shifted " + "%+.1f s".format(f.b / 1000.0).replace("-", "−")
        return SyncVerdict(if (fps) "fps" else "synced", f.a, f.b, f.conf, refName, note)
    }

    /** No reference: length sanity check against the video, fixing an obvious 25↔23.976-style stretch. */
    fun durationOnly(tgt: List<Cue>, durationMs: Long): SyncVerdict {
        if (tgt.size < 5) return SyncVerdict("rejected", note = "Almost empty subtitle")
        if (durationMs <= 0) return SyncVerdict("unverified", note = "Video length unknown")
        val last = tgt.maxOf { it.end }
        val slack = durationMs * 1.01 + 3000
        if (last <= slack) {
            return if (last < durationMs * 0.6) SyncVerdict("rejected", note = "Covers only ${100 * last / durationMs}% of the video (part of a split subtitle or another cut)")
            else SyncVerdict("lengthok", note = "Length fits the video")
        }
        val s = Aligner.SCALES.filter { it < 1.0 && it >= 0.95 }.sortedDescending()
            .firstOrNull { last * it <= slack && last * it >= durationMs * 0.6 }
        return if (s != null) SyncVerdict("fps", s, 0, 0.5, null, "Frame rate fixed ${fpsLabel(s) ?: "×%.4f".format(s)} (ran past the end of the video)")
        else SyncVerdict("rejected", note = "Runs ${(last - durationMs) / 1000}s past the end of the video (other cut)")
    }
}
