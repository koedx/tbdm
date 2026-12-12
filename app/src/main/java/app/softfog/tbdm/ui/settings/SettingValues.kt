package app.softfog.tbdm.ui.settings

import app.softfog.tbdm.download.RateLimiter
import app.softfog.tbdm.download.RetryPolicy
import app.softfog.tbdm.log.LogLevel

/**
 * Session settings as text, for the session protocol (D-109): the host sends each remote setting's
 * value in its `info` frame and takes a change as one `setting` request. Parsing accepts only the
 * values the host's own screen offers, so a remote device can't set anything the host couldn't.
 */
object SettingValues {
    fun onOff(on: Boolean) = if (on) "on" else "off"

    fun parseOnOff(text: String?): Boolean? = when (text) {
        "on" -> true
        "off" -> false
        else -> null
    }

    fun speed(bytesPerSecond: Long) = bytesPerSecond.toString()

    fun parseSpeed(text: String?): Long? = text?.toLongOrNull()?.takeIf { it in RateLimiter.CHOICES }

    fun retries(p: RetryPolicy) = "${p.retries},${p.maxWaitSeconds},${p.lazyRounds}"

    fun parseRetries(text: String?): RetryPolicy? {
        val n = text?.split(',')?.map { it.trim().toIntOrNull() ?: return null } ?: return null
        if (n.size != 3) return null
        val p = RetryPolicy(n[0], n[1], n[2])
        return p.takeIf { it.retries in RetryPolicy.RETRY_CHOICES && it.maxWaitSeconds in RetryPolicy.WAIT_CHOICES && it.lazyRounds in RetryPolicy.ROUND_CHOICES }
    }

    fun logLevel(l: LogLevel) = l.name

    fun parseLogLevel(text: String?): LogLevel? = LogLevel.entries.firstOrNull { it.name == text }
}
