package app.softfog.tbdm.data

/**
 * Reads a regular expression for the pattern tester: splits it into [Part]s that each say in plain
 * words what they do, and names the first mistake with its place. Pure, so it is covered by JVM
 * tests (`PatternExplainTest`). It follows Android's engine (ICU), which refuses some patterns the
 * JVM accepts (D-134); [ShowFolders.patternError] stays the final word, from the engine itself.
 */
object PatternExplain {
    /** One piece of the pattern: characters [start] until [end], [depth] groups deep; [group] is the named group it opens. */
    data class Part(val start: Int, val end: Int, val text: String, val meaning: String, val depth: Int, val group: String? = null)

    /** A mistake at character [at] (from 0), said so the user can fix it. */
    data class Problem(val at: Int, val message: String)

    /**
     * [nested] is a repeat inside a repeated group, the usual cause of a slow pattern (see [PatternSpeed]).
     * [repeatsGroup] when any group is repeated: only then can the time double with each character.
     */
    data class Result(val parts: List<Part>, val problem: Problem?, val nested: Part?, val repeatsGroup: Boolean = false) {
        /** Each named group with the characters it spans in the pattern, brackets included. */
        val groupSpans: List<Triple<String, Int, Int>> get() = parts.mapIndexedNotNull { i, p ->
            val name = p.group ?: return@mapIndexedNotNull null
            val end = parts.drop(i + 1).firstOrNull { it.depth == p.depth && it.text.startsWith(")") } ?: return@mapIndexedNotNull null
            Triple(name, p.start, end.end)
        }

        /** The words the pattern spells out, in lower case. */
        val words: List<String> get() = parts.filter { it.meaning.startsWith("The text \"") }
            .flatMap { WORD.findAll(it.text.lowercase()).map { m -> m.value } }.filter { it.length >= 3 }.distinct()
    }

    private val WORD = Regex("""[\p{L}\d]+""")

    private class Open(val at: Int, val partIndex: Int, val label: String, var repeats: Boolean = false)

    fun explain(pattern: String): Result {
        val parts = ArrayList<Part>()
        val open = ArrayDeque<Open>()
        val names = HashSet<String>()
        var nested: Part? = null
        var repeatsGroup = false
        var i = 0
        fun fail(at: Int, message: String) = Result(parts, Problem(at, message), nested, repeatsGroup)

        while (i < pattern.length) {
            val start = i
            val c = pattern[i]
            when (c) {
                '(' -> {
                    val g = groupStart(pattern, i) ?: return fail(i, "Unknown kind of group; use (…), (?:…) or (?<name>…)")
                    if (g.name != null && !names.add(g.name)) return fail(i, "The name ${g.name} is used twice")
                    i += g.length
                    if (!g.flagsOnly) open.addLast(Open(start, parts.size, g.label))
                    parts += Part(start, i, pattern.substring(start, i), g.meaning, open.size - if (g.flagsOnly) 0 else 1, g.name)
                    continue
                }
                ')' -> {
                    val o = open.removeLastOrNull() ?: return fail(i, "This ) closes nothing; remove it or write \\)")
                    i++
                    val q = quantifier(pattern, i)
                    if (q != null) { i = q.end; if (pattern[q.end - 1] != '?' || q.unbounded || pattern[i - 2] == '}') repeatsGroup = true }
                    val part = Part(start, i, pattern.substring(start, i), "Ends ${o.label}" + (q?.let { ", ${it.groupMeaning}" } ?: "") + ".", open.size)
                    if (q != null && q.unbounded && o.repeats && nested == null) nested = Part(o.at, i, pattern.substring(o.at, i), "A repeat inside a repeat", open.size)
                    if (o.repeats || q?.unbounded == true) open.lastOrNull()?.repeats = true
                    parts += part
                    continue
                }
                '|' -> { i++; parts += Part(start, i, "|", "Or: what follows, instead of what came before.", open.size); continue }
                '*', '+', '?' -> return fail(i, "Nothing before this $c to repeat; write \\$c for the character itself")
                '{', '}' -> return fail(i, "Write \\$c for the character itself")
                '^' -> { i++; parts += Part(start, i, "^", "The start of the name.", open.size); continue }
                '$' -> { i++; parts += Part(start, i, "$", "The end of the name.", open.size); continue }
            }
            // An atom: something that matches characters and may be repeated.
            val meaning: String
            if (c == '[') {
                val k = charClass(pattern, i)
                if (k.problem != null) return fail(k.problem.at, k.problem.message)
                i = k.end; meaning = k.meaning
            } else if (c == '\\') {
                val e = escape(pattern, i) ?: return fail(i, "A \\ at the end escapes nothing")
                i = e.first; meaning = e.second
                if (meaning.endsWith(".")) { parts += Part(start, i, pattern.substring(start, i), meaning, open.size); continue }
            } else if (c == '.') { i++; meaning = "any character" } else {
                // Plain text runs up to the next special character; a repeat belongs to its last character only.
                while (i < pattern.length && pattern[i] !in SPECIAL) i++
                if (i - start > 1 && quantifier(pattern, i) != null) i--
                meaning = "the text \"${pattern.substring(start, i)}\""
            }
            val q = quantifier(pattern, i)
            if (q != null) { i = q.end; if (q.unbounded) open.lastOrNull()?.repeats = true }
            val said = if (q == null) meaning else "$meaning, ${q.meaning}"
            parts += Part(start, i, pattern.substring(start, i), said.replaceFirstChar { it.uppercase() } + ".", open.size)
        }
        open.lastOrNull()?.let { return fail(it.at, "This group is never closed; add )") }
        return Result(parts, null, nested, repeatsGroup)
    }

