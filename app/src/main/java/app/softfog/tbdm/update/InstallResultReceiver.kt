package app.softfog.tbdm.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import app.softfog.tbdm.TbdmApp

/** Receives the PackageInstaller's answer: show Android's confirmation, or report a failure. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val updater = (context.applicationContext as TbdmApp).graph.updater
        if (intent.action == ACTION_CANCEL) { updater.cancel(); return }
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    updater.confirmation(confirm)
                    context.startActivity(confirm)
                }
                else updater.installFailed("Android asked for confirmation but gave no screen to show")
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // the app is replaced and restarts
            PackageInstaller.STATUS_FAILURE_ABORTED -> updater.installFailed("Update declined; nothing was changed.")
            else -> updater.installFailed("Android couldn't install the update (code $status): ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "no reason given"}")
        }
    }

    companion object {
        const val ACTION_CANCEL = "app.softfog.tbdm.UPDATE_CANCEL"
    }
}
