package app.softfog.tbdm.power

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

/**
 * Battery use while downloading (spec 20-power.md, D-093..D-096): the battery saver switch, the
 * test switches for A/B runs, whether the screen is on, and the counters a run's power record
 * reports. Everything here is cheap to read on every network read.
 */
class Power(context: Context) {
    private val prefs = context.getSharedPreferences("power", Context.MODE_PRIVATE)

    private val _saver = MutableStateFlow(prefs.getBoolean(KEY_SAVER, false))
    /** Battery saver (header battery icon): calmer updates for set-and-forget runs. */
    val saver: StateFlow<Boolean> = _saver.asStateFlow()
    fun setSaver(on: Boolean) { prefs.edit().putBoolean(KEY_SAVER, on).apply(); _saver.value = on }

    private val _batchWrites = MutableStateFlow(prefs.getBoolean(KEY_BATCH, true))
    /** Test switch (Diagnostics → Power): write 1 MiB at a time (on) or each network read as it comes (off, the old way). */
    val batchWrites: StateFlow<Boolean> = _batchWrites.asStateFlow()
    fun setBatchWrites(on: Boolean) { prefs.edit().putBoolean(KEY_BATCH, on).apply(); _batchWrites.value = on }

    private val _calmScreenOff = MutableStateFlow(prefs.getBoolean(KEY_CALM, true))
    /** Test switch: with the screen off, update the notification every 15 s (on) or every second (off, the old way). */
    val calmScreenOff: StateFlow<Boolean> = _calmScreenOff.asStateFlow()
    fun setCalmScreenOff(on: Boolean) { prefs.edit().putBoolean(KEY_CALM, on).apply(); _calmScreenOff.value = on }

    private val _wifiLock = MutableStateFlow(prefs.getBoolean(KEY_WIFI, true))
    /**
     * Test switch: hold a Wi-Fi lock during runs (D-101), so Wi-Fi stays at full speed with the
     * screen off instead of dropping into power save; a faster run lets the device sleep sooner.
     */
    val wifiLock: StateFlow<Boolean> = _wifiLock.asStateFlow()
    fun setWifiLock(on: Boolean) { prefs.edit().putBoolean(KEY_WIFI, on).apply(); _wifiLock.value = on }

    private val _interactive = MutableStateFlow(context.getSystemService(PowerManager::class.java).isInteractive)
    /** The screen is on (interactive). Updated by the system's screen on/off broadcasts. */
    val interactive: StateFlow<Boolean> = _interactive.asStateFlow()

    init {
        // Screen on/off broadcasts reach only receivers registered at run time (not the manifest).
        // System broadcasts still arrive with NOT_EXPORTED (required for receivers on API 34+).
        ContextCompat.registerReceiver(context, object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                _interactive.value = intent.action == Intent.ACTION_SCREEN_ON
            }
        }, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF) }, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /** Bytes written per disk write: 1 MiB when batching, else one network read (at most 64 KiB). */
    fun writeChunk(): Int = if (_batchWrites.value) BATCH_BYTES else 0

    /** How often the in-app progress (RunState) may change. The notification has its own pace. */
    fun uiIntervalNs(): Long = when {
        _interactive.value && !_saver.value -> 250_000_000L
        _interactive.value -> 1_000_000_000L
        _saver.value -> 30_000_000_000L
        _calmScreenOff.value -> 5_000_000_000L
        else -> 250_000_000L
    }

    /** How often the download notification is redrawn. */
    fun notificationIntervalMs(): Long = when {
        _interactive.value && !_saver.value -> 1_000L
        _interactive.value -> 5_000L
        _saver.value -> 60_000L
        _calmScreenOff.value -> 15_000L
        else -> 1_000L
    }

    /** Counters for the current run's power record; reset when a run starts. */
    val counters = Counters()

    class Counters {
        val bytes = AtomicLong()
        val writes = AtomicLong()
        val notifications = AtomicLong()
        val uiUpdates = AtomicLong()
        fun reset() { bytes.set(0); writes.set(0); notifications.set(0); uiUpdates.set(0) }
    }

    companion object {
        const val BATCH_BYTES = 1024 * 1024
        private const val KEY_SAVER = "saver"
        private const val KEY_BATCH = "batch_writes"
        private const val KEY_CALM = "calm_screen_off"
        private const val KEY_WIFI = "wifi_lock"
    }
}
