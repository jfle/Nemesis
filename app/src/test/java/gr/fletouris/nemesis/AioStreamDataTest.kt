package gr.fletouris.nemesis

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AioStreamDataTest {
    private fun stream(data: String) = JSONObject("""{"name":"[RD] AIOStreams 1080p","url":"https://x/y","streamData":$data}""")

    @Test fun readsParsedFileAndCachedFlag() {
        val d = AioStreamData.of(stream("""{"type":"debrid","service":{"id":"realdebrid","cached":false},"size":2147483648,
            "filename":"Movie.2026.TS.x264-GRP.mkv","parsedFile":{"quality":"TS","resolution":"1080p","encode":"HEVC",
            "visualTags":["3D","DV"],"audioTags":[],"languages":["English"],"releaseGroup":"GRP"}}"""))!!
        assertFalse(d.skip)
        assertEquals(false, d.cached)
        assertEquals("cam", d.source)
        assertTrue("3d" in d.tokens && "dv" in d.tokens && "hevc" in d.tokens)
        assertEquals("1080p", d.resolution)
        assertEquals("grp", d.group)
        assertEquals(2147483648L, d.size)
    }

    @Test fun statisticsAndErrorsAreSkipped() {
        assertTrue(AioStreamData.of(stream("""{"type":"statistic"}"""))!!.skip)
        assertTrue(AioStreamData.of(stream("""{"type":"error"}"""))!!.skip)
        assertNull(AioStreamData.of(JSONObject("""{"url":"https://x"}""")))
    }

    @Test fun exclusionsAreEnforcedOnAioFacts() {
        val d = AioStreamData.of(stream("""{"type":"debrid","service":{"cached":true},"parsedFile":{"quality":"CAM","visualTags":[],"audioTags":[],"languages":[]}}"""))!!
        val rel = Release.parse("AIOStreams 1080p").copy(source = d.source)
        val f = StreamRules.Facts("AIOStreams 1080p", null, d.tokens, "1080p", null, rel, emptyList(), d.cached!!, true)
        assertEquals("cinema recording (CAM/TS)", StreamRules().excludedBy(f))
        val r3d = StreamRules.Facts("AIOStreams 1080p", null, setOf("3d"), "1080p", null, Release.parse("x"), emptyList(), true, true)
        assertEquals("3D", StreamRules().excludedBy(r3d))
        assertNull(StreamRules().limitedBy(f, listOf("eng")))
    }
}
