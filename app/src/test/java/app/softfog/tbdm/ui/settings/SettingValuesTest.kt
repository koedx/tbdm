package app.softfog.tbdm.ui.settings

import app.softfog.tbdm.download.RetryPolicy
import app.softfog.tbdm.log.LogLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Session settings as text (D-109): a host takes only the values its own screen offers. */
class SettingValuesTest {
    @Test fun retriesRoundTrip() {
        val p = RetryPolicy(3, 120, 5)
        assertEquals(p, SettingValues.parseRetries(SettingValues.retries(p)))
    }

    @Test fun retriesOutsideTheChoicesAreRefused() {
        assertNull(SettingValues.parseRetries("4,60,3"))
        assertNull(SettingValues.parseRetries("5,61,3"))
        assertNull(SettingValues.parseRetries("5,60"))
        assertNull(SettingValues.parseRetries("a,b,c"))
        assertNull(SettingValues.parseRetries(null))
    }

    @Test fun speedOnlyFromTheChoices() {
        assertEquals(1L shl 20, SettingValues.parseSpeed((1L shl 20).toString()))
        assertEquals(0L, SettingValues.parseSpeed("0"))
        assertNull(SettingValues.parseSpeed("12345"))
        assertNull(SettingValues.parseSpeed("-1"))
    }

    @Test fun onOffAndLevels() {
        assertEquals(true, SettingValues.parseOnOff("on"))
        assertEquals(false, SettingValues.parseOnOff("off"))
        assertNull(SettingValues.parseOnOff("yes"))
        assertEquals(LogLevel.Debug, SettingValues.parseLogLevel("Debug"))
        assertNull(SettingValues.parseLogLevel("Verbose"))
    }

    @Test fun everyRemoteSettingHasAValueCodec() {
        // The host sends and accepts exactly these (HostServer.settingsFlow / setSetting).
        assertEquals(
            setOf("speedLimit", "retries", "autoSort", "showFolders", "batterySaver", "downloadLocation", "diagnostics", "silentInstall"),
            SettingsRegistry.all.filter { it.remote }.map { it.id }.toSet(),
        )
    }
}
