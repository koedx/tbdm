package app.softfog.tbdm.ui.saved

import app.softfog.tbdm.data.SavedFileEntity
import app.softfog.tbdm.data.SavedPaths
import app.softfog.tbdm.filter.Query
import app.softfog.tbdm.filter.Rank

/**
 * The Saved view's filter (D-121): the Library's fzf syntax (spec 06-filter.md) over each record's
 * TorBox path (torrent folder / sub-folders / file). Pure, so it is unit-tested.
 */
object SavedFilter {
    /** Ranks of the matching records by [SavedPaths.recordKey], or null when [raw] is blank (no filter). */
    fun ranks(records: List<SavedFileEntity>, raw: String): Map<String, Rank>? {
        if (raw.isBlank()) return null
        val query = Query.parse(raw)
        if (query.isEmpty) return null
        val out = HashMap<String, Rank>()
        records.forEachIndexed { i, r -> query.rank(r.path, i)?.let { out[SavedPaths.recordKey(r)] = it } }
        return out
    }

    /** The best rank among [files], for ordering torrents by their best match; null if none matches. */
    fun best(files: List<SavedFileEntity>, ranks: Map<String, Rank>): Rank? =
        files.mapNotNull { ranks[SavedPaths.recordKey(it)] }.minOrNull()
}
