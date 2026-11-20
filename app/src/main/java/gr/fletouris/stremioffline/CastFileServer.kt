package gr.fletouris.stremioffline

import fi.iki.elonen.NanoHTTPD
import java.io.File
import java.io.FileInputStream
import java.security.SecureRandom

/** A short-lived LAN endpoint for a single selected video and caption, with no app API routes. */
internal class CastFileServer(host: String, private val video: File?, private val mime: String,
                              private val captions: ByteArray?) : NanoHTTPD(host, 0) {
    private val token = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    private val expiresAt = System.nanoTime() + 8 * 60 * 60 * 1_000_000_000L
    private val hostName = host
    val videoUrl: String get() = "http://$hostName:$listeningPort/$token/video"
    val subtitleUrl: String get() = "http://$hostName:$listeningPort/$token/subtitles.vtt"

    override fun serve(session: IHTTPSession): Response {
        val isVideo = session.uri == "/$token/video" && video != null
        val isSubtitle = session.uri == "/$token/subtitles.vtt" && captions != null
        if ((!isVideo && !isSubtitle) || System.nanoTime() >= expiresAt) return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "")
        if (session.method == Method.OPTIONS) return cors(newFixedLengthResponse(Response.Status.NO_CONTENT, "text/plain", ""))
        if (session.method != Method.GET && session.method != Method.HEAD) return cors(newFixedLengthResponse(Response.Status.METHOD_NOT_ALLOWED, "text/plain", ""))
        return cors(if (isSubtitle) {
            val data = requireNotNull(captions)
            newFixedLengthResponse(Response.Status.OK, "text/vtt; charset=utf-8", data.inputStream(), data.size.toLong())
        } else {
            val file = requireNotNull(video)
            if (!file.isFile || file.length() == 0L) newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "")
            else runCatching { media(file, session.headers["range"]) }
                .getOrElse { newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "") }
        })
    }

    private fun media(file: File, range: String?): Response {
        val size = file.length()
        var start = 0L
        var end = size - 1
        if (range != null) {
            val values = Regex("""^bytes=(\d*)-(\d*)$""").matchEntire(range)
            if (values == null || values.groupValues.drop(1).all { it.isEmpty() }) return invalidRange(size)
            val (first, last) = values.destructured
            if (first.isEmpty()) {
                val suffix = last.toLongOrNull()?.takeIf { it > 0 } ?: return invalidRange(size)
                start = (size - suffix).coerceAtLeast(0)
            } else {
                start = first.toLongOrNull() ?: return invalidRange(size)
                if (last.isNotEmpty()) end = minOf(end, last.toLongOrNull() ?: return invalidRange(size))
            }
            if (start > end) return invalidRange(size)
        }
        val input = FileInputStream(file)
        try {
            input.channel.position(start)
            val status = if (range == null) Response.Status.OK else Response.Status.PARTIAL_CONTENT
            return newFixedLengthResponse(status, mime, input, end - start + 1).apply {
                addHeader("Accept-Ranges", "bytes")
                if (range != null) addHeader("Content-Range", "bytes $start-$end/$size")
            }
        } catch (error: Exception) {
            input.close()
            throw error
        }
    }

    private fun invalidRange(size: Long): Response =
        newFixedLengthResponse(Response.Status.RANGE_NOT_SATISFIABLE, "text/plain", "").apply {
            addHeader("Content-Range", "bytes */$size")
        }

    private fun cors(response: Response): Response = response.apply {
        addHeader("Access-Control-Allow-Origin", "*")
        addHeader("Access-Control-Allow-Methods", "GET, HEAD, OPTIONS")
        addHeader("Access-Control-Allow-Headers", "Range, Content-Type, Accept-Encoding")
        addHeader("Access-Control-Expose-Headers", "Accept-Ranges, Content-Length, Content-Range")
        addHeader("Access-Control-Allow-Private-Network", "true")
        addHeader("Cache-Control", "no-store")
    }
}
