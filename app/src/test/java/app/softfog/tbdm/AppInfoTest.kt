package app.softfog.tbdm

import org.junit.Assert.assertEquals
import org.junit.Test

class AppInfoTest {
    @Test fun hudShowsTheCiRun() = assertEquals("v0.5.12 (66) · 2026-12-09", AppInfo.hud("0.5.12", 66, "2026-12-09"))

    @Test fun localBuildSaysLocal() = assertEquals("v0.5.12 (local) · 2026-12-09", AppInfo.hud("0.5.12", 0, "2026-12-09"))
}
