package app.softfog.tbdm.data

import app.softfog.tbdm.ui.names.ReleaseInfo
import app.softfog.tbdm.ui.names.ReleaseName

/**
 * A smart show folder (D-137, spec 17-auto-sorting.md, Show folders): torrents whose name matches
 * [pattern] go into the folder [template] names. The template's `{tokens}` are the pattern's named
 * groups, with `{title}`, `{year}` and `{season}` filled from the release-name parser when the
 * pattern has no group of that name. Kept in the library's meta table as JSON ([ShowFolders.META_RULES]).
 */
@kotlinx.serialization.Serializable
data class ShowRule(
    val id: Long, val pattern: String, val template: String = ShowFolders.DEFAULT_TEMPLATE,
    /** Names the user marked "must match" or "must not" in the rule tester; since 0.7.43. */
    val examples: List<RuleExample> = emptyList(),
)

/** A name a show rule must match, or must not ([matches] false). */
@kotlinx.serialization.Serializable
data class RuleExample(val name: String, val matches: Boolean)

/**
 * Where a torrent goes inside `Shows/`: [folder] is a path below the sorting folder ("Severance (2022)",
 * or "Severance (2022)/Season 02" for a single episode). [flat] drops TorBox's torrent folder, so a
 * single episode's files sit straight in its season folder. [rule] is the smart folder that matched.
 */
data class ShowPlace(val folder: String, val flat: Boolean, val rule: Long? = null, val why: String = "") {
    /** The show's own folder, without the season. */
    val show: String get() = folder.substringBefore('/')
}

/**
 * Show folders (D-137): one folder per show under `Shows/`, so episodes added one torrent at a
 * time land together with the season packs of the same show. Pure, so it is covered by JVM tests
 * (`ShowFoldersTest`).
 *
 * - A torrent counts as a show's when its category is Shows and its name (else its main video's)
 *   gives a title and a season or episode, or a smart folder's pattern matches.
 * - A single episode (one main video) goes to `<show>/Season NN/` without its torrent folder; a
 *   season pack keeps its torrent folder inside `<show>/`.
 * - A detected show joins an existing show folder with the same title ([key]), so a name with the
 *   year and one without still meet.
 */
object ShowFolders {
    const val DEFAULT_TEMPLATE = "{title} ({year})"
    const val META_RULES = "show_rules"
    const val META_ON = "show_folders"

    /** Stored in `torrent_category.showSource`. */
    const val SOURCE_AUTO = "auto"
    const val SOURCE_USER = "user"

    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    fun decodeRules(text: String?): List<ShowRule> =
        text?.let { runCatching { json.decodeFromString<List<ShowRule>>(it) }.getOrNull() }.orEmpty()

    fun encodeRules(rules: List<ShowRule>): String = json.encodeToString(rules)

    /** [rules] with [rule] in the place it had (the first match wins, so an edit keeps the order), or last when it is new. */
    fun put(rules: List<ShowRule>, rule: ShowRule): List<ShowRule> =
        if (rules.any { it.id == rule.id }) rules.map { if (it.id == rule.id) rule else it } else rules + rule

    // ---- detection ----

    /**
     * Where a torrent of category Shows goes, or null when its name gives no show (it then keeps
     * its own folder under `Shows/`, as before show folders). [existing] are the show folders
     * already in use, so a new one joins a folder of the same title. [legacy] reads names as before
     * 0.7.41, for torrents whose files are already on disk under what it gave.
     */
    fun detect(torrentName: String, files: List<Categorizer.Entry>, rules: List<ShowRule>, existing: Collection<String> = emptyList(), legacy: Boolean = false): ShowPlace? {
        val parse: (String) -> ReleaseInfo? = if (legacy) ReleaseName::parseV1 else ReleaseName::parse
        val names = names(torrentName, files)
        val single = single(names, files)
        for (rule in rules) byRule(rule, names, single, parse)?.let { return it }
        for (n in names) {
            val r = parse(n) ?: continue
            if (r.season == null && r.episodes.isEmpty()) continue
            if (LETTERS.findAll(r.title).count() < 2) continue
            val t = tokens(emptyMap(), n, parse)
            val folder = render(DEFAULT_TEMPLATE, t) ?: continue
            // The file's own name is what players read, so its season decides over the torrent's.
            val season = (if (legacy) null else names.last().let(parse)?.takeIf { it.episodes.isNotEmpty() }?.season?.toString()) ?: t["season"]
            return place(join(folder, existing), single, season, null, "parsed \"${r.title}\"" + (r.year?.let { " ($it)" } ?: "") + " from $n")
        }
        return if (legacy) null else fromEpisodes(files, existing)
    }

