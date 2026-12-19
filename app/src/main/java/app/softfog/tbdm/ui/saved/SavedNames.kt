package app.softfog.tbdm.ui.saved

import app.softfog.tbdm.data.SavedFileEntity
import app.softfog.tbdm.ui.names.NameDisplay
import app.softfog.tbdm.ui.names.NameTemplates
import app.softfog.tbdm.ui.names.ReleaseName
import app.softfog.tbdm.ui.names.ShownName

/**
 * Names in Saved (D-147): the Library's Names choice (Clean · Raw, D-133) applies here too, with
 * the same templates and badges. Only what a row says changes: places stay the root sections and
 * every folder line still shows the record's real path, so Saved shows where files are, never
 * where a tidy would put them. A row never hides the file's name on disk: when the name shown
 * differs from it (a clean name, or a smart rename), [File.onDisk] carries it.
 */
object SavedNames {
    /** A torrent's name in Saved: the first segment of its files' TorBox paths. */
    fun torrentRaw(files: List<SavedFileEntity>): String = files.first().path.substringBefore('/')

    /** The torrent row's name and badges; the raw name, no badges, with Raw. */
    fun torrent(raw: String, clean: Boolean, templates: NameTemplates): ShownName =
        if (clean) NameDisplay.show(raw, templates, isFile = false) else ShownName(raw, emptyList(), cleaned = false)

    /** A file row: [shown] its name and badges, [onDisk] its name on disk when that isn't what [shown] says. */
    data class File(val shown: ShownName, val onDisk: String?)

    /**
     * [torrentRaw] is the torrent row above it, whose facts are already on screen, so the file
     * badges only what differs, as in the Library.
     */
    fun file(r: SavedFileEntity, torrentRaw: String, clean: Boolean, templates: NameTemplates): File {
        val raw = r.path.substringAfterLast('/')
        val shown = if (clean) NameDisplay.show(raw, templates, isFile = true, parent = ReleaseName.parse(torrentRaw))
        else ShownName(raw, emptyList(), cleaned = false)
        val disk = r.relPath.substringAfterLast('/')
        return File(shown, disk.takeIf { it.isNotEmpty() && it != shown.name })
    }
}
