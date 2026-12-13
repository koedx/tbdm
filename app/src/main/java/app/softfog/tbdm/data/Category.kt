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
 * exists only after a download). Rules, first match wins (spec 17-auto-sorting.md):
 * 1. Show: an episode token in a video file name, or a season token in a folder name.
 * 2. Show: three or more video files with a long common name and different numbers.
 * 3. Audiobook: no video, at least 80% of the bytes in audio files, and an .m4b file, a name token
 *    (audiobook, unabridged, narrated by, read by) or audio files over 30 MB on average.
 * 4. Movie: one video file holds at least 70% of the bytes.
 * 5. Other.
 * Samples and extras (a "sample" token, or a folder such as Extras or Featurettes) are ignored for
 * the video rules. Pure, so it is covered by JVM tests.
 */
object Categorizer {
    data class Entry(val path: String, val size: Long)

    private val VIDEO = setOf("mkv", "mp4", "avi", "m4v", "mov", "wmv", "ts", "m2ts", "webm", "mpg", "mpeg", "flv", "vob")
    private val AUDIO = setOf("m4b", "mp3", "m4a", "flac", "opus", "aac")
    private val EXTRAS_FOLDERS = setOf("sample", "samples", "extras", "extra", "featurettes", "featurette", "trailers", "bonus", "behind the scenes", "deleted scenes")

    private val EPISODE = listOf(
        Regex("""\bs\d{1,2} *e\d{1,3}\b"""),
        Regex("""\b\d{1,2}x\d{2,3}\b"""),
        Regex("""\b(episode|ep) *\d{1,3}\b"""),
    )
    private val SEASON = listOf(Regex("""\bseason *\d{1,2}\b"""), Regex("""\bs\d{1,2}\b"""))
    private val AUDIOBOOK_TOKENS = listOf("audiobook", "unabridged", "narrated by", "read by")
    private val SAMPLE = Regex("""\bsample\b""")
    private val DIGITS = Regex("""\d+""")

    const val AUDIO_SHARE = 0.80
    const val MOVIE_SHARE = 0.70
    /** About 40 minutes of audio at typical audiobook bitrates; music tracks are 3–6 minutes. */
    const val LONG_AUDIO_BYTES = 30L * 1000 * 1000
    /** Characters a numbered series' names must share before the number. */
    const val SERIES_PREFIX = 4

    fun classify(files: List<Entry>): Category {
        if (files.isEmpty()) return Category.Other
        val total = files.sumOf { it.size }.coerceAtLeast(1)
        val videos = files.filter { ext(it.path) in VIDEO }
        val main = videos.filterNot(::isExtra)

        // 1. Episode token in a video file name, or a season token in a folder name.
        if (main.any { f -> EPISODE.any { it.containsMatchIn(words(fileName(f.path))) } }) return Category.Shows
        if (main.isNotEmpty() && main.any { f -> folders(f.path).any { d -> SEASON.any { it.containsMatchIn(words(d)) } } }) return Category.Shows
        // 2. A numbered series of three or more videos.
        if (numberedSeries(main.map { stem(fileName(it.path)) })) return Category.Shows
        // 3. Audiobook.
        if (videos.isEmpty()) {
            val audio = files.filter { ext(it.path) in AUDIO }
            val audioBytes = audio.sumOf { it.size }
            if (audio.isNotEmpty() && audioBytes >= AUDIO_SHARE * total) {
                val names = files.joinToString("\n") { words(it.path) }
                val m4b = audio.any { ext(it.path) == "m4b" }
                val token = AUDIOBOOK_TOKENS.any { it in names }
                val long = audioBytes / audio.size > LONG_AUDIO_BYTES
                if (m4b || token || long) return Category.Audiobooks
            }
        }
        // 4. One main video holds most of the bytes.
        val biggest = main.maxByOrNull { it.size }
        if (biggest != null && biggest.size >= MOVIE_SHARE * total) return Category.Movies
        return Category.Other
    }

    /** True when three or more names share a prefix of at least [SERIES_PREFIX] characters and differ by the number after it. */
    fun numberedSeries(names: List<String>): Boolean {
        if (names.size < 3) return false
        val numbers = HashMap<String, MutableSet<Long>>()
        for (n in names) {
            for (m in DIGITS.findAll(n)) {
                val prefix = n.substring(0, m.range.first)
                if (prefix.trim().length < SERIES_PREFIX) continue
                val value = m.value.takeLast(9).toLong()
                numbers.getOrPut(prefix.lowercase()) { HashSet() } += value
            }
        }
        return numbers.values.any { it.size >= 3 }
    }

    private fun isExtra(f: Entry): Boolean =
        SAMPLE.containsMatchIn(words(fileName(f.path))) || folders(f.path).any { words(it) in EXTRAS_FOLDERS }

    private fun ext(path: String): String = fileName(path).substringAfterLast('.', "").lowercase()
    private fun fileName(path: String): String = path.substringAfterLast('/')
    private fun stem(name: String): String = name.substringBeforeLast('.')
    private fun folders(path: String): List<String> = path.split('/').dropLast(1).filter { it.isNotEmpty() }

    /** Lower case with dots, underscores, dashes and runs of spaces as one space, so `\b` sees scene names' words. */
    private fun words(s: String): String = s.lowercase().replace(SEPARATORS, " ")
    private val SEPARATORS = Regex("""[._\-\s]+""")
}
