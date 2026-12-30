package app.softfog.tbdm.data

import app.softfog.tbdm.ui.names.ReleaseInfo
import app.softfog.tbdm.ui.names.ReleaseName

/**
 * Tidy paths (D-142): below its destination (sorting and show folder), a torrent's files keep a
 * folder only if it tells something its parent and its files don't. Pure, so it is covered by JVM
 * tests (`TidyPathsTest`). Applied only to torrents decided after 0.7.29 with nothing started
 * ([TorrentCategoryEntity.tidy]); files already on disk move only through Tidy existing files….
 *
 * - A single episode in its season folder drops TorBox's torrent folder (D-137, as before).
 * - A season pack's folder is dropped when it only restates the show, year and season and the
 *   release facts every episode's name carries; its episodes then sit in `Season NN`. A pack folder
 *   that holds facts the names lack (`ATLA S02 (2022, 720p)/1.mp4`) stays, directly in the show folder.
 * - A folder holding one file whose name starts with the folder's name is dropped (a single
 *   episode's inner `<release>/<release>.mkv`, a one-file movie), in every category.
 * - Subtitle folders (`Subs`, `srt`, `Subtitles`) next to videos are flattened: their files sit
 *   beside the videos.
 * - `Sample`, `Extras`, `Featurettes` and similar folders always stay.
 * - A step that would put two files at the same path is left out for that torrent.
 *
 * Those are [V1]'s rules. Since [V2], a show whose episodes' seasons are known is
 * laid out by [TidyShows] instead; everything else still follows the rules above, unless a word of
 * a file's old path would be lost: then the torrent keeps its folders.
 */
object TidyPaths {
    /** The rules of 0.7.29 to 0.7.39. Frozen: files on disk are found by working these out again, so never change them. */
    const val V1 = 1
    /** Since 0.7.40 ([TidyShows]). A change to what a version gives needs a new version. */
    const val V2 = 2
    const val CURRENT = V2

    /**
     * The path below the destination for each of [rawPaths] (TorBox paths, torrent folder first),
     * for a torrent of [category] with show folder [show]; [torrentName] gives a pack's season. [rules]
     * is the version the torrent was decided with ([TorrentCategoryEntity.tidyRules]).
     */
    fun plan(rawPaths: List<String>, category: Category, show: ShowPlace?, torrentName: String, rules: Int = CURRENT): Map<String, String> {
        if (rules >= V2 && category == Category.Shows && show != null) TidyShows.plan(rawPaths, show)?.let { return it }
        val inShows = category == Category.Shows && show != null
        val flat = inShows && show!!.flat
        val untidied = rawPaths.associateWith { if (flat && it.contains('/')) it.substringAfter('/') else it }
        var paths: Map<String, List<String>> = untidied.mapValues { (_, p) -> p.split('/').filter { it.isNotEmpty() } }
        // Each step applies only if no two files then meet; otherwise the torrent keeps the step before.
        if (inShows && !flat && rules < V2) paths = unique(pack(paths, show!!, torrentName)) ?: paths
        paths = unique(oneFileFolders(paths)) ?: paths
        if (category == Category.Shows || category == Category.Movies) paths = unique(subtitles(paths)) ?: paths
        val tidy = paths.mapValues { it.value.joinToString("/") }
        // Since [V2] a torrent whose files would lose a word of their folders keeps those folders.
        if (rules >= V2 && tidy.any { (raw, p) -> TidyShows.lost(raw.split('/').filter { it.isNotEmpty() }, listOfNotNull(show?.folder, p).joinToString("/"), false).isNotEmpty() }) return rawPaths.associateWith { it }
        return tidy
    }

    private fun unique(paths: Map<String, List<String>>): Map<String, List<String>>? =
        paths.takeIf { m -> m.values.map { it.joinToString("/").lowercase() }.toSet().size == m.size }

