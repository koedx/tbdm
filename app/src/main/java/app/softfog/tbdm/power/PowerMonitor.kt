package app.softfog.tbdm.power

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Process
import android.os.SystemClock
import app.softfog.tbdm.log.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit

/** A battery reading. Fields a device doesn't report are null (UNVERIFIED on the tablet and phone). */
data class BatteryReading(val percent: Int?, val chargeUah: Long?, val plugged: Boolean, val tempTenthsC: Int?)

/** The battery now, with Android's time to full while charging and the run's own time to empty (D-140); null where unknown. */
data class BatteryEstimate(val reading: BatteryReading, val toFullMs: Long?, val toEmptyMs: Long?)

/**
 * One download run's power record (spec 20-power.md): what it cost in battery and CPU, with the
 * mode and test switches it ran with, so runs can be compared (A/B).
 */
@Serializable
data class PowerRecord(
    val startedAt: String,
    val endedAt: String,
    val seconds: Long,
    val bytes: Long,
    val files: Int,
    val saver: Boolean,
    val batchWrites: Boolean,
    val calmScreenOff: Boolean,
    val hosting: Boolean,
    val screenOnSeconds: Long,
    val cpuMs: Long,
    val batteryStart: Int? = null,
    val batteryEnd: Int? = null,
    val chargeStartUah: Long? = null,
    val chargeEndUah: Long? = null,
    /** Charging at any point: the battery figures then say nothing. */
    val charging: Boolean,
    val tempStart: Int? = null,
    val tempEnd: Int? = null,
    val writes: Long,
    val notifications: Long,
    val uiUpdates: Long,
    /** The network at the start: Wi-Fi, mobile data, Bluetooth, Ethernet, VPN or other (D-101). */
    val network: String? = null,
    /** Saver or a test switch changed during the run: the mode shown is the one it started with. */
    val modeChanged: Boolean = false,
) {
    val bytesPerSecond: Long get() = if (seconds > 0) bytes / seconds else 0
    val gib: Double get() = bytes / GIB
    val mahUsed: Double? get() = if (chargeStartUah != null && chargeEndUah != null && chargeStartUah > chargeEndUah) (chargeStartUah - chargeEndUah) / 1000.0 else null
    val percentUsed: Int? get() = if (batteryStart != null && batteryEnd != null) batteryStart - batteryEnd else null
    /** The headline figure: battery per GiB downloaded (mAh when the device reports charge, else %). */
    val mahPerGib: Double? get() = mahUsed?.takeIf { gib >= MIN_GIB }?.div(gib)
    val percentPerGib: Double? get() = percentUsed?.takeIf { gib >= MIN_GIB && it >= 0 }?.div(gib)
    val cpuSecondsPerGib: Double? get() = if (gib >= MIN_GIB) cpuMs / 1000.0 / gib else null
    val screenOnShare: Int get() = if (seconds > 0) (screenOnSeconds * 100 / seconds).toInt() else 0

    /** "saver · batch · calm" style tags of the mode. */
    val modeLine: String
        get() = listOf(
            if (saver) "saver" else "normal",
            if (batchWrites) "1 MiB writes" else "small writes",
            if (calmScreenOff) "calm notification" else "notification 1/s",
        ).plus(listOfNotNull(network, if (hosting) "hosting" else null)).joinToString(" · ")

    companion object {
        const val GIB = 1024.0 * 1024 * 1024
        /** Below this the battery figures are mostly rounding: shown, but not per GiB. */
        const val MIN_GIB = 0.25
    }
}

/**
 * Measures a run (D-079): readings at start and end, screen-on time, process CPU time and the
 * counters in [Power]. Writes one log line every 10 minutes and a record at the end, kept in
 * `files/power/runs.jsonl` (newest 100).
 */
class PowerMonitor(private val context: Context, private val power: Power) {
    private val file = File(context.filesDir, "power/runs.jsonl")

    private var startedAt: Instant? = null
    private var startMs = 0L
    private var startCpu = 0L
    private var start: BatteryReading? = null
    private var charging = false
    private var screenOnMs = 0L
    private var screenSince = 0L
    private var hosting = false
    /** The mode the run started with (saver, batch writes, calm notification): the record reports this one (D-101). */
    private var mode = listOf(false, true, true)
    private var network: String? = null
    private var watch: Job? = null

