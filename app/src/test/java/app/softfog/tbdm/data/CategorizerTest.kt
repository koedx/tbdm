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

    @Test fun resolvedAddsTheFolder() {
        assertEquals("/sd/Shows", Resolved("/sd/", null, Category.Shows).destination)
        assertEquals("/sd", Resolved("/sd", null, Category.None).destination)
    }
}