    /** A season pack (one season): its folder goes when it restates; the episodes then sit in `Season NN`. */
    private fun pack(paths: Map<String, List<String>>, show: ShowPlace, torrentName: String): Map<String, List<String>> {
        if (show.folder.contains('/')) return paths   // already in a season folder
        val tops = paths.values.filter { it.size > 1 }.map { it.first() }.toSet()
        if (tops.size != 1 || paths.values.any { it.size < 2 }) return paths
        val folder = tops.single()
        val info = ReleaseName.parseV1(folder) ?: ReleaseName.parseV1(torrentName) ?: return paths
        val season = info.season ?: return paths
        if (info.seasonTo != null) return paths
        val videos = paths.values.filter { isVideo(it.last()) && !isExtra(it) }
        if (videos.isEmpty()) return paths
        val parsed = videos.map { ReleaseName.parseV1(it.last()) ?: return paths }
        if (parsed.any { it.episodes.isEmpty() || (it.season != null && it.season != season) }) return paths
        if (!restates(info, parsed)) return paths
        val seasonFolder = ShowFolders.seasonFolder(season)
        return paths.mapValues { (_, p) -> listOf(seasonFolder) + p.drop(1) }
    }

    /** Whether every release fact of the folder's name is in every episode's name too. */
    private fun restates(folder: ReleaseInfo, episodes: List<ReleaseInfo>): Boolean {
        val facts: List<(ReleaseInfo) -> String?> = listOf({ it.resolution }, { it.source }, { it.codec }, { it.hdr }, { it.audio }, { it.group }, { it.edition })
        return facts.all { f -> val v = f(folder); v == null || episodes.all { e -> f(e).equals(v, ignoreCase = true) } }
    }

    /** Drops each folder that holds just one file whose name starts with the folder's name; innermost first. */
    private fun oneFileFolders(paths: Map<String, List<String>>): Map<String, List<String>> {
        var cur = paths
        while (true) {
            val byFolder = HashMap<List<String>, Int>()
            for (p in cur.values) for (i in 1 until p.size) byFolder.merge(p.subList(0, i), 1, Int::plus)
            var changed = false
            cur = cur.mapValues { (_, p) ->
                if (p.size < 2) return@mapValues p
                val dir = p.subList(0, p.size - 1)
                val name = p.last()
                if (byFolder[dir] == 1 && !isExtraName(dir.last()) && sameName(dir.last(), name)) { changed = true; dir.dropLast(1) + name } else p
            }
            if (!changed) return cur
        }
    }

    /** Subtitle folders whose parent holds a video: their files move up beside it. */
    private fun subtitles(paths: Map<String, List<String>>): Map<String, List<String>> {
        val videoDirs = paths.values.filter { isVideo(it.last()) }.map { it.dropLast(1) }.toSet()
        return paths.mapValues { (_, p) ->
            if (p.size >= 2 && p[p.size - 2].lowercase() in SUB_FOLDERS && isSubtitle(p.last()) && p.subList(0, p.size - 2) in videoDirs) p.subList(0, p.size - 2) + p.last() else p
        }
    }

    private fun sameName(folder: String, file: String): Boolean {
        val f = norm(folder)
        val stem = norm(file.substringBeforeLast('.'))
        return f.length >= 3 && stem.startsWith(f)
    }

    internal fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
    private fun ext(name: String) = name.substringAfterLast('.', "").lowercase()
    internal fun isVideo(name: String) = ext(name) in Categorizer.VIDEO
    internal fun isSubtitle(name: String) = ext(name) in SUBTITLES
    internal fun isExtraName(folder: String) = folder.lowercase() in EXTRAS
    private fun isExtra(p: List<String>) = p.dropLast(1).any { isExtraName(it) } || norm(p.last()).contains("sample")

    internal val SUB_FOLDERS = setOf("subs", "sub", "srt", "subtitles", "subtitle")
    private val SUBTITLES = setOf("srt", "ass", "ssa", "sub", "idx", "vtt", "sup")
    private val EXTRAS = setOf("sample", "samples", "extras", "extra", "featurettes", "featurette", "trailers", "bonus", "behind the scenes", "deleted scenes", "specials", "other", "interviews", "scenes", "shorts")
}
