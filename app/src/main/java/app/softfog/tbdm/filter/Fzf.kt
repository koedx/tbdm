package app.softfog.tbdm.filter

/*
 * A Kotlin port of fzf's matcher (https://github.com/junegunn/fzf, MIT licence,
 * Copyright (c) 2013-2024 Junegunn Choi), spec 06-filter.md:
 *  - FuzzyMatchV2 scoring (Smith-Waterman-like, with fzf's bonuses and gap penalties),
 *  - the path scheme (`--scheme=path`): '/' is the delimiter and the start of the text
 *    counts as after a delimiter,
 *  - the extended search syntax and smart case,
 *  - tiebreak `pathname,length`, then input order.
 * Plain Kotlin with no Android types, so it is tested on the JVM.
 */

/** How one candidate ranked. Lower [compareTo] is better. */
data class Rank(val score: Int, val pathname: Int, val length: Int, val index: Int) : Comparable<Rank> {
    override fun compareTo(other: Rank): Int =
        compareValuesBy(this, other, { -it.score }, { it.pathname }, { it.length }, { it.index })
}

object Fzf {
    // Scores, as in fzf's algo.go.
    private const val SCORE_MATCH = 16
    private const val SCORE_GAP_START = -3
    private const val SCORE_GAP_EXTENSION = -1
    private const val BONUS_BOUNDARY = SCORE_MATCH / 2
    private const val BONUS_NON_WORD = SCORE_MATCH / 2
    private const val BONUS_CAMEL_123 = BONUS_BOUNDARY + SCORE_GAP_EXTENSION
    private const val BONUS_CONSECUTIVE = -(SCORE_GAP_START + SCORE_GAP_EXTENSION)
    private const val BONUS_FIRST_CHAR_MULTIPLIER = 2

    // Path scheme values.
    private const val BONUS_BOUNDARY_WHITE = BONUS_BOUNDARY
    private const val BONUS_BOUNDARY_DELIMITER = BONUS_BOUNDARY + 1

    // Character classes, in fzf's order (comparisons below depend on it).
    private const val WHITE = 0
    private const val NON_WORD = 1
    private const val DELIMITER = 2
    private const val LOWER = 3
    private const val UPPER = 4
    private const val LETTER = 5
    private const val NUMBER = 6
    private const val INITIAL_CLASS = DELIMITER

    private fun classOf(c: Char): Int = when {
        c == '/' -> DELIMITER
        c.isWhitespace() -> WHITE
        c in 'a'..'z' -> LOWER
        c in 'A'..'Z' -> UPPER
        c in '0'..'9' -> NUMBER
        c.isLowerCase() -> LOWER
        c.isUpperCase() -> UPPER
        c.isLetter() -> LETTER
        c.isDigit() -> NUMBER
        else -> NON_WORD
    }

    private fun bonusFor(prev: Int, cls: Int): Int {
        if (cls > NON_WORD) {
            when (prev) {
                WHITE -> return BONUS_BOUNDARY_WHITE
                DELIMITER -> return BONUS_BOUNDARY_DELIMITER
                NON_WORD -> return BONUS_BOUNDARY
            }
        }
        if (prev == LOWER && cls == UPPER || prev != NUMBER && cls == NUMBER) return BONUS_CAMEL_123
        return when (cls) {
            NON_WORD, DELIMITER -> BONUS_NON_WORD
            WHITE -> BONUS_BOUNDARY_WHITE
            else -> 0
        }
    }

    /** Result of matching one term: score and the start/end of the match in the text. */
    data class Match(val score: Int, val start: Int, val end: Int)

    private fun norm(c: Char, caseSensitive: Boolean) = if (caseSensitive) c else c.lowercaseChar()

