package app.softfog.tbdm.remote

import app.softfog.core.update.ShizukuStatus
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

    @Test fun `silent install and why Android asks`() {
        val off = HostUpdate.of(UpdateState.Installing, "t", "l", "Phone", false, ShizukuStatus.Ready)
        assertEquals("Tap Update on Phone to finish (silent install is off there)", off.status)
        assertEquals("Shizuku is ready there", off.silent)
        assertEquals("Tap Update on Phone to finish (Shizuku isn't running there)", HostUpdate.of(UpdateState.Installing, "t", "l", "Phone", true, ShizukuStatus.NotRunning).status)
        assertEquals("Updating Phone to l. It installs silently with Shizuku", HostUpdate.started("l", "Phone", true, ShizukuStatus.Ready))
        assertEquals("Updating Phone to l. When Android asks, tap Update on Phone (silent install is off there)", HostUpdate.started("l", "Phone", false, ShizukuStatus.Ready))
    }

    @Test fun `a ready Shizuku that didn't answer is named`() {
        val u = HostUpdate.of(UpdateState.Installing, "t", "l", "Phone", true, ShizukuStatus.Ready, "Shizuku's install helper didn't start within 30 s")
        assertEquals("Tap Update on Phone to finish (Shizuku's install helper didn't start within 30 s)", u.status)
        assertTrue(u.needsTap)
    }

    @Test fun `failures pass through`() {
        assertEquals("no space", HostUpdate.of(UpdateState.Failed("no space"), null, null, "Phone").status)
        assertTrue(HostUpdate.of(UpdateState.Checking, null, null, "Phone").busy)
    }
}
