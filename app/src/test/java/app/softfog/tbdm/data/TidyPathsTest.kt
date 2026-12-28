package app.softfog.tbdm.data

import org.junit.Assert.assertEquals
import org.junit.Test

class TidyPathsTest {
    private fun plan(paths: List<String>, category: Category, show: ShowPlace?, name: String, rules: Int = TidyPaths.CURRENT) = TidyPaths.plan(paths, category, show, name, rules)

    @Test fun aSingleEpisodesInnerFolderGoes() {
        // The user's log (Dec 18): the torrent folder, then a folder named like the file.
        val raw = "Cyberpunk Edgerunners S02E01 720p HEVC x265-MeGusta/Cyberpunk.Edgerunners.S02E01.720p.HEVC.x265-MeGusta[EZTVx.to]/Cyberpunk.Edgerunners.S02E01.720p.HEVC.x265-MeGusta[EZTVx.to].mkv"
        val p = plan(listOf(raw), Category.Shows, ShowPlace("Cyberpunk Edgerunners/Season 02", flat = true), "Cyberpunk Edgerunners S02E01 720p HEVC x265-MeGusta")
        assertEquals("Cyberpunk.Edgerunners.S02E01.720p.HEVC.x265-MeGusta[EZTVx.to].mkv", p[raw])
    }

    @Test fun aPackFolderWithFactsTheNamesLackStays() {
        val files = listOf("ATLA S02 (2022, 720p)/1.mp4", "ATLA S02 (2022, 720p)/2.mp4", "ATLA S02 (2022, 720p)/srt/1.srt")
        val p = plan(files, Category.Shows, ShowPlace("ATLA (2022)", flat = false), "ATLA S02 (2022, 720p)")
        assertEquals("ATLA S02 (2022, 720p)/1.mp4", p[files[0]])
        // Subtitles sit beside their video.
        assertEquals("ATLA S02 (2022, 720p)/1.srt", p[files[2]])
    }

    @Test fun aPackFolderThatOnlyRestatesGoesIntoItsSeason() {
        val files = listOf("Show.S01.1080p.WEB-DL-GRP/Show.S01E01.1080p.WEB-DL-GRP.mkv", "Show.S01.1080p.WEB-DL-GRP/Show.S01E02.1080p.WEB-DL-GRP.mkv")
        val p = plan(files, Category.Shows, ShowPlace("Show", flat = false), "Show.S01.1080p.WEB-DL-GRP")
        assertEquals("Season 01/Show.S01E01.1080p.WEB-DL-GRP.mkv", p[files[0]])
        assertEquals("Season 01/Show.S01E02.1080p.WEB-DL-GRP.mkv", p[files[1]])
    }

    @Test fun aMultiSeasonPackKeptItsFolderBefore0736() {
        val files = listOf("Show.S01-S02.1080p/Show.S01E01.1080p.mkv", "Show.S01-S02.1080p/Show.S02E01.1080p.mkv")
        val p = plan(files, Category.Shows, ShowPlace("Show", flat = false), "Show.S01-S02.1080p", TidyPaths.V1)
        assertEquals(files[0], p[files[0]])
    }

    @Test fun aOneFileMovieLosesItsFolder() {
        val raw = "Movie 2020 1080p/Movie.2020.1080p.BluRay.mkv"
        assertEquals("Movie.2020.1080p.BluRay.mkv", plan(listOf(raw), Category.Movies, null, "Movie 2020 1080p")[raw])
        // With a second file the folder holds them together.
        val two = listOf(raw, "Movie 2020 1080p/Movie.2020.1080p.BluRay.nfo")
        assertEquals(raw, plan(two, Category.Movies, null, "Movie 2020 1080p")[raw])
    }

    @Test fun extrasAndOtherFoldersStay() {
        val files = listOf("Movie (2020)/Movie.2020.mkv", "Movie (2020)/Sample/sample.mkv")
        val p = plan(files, Category.Movies, null, "Movie (2020)")
        assertEquals("Movie (2020)/Sample/sample.mkv", p[files[1]])
        val other = listOf("Stuff/readme.txt", "Stuff/Docs/a.pdf", "Stuff/Docs/b.pdf")
        assertEquals(other, other.map { plan(other, Category.Other, null, "Stuff")[it] })
    }

    @Test fun aStepThatWouldMakeTwoFilesMeetIsLeftOut() {
        // English.srt beside the video, and another English.srt in Subs: subtitles stay in Subs.
        val files = listOf("M (2020)/M.2020.mkv", "M (2020)/English.srt", "M (2020)/Subs/English.srt")
        val p = plan(files, Category.Movies, null, "M (2020)")
        assertEquals("M (2020)/Subs/English.srt", p[files[2]])
    }
}
