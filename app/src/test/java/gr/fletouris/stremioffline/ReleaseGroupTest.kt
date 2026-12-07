package gr.fletouris.stremioffline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseGroupTest {
    @Test fun readsTheGroupFromTheFileName() {
        assertEquals("flux", Release.parse("Dune.Part.Two.2024.1080p.AMZN.WEB-DL.DDP5.1.H.264-FLUX.mkv").group)
        assertEquals("rawr", Release.parse("Miss.Scarlet.S06E04.Bad.Blood.1080p.AMZN.WEB-DL.DDP5.1.H.264-RAWR.el.srt").group)
        assertEquals("galaxyrg", Release.parse("dune-part-two-2024-1080p-webrip-1600mb-dd5-1-x264-galaxyrgtgx.srt").group)
        assertEquals("galaxyrg", Release.parse("Dune.Part.Two.2024.1080p.WEBRip.x264-GalaxyRG[TGx]").group)
    }

    @Test fun aSpacedDashIsNotAGroup() {
        assertNull(Release.parse("Breaking Bad - 1x01 - Pilot.srt").group)
        assertNull(Release.parse("Breaking Bad - 1x01 - Pilot.DVDRip.gr.srt").group)
        assertNull(Release.parse("Film.2024.1080p.WEB-DL.mkv").group)
    }

    /** AIOStreams descriptions end with flags and sizes, not the group: the file name decides. */
    @Test fun streamGroupComesFromTheFileNotTheDescription() {
        val r = Release.parse("Film.2024.1080p.WEB-DL.H.264-FLUX.mkv 🎥 WEB-DL 1080p 💾 6.1 GB 🇬🇧", groupFrom = "Film.2024.1080p.WEB-DL.H.264-FLUX.mkv")
        assertEquals("flux", r.group)
        assertEquals("web", r.source)
    }

    @Test fun openSubtitlesGroupFieldWins() {
        val sub = Release.parseSubtitle("Show S01E01", "Show.S01E01.srt", "GalaxyTV")
        assertEquals("galaxytv", sub.group)
        val stream = Release.parse("Show.S01E01.720p.WEB.x265-GalaxyTV[TGx].mkv")
        assertTrue(ReleaseMatch.score(stream, sub) >= 40)
    }

    @Test fun trackerTagsAndCaseDoNotBreakAMatch() {
        assertTrue(ReleaseMatch.sameGroup("galaxyrg", Release.normGroup("galaxyrgtgx")))
        assertTrue(ReleaseMatch.sameGroup(Release.normGroup("NTb"), Release.normGroup("ntb")))
        assertTrue(!ReleaseMatch.sameGroup("ntb", "ntg"))
    }
}
