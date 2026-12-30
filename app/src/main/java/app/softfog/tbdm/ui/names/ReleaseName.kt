package app.softfog.tbdm.ui.names

import java.util.concurrent.ConcurrentHashMap

/**
 * What a release name says (D-133): `Severance.S02E01.Hello.Ms.Cobel.1080p.ATVP.WEB-DL.DDP5.1.HEVC-FLUX.mkv`
 * gives title "Severance", S02E01, episode title "Hello Ms Cobel", 1080p, WEB-DL, H.265, DD+ 5.1,
 * group FLUX. TBxDM's own patterns, written for the names in a TorBox library; projects such as
 * parse-torrent-title and the *arr apps were only a reference for which parts matter.
 */
data class ReleaseInfo(
    val title: String,
    val year: Int? = null,
    val season: Int? = null,
    /** Last season of a multi-season pack (S01-S03); null for one season. */
    val seasonTo: Int? = null,
    val episodes: List<Int> = emptyList(),
    val episodeTitle: String? = null,
    val resolution: String? = null,
    val source: String? = null,
    val codec: String? = null,
    val hdr: String? = null,
    val audio: String? = null,
    val group: String? = null,
    val edition: String? = null,
    val extension: String? = null,
) {
    /** "S02E01", "S02E01-E03", "S02", "S01-S03"; null when the name has no season. */
    val seasonEpisode: String? get() {
        val s = season ?: return episodes.takeIf { it.isNotEmpty() }?.let { e -> "E" + pad(e.first()) + if (e.size > 1) "-E" + pad(e.last()) else "" }
        val head = "S" + pad(s) + (seasonTo?.let { "-S" + pad(it) } ?: "")
        return if (episodes.isEmpty()) head else head + "E" + pad(episodes.first()) + if (episodes.size > 1) "-E" + pad(episodes.last()) else ""
    }

    private fun pad(n: Int) = n.toString().padStart(2, '0')
}

object ReleaseName {
    private val cache = ConcurrentHashMap<String, Any>()
    private val NONE = Any()

    /** The parts of [raw], or null when it doesn't look like a release name (then it is shown as it is). Memoised. */
    fun parse(raw: String): ReleaseInfo? = memo(raw) { doParse(withoutSite(raw), false) }

    /**
     * The parts as read before 0.7.40, when a site's name in front counted as title or group. Only
     * for paths decided then ([app.softfog.tbdm.data.TidyPaths.V1]), which must come out the same.
     */
    fun parseV1(raw: String): ReleaseInfo? = memo("\u0000$raw") { doParse(raw, true) }

    private fun memo(key: String, parse: () -> ReleaseInfo?): ReleaseInfo? {
        val hit = cache[key]
        if (hit != null) return hit as? ReleaseInfo
        val r = runCatching(parse).getOrNull()
        if (cache.size > 20_000) cache.clear()
        cache[key] = r ?: NONE
        return r
    }

    /** [raw]'s name without the site an uploader put in front: `www.UIndex.org    -    `, `[ Torrent911.com ] `. */
    fun withoutSite(raw: String): String {
        val name = raw.substringAfterLast('/')
        val rest = SITE.replace(name, "")
        return if (rest.count { it.isLetter() } >= 2) rest else name
    }

    /** Whether [word] alone is a release fact: a resolution, source, codec, HDR, audio or edition, or `10bit`, `6CH`. */
    fun isFact(word: String): Boolean =
        listOf(RES, SOURCE, CODEC, HDR, AUDIO, EDITION, BITS).any { it.find(word)?.range?.first == 0 }

    private val BITS = Regex("""^(?:\d{1,2}[ .-]?bit|\dch)\b""", RegexOption.IGNORE_CASE)

    private val SITE = Regex("""^\s*(?:www\.[A-Za-z0-9-]+\.[A-Za-z]{2,6}|[\[(]\s*(?:www\.)?[A-Za-z0-9-]+\.(?:com|org|net|to|cc|me|ws|info|io|xyz|site|lol|pro|se|nz|eu|ru)\s*[\])])[\s._-]*""", RegexOption.IGNORE_CASE)

