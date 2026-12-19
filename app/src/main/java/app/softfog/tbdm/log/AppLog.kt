package app.softfog.tbdm.log

import android.content.Context
import app.softfog.tbdm.AppInfo
import app.softfog.tbdm.api.Redact
import java.io.File

/**
 * The app's one diagnostic log (D-049). Call `AppLog.i("Tag") { "message" }`; the message is only
 * built when the level is on. Kept in app-private storage, never backed up, secrets redacted.
 */
object AppLog {
    private var core: LogCore? = null
    private var prefs: android.content.SharedPreferences? = null

    fun init(context: Context) {
        val app = context.applicationContext
        prefs = app.getSharedPreferences("diagnostics", Context.MODE_PRIVATE)
        core = LogCore(File(app.filesDir, "logs"), redact = Redact::text).also { it.level = LogLevel.of(prefs?.getString("level", null)) }
        i("App") { "Started ${AppInfo.HUD}, log level ${level.label}" }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            core?.log(LogLevel.Error, "Crash", "Uncaught exception on thread ${t.name}", e)
            previous?.uncaughtException(t, e)
        }
    }

    var level: LogLevel
        get() = core?.level ?: LogLevel.Info
        set(v) {
            core?.level = v
            prefs?.edit()?.putString("level", v.name)?.apply()
            i("App") { "Log level set to ${v.label}" }
        }

    fun e(tag: String, error: Throwable? = null, msg: () -> String) = write(LogLevel.Error, tag, error, msg)
    fun i(tag: String, msg: () -> String) = write(LogLevel.Info, tag, null, msg)
    fun d(tag: String, msg: () -> String) = write(LogLevel.Debug, tag, null, msg)
    fun t(tag: String, msg: () -> String) = write(LogLevel.Trace, tag, null, msg)

    private fun write(l: LogLevel, tag: String, error: Throwable?, msg: () -> String) {
        val c = core ?: return
        if (c.enabled(l)) c.log(l, tag, msg(), error)
    }

    fun lines(): List<String> = core?.lines() ?: emptyList()
    fun clear() { core?.clear() }
    fun sizeBytes(): Long = core?.sizeBytes() ?: 0
}

/**
 * [runCatching] for coroutines (D-140): a cancellation is passed on, not caught as a failure. A
 * flow's `mapLatest` cancels its previous block when a newer value arrives; caught by plain
 * `runCatching`, that showed up in the log as "E … Child of the scoped flow was cancelled".
 */
inline fun <T> catchingFailures(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e)
}
