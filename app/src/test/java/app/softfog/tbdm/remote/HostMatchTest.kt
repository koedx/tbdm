package app.softfog.tbdm.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A host is its key, not its address (D-135): a new phone at the tether gateway pairs, a known one is recognised anywhere. */
class HostMatchTest {
    private val gw = "192.168.44.1"
    private val oldPhone = Peer(Peer.Kind.Host, fp = "AAAA", advertised = "Old phone", address = gw, pairedAt = "2026-12-10T00:00:00Z")
    private val newPhone = Peer(Peer.Kind.Host, fp = "BBBB", advertised = "New phone", address = "10.0.0.5", pairedAt = "2026-12-18T00:00:00Z")

    @Test
    fun anotherDeviceAtAPairedHostsAddressIsElsewhere() {
        val peers = listOf(oldPhone)
        assertTrue(HostMatch.isElsewhere(peers, oldPhone, "BBBB"))
        assertFalse(HostMatch.isElsewhere(peers, oldPhone, "AAAA"))
    }

    @Test
    fun anUnknownDeviceGetsAnUnpairedEntryAtThatAddress() {
        val to = HostMatch.redirect(listOf(oldPhone), oldPhone, "BBBB")
        assertTrue(to.id != oldPhone.id)
        assertEquals("", to.fp)
        assertEquals(gw, to.address)
        assertFalse(to.paired)
    }

    @Test
    fun anExistingUnpairedEntryAtThatAddressIsReused() {
        val blank = Peer(Peer.Kind.Host, address = gw)
        assertEquals(blank.id, HostMatch.redirect(listOf(oldPhone, blank), oldPhone, "BBBB").id)
    }

    @Test
    fun aKnownDeviceIsRecognisedAtAnyAddress() {
        val peers = listOf(oldPhone, newPhone)
        val to = HostMatch.redirect(peers, oldPhone, "BBBB")
        assertEquals(newPhone.id, to.id)
        assertEquals(gw, to.address)
        assertTrue(to.paired)
    }

    @Test
    fun anUnpairedEntryReachingAKnownDeviceGoesToIt() {
        val blank = Peer(Peer.Kind.Host, address = gw)
        val peers = listOf(blank, newPhone)
        assertTrue(HostMatch.isElsewhere(peers, blank, "BBBB"))
        assertFalse(HostMatch.isElsewhere(peers, blank, "CCCC"))
        assertEquals(newPhone.id, HostMatch.redirect(peers, blank, "BBBB").id)
    }

    @Test
    fun aClientEntryWithTheSameKeyIsNotAHost() {
        val client = newPhone.copy(kind = Peer.Kind.Client, id = "c")
        assertEquals(null, HostMatch.known(listOf(client), "BBBB"))
    }
}
