package app.softfog.tbdm.ui.names

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseNameTest {
    private fun p(s: String) = ReleaseName.parse(s) ?: error("no parse: $s")

    @Test fun episode() {
        val r = p("Severance.S02E01.Hello.Ms.Cobel.1080p.ATVP.WEB-DL.DDP5.1.HEVC-FLUX.mkv")
        assertEquals("Severance", r.title)
        assertEquals("S02E01", r.seasonEpisode)
        assertEquals("Hello Ms Cobel", r.episodeTitle)
        assertEquals("1080p", r.resolution)
        assertEquals("WEB-DL", r.source)
        assertEquals("H.265", r.codec)
        assertEquals("DD+ 5.1", r.audio)
        assertEquals("FLUX", r.group)
        assertEquals("mkv", r.extension)
    }

    @Test fun seasonPack() {
        val r = p("The.Bear.S03.2160p.HULU.WEB-DL.DDP5.1.DV.HDR.H.265-NTb")
        assertEquals("The Bear", r.title)
        assertEquals("S03", r.seasonEpisode)
        assertEquals("2160p", r.resolution)
        assertEquals("DV", r.hdr)
        assertEquals("NTb", r.group)
    }

    @Test fun movieWithYear() {
        val r = p("Dune.Part.Two.2024.2160p.UHD.BluRay.REMUX.HDR10.TrueHD.7.1.Atmos-FGT")
        assertEquals("Dune Part Two", r.title)
        assertEquals(2024, r.year)
        assertEquals("2160p", r.resolution)
        assertEquals("HDR10", r.hdr.let { if (it == "HDR") "HDR10" else it })
        assertEquals("FGT", r.group)
    }

    @Test fun titleWithYearInIt() {
        val r = p("Blade.Runner.2049.2017.1080p.BluRay.x264-SPARKS")
        assertEquals("Blade Runner 2049", r.title)
        assertEquals(2017, r.year)
        assertEquals("H.264", r.codec)
    }

    @Test fun spacesAndBrackets() {
        val r = p("[SubsPlease] Frieren - S01E05 (1080p) [ABCD1234].mkv")
        assertEquals("SubsPlease", r.group)
        assertEquals("Frieren", r.title)
        assertEquals("S01E05", r.seasonEpisode)
    }

    @Test fun multiEpisodeAndSeasonRange() {
        assertEquals("S01E01-E03", p("Show.S01E01E02E03.720p.HDTV.x264-GRP").seasonEpisode)
        assertEquals("S01-S03", p("Show Name S01-S03 1080p WEB-DL").seasonEpisode)
        assertEquals("S02", p("Show Name Season 2 Complete 720p").seasonEpisode)
    }

    @Test fun plainNamesStayRaw() {
        assertNull(ReleaseName.parse("Holiday photos"))
        assertNull(ReleaseName.parse("notes.txt"))
    }
}
