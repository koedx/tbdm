package app.softfog.tbdm.storage

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Writes under a folder the user granted with the system picker (SAF, D-031). Paths are
 * mapped to document ids directly ([documentIdFor]), so no slow provider queries are needed;
 * existence checks use plain paths. A `"rw"` descriptor is a normal file descriptor, so
 * seek and append work as on plain files (UNVERIFIED on the tablet until the volumes check).
 */
class SafBackend(private val resolver: ContentResolver, private val grant: GrantedFolder) : Backend {
    private val tree = Uri.parse(grant.treeUri)

    override val label = "through granted folder ${grant.root.path}"

    private fun uri(file: File): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, documentIdFor(grant, file))

    override fun mkdirs(dir: File) {
        if (dir.isDirectory) return
        val parent = dir.parentFile ?: throw IOException("No parent for ${dir.path}")
        if (!dir.isUnder(grant.root) || dir.absoluteFile.normalize() == grant.root.absoluteFile.normalize()) {
            throw IOException("${dir.path} is outside the granted folder ${grant.root.path}")
        }
        mkdirs(parent)
        create(parent, dir.name, Document.MIME_TYPE_DIR, dir)
    }

    override fun open(file: File): WriteHandle {
        if (!file.exists()) create(file.parentFile!!, file.name, "application/octet-stream", file)
        // "rw" = read-write, create, no truncation (unlike "w" on some providers).
        val pfd = try {
            resolver.openFileDescriptor(uri(file), "rw") ?: throw IOException("Provider returned no descriptor")
        } catch (e: Exception) {
            throw IOException("Can't open ${file.path} through the granted folder (${e.message})", e)
        }
        val channel = FileOutputStream(pfd.fileDescriptor).channel
        return object : WriteHandle {
            override fun seek(position: Long) { channel.position(position) }
            override fun write(bytes: ByteArray, offset: Int, length: Int) {
                val buf = ByteBuffer.wrap(bytes, offset, length)
                while (buf.hasRemaining()) channel.write(buf)
            }
            override fun setLength(length: Long) {
                if (length < channel.size()) channel.truncate(length)
            }
            override fun sync() = pfd.fileDescriptor.sync()
            override fun close() {
                channel.close()
                pfd.close()
            }
        }
    }

    override fun replace(from: File, to: File) {
        if (from.parentFile?.absoluteFile?.normalize() != to.parentFile?.absoluteFile?.normalize()) {
            throw IOException("Can't move between folders through SAF: ${from.path} → ${to.path}")
        }
        // The provider would pick "name (1)" if the target exists, so delete it first. Not atomic;
        // a reader falls back to the .tmp file if the target is missing (Sidecar.read).
        if (to.exists()) delete(to)
        val renamed = try {
            DocumentsContract.renameDocument(resolver, uri(from), to.name)
        } catch (e: Exception) {
            throw IOException("Can't rename ${from.name} (${e.message})", e)
        }
        if (renamed == null && !to.exists()) throw IOException("Rename of ${from.name} failed")
        if (!to.exists()) throw IOException("Renamed ${from.name} but ${to.name} isn't there")
    }

    override fun delete(file: File): Boolean {
        if (!file.exists()) return false
        return try {
            DocumentsContract.deleteDocument(resolver, uri(file))
        } catch (e: Exception) {
            throw IOException("Can't delete ${file.path} (${e.message})", e)
        }
    }

    override fun moveWithin(from: File, to: File) {
        if (to.exists()) throw IOException("A file already exists at ${to.path}")
        val fromDir = from.parentFile ?: throw IOException("No folder for ${from.path}")
        val toDir = to.parentFile ?: throw IOException("No folder for ${to.path}")
        mkdirs(toDir)
        try {
            // Same provider and tree: the provider moves it without copying.
            val moved = if (fromDir.absoluteFile.normalize() == toDir.absoluteFile.normalize()) uri(from)
                else DocumentsContract.moveDocument(resolver, uri(from), uri(fromDir), uri(toDir)) ?: throw IOException("The provider didn't move it")
            if (from.name != to.name) DocumentsContract.renameDocument(resolver, moved, to.name)
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("Can't move ${from.name} to ${toDir.path} through the granted folder (${e.message})", e)
        }
        if (!to.exists()) throw IOException("Moved ${from.name}, but ${to.path} isn't there")
    }

    private fun create(parent: File, name: String, mime: String, expected: File) {
        val made: Uri? = try {
            DocumentsContract.createDocument(resolver, uri(parent), mime, name)
        } catch (e: Exception) {
            throw IOException("Can't create ${expected.path} through the granted folder (${e.message})", e)
        }
        if (made == null) throw IOException("Provider refused to create ${expected.path}")
        // The provider may change the name (for example "name (1)"); that would break the path mapping.
        val got = DocumentsContract.getDocumentId(made)
        if (got != documentIdFor(grant, expected)) {
            runCatching { DocumentsContract.deleteDocument(resolver, made) }
            throw IOException("Provider created $got instead of ${expected.path}")
        }
    }

    companion object {
        const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

        val primaryRoot: File get() = Environment.getExternalStorageDirectory()

        /**
         * Android 11+ with All files access writes removable volumes through plain paths
         * (UNVERIFIED on the user's phone until the volumes check passes there).
         */
        fun directEverywhere(): Boolean =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()

        /** Folders the user granted, from Android's persisted permissions; writable ones only. */
        fun grants(context: Context): List<GrantedFolder> =
            context.contentResolver.persistedUriPermissions
                .filter { it.isWritePermission && it.uri.authority == EXTERNAL_STORAGE_AUTHORITY }
                .mapNotNull { p ->
                    val docId = runCatching { DocumentsContract.getTreeDocumentId(p.uri) }.getOrNull() ?: return@mapNotNull null
                    val root = pathForDocumentId(docId, primaryRoot) ?: return@mapNotNull null
                    GrantedFolder(p.uri.toString(), docId, root)
                }

        /** Keeps the grant of a folder the user picked, across reboots and app updates. */
        fun keep(context: Context, tree: Uri) {
            context.contentResolver.takePersistableUriPermission(
                tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }

        fun revoke(context: Context, grant: GrantedFolder) {
            context.contentResolver.releasePersistableUriPermission(
                Uri.parse(grant.treeUri), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }

        fun router(context: Context): StorageRouter {
            val app = context.applicationContext
            return StorageRouter(primaryRoot, { grants(app) }, { SafBackend(app.contentResolver, it) }, ::directEverywhere)
        }
    }
}
