package app.softfog.tbdm.remote

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.softfog.tbdm.TbdmApp
import app.softfog.tbdm.log.AppLog

/**
 * Starts hosting after the device restarts, or after TBxDM is updated, when hosting was on
 * (spec 18-sessions.md, Hosting, D-107). Hosting off means this does nothing: there is no
 * separate "start at boot" setting.
 *
 * Android starts the app's process to deliver the broadcast, and TbdmApp.onCreate already starts
 * the service when hosting is on; the call here is the explicit one, made while Android's
 * boot-broadcast exemption for starting a foreground service applies. HostingService ignores a
 * second start.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val graph = (context.applicationContext as TbdmApp).graph
        if (!graph.peers.hosting.value) return
        val why = if (action == Intent.ACTION_BOOT_COMPLETED) "the device started" else "TBxDM was updated"
        AppLog.i("Remote") { "Hosting on: starting it because $why" }
        HostingService.start(context)
    }
}
