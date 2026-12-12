package gr.fletouris.nemesis.core

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * Stremio-style watched bit-field: `{anchorVideoId}:{anchorLength}:{base64(zlib(bytes))}`, bits LSB-first,
 * indexed over the series' ordered video list. Ids look like `tt123:season:episode`; the anchor id itself
 * may contain colons, so the field is parsed from the right.
 */
object WatchedField {
    data class Ep(val season: Int, val episode: Int)

    /** Parses `...:season:episode` from the right; null when the id has no numeric tail. */
    fun parseEpisode(id: String): Ep? {
        val p = id.split(':')
        if (p.size < 3) return null
        return Ep(p[p.size - 2].toIntOrNull() ?: return null, p.last().toIntOrNull() ?: return null)
    }

    /** Orders ids by (season, episode), season 0 specials first. Ids without a tail keep input order, last. */
    fun order(ids: Collection<String>): List<String> =
        ids.withIndex().sortedWith(compareBy({ parseEpisode(it.value)?.season ?: Int.MAX_VALUE },
            { parseEpisode(it.value)?.episode ?: Int.MAX_VALUE }, { it.index })).map { it.value }

    fun encode(watched: Set<String>, videoIds: List<String>): String? {
        val last = videoIds.indexOfLast { it in watched }
        if (last < 0) return null
        val length = last + 1
        val bytes = ByteArray((length + 7) / 8)
        for (i in 0 until length) if (videoIds[i] in watched) bytes[i / 8] = (bytes[i / 8].toInt() or (1 shl (i % 8))).toByte()
        val d = Deflater(); d.setInput(bytes); d.finish()
        val out = ByteArrayOutputStream(); val tmp = ByteArray(1024)
        while (!d.finished()) out.write(tmp, 0, d.deflate(tmp))
        d.end()
        return "${videoIds[last]}:$length:${Base64.getEncoder().encodeToString(out.toByteArray())}"
    }

    fun decode(field: String, videoIds: List<String>): Set<String> {
        val parts = field.split(':')
        if (parts.size < 3) return emptySet()
        val length = parts[parts.size - 2].toIntOrNull() ?: return emptySet()
        val anchor = parts.subList(0, parts.size - 2).joinToString(":")
        val bytes = inflate(parts.last()) ?: return emptySet()
        var idx = videoIds.indexOf(anchor)
        if (idx < 0) {
            // Realign by (season, episode) when the anchor id changed or the list was reordered.
            val want = parseEpisode(anchor) ?: return emptySet()
            idx = videoIds.indexOfFirst { parseEpisode(it) == want }
            if (idx < 0) return emptySet()
        }
        val offset = length - idx - 1
        fun bit(i: Int) = i >= 0 && i / 8 < bytes.size && ((bytes[i / 8].toInt() shr (i % 8)) and 1) != 0
        return videoIds.indices.filter { bit(it + offset) }.map { videoIds[it] }.toSet()
    }

    private fun inflate(b64: String): ByteArray? = runCatching {
        val inf = Inflater(); inf.setInput(Base64.getDecoder().decode(b64))
        val out = ByteArrayOutputStream(); val tmp = ByteArray(1024)
        while (!inf.finished()) {
            val n = inf.inflate(tmp)
            if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
            out.write(tmp, 0, n)
        }
        inf.end(); out.toByteArray()
    }.getOrNull()
}
