package app.softfog.tbdm.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class RetryTest {
    private val p = RetryPolicy()

    @Test fun `backoff doubles with jitter and stops at the cap`() {
        for (seed in 0..50) {
            val r = Random(seed)
            val waits = (1..7).map { p.waitMillis(it, random = r) }
            val bases = listOf(5_000L, 10_000, 20_000, 40_000, 60_000, 60_000, 60_000)
            waits.zip(bases).forEach { (w, b) -> assertTrue("$w for base $b", w in b / 2..b) }
        }
    }

    @Test fun `Retry-After wins, capped at 5 minutes`() {
        assertEquals(42_000L, p.waitMillis(1, retryAfterSeconds = 42))
        assertEquals(300_000L, p.waitMillis(1, retryAfterSeconds = 9_999))
    }

    @Test fun `a lower longest wait caps the backoff`() {
        assertTrue(RetryPolicy(maxWaitSeconds = 30).waitMillis(6) <= 30_000)
    }

    @Test fun `lazy rounds wait 15, 30, then 60 minutes`() {
        assertEquals(listOf(15L, 30, 60, 60), (1..4).map { p.lazyWaitMillis(it) / 60_000 })
    }

    @Test fun `progress is 8 MiB or a minute`() {
        assertTrue(madeProgress(8L * 1024 * 1024, 1))
        assertTrue(madeProgress(0, 60_000))
        assertFalse(madeProgress(1024, 5_000))
    }

    private var clock = 0L
    private fun book(rounds: Int = 3) = RetryBook({ RetryPolicy(lazyRounds = rounds) }, { clock })
    private val a = 1L to 1L
    private val b = 1L to 2L

    @Test fun `a skipped file waits for its timer`() {
        val book = book()
        assertTrue(book.eligible(a))
        book.skip(a, network = true, reason = "lost")
        assertFalse(book.eligible(a))
        clock += 15 * 60_000
        assertTrue(book.eligible(a))
    }

    @Test fun `another file making progress brings back network skips only`() {
        val book = book()
        book.skip(a, network = true, reason = "lost")
        book.skip(b, network = false, reason = "HTTP 503")
        assertTrue(book.recover(progress = true))
        assertTrue(book.eligible(a))
        assertTrue(book[a]!!.recoveryTry)
        assertFalse(book.eligible(b))
    }

    @Test fun `a file problem waits for its timer, even when others work`() {
        val book = book()
        book.skip(a, network = true, reason = "lost")
        book.markFileProblem(a)
        book.skip(a, network = true, reason = "lost again")
        assertFalse(book[a]!!.network)
        assertFalse(book.recover(progress = true))
        assertFalse(book.eligible(a))
    }

    @Test fun `rounds run out and the file needs attention`() {
        val book = book(rounds = 2)
        assertEquals(1, book.skip(a, true, "x")!!.round)
        assertEquals(2, book.skip(a, true, "x")!!.round)
        assertNull(book.skip(a, true, "x"))
        assertTrue(book.isEmpty)
    }

    @Test fun `two network failures in a row with no progress between suggest the network`() {
        val book = book()
        assertFalse(book.networkSuspect(except = b))
        book.skip(a, network = true, reason = "lost")
        assertTrue(book.networkSuspect(except = b))
        assertFalse("its own skip doesn't count", book.networkSuspect(except = a))
        clock += 1
        book.recover(progress = true)
        assertFalse("progress since the skip", book.networkSuspect(except = b))
    }

    @Test fun `a hold releases network skips and defer puts one back on its timer`() {
        val book = book()
        book.skip(a, network = true, reason = "lost")
        book.releaseHold()
        assertTrue(book.eligible(a))
        book.defer(a)
        assertFalse(book.eligible(a))
        assertEquals(1, book[a]!!.round)
        book.releaseAll()
        assertTrue(book.eligible(a))
    }
}
