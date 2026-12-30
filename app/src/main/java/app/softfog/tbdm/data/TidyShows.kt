package app.softfog.tbdm.data

import app.softfog.tbdm.ui.names.ReleaseName

/**
 * Tidy paths for shows since 0.7.41 (spec 17-auto-sorting.md, Tidy paths): every episode sits at
 * `<show>/Season NN [tags]/<file>`, whatever folders the torrent had. Pure, covered by `TidyShowsTest`.
 *
 * Tidying moves words, it never loses them:
 * - What the folders said about the release, and the tags every episode's name repeats, are written
 *   once, on the season folder. A tag only some episodes have stays in their names.
 * - A single episode shares its plain `Season NN` with other releases, so it keeps its tags, and
 *   gets the ones only its folder had.
 * - Every word of each old path is then looked for in the new one ([lost]). If an episode misses
 *   one, the torrent keeps TorBox's folders and names; any other file goes to [OTHER] with its
 *   whole old path.
 * - Only words about the pack itself go to the manifest alone (`tidy-names.txt`): season lists,
 *   "Complete Series", a pack's range of years, and site names.
 */
internal object TidyShows {
    private class Video(val raw: String, val path: List<String>, val season: Int, val episode: Int?) {
        val name = path.last()
        val dirs = path.dropLast(1)
        val stem = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.')
    }

    /** One season's folder below the show's ("" for a single episode, whose show folder ends in it) and its files' new stems. */
    private class Season(val folder: String, val videos: List<Video>, val stems: Map<String, String>)

    /** Each raw path's path below [show]'s folder, or null when no episode's season is known. */
    fun plan(rawPaths: List<String>, show: ShowPlace): Map<String, String>? {
        val paths = rawPaths.associateWith { p -> p.split('/').filter { it.isNotEmpty() } }
        if (paths.values.any { it.isEmpty() }) return null
        val single = show.flat && show.folder.contains('/')
        val videos = paths.mapNotNull { (raw, p) -> video(raw, p) }
        if (videos.isEmpty() || (show.folder.contains('/') && (!single || videos.size != 1))) return null
        val asIs = rawPaths.associateWith { paths.getValue(it).joinToString("/") }
        val seasons = videos.groupBy { it.season }.values.map { season(it, show, single, videos) ?: return asIs }
        val pack = videos.size > 1
        val out = HashMap<String, String>()
        for (s in seasons) for (v in s.videos) out[v.raw] = join(s.folder, s.stems.getValue(v.raw) + "." + v.ext)
        for ((raw, p) in paths) if (raw !in out) {
            val new = other(p, seasons, paths.values, single)
            out[raw] = new?.takeIf { lost(p, show.folder + "/" + it, pack).isEmpty() }
                ?: if (TidyPaths.isVideo(p.last()) && !isExtra(p) && !single) asIs.getValue(raw) else "$OTHER/" + asIs.getValue(raw)
        }
        // Two files would meet, or a name is too long for the disk: leave the torrent as it came.
        if (out.values.map { it.lowercase() }.toSet().size < out.size || out.values.any { p -> p.split('/').any { it.toByteArray().size > MAX_NAME } }) return asIs
        return rawPaths.associateWith { out.getValue(it) }
    }

    /** An episode: a video with a season in its name or in a folder above it. */
    private fun video(raw: String, p: List<String>): Video? {
        if (!TidyPaths.isVideo(p.last())) return null
        val stem = p.last().substringBeforeLast('.')
        val r = ReleaseName.parse(p.last())?.takeIf { it.episodes.isNotEmpty() }
        // A "Specials" folder holds extras, unless its files are numbered episodes (S00E01).
        if (isExtra(if (r?.season != null) p.filterNot { it.equals("specials", ignoreCase = true) } else p)) return null
        val season = r?.season ?: seasonOf(stem) ?: p.dropLast(1).asReversed().firstNotNullOfOrNull(::seasonOf) ?: return null
        return Video(raw, p, season, r?.episodes?.firstOrNull())
    }

    // ---- a season ----