    /**
     * FuzzyMatchV2: the best-scoring placement of [pattern]'s characters, in order, in [text].
     * [pattern] must already be lowercased when [caseSensitive] is false.
     */
    fun fuzzy(text: String, pattern: String, caseSensitive: Boolean): Match? {
        val m = pattern.length
        if (m == 0) return Match(0, 0, 0)
        val n = text.length
        if (m > n) return null

        // Phase 1: quick check that every pattern character occurs in order; bound the range.
        var pidx = 0
        var minIdx = -1
        for (i in 0 until n) {
            if (norm(text[i], caseSensitive) == pattern[pidx]) {
                if (pidx == 0) minIdx = i
                pidx++
                if (pidx == m) break
            }
        }
        if (pidx < m) return null
        var lastIdx = n - 1
        pidx = m - 1
        for (i in n - 1 downTo minIdx) {
            if (norm(text[i], caseSensitive) == pattern[pidx]) {
                if (pidx == m - 1) lastIdx = i
                if (--pidx < 0) break
            }
        }

        val width = lastIdx - minIdx + 1
        val h = IntArray(m * width)
        val c = IntArray(m * width)
        val bonus = IntArray(width)
        val firstCol = IntArray(m) // first column each row can match in (fzf's F)
        val t = CharArray(width) { norm(text[minIdx + it], caseSensitive) }

        // Phase 2: bonuses and the first row.
        var maxScore = 0
        var maxPos = 0
        var prevClass = if (minIdx > 0) classOf(text[minIdx - 1]) else INITIAL_CLASS
        var prevH = 0
        var inGap = false
        pidx = 0
        for (off in 0 until width) {
            val cls = classOf(text[minIdx + off])
            bonus[off] = bonusFor(prevClass, cls)
            prevClass = cls
            if (pidx < m && t[off] == pattern[pidx]) {
                firstCol[pidx] = off
                pidx++
            }
            if (t[off] == pattern[0]) {
                val score = SCORE_MATCH + bonus[off] * BONUS_FIRST_CHAR_MULTIPLIER
                h[off] = score
                c[off] = 1
                if (m == 1 && score > maxScore) { maxScore = score; maxPos = off }
                inGap = false
            } else {
                h[off] = maxOf(prevH + if (inGap) SCORE_GAP_EXTENSION else SCORE_GAP_START, 0)
                c[off] = 0
                inGap = true
            }
            prevH = h[off]
        }
        if (pidx < m) return null

        // Phase 3: the remaining rows.
        for (i in 1 until m) {
            val row = i * width
            val prev = row - width
            val f = firstCol[i]
            val pc = pattern[i]
            inGap = false
            for (j in f until width) {
                val hLeft = if (j > f) h[row + j - 1] else 0
                val s2 = hLeft + if (inGap) SCORE_GAP_EXTENSION else SCORE_GAP_START
                var s1 = 0
                var consecutive = 0
                if (t[j] == pc && j > 0) {
                    s1 = h[prev + j - 1] + SCORE_MATCH
                    var b = bonus[j]
                    consecutive = c[prev + j - 1] + 1
                    if (consecutive > 1) {
                        val fb = bonus[j - consecutive + 1]
                        // Break the consecutive chunk when a stronger boundary starts here.
                        if (b >= BONUS_BOUNDARY && b > fb) consecutive = 1 else b = maxOf(b, BONUS_CONSECUTIVE, fb)
                    }
                    if (s1 + b < s2) { s1 += bonus[j]; consecutive = 0 } else s1 += b
                }
                c[row + j] = consecutive
                inGap = s1 < s2
                val score = maxOf(s1, s2, 0)
                if (i == m - 1 && score > maxScore) { maxScore = score; maxPos = j }
                h[row + j] = score
            }
        }
        // Phase 4: backtrace to find where the match starts.
        var i = m - 1
        var j = maxPos
        var start = j
        var preferMatch = true
        while (true) {
            val row = i * width
            val s = h[row + j]
            val s1 = if (i > 0 && j >= firstCol[i] && j > 0) h[row - width + j - 1] else 0
            val s2 = if (j > firstCol[i]) h[row + j - 1] else 0
            if (s > s1 && (s > s2 || s == s2 && preferMatch)) {
                start = j
                if (i == 0) break
                i--
            }
            preferMatch = c[row + j] > 1 || (row + width + j + 1 < c.size && c[row + width + j + 1] > 0)
            j--
            if (j < 0) break
        }
        return Match(maxScore, minIdx + start, minIdx + maxPos + 1)
    }

    /** fzf's calculateScore: the score of [pattern] matched at text[start until end]. */
    private fun scoreAt(text: String, pattern: String, start: Int, end: Int, caseSensitive: Boolean): Int {
        var pidx = 0
        var score = 0
        var inGap = false
        var consecutive = 0
        var firstBonus = 0
        var prevClass = if (start > 0) classOf(text[start - 1]) else INITIAL_CLASS
        for (idx in start until end) {
            val ch = norm(text[idx], caseSensitive)
            val cls = classOf(text[idx])
            if (pidx < pattern.length && ch == pattern[pidx]) {
                var b = bonusFor(prevClass, cls)
                if (consecutive == 0) {
                    firstBonus = b
                } else {
                    if (b >= BONUS_BOUNDARY && b > firstBonus) firstBonus = b
                    b = maxOf(b, firstBonus, BONUS_CONSECUTIVE)
                }
                score += if (pidx == 0) SCORE_MATCH + b * BONUS_FIRST_CHAR_MULTIPLIER else SCORE_MATCH + b
                inGap = false
                consecutive++
                pidx++
            } else {
                score += if (inGap) SCORE_GAP_EXTENSION else SCORE_GAP_START
                inGap = true
                consecutive = 0
                firstBonus = 0
            }
            prevClass = cls
        }
        return score
    }

    /** `'term`: the best-scoring exact occurrence. */
    fun exact(text: String, pattern: String, caseSensitive: Boolean): Match? {
        if (pattern.isEmpty()) return Match(0, 0, 0)
        val hay = if (caseSensitive) text else text.lowercase()
        var best: Match? = null
        var from = 0
        while (true) {
            val at = hay.indexOf(pattern, from)
            if (at < 0) break
            val score = scoreAt(text, pattern, at, at + pattern.length, caseSensitive)
            if (best == null || score > best.score) best = Match(score, at, at + pattern.length)
            from = at + 1
        }
        return best
    }