    private const val SPECIAL = "\\[](){}.*+?^$|"

    private class Group(val length: Int, val meaning: String, val label: String, val name: String? = null, val flagsOnly: Boolean = false)

    private fun groupStart(p: String, at: Int): Group? {
        if (p.getOrNull(at + 1) != '?') return Group(1, "Starts a numbered group.", "the group")
        val rest = p.substring(at)
        for ((s, meaning) in LOOKS) if (rest.startsWith(s)) return Group(s.length, meaning, "the group")
        NAMED.matchAt(p, at)?.let { m ->
            val n = m.groupValues[1]
            return Group(m.value.length, "Keeps what follows as {$n}.", "{$n}", n)
        }
        FLAGS.matchAt(p, at)?.let { m ->
            val on = m.groupValues[1]
            val meaning = if (on == "i") "Capital and small letters count as the same." else "Sets the options $on."
            return Group(m.value.length, meaning, "the group", flagsOnly = m.groupValues[2] == ")")
        }
        return null
    }

    private val LOOKS = listOf(
        "(?:" to "Groups what follows, without keeping it.",
        "(?=" to "Only if this comes next (it isn't taken).",
        "(?!" to "Only if this doesn't come next.",
        "(?<=" to "Only if this comes right before.",
        "(?<!" to "Only if this doesn't come right before.",
        "(?>" to "Groups what follows and never gives any of it back.",
    )
    private val NAMED = Regex("""\(\?<([A-Za-z][A-Za-z0-9]*)>""")
    private val FLAGS = Regex("""\(\?([a-z]*(?:-[a-z]+)?)([:)])""")

    private class Quantifier(val end: Int, val meaning: String, val groupMeaning: String, val unbounded: Boolean)