    /**
     * The show every episode of a pack names, when the torrent's own name gives no season
     * ("Breaking Bad Complete Series" holding `Breaking Bad S01E01.mkv` …); null unless they agree.
     */
    private fun fromEpisodes(files: List<Categorizer.Entry>, existing: Collection<String>): ShowPlace? {
        // Videos that name no episode (an uploader's clip) don't count, unless they are the most.
        val names = mainVideos(files).map { it.path.substringAfterLast('/') }
        val named = names.filter { n -> ReleaseName.parse(n)?.let { r -> r.season != null && r.episodes.isNotEmpty() && LETTERS.findAll(r.title).count() >= 2 } == true }
        if (named.size < 2 || named.size * 2 < names.size) return null
        val folders = named.map { n -> render(DEFAULT_TEMPLATE, tokens(emptyMap(), n)) ?: return null }
        if (folders.map(::key).distinct().size != 1) return null
        // Episode years can differ from the show's; one all names share is the show's.
        val folder = folders.distinct().singleOrNull() ?: YEAR_END.replace(folders.first(), "")
        return ShowPlace(join(folder, existing), false, null, "the episodes' names say \"$folder\"")
    }

    /**
     * The show folder for tidying a torrent already in [stored]: a folder detected with a site's
     * name in it ("www UIndex org - Slow Horses") gives way to what the name says now; any other
     * stays as it is, and so does one the user chose or a show rule gave.
     */
    fun redetect(stored: ShowPlace, source: String?, torrentName: String, files: List<Categorizer.Entry>, rules: List<ShowRule>, existing: Collection<String>): ShowPlace {
        if (source != SOURCE_AUTO || stored.rule != null) return stored
        val then = detect(torrentName, files, emptyList(), legacy = true) ?: return stored
        val now = detect(torrentName, files, rules, existing) ?: return stored
        return if (key(then.show) == key(stored.show) && key(now.show) != key(stored.show)) now else stored
    }

    /** The names a show is read from: the torrent's, then its main video's when it has one. */
    internal fun names(torrentName: String, files: List<Categorizer.Entry>): List<String> =
        listOfNotNull(torrentName, mainVideos(files).singleOrNull()?.path?.substringAfterLast('/')).distinct()

    /** One main video with an episode in its name: a single episode, which goes to its season folder. */
    internal fun single(names: List<String>, files: List<Categorizer.Entry>): Boolean =
        mainVideos(files).size == 1 && names.any { n -> ReleaseName.parse(n)?.episodes?.isNotEmpty() == true }

    internal fun byRule(rule: ShowRule, names: List<String>, single: Boolean, parse: (String) -> ReleaseInfo? = ReleaseName::parse): ShowPlace? {
        val regex = compile(rule.pattern) ?: return null
        for (n in names) {
            val groups = match(regex, rule.pattern, n) ?: continue
            val t = tokens(groups, n, parse)
            val folder = render(rule.template, t) ?: continue
            return place(folder, single, t["season"], rule.id, "smart folder ${rule.id}: \"${rule.pattern}\"")
        }
        return null
    }

    /**
     * Where Collect into show… puts a torrent the user picked (D-137): by [rule] when its pattern
     * matches, else into [fallback], the show folder the sheet shows (a single episode still in its season).
     */
    fun collect(rule: ShowRule, torrentName: String, files: List<Categorizer.Entry>, fallback: String): ShowPlace {
        val names = names(torrentName, files)
        val single = single(names, files)
        byRule(rule, names, single)?.let { return it }
        return place(fallback, single, tokens(emptyMap(), names.first())["season"], rule.id.takeIf { compile(rule.pattern) != null }, "picked")
    }

    /** One row of the Collect sheet's live list. */
    data class Match(val torrentId: Long, val name: String, val folder: String?, val picked: Boolean, val decided: String?)

    /**
     * The Collect sheet's live list (D-137): the picked torrents, then every other torrent [rule]
     * matches, each with the folder it would get. [decided] gives a torrent's fixed show folder,
     * which a match alone doesn't change ("" = none).
     */
    fun preview(rule: ShowRule, torrents: List<Pair<Long, String>>, files: (Long) -> List<Categorizer.Entry>, picked: Set<Long>, fallback: String, decided: (Long) -> String?): List<Match> {
        val out = ArrayList<Match>()
        for ((id, name) in torrents) {
            val f = files(id)
            if (id in picked) { out += Match(id, name, collect(rule, name, f, fallback).folder, true, decided(id)); continue }
            val names = names(name, f)
            byRule(rule, names, single(names, f))?.let { out += Match(id, name, it.folder, false, decided(id)) }
        }
        return out.sortedWith(compareByDescending<Match> { it.picked }.thenBy { it.name.lowercase() })
    }