    /** `^term`. */
    fun prefix(text: String, pattern: String, caseSensitive: Boolean): Match? {
        val start = text.indexOfFirst { !it.isWhitespace() }.let { if (it < 0) 0 else it }
        if (!text.regionMatches(start, pattern, 0, pattern.length, ignoreCase = !caseSensitive)) return null
        return Match(scoreAt(text, pattern, start, start + pattern.length, caseSensitive), start, start + pattern.length)
    }

    /** `term$`. */
    fun suffix(text: String, pattern: String, caseSensitive: Boolean): Match? {
        val end = text.trimEnd().length
        val start = end - pattern.length
        if (start < 0 || !text.regionMatches(start, pattern, 0, pattern.length, ignoreCase = !caseSensitive)) return null
        return Match(scoreAt(text, pattern, start, end, caseSensitive), start, end)
    }
}

/** One term of the extended syntax. */
data class Term(val kind: Kind, val text: String, val inverse: Boolean, val caseSensitive: Boolean) {
    enum class Kind { Fuzzy, Exact, Prefix, Suffix, Equal }
}

/**
 * A parsed query: space-separated term sets are ANDed; terms joined by a standalone `|`
 * form an OR set. Syntax: `'exact`, `^prefix`, `suffix$`, `^equal$`, `!not` (inverse,
 * exact by default), `!'fuzzy-not`. Smart case: a term with an uppercase letter is
 * case-sensitive.
 */
class Query private constructor(private val sets: List<List<Term>>) {

    val isEmpty: Boolean get() = sets.isEmpty()

    /** Score of [text] for this query, or null if it doesn't match. */
    fun match(text: String): Fzf.Match? {
        var total = 0
        var start = Int.MAX_VALUE
        var end = 0
        for (set in sets) {
            // An OR set is satisfied by its first matching term. An inverse term matches
            // when its pattern is absent, and adds no score or position.
            var satisfied: Fzf.Match? = null
            for (term in set) {
                val m = when (term.kind) {
                    Term.Kind.Fuzzy -> Fzf.fuzzy(text, term.text, term.caseSensitive)
                    Term.Kind.Exact -> Fzf.exact(text, term.text, term.caseSensitive)
                    Term.Kind.Prefix -> Fzf.prefix(text, term.text, term.caseSensitive)
                    Term.Kind.Suffix -> Fzf.suffix(text, term.text, term.caseSensitive)
                    Term.Kind.Equal -> Fzf.prefix(text, term.text, term.caseSensitive)
                        ?.takeIf { text.trim().length == term.text.length }
                }
                if (term.inverse) {
                    if (m == null) { satisfied = Fzf.Match(0, -1, -1); break }
                } else if (m != null) {
                    satisfied = m
                    break
                }
            }
            if (satisfied == null) return null
            total += satisfied.score
            if (satisfied.start >= 0) {
                start = minOf(start, satisfied.start)
                end = maxOf(end, satisfied.end)
            }
        }
        return Fzf.Match(total, if (start == Int.MAX_VALUE) 0 else start, end)
    }

    /** Rank for sorting, with fzf's `pathname,length` tiebreak (path scheme). */
    fun rank(text: String, index: Int): Rank? {
        val m = match(text) ?: return null
        val lastSlash = text.lastIndexOf('/')
        // 0 when the match starts right at the filename; larger when further in or in a folder.
        val pathname = if (lastSlash < m.start) m.start - lastSlash - 1 else Short.MAX_VALUE.toInt()
        return Rank(m.score, pathname, text.length, index)
    }

    companion object {
        fun parse(raw: String): Query {
            val tokens = raw.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            val sets = ArrayList<List<Term>>()
            var current = ArrayList<Term>()
            var joinNext = false
            for (token in tokens) {
                if (token == "|") { joinNext = current.isNotEmpty(); continue }
                val term = term(token) ?: continue
                if (joinNext) {
                    current += term
                } else {
                    if (current.isNotEmpty()) sets += current
                    current = arrayListOf(term)
                }
                joinNext = false
            }
            if (current.isNotEmpty()) sets += current
            return Query(sets)
        }

        private fun term(token: String): Term? {
            var t = token
            var inverse = false
            var kind = Term.Kind.Fuzzy
            if (t.startsWith("!")) { inverse = true; kind = Term.Kind.Exact; t = t.substring(1) }
            if (t != "$" && t.endsWith("$")) {
                kind = Term.Kind.Suffix
                t = t.dropLast(1)
            }
            when {
                t.startsWith("'") -> {
                    // In an inverse term, ' turns exact back into fuzzy, as in fzf.
                    kind = if (inverse && kind == Term.Kind.Exact) Term.Kind.Fuzzy else if (kind == Term.Kind.Suffix) Term.Kind.Suffix else Term.Kind.Exact
                    t = t.substring(1)
                }
                t.startsWith("^") -> {
                    kind = if (kind == Term.Kind.Suffix) Term.Kind.Equal else Term.Kind.Prefix
                    t = t.substring(1)
                }
            }
            if (t.isEmpty()) return null
            val caseSensitive = t.any { it.isUpperCase() }
            return Term(kind, if (caseSensitive) t else t.lowercase(), inverse, caseSensitive)
        }
    }
}
