package app.softfog.tbdm.ui.tree

import app.softfog.tbdm.data.JobState
import app.softfog.tbdm.data.SavedState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Library's filter facets (D-131): each fact's rule, and Any / Only / Hide. */
class FacetsTest {
    @Test fun `each facet's fact`() {
        assertEquals(setOf(LibraryFacet.Saved, LibraryFacet.Attached), LibraryFacet.of(SavedState.Here, null, false))
        assertEquals(setOf(LibraryFacet.Saved), LibraryFacet.of(SavedState.Away, null, false))
        assertEquals(setOf(LibraryFacet.NotFound), LibraryFacet.of(SavedState.Missing, null, false))
        // A finished job whose record isn't written yet counts as saved, not yet as attached.
        assertEquals(setOf(LibraryFacet.Saved), LibraryFacet.of(null, JobProgress(100, 100, JobState.Completed), false))
        assertEquals(setOf(LibraryFacet.Queued, LibraryFacet.Watched), LibraryFacet.of(null, JobProgress(5, 100, JobState.Paused), true))
        assertEquals(emptySet<LibraryFacet>(), LibraryFacet.of(null, null, false))
    }

    @Test fun `only, hide and any`() {
        val attachedOnly = Facets().with(LibraryFacet.Attached, FacetMode.Only)
        assertTrue(attachedOnly.active)
        assertTrue(attachedOnly.keeps(setOf(LibraryFacet.Saved, LibraryFacet.Attached)))
        assertFalse(attachedOnly.keeps(setOf(LibraryFacet.Saved)))
        val hideBoth = Facets().with(LibraryFacet.Saved, FacetMode.Hide).with(LibraryFacet.Watched, FacetMode.Hide)
        assertFalse(hideBoth.keeps(setOf(LibraryFacet.Watched)))
        assertTrue(hideBoth.keeps(setOf(LibraryFacet.Queued)))
        // Back to Any drops it, so Show all and a clean menu agree.
        assertFalse(attachedOnly.with(LibraryFacet.Attached, FacetMode.Any).active)
    }

    @Test fun `quality comes from the nearest name that says it`() {
        assertEquals(setOf(LibraryFacet.FullHd), LibraryFacet.qualityOf("Severance.S02.1080p.WEB-DL-FLUX/Severance.S02E01.mkv"))
        assertEquals(setOf(LibraryFacet.Uhd, LibraryFacet.Hdr), LibraryFacet.qualityOf("Dune.2024.2160p.BluRay.HDR10-FGT/Dune.2024.2160p.BluRay.HDR10-FGT.mkv"))
        assertEquals(setOf(LibraryFacet.Hd), LibraryFacet.qualityOf("Show.S01.1080p/Show.S01E01.720p.HDTV.mkv"))
        assertEquals(emptySet<LibraryFacet>(), LibraryFacet.qualityOf("Photos/IMG_0001.jpg"))
        assertTrue(Facets().with(LibraryFacet.Hdr, FacetMode.Only).quality)
    }
}
