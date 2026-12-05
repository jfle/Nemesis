package gr.fletouris.stremioffline

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomaticStreamCompatibilityTest {
    @Test fun compatible4kRemainsEligible() {
        val tv = DeviceCaps.TABLET.copy(hdrFormats = setOf("hdr10"))
        assertTrue(StreamRank.automaticVideoSafe("2160p SDR", "Movie.4K.WEB-DL.mkv", tv))
        assertTrue(StreamRank.automaticVideoSafe("2160p HDR10", null, tv))
        assertTrue(StreamRank.automaticVideoSafe("1440p SDR", null, tv))
        assertFalse(StreamRank.automaticVideoSafe("2160p HDR10+", null, tv))
        assertFalse(StreamRank.automaticVideoSafe("2160p HLG", null, tv))
    }

    @Test fun dolbyVisionIsExcludedEvenIfReportedAsSupported() {
        val tv = DeviceCaps.TABLET.copy(hdrFormats = setOf("hdr10"), dolbyVision = true)
        assertFalse(StreamRank.automaticVideoSafe("4K Dolby Vision", null, tv))
        assertFalse(StreamRank.automaticVideoSafe("2160p HDR10", "Movie.DVHE.05.WEB-DL.mkv", tv))
        assertFalse(StreamRank.automaticVideoSafe("1440p DOVI", null, tv))
    }
}
