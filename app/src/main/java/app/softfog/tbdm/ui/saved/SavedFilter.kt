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

    /**
     * The order of the storage places (D-125): those attached now first (this device's storage and
     * cards in it), then cards that are out, then other devices. Within each, while filtering, the
     * place with the best match comes first, as the Library's ranked sections do; otherwise A to Z.
     * An attached place stays above an away one with a better match: only it can be opened here.
     */
    fun orderPlaces(
        endpoints: List<app.softfog.tbdm.data.EndpointEntity>,
        mounted: Set<String>,
        byPlace: Map<String, List<SavedFileEntity>>,
        ranks: Map<String, Rank>?,
    ): List<app.softfog.tbdm.data.EndpointEntity> {
        fun tier(e: app.softfog.tbdm.data.EndpointEntity) = when {
            e.volumeId == null -> 2
            e.volumeId in mounted -> 0
            else -> 1
        }
        val best = ranks?.let { r -> endpoints.associate { it.id to best(byPlace[it.id].orEmpty(), r) } }
        return endpoints.sortedWith(
            compareBy<app.softfog.tbdm.data.EndpointEntity> { tier(it) }
                .thenBy(nullsLast()) { best?.get(it.id) }
                .thenBy { it.name.lowercase() },
        )
    }

    /** The best rank among [files], for ordering torrents by their best match; null if none matches. */
    fun best(files: List<SavedFileEntity>, ranks: Map<String, Rank>): Rank? =
        files.mapNotNull { ranks[SavedPaths.recordKey(it)] }.minOrNull()
}
