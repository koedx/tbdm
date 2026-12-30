package app.softfog.tbdm.data

import app.softfog.tbdm.ui.names.ReleaseName

/**
 * Tidy paths for shows since 0.7.40 (spec 17-auto-sorting.md, Tidy paths): every episode sits at
 * `<show>/Season NN/<file>`, whatever folders the torrent had: a pack's, one per season, or a
 * folder per file. Pure, so it is covered by JVM tests (`TidyShowsTest`).
 *
 * - Applies when every main video's name says its season and episode. Otherwise (`1.mp4`) the folders
 *   are what tells the episode apart, so the older rules decide ([TidyPaths.plan]).
 * - A subtitle sits beside its video, its name starting with the video's, so players find it and
 *   the same `2_English.srt` of two episodes can't meet: `<video>.2_English.srt`.
 * - Extras folders (`Featurettes`, `Sample`) stay, in the season they came from.
 * - Any other file (`RARBG.txt`, `.nfo`) goes to the season folder with the video's or the torrent
 *   folder's name in front, since other torrents share that folder.
 */
internal object TidyShows {
    private class Video(val dir: List<String>, val name: String, val season: Int, val episode: Int) {
        val stem = name.substringBeforeLast('.')
        val folder = ShowFolders.seasonFolder(season)
    }

    /** Each raw path's path below [show]'s folder, or null when these rules don't apply. */
    fun plan(rawPaths: List<String>, show: ShowPlace): Map<String, String>? {
        val paths = rawPaths.associateWith { p -> p.split('/').filter { it.isNotEmpty() } }
        if (paths.values.any { it.isEmpty() }) return null
        val inSeason = show.folder.contains('/')
        val videos = LinkedHashMap<String, Video>()
        for ((raw, p) in paths) {
            if (!TidyPaths.isVideo(p.last()) || isExtra(p)) continue
            val r = ReleaseName.parse(p.last()) ?: return null
            videos[raw] = Video(p.dropLast(1), p.last(), r.season ?: return null, r.episodes.firstOrNull() ?: return null)
        }
        if (videos.isEmpty() || (inSeason && videos.size != 1)) return null

        val all = videos.values.toList()
        val out = paths.mapValues { (raw, p) ->
            val v = videos[raw]
            val (season, rest) = if (v != null) v.folder to v.name else other(p, all)
            // A single episode's show folder already ends in its season.
            if (inSeason || season == null) rest else "$season/$rest"
        }
        return out.takeIf { m -> m.values.map { it.lowercase() }.toSet().size == m.size }
    }

    /** Where a file that isn't an episode goes: its season folder (null for the show's own) and the path below it. */
    private fun other(p: List<String>, videos: List<Video>): Pair<String?, String> {
        val name = p.last()
        val dir = p.dropLast(1)
        val extra = dir.indexOfFirst { TidyPaths.isExtraName(it) }
        // The videos the file belongs with: those in the nearest folder above it that has any.
        val near = (dir.size downTo 0).firstNotNullOf { n -> videos.filter { it.dir.size >= n && it.dir.subList(0, n) == dir.subList(0, n) }.ifEmpty { null } }
        val season = near.map { it.folder }.distinct().singleOrNull()
        if (extra >= 0) {
            val below = p.subList(extra, p.size)
            // Every release calls it sample.mkv; a featurette's own name is enough.
            return season to if (isSample(name)) (below.dropLast(1) + prefixed(owner(p, near), name)).joinToString("/") else below.joinToString("/")
        }
        val v = match(p, near)
        if (v != null) return v.folder to prefixed(v.stem, name)
        return season to prefixed(owner(p, near), name)
    }

    /** The video a file goes with: named in its file name or its folder's, by the episode it says, or the only one near. */
    private fun match(p: List<String>, near: List<Video>): Video? {
        near.singleOrNull()?.let { return it }
        for (part in listOf(p.last().substringBeforeLast('.'), p.getOrNull(p.size - 2) ?: return null)) {
            near.filter { TidyPaths.norm(part).startsWith(TidyPaths.norm(it.stem)) }.maxByOrNull { it.stem.length }?.let { return it }
            val r = ReleaseName.parse(part)
            if (r?.episodes?.isNotEmpty() == true) near.filter { it.season == r.season && it.episode == r.episodes.first() }.singleOrNull()?.let { return it }
        }
        return null
    }

    /** What tells this torrent's files from another's: its only video's name, else its own folder's. */
    private fun owner(p: List<String>, near: List<Video>): String = near.singleOrNull()?.stem ?: if (p.size > 1) p.first() else ""

    /** [name] with [owner] in front, unless it starts with it already or would get too long for a card. */
    private fun prefixed(owner: String, name: String): String {
        if (owner.isEmpty() || TidyPaths.norm(name).startsWith(TidyPaths.norm(owner))) return name
        return "$owner.$name".takeIf { it.toByteArray().size <= MAX_NAME } ?: name
    }

    private fun isExtra(p: List<String>) = p.dropLast(1).any { TidyPaths.isExtraName(it) } || isSample(p.last())
    private fun isSample(name: String) = SAMPLE.containsMatchIn(name.lowercase())

    private val SAMPLE = Regex("""(?:^|[^a-z0-9])sample(?:[^a-z0-9]|$)""")
    /** File systems take 255 bytes; the sidecar adds `.tbdm.tmp`. */
    private const val MAX_NAME = 240
}
