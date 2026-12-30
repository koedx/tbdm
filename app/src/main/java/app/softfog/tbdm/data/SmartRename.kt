package app.softfog.tbdm.data

import app.softfog.tbdm.ui.names.ReleaseName

/**
 * Smart rename (D-143): a show's episode whose file name doesn't say which episode of which show it
 * is (`ATLA S02 (2022, 720p)/1 - Pilot.mp4`) gets the name players read: `{title} S{season}E{episode}`
 * and then the rest of its old name word for word (`ATLA S02E01 Pilot.mp4`). Nothing is dropped;
 * what the folders say (`2022 720p`) Tidy paths writes on the season folder ([TidyShows]). A
 * subtitle, .nfo or picture with the same stem or number gets the video's new stem, keeping a language
 * tag (`1.en.srt` → `ATLA S02E01 Pilot.en.srt`). Pure, so it is covered by JVM tests
 * (`SmartRenameTest`). Names are stored per file (`file_name`) and read by [Placement], so every
 * place that works out a location agrees; only files not started are renamed.
 */
object SmartRename {
    const val ASK = "ask"
    const val ALWAYS = "always"
    const val NEVER = "never"
    /** [FileNameEntity.source] of a smart rename's rows, and of a torrent's decision to keep names. */
    const val SOURCE = "smart"
    const val KEPT = "kept"

    /** One suggestion: TorBox path, the new name, ticked when it is safe, else why not. */
    data class Suggestion(val path: String, val old: String, val new: String?, val ok: Boolean, val why: String? = null)

    /**
     * Suggestions for a torrent of [category] in show folder [show], its files by TorBox path;
     * empty when no file needs one. Videos come first, then their matching files.
     */
    fun suggest(paths: List<String>, category: Category, show: ShowPlace?, torrentName: String): List<Suggestion> {
        if (category != Category.Shows || show == null) return emptyList()
        val title = show.show.replace(YEAR_SUFFIX, "").trim().ifEmpty { return emptyList() }
        val videos = paths.filter { isVideo(it) && !isExtra(it) }
        if (videos.isEmpty()) return emptyList()
        fun folderSeason(path: String) = (path.split('/').dropLast(1).reversed() + torrentName).firstNotNullOfOrNull { TidyShows.seasonOf(it) }
        // "Show - 39" may count across seasons: such numbers are trusted only where they start at 0 or 1.
        val written = videos.associateWith { episodeText(it.substringAfterLast('/')) }
        val counted = videos.filter { written[it]?.leading == false }.groupBy { it.substringBeforeLast('/', "") }
            .filterValues { g -> g.minOf { written.getValue(it)!!.episode } <= 1 }.values.flatten().toSet()
        val showSeason = SEASON_FOLDER.find(show.folder)?.groupValues?.get(1)?.toInt()
        val out = ArrayList<Suggestion>()
        val stems = HashMap<String, String>()     // old stem → new stem, for matching files
        val numbers = HashMap<Int, String>()      // episode number → new stem
        for (v in videos) {
            val name = v.substringAfterLast('/')
            val info = ReleaseName.parse(name)
            // A name that already says which episode of which show needs nothing.
            if (info != null && info.episodes.isNotEmpty() && info.season != null && hasLetters(info.title)) continue
            val text = written[v]?.takeIf { it.leading || v in counted }
            val episode = info?.episodes?.firstOrNull() ?: text?.episode
            val season = info?.season ?: text?.season ?: folderSeason(v) ?: showSeason
            if (episode == null || season == null) {
                out += Suggestion(v, name, null, false, if (episode == null) "no episode number in the name" else "no season in the name or its folders")
                continue
            }
            val old = name.substringBeforeLast('.')
            val said = info?.episodes?.firstOrNull()?.let { SXE.find(old)?.range } ?: text?.range
            val stem = "$title S${pad(season)}E${pad(episode)}" + rest(old, said, title)
            val ext = name.substringAfterLast('.', "")
            out += Suggestion(v, name, "$stem.$ext", true)
            stems[name.substringBeforeLast('.')] = stem
            numbers[episode] = stem
        }
        // Matching files: same stem (a language tag may follow), or the same number.
        for (p in paths) {
            if (p in videos) continue
            val name = p.substringAfterLast('/')
            if (ext(name) !in COMPANIONS) continue
            val stem = name.substringBeforeLast('.')
            val hit = stems.entries.firstOrNull { (old, _) -> stem == old || stem.startsWith("$old.") }
            val newStem: String; val tail: String
            if (hit != null) { newStem = hit.value; tail = stem.removePrefix(hit.key) }
            else {
                val n = bareNumber(name) ?: continue
                newStem = numbers[n] ?: continue
                tail = stem.substringAfter('.', "").let { if (it.isEmpty()) "" else ".$it" }
            }
            out += Suggestion(p, name, newStem + tail + "." + name.substringAfterLast('.'), true)
        }
        if (out.none { it.new != null }) return emptyList()
        // Two files would meet: neither is ticked.
        val clash = out.filter { it.new != null }.groupBy { it.path.substringBeforeLast('/', "") + "/" + it.new!!.lowercase() }.filterValues { it.size > 1 }.values.flatten().map { it.path }.toSet()
        return out.map { if (it.path in clash) it.copy(ok = false, why = "another file would get the same name") else it }
    }

