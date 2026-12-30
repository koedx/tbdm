package app.softfog.tbdm.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test

/** The bar style (spec 14-ui-conventions.md, Bar style): the default, and which names the pill has room for. */
class BarStyleTest {
    @Test fun standardUnlessPillWasChosen() {
        assertEquals(BarStyle.Standard, Bars().style)
        assertEquals(BarStyle.Standard, BarStyle.of(null))
        assertEquals(BarStyle.Standard, BarStyle.of("Something newer"))
        assertEquals(BarStyle.Pill, BarStyle.of("Pill"))
    }

    @Test fun namesFollowTheWidth() {
        assertEquals(PillNames.Current, PillNames.fitting(600, 1f, all = false))
        assertEquals(PillNames.All, PillNames.fitting(600, 1f, all = true))
        // A phone: the current name if anything, whatever was asked for.
        assertEquals(PillNames.Current, PillNames.fitting(411, 1f, all = true))
        assertEquals(PillNames.None, PillNames.fitting(360, 1f, all = true))
    }

    @Test fun largerTextNeedsMoreRoom() {
        assertEquals(PillNames.Current, PillNames.fitting(600, 1.3f, all = true))
        assertEquals(PillNames.None, PillNames.fitting(411, 1.3f, all = false))
        // Smaller text doesn't make the icons smaller.
        assertEquals(PillNames.None, PillNames.fitting(360, 0.85f, all = false))
    }
}
