package app.softfog.tbdm.log

import java.io.File
import java.io.FileWriter
import java.io.IOException
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import java.time.temporal.ChronoUnit

/** How much the diagnostic log records. Each level includes the ones before it. */
enum class LogLevel(val tag: Char, val label: String) {
    Error('E', "Errors"), Info('I', "Info"), Debug('D', "Debug"), Trace('T', "Trace");

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: Info
    }
}

/**
 * The diagnostic log (spec 13-diagnostics.md): one plain text file, `tbdm.log`, that rolls over to
 * `tbdm.log.1` at [maxBytes], so it never takes more than about twice that. Lines are
 * `UTC-time Z, level letter, tag, message`; [redact] cleans every message before it is written.
 * Pure Java file code, so it runs in the JVM tests.
 */
class LogCore(
    private val dir: File,
    private val maxBytes: Long = 512L * 1024,
    private val now: () -> Instant = { Instant.now() },
    private val redact: (String) -> String = { it },
) {
    @Volatile var level: LogLevel = LogLevel.Info

    private val current get() = File(dir, "tbdm.log")
    private val previous get() = File(dir, "tbdm.log.1")

    fun enabled(l: LogLevel) = l.ordinal <= level.ordinal

    @Synchronized
    fun log(l: LogLevel, tag: String, message: String, error: Throwable? = null) {
        if (!enabled(l)) return
        val sb = StringBuilder()
            .append(now().truncatedTo(ChronoUnit.MILLIS)).append(' ').append(l.tag).append(' ')
            .append(tag).append(' ').append(redact(message).replace('\n', ' '))
        if (error != null) {
            val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
            sb.append('\n').append(redact(trace).trimEnd().lines().joinToString("\n") { "    $it" })
        }
        sb.append('\n')
        try {
            dir.mkdirs()
            if (current.length() > maxBytes) {
                previous.delete()
                current.renameTo(previous)
            }
            FileWriter(current, true).use { it.write(sb.toString()) }
        } catch (_: IOException) {
            // A full disk must never take the app down for the sake of its log.
        }
    }

    /** All lines, oldest first (the rolled-over file, then the current one). */
    @Synchronized
    fun lines(): List<String> = buildList {
        if (previous.isFile) addAll(previous.readLines())
        if (current.isFile) addAll(current.readLines())
    }

    @Synchronized
    fun clear() { previous.delete(); current.delete() }

    @Synchronized
    fun sizeBytes(): Long = (if (previous.isFile) previous.length() else 0) + (if (current.isFile) current.length() else 0)
}
