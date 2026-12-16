package app.softfog.tbdm.ui.names

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** D-133: a clean name never hides a fact of the release name; what the template leaves out is a badge. */
class NameDisplayTest {
    private val corpus = listOf(
        "Severance.S02E01.Hello.Ms.Cobel.1080p.ATVP.WEB-DL.DDP5.1.HEVC-FLUX.mkv",
        "The.Bear.S03.2160p.HULU.WEB-DL.DDP5.1.DV.HDR.H.265-NTb",
        "Dune.Part.Two.2024.2160p.UHD.BluRay.REMUX.HDR10.TrueHD.7.1.Atmos-FGT",
        "Blade.Runner.2049.2017.1080p.BluRay.x264-SPARKS",
        "[SubsPlease] Frieren - S01E05 (1080p) [ABCD1234].mkv",
        "Show.S01E01E02E03.720p.HDTV.x264-GRP",
        "Show Name S01-S03 1080p WEB-DL",
        "Oppenheimer.2023.IMAX.2160p.WEB-DL.DDP5.1.Atmos.DV.HDR.H.265-FLUX",
        "Show.S01E02.English.srt",
    )
    private val templates = listOf(
        NameTemplates(),
        NameTemplates("{title}", "{eptitle}"),
        NameTemplates("{title} {year} {res}", "{SxxEyy} {res} {group}"),
        NameTemplates("{group} · {title}", "{ext}"),
        NameTemplates("", ""),
    )

    @Test fun cleaningNeverHidesAFact() {
        for (t in templates) for (raw in corpus) for (isFile in listOf(false, true)) {
            val r = ReleaseName.parse(raw) ?: continue
            val shown = NameDisplay.show(raw, t, isFile)
            if (!shown.cleaned) { assertEquals(raw, shown.name); continue }
            for (v in NameVar.entries) {
                val value = v.of(r) ?: continue
                assertTrue("$v '$value' of $raw is hidden by $t: $shown", shown.name.contains(value) || value in shown.badges)
            }
        }
    }

    @Test fun fileRowsBadgeOnlyWhatTheTorrentDoesNotShow() {
        val parent = ReleaseName.parse("Severance.S02.1080p.ATVP.WEB-DL.DDP5.1.HEVC-FLUX")
        val shown = NameDisplay.show("Severance.S02E01.Hello.Ms.Cobel.1080p.ATVP.WEB-DL.DDP5.1.HEVC-FLUX.mkv", NameTemplates(), isFile = true, parent = parent)
        assertEquals("S02E01 · Hello Ms Cobel", shown.name)
        assertEquals(emptyList<String>(), shown.badges)
    }

    @Test fun defaults() {
        val t = NameDisplay.show("Dune.Part.Two.2024.2160p.UHD.BluRay.REMUX.HDR10.TrueHD.7.1.Atmos-FGT", NameTemplates(), isFile = false)
        assertEquals("Dune Part Two (2024)", t.name)
        assertEquals("2160p", t.badges.first())
        val movieFile = NameDisplay.show("Blade.Runner.2049.2017.1080p.BluRay.x264-SPARKS.mkv", NameTemplates(), isFile = true)
        assertEquals("Blade Runner 2049 (2017)", movieFile.name)
        assertEquals("Holiday photos", NameDisplay.show("Holiday photos", NameTemplates(), false).name)
    }
}
