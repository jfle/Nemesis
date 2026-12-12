package gr.fletouris.nemesis

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EmbeddedStreamsTest {
    @Test fun legacyServerLinksAndWrapperManifestsAreExcluded() {
        assertNull(EmbeddedStreams.manifestUrl("https://192-168-1-2.local-ip.sh/config/manifest.json"))
        assertNull(EmbeddedStreams.manifestUrl("addon://example.nabu.casa/api/addons/aio/config/manifest.json"))
        // Self-hosted providers on any port are fine.
        assertEquals("http://192.168.1.2:8444/manifest.json", EmbeddedStreams.manifestUrl("http://192.168.1.2:8444/"))
        assertEquals("https://provider.example/abc/manifest.json", EmbeddedStreams.manifestUrl("addon://provider.example/abc/manifest.json"))
        // Stream aggregators such as AIOStreams are regular stream add-ons.
        assertFalse(EmbeddedStreams.isWrapper(JSONObject().put("id", "org.aiostreams").put("name", "AIOStreams")))
        assertTrue(EmbeddedStreams.isWrapper(JSONObject().put("name", "AIOMetadata (Greek setup)")))
        assertFalse(EmbeddedStreams.isWrapper(JSONObject().put("name", "Direct provider")))
    }
}
