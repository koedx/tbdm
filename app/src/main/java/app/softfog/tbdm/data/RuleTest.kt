package app.softfog.tbdm.data

/**
 * The show rule tester (spec 17-auto-sorting.md, Rule tester): checks a pattern before anything runs
 * it on real names, then runs the rule on the library as sorting would. Pure; `RuleTestTest`.
 */
object RuleTest {
    /** Characters [start] until [end] of a name, taken by the pattern's group [group]. */
    data class Span(val start: Int, val end: Int, val group: String)

    /**
     * One name in the list. [folder] is where the rule sends it, null when it doesn't match.
     * [want] is what the user marked it: must match, must not, or neither. [earlier] is a rule
     * above this one that takes the torrent first.
     */
    data class Row(
        val torrentId: Long?, val name: String, val spans: List<Span>, val folder: String?, val want: Boolean?,
        val picked: Boolean = false, val earlier: ShowRule? = null,
    ) {
        val matches: Boolean get() = folder != null
        /** The user marked it and the pattern does otherwise. */
        val wrong: Boolean get() = want != null && want != matches
    }

    /** What the tester shows: [error] when the pattern can't be used (then nothing was run), else the rows. */
    data class Report(
        val error: String? = null, val slow: Boolean = false,
        /** Marked names first, then the picked torrents, then the others the rule matches. */
        val rows: List<Row> = emptyList(),
        /** Names that share the pattern's words but don't match. */
        val close: List<Row> = emptyList(),
        /** Library torrents the rule matches, of [total]. */
        val matching: Int = 0, val total: Int = 0,
    ) {
        val wrong: Int get() = (rows + close).count { it.wrong }
    }

    data class Torrent(val id: Long, val name: String, val files: List<Categorizer.Entry>)

    /** Why [pattern] can't be saved, or null. Safe for any pattern: a slow one shows itself on short names first. */
    fun check(pattern: String, names: List<String>): Report? {
        if (pattern.isBlank()) return Report("Enter a pattern, or tap Build and make one from a name")
        val read = PatternExplain.explain(pattern)
        read.problem?.let { return Report("Character ${it.at + 1}: ${it.message}") }
        val regex = ShowFolders.compile(pattern) ?: return Report("This device can't read it: ${ShowFolders.patternError(pattern)}")
        PatternSpeed.slowName(regex, names)?.let { return Report(slowText(read, it), slow = true) }
        return null
    }

    private fun slowText(read: PatternExplain.Result, name: String) =
        (read.nested?.let { "Too slow: ${it.text} repeats a repeat. " } ?: "Too slow. ") + "It can hang on a name such as \"${name.take(24).replace(Regex("""\p{Cntrl}"""), "")}…\", and rules also run when downloads start"

    /** Runs [rule] on [torrents]. [rules] are the saved ones, in order: those above [rule] go first. */
    fun run(rule: ShowRule, rules: List<ShowRule>, torrents: List<Torrent>, picked: Set<Long> = emptySet()): Report {
        val examples = rule.examples.associate { it.name to it.matches }
        val samples = (rule.examples.filter { it.matches }.map { it.name } + torrents.filter { it.id in picked }.map { it.name }).take(3)
        check(rule.pattern, samples)?.let { return it }
        val read = PatternExplain.explain(rule.pattern)
        val regex = ShowFolders.compile(rule.pattern)!!
        val before = rules.takeWhile { it.id != rule.id }.filter { ShowFolders.compile(it.pattern) != null }
        val hits = ArrayList<Row>()
        val misses = ArrayList<Row>()
        val seen = HashSet<String>()
        for (t in torrents) {
            val names = ShowFolders.names(t.name, t.files)
            // A new name is tried a little at a time first, when the pattern is of the kind that can hang.
            if (read.repeatsGroup) for (n in names) PatternSpeed.slowPrefix(n, System::nanoTime) { regex.find(it) }?.let { return Report(slowText(read, it), slow = true) }
            val place = ShowFolders.byRule(rule, names, ShowFolders.single(names, t.files))
            val on = names.firstOrNull { regex.containsMatchIn(it) } ?: t.name
            seen += names
            val row = Row(
                t.id, on, if (place == null) emptyList() else spans(regex, rule.pattern, on), place?.folder,
                want = names.firstNotNullOfOrNull { examples[it] }, picked = t.id in picked,
                earlier = if (place == null) null else before.firstOrNull { ShowFolders.byRule(it, names, false) != null },
            )
            if (place != null || row.want != null || row.picked) hits += row else misses += row
        }
        // Marked names that have left the library still count.
        val gone = rule.examples.filter { it.name !in seen }.map { e ->
            val place = ShowFolders.byRule(rule, listOf(e.name), false)
            Row(null, e.name, if (place == null) emptyList() else spans(regex, rule.pattern, e.name), place?.folder, e.matches)
        }
        val words = read.words
        val close = if (words.isEmpty()) emptyList() else misses.map { r -> r to r.name.lowercase().let { n -> words.count { it in n } } }
            .filter { it.second > 0 }.sortedWith(compareByDescending<Pair<Row, Int>> { it.second }.thenBy { it.first.name.lowercase() }).take(CLOSE).map { it.first }
        return Report(
            rows = (hits + gone).sortedWith(compareByDescending<Row> { it.wrong }.thenByDescending { it.want != null }.thenByDescending { it.picked }.thenBy { it.name.lowercase() }),
            close = close, matching = hits.count { it.matches }, total = torrents.size,
        )
    }

    private const val CLOSE = 12

    /** What each named group took from [name], in order, without overlaps (a group inside another is left to the outer one). */
    fun spans(regex: Regex, pattern: String, name: String): List<Span> {
        val m = regex.find(name) ?: return emptyList()
        val all = ShowFolders.groupNames(pattern).mapNotNull { g ->
            runCatching { m.groups[g]?.range }.getOrNull()?.takeIf { !it.isEmpty() }?.let { Span(it.first, it.last + 1, g) }
        }.sortedWith(compareBy({ it.start }, { -it.end }))
        val out = ArrayList<Span>()
        for (s in all) if (out.isEmpty() || s.start >= out.last().end) out += s
        return out
    }

    /** [examples] with [name] marked the next way: must match, must not, not marked. A first tap marks what it does now. */
    fun mark(examples: List<RuleExample>, name: String, matchesNow: Boolean): List<RuleExample> {
        val old = examples.firstOrNull { it.name == name } ?: return examples + RuleExample(name, matchesNow)
        return if (old.matches == matchesNow) examples.map { if (it.name == name) RuleExample(name, !matchesNow) else it } else examples.filterNot { it.name == name }
    }
}
