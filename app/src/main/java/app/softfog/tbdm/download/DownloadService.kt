package app.softfog.tbdm.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.softfog.tbdm.MainActivity
import app.softfog.tbdm.R
import app.softfog.tbdm.TbdmApp
import app.softfog.tbdm.log.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

/**
 * Keeps downloads running with the screen off or the app in the background: a foreground
 * service of type dataSync with an ongoing notification showing file i/N, %, speed and ETA
 * (spec 08-downloads.md, Engine). Pause ends the current write cleanly; the partial resumes.
 */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var run: Job? = null
    private var watcher: Job? = null
    private var lastScreen: Boolean? = null
    private var lastSaver: Boolean? = null
    private var lastWaiting: Waiting? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        AppLog.i("Service") { "onStartCommand action=${intent?.action ?: "start"} runActive=${run?.isActive == true}" }
        if (intent?.action == ACTION_RETRY_NOW) {
            (application as TbdmApp).graph.downloads.retryNow()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_PAUSE) {
            // A pause by the user (button, notification) is respected: it cancels any resume an
            // update had planned. Only the update's own pause resumes by itself (D-061).
            if (!intent.getBooleanExtra(EXTRA_FOR_UPDATE, false)) (application as TbdmApp).busyHook.userPaused()
            if (run?.isActive == true) run?.cancel() else stopSelf()
            return START_NOT_STICKY
        }
        if (run?.isActive == true) return START_NOT_STICKY
        createChannel()
        getSystemService(NotificationManager::class.java).cancel(SUMMARY_ID)   // a finished-run summary, if shown
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(null), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

        val graph = (application as TbdmApp).graph
        val power = graph.power
        watcher = scope.launch {
            var last = 0L
            // Each redraw costs the system work even with the screen off: once a second while the
            // screen is on, every 15 s with it off, once a minute in battery saver (D-094). The
            // screen coming on, or the saver changing, redraws at once.
            combine(graph.downloads.state, power.interactive, power.saver) { s, on, saver -> Triple(s, on, saver) }.collect { (s, on, saver) ->
                val t = System.currentTimeMillis()
                // A wait starting or ending shows at once (D-104).
                val changed = on != lastScreen || saver != lastSaver || s.waiting != lastWaiting
                lastScreen = on; lastSaver = saver; lastWaiting = s.waiting
                if (changed || t - last >= power.notificationIntervalMs() || !s.running) {
                    last = t
                    power.counters.notifications.incrementAndGet()
                    getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(s))
                }
            }
        }
        // The CPU may sleep with the screen off even with a foreground service; hold it awake
        // only while files are moving.
        val wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tbdm:download")
        wake.setReferenceCounted(false)
        wake.acquire(WAKE_TIMEOUT_MS)
        // Long waits (offline, skipped files, a hold) let the CPU sleep; Android's network callback
        // and the wait's timer wake the run again, and the lock is taken back (D-104).
        val wakeWatch = scope.launch {
            graph.downloads.state.collect { s ->
                val sleep = s.waiting?.long == true
                if (sleep && wake.isHeld) { wake.release(); AppLog.i("Service") { "Waiting (${s.waiting?.kind}): wake lock released" } }
                else if (!sleep && s.running && !wake.isHeld) { wake.acquire(WAKE_TIMEOUT_MS); AppLog.i("Service") { "Wake lock taken again" } }
            }
        }
        // The run's power record (D-095): battery, CPU and screen time, with the mode it ran in.
        graph.powerMonitor.begin(scope, hosting = graph.peers.hosting.value)
        run = scope.launch {
            try {
                val profile = graph.profiles.current()
                if (profile == null) {
                    AppLog.e("Service") { "No active profile; stopping" }
                    stopSelf()
                    return@launch
                }
                val startDefault = graph.profiles.destination.first()
                AppLog.i("Service") { "Run starting, default destination $startDefault" }
                // Read before each file, so a new default applies from the next file (D-069).
                graph.downloads.run(graph.library(profile)) { File(graph.profiles.destination.first()) }
            } finally {
                AppLog.i("Service") { "Run ended: ${graph.downloads.state.value.message}" }
                graph.powerMonitor.end(graph.downloads.state.value.finished)
                wakeWatch.cancel()
                if (wake.isHeld) wake.release()
                watcher?.cancel()
                // Paused: keep the same notification (detach it from the service) and switch it to
                // Resume in place. Finished: remove it and post the summary.
                val paused = graph.downloads.state.value.paused
                ServiceCompat.stopForeground(this@DownloadService, if (paused) ServiceCompat.STOP_FOREGROUND_DETACH else ServiceCompat.STOP_FOREGROUND_REMOVE)
                val s = graph.downloads.state.value
                if (s.paused) showPaused(s) else showSummary(s)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    /** Android 15+: dataSync services get about 6 hours a day; stop cleanly when told to. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        run?.cancel()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
    }

    private fun notification(s: RunState?): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val pause = PendingIntent.getService(this, 1, Intent(this, DownloadService::class.java).setAction(ACTION_PAUSE), PendingIntent.FLAG_IMMUTABLE)
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(open)
            .addAction(0, "Pause", pause)
        // A wait is never silent (D-104): the notification says what the run waits for, and offers Retry now.
        s?.waiting?.let { w ->
            val retryNow = PendingIntent.getService(this, 3, Intent(this, DownloadService::class.java).setAction(ACTION_RETRY_NOW), PendingIntent.FLAG_IMMUTABLE)
            val title = when (w.kind) {
                Waiting.Kind.Offline -> "Waiting for a connection"
                Waiting.Kind.Retry -> "Retrying" + (s.current?.let { " · file ${s.index}/${s.count}" } ?: "")
                Waiting.Kind.Hold -> "Connection trouble · waiting"
                Waiting.Kind.Lazy -> "Waiting to retry skipped files"
            }
            val until = w.untilEpochMillis?.takeIf { w.kind != Waiting.Kind.Retry }?.let { " (at " + java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(it)) + ")" } ?: ""
            b.setContentTitle(title).setContentText(w.text + until).setStyle(NotificationCompat.BigTextStyle().bigText(w.text + until))
            if (s.current != null && w.kind == Waiting.Kind.Retry) b.setProgress(1000, (s.fraction * 1000).toInt(), false)
            if (w.kind != Waiting.Kind.Offline) b.addAction(0, "Retry now", retryNow)
            return b.build()
        }
        if (s?.current == null) return b.setContentTitle("TBxDM").setContentText(s?.message ?: "Starting downloads").setProgress(0, 0, true).build()
        val name = s.current.path.substringAfterLast('/')
        // Never silent: in battery saver the notification says so, and how often it updates (D-096).
        val saver = (application as TbdmApp).graph.power.saver.value
        val saverNote = if (saver) "Battery saver: updates every minute with the screen off" else null
        // Collapsed: title carries file i/N and %; text carries speed and time left. Expanded: the name and sizes too.
        return b.setContentTitle("File ${s.index}/${s.count} · ${(s.fraction * 100).toInt()}%" + if (saver) " · saver" else "")
            .setContentText(speedEtaLine(s))
            .setSubText(name)
            .setStyle(NotificationCompat.BigTextStyle().bigText(listOfNotNull(name, speedEtaLine(s), "${formatBytes(s.done)} of ${formatBytes(s.total)}", saverNote).joinToString("\n")))
            .setProgress(1000, (s.fraction * 1000).toInt(), false)
            .build()
    }

    /**
     * After Pause the download notification itself turns into this, in place (same id): progress
     * kept, Pause becomes Resume. Resume starts the service, which takes the same notification back.
     */
    private fun showPaused(s: RunState) {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val resume = PendingIntent.getForegroundService(this, 2, Intent(this, DownloadService::class.java), PendingIntent.FLAG_IMMUTABLE)
        val name = s.current?.path?.substringAfterLast('/') ?: "Downloads"
        getSystemService(NotificationManager::class.java).notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("Paused · file ${s.index}/${s.count} · ${(s.fraction * 100).toInt()}%")
                .setContentText("$name · resumes where it stopped")
                .setSubText(name)
                .setProgress(1000, (s.fraction * 1000).toInt(), false)
                .setShowWhen(false)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .addAction(0, "Resume", resume)
                .build(),
        )
    }

    private fun showSummary(s: RunState) {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        getSystemService(NotificationManager::class.java).notify(
            SUMMARY_ID,
            NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("TBxDM downloads")
                .setContentText(s.message ?: "Finished")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val NOTIFICATION_ID = 1
        private const val SUMMARY_ID = 2
        private const val ACTION_PAUSE = "app.softfog.tbdm.PAUSE"
        private const val ACTION_RETRY_NOW = "app.softfog.tbdm.RETRY_NOW"
        private const val EXTRA_FOR_UPDATE = "for_update"
        /** Upper bound in case a run never ends; a run releases it as soon as it stops. */
        private const val WAKE_TIMEOUT_MS = 12 * 60 * 60 * 1000L

        fun start(context: Context) = ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))

        /** [forUpdate]: the updater's pause (resumes by itself); otherwise the user's (stays paused, D-061). */
        fun pause(context: Context, forUpdate: Boolean = false) {
            context.startService(Intent(context, DownloadService::class.java).setAction(ACTION_PAUSE).putExtra(EXTRA_FOR_UPDATE, forUpdate))
        }
    }
}

/** "1.2 MiB/s · 3 min left": the notification's text line (the title carries file i/N and %). */
fun speedEtaLine(s: RunState): String {
    val speed = if (s.bytesPerSecond > 0) "${formatBytes(s.bytesPerSecond)}/s" else "measuring speed"
    val eta = s.etaSeconds?.let { formatDuration(it) + " left" } ?: "time left unknown"
    return "$speed · $eta"
}

/** "42% · 1.2 MiB/s · 3 min left": shared by the notification and the queue screen. */
fun progressLine(s: RunState): String {
    val pct = (s.fraction * 100).toInt()
    val speed = if (s.bytesPerSecond > 0) "${formatBytes(s.bytesPerSecond)}/s" else "measuring speed"
    val eta = s.etaSeconds?.let { formatDuration(it) + " left" } ?: "time left unknown"
    return "$pct% · ${formatBytes(s.done)} of ${formatBytes(s.total)} · $speed · $eta"
}

fun formatDuration(seconds: Long): String = when {
    seconds < 60 -> "${seconds}s"
    seconds < 3600 -> "${seconds / 60} min"
    else -> "${seconds / 3600} h ${(seconds % 3600) / 60} min"
}