    private val EXT = Regex("""\.(mkv|mp4|m4v|avi|ts|m2ts|wmv|mov|webm|mp3|m4a|m4b|flac|aac|ogg|opus|srt|ass|sub|idx|nfo|txt|jpg|png|epub|pdf|zip|rar|7z)$""", RegexOption.IGNORE_CASE)
    private val SXE = Regex("""\bS(\d{1,2})[ ._-]?E(\d{1,3})(?:(?:[ ._-]?E|-)(\d{1,3}))*""", RegexOption.IGNORE_CASE)
    /** As [SXE] and [SEASONS], also after an underscore, which `\b` takes for a letter (`Show_S01E01_Title`). */
    private val SXE2 = Regex("""(?<![A-Za-z0-9])S(\d{1,2})[ ._-]?E(\d{1,3})(?:(?:[ ._-]?E|-)(\d{1,3}))*""", RegexOption.IGNORE_CASE)
    private val SEASONS2 = Regex("""(?<![A-Za-z0-9])S(\d{1,2})(?:[ ._-]?-[ ._-]?S?(\d{1,2}))?(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)
    private val COMPLETE_END = Regex("""[\s,-]*\b(?:the\s+)?complete(?:\s+(?:tv\s+)?(?:series|collection|show|seasons?))?[\s,-]*$""", RegexOption.IGNORE_CASE)
    private val NXN = Regex("""\b(\d{1,2})x(\d{2,3})\b""", RegexOption.IGNORE_CASE)
    private val SEASONS = Regex("""\bS(\d{1,2})(?:[ ._-]?-[ ._-]?S?(\d{1,2}))?\b""", RegexOption.IGNORE_CASE)
    private val SEASON_WORD = Regex("""\bSeasons?[ ._-]?(\d{1,2})(?:[ ._-]?(?:-|to)[ ._-]?(\d{1,2}))?\b""", RegexOption.IGNORE_CASE)
    private val YEAR = Regex("""(?<![0-9])(19[2-9]\d|20[0-4]\d)(?![0-9p])""")
    private val RES = Regex("""\b(2160|1080|720|576|480)[pi]\b|\b(4K|UHD)\b""", RegexOption.IGNORE_CASE)
    private val SOURCE = Regex("""\b(WEB[ .-]?DL|WEB[ .-]?Rip|WEB|Blu[ .-]?Ray|BDRip|BRRip|BDRemux|Remux|HDTV|DVDRip|DVD|HDRip)\b""", RegexOption.IGNORE_CASE)
    private val CODEC = Regex("""\b(x264|x265|H[ .]?264|H[ .]?265|HEVC|AVC|AV1|XviD|DivX|VP9)\b""", RegexOption.IGNORE_CASE)
    private val HDR = Regex("""\b(HDR10\+|HDR10Plus|HDR10|HDR|DV|DoVi|Dolby[ .]Vision)\b""", RegexOption.IGNORE_CASE)
    private val AUDIO = Regex("""\b(DDP|DD\+|E-?AC-?3|TrueHD|Atmos|DTS[ .-]?HD[ .-]?MA|DTS[ .-]?HD|DTS[ .-]?X|DTS|DD|AC-?3|AAC|FLAC|Opus|MP3|LPCM)[ .]?(\d\.\d)?""", RegexOption.IGNORE_CASE)
    private val EDITION = Regex("""\b(REPACK|PROPER|EXTENDED|UNRATED|UNCUT|IMAX|REMASTERED|DIRECTORS?[ .']?CUT|THEATRICAL)\b""", RegexOption.IGNORE_CASE)
    private val GROUP_END = Regex("""-([A-Za-z0-9]{2,20})(?:\[[^\]]*\])?$""")
    private val GROUP_START = Regex("""^\[([^\]]{2,30})\]""")

    private fun doParse(raw: String, v1: Boolean): ReleaseInfo? {
        val ext = EXT.find(raw)?.groupValues?.get(1)?.lowercase()
        var s = raw.substringAfterLast('/').let { if (ext != null) it.dropLast(ext.length + 1) else it }
        val groupStart = GROUP_START.find(s)?.groupValues?.get(1)
        if (groupStart != null) s = s.removePrefix("[$groupStart]").trim()

        val sxe = (if (v1) SXE else SXE2).find(s)
        val nxn = if (sxe == null) NXN.find(s) else null
        val seasons = if (sxe == null && nxn == null) (if (v1) SEASONS else SEASONS2).find(s) ?: SEASON_WORD.find(s) else null
        var season: Int? = null
        var seasonTo: Int? = null
        var episodes = emptyList<Int>()
        when {
            sxe != null -> {
                season = sxe.groupValues[1].toInt()
                episodes = Regex("""(?:E|-)(\d{1,3})""", RegexOption.IGNORE_CASE).findAll(sxe.value.substring(sxe.value.indexOfFirst { it == 'E' || it == 'e' })).map { it.groupValues[1].toInt() }.toList()
            }
            nxn != null -> { season = nxn.groupValues[1].toInt(); episodes = listOf(nxn.groupValues[2].toInt()) }
            seasons != null -> { season = seasons.groupValues[1].toInt(); seasonTo = seasons.groupValues[2].takeIf { it.isNotEmpty() }?.toInt()?.takeIf { it != season } }
        }
        val resM = RES.find(s)
        val resolution = resM?.let { m -> m.groupValues[1].takeIf { it.isNotEmpty() }?.let { "${it}p" } ?: "2160p" }
        val sourceM = SOURCE.find(s)
        val source = sourceM?.groupValues?.get(1)?.let(::normSource)
        val codecM = CODEC.find(s)
        val codec = codecM?.groupValues?.get(1)?.let(::normCodec)
        val hdrM = HDR.find(s)
        val hdr = hdrM?.groupValues?.get(1)?.let(::normHdr)
        val audioM = AUDIO.find(s)
        val audio = audioM?.let { m -> normAudio(m.groupValues[1]) + (m.groupValues[2].takeIf { it.isNotEmpty() }?.let { " $it" } ?: "") }
        val editionM = EDITION.find(s)
        val edition = editionM?.groupValues?.get(1)?.uppercase()?.replace(Regex("[ .']"), " ")

        // The title ends where the first fact starts; the year counts only there or after it.
        val facts = listOfNotNull(sxe, nxn, seasons, resM, sourceM, codecM, hdrM, editionM)
        // "Kingdom Complete Series, Season 1,2,3 S01-S03": the words before the season range count too.
        val word = if (v1 || seasons == null) null else SEASON_WORD.find(s)
        val firstFact = listOfNotNull(facts.minOfOrNull { it.range.first }, word?.range?.first).minOrNull() ?: s.length
        val yearM = YEAR.findAll(s).lastOrNull { it.range.first <= firstFact + 1 && it.range.first > 0 }
            ?: YEAR.findAll(s).firstOrNull { it.range.first > 0 && it.range.first > firstFact }
        val titleEnd = minOf(firstFact, yearM?.range?.first ?: Int.MAX_VALUE)
        if (season == null && episodes.isEmpty() && resolution == null && source == null && yearM == null) return null
        val title = clean(s.substring(0, titleEnd.coerceAtMost(s.length))).let { t -> if (v1 || seasons == null) t else COMPLETE_END.replace(t, "").ifEmpty { t } }
        if (title.isEmpty()) return null

        val episodeTitle = if (sxe != null || nxn != null) {
            val m = sxe ?: nxn!!
            val after = m.range.last + 1
            val next = listOfNotNull(resM, sourceM, codecM, hdrM, editionM, audioM, yearM).map { it.range.first }.filter { it >= after }.minOrNull() ?: s.length
            clean(s.substring(after, next).let { t -> GROUP_END.find(t)?.let { t.removeRange(it.range) } ?: t }).takeIf { it.length >= 2 }
        } else null
        val group = groupStart ?: GROUP_END.find(s)?.groupValues?.get(1)?.takeIf { g ->
            // A codec or a source glued to a dash is not a group.
            !CODEC.matches(g) && !SOURCE.matches(g) && !RES.matches(g) && g.lowercase() !in setOf("dl", "rip", "hd", "ma")
        }
        return ReleaseInfo(
            title = title, year = yearM?.value?.toInt(), season = season, seasonTo = seasonTo, episodes = episodes,
            episodeTitle = episodeTitle, resolution = resolution, source = source, codec = codec, hdr = hdr, audio = audio,
            group = group, edition = edition, extension = ext,
        )
    }

    private fun clean(t: String): String =
        t.replace(Regex("""(?<=\D)\.|\.(?=\D)|_"""), " ").replace(Regex("""[\[\]()\{\}]"""), " ")
            .replace(Regex("""\s+"""), " ").trim().trim('-', '.', ' ', ',')

    private fun normSource(v: String): String {
        val k = v.uppercase().replace(Regex("[ .-]"), "")
        return when {
            k == "WEBDL" -> "WEB-DL"
            k == "WEBRIP" -> "WEBRip"
            k == "WEB" -> "WEB"
            k == "BLURAY" -> "BluRay"
            k == "BDREMUX" || k == "REMUX" -> "Remux"
            k == "BDRIP" || k == "BRRIP" -> "BDRip"
            k == "HDTV" -> "HDTV"
            k == "DVDRIP" || k == "DVD" -> "DVD"
            else -> v
        }
    }

    private fun normCodec(v: String): String = when (v.uppercase().replace(Regex("[ .]"), "")) {
        "X264", "H264", "AVC" -> "H.264"
        "X265", "H265", "HEVC" -> "H.265"
        "AV1" -> "AV1"
        "XVID" -> "XviD"
        "DIVX" -> "DivX"
        "VP9" -> "VP9"
        else -> v
    }

    private fun normHdr(v: String): String = when (v.uppercase().replace(Regex("[ .]"), "")) {
        "HDR10+", "HDR10PLUS" -> "HDR10+"
        "HDR10" -> "HDR10"
        "DV", "DOVI", "DOLBYVISION" -> "DV"
        else -> "HDR"
    }

    private fun normAudio(v: String): String = when (v.uppercase().replace(Regex("[ .-]"), "")) {
        "DDP", "DD+", "EAC3" -> "DD+"
        "DD", "AC3" -> "DD"
        "TRUEHD" -> "TrueHD"
        "ATMOS" -> "Atmos"
        "DTSHDMA" -> "DTS-HD MA"
        "DTSHD" -> "DTS-HD"
        "DTSX" -> "DTS:X"
        else -> v.uppercase()
    }
}
