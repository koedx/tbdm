package app.softfog.tbdm.ui.common

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import app.softfog.tbdm.log.AppLog

/**
 * Every Copy in the app (D-140): no silent actions. Puts [text] on the clipboard and says so. On
 * Android 13 and later the system shows its own confirmation of a copy, so a second one would be a
 * duplicate (Android's copy-and-paste guidance); on 12L and lower a short toast says what was
 * copied. A failure always says why. `CopyRuleTest` keeps screens from touching the clipboard
 * directly.
 */
object Copy {
    /** [what] names what was copied, for the confirmation: "the path", "412 lines". */
    fun text(context: Context, label: String, text: String, what: String, sensitive: Boolean = false): Boolean {
        val ok = try {
            val clip = ClipData.newPlainText(label, text)
            // Android 13+ hides a sensitive clip's preview in its confirmation.
            if (sensitive) clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
            true
        } catch (e: RuntimeException) {
            // A clip larger than a binder transaction (about 1 MB) fails with TransactionTooLargeException.
            AppLog.e("Copy", e) { "Couldn't copy $what (${text.length} characters)" }
            Toast.makeText(context, "Couldn't copy $what: too large for the clipboard. Use Share instead.", Toast.LENGTH_LONG).show()
            false
        }
        if (ok && Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) Toast.makeText(context, "Copied $what", Toast.LENGTH_SHORT).show()
        return ok
    }
}
