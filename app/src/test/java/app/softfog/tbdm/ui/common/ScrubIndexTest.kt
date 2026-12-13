package app.softfog.tbdm.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test

class ScrubIndexTest {
    @Test fun `thumb position maps to the first item shown`() {
        assertEquals(0, scrubIndex(0f, 100, 10))
        assertEquals(45, scrubIndex(0.5f, 100, 10))
        assertEquals(90, scrubIndex(1f, 100, 10))
        assertEquals(90, scrubIndex(1.7f, 100, 10))
        assertEquals(0, scrubIndex(-1f, 100, 10))
        assertEquals(0, scrubIndex(0.5f, 0, 0))
    }
}
