package app.softfog.tbdm.ui.tree

import app.softfog.tbdm.data.JobState
import app.softfog.tbdm.data.SavedState

/** How a filter facet narrows the Library (D-131): everything, only files that have it, or only files that don't. */
enum class FacetMode(val label: String) { Any("Any"), Only("Only"), Hide("Hide") }

/**
 * The Library's filter facets (D-131), one registry for the funnel menu, the hidden count and
 * Show all. Each is a fact about a file; [note] explains one in the menu. Adding a facet here adds
 * it everywhere; `FacetsTest` checks each one's rule.
 */
enum class LibraryFacet(val label: String, val note: String? = null, val quality: Boolean = false) {
    /** A saved copy anywhere (attached or not), or a finished job whose record isn't written yet. */
    Saved("Saved"),
    /** A saved copy on a storage that is attached and holds it, so it can be opened or moved now. */
    Attached("Attached", "on storage that's attached now"),
    Watched("Watched"),
    /** A job still to download (queued, downloading, paused, skipped, needs attention). */
    Queued("Queued"),
    /** A saved copy isn't where it was recorded on an attached storage (Relink). */
    NotFound("Not found"),

    // Quality (D-133), from the release name: the file's own, else its folder's or torrent's.
    Uhd("2160p", quality = true),
    FullHd("1080p", quality = true),
    Hd("720p", quality = true),
    Hdr("HDR", "HDR10, HDR10+ or Dolby Vision", quality = true);

    companion object {
        /** The facts of one file, from its best saved copy, its job, its Watched mark and its [path]'s release name. */
        fun of(state: SavedState?, job: JobProgress?, watched: Boolean, path: String? = null): Set<LibraryFacet> = buildSet {
            if (TreeBuilder.isSaved(state, job)) add(Saved)
            if (state == SavedState.Here) add(Attached)
            if (watched) add(Watched)
            if (job != null && job.state != JobState.Completed) add(Queued)
            if (state == SavedState.Missing) add(NotFound)
            if (path != null) addAll(qualityOf(path))
        }

        /** Resolution and HDR of the nearest part of [path] that names them, file first. */
        fun qualityOf(path: String): Set<LibraryFacet> {
            val parts = path.split('/').filter { it.isNotBlank() }.asReversed().mapNotNull { app.softfog.tbdm.ui.names.ReleaseName.parse(it) }
            val res = parts.firstNotNullOfOrNull { it.resolution }
            val hdr = parts.firstNotNullOfOrNull { it.hdr }
            return buildSet {
                when (res) { "2160p" -> add(Uhd); "1080p" -> add(FullHd); "720p" -> add(Hd) }
                if (hdr != null) add(Hdr)
            }
        }
    }
}

/** The facets' modes; missing ones are Any. */
data class Facets(val modes: Map<LibraryFacet, FacetMode> = emptyMap()) {
    fun mode(f: LibraryFacet): FacetMode = modes[f] ?: FacetMode.Any
    /** Anything narrowing the list: the funnel shows its dot and the field says how many are hidden. */
    val active: Boolean get() = modes.values.any { it != FacetMode.Any }
    /** A quality facet is set, so files' names need parsing (D-133). */
    val quality: Boolean get() = modes.keys.any { it.quality }
    fun with(f: LibraryFacet, m: FacetMode) = Facets(if (m == FacetMode.Any) modes - f else modes + (f to m))

    /** Whether a file with [facts] stays shown. */
    fun keeps(facts: Set<LibraryFacet>): Boolean = modes.all { (f, m) ->
        when (m) {
            FacetMode.Any -> true
            FacetMode.Only -> f in facts
            FacetMode.Hide -> f !in facts
        }
    }
}
