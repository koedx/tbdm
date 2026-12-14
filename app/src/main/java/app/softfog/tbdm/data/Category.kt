package app.softfog.tbdm.data

/**
 * Auto-sorting (D-066, spec 17-auto-sorting.md): the folder a torrent goes under, between its
 * destination and its torrent folder. [folder] is null for [None] (no sorting folder). Stored by
 * [name] in `torrent_category`.
 */
@kotlinx.serialization.Serializable
enum class Category(val folder: String?, val label: String) {
    Shows("Shows", "Shows"),
    Movies("Movies", "Movies"),
    Audiobooks("Audiobooks", "Audiobooks"),
    Other("Other", "Other"),
    None(null, "No sorting folder");

    companion object {
        fun of(name: String?): Category? = entries.firstOrNull { it.name == name }
    }
}

/**
 * Decides a torrent's category from its file names and sizes as TorBox lists them (media metadata
 * exists only after a download). Rules, first match wins (spec 17-auto-sorting.md, ids in [Rule]):
 * 1. Show: an episode token in a video file name, or a season token in a folder name.
 * 2. Show: three or more video files with a long common name and different numbers.
 * 3. Audiobook: no video, at least 80% of the bytes in audio files, and an .m4b file, a name token
 *    (audiobook, unabridged, narrated by, read by, chapter), audio files over 30 MB on average, or
 *    three or more audio files named alike that differ only in their numbers (D-126).
 * 4. Movie: one video file holds at least 70% of the bytes.
 * 5. Other.
 * Samples and extras (a "sample" token, or a folder such as Extras or Featurettes) are ignored for
 * the video rules. Pure, so it is covered by JVM tests.
 *
 * [explain] is the detector: it measures every rule and records each measurement as a [Check], so
 * Copy sort diagnostics (D-126) prints exactly what decided. [classify] is its category. A new rule
 * or signal goes into [explain] as a [Check]; `CategorizerTest` fails when a [Rule] is never
 * measured or the spec's rule list differs from [Rule].
 */
object Categorizer {
    data class Entry(val path: String, val size: Long)

    /** The rules in order, with the ids that spec 17-auto-sorting.md and the diagnostics use. */
    enum class Rule(val id: String, val category: Category) {
        ShowEpisode("show-episode", Category.Shows),
        ShowSeries("show-series", Category.Shows),
        Audiobook("audiobook", Category.Audiobooks),
        Movie("movie", Category.Movies),
        Fallback("other", Category.Other),
    }

    /** One measurement: [signal] within [rule], what was found, and whether it holds. */
    data class Check(val rule: Rule, val signal: String, val found: String, val holds: Boolean)

    /** The category, the rule that decided it (null for no files) and every measurement, in rule order. */
    data class Verdict(val category: Category, val decidedBy: Rule?, val checks: List<Check>)

    val VIDEO = setOf("mkv", "mp4", "avi", "m4v", "mov", "wmv", "ts", "m2ts", "webm", "mpg", "mpeg", "flv", "vob")
    val AUDIO = setOf("m4b", "mp3", "m4a", "flac", "opus", "aac")
    private val EXTRAS_FOLDERS = setOf("sample", "samples", "extras", "extra", "featurettes", "featurette", "trailers", "bonus", "behind the scenes", "deleted scenes")

    private val EPISODE = listOf(
        Regex("""\bs\d{1,2} *e\d{1,3}\b"""),
        Regex("""\b\d{1,2}x\d{2,3}\b"""),
        Regex("""\b(episode|ep) *\d{1,3}\b"""),
    )
    private val SEASON = listOf(Regex("""\bseason *\d{1,2}\b"""), Regex("""\bs\d{1,2}\b"""))
    val AUDIOBOOK_TOKENS = listOf("audiobook", "unabridged", "narrated by", "read by", "chapter")
    private val SAMPLE = Regex("""\bsample\b""")
    private val DIGITS = Regex("""\d+""")
    private val LETTERS = Regex("""\p{L}""")
    /** Templates too generic to tell a book from an untagged CD rip. */
    private val GENERIC_TEMPLATES = setOf("track #", "#", "cd #", "disc #", "disk #")