    fun reading(): BatteryReading {
        val bm = context.getSystemService(BatteryManager::class.java)
        val sticky: Intent? = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val charge = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER).takeIf { it > 0 && it != Long.MIN_VALUE }
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }
        val plugged = (sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val temp = sticky?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)?.takeIf { it != Int.MIN_VALUE }
        return BatteryReading(pct, charge, plugged, temp)
    }

    /**
     * The battery now with what can be said about time (D-140): Android's own estimate to full while
     * charging (API 28+, when it has one), else, during a measured download run on battery, an
     * estimate to empty at the run's own drain. Android has no public estimate to empty.
     */
    @Synchronized
    fun estimate(): BatteryEstimate {
        val r = reading()
        val toFull = if (r.plugged && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            context.getSystemService(BatteryManager::class.java).computeChargeTimeRemaining().takeIf { it > 0 }
        } else null
        val s = start
        val toEmpty = if (!r.plugged && startedAt != null && s != null && !charging) {
            emptyInMs(s.chargeUah, r.chargeUah, s.percent, r.percent, SystemClock.elapsedRealtime() - startMs)
        } else null
        return BatteryEstimate(r, toFull, toEmpty)
    }

    @Synchronized
    fun begin(scope: CoroutineScope, hosting: Boolean) {
        power.counters.reset()
        startedAt = Instant.now()
        startMs = SystemClock.elapsedRealtime()
        startCpu = Process.getElapsedCpuTime()
        start = reading().also { charging = it.plugged }
        screenOnMs = 0
        screenSince = if (power.interactive.value) startMs else 0
        this.hosting = hosting
        mode = modeFlags()
        network = networkNow()
        AppLog.i("Power") { "Run starts: ${describe(start!!)}; ${modeNow()}" }
        watch = scope.launch {
            launch { power.interactive.collect { on -> screenChanged(on) } }
            while (true) {
                delay(INTERVAL_MS)
                val r = reading()
                if (r.plugged) charging = true
                AppLog.i("Power") { "During run: ${describe(r)}; ${progressLine()}" }
            }
        }
    }

    @Synchronized
    private fun screenChanged(on: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (on && screenSince == 0L) screenSince = now
        if (!on && screenSince != 0L) { screenOnMs += now - screenSince; screenSince = 0 }
    }

    /** Ends the measurement and keeps the record; null if no run was being measured. */
    @Synchronized
    fun end(files: Int): PowerRecord? {
        val began = startedAt ?: return null
        watch?.cancel(); watch = null
        val now = SystemClock.elapsedRealtime()
        if (screenSince != 0L) { screenOnMs += now - screenSince; screenSince = 0 }
        val end = reading()
        val s = start!!
        val c = power.counters
        val rec = PowerRecord(
            startedAt = began.truncatedTo(ChronoUnit.SECONDS).toString(),
            endedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
            seconds = (now - startMs) / 1000,
            bytes = c.bytes.get(), files = files,
            saver = mode[0], batchWrites = mode[1], calmScreenOff = mode[2], hosting = hosting,
            screenOnSeconds = screenOnMs / 1000, cpuMs = Process.getElapsedCpuTime() - startCpu,
            batteryStart = s.percent, batteryEnd = end.percent, chargeStartUah = s.chargeUah, chargeEndUah = end.chargeUah,
            charging = charging || end.plugged, tempStart = s.tempTenthsC, tempEnd = end.tempTenthsC,
            writes = c.writes.get(), notifications = c.notifications.get(), uiUpdates = c.uiUpdates.get(),
            network = network, modeChanged = modeFlags() != mode,
        )
        startedAt = null
        AppLog.i("Power") { "Run ends: ${summary(rec)}" }
        runCatching { append(rec) }.onFailure { e -> AppLog.e("Power", e) { "Couldn't keep the power record" } }
        return rec
    }

    /** Kept records, newest first. */
    fun records(): List<PowerRecord> = runCatching {
        if (!file.exists()) emptyList() else file.readLines().mapNotNull { l -> runCatching { JSON.decodeFromString(PowerRecord.serializer(), l) }.getOrNull() }.reversed()
    }.getOrDefault(emptyList())

    fun clear() { file.delete() }

    private fun append(rec: PowerRecord) {
        file.parentFile?.mkdirs()
        val lines = (if (file.exists()) file.readLines() else emptyList()) + JSON.encodeToString(PowerRecord.serializer(), rec)
        val tmp = File(file.path + ".tmp")
        tmp.writeText(lines.takeLast(KEEP).joinToString("\n", postfix = "\n"))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    private fun modeFlags() = listOf(power.saver.value, power.batchWrites.value, power.calmScreenOff.value)

    /** The active network's kind, for the record; null if none or unknown. */
    private fun networkNow(): String? = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return@runCatching null
        when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile data"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> "Bluetooth"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "other network"
        }
    }.getOrNull()

    private fun modeNow() = "saver=${power.saver.value} batchWrites=${power.batchWrites.value} calmScreenOff=${power.calmScreenOff.value} network=${network ?: "?"} hosting=$hosting"

    private fun progressLine(): String {
        val c = power.counters
        val cpu = Process.getElapsedCpuTime() - startCpu
        return "${c.bytes.get() / (1024 * 1024)} MiB, cpu ${cpu / 1000} s, ${c.writes.get()} writes, ${c.notifications.get()} notifications, ${c.uiUpdates.get()} UI updates"
    }

    companion object {
        private const val INTERVAL_MS = 10 * 60 * 1000L
        private const val KEEP = 100
        private val JSON = Json { ignoreUnknownKeys = true }

        /**
         * Time to empty at the drain seen since [elapsedMs] ago (D-140): from the charge counter
         * (µAh) when both readings have one, else from percent. Null under 10 minutes or without a
         * drop, when any figure would be noise.
         */
        fun emptyInMs(startUah: Long?, nowUah: Long?, startPct: Int?, nowPct: Int?, elapsedMs: Long): Long? {
            if (elapsedMs < 10 * 60 * 1000L) return null
            if (startUah != null && nowUah != null && startUah > nowUah) return (nowUah.toDouble() / (startUah - nowUah) * elapsedMs).toLong()
            if (startPct != null && nowPct != null && startPct > nowPct) return (nowPct.toDouble() / (startPct - nowPct) * elapsedMs).toLong()
            return null
        }

        /** "82%, charging, full in 40 min" / "64%, ≈ 5 h 10 min left at this rate". */
        fun estimateText(e: BatteryEstimate): String = buildString {
            append("${e.reading.percent ?: "?"}%")
            if (e.reading.plugged) append(", charging")
            e.toFullMs?.let { append(", full in ").append(app.softfog.tbdm.download.formatDuration(it / 1000)) }
            e.toEmptyMs?.let { append(", ≈ ").append(app.softfog.tbdm.download.formatDuration(it / 1000)).append(" left at this rate") }
        }

        fun describe(r: BatteryReading) = buildString {
            append("battery ${r.percent ?: "?"}%")
            r.chargeUah?.let { append(", ${it / 1000} mAh") }
            if (r.plugged) append(", charging")
            r.tempTenthsC?.let { append(", ${it / 10.0} °C") }
        }

        /** One line for the log and for Copy: everything needed to compare runs. */
        fun summary(r: PowerRecord) = buildString {
            append("${r.startedAt} ${r.modeLine}; ${r.files} file(s), ${"%.2f".format(r.gib)} GiB in ${r.seconds} s (${"%.2f".format(r.bytesPerSecond / 1048576.0)} MiB/s)")
            append("; battery ${r.batteryStart ?: "?"}→${r.batteryEnd ?: "?"}%")
            r.mahUsed?.let { append(", ${"%.0f".format(it)} mAh") }
            r.mahPerGib?.let { append(" (${"%.0f".format(it)} mAh/GiB)") } ?: r.percentPerGib?.let { append(" (${"%.1f".format(it)} %/GiB)") }
            append("; cpu ${r.cpuMs / 1000} s")
            r.cpuSecondsPerGib?.let { append(" (${"%.0f".format(it)} s/GiB)") }
            append("; screen on ${r.screenOnShare}%; ${r.writes} writes, ${r.notifications} notifications, ${r.uiUpdates} UI updates")
            if (r.modeChanged) append("; MODE CHANGED during the run (shown: the mode at the start)")
            if (r.charging) append("; CHARGING (battery figures not comparable)")
        }
    }
}
