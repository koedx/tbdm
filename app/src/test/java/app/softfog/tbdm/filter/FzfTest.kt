package app.softfog.tbdm.filter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Expected scores are derived from fzf's own algo_test.go cases, adjusted for the path
 * scheme where noted (start of text counts as after a delimiter: bonus 9, not 10).
 */
class FzfTest {
    private fun rankOrder(query: String, items: List<String>): List<String> {
        val q = Query.parse(query)
        return items.mapIndexedNotNull { i, s -> q.rank(s, i)?.let { s to it } }.sortedBy { it.second }.map { it.first }
    }

    @Test fun `fzf camel case example`() {
        val m = Fzf.fuzzy("fooBarbaz1", "obz", caseSensitive = false)!!
        assertEquals(2, m.start)
        assertEquals(9, m.end)
        assertEquals(16 * 3 + 7 - 3 - 3, m.score)
    }

    @Test fun `fzf first char boundary example, path scheme`() {
        val m = Fzf.fuzzy("fooBarBaz", "fbb", caseSensitive = false)!!
        assertEquals(0, m.start)
        assertEquals(7, m.end)
        assertEquals(16 * 3 + 9 * 2 + 7 * 2 - 3 * 2 - 1 * 2, m.score)
    }

    @Test fun `out of order characters don't match`() {
        assertNull(Fzf.fuzzy("abc", "cb", caseSensitive = false))
        assertNull(Query.parse("xyz").match("abc"))
    }

    @Test fun `consecutive beats scattered`() {
        assertEquals(listOf("abc", "a_b_c", "axbxc"), rankOrder("abc", listOf("axbxc", "a_b_c", "abc")))
    }

    @Test fun `path scheme prefers the filename`() {
        assertEquals(listOf("x/foo.txt", "foo/x.txt"), rankOrder("foo", listOf("foo/x.txt", "x/foo.txt")))
    }

    @Test fun `episode numbers rank the exact episode first`() {
        val items = listOf(
            "Show S01/Show.S01E13.mkv",
            "Show S01/Show.S01E03.mkv",
            "Show S01/Subs/Show.S01E03.srt",
        )
        assertEquals("Show S01/Show.S01E03.mkv", rankOrder("s01e03", items).first())
    }

    @Test fun `extended syntax`() {
        val items = listOf("music/a.mp3", "music/b.flac", "video/a.mkv", "docs/music.txt")
        assertEquals(setOf("music/a.mp3", "music/b.flac"), rankOrder("^music", items).toSet())
        assertEquals(listOf("music/a.mp3"), rankOrder(".mp3$", items))
        assertEquals(setOf("music/b.flac", "docs/music.txt"), rankOrder("music !mp3", items).toSet())
        assertEquals(setOf("music/a.mp3", "video/a.mkv"), rankOrder("mp3$ | mkv$", items).toSet())
        assertEquals(listOf("docs/music.txt"), rankOrder("'c.t", items))
        assertEquals(emptyList<String>(), rankOrder("'cxt", items))
    }

    @Test fun `smart case`() {
        val items = listOf("Readme.md", "readme.txt")
        assertEquals(2, rankOrder("readme", items).size)
        assertEquals(listOf("Readme.md"), rankOrder("Readme", items))
    }

    @Test fun `exact picks the boundary occurrence`() {
        val m = Fzf.exact("xfoo/foo", "foo", caseSensitive = false)!!
        assertEquals(5, m.start)
    }

    @Test fun `empty query is empty`() {
        assertTrue(Query.parse("   ").isEmpty)
        assertNotNull(Query.parse("a").match("a"))
    }
}