    private fun season(videos: List<Video>, show: ShowPlace, single: Boolean, all: List<Video>): Season? {
        val showWords = words(show.show)
        // The folders every episode of the season is in speak for all of them.
        val shared = videos.map { it.dirs }.reduce { a, b -> a.zip(b).takeWhile { (x, y) -> x == y }.map { it.first } }
        val fromFolders = shared.flatMap { tags(it, wholePack = seasonOf(it) == null && all.size > 1) }
        val label = ArrayList<String>()
        fun add(tag: String, have: Set<String>) { if (words(tag).any { it !in have && it !in label.flatMap(::words) }) label += tag }
        val stems = LinkedHashMap<String, String>()
        if (single) {
            val v = videos.single()
            val have = showWords + words(v.stem)
            fromFolders.forEach { add(it, have) }
            stems[v.raw] = v.stem + bracket(label)
            label.clear()
        } else {
            val common = repeated(videos, showWords)
            // What every name says and keeps saying needs no place on the folder.
            val said = videos.map { words(it.stem) }.reduce { a, b -> a intersect b } - common.flatMap(::words).toSet()
            fromFolders.forEach { add(it, showWords + said) }
            common.forEach { add(it, emptySet()) }
            val drop = common.map { it.lowercase() }.toSet()
            for (v in videos) {
                val stem = without(v.stem, drop, showWords)
                // A folder only this episode is in: what it alone says goes on the name.
                val own = v.dirs.drop(shared.size).flatMap { tags(it, false) }
                val have = showWords + words(stem) + label.flatMap(::words)
                stems[v.raw] = stem + bracket(own.filter { t -> words(t).any { it !in have } }.distinct())
            }
        }
        val folder = if (single) "" else ShowFolders.seasonFolder(videos.first().season) + bracket(label)
        if (videos.any { v -> lost(v.path, listOf(show.folder, folder, stems.getValue(v.raw) + "." + v.ext).joinToString("/"), all.size > 1).isNotEmpty() }) return null
        return Season(folder, videos, stems)
    }

    /** Words of the old path [from] that the new one lacks, but for those about the pack itself. */
    internal fun lost(from: List<String>, to: String, pack: Boolean): Set<String> {
        val dirs = from.dropLast(1).filterNot { it.lowercase() in TidyPaths.SUB_FOLDERS || TidyPaths.norm(it) in TidyPaths.norm(to) }
        return (dirs.flatMap { tags(it, pack && seasonOf(it) == null) }.flatMap(::words) + words(from.last())).toSet() - words(to)
    }

    /** The tags every episode's name repeats after its number and title, as the first one writes them. */
    private fun repeated(videos: List<Video>, showWords: Set<String>): List<String> {
        if (videos.size < 2) return emptyList()
        val tails = videos.map { v -> tail(v.stem, showWords).map { it.value } }
        val rest = tails.drop(1).map { t -> t.mapTo(HashSet()) { it.lowercase() } }
        return tails.first().distinctBy { it.lowercase() }.filter { t -> rest.all { t.lowercase() in it } }
    }

    /** The name's words from its first release fact on; the show's title, seasons and bare numbers aren't tags. */
    private fun tail(stem: String, showWords: Set<String>): List<MatchResult> {
        val from = SEASON_EPISODE.find(stem)?.range?.last ?: -1
        val all = CHUNK.findAll(stem).filter { it.range.first > from }.toList()
        val first = all.indexOfFirst { ReleaseName.isFact(it.value) }
        if (first < 0) return emptyList()
        return all.drop(first).filterNot { c ->
            c.value.none { it.isLetterOrDigit() } || c.value.all { it.isDigit() } || words(c.value).all { it in showWords } || SEASON_ANY.containsMatchIn(c.value)
        }
    }

    /** [stem] without the [drop] tags in its tail, and without the brackets and separators they leave. */
    private fun without(stem: String, drop: Set<String>, showWords: Set<String>): String {
        if (drop.isEmpty()) return stem
        var s = stem
        for (m in tail(stem, showWords).asReversed()) if (m.value.lowercase() in drop) s = s.removeRange(m.range)
        repeat(3) { s = EMPTY_BRACKETS.replace(s, "") }
        s = OPEN_GAP.replace(s) { it.groupValues[1] }
        s = CLOSE_GAP.replace(s) { it.groupValues[1] }
        s = s.replace(Regex("""\.{2,}"""), ".").replace(Regex("""_{2,}"""), "_").replace(Regex("""\s{2,}"""), " ")
        return s.trim(' ', '.', '_', '-', ',').ifEmpty { stem }
    }

    // ---- words and tags ----

    /** What a folder's name says beyond seasons, sites and, for a [wholePack], the pack itself. */
    private fun tags(folder: String, wholePack: Boolean): List<String> {
        var s = SITE_ANY.replace(folder, " ")
        s = SEASON_ANY.replace(s, " ")
        if (wholePack) s = YEARS.replace(s, " ")
        return CHUNK.findAll(s).map { it.value.trim('-', '+', '&', ';', '\'') }.filter { c -> c.any { it.isLetterOrDigit() } && words(c).any { it !in PACK_WORDS } }.filterNot { SUB_FOLDER.matches(it) }.toList()
    }

