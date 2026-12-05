package app.softfog.tbdm.ui.tree

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

enum class MainView { Library, Queue }

/** The dashboard's view switch (D-036, D-053): a Material segmented button under the top bar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewSwitcher(current: MainView, queueCount: Int, onSelect: (MainView) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        val views = MainView.entries
        views.forEachIndexed { i, v ->
            SegmentedButton(
                selected = current == v,
                onClick = { onSelect(v) },
                shape = SegmentedButtonDefaults.itemShape(index = i, count = views.size),
            ) { Text(if (v == MainView.Queue) "Queue ($queueCount)" else "Library") }
        }
    }
}
