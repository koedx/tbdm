package app.softfog.tbdm.update

import app.softfog.tbdm.ResumeRule
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** D-144: downloads start by themselves only after an update that went through. */
class ResumeRuleTest {
    private val before = ResumeRule.build("0.7.30", 120, "881e773")

    @Test fun newBuildResumes() = assertTrue(ResumeRule.updateWentThrough(before, ResumeRule.build("0.7.31", 121, "abc1234")))

    @Test fun newDevBuildOfSameVersionResumes() = assertTrue(ResumeRule.updateWentThrough(before, ResumeRule.build("0.7.30", 121, "abc1234")))

    @Test fun sameBuildMeansTheInstallFailed() = assertFalse(ResumeRule.updateWentThrough(before, before))

    @Test fun flagWithoutBuildNeverResumes() = assertFalse(ResumeRule.updateWentThrough(null, before))
}
