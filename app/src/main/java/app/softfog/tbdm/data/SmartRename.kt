package app.softfog.tbdm.data

import app.softfog.tbdm.ui.names.ReleaseInfo
import app.softfog.tbdm.ui.names.ReleaseName

/**
 * Smart rename (D-143): a show's episode whose file name lacks the facts its folders hold
 * (`ATLA S02 (2022, 720p)/1.mp4`) gets a name that carries them: `{title} S{season}E{episode}
 * {facts}` (`ATLA S02E01 720p.mp4`). Release facts are kept, never dropped (D-133's rule), so the
 * pack folder then only restates its files and Tidy paths (D-142) can drop it. A subtitle, .nfo or
 * picture with the same stem or number as a video gets the video's new stem, keeping a language
 * tag (`1.en.srt` → `ATLA S02E01 720p.en.srt`). Pure, so it is covered by JVM tests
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
        // What a file's folders say, innermost first, then the torrent's name.
        fun folderInfo(path: String) = (path.split('/').dropLast(1).reversed() + torrentName).mapNotNull { ReleaseName.parse(it) }
        val showSeason = SEASON_FOLDER.find(show.folder)?.groupValues?.get(1)?.toInt()
        val out = ArrayList<Suggestion>()
        val stems = HashMap<String, String>()     // old stem → new stem, for matching files
        val numbers = HashMap<Int, String>()      // episode number → new stem
        for (v in videos) {
            val name = v.substringAfterLast('/')
            val info = ReleaseName.parse(name)
            // A name that already says which episode of which show needs nothing.
            if (info != null && info.episodes.isNotEmpty() && info.season != null && hasLetters(info.title)) continue
            val episode = info?.episodes?.firstOrNull() ?: bareNumber(name)
            val folders = folderInfo(v)
            val season = info?.season ?: folders.firstNotNullOfOrNull { f -> f.season?.takeIf { f.seasonTo == null } } ?: showSeason
            if (episode == null || season == null) {
                out += Suggestion(v, name, null, false, if (episode == null) "no episode number in the name" else "no season in the name or its folders")
                continue
            }
            val facts = facts(folders, info)
            val stem = listOf(title, "S" + pad(season) + "E" + pad(episode)).plus(facts.first).joinToString(" ") + (facts.second?.let { "-$it" } ?: "")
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
        // Two files would meet: neither is ticked.
        val clash = out.filter { it.new != null }.groupBy { it.path.substringBeforeLast('/', "") + "/" + it.new!!.lowercase() }.filterValues { it.size > 1 }.values.flatten().map { it.path }.toSet()
        return out.map { if (it.path in clash) it.copy(ok = false, why = "another file would get the same name") else it }
    }

    /** Facts the folders hold that the file's name lacks, and the release group: kept in the new name. */
    private fun facts(folders: List<ReleaseInfo>, file: ReleaseInfo?): Pair<List<String>, String?> {
        fun pick(f: (ReleaseInfo) -> String?) = file?.let(f) ?: folders.firstNotNullOfOrNull(f)
        val list = listOfNotNull(pick { it.resolution }, pick { it.source }, pick { it.codec }, pick { it.hdr }, pick { it.audio }, pick { it.edition })
        return list to pick { it.group }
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
    private val EPISODE_WORD = Regex("""^(?:Episode|Ep)[ ._-]?(\d{1,3})\b""", RegexOption.IGNORE_CASE)
    private val COMPANIONS = setOf("srt", "ass", "ssa", "sub", "idx", "vtt", "sup", "nfo", "jpg", "jpeg", "png")
    private val EXTRAS = setOf("sample", "samples", "extras", "extra", "featurettes", "featurette", "trailers", "bonus")
}
