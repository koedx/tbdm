package app.softfog.tbdm.log

import java.io.File
import java.nio.file.Files
import java.time.Instant
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class LogCoreTest {
    private fun core(max: Long = 512L * 1024, dir: File = Files.createTempDirectory("log").toFile()) =
        LogCore(dir, max, now = { Instant.parse("2026-12-04T10:00:00.123Z") }, redact = { it.replace("SECRET", "REDACTED") }) to dir

    @Test fun writesUtcLinesAndRedacts() {
        val (c, dir) = core()
        c.log(LogLevel.Info, "Run", "token=SECRET started")
        assertEquals(listOf("2026-12-04T10:00:00.123Z I Run token=REDACTED started"), c.lines())
        dir.deleteRecursively()
    }

    @Test fun levelFiltersMessages() {
        val (c, dir) = core()
        c.level = LogLevel.Error
        c.log(LogLevel.Info, "A", "hidden")
        c.log(LogLevel.Error, "A", "shown")
        assertEquals(1, c.lines().size)
        c.level = LogLevel.Trace
        c.log(LogLevel.Trace, "A", "now visible")
        assertEquals(2, c.lines().size)
        dir.deleteRecursively()
    }

    @Test fun rollsOverAndStaysBounded() {
        val (c, dir) = core(max = 1000)
        repeat(200) { c.log(LogLevel.Info, "A", "line number $it with some padding to take room") }
        assertTrue("size ${c.sizeBytes()}", c.sizeBytes() < 3000)
        assertTrue(c.lines().last().contains("line number 199"))
        assertTrue(File(dir, "tbdm.log.1").exists())
        dir.deleteRecursively()
    }

    @Test fun stackTraceIsIndentedAndRedactedAndClearEmpties() {
        val (c, dir) = core()
        c.log(LogLevel.Error, "Crash", "boom", IllegalStateException("SECRET leaked"))
        val lines = c.lines()
        assertTrue(lines.first().contains("E Crash boom"))
        assertTrue(lines.drop(1).all { it.startsWith("    ") })
        assertTrue(lines.none { it.contains("SECRET") })
        c.clear()
        assertEquals(0, c.lines().size)
        dir.deleteRecursively()
    }

    @Test fun levelNamesRoundTrip() {
        assertEquals(LogLevel.Debug, LogLevel.of("Debug"))
        assertEquals(LogLevel.Info, LogLevel.of(null))
    }
}
