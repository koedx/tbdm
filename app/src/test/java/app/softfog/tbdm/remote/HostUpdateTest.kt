package app.softfog.tbdm.remote

import app.softfog.core.update.UpdateState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HostUpdateTest {
    @Test fun `idle offers the build and says nothing`() {
        val u = HostUpdate.of(UpdateState.Idle, "dev-abc1234-run90", "0.7.3 (90)", "Phone")
        assertEquals("dev-abc1234-run90", u.offered)
        assertNull(u.status)
        assertFalse(u.busy)
    }

    @Test fun `downloading shows the percentage and is busy`() {
        val u = HostUpdate.of(UpdateState.Downloading(50, 200, 10, 15, "note"), "t", "l", "Phone")
        assertEquals("Downloading the update · 25%", u.status)
        assertTrue(u.busy)
        assertFalse(u.needsTap)
    }

    @Test fun `waiting for Android names the host`() {
        val u = HostUpdate.of(UpdateState.Installing, "t", "l", "Phone")
        assertEquals("Tap Update on Phone to finish", u.status)
        assertTrue(u.needsTap)
    }

    @Test fun `failures pass through`() {
        assertEquals("no space", HostUpdate.of(UpdateState.Failed("no space"), null, null, "Phone").status)
        assertTrue(HostUpdate.of(UpdateState.Checking, null, null, "Phone").busy)
    }
}
