package app.softfog.tbdm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentInputTest {
    private val hex = "0123456789abcdef0123456789abcdef01234567"

    @Test fun `magnets, hex and base32 hashes mix, one per line`() {
        val p = TorrentInput.parse(
            "magnet:?xt=urn:btih:${hex.uppercase()}&dn=The%20Show&tr=udp%3A%2F%2Ft.example%3A1337\n" +
                "  ${"f".repeat(40)}  \n" +
                "AAAQEAYEAUDAOCAJBIFQYDIOB4IBCEQT\n" +
                "nonsense",
        )
        assertEquals(3, p.items.size)
        val m = p.items[0] as TorrentInput.Item.Magnet
        assertEquals(hex, m.hash)
        assertEquals("The Show", m.name)
        assertEquals(1, TorrentInput.trackers(m.magnet))
        assertEquals("f".repeat(40), p.items[1].hash)
        // Base32 of bytes 00 01 02 … 13 is that hex.
        assertEquals("000102030405060708090a0b0c0d0e0f10111213", p.items[2].hash)
        assertEquals(listOf("nonsense"), p.unrecognised)
        assertEquals("1 magnet, 2 hashes", p.summary)
    }

    @Test fun `duplicates are kept once`() {
        val p = TorrentInput.parse("$hex magnet:?xt=urn:btih:$hex $hex")
        assertEquals(1, p.items.size)
    }

    @Test fun `a hash becomes a magnet with its name`() {
        val m = TorrentInput.magnetFor(hex, "A B")
        assertEquals("magnet:?xt=urn:btih:$hex&dn=A%20B", m)
        assertEquals(hex, TorrentInput.hashOf(m))
        assertEquals(0, TorrentInput.trackers(m))
    }

    @Test fun `magnet without a v1 hash has none`() {
        assertNull(TorrentInput.hashOf("magnet:?xt=urn:btmh:1220abcd"))
        assertTrue(TorrentInput.parse("magnet:?xt=urn:btmh:1220abcd").items.single() is TorrentInput.Item.Magnet)
    }

    @Test fun `raw spaces in a magnet's name stay part of it`() {
        val p = TorrentInput.parse("magnet:?xt=urn:btih:$hex&dn=The Show 2020 1080p&tr=udp%3A%2F%2Ft.example%3A1337\nnonsense")
        val m = p.items.single() as TorrentInput.Item.Magnet
        assertEquals("The Show 2020 1080p", m.name)
        assertEquals(1, TorrentInput.trackers(m.magnet))
        // Junk on its own line is still reported.
        assertEquals(listOf("nonsense"), p.unrecognised)
    }

    @Test fun `a hash after a magnet on the same line is its own item`() {
        val p = TorrentInput.parse("magnet:?xt=urn:btih:$hex&dn=A ${"f".repeat(40)}")
        assertEquals(2, p.items.size)
        assertEquals("A", (p.items[0] as TorrentInput.Item.Magnet).name)
    }
}
