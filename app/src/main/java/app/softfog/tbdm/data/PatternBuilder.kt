package app.softfog.tbdm.data

import app.softfog.tbdm.ui.names.ReleaseName

/**
 * Builds a show rule's pattern from a real name: [pieces] cuts the name up, the user says what each
 * piece is ([Pick]), and [build] writes the pattern. Pure; covered by `PatternBuilderTest`.
 */
object PatternBuilder {
    enum class Role { Title, Year, Season, Episode, Custom, Fixed, Ignore }

    /** Exactly this text, anything of its kind (a word, a number), or this text or nothing. */
    enum class How { Exact, Any, Optional }

    data class Piece(val start: Int, val end: Int, val text: String)

    /** What a piece is; [group] names a [Role.Custom] one. */
    data class Pick(val role: Role, val how: How = How.Exact, val group: String? = null)

    /** The pattern and the folder name that goes with it. */
    data class Built(val pattern: String, val template: String)

    /** Words and numbers, with `S03E07` as S, 03, E, 07 and `3x07` as 3, x, 07. */
    fun pieces(name: String): List<Piece> = WORD.findAll(name).flatMap { w ->
        val cut = EPISODE.matchEntire(w.value) ?: CROSS.matchEntire(w.value)
        if (cut == null) sequenceOf(Piece(w.range.first, w.range.last + 1, w.value))
        else {
            var at = w.range.first
            cut.groupValues.drop(1).filter { it.isNotEmpty() }.map { t -> Piece(at, at + t.length, t).also { at += t.length } }.asSequence()
        }
    }.toList()

    private val WORD = Regex("""[^ ._()\[\]\-]+""")
    private val EPISODE = Regex("""([Ss])(\d{1,2})(?:([Ee])(\d{1,4}))?""")
    private val CROSS = Regex("""(\d{1,2})(x)(\d{2,3})""")

    /** A first guess for each piece of [name], from the release-name parser: title, year, season and episode; the rest ignored. */
    fun guess(name: String, pieces: List<Piece> = pieces(name)): List<Pick> {
        val r = ReleaseName.parse(name)
        val out = MutableList(pieces.size) { Pick(Role.Ignore) }
        if (r == null) return out
        val title = r.title.filter { it.isLetterOrDigit() }.lowercase()
        var from = 0
        while (from < pieces.size) {
            var seen = ""
            var to = from
            while (to < pieces.size && seen.length < title.length) { seen += pieces[to].text.filter { it.isLetterOrDigit() }.lowercase(); to++ }
            if (title.isNotEmpty() && seen == title) { for (k in from until to) out[k] = Pick(Role.Title); from = to; break }
            from++
        }
        for (k in pieces.indices) {
            val p = pieces[k]
            if (out[k].role != Role.Ignore) continue
            if (r.year != null && p.text == r.year.toString() && out.none { it.role == Role.Year }) out[k] = Pick(Role.Year, How.Any)
            val next = pieces.getOrNull(k + 1)?.takeIf { it.start == p.end } ?: continue
            if (p.text.equals("s", true) && next.text.toIntOrNull() != null && out.none { it.role == Role.Season }) { out[k] = Pick(Role.Fixed); out[k + 1] = Pick(Role.Season, How.Any) }
            if (p.text.equals("e", true) && out.getOrNull(k - 1)?.role == Role.Season) { out[k] = Pick(Role.Fixed); out[k + 1] = Pick(Role.Episode, How.Any) }
            if (p.text.toIntOrNull() != null && next.text == "x" && out.none { it.role == Role.Season }) {
                out[k] = Pick(Role.Season, How.Any); out[k + 1] = Pick(Role.Fixed); out[k + 2] = Pick(Role.Episode, How.Any)
            }
        }
        return out
    }