    private fun bracket(tags: List<String>): String =
        if (tags.isEmpty()) "" else " [" + tags.joinToString(" ").replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), " ").trim() + "]"

    /** Runs of letters and digits, in lower case: what must survive, however it is punctuated. */
    internal fun words(s: String): Set<String> = WORD.findAll(s.lowercase()).mapTo(LinkedHashSet()) { it.value }

    /** The one season a folder or name states: `Season 3 (2018)`, `S6 - 01`, `Stagione 1`, `1ª temporada`; null for none or several. */
    internal fun seasonOf(text: String): Int? {
        if (SEASON_RANGE.containsMatchIn(text)) return null
        val found = (SEASON_S.findAll(text) + SEASON_WORD.findAll(text) + SEASON_BEFORE.findAll(text)).map { it.groupValues[1].toInt() }.distinct().toList()
        return found.singleOrNull()
    }

    // ---- everything that isn't an episode ----

    /** Where a file that is no episode goes, or null for [OTHER]. */
    private fun other(p: List<String>, seasons: List<Season>, all: Collection<List<String>>, single: Boolean): String? {
        val name = p.last()
        val dirs = p.dropLast(1)
        // The seasons of the nearest folder above that holds episodes.
        val near = (dirs.size downTo 0).firstNotNullOf { n ->
            seasons.filter { s -> s.videos.any { it.dirs.size >= n && it.dirs.subList(0, n) == dirs.subList(0, n) } }.ifEmpty { null }
        }
        val season = near.singleOrNull()
        val extra = dirs.indexOfFirst { TidyPaths.isExtraName(it) }
        if (extra >= 0) {
            val folder = dirs.drop(extra)
            // Extras of a whole pack keep its folder, so two packs' never meet.
            if (season == null) return (listOf(folder.first()) + dirs.take(extra) + folder.drop(1) + name).joinToString("/")
            val owner = season.videos.singleOrNull()?.takeIf { single || isSample(name) }?.let { season.stems.getValue(it.raw) }
            return join(season.folder, folder.joinToString("/") + "/" + (owner?.let { prefixed(it, name) } ?: name))
        }
        val (s, v) = match(p, near) ?: return if (TidyPaths.isVideo(name)) p.drop(1).joinToString("/") else null
        if (ext(name) !in COMPANIONS) return null
        val stem = s.stems.getValue(v.raw)
        // Folders between it and its video that say something, such as a language.
        val said = dirs.drop(v.dirs.zip(dirs).takeWhile { (a, b) -> a == b }.size)
            .filterNot { it.lowercase() in TidyPaths.SUB_FOLDERS || SUB_FOLDER.matches(it) || TidyPaths.norm(it) == TidyPaths.norm(v.stem) }.joinToString("") { ".$it" }
        val rest = when {
            name.startsWith(v.stem) -> name.removePrefix(v.stem)
            // "s01e01.srt" says no more than the video's name does.
            words(name.substringBeforeLast('.')).all { it in words(stem) } -> "." + name.substringAfterLast('.')
            else -> prefixed(stem, name).removePrefix(stem)
        }
        val many = TidyPaths.isSubtitle(name) && all.count { it.size > 1 && it.dropLast(1) == dirs && TidyPaths.isSubtitle(it.last()) && match(it, near)?.second === v } > MANY_SUBTITLES
        return join(s.folder, if (many) "Subs/$stem$said$rest" else "$stem$said$rest")
    }

    /** The episode a file goes with: named in its file name or its folder's, by the episode it says, or the only one near. */
    private fun match(p: List<String>, near: List<Season>): Pair<Season, Video>? {
        val videos = near.flatMap { s -> s.videos.map { s to it } }
        videos.singleOrNull()?.let { return it }
        for (part in listOfNotNull(p.last().substringBeforeLast('.'), p.getOrNull(p.size - 2))) {
            videos.filter { (_, v) -> TidyPaths.norm(part).startsWith(TidyPaths.norm(v.stem)) }.maxByOrNull { it.second.stem.length }?.let { return it }
            SEASON_EPISODE.find(part)?.let { m ->
                videos.filter { (_, v) -> v.season == m.groupValues[1].toInt() && v.episode == m.groupValues[2].toInt() }.singleOrNull()?.let { return it }
            }
        }
        return null
    }

    private fun prefixed(owner: String, name: String): String =
        if (TidyPaths.norm(name).startsWith(TidyPaths.norm(owner))) name else "$owner.$name"

    private fun join(folder: String, rest: String) = if (folder.isEmpty()) rest else "$folder/$rest"
    private fun ext(name: String) = name.substringAfterLast('.', "").lowercase()
    private fun isExtra(p: List<String>) = p.dropLast(1).any { TidyPaths.isExtraName(it) } || isSample(p.last())
    private fun isSample(name: String) = SAMPLE.containsMatchIn(name.lowercase())

    /** Folder for files that belong to no episode. */
    const val OTHER = "Other files"
    /** More subtitles than this for one episode stay together in `Subs`. */
    const val MANY_SUBTITLES = 3
    /** File systems take 255 bytes; the sidecar adds `.tbdm.tmp`. */
    private const val MAX_NAME = 240

    private val COMPANIONS = setOf("srt", "ass", "ssa", "sub", "idx", "vtt", "sup", "nfo", "jpg", "jpeg", "png")
    private val PACK_WORDS = setOf("complete", "completa", "completo", "series", "serie", "season", "seasons", "tv", "show", "pack", "collection", "the", "and")
    private val SAMPLE = Regex("""(?:^|[^a-z0-9])sample(?:[^a-z0-9]|$)""")
    private val SUB_FOLDER = Regex("""legendas?|untertitel|subtitulos|sottotitoli""", RegexOption.IGNORE_CASE)
    private val WORD = Regex("""[\p{L}\p{N}]+""")
    /** A word as written: `WEB-DL`, `H.264`, `DDP5.1`, `x265`; brackets, spaces, dots, commas and underscores part them. */
    private val CHUNK = Regex("""(?<=[\[(])[^\s\[\]()\{\}]+(?=[\])])|[Hh][. ]26[45](?:-[A-Za-z0-9]+)?|[A-Za-z+]*\d\.\d(?!\d)|[^\s._,()\[\]\{\}]+""")
    private val SEASON_EPISODE = Regex("""(?<![A-Za-z0-9])S(\d{1,2})[ ._-]?E(\d{1,3})(?:-?E?\d{1,3})*(?![0-9])""", RegexOption.IGNORE_CASE)
    private const val SEASON_NAMES = "seasons?|stagion[ei]|temporadas?|saisons?|staffeln?"
    private val SEASON_RANGE = Regex("""(?<![A-Za-z0-9])(?:S\d{1,2}\s*-\s*S\d{1,2}|S\d{2}-\d{2}|(?:$SEASON_NAMES)[ ._-]*\d{1,2}\s*[-,&+]\s*\d{1,2}(?!\d))(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)
    private val SEASON_S = Regex("""(?<![A-Za-z0-9])S(\d{1,2})(?=E\d|[^A-Za-z0-9]|$)""", RegexOption.IGNORE_CASE)
    private val SEASON_WORD = Regex("""(?<![A-Za-z])(?:$SEASON_NAMES)[ ._-]*(\d{1,2})(?!\d)""", RegexOption.IGNORE_CASE)
    private val SEASON_BEFORE = Regex("""(?<!\d)(\d{1,2})[^\s\d]?[ ._-]+(?:temporada|season|stagione|saison|staffel)(?![A-Za-z])""", RegexOption.IGNORE_CASE)
    /** Any way of saying which seasons or episode: the season folder and file name say it now. */
    private val SEASON_ANY = Regex(
        """(?<![A-Za-z0-9])S\d{1,2}(?:[ ._-]?E\d{1,3}(?:-?E?\d{1,3})*|\s*-\s*S?\d{1,2})?(?![A-Za-z0-9])""" +
            """|(?<![A-Za-z])(?:$SEASON_NAMES)[ ._-]*\d{1,2}(?:\s*[-,&+]\s*\d{1,2}(?!\d))*""" +
            """|(?<!\d)\d{1,2}[^\s\d]?[ ._-]+(?:temporada|season|stagione|saison|staffel)(?![A-Za-z])""", RegexOption.IGNORE_CASE)
    private val YEARS = Regex("""(?<!\d)(?:19|20)\d\d\s*-\s*(?:(?:19|20)\d\d|\d\d)(?!\d)""")
    private val SITE_ANY = Regex("""(?<![A-Za-z0-9])(?:www\.[A-Za-z0-9-]+\.[A-Za-z]{2,6}|[A-Za-z0-9-]{3,}\.(?:com|org|net|to|cc|me|ws|info|xyz|site|lol|mx|bz))(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)
    private val EMPTY_BRACKETS = Regex("""[(\[\{][\s._,-]*[)\]\}]""")
    private val OPEN_GAP = Regex("""([(\[\{])[\s._,-]+""")
    private val CLOSE_GAP = Regex("""[\s._,-]+([)\]\}])""")
}
