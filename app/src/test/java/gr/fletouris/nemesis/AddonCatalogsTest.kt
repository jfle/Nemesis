package gr.fletouris.nemesis

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AddonCatalogsTest {
    private val manifest = JSONObject("""
        {
          "id": "org.example.catalogs", "name": "Example Catalogs",
          "resources": ["catalog"], "types": ["movie", "series"],
          "catalogs": [
            {"type": "movie", "id": "popular", "name": "Popular", "extra": [{"name": "genre", "options": ["Drama", "Comedy"]}, {"name": "skip"}]},
            {"type": "movie", "id": "by-genre", "name": "By genre", "extra": [{"name": "genre", "options": ["Action"], "isRequired": true}]},
            {"type": "movie", "id": "search", "name": "Search", "extra": [{"name": "search", "isRequired": true}]},
            {"type": "series", "id": "new", "name": "New series"},
            {"type": "anime", "id": "anime", "name": "Anime"}
          ]
        }
    """.trimIndent())

    @Test fun readsBrowsableCatalogsFromAStremioManifest() {
        val url = "https://catalogs.example/manifest.json"
        val movies = EmbeddedMetadata.addonCatalogs(url, manifest, "movie")
        assertEquals(listOf("Popular", "By genre"), movies.map { it.name })
        assertTrue(movies.all { it.addon == url && it.group == "addons" && it.id.startsWith("addon.") })
        assertEquals(listOf("Drama", "Comedy"), movies[0].genres)
        assertTrue(movies[0].pages)
        assertTrue(movies[1].required)
        assertEquals(listOf("Action"), movies[1].options)
        assertFalse(movies[1].pages)
        assertEquals("popular", movies[0].id.substringAfter('.').substringAfter('.'))
        assertEquals(listOf("New series"), EmbeddedMetadata.addonCatalogs(url, manifest, "series").map { it.name })
    }

    @Test fun wrappersAndUnreachableAddonsAddNoCatalogs() {
        assertTrue(EmbeddedMetadata.addonCatalogs("https://x.example/manifest.json", JSONObject(manifest.toString()).put("_error", "down"), "movie").isEmpty())
        assertTrue(EmbeddedMetadata.addonCatalogs("https://x.example/manifest.json", JSONObject(manifest.toString()).put("id", "org.aiostreams"), "movie").isEmpty())
    }
}