    const val AUDIO_SHARE = 0.80
    const val MOVIE_SHARE = 0.70
    /** About 40 minutes of audio at typical audiobook bitrates; music tracks are 3–6 minutes. */
    const val LONG_AUDIO_BYTES = 30L * 1000 * 1000
    /** Characters a numbered series' names must share before the number. */
    const val SERIES_PREFIX = 4
    /** Audio files that must share one name template ("Book - ##") for a numbered book (D-126). */
    const val BOOK_PARTS = 3
    /** Share of the audio files that template must cover. */
    const val BOOK_PARTS_SHARE = 0.80
    /** Letters a book template needs, so "01.mp3" or "Track 01" alone don't count. */
    const val BOOK_TEMPLATE_LETTERS = 4

    fun classify(files: List<Entry>): Category = explain(files).category

    fun explain(files: List<Entry>): Verdict {
        val checks = ArrayList<Check>()
        fun check(rule: Rule, signal: String, found: String, holds: Boolean) = holds.also { checks += Check(rule, signal, found, it) }
        if (files.isEmpty()) return Verdict(Category.Other, null, listOf(Check(Rule.Fallback, "files", "TorBox lists no files", true)))

        val total = files.sumOf { it.size }.coerceAtLeast(1)
        val videos = files.filter { ext(it.path) in VIDEO }
        val main = videos.filterNot(::isExtra)
        val audio = files.filter { ext(it.path) in AUDIO }
        val audioBytes = audio.sumOf { it.size }

        // 1. Episode token in a video file name, or a season token in a folder name.
        val episode = main.firstOrNull { f -> EPISODE.any { it.containsMatchIn(words(fileName(f.path))) } }
        val season = main.firstOrNull { f -> folders(f.path).any { d -> SEASON.any { it.containsMatchIn(words(d)) } } }
        val r1a = check(Rule.ShowEpisode, "episode token in a video name", episode?.let { fileName(it.path) } ?: "none in ${main.size} videos (${videos.size - main.size} extras ignored)", episode != null)
        val r1b = check(Rule.ShowEpisode, "season token in a folder", season?.let { folders(it.path).joinToString("/") } ?: "none", season != null)
        // 2. A numbered series of three or more videos.
        val series = seriesPrefix(main.map { stem(fileName(it.path)) })
        val r2 = check(Rule.ShowSeries, "3+ videos numbered after a shared name", series?.let { "\"${it.first}\" ×${it.second}" } ?: "no (${main.size} videos)", series != null)
        // 3. Audiobook: gates, then any one sign.
        val a1 = check(Rule.Audiobook, "no video files", "${videos.size} video", videos.isEmpty())
        val share = audioBytes.toDouble() / total
        val a2 = check(Rule.Audiobook, "audio ≥ ${pct(AUDIO_SHARE)} of bytes", "${audio.size} audio files, ${pct(share)} of bytes", audio.isNotEmpty() && share >= AUDIO_SHARE)
        val m4b = audio.count { ext(it.path) == "m4b" }
        val names = files.joinToString("\n") { words(it.path) }
        val tokens = AUDIOBOOK_TOKENS.filter { it in names }
        val avg = if (audio.isEmpty()) 0L else audioBytes / audio.size
        val book = bookTemplate(audio.map { stem(fileName(it.path)) })
        val signs = listOf(
            check(Rule.Audiobook, "sign: .m4b file", "$m4b", m4b > 0),
            check(Rule.Audiobook, "sign: name token", tokens.joinToString().ifEmpty { "none" }, tokens.isNotEmpty()),
            check(Rule.Audiobook, "sign: audio average > ${mb(LONG_AUDIO_BYTES)}", mb(avg), avg > LONG_AUDIO_BYTES),
            check(Rule.Audiobook, "sign: ${BOOK_PARTS}+ audio files named alike, numbers differ (≥ ${pct(BOOK_PARTS_SHARE)})", book?.let { "\"${it.first}\" ${it.second} of ${audio.size}" } ?: "no", book?.let { it.second >= BOOK_PARTS && it.second >= BOOK_PARTS_SHARE * audio.size } ?: false),
        )
        // 4. One main video holds most of the bytes.
        val biggest = main.maxByOrNull { it.size }
        val r4 = check(Rule.Movie, "biggest main video ≥ ${pct(MOVIE_SHARE)} of bytes", biggest?.let { "${fileName(it.path)}, ${pct(it.size.toDouble() / total)}" } ?: "no video", biggest != null && biggest.size >= MOVIE_SHARE * total)
        check(Rule.Fallback, "nothing above matched", "", true)

        val decided = when {
            r1a || r1b -> Rule.ShowEpisode
            r2 -> Rule.ShowSeries
            a1 && a2 && signs.any { it } -> Rule.Audiobook
            r4 -> Rule.Movie
            else -> Rule.Fallback
        }
        return Verdict(decided.category, decided, checks)
    }

