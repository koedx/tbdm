package app.softfog.tbdm.download

import org.junit.Assert.assertEquals
import org.junit.Test

class RateLimiterTest {
    private var t = 0L
    private val r = RateLimiter { t }

    @Test fun noLimitNeverWaits() {
        assertEquals(0, r.waitNanos(1 shl 20, 0))
    }

    @Test fun waitsSoAverageMatchesLimit() {
        // 1 MiB/s, 64 KiB read instantly: should wait 1/16 s.
        assertEquals(62_500_000L, r.waitNanos(64 shl 10, 1L shl 20))
        t += 62_500_000L
        assertEquals(62_500_000L, r.waitNanos(64 shl 10, 1L shl 20))
    }

    @Test fun slowReadsDoNotWait() {
        r.waitNanos(1, 1000)
        t += 500_000_000L
        assertEquals(0, r.waitNanos(100, 1000))
    }

    @Test fun limitChangeAppliesAtOnceWithoutCatchUp() {
        r.waitNanos(64 shl 10, 64L shl 10) // 1 s due
        t += 1_000_000_000L
        assertEquals(500_000_000L, r.waitNanos(64 shl 10, 128L shl 10))
    }

    @Test fun longPauseStartsAFreshWindow() {
        r.waitNanos(1000, 1000)
        t += 10_000_000_000L
        assertEquals(1_000_000_000L, r.waitNanos(1000, 1000))
    }
}
