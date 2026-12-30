package app.softfog.tbdm.ui.rules

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.R
import app.softfog.tbdm.data.RuleTest
import app.softfog.tbdm.data.ShowRule
import app.softfog.tbdm.ui.common.BackAction
import app.softfog.tbdm.ui.common.IconAction
import app.softfog.tbdm.ui.common.TbSnackbarHost
import app.softfog.tbdm.ui.tree.LibraryViewModel
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * Settings → Tidy paths → Show rules: every rule in the order they are tried, with what each does
 * to the library now. A tap opens the tester; the handle changes the order.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShowRulesScreen(vm: LibraryViewModel, onBack: () -> Unit) {
    val rules by vm.showRules.collectAsStateWithLifecycle()
    // A rule's id while it is edited; NEW for a rule that isn't saved yet.
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    editing?.let { id ->
        val start = remember(id, rules.isEmpty()) { rules.firstOrNull { it.id == id } ?: ShowRule((rules.maxOfOrNull { it.id } ?: 0) + 1, "", "{title}") }
        RuleEditor(
            vm, start, emptyList(), title = if (id == NEW) "New show rule" else "Show rule", saveLabel = "Save",
            onSave = { vm.saveShowRule(it); editing = null }, onClose = { editing = null },
        )
        return
    }
    BackHandler(onBack = onBack)
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }

    var order by remember { mutableStateOf(rules) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(rules) { if (!dragging) order = rules }
    val reports = remember { mutableStateMapOf<Long, RuleTest.Report>() }
    LaunchedEffect(rules) { rules.forEach { reports[it.id] = vm.testShowRule(it, emptySet()) } }

    var forgetting by remember { mutableStateOf<ShowRule?>(null) }
    forgetting?.let { r ->
        AlertDialog(
            onDismissRequest = { forgetting = null },
            title = { Text("Forget this show rule?") },
            text = { Text("\"${r.template}\" no longer collects new torrents. Torrents it placed keep their folder.") },
            confirmButton = { TextButton(onClick = { vm.forgetShowRule(r.id); forgetting = null }) { Text("Forget") } },
            dismissButton = { TextButton(onClick = { forgetting = null }) { Text("Cancel") } },
        )
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Show rules") }, navigationIcon = { BackAction(onBack) }, actions = { IconAction(R.drawable.ic_add, "New show rule") { editing = NEW } }) },
        snackbarHost = { TbSnackbarHost(snackbar) },
    ) { padding ->
        val list = rememberLazyListState()
        val reorder = rememberReorderableLazyListState(list) { from, to ->
            val a = order.indexOfFirst { it.id == from.key }
            val b = order.indexOfFirst { it.id == to.key }
            if (a >= 0 && b >= 0) order = order.toMutableList().apply { add(b, removeAt(a)) }
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding), state = list) {
            item(key = "about") {
                Note(
                    if (rules.isEmpty()) "No show rules yet. TBxDM reads the show from each name by itself; a rule is for names it gets wrong. Tap + to make one, or use Collect into show… on a torrent."
                    else "Tried from the top, before TBxDM reads the name itself; the first match wins. A change applies to torrents that haven't started yet.",
                )
            }
            items(order, key = { it.id }) { r ->
                ReorderableItem(reorder, key = r.id) { lifted ->
                    Surface(tonalElevation = if (lifted) 6.dp else 0.dp) {
                        Column {
                            Row(Modifier.fillMaxWidth().clickable { editing = r.id }.padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(r.template, style = MaterialTheme.typography.titleMedium)
                                    Text(r.pattern, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    val p = reports[r.id]
                                    Text(ruleSummary(r, p), style = MaterialTheme.typography.labelMedium, color = if (p?.error != null || (p?.wrong ?: 0) > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (order.size > 1) Icon(
                                    painterResource(R.drawable.ic_drag_handle), contentDescription = "Drag to reorder",
                                    modifier = Modifier.draggableHandle(onDragStarted = { dragging = true }, onDragStopped = {
                                        dragging = false
                                        if (order.map { it.id } != rules.map { it.id }) vm.orderShowRules(order.map { it.id })
                                    }).padding(12.dp),
                                )
                                RuleMenu(onForget = { forgetting = r })
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
}

private const val NEW = -1L

@Composable
private fun RuleMenu(onForget: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconAction(R.drawable.ic_more_vert, "More") { open = true }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Forget…") }, onClick = { open = false; onForget() })
        }
    }
}

/** What a rule does now, for its row. */
internal fun ruleSummary(rule: ShowRule, report: RuleTest.Report?): String = when {
    report == null -> "Checking…"
    report.error != null -> report.error
    else -> "Matches ${report.matching} of ${report.total} torrents" + when {
        rule.examples.isEmpty() -> ""
        report.wrong == 0 -> " · ${rule.examples.size} marked, all as marked"
        else -> " · ${report.wrong} of ${rule.examples.size} marked names do otherwise"
    }
}
