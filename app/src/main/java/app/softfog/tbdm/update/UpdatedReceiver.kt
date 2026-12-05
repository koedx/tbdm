package app.softfog.tbdm.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import app.softfog.tbdm.AppInfo
import app.softfog.tbdm.MainActivity
import app.softfog.tbdm.R
import app.softfog.tbdm.log.AppLog

/**
 * After the in-app updater replaces the app, Android stops it and doesn't reopen it, and an app
 * may not open its own screen from the background. This receiver runs in the new version and
 * posts a notification that opens the app (D-046). It only speaks after an update the app started
 * itself, never after an install through adb or apkdelta.
 */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = consumePending(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        AppLog.i("Updated") {
            "Package replaced, now ${AppInfo.APP_VERSION}; started by the in-app updater: $pending; notifications enabled: ${manager.areNotificationsEnabled()}; " +
                "updates channel importance: ${manager.getNotificationChannel(CHANNEL)?.importance ?: "not created yet"}"
        }
        if (!pending) return
        manager.cancel(UpdateNotifier.ID) // the progress notification outlived the old process
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Updates", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        manager.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("TBxDM updated to ${AppInfo.APP_VERSION}")
                .setContentText("Tap to open it. Paused downloads resume with Resume.")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
        AppLog.i("Updated") { "Posted the updated notification" }
    }

    companion object {
        private const val CHANNEL = "updates"
        private const val NOTIFICATION_ID = 3
        private const val PREFS = "updater"
        private const val KEY = "pending"

        /** Remembered just before an update is committed, so the new version knows the app started it. */
        fun markPending(context: Context) {
            AppLog.i("Update") { "Marked pending: the next version will post the updated notification" }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, true).commit()
        }

        fun clearPending(context: Context) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).commit()
        }

        private fun consumePending(context: Context): Boolean {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val pending = prefs.getBoolean(KEY, false)
            if (pending) prefs.edit().remove(KEY).commit()
            return pending
        }
    }
}
