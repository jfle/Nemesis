package gr.fletouris.nemesis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AioSetupLinkTest {
    private val manifest = "https://aiostreams.elfhosted.com/stremio/abc-123/eyJ0/manifest.json"

    @Test fun catchesInstallLinksInEveryForm() {
        assertEquals(manifest, AioSetupActivity.installLink(manifest))
        assertEquals(manifest, AioSetupActivity.installLink("stremio://aiostreams.elfhosted.com/stremio/abc-123/eyJ0/manifest.json"))
        assertEquals(manifest, AioSetupActivity.installLink("https://web.stremio.com/#/addons?addon=" + java.net.URLEncoder.encode(manifest, "UTF-8")))
    }

    @Test fun ignoresOtherPages() {
        assertNull(AioSetupActivity.installLink("https://aiostreams.elfhosted.com/stremio/configure"))
        assertNull(AioSetupActivity.installLink("https://real-debrid.com/apitoken"))
        assertNull(AioSetupActivity.installLink(""))
    }
}
