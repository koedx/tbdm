package app.softfog.tbdm.ui.names

/**
 * Clean names (D-133): a release name shown through a template, with every fact the template
 * leaves out on the badge line under it, so cleaning never hides what the name says
 * (season and episode, resolution, source, codec, HDR, audio, group, year, edition).
 */
enum class NameVar(val token: String, val label: String) {
    Title("title", "Title"),
    Year("year", "Year"),
    SeasonEpisode("SxxEyy", "S01E02"),
    EpisodeTitle("eptitle", "Episode title"),
    Res("res", "Resolution"),
    Hdr("hdr", "HDR"),
    Source("source", "Source"),
    Codec("codec", "Codec"),
    Audio("audio", "Audio"),
    Edition("edition", "Edition"),
    Group("group", "Group"),
    Ext("ext", "File type");

    val chip get() = "{$token}"

    fun of(r: ReleaseInfo): String? = when (this) {
        Title -> r.title
        Year -> r.year?.toString()
        SeasonEpisode -> r.seasonEpisode
        EpisodeTitle -> r.episodeTitle
        Res -> r.resolution
        Hdr -> r.hdr
        Source -> r.source
        Codec -> r.codec
        Audio -> r.audio
        Edition -> r.edition
        Group -> r.group
        // A video container says nothing the row doesn't; a subtitle, sample or archive does.
        Ext -> r.extension?.takeUnless { it in VIDEO }
    }

    companion object {
        /** Badge order: what tells copies apart first. */
        val BADGES = listOf(Res, Hdr, Source, Codec, Audio, Edition, Group, Year, SeasonEpisode, Ext, Title, EpisodeTitle)
        private val VIDEO = setOf("mkv", "mp4", "m4v", "avi", "ts", "m2ts", "wmv", "mov", "webm")
        fun byToken(t: String) = entries.firstOrNull { it.token.equals(t, ignoreCase = true) }
    }
}

/** The two templates (Settings → Name display). A file row falls back to the torrent template when its own gives nothing. */
data class NameTemplates(val torrent: String = DEFAULT_TORRENT, val file: String = DEFAULT_FILE) {
    companion object {
        const val DEFAULT_TORRENT = "{title} ({year}) {SxxEyy}"
        const val DEFAULT_FILE = "{SxxEyy} · {eptitle}"
    }
}

/** What a row shows: [name], and [badges] for the facts not in it. */
data class ShownName(val name: String, val badges: List<String>, val cleaned: Boolean)

object NameDisplay {
    // Braces are escaped on both sides: Android's ICU regex rejects a bare `}` that the JVM accepts (D-134).
    private val TOKEN = Regex("""\{([A-Za-z]+)\}""")

    fun varsIn(template: String): Set<NameVar> = TOKEN.findAll(template).mapNotNull { NameVar.byToken(it.groupValues[1]) }.toSet()

    /** [template] with [r]'s values; empty tokens take their brackets and dangling separators with them. */
    fun render(template: String, r: ReleaseInfo): String {
        var s = TOKEN.replace(template) { m -> NameVar.byToken(m.groupValues[1])?.of(r).orEmpty() }
        repeat(2) {
            s = s.replace(Regex("""\(\s*\)|\[\s*\]|\{\s*\}"""), "")
                .replace(Regex("""\s*([·|/,-])\s*(?=[·|/,-]|$)"""), "")
                .replace(Regex("""^\s*[·|/,-]\s*"""), "")
                .replace(Regex("""\s+"""), " ").trim()
        }
        return s
    }

    /**
     * The row's name and badges. [parent] is the torrent shown above a file row: its facts are
     * already on screen, so a file only badges what differs. Raw names come back as they are.
     */
    fun show(raw: String, templates: NameTemplates, isFile: Boolean, parent: ReleaseInfo? = null): ShownName {
        val r = ReleaseName.parse(raw) ?: return ShownName(raw, emptyList(), cleaned = false)
        var template = if (isFile) templates.file else templates.torrent
        var name = render(template, r)
        if (isFile && name.isEmpty()) { template = templates.torrent; name = render(template, r) }
        if (name.isEmpty()) return ShownName(raw, emptyList(), cleaned = false)
        val inName = varsIn(template).filter { v -> v.of(r)?.let { name.contains(it) } == true }.toSet()
        val badges = NameVar.BADGES.mapNotNull { v ->
            val value = v.of(r) ?: return@mapNotNull null
            if (v in inName) null
            else if (parent != null && v.of(parent) == value) null
            else if (v == NameVar.Title && name.contains(value)) null
            else value
        }
        return ShownName(name, badges, cleaned = true)
    }
}
