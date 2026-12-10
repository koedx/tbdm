package app.softfog.tbdm.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class RemoteProtocolTest {
    private val a = "A".repeat(64)
    private val b = "0123456789ABCDEF".repeat(4)

    @Test fun codeIsSymmetricAndSixDigits() {
        val nh = Pairing.nonce()
        val nc = Pairing.nonce()
        val c1 = Pairing.code(a, b, nh, nc)
        assertEquals(c1, Pairing.code(b, a, nh, nc))
        assertTrue(c1.matches(Regex("\\d{6}")))
        assertTrue(Pairing.code(a, b, nh, nc) != Pairing.code(a, b.replaceFirst('0', '1'), nh, nc))
        assertEquals("123 456", Pairing.spaced("123456"))
    }

    @Test fun commitmentBindsTheNonce() {
        val n = Pairing.nonce()
        assertTrue(Pairing.validNonce(n))
        assertEquals(Pairing.commit(n), Pairing.commit(n))
        assertTrue(Pairing.commit(n) != Pairing.commit(Pairing.nonce()))
        assertTrue(!Pairing.validNonce("xyz") && !Pairing.validNonce(null) && !Pairing.validNonce(n.uppercase()))
    }

    @Test fun fingerprintIsUpperHexSha256() {
        val fp = Pairing.fingerprint(byteArrayOf())
        assertEquals("E3B0C44298FC1C149AFBF4C8996FB92427AE41E4649B934CA495991B7852B855", fp)
        assertEquals("E3B0 C442", Pairing.pretty(fp, 2))
    }

    @Test fun framesRoundTripWithTypeTag() {
        val frames = listOf(
            Hello("Score 7T", "0.6.0"),
            Req(3, Op.MOVE, keys = listOf(JobKey(1, 2)), position = 1),
            Welcome("Phone", Welcome.PAIRING, commit = "ab"),
            PairNonce("00"), PairReveal("11"),
            QueueFrame(listOf(RemoteJob(1, 2, 1, "T/x.mkv", 10, "Queued"))),
            RunFrame(RemoteRun(running = true, current = JobKey(1, 2), done = 5, total = 10)),
            Reply(3, false, ask = "Download 2 GiB?"),
            Ping, Pong, Bye("Pairing refused"),
        )
        for (f in frames) {
            val line = Wire.encode(f)
            assertTrue(line, '\n' !in line)
            assertEquals(f, Wire.decode(line))
        }
        assertTrue(Wire.encode(Ping).contains("\"t\":\"ping\""))
    }

    @Test fun unknownFieldsAreIgnored() {
        assertEquals(Notice("hi"), Wire.decode("""{"t":"notice","text":"hi","later":1}"""))
    }

    @Test fun lineReaderSplitsAndLimits() {
        val r = LineReader(ByteArrayInputStream("one\r\ntwo\nthree".toByteArray()))
        assertEquals("one", r.readLine())
        assertEquals("two", r.readLine())
        assertEquals("three", r.readLine())
        assertNull(r.readLine())
        val long = LineReader(ByteArrayInputStream(ByteArray(100) { 'x'.code.toByte() }), limit = 10)
        try { long.readLine(); throw AssertionError("expected FrameTooLong") } catch (_: FrameTooLong) {}
    }

    @Test fun subnetAndAddresses() {
        val hosts = Subnet.hostsOf24("192.168.44.2")
        assertEquals(253, hosts.size)
        assertEquals("192.168.44.1", hosts.first())
        assertTrue("192.168.44.2" !in hosts)
        assertEquals("192.168.44.1" to 47811, Subnet.parseAddress(" 192.168.44.1 ", 47811))
        assertEquals("phone.lan" to 9000, Subnet.parseAddress("phone.lan:9000", 47811))
        assertEquals("fe80::1" to 47811, Subnet.parseAddress("[fe80::1]", 47811))
        assertNull(Subnet.parseAddress("1.2.3.4:99999", 47811))
        assertNull(Subnet.parseAddress("", 47811))
    }
}