    /**
     * [picks] with piece [at] picked as [pick]. A title or a name of the user's own can span several
     * pieces: how it matches is then set for all of them, and a piece that joins one takes its way.
     */
    fun set(picks: List<Pick>, at: Int, pick: Pick): List<Pick> {
        val out = picks.toMutableList()
        fun same(p: Pick) = p.role == pick.role && p.group == pick.group
        val old = picks[at]
        out[at] = pick
        if (pick.role != Role.Title && pick.role != Role.Custom) return out
        val beside = listOfNotNull(picks.getOrNull(at - 1), picks.getOrNull(at + 1)).firstOrNull(::same)
        if (!same(old)) { out[at] = pick.copy(how = beside?.how ?: pick.how); return out }
        var k = at - 1
        while (k >= 0 && same(out[k])) out[k--] = pick
        k = at + 1
        while (k < out.size && same(out[k])) out[k++] = pick
        return out
    }

    /** Neighbouring pieces with the same meaning, written as one: "The" and "Office" as one title. */
    private class Block(val pick: Pick, val from: Int, var to: Int)

    /** The pattern for [name] with its [pieces] picked as [picks]; null while everything is ignored. */
    fun build(pieces: List<Piece>, picks: List<Pick>): Built? {
        val blocks = ArrayList<Block>()
        for (k in pieces.indices) {
            val pick = picks[k]
            if (pick.role == Role.Ignore) continue
            val last = blocks.lastOrNull()
            if (last != null && last.to == k - 1 && last.pick == pick && pick.role in setOf(Role.Title, Role.Custom)) last.to = k else blocks += Block(pick, k, k)
        }
        if (blocks.isEmpty()) return null
        val used = HashSet<String>()
        val out = StringBuilder("(?i)")
        if (blocks[0].from == 0) out.append('^').append(if (pieces[0].start > 0) SEP else "")
        else out.append("(?<![\\p{L}\\d])")
        var template = "{title}"
        // The separator an optional first block takes along, so the next one doesn't ask for it again.
        var separated = true
        blocks.forEachIndexed { n, b ->
            val gap = when {
                separated -> ""
                b.from > blocks[n - 1].to + 1 -> ".*?" + if (pieces[b.from - 1].end < pieces[b.from].start) SEP else ""
                pieces[b.from - 1].end < pieces[b.from].start -> SEP
                else -> ""
            }
            separated = false
            val words = pieces.subList(b.from, b.to + 1).map { it.text }
            val name = when (b.pick.role) { Role.Fixed -> null; Role.Custom -> b.pick.group; else -> b.pick.role.name.lowercase() }?.takeIf { used.add(it) }
            val body = body(b.pick, words, last = n == blocks.lastIndex)
            val written = if (name != null) "(?<$name>$body)" else body
            when {
                b.pick.how != How.Optional -> out.append(gap).append(written)
                n == 0 && blocks.size > 1 -> { out.append("(?:").append(written).append(SEP).append(")?"); separated = true }
                else -> out.append("(?:").append(gap).append(written).append(")?")
            }
            if (b.pick.role == Role.Title && name != null && b.pick.how != How.Any) template = words.joinToString(" ").replace("{", "").replace("}", "")
        }
        out.append("(?![\\p{L}\\d])")
        if ("year" in used) template += " ({year})"
        return Built(out.toString(), template)
    }

    private fun body(pick: Pick, words: List<String>, last: Boolean): String {
        val exact = words.joinToString("[ ._-]+") { ShowFolders.escape(it) }
        if (pick.how != How.Any && !(pick.role == Role.Year && pick.how == How.Optional)) return if (pick.role == Role.Season || pick.role == Role.Episode) words[0].toIntOrNull()?.let { "0*$it" } ?: exact else exact
        return when (pick.role) {
            Role.Year -> """(?:19|20)\d\d"""
            Role.Season -> """\d{1,2}"""
            Role.Episode -> """\d{1,4}"""
            Role.Title, Role.Custom -> if (last) ".+" else ".+?"
            else -> """[^ ._()\[\]\-]+"""
        }
    }

    private const val SEP = """[ ._()\[\]\-]+"""
}