    /** [stem] without its episode number at [said] and the show's [title], both in front of it now. */
    private fun rest(stem: String, said: IntRange?, title: String): String {
        var s = if (said == null) stem else stem.replaceRange(said, " ")
        // The title goes only where it stands as whole words.
        val at = Regex("(?<![\\p{L}\\p{N}])" + title.split(Regex("""[^\p{L}\p{N}]+""")).filter { it.isNotEmpty() }.joinToString("""[\s._-]+""") + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE).find(s)
        if (at != null) s = s.replaceRange(at.range, " ")
        s = s.replace(Regex("""[(\[]\s*[)\]]"""), " ").replace(Regex("""\s{2,}"""), " ").trim(' ', '-', '.', '_', ',')
        return if (s.isEmpty()) "" else " $s"
    }

    private class Written(val season: Int?, val episode: Int, val range: IntRange, val leading: Boolean)

    /** The episode a name states without SxxEyy: "1", "Ep.01", "S6 - 01", "S2 Ep 05", "Season 5 - 03", "Show - 04". */
    private fun episodeText(name: String): Written? {
        val stem = name.substringBeforeLast('.')
        SEASON_DASH.find(stem)?.let { return Written(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.range, false) }
        (LEADING.find(stem) ?: EPISODE_WORD.find(stem))?.let { m -> val g = m.groups[1]!!; return Written(null, g.value.toInt(), m.range.first..g.range.last, true) }
        return (EPISODE_INSIDE.find(stem) ?: DASH_NUMBER.find(stem))?.let { Written(null, it.groupValues[1].toInt(), it.range, false) }
    }

    /** "1.mp4", "01 - Pilot.mkv", "Episode 3.mkv": the number a bare episode name starts with. */
    fun bareNumber(name: String): Int? {
        val stem = name.substringBeforeLast('.')
        return (LEADING.find(stem) ?: EPISODE_WORD.find(stem))?.groupValues?.get(1)?.toIntOrNull()
    }

    private fun pad(n: Int) = n.toString().padStart(2, '0')
    private fun hasLetters(s: String) = s.count { it.isLetter() } >= 2
    private fun ext(name: String) = name.substringAfterLast('.', "").lowercase()
    private fun isVideo(path: String) = ext(path) in Categorizer.VIDEO
    private fun isExtra(path: String) = path.split('/').dropLast(1).any { it.lowercase() in EXTRAS } || path.lowercase().contains("sample")

    private val YEAR_SUFFIX = Regex("""\s*\(\d{4}\)$""")
    private val SEASON_FOLDER = Regex("""Season (\d{1,2})$""")
    private val LEADING = Regex("""^(\d{1,3})(?:\D|$)""")
    private val SXE = Regex("""(?<![A-Za-z0-9])(?:S\d{1,2}[ ._-]?)?E\d{1,3}(?:(?:[ ._-]?E|-)\d{1,3})*(?!\d)|(?<!\d)\d{1,2}x\d{1,3}(?!\d)""", RegexOption.IGNORE_CASE)
    private val SEASON_DASH = Regex("""(?<![A-Za-z0-9])S(?:eason )?(\d{1,2})(?:[ ._]*-[ ._]*|[ ._]+)(?:(?:Ep|Episode)[ ._-]*)?(\d{1,3})(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)
    private val EPISODE_INSIDE = Regex("""(?<![A-Za-z])(?:Episode|Ep)[ ._-]?(\d{1,3})(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)
    private val DASH_NUMBER = Regex(""" - (\d{1,3})(?![A-Za-z0-9])""")
    private val EPISODE_WORD = Regex("""^(?:Episode|Ep)[ ._-]?(\d{1,3})\b""", RegexOption.IGNORE_CASE)
    private val COMPANIONS = setOf("srt", "ass", "ssa", "sub", "idx", "vtt", "sup", "nfo", "jpg", "jpeg", "png")
    private val EXTRAS = setOf("sample", "samples", "extras", "extra", "featurettes", "featurette", "trailers", "bonus")
}
