package gr.fletouris.nemesis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MkvStreamTest {
    private class MemoryBytes(private val data: ByteArray) : Bytes {
        override val len = data.size.toLong()
        override fun read(pos: Long, buf: ByteArray, off: Int, n: Int): Int {
            if (pos >= len) return -1
            val count = minOf(n.toLong(), len - pos).toInt()
            System.arraycopy(data, pos.toInt(), buf, off, count)
            return count
        }
        override fun close() {}
    }

    private class FlakyBytes(private val data: ByteArray) : Bytes {
        var failEvery = 0
        private var calls = 0
        override val len = data.size.toLong()
        override fun read(pos: Long, buf: ByteArray, off: Int, n: Int): Int {
            if (failEvery > 0 && ++calls % failEvery == 0) throw java.io.IOException("connection dropped")
            if (pos >= len) return -1
            val count = minOf(n.toLong(), len - pos).toInt()
            System.arraycopy(data, pos.toInt(), buf, off, count)
            return count
        }
        override fun close() {}
    }

    private val sample = File(javaClass.classLoader!!.getResource("sample.mkv").toURI())

    @Test fun readingSurvivesADroppedConnection() {
        val everything = Mkv.read(sample)!!.textTracks.first { it.lang.startsWith("en") }.cues
        val bytes = FlakyBytes(sample.readBytes())
        val stream = Mkv.Stream.open(bytes, "eng")!!
        bytes.failEvery = 17
        val read = mutableListOf<Cue>()
        while (true) {
            val (cues, _) = stream.next() ?: break
            read += cues
        }
        assertEquals(everything.map { it.text }, read.map { it.text })
        assertTrue(read.isNotEmpty())
    }

    @Test fun readsTheBuiltInTrackFromTheMiddleOfTheVideo() {
        val everything = Mkv.read(sample)!!.textTracks.first { it.lang.startsWith("en") }.cues
        val stream = Mkv.Stream.open(MemoryBytes(sample.readBytes()), "eng")!!
        stream.seek(60_000)
        val read = mutableListOf<Cue>()
        var startedAt = -1L
        while (true) {
            val (cues, at) = stream.next() ?: break
            if (startedAt < 0) startedAt = at
            read += cues
        }
        // Reading starts at the part of the video just before the viewer, found through the keyframe index.
        assertTrue("started at $startedAt", startedAt in 1..60_000)
        assertEquals(everything.filter { it.start >= startedAt }.map { it.text }, read.map { it.text })
    }

    @Test fun picksTheTrackByLanguage() {
        val stream = Mkv.Stream.open(MemoryBytes(sample.readBytes()), "ell")!!
        stream.seek(0)
        assertTrue(generateSequence { stream.next() }.flatMap { it.first }.first().text.startsWith("Ελληνική"))
        assertNull(Mkv.Stream.open(MemoryBytes(sample.readBytes()), "fra"))
    }
}
