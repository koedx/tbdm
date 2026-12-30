package app.softfog.tbdm.data

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import app.softfog.tbdm.ui.rules.wrap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PatternReferenceTest {
    @Test fun everyPieceCanBeReadAndUsed() {
        for (r in PatternReference.entries) {
            val p = r.before + (if (r.after.isEmpty()) "" else "Office" + r.after)
            assertNull(p, PatternExplain.explain(p).problem)
            assertNull(p, ShowFolders.patternError(p))
        }
    }

    @Test fun aPieceGoesAtTheCursorOrAroundTheSelection() {
        assertEquals(TextFieldValue("ab\\.cd", TextRange(4)), wrap(TextFieldValue("abcd", TextRange(2)), "\\.", ""))
        assertEquals(TextFieldValue("a(?:bc)?d", TextRange(8)), wrap(TextFieldValue("abcd", TextRange(1, 3)), "(?:", ")?"))
        assertEquals(TextFieldValue("(?:)?", TextRange(3)), wrap(TextFieldValue(""), "(?:", ")?"))
    }
}