    private fun quantifier(p: String, at: Int): Quantifier? {
        var (end, meaning, group, unbounded) = when (p.getOrNull(at)) {
            '?' -> Quad(at + 1, "or nothing", "which may be missing", false)
            '*' -> Quad(at + 1, "any number of times, or not at all", "repeated any number of times, or missing", true)
            '+' -> Quad(at + 1, "one or more times", "repeated one or more times", true)
            '{' -> {
                val m = COUNT.matchAt(p, at) ?: return null
                val lo = m.groupValues[1]
                val hi = m.groupValues[3]
                val said = when {
                    m.groupValues[2].isEmpty() -> if (lo == "1") "once" else "$lo times"
                    hi.isEmpty() -> "$lo or more times"
                    else -> "$lo to $hi times"
                }
                Quad(m.range.last + 1, said, "repeated $said", m.groupValues[2].isNotEmpty() && hi.isEmpty())
            }
            else -> return null
        }
        when (p.getOrNull(end)) {
            '?' -> { end++; meaning += ", as few as possible"; group += ", as few as possible" }
            // A possessive repeat never backtracks, so it can't be slow.
            '+' -> { end++; meaning += ", never giving any back"; group += ", never giving any back"; unbounded = false }
        }
        return Quantifier(end, meaning, group, unbounded)
    }

    private data class Quad(val end: Int, val meaning: String, val group: String, val unbounded: Boolean)

    private val COUNT = Regex("""\{(\d+)(,(\d*))?\}""")

    private class CharClass(val end: Int, val meaning: String, val problem: Problem? = null)

    private fun charClass(p: String, at: Int): CharClass {
        var i = at + 1
        val not = p.getOrNull(i) == '^'
        if (not) i++
        if (p.getOrNull(i) == ']') return CharClass(i, "", Problem(i, "Write \\] for the character itself"))
        val items = ArrayList<String>()
        while (i < p.length && p[i] != ']') {
            val c = p[i]
            if (c == '[') return CharClass(i, "", Problem(i, "Write \\[ for the character itself"))
            if (c == '{' || c == '}') return CharClass(i, "", Problem(i, "Write \\$c for the character itself"))
            if (c == '-' && p.getOrNull(i + 1) == '-') return CharClass(i, "", Problem(i, "Write \\- for the character itself"))
            var next = i + 1
            var item = charName(c)
            if (c == '\\') {
                val e = escape(p, i) ?: return CharClass(i, "", Problem(at, "This [ is never closed; add ]"))
                next = e.first
                item = if (e.second.startsWith("the text")) charName(p[i + 1]) else e.second.trimEnd('.')
            }
            val to = p.getOrNull(next + 1)
            if (p.getOrNull(next) == '-' && to != null && to != ']' && to != '\\' && to != '-') { item += " to ${charName(to)}"; next += 2 }
            items += item
            i = next
        }
        if (i >= p.length) return CharClass(i, "", Problem(at, "This [ is never closed; add ]"))
        val list = items.distinct().let { if (it.size == 1) it[0] else it.dropLast(1).joinToString(", ") + " or " + it.last() }
        return CharClass(i + 1, if (not) "any character except $list" else if (items.size == 1) list else "one of $list")
    }

    private fun charName(c: Char): String = when (c) {
        ' ' -> "space"; '.' -> "dot"; '_' -> "underscore"; '-' -> "dash"; ',' -> "comma"
        else -> c.toString()
    }

    /** Where the escape at [at] ends and what it means; a meaning that ends in a full stop can't be repeated. */
    private fun escape(p: String, at: Int): Pair<Int, String>? {
        val c = p.getOrNull(at + 1) ?: return null
        val end = at + 2
        return when (c) {
            'd' -> end to "a digit"
            'D' -> end to "anything but a digit"
            'w' -> end to "a letter, digit or underscore"
            'W' -> end to "anything but a letter, digit or underscore"
            's' -> end to "a space"
            'S' -> end to "anything but a space"
            'b' -> end to "The edge of a word (an underscore counts as part of the word)."
            'B' -> end to "Not the edge of a word."
            'A' -> end to "The start of the name."
            'z', 'Z' -> end to "The end of the name."
            'Q' -> p.indexOf("\\E", end).let { e -> if (e < 0) p.length to "the text \"${p.substring(end)}\"" else e + 2 to "the text \"${p.substring(end, e)}\"" }
            'k' -> BACK.matchAt(p, at)?.let { it.range.last + 1 to "the same text as {${it.groupValues[1]}}" } ?: (end to "the text \"k\"")
            'p', 'P' -> CLASS_NAME.matchAt(p, at)?.let { m ->
                val what = when (m.groupValues[1]) { "L" -> "a letter"; "Lu" -> "a capital letter"; "Ll" -> "a small letter"; "N", "Nd" -> "a digit"; "P" -> "a punctuation mark"; else -> "a character of the kind ${m.groupValues[1]}" }
                m.range.last + 1 to if (c == 'P') "anything but $what" else what
            } ?: (end to "a character class")
            in '1'..'9' -> end to "the same text as group $c"
            else -> end to if (c.isLetter()) "the character \\$c" else "the text \"$c\""
        }
    }

