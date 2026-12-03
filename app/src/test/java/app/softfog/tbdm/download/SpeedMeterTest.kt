package app.softfog.tbdm.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedMeterTest {
    private var clock = 0L
    private val meter = SpeedMeter { clock }

    private fun at(seconds: Double, bytes: Long): Long {
        clock = (seconds * 1e9).toLong()
        return meter.sample(bytes)
    }

    @Test fun `reports nothing until a second of data exists`() {
        assertEquals(0L, at(0.0, 0))
        assertEquals(0L, at(0.5, 500_000))
        assertTrue(at(1.0, 1_000_000) > 0)
    }

    @Test fun `steady rate gives that rate`() {
        at(0.0, 0)
        var v = 0L
        for (s in 1..20) v = at(s.toDouble(), s * 1_000_000L)
        assertTrue("was $v", v in 990_000..1_010_000)
    }

    @Test fun `one slow second barely moves the average`() {
        at(0.0, 0)
        for (s in 1..10) at(s.toDouble(), s * 1_000_000L)
        val v = at(11.0, 10_000_000L + 100_000L)   // one second at 0.1 MB/s
        assertTrue("was $v", v in 850_000..950_000)
    }

    @Test fun `many reads inside a second do not change the value`() {
        at(0.0, 0)
        val first = at(1.0, 1_000_000)
        val again = at(1.2, 1_300_000)
        assertEquals(first, again)
    }

    @Test fun `a stall decays instead of freezing`() {
        at(0.0, 0)
        for (s in 1..10) at(s.toDouble(), s * 1_000_000L)
        val v = at(25.0, 10_000_000L)  // 15 s with no bytes
        assertTrue("was $v", v < 300_000)
    }

    @Test fun `eta rounds calmly`() {
        assertEquals(42L, roundedEta(42))
        assertEquals(125L, roundedEta(124))
        assertEquals(125L, roundedEta(127))
        assertEquals(720L, roundedEta(701))
    }
}
