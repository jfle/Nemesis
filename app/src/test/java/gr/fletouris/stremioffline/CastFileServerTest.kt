package gr.fletouris.stremioffline

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class CastFileServerTest {
    @Test fun servesOnlySelectedFilesAndSupportsRanges() {
        val fixture = File.createTempFile("cast-video", ".mp4")
        fixture.writeText("0123456789")
        val captions = "WEBVTT\n\n00:00:00.000 --> 00:00:02.000\nExample\n"
        val server = CastFileServer("127.0.0.1", fixture, "video/mp4", captions.toByteArray())
        server.start(3_000, true)
        try {
            fun connection(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 3_000
                readTimeout = 3_000
            }

            val range = connection(server.videoUrl)
            range.setRequestProperty("Range", "bytes=3-5")
            assertEquals(206, range.responseCode)
            assertEquals("bytes 3-5/10", range.getHeaderField("Content-Range"))
            assertEquals("345", range.inputStream.bufferedReader().use { it.readText() })
            range.disconnect()

            val suffix = connection(server.videoUrl)
            suffix.setRequestProperty("Range", "bytes=-2")
            assertEquals(206, suffix.responseCode)
            assertEquals("89", suffix.inputStream.bufferedReader().use { it.readText() })
            suffix.disconnect()

            val text = connection(server.subtitleUrl)
            assertEquals("*", text.getHeaderField("Access-Control-Allow-Origin"))
            assertEquals(captions, text.inputStream.bufferedReader().use { it.readText() })
            text.disconnect()

            val unknown = connection("http://127.0.0.1:${server.listeningPort}/missing/video")
            assertEquals(404, unknown.responseCode)
            unknown.disconnect()
            val library = connection("http://127.0.0.1:${server.listeningPort}/api/library")
            assertEquals(404, library.responseCode)
            library.disconnect()
        } finally {
            server.stop()
            fixture.delete()
        }
    }
}
