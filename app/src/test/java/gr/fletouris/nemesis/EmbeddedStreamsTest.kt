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

    @Test fun exportsImportOnlyUserSuppliedManifestUrls() {
        val export = JSONObject("""
            {
              "config": {
                "services": [
                  {"id": "torbox", "enabled": true, "credentials": {"apiKey": "fixture-torbox"}},
                  {"id": "realdebrid", "enabled": false, "credentials": {"apiKey": "fixture-disabled"}}
                ],
                "presets": [
                  {"type": "torrentio", "enabled": true, "options": {"services": ["torbox", "realdebrid"]}},
                  {"type": "torbox", "enabled": true, "options": {}},
                  {"type": "torbox", "enabled": true, "options": {"url":"https://unexpected.example"}},
                  {"type": "custom", "enabled": true, "options": {"manifestUrl": "addon://stream.example/profile"}},
                  {"type": "custom", "enabled": true, "options": {"resources":["subtitles"],"manifestUrl":"https://subs.example"}},
                  {"type": "custom", "enabled": false, "options": {"manifestUrl": "https://disabled.example"}},
                  {"type": "custom", "enabled": true, "options": {"manifestUrl": "https://stream.example/profile"}}
                ],
                "addons": [
                  {"enabled": true,"resources":["stream"],"manifestUrl":"https://provider.example/manifest.json"},
                  {"enabled": true,"serviceWrapped":true,"manifestUrl":"https://wrapped.example/manifest.json"}
                ]
              }
            }
        """.trimIndent())
        val result = EmbeddedStreams.fromExport(export)
        assertEquals(
            listOf(
                "https://provider.example/manifest.json",
                "https://stream.example/profile/manifest.json"
            ),
            result.providers
        )
        // Credential presets are never turned into third-party links.
        assertEquals(4, result.skipped)
        assertTrue(result.providers.none { "fixture-torbox" in it })
    }
}
