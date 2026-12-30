package app.softfog.tbdm.storage

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * An open file being written (spec 09-storage.md, Volume interface). Positioned writes, so
 * a Range resume seeks to the partial file's length and appends.
 */
interface WriteHandle : Closeable {
    fun seek(position: Long)
    fun write(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size)
    fun setLength(length: Long)
    /** Forces written data to the storage device (fsync). */
    fun sync()
}

/**
 * How the app writes on one kind of storage. Reads (exists, length, listing, free space)
 * always use plain paths, so only writes go through here. Every call throws [IOException]
 * with a sentence for the user when it fails.
 */
interface Backend {
    /** Shown in Settings → Storage volumes, for example "direct" or "through granted folder". */
    val label: String

    /** Creates [dir] and any missing parents. */
    fun mkdirs(dir: File)

    /** Opens [file] read-write, creating it if missing. Never truncates. */
    fun open(file: File): WriteHandle

    /** Renames [from] to [to] in the same folder, replacing [to] if it exists. */
    fun replace(from: File, to: File)

    /** Deletes a file or an empty folder (a SAF folder is deleted with its contents). False if it wasn't there. */
    fun delete(file: File): Boolean

    /**
     * Moves [from] to [to] on the same volume without copying (unpacking a private file in place,
     * D-122): a rename across folders. Never replaces [to]. Throws when it can't, with why.
     */
    fun moveWithin(from: File, to: File) {
        throw IOException("Can't move ${from.name} without copying here")
    }
}

/** Plain java.io files: internal storage, and anything else the app may write directly. */
object PlainBackend : Backend {
    override val label = "direct"

    override fun mkdirs(dir: File) {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Can't create folder ${dir.path}")
    }

    override fun open(file: File): WriteHandle {
        val raf = try {
            RandomAccessFile(file, "rw")
        } catch (e: IOException) {
            throw IOException("Can't open ${file.path} for writing (${e.message})", e)
        }
        return object : WriteHandle {
            override fun seek(position: Long) = raf.seek(position)
            override fun write(bytes: ByteArray, offset: Int, length: Int) = raf.write(bytes, offset, length)
            override fun setLength(length: Long) = raf.setLength(length)
            override fun sync() = raf.fd.sync()
            override fun close() = raf.close()
        }
    }

