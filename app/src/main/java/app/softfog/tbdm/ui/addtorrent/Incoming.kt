package app.softfog.tbdm.ui.addtorrent

import android.content.Intent
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A magnet link or `.torrent` file that another app opened or shared to TBxDM (D-097), waiting for
 * the Library screen to open the Add sheet with it. Only the text and the content URI are kept:
 * the file is read by the screen, with the activity's grant to read it.
 */
data class IncomingTorrent(val text: String?, val uri: Uri?)

object Incoming {
    private val _pending = MutableStateFlow<IncomingTorrent?>(null)
    val pending: StateFlow<IncomingTorrent?> = _pending.asStateFlow()

    /** Takes what the intent carries, if it is for adding a torrent. Returns whether it was. */
    fun offer(intent: Intent?): Boolean {
        intent ?: return false
        val item = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.let { d ->
                if (d.scheme.equals("magnet", true)) IncomingTorrent(d.toString(), null) else IncomingTorrent(null, d)
            }
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                @Suppress("DEPRECATION")
                val stream = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
                if (text.isNullOrBlank() && stream == null) null else IncomingTorrent(text, stream)
            }
            else -> null
        } ?: return false
        _pending.value = item
        return true
    }

    /** The drawer's Add torrent (D-126): an empty Add sheet on the Library's TorBox tab. */
    fun openBlank() { _pending.value = IncomingTorrent(null, null) }

    fun take(): IncomingTorrent? = _pending.value.also { _pending.value = null }
}
