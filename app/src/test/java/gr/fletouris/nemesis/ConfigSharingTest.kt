package gr.fletouris.nemesis

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigSharingTest {
    private fun settings(url: Any, token: Any, zoom: Int) = JSONObject()
        .put("homeAssistantUrl", url).put("homeAssistantToken", token)
        .put("homeAssistantDevice", "TV").put("wifiLockPassword", "sealed").put("uiZoom", zoom)

    @Test fun `a Config Master does not send its Home Assistant address and token`() {
        val sent = Config.withoutDeviceSettings(settings("http://ha:8123", "master-token", 80))
        assertFalse(sent.has("homeAssistantUrl"))
        assertFalse(sent.has("homeAssistantToken"))
        assertFalse(sent.has("wifiLockPassword"))
        assertTrue(sent.has("homeAssistantDevice"))
        assertEquals(80, sent.getInt("uiZoom"))
    }

    @Test fun `a follower keeps its own token when an older Config Master still sends one`() {
        val merged = Config.mergeShared(settings("http://ha:8123", "own-token", 100), settings("http://old:8123", "old-token", 80))
        assertEquals("http://ha:8123", merged.getString("homeAssistantUrl"))
        assertEquals("own-token", merged.getString("homeAssistantToken"))
        assertEquals(80, merged.getInt("uiZoom"))
    }

    @Test fun `an address and token removed on a follower stay removed`() {
        val merged = Config.mergeShared(settings(JSONObject.NULL, JSONObject.NULL, 100), settings("http://old:8123", "old-token", 100))
        assertTrue(merged.isNull("homeAssistantUrl"))
        assertTrue(merged.isNull("homeAssistantToken"))
    }
}
