package app.softfog.tbdm.data

import app.softfog.tbdm.storage.PlainBackend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Finding a saved file by its content, and the list of original names (`tidy-names.txt`). */
class FingerprintTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun file(path: String, size: Int, fill: (Int) -> Byte = { (it % 251).toByte() }): File =
        File(tmp.root, path).apply { parentFile!!.mkdirs(); writeBytes(ByteArray(size, fill)) }

    @Test fun theHashIsTheOpenSubtitlesOne() {
        // Zeros sum to nothing, so only the size is left; ones add 16384 longs of 0x0101010101010101.
        assertEquals("os:0000000000030d40", Fingerprint.of(file("zeros", 200_000) { 0 }))
        val expected = 200_000L + 16_384L * 0x0101010101010101L
        assertEquals("os:%016x".format(expected), Fingerprint.of(file("ones", 200_000) { 1 }))
        assertEquals("os:0000000000030d40", Fingerprint.fromTorBox("0000000000030D40"))
        assertNull(Fingerprint.fromTorBox("")); assertNull(Fingerprint.fromTorBox(null)); assertNull(Fingerprint.fromTorBox("xyz"))
    }

    @Test fun smallFilesAreReadWhole() {
        assertEquals("sha256:e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", Fingerprint.of(file("empty", 0)))
        assertNotEquals(Fingerprint.of(file("a.srt", 500) { 1 }), Fingerprint.of(file("b.srt", 500) { if (it == 250) 2 else 1 }))
    }

    @Test fun relinkFindsARenamedFileByItsContent() {
        val print = Fingerprint.of(file("away/original.mkv", 150_000))
        file("card/other.mkv", 150_000) { 7 }
        val moved = file("card/TV/renamed by hand.mkv", 150_000)
        val card = File(tmp.root, "card")
        assertNull(SavedPaths.find(card, listOf("original.mkv"), 150_000))
        assertEquals(moved, SavedPaths.find(card, listOf("original.mkv"), 150_000, print))
        // Only files of the right size are read.
        val read = ArrayList<String>()
        file("card/big.mkv", 160_000)
        SavedPaths.find(card, listOf("x"), 150_000, "os:0", read = { read += it.name; null })
        assertEquals(setOf("other.mkv", "renamed by hand.mkv"), read.toSet())
    }

    @Test fun originalNamesAreAddedNeverRewritten() {
        val raw = "Dark S01 1080p/Dark S01E01.mkv"
        val r = Resolved(tmp.root.path, null, Category.Shows, show = ShowPlace("Dark/Season 01", true), tidy = mapOf(raw to "Dark S01E01 [1080p].mkv"))
        val list = TidyManifest.fileFor(r)
        assertEquals(File(tmp.root, "Shows/Dark/tidy-names.txt"), list)
        val e = TidyManifest.entry(r, raw, "abc", 5, "os:1", "2026-12-30T00:00:00Z")!!
        TidyManifest.append(PlainBackend, list, e)
        val first = list.readText()
        TidyManifest.append(PlainBackend, list, e.copy(original = "tab\there", fingerprint = null))
        assertTrue(list.readText().startsWith(first))
        val lines = list.readLines().filterNot { it.startsWith("#") }
        assertEquals("2026-12-30T00:00:00Z\tabc\t5\tos:1\t$raw\tSeason 01/Dark S01E01 [1080p].mkv", lines[0])
        assertEquals(6, lines[1].split('\t').size)
        // A file that kept TorBox's path needs no line.
        assertNull(TidyManifest.entry(Resolved("/d", null, Category.Movies), "Film/Film.mkv", "abc", 5, null, "t"))
        assertEquals(File("/d/Movies/tidy-names.txt"), TidyManifest.fileFor(Resolved("/d", null, Category.Movies)))
        assertFalse(first.contains("$"))
    }
}
