package app.softfog.tbdm.ui.tree

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/** One line of the help: what to type and what it does. */
private data class Example(val query: String, val meaning: String)

private val examples = listOf(
    Example("avtr s02", "Fuzzy: the letters in this order, gaps allowed. Spaces separate terms; every term must match."),
    Example("'S02E04", "Exact text (after the quote)."),
    Example("^Avatar", "Path starts with this."),
    Example(".mkv$", "Path ends with this."),
    Example("!sample", "Leave out paths containing this (exact)."),
    Example("mkv$ | mp4$", "Either term matches (|)."),
    Example("avatar 720p !sample", "Combine: all fuzzy terms match and the excluded one doesn't."),
    Example("S02", "Smart case: a capital letter makes that term case-sensitive; all lower case ignores case."),
)

/**
 * The filter's syntax with examples (spec 06-filter.md), in a bottom sheet (D-051). Tapping an
 * example puts it in the filter field, so it can be tried at once.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilterHelpSheet(onTry: (String) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Filter syntax (fzf)", style = MaterialTheme.typography.titleMedium)
            Text("Matches the file's path inside the torrent. Best matches come first. Tap an example to try it.", style = MaterialTheme.typography.bodySmall)
            examples.forEach { e ->
                Row(Modifier.fillMaxWidth().clickable { onTry(e.query) }.padding(vertical = 10.dp)) {
                    Text(e.query, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(150.dp))
                    Text(e.meaning, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                }
            }
            Text("Selecting while a filter is on affects only the files shown.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 12.dp))
        }
    }
}