    private fun place(folder: String, single: Boolean, season: String?, rule: Long?, why: String): ShowPlace {
        val n = season?.toIntOrNull()
        return if (single && n != null) ShowPlace("$folder/${seasonFolder(n)}", true, rule, why) else ShowPlace(folder, false, rule, why)
    }

    fun seasonFolder(n: Int): String = "Season " + n.toString().padStart(2, '0')

    /** Videos that aren't samples or extras, as the category rules count them. */
    private fun mainVideos(files: List<Categorizer.Entry>): List<Categorizer.Entry> =
        files.filter { Categorizer.ext(it.path) in Categorizer.VIDEO }.filterNot { f ->
            val words = f.path.lowercase().replace(Regex("""[._\-\s]+"""), " ")
            SAMPLE.containsMatchIn(words.substringAfterLast('/')) || f.path.split('/').dropLast(1).any { it.lowercase() in EXTRAS }
        }

    private val SAMPLE = Regex("""\bsample\b""")
    private val EXTRAS = setOf("sample", "samples", "extras", "extra", "featurettes", "featurette", "trailers", "bonus", "behind the scenes", "deleted scenes")
    private val LETTERS = Regex("""\p{L}""")

    /** An existing folder of the same title, if exactly one; else [folder]. */
    fun join(folder: String, existing: Collection<String>): String {
        if (folder in existing) return folder
        val same = existing.filter { key(it) == key(folder) }.distinct()
        val yearA = YEAR_END.find(folder)?.groupValues?.get(1)
        return same.singleOrNull { e -> YEAR_END.find(e)?.groupValues?.get(1).let { it == null || yearA == null || it == yearA } } ?: folder
    }

    /** A show folder's title, in lower-case letters and digits only, without a trailing year. */
    fun key(folder: String): String = YEAR_END.replace(folder, "").lowercase().filter { it.isLetterOrDigit() }

    private val YEAR_END = Regex("""\s*\((\d{4})\)\s*$""")

    // ---- patterns and templates ----

    /** The pattern, or null when it doesn't compile. */
    fun compile(pattern: String): Regex? = if (pattern.isBlank()) null else runCatching { Regex(pattern) }.getOrNull()

    /** Why [pattern] doesn't compile, or null when it does. */
    fun patternError(pattern: String): String? = when {
        pattern.isBlank() -> "Enter a pattern"
        else -> runCatching { Regex(pattern); null }.getOrElse { e -> e.message?.lineSequence()?.firstOrNull() ?: "Not a valid pattern" }
    }

    /** The names of [pattern]'s named groups, in order: `(?<title>…)` gives `title`. */
    fun groupNames(pattern: String): List<String> = GROUP_NAME.findAll(pattern).map { it.groupValues[1] }.distinct().toList()

    private val GROUP_NAME = Regex("""\(\?<([A-Za-z][A-Za-z0-9]*)>""")

    /** [name]'s named groups when [regex] finds a match in it (case as the pattern says), else null. */
    fun match(regex: Regex, pattern: String, name: String): Map<String, String>? {
        val m = regex.find(name) ?: return null
        return groupNames(pattern).mapNotNull { g -> runCatching { m.groups[g]?.value }.getOrNull()?.let { g to it } }.toMap()
    }

