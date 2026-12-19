package app.softfog.tbdm.data

/**
 * Where each job goes (D-034, D-066, D-137): its destination rule or the default folder, its
 * torrent's sorting folder, and for a show its show folder. One instance answers for one moment's
 * rules, categories and settings; both resolvers (one account, every account) build one, so every
 * place that works out a file's location agrees.
 *
 * [rows] are the stored `torrent_category` rows by torrent key. A torrent without a row has its
 * category detected when [autoSort] is on; a Shows torrent whose show isn't decided has its show
 * folder detected when [showFolders] is on ([ShowFolders.detect], smart folders first).
 */
class Placement(
    private val index: RuleIndex,
    private val names: Map<Long, String>,
    private val keys: Map<Long, String>,
    private val rows: Map<String, TorrentCategoryEntity>,
    private val autoSort: Boolean,
    private val showFolders: Boolean,
    private val rules: List<ShowRule>,
    private val detectCategory: suspend (Long) -> Category,
    private val files: suspend (Long) -> List<Categorizer.Entry>,
    /** Whether any file of a torrent has started (D-140); unknown counts as started, so nothing moves. */
    private val started: suspend (Long) -> Boolean = { true },
) {
    private val categories = HashMap<Long, Category>()
    private val shows = HashMap<Long, ShowPlace?>()
    private val tidied = HashMap<Long, Map<String, String>?>()
    /** Show folders in use, so a newly detected show joins one of the same title. */
    private val existing: MutableSet<String> = rows.values.mapNotNullTo(LinkedHashSet()) { r -> r.show?.takeIf { it.isNotEmpty() }?.substringBefore('/') }

    fun key(torrentId: Long): String = keys[torrentId] ?: "id:$torrentId"

    suspend fun category(torrentId: Long): Category = categories.getOrPut(torrentId) {
        rows[key(torrentId)]?.let { Category.of(it.category) } ?: if (autoSort) detectCategory(torrentId) else Category.None
    }

    /** The torrent's show folder, or null for none (not a show, decided as none, or nothing detected). */
    suspend fun show(torrentId: Long): ShowPlace? {
        if (shows.containsKey(torrentId)) return shows[torrentId]
        val row = rows[key(torrentId)]
        val place = when {
            category(torrentId) != Category.Shows -> null
            row?.show != null && !(row.legacyNone && !started(torrentId)) -> row.showPlace
            !showFolders -> null
            else -> ShowFolders.detect(names[torrentId].orEmpty(), files(torrentId), rules, existing)
        }
        place?.let { existing += it.show }
        shows[torrentId] = place
        return place
    }

    /**
     * Whether the torrent's paths are tidied (D-142): as stored once its first file started, else
     * while nothing of it has started. Rows from before 0.7.29 read null, so files on disk stay put.
     */
    suspend fun tidies(torrentId: Long): Boolean = rows[key(torrentId)]?.tidy ?: !started(torrentId)

    /** The torrent's tidied paths below its destination, by TorBox path; null when it isn't tidied. */
    suspend fun tidy(torrentId: Long): Map<String, String>? {
        if (tidied.containsKey(torrentId)) return tidied[torrentId]
        val plan = if (tidies(torrentId)) TidyPaths.plan(files(torrentId).map { it.path }, category(torrentId), show(torrentId), names[torrentId].orEmpty()) else null
        tidied[torrentId] = plan
        return plan
    }

    suspend fun resolve(item: QueueItemEntity, defaultDestination: String): Resolved =
        index.resolve(item.torrentId, TreePaths.of(names[item.torrentId] ?: "", item.path), defaultDestination)
            .copy(category = category(item.torrentId), show = show(item.torrentId), tidy = tidy(item.torrentId))
}
