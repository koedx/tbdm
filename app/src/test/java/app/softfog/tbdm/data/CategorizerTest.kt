package app.softfog.tbdm.data

import app.softfog.tbdm.data.Categorizer.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CategorizerTest {
    private val mb = 1_000_000L
    private val gb = 1_000_000_000L

    private fun classify(vararg files: Pair<String, Long>) = Categorizer.classify(files.map { Entry(it.first, it.second) })

    @Test fun episodeTokens() {
        assertEquals(Category.Shows, classify("Show.S01E02.1080p.mkv" to gb))
        assertEquals(Category.Shows, classify("show s1e2.mp4" to gb))
        assertEquals(Category.Shows, classify("Show/Show 1x02 Title.mkv" to gb))
        assertEquals(Category.Shows, classify("Show.S01.E02.mkv" to gb))
        assertEquals(Category.Shows, classify("Show - Episode 3.mkv" to gb))
        assertEquals(Category.Shows, classify("Show_Ep_03.mkv" to gb))
    }

    @Test fun seasonFolder() {
        assertEquals(Category.Shows, classify("Show/Season 1/Pilot.mkv" to gb))
        assertEquals(Category.Shows, classify("Show.S01.1080p.WEB/show.part.one.mkv" to gb))
    }

    @Test fun numberedSeries() {
        assertEquals(Category.Shows, classify("Anime/Anime Title 01 [1080p].mkv" to gb, "Anime/Anime Title 02 [1080p].mkv" to gb, "Anime/Anime Title 03 [1080p].mkv" to gb))
        assertFalse(Categorizer.numberedSeries(listOf("Title 01", "Title 02")))
        assertFalse(Categorizer.numberedSeries(listOf("A 1", "A 2", "A 3")))
        assertTrue(Categorizer.numberedSeries(listOf("Lecture 1", "Lecture 2", "Lecture 10")))
    }

    @Test fun resolutionsAreNotEpisodes() {
        assertEquals(Category.Movies, classify("Movie.2019.1920x1080.x264.mkv" to 4 * gb, "Movie.2019.1920x1080.x264.nfo" to 1000))
    }

    @Test fun movieIgnoresSamplesAndExtras() {
        assertEquals(
            Category.Movies,
            classify(
                "Movie (2024)/Movie.2024.2160p.mkv" to 20 * gb,
                "Movie (2024)/Sample/movie.sample.mkv" to 50 * mb,
                "Movie (2024)/Extras/Featurette 1.mkv" to 2 * gb,
                "Movie (2024)/Extras/Featurette 2.mkv" to 2 * gb,
                "Movie (2024)/Extras/Featurette 3.mkv" to 2 * gb,
            ),
        )
    }

    @Test fun twoEqualVideosAreOther() {
        assertEquals(Category.Other, classify("Pack/a.mkv" to gb, "Pack/b.mkv" to gb))
    }

    @Test fun audiobooks() {
        assertEquals(Category.Audiobooks, classify("Book/Book.m4b" to 400 * mb, "Book/cover.jpg" to mb))
        assertEquals(Category.Audiobooks, classify("Author - Book (Unabridged)/01.mp3" to 10 * mb, "Author - Book (Unabridged)/02.mp3" to 10 * mb))
        assertEquals(Category.Audiobooks, classify("Book/Part 1.mp3" to 60 * mb, "Book/Part 2.mp3" to 60 * mb))
    }

    @Test fun musicAlbumIsOther() {
        assertEquals(Category.Other, classify("Band - Album/01 Song.flac" to 25 * mb, "Band - Album/02 Song.flac" to 28 * mb, "Band - Album/cover.jpg" to mb))
    }

    @Test fun audioWithVideoIsNotAnAudiobook() {
        assertEquals(Category.Movies, classify("Concert/concert.mkv" to 8 * gb, "Concert/audio.m4b" to 300 * mb))
    }

    @Test fun nothingUsable() {
        assertEquals(Category.Other, classify())
        assertEquals(Category.Other, classify("Software/setup.exe" to gb))
    }

    /** The book of D-127: 54 chapters of about 11 MB, no token, no .m4b. */
    private fun fallout(): Array<Pair<String, Long>> = Array(54) { i ->
        "Fallout ( Expeditionary Force 13)/Fallout ( Expeditionary Force 13) - %02d.mp3".format(i + 1) to (9 * mb + i * 100_000L)
    }

    @Test fun numberedBookParts() {
        assertEquals(Category.Audiobooks, classify(*fallout(), "Fallout ( Expeditionary Force 13)/cover.jpg" to 200_000L))
        assertEquals(Category.Audiobooks, classify("Book/Chapter 01.mp3" to 5 * mb, "Book/Chapter 02.mp3" to 5 * mb))
        assertEquals(Category.Audiobooks, classify("Some Novel/Some Novel 1.mp3" to 8 * mb, "Some Novel/Some Novel 2.mp3" to 8 * mb, "Some Novel/Some Novel 3.mp3" to 8 * mb))
    }

    @Test fun musicStaysOther() {
        // Distinct song names: no shared template.
        val songs = listOf("Intro", "Run", "Fire", "Blue", "Night", "Echo", "Rain", "Gold", "Home", "Drift", "Stone", "Wave", "Sky", "Outro")
        assertEquals(Category.Other, Categorizer.classify(songs.mapIndexed { i, t -> Entry("Band - Album/%02d - %s.mp3".format(i + 1, t), 8 * mb) }))
        // Untagged rips and bare numbers are too generic.
        assertEquals(Category.Other, classify("CD/Track 01.mp3" to 8 * mb, "CD/Track 02.mp3" to 8 * mb, "CD/Track 03.mp3" to 8 * mb))
        assertEquals(Category.Other, classify("Album/01.mp3" to 8 * mb, "Album/02.mp3" to 8 * mb, "Album/03.mp3" to 8 * mb))
    }

    @Test fun explainMeasuresEveryRule() {
        val inputs = listOf(fallout().map { Entry(it.first, it.second) }, listOf(Entry("Movie.mkv", gb)), listOf(Entry("Show.S01E01.mkv", gb)), emptyList())
        for (files in inputs.dropLast(1)) {
            val v = Categorizer.explain(files)
            assertEquals("every rule measured for $files", Categorizer.Rule.entries.toSet(), v.checks.map { it.rule }.toSet())
            assertEquals(v.category, v.decidedBy?.category)
        }
        assertEquals(Category.Audiobooks, Categorizer.explain(inputs[0]).category)
        assertEquals(Categorizer.Rule.Audiobook, Categorizer.explain(inputs[0]).decidedBy)
    }

    /** The rules listed in spec/17-auto-sorting.md carry the same ids in the same order as [Categorizer.Rule]. */
    @Test fun specListsTheRules() {
        val spec = listOf(java.io.File("../spec/17-auto-sorting.md"), java.io.File("spec/17-auto-sorting.md")).first { it.isFile }
        val ids = spec.readLines().mapNotNull { Regex("""^\d+\. \*\*[^*]+\*\* \(`([a-z-]+)`\)""").find(it)?.groupValues?.get(1) }
        assertEquals(Categorizer.Rule.entries.map { it.id }, ids)
    }

    @Test fun diagnosticsText() {
        val files = fallout().map { Entry(it.first, it.second) }
        val text = SortDiagnostics.text(SortDiagnostics.Input("Fallout ( Expeditionary Force 13)", 42, "abc", files, null, true, "v0.7.13"), java.time.Instant.parse("2026-12-14T08:00:00Z"))
        assertTrue(text.startsWith("TBxDM sort diagnostics · v0.7.13 · 2026-12-14T08:00:00Z"))
        Categorizer.Rule.entries.forEach { assertTrue(it.id, text.contains(". ${it.id} → ")) }
        assertTrue(text.contains("Detected: Audiobooks by audiobook"))
        assertTrue(text.contains("audiobook → Audiobooks  ◀ decided"))
        assertTrue(text.contains(".mp3 ×54"))
        assertTrue(text.contains("Fallout ( Expeditionary Force 13) - 54.mp3"))
        val many = (1..300).map { Entry("Pack/f$it.bin", 1) }
        val long = SortDiagnostics.text(SortDiagnostics.Input("Pack", 1, null, many, null, false, "v"))
        assertTrue(long.contains("… 200 more files …"))
        assertTrue(long.contains("Pack/f300.bin"))
        assertFalse(long.lines().contains("1\tPack/f100.bin"))
    }

    @Test fun resolvedAddsTheFolder() {
        assertEquals("/sd/Shows", Resolved("/sd/", null, Category.Shows).destination)
        assertEquals("/sd", Resolved("/sd", null, Category.None).destination)
    }
}
