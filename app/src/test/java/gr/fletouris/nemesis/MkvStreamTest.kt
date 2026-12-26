package gr.fletouris.nemesis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect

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

    @Test fun resumeWithoutSeekIndexDoesNotReadTheFirstClusterForever() {
        val data = sample.readBytes()
        // Replace SeekHead with another four-byte element; leave all clusters intact.
        val at = data.indices.first { i -> data[i] == 0x11.toByte() && data[i+1] == 0x4d.toByte() &&
            data[i+2] == 0x9b.toByte() && data[i+3] == 0x74.toByte() }
        data[at+3] = 0x75
        val now = 100_000L
        Mkv.Stream.open(MemoryBytes(data), "eng")!!.use { reader ->
            val lines = mutableListOf<Cue>()
            runBlocking { withTimeout(3_000) { reader.embeddedBatches(now).collect { lines += it } } }
            assertTrue(lines.any { it.start >= now })
            assertEquals(Mkv.read(sample)!!.textTracks.first { it.lang.startsWith("en") }.cues.map { it.text },
                lines.sortedBy { it.start }.map { it.text })
        }
    }

    @Test fun secondBatchIsNotHeldUntilNinetySecondsOfDialogue() {
        val pending = listOf(Cue(25_000, 28_000, "Next"), Cue(46_000, 50_000, "Again"))
        assertTrue(batchReady(pending, published = true, scanned = 47_000, now = 22_000))
        assertTrue(batchReady(pending.take(1), published = true, scanned = 47_000, now = 22_000))
    }

    @Test fun wholeTrackIsReadEvenWithPlaybackPausedAndTranslationBusy() = runBlocking {
        val expected = Mkv.read(sample)!!.textTracks.first { it.lang.startsWith("en") }.cues
        val beyondLookahead = CompletableDeferred<Unit>()
        val actual = mutableListOf<Cue>()
        Mkv.Stream.open(MemoryBytes(sample.readBytes()), "eng")!!.use { reader ->
            reader.embeddedBatches(0L) { if (it > 160_000) beyondLookahead.complete(Unit) }.collect { batch ->
                if (actual.isEmpty()) {
                    assertTrue("reader blocked by first translation", withTimeoutOrNull(2000) { beyondLookahead.await() } != null)
                }
                actual += batch
            }
        }
        assertEquals(expected.map { it.text }, actual.map { it.text })
    }

    @Test fun sequentialHttpStreamDoesNotNeedByteRangeSupport() = runBlocking {
        val data = sample.readBytes()
        val requests = java.util.concurrent.atomic.AtomicInteger()
        val server = java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1"))
        val serving = launch(Dispatchers.IO) {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (_: java.net.SocketException) { break }
                socket.use {
                    requests.incrementAndGet()
                    val request = it.getInputStream().bufferedReader()
                    while (!request.readLine().isNullOrEmpty()) Unit
                    it.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Length: ${data.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(data)
                    }
                }
            }
        }
        try {
            val bytes = HttpBytes("http://127.0.0.1:${server.localPort}/video", emptyMap(), "test")
            val actual = mutableListOf<Cue>()
            Mkv.Stream.open(bytes, "eng")!!.use { reader ->
                reader.embeddedBatches(80_000).collect { actual += it }
            }
            val expected = Mkv.read(sample)!!.textTracks.first { it.lang.startsWith("en") }.cues
            assertEquals(expected.map { it.text }, actual.sortedBy { it.start }.map { it.text })
            assertEquals(1, requests.get())
        } finally { server.close(); serving.join() }
    }

    @Test fun indexedResumeDeliversCurrentDialogueThenBackfillsWithoutDuplicates() = runBlocking {
        val expected = Mkv.read(sample)!!.textTracks.first { it.lang.startsWith("en") }.cues
        val actual = mutableListOf<Cue>()
        Mkv.Stream.open(MemoryBytes(sample.readBytes()), "eng")!!.use { reader ->
            reader.embeddedBatches(90_000).collect { batch ->
                if (actual.isEmpty()) assertTrue(batch.first().start >= 80_000)
                actual += batch
            }
        }
        assertEquals(40, actual.size)
        assertEquals(expected, SubText.parse(SubText.toSrt(actual.sortedBy { it.start })))
    }

    @Test fun picksTheTrackByLanguage() {
        val stream = Mkv.Stream.open(MemoryBytes(sample.readBytes()), "ell")!!
        stream.seek(0)
        assertTrue(generateSequence { stream.next() }.flatMap { it.first }.first().text.startsWith("Ελληνική"))
        assertNull(Mkv.Stream.open(MemoryBytes(sample.readBytes()), "fra"))
    }
}