    /** True when three or more names share a prefix of at least [SERIES_PREFIX] characters and differ by the number after it. */
    fun numberedSeries(names: List<String>): Boolean = seriesPrefix(names) != null

    /** The shared prefix of the largest numbered series and how many numbers it has, if 3 or more. */
    private fun seriesPrefix(names: List<String>): Pair<String, Int>? {
        if (names.size < 3) return null
        val numbers = HashMap<String, MutableSet<Long>>()
        for (n in names) {
            for (m in DIGITS.findAll(n)) {
                val prefix = n.substring(0, m.range.first)
                if (prefix.trim().length < SERIES_PREFIX) continue
                val value = m.value.takeLast(9).toLong()
                numbers.getOrPut(prefix.lowercase()) { HashSet() } += value
            }
        }
        return numbers.maxByOrNull { it.value.size }?.takeIf { it.value.size >= 3 }?.let { it.key.trim() to it.value.size }
    }

    /**
     * The commonest name template among audio files ("fallout ( expeditionary force #) #" for
     * "Fallout ( Expeditionary Force 13) - 01.mp3") and how many distinct names follow it (D-126).
     * Null when the template is generic ([GENERIC_TEMPLATES], under [BOOK_TEMPLATE_LETTERS] letters).
     */
    fun bookTemplate(stems: List<String>): Pair<String, Int>? {
        val groups = stems.map { words(it).trim() }.distinct().groupBy { DIGITS.replace(it, "#") }
        val best = groups.maxByOrNull { it.value.size } ?: return null
        if (best.key in GENERIC_TEMPLATES || LETTERS.findAll(best.key).count() < BOOK_TEMPLATE_LETTERS) return null
        return best.key to best.value.size
    }

    private fun isExtra(f: Entry): Boolean =
        SAMPLE.containsMatchIn(words(fileName(f.path))) || folders(f.path).any { words(it) in EXTRAS_FOLDERS }

    fun ext(path: String): String = fileName(path).substringAfterLast('.', "").lowercase()
    private fun fileName(path: String): String = path.substringAfterLast('/')
    private fun stem(name: String): String = name.substringBeforeLast('.')
    private fun folders(path: String): List<String> = path.split('/').dropLast(1).filter { it.isNotEmpty() }
    private fun pct(x: Double): String = "${Math.round(x * 1000) / 10.0}%"
    private fun mb(bytes: Long): String = "${Math.round(bytes / 100_000.0) / 10.0} MB"

    /** Lower case with dots, underscores, dashes and runs of spaces as one space, so `\b` sees scene names' words. */
    private fun words(s: String): String = s.lowercase().replace(SEPARATORS, " ")
    private val SEPARATORS = Regex("""[._\-\s]+""")
}