    /**
     * The tokens a template can use for [name]: the pattern's [groups] (cleaned of dots and
     * underscores), then `title`, `year` and `season` from the release-name parser where the
     * pattern has none.
     */
    fun tokens(groups: Map<String, String>, name: String, parse: (String) -> ReleaseInfo? = ReleaseName::parse): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        groups.forEach { (k, v) -> tidy(v).takeIf { it.isNotEmpty() }?.let { out[k] = it } }
        val r = parse(name)
        if (r != null) {
            out.putIfAbsent("title", r.title)
            r.year?.let { out.putIfAbsent("year", it.toString()) }
            r.season?.let { out.putIfAbsent("season", it.toString()) }
        }
        out["season"]?.toIntOrNull()?.let { out["season"] = it.toString() }
        return out
    }

    /** Dots and underscores between words read as spaces, so `The.Office` gives "The Office". */
    private fun tidy(v: String): String = v.replace(Regex("""[._]+"""), " ").replace(Regex("""\s+"""), " ").trim(' ', '-')

    /**
     * [template] with its `{tokens}` filled from [tokens]; brackets left empty by a missing token go,
     * and characters a card's file system refuses are dropped. Null when nothing is left, or a token
     * isn't known (see [unknownTokens]).
     */
    fun render(template: String, tokens: Map<String, String>): String? {
        if (unknownTokens(template, tokens.keys + STANDARD).isNotEmpty()) return null
        var s = TOKEN.replace(template) { m -> tokens[m.groupValues[1]].orEmpty() }
        s = s.replace(Regex("""\(\s*\)|\[\s*\]"""), "")
        s = s.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), " ")
        s = s.replace(Regex("""\s+"""), " ").trim().trimEnd('.', ' ').trim(' ', '-', '·')
        return s.takeIf { it.any { c -> c.isLetterOrDigit() } }
    }

    /** `{tokens}` in [template] that are neither in [known] nor a standard one. */
    fun unknownTokens(template: String, known: Collection<String>): List<String> =
        TOKEN.findAll(template).map { it.groupValues[1] }.filter { it !in known && it !in STANDARD }.distinct().toList()

    val STANDARD = setOf("title", "year", "season")
    private val TOKEN = Regex("""\{([A-Za-z][A-Za-z0-9]*)\}""")

    /**
     * A starting pattern for a show called [title]: its words with any separators between them,
     * case ignored, the year if one follows, then the season if the name has one.
     * `The Office` gives `(?i)^(?<title>The[ ._-]+Office)(?:[ ._-]+\(?(?<year>(?:19|20)\d\d)\)?)?(?:.*?\bS(?<season>\d{1,2})(?=[ ._-]?E\d|\b)|)`.
     */
    fun autoPattern(title: String): String {
        val words = title.split(Regex("""[\s._-]+""")).filter { it.isNotEmpty() }.joinToString("[ ._-]+") { escape(it) }
        return "(?i)^(?<title>$words)" + """(?:[ ._-]+\(?(?<year>(?:19|20)\d\d)\)?)?(?:.*?\bS(?<season>\d{1,2})(?=[ ._-]?E\d|\b)|)"""
    }

    /** Letters and digits as they are; anything else escaped with a backslash, which ICU and the JVM read alike. */
    internal fun escape(word: String): String = buildString { word.forEach { c -> if (c.isLetterOrDigit()) append(c) else append('\\').append(c) } }

    /** The show title the parser finds in [name], for the Collect sheet's first guess. */
    fun guessTitle(name: String): String? = ReleaseName.parse(name)?.title
}

/**
 * The user's choice for one torrent's show folder (D-137): [folder] a show folder ("Collect into
 * show…"), "" for none ("Not part of a show"), or null to let it be detected again ("Automatic").
 */
@kotlinx.serialization.Serializable
data class ShowChoice(
    val folder: String?, val flat: Boolean = false, val rule: Long? = null,
    /** Tidy paths (D-142): true from Tidy existing files…; null keeps the torrent's own. */
    val tidy: Boolean? = null,
    /** Restore original names: the torrent keeps its sorting and show folder, and TorBox's folders and names below it. */
    val restore: Boolean = false,
    /** Tidy existing files… for a torrent that is no show: only its paths are tidied. */
    val pathsOnly: Boolean = false,
) {
    /** [old] with this choice; a collected torrent's category becomes Shows. Null when nothing is left to store. */
    fun applyTo(old: TorrentCategoryEntity?, key: String, now: String): TorrentCategoryEntity? {
        if (restore) return old?.copy(showFlat = false, tidy = false, tidyRules = null)
        if (pathsOnly) return old?.copy(tidy = true, tidyRules = TidyPaths.CURRENT)
        if (folder == null) return old?.copy(show = null, showFlat = false, showSource = null, showRule = null)
        val base = old ?: TorrentCategoryEntity(key, Category.Shows.name, ShowFolders.SOURCE_AUTO, now)
        val shows = if (base.category == Category.Shows.name) base else base.copy(category = Category.Shows.name, source = ShowFolders.SOURCE_USER, setAt = now)
        return shows.copy(show = folder, showFlat = folder.isNotEmpty() && flat, showSource = ShowFolders.SOURCE_USER, showRule = rule.takeIf { folder.isNotEmpty() }, tidy = tidy ?: shows.tidy, tidyRules = if (tidy == true) TidyPaths.CURRENT else shows.tidyRules)
    }

    companion object {
        val Automatic = ShowChoice(null)
        val NoShow = ShowChoice("")
        val PathsOnly = ShowChoice(null, tidy = true, pathsOnly = true)
        val Restore = ShowChoice(null, restore = true)
        fun of(place: ShowPlace) = ShowChoice(place.folder, place.flat, place.rule)
    }
}
