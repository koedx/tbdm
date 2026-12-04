package app.softfog.tbdm.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.app.NotificationCompat
import app.softfog.tbdm.MainActivity
import app.softfog.tbdm.R
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.download.formatDuration

/**
 * The update's own notification in the shade (D-048): it follows an install the user started from
 * planning, through the download (progress, speed, time left, Cancel), the permission request and
 * Android's confirmation, to a failure. A successful update ends it: the new version replaces it
 * with the "updated" notification (D-046). Checks never show one.
 */
class UpdateNotifier(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    /** Android's confirmation screen for the committed install, kept so the notification can reopen it. */
    @Volatile private var confirm: Intent? = null

    fun confirmation(intent: Intent?) { confirm = intent }

    fun show(state: UpdateState) {
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Update progress", NotificationManager.IMPORTANCE_LOW))
        val b = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openApp())
        val n = when (state) {
            is UpdateState.Downloading -> {
                val pct = if (state.total > 0) (state.done * 100 / state.total).toInt() else 0
                val line = (if (state.bytesPerSecond > 0) "${formatBytes(state.bytesPerSecond)}/s" else "measuring speed") +
                    " · " + (state.etaSeconds?.let { formatDuration(it) + " left" } ?: "time left unknown")
                b.setContentTitle("Updating TBxDM · $pct%")
                    .setContentText(line)
                    .setStyle(NotificationCompat.BigTextStyle().bigText("${state.note}\n$line\n${formatBytes(state.done)} of ${formatBytes(state.total)} to fetch"))
                    .setProgress(1000, if (state.total > 0) (state.done * 1000 / state.total).toInt() else 0, state.total <= 0)
                    .setOngoing(true)
                    .addAction(0, "Cancel", broadcast(InstallResultReceiver.ACTION_CANCEL, 1))
                    .build()
            }
            UpdateState.Installing -> b.setContentTitle("TBxDM update ready")
                .setContentText("Tap to confirm in Android; the app then restarts.")
                .setContentIntent(confirm?.let { activity(it, 2) } ?: openApp())
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            UpdateState.NeedsInstallPermission -> b.setContentTitle("Android needs your OK to update TBxDM")
                .setContentText("Tap, turn on \"Allow from this source\", press back, then tap Update again.")
                .setContentIntent(activity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")), 3))
                .setAutoCancel(true)
                .build()
            is UpdateState.Failed -> b.setContentTitle("TBxDM update didn't finish")
                .setContentText(state.message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(state.message))
                .setAutoCancel(true)
                .build()
            else -> { clear(); return }
        }
        manager.notify(ID, n)
    }

    fun clear() { manager.cancel(ID) }

    private fun openApp() = activity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), 0)

    private fun activity(intent: Intent, code: Int) =
        PendingIntent.getActivity(context, code, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun broadcast(action: String, code: Int) = PendingIntent.getBroadcast(
        context, code, Intent(context, InstallResultReceiver::class.java).setAction(action).setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val ID = 4
        private const val CHANNEL = "update_progress"
    }
}