    override fun replace(from: File, to: File) {
        // rename(2) replaces atomically on the same file system. Files.move says why when it can't
        // (File.renameTo only returns false), so the reason reaches the log (D-079).
        val reason = try {
            java.nio.file.Files.move(from.toPath(), to.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            return
        } catch (e: Exception) {
            "${e.javaClass.simpleName}: ${e.message}"
        }
        if (from.renameTo(to)) return
        to.delete()
        if (!from.renameTo(to)) throw IOException("Can't rename ${from.name} to ${to.name} ($reason)")
    }

    override fun delete(file: File): Boolean = file.exists() && file.delete()

    override fun moveWithin(from: File, to: File) {
        if (to.exists()) throw IOException("A file already exists at ${to.path}")
        to.parentFile?.let(::mkdirs)
        try {
            java.nio.file.Files.move(from.toPath(), to.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE)
        } catch (e: Exception) {
            if (!from.renameTo(to)) throw IOException("Can't move ${from.name} to ${to.parent} (${e.javaClass.simpleName}: ${e.message})")
        }
    }
}

/**
 * Writes [text] to [file] so a crash never leaves it half-written: temp file, fsync, rename.
 * When the storage refuses the rename (seen on an Android 11 phone's internal storage, D-079), it
 * writes [file] in place instead and removes the temp file, so the write still happens and leaves
 * no `.tmp` behind; the result is then the rename's error, for the caller to log. Null when atomic.
 */
fun Backend.writeAtomically(file: File, text: String): String? {
    val tmp = File(file.path + ".tmp")
    val bytes = text.toByteArray()
    open(tmp).use { h ->
        h.setLength(0)
        h.write(bytes)
        h.sync()
    }
    return try {
        replace(tmp, file)
        null
    } catch (e: IOException) {
        open(file).use { h ->
            h.setLength(0)
            h.write(bytes)
            h.sync()
        }
        runCatching { delete(tmp) }
        e.message ?: e.javaClass.simpleName
    }
}

/**
 * Picks the back end for a path (D-040). With All files access (Android 11+) every volume,
 * the SD card included, is written directly. Otherwise (Android 10) the primary volume is
 * written directly and other volumes through the closest granted SAF folder.
 */
class StorageRouter(
    /** Root of the primary shared storage, for example /storage/emulated/0. */
    private val primaryRoot: File,
    private val grants: () -> List<GrantedFolder>,
    private val saf: (GrantedFolder) -> Backend,
    /** True when the app may write every volume through plain paths (All files access). */
    private val directEverywhere: () -> Boolean = { false },
) {
    fun backendFor(file: File): Backend {
        if (file.isUnder(primaryRoot) || directEverywhere()) return PlainBackend
        val grant = grants().filter { file.isUnder(it.root) }.maxByOrNull { it.root.path.length }
        return grant?.let(saf) ?: PlainBackend
    }

    /** Whether a write to [dir] can only fail for want of a folder grant (Android 10, a card nobody picked in Android's picker). */
    fun needsGrant(dir: File): Boolean = !dir.isUnder(primaryRoot) && !directEverywhere() && grants().none { dir.isUnder(it.root) }

    /**
     * What to do when a write to [dir] failed for want of a grant, else null. The picker runs only on
     * the device that holds the card, so an attached device is told to pick it on [device].
     */
    fun grantHint(dir: File, device: String): String? =
        if (!app.softfog.tbdm.download.StorageAccess.usesRuntimePermission || !needsGrant(dir)) null
        else "Android 10 needs this folder picked once on $device itself: Settings → Download location → Choose folder…"

    companion object {
        /** Plain files only, for tests and the JVM. */
        val plain = StorageRouter(File("/"), { emptyList() }, { PlainBackend })
    }
}

/** A folder the user granted with the system folder picker: its tree URI and its plain path. */
data class GrantedFolder(val treeUri: String, val treeDocumentId: String, val root: File)

fun File.isUnder(root: File): Boolean {
    val p = absoluteFile.normalize().path
    val r = root.absoluteFile.normalize().path.trimEnd('/')
    return p == r || p.startsWith("$r/") || r.isEmpty()
}

/**
 * Document id of [file] under [grant] for Android's external storage provider, whose ids are
 * `<volume>:<path inside the volume>` ("1234-ABCD:TV/Show/S01"). UNVERIFIED on the tablet.
 */
fun documentIdFor(grant: GrantedFolder, file: File): String {
    require(file.isUnder(grant.root)) { "${file.path} is outside ${grant.root.path}" }
    val rel = file.absoluteFile.normalize().path.removePrefix(grant.root.absoluteFile.normalize().path).trim('/')
    if (rel.isEmpty()) return grant.treeDocumentId
    val base = grant.treeDocumentId
    return if (base.endsWith(":")) base + rel else "$base/$rel"
}

/**
 * Plain path of a tree document id from the external storage provider: "primary:Download"
 * is under [primaryRoot]; "1234-ABCD:TV" is /storage/1234-ABCD/TV. Null for other ids.
 */
fun pathForDocumentId(docId: String, primaryRoot: File, storageRoot: File = File("/storage")): File? {
    val volume = docId.substringBefore(':', missingDelimiterValue = "")
    if (volume.isEmpty()) return null
    val rel = docId.substringAfter(':').trim('/')
    val base = if (volume == "primary") primaryRoot else File(storageRoot, volume)
    return if (rel.isEmpty()) base else File(base, rel)
}
