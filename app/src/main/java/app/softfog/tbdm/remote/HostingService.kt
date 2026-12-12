package app.softfog.tbdm.remote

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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Keeps the session hosted while the app is in the background (spec 18-sessions.md, Hosting):
 * a `connectedDevice` foreground service with the listener and a partial wake lock, so the phone
 * still answers with its screen off. Its notification says the port and who is attached.
 */
class HostingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wake: PowerManager.WakeLock? = null
    private var wakeWatch: kotlinx.coroutines.Job? = null
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val graph = (application as TbdmApp).graph
        if (intent?.action == ACTION_STOP) {
            graph.peers.setHosting(false)
            AppLog.i("Remote") { "Hosting turned off from the notification" }
            stopSelf()
            return START_NOT_STICKY
        }
        createChannels(this)
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, ongoing(graph.peers.port.value, emptyList(), null), type)
        if (wake == null) {
            wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tbdm:hosting").apply {
                setReferenceCounted(false)
            }
        }
        // Hosting keeps the CPU awake so the phone answers with its screen off. In battery saver it
        // does so only while a device is attached; an idle host lets the CPU sleep and relies on an
        // incoming connection waking it (D-096, UNVERIFIED).
        if (wakeWatch == null) wakeWatch = scope.launch {
            combine(graph.host.attached, graph.power.saver) { a, saver -> !saver || a.isNotEmpty() }.distinctUntilChanged().collect { hold ->
                val w = wake ?: return@collect
                if (hold && !w.isHeld) w.acquire() else if (!hold && w.isHeld) w.release()
                AppLog.i("Remote") { if (hold) "Hosting holds the CPU awake" else "Battery saver: idle hosting lets the CPU sleep" }
            }
        }
        // A second start (the app and the boot receiver both ask) keeps the one listener and
        // notification watcher already running.
        if (started) return START_STICKY
        started = true
        val host = graph.host
        host.onAttach = { d -> notifyAttach("${d.name} attached", "From ${d.ip}") }
        host.onPairRequest = { r -> notifyAttach("${r.name} asks to pair", "Code ${Pairing.spaced(r.code)}. Open TBxDM to accept or deny.", pairing = true) }
        host.start(graph.peers.port.value)
        scope.launch {
            combine(host.attached, host.problem) { a, p -> a to p }.collect { (a, p) ->
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, ongoing(graph.peers.port.value, a, p))
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        (application as TbdmApp).graph.host.stop()
        wake?.let { if (it.isHeld) it.release() }
        wake = null
        scope.cancel()
        super.onDestroy()
    }

    private fun ongoing(port: Int, attached: List<AttachedDevice>, problem: String?): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 3, Intent(this, HostingService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val text = when {
            problem != null -> problem
            attached.isEmpty() -> "No one attached"
            else -> attached.joinToString(", ") { it.name } + " attached"
        }
        return NotificationCompat.Builder(this, CHANNEL_HOSTING)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentTitle("Hosting on port $port")
            .setContentText(text)
            .setContentIntent(open)
            .addAction(0, "Stop hosting", stop)
            .build()
    }

    private fun notifyAttach(title: String, text: String, pairing: Boolean = false) {
        val open = PendingIntent.getActivity(this, 4, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, CHANNEL_CONNECT)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(open)
            .setPriority(if (pairing) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching { getSystemService(NotificationManager::class.java).notify(if (pairing) PAIR_ID else ATTACH_ID, n) }
    }

    companion object {
        private const val CHANNEL_HOSTING = "hosting"
        private const val CHANNEL_CONNECT = "remote_connections"
        private const val NOTIFICATION_ID = 10
        private const val ATTACH_ID = 11
        private const val PAIR_ID = 12
        private const val ACTION_STOP = "app.softfog.tbdm.STOP_HOSTING"

        fun createChannels(context: Context) {
            val m = context.getSystemService(NotificationManager::class.java)
            m.createNotificationChannel(NotificationChannel(CHANNEL_HOSTING, "Hosting", NotificationManager.IMPORTANCE_LOW))
            m.createNotificationChannel(NotificationChannel(CHANNEL_CONNECT, "Remote connections", NotificationManager.IMPORTANCE_HIGH))
        }

        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, HostingService::class.java)) }
                .onFailure { e -> AppLog.e("Remote", e) { "Couldn't start hosting: ${e.message}" } }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, HostingService::class.java))
        }
    }
}