    private val BACK = Regex("""\\k<([A-Za-z][A-Za-z0-9]*)>""")
    private val CLASS_NAME = Regex("""\\[pP]\{([A-Za-z_=]+)\}""")
}

/**
 * Finds patterns that take far too long on some names. Android's engine has no time limit and can't
 * be interrupted once it runs, and a show rule also runs when downloads start, so a slow one must
 * never be saved. The check tries names that grow a few characters at a time and stops at the first
 * one that takes [LIMIT_NS]: a slow pattern shows itself while a single try is still short.
 */
object PatternSpeed {
    const val LIMIT_NS = 10_000_000L
    private const val BUDGET_NS = 1_500_000_000L
    private const val STEP = 4
    private const val LONGEST = 252
    private val RUNS = listOf("a", "1", " ", ".", "-", "a.", "a1", "a ")

    /** A name on which the pattern is slow, or null when none was found. [names] are tried a few characters at a time. */
    fun slowName(regex: Regex, names: List<String>): String? {
        val find: (String) -> Unit = { regex.find(it) }
        // Nothing first: only a pattern that passes that is run on whole names, to find where to go on from.
        slowName(listOf(""), System::nanoTime, find)?.let { return it }
        for (n in names) slowPrefix(n, System::nanoTime, find)?.let { return it }
        return slowName(starts(regex, names).drop(1), System::nanoTime, find)
    }

    /**
     * The first beginning of [name] on which the pattern is slow, trying a few characters more each
     * time; null when even the whole name is fast. Each is tried with a character after it that fits
     * nothing too: a beginning that matches is quick, and only the failure at the end tries every way.
     */
    fun slowPrefix(name: String, clock: () -> Long, find: (String) -> Unit): String? {
        var n = STEP
        while (true) {
            val part = name.take(n)
            for (t in listOf(part, part + "\u0001")) if (slow(t, clock, find) && slow(t, clock, find)) return part
            if (n >= name.length) return null
            n += STEP
        }
    }

    private fun slow(name: String, clock: () -> Long, find: (String) -> Unit): Boolean {
        val t = clock()
        try { find(name) } catch (_: StackOverflowError) { return true } catch (_: RuntimeException) { return true }
        return clock() - t >= LIMIT_NS
    }

    /**
     * The same with the engine and clock given, for tests. A try that fails (the engine's stack
     * ran out) counts as slow. One long pause of the device isn't: a slow name is tried again.
     */
    fun slowName(starts: List<String>, clock: () -> Long, find: (String) -> Unit): String? {
        val begun = clock()
        for (start in starts) for (run in RUNS) {
            var n = STEP
            while (n <= LONGEST) {
                val name = start + run.repeat(n / run.length) + "\u0001"
                if (slow(name, clock, find) && slow(name, clock, find)) return name.dropLast(1)
                if (clock() - begun > BUDGET_NS) return null
                n += STEP
            }
        }
        return null
    }

    /** Where to start growing from: nothing, and up to the end of the match and of each group in a few names, so the whole pattern is reached. */
    private fun starts(regex: Regex, names: List<String>): List<String> {
        val out = linkedSetOf("")
        for (name in names.take(3)) {
            val m = regex.find(name) ?: continue
            m.groups.filterNotNull().forEach { g -> out += name.substring(0, g.range.last + 1) }
        }
        return out.take(8)
    }
}
