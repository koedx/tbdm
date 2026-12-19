package app.softfog.tbdm.storage

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import app.softfog.tbdm.log.AppLog
import java.io.File

/**
 * Hands downloaded files to other apps (D-143): Open (`ACTION_VIEW`, Android's default app or its
 * own picker), Open with… (always the chooser), Share (`ACTION_SEND`, `SEND_MULTIPLE`). Each file
 * goes as a content:// URI with a one-off read grant: through the app's FileProvider for plain
 * paths, or as the granted folder's document on a card written through SAF (API 29). Never silent:
 * no app for the type, or a file the app can't reach, says so.
 */
object OpenFile {
    fun authority(context: Context) = context.packageName + ".files"

    /** The content URI for [file], or null when the app can't reach it. */
    fun uri(context: Context, file: File): Uri? = runCatching {
        val grant = if (file.isUnder(SafBackend.primaryRoot) || SafBackend.directEverywhere()) null
        else SafBackend.grants(context).filter { file.isUnder(it.root) }.maxByOrNull { it.root.path.length }
        if (grant != null) DocumentsContract.buildDocumentUriUsingTree(Uri.parse(grant.treeUri), documentIdFor(grant, file))
        else FileProvider.getUriForFile(context, authority(context), file)
    }.onFailure { e -> AppLog.e("Open", e) { "No content URI for ${file.name}" } }.getOrNull()

    /** The MIME type by extension, with the subtitle and video types Android's table lacks; any type when unknown. */
    fun mime(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return EXTRA[ext] ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
    }

    private val EXTRA = mapOf(
        "mkv" to "video/x-matroska", "srt" to "application/x-subrip", "ass" to "text/x-ssa", "ssa" to "text/x-ssa",
        "vtt" to "text/vtt", "m4b" to "audio/mp4", "nfo" to "text/plain", "ts" to "video/mp2t",
    )

    /** Open [file] in another app; [choose] always shows the chooser (Open with…). */
    fun open(context: Context, file: File, choose: Boolean) {
        if (!file.isFile) return say(context, "${file.name} isn't there now. Check again, or Relink.")
        val uri = uri(context, file) ?: return say(context, "TBxDM can't hand ${file.name} to another app: its storage isn't reachable.")
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime(file.name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        start(context, if (choose) Intent.createChooser(view, "Open ${file.name} with") else view, "No app on this device opens .${file.extension} files.")
    }

    /** Share [files] (one or more) to another app. */
    fun share(context: Context, files: List<File>) {
        val here = files.filter { it.isFile }
        if (here.isEmpty()) return say(context, "Nothing to share: the file isn't there now.")
        val uris = here.mapNotNull { uri(context, it) }
        if (uris.isEmpty()) return say(context, "TBxDM can't hand these files to another app: their storage isn't reachable.")
        val types = here.map { mime(it.name) }.distinct()
        val type = types.singleOrNull() ?: types.map { it.substringBefore('/') }.distinct().singleOrNull()?.let { "$it/*" } ?: "*/*"
        val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        send.type = type
        send.clipData = ClipData.newRawUri(here.first().name, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        start(context, Intent.createChooser(send, if (uris.size == 1) "Share ${here[0].name}" else "Share ${uris.size} files"), "No app on this device takes these files.")
    }

    private fun start(context: Context, intent: Intent, none: String) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            say(context, none)
        } catch (e: RuntimeException) {
            AppLog.e("Open", e) { "Couldn't start another app" }
            say(context, "Couldn't open it: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun say(context: Context, text: String) { Toast.makeText(context, text, Toast.LENGTH_LONG).show() }
}
