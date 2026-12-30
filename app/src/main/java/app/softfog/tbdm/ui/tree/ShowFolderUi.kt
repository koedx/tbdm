package app.softfog.tbdm.ui.tree

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.softfog.tbdm.data.ShowChoice
import app.softfog.tbdm.data.ShowFolders
import app.softfog.tbdm.data.ShowRule
import app.softfog.tbdm.ui.rules.RuleEditor
import kotlinx.coroutines.delay

/**
 * The show group's dialog in the info pane (D-137): where the torrent's episodes go inside Shows/,
 * and the three ways to change it. One tap acts; Collect into show… opens [CollectShowDialog].
 */
@Composable
fun ShowFolderDialog(torrentName: String, current: String?, userSet: Boolean, onCollect: () -> Unit, onChoose: (ShowChoice) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Show folder") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(torrentName, style = MaterialTheme.typography.bodySmall)
                Text(
                    current?.takeIf { it.isNotEmpty() }?.let { "Shows › " + it.replace("/", " › ") } ?: "No show folder: it keeps its own folder in Shows",
                    style = MaterialTheme.typography.bodyMedium,
                )
                ShowOption("Collect into show…", "Pick or edit the show folder; a show rule can collect new episodes too") { onCollect() }
                if (!current.isNullOrEmpty() || !userSet) ShowOption("Not part of a show", "It keeps its own folder in Shows") { onChoose(ShowChoice.NoShow) }
                if (userSet) ShowOption("Automatic", "Detect the show from the name again") { onChoose(ShowChoice.Automatic) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ShowOption(label: String, detail: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Collect into show… (D-137): the show folder's name as a template of `{tokens}`, the pattern
 * behind it under Advanced, and a live list of the torrents it collects. The picked torrents always
 * go in; with "Keep as a smart folder" the pattern also collects torrents added later.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CollectShowDialog(vm: LibraryViewModel, torrentIds: List<Long>, onDismiss: () -> Unit, onDone: () -> Unit = onDismiss) {
    val draft by produceState<LibraryViewModel.CollectDraft?>(null, torrentIds) { value = vm.collectDraft(torrentIds) }
    val d = draft ?: return
    var template by rememberSaveable(d) { mutableStateOf(d.rule.template) }
    var pattern by rememberSaveable(d) { mutableStateOf(d.rule.pattern) }
    var examples by remember(d) { mutableStateOf(d.rule.examples) }
    var advanced by rememberSaveable(d) { mutableStateOf(false) }
    // The rule tester, over this dialog; what it gives back is checked, so nothing unchecked runs here.
    var testing by rememberSaveable(d) { mutableStateOf(false) }
    var keep by rememberSaveable(d) { mutableStateOf(true) }
    val groups = remember(pattern) { ShowFolders.groupNames(pattern) }
    val unknown = remember(template, groups) { ShowFolders.unknownTokens(template, groups) }
    val rule = d.rule.copy(pattern = pattern, template = template, examples = examples)
    if (testing) {
        Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, dismissOnBackPress = false)) {
            RuleEditor(
                vm, rule, torrentIds, title = "Test and build", saveLabel = "Use",
                onSave = { pattern = it.pattern; template = it.template; examples = it.examples; testing = false }, onClose = { testing = false },
            )
        }
        return
    }
    val firstName by produceState("", torrentIds) { value = vm.torrentNameOf(torrentIds.firstOrNull() ?: 0) }
    // The folder the first picked torrent gets: by the pattern, else the template from what the parser reads.
    val folder = remember(rule, firstName) {
        val regex = ShowFolders.compile(pattern)
        val t = ShowFolders.tokens(regex?.let { ShowFolders.match(it, pattern, firstName) }.orEmpty(), firstName)
        ShowFolders.render(template, t) ?: d.folder
    }
    var matches by remember { mutableStateOf<List<ShowFolders.Match>?>(null) }
    LaunchedEffect(rule, folder) {
        delay(300)
        matches = vm.collectPreview(rule, torrentIds.toSet(), folder)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Collect into show") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = template, onValueChange = { template = it }, singleLine = true,
                    label = { Text("Show folder name") },
                    supportingText = { Text(if (unknown.isNotEmpty()) "No group named ${unknown.joinToString { "{$it}" }} in the pattern" else "Shows › $folder") },
                    isError = unknown.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                )
                // Tokens: the pattern's named groups, plus what the parser reads (title, year, season).
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    (groups + ShowFolders.STANDARD).distinct().forEach { g -> AssistChip(onClick = { template = template.trimEnd() + " {$g}" }, label = { Text("{$g}") }) }
                }
                Row(Modifier.fillMaxWidth().clickable { keep = !keep }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = keep, onCheckedChange = { keep = it })
                    Text("Keep as a show rule: new torrents that match join it", style = MaterialTheme.typography.bodyMedium)
                }
                TextButton(onClick = { advanced = !advanced }) { Text(if (advanced) "Hide advanced" else "Advanced: pattern") }
                if (advanced) {
                    Text(pattern, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                    TextButton(onClick = { testing = true }) { Text("Test and build…") }
                    if (d.existing) TextButton(onClick = { vm.forgetShowRule(d.rule.id); onDismiss() }) { Text("Forget this show rule") }
                }
                val list = matches
                Text(
                    when {
                        list == null -> "Looking for matches…"
                        else -> "${list.count { it.picked }} picked" + list.count { !it.picked }.let { n -> if (n == 1) " · 1 other matches" else if (n > 1) " · $n others match" else "" }
                    },
                    style = MaterialTheme.typography.labelMedium,
                )
                if (!list.isNullOrEmpty()) LazyColumn(Modifier.heightIn(max = 220.dp)) {
                    items(list, key = { it.torrentId }) { m -> MatchRow(m) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = unknown.isEmpty(), onClick = { vm.collectIntoShow(torrentIds, rule, folder, keep); onDone() }) { Text("Collect") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** One torrent in the live list: picked ones say so; a match already placed elsewhere says it stays. */
@Composable
private fun MatchRow(m: ShowFolders.Match) {
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(m.name, style = MaterialTheme.typography.bodySmall)
        val stays = !m.picked && m.decided != null && m.decided != m.folder
        Text(
            when {
                stays && m.decided!!.isEmpty() -> "stays in its own folder (already started)"
                stays -> "stays in ${m.decided!!.replace("/", " › ")} (already started)"
                else -> (if (m.picked) "picked → " else "matches → ") + (m.folder?.replace("/", " › ") ?: "?")
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Tidy existing files… (D-139, D-142; was Organize Shows…): the downloaded shows that aren't in a
 * show folder, or are but whose paths tidying would change, grouped by the show folder they would
 * go to, each group ticked. A tap on a group opens Collect into show… for its
 * torrents (to rename it or change its pattern). Nothing moves until Organize; the moves then run
 * with the usual progress strip, and folders they leave empty are removed.
 */
@Composable
fun OrganizeShowsDialog(vm: LibraryViewModel, onDismiss: () -> Unit) {
    var rescan by remember { mutableStateOf(0) }
    val plan by produceState<LibraryViewModel.OrganizePlan?>(null, rescan) { value = vm.organizeScan() }
    var unticked by rememberSaveable { mutableStateOf(setOf<String>()) }
    var collect by remember { mutableStateOf<List<Long>?>(null) }
    collect?.let { ids -> CollectShowDialog(vm, ids, onDismiss = { collect = null }, onDone = { collect = null; rescan++ }) }
    val p = plan
    val chosen = p?.groups.orEmpty().filter { it.first !in unticked }.flatMap { it.second }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tidy existing files") },
        text = {
            when {
                p == null -> Text("Looking for downloaded files outside show folders or with untidy paths…")
                p.groups.isEmpty() && p.unknown.isEmpty() -> Text("Every downloaded show is already in its show folder, and every path is tidy.")
                else -> LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    item {
                        Text(
                            "${chosen.size} torrent(s), ${chosen.sumOf { it.files }} file(s), ${app.softfog.tbdm.download.formatBytes(chosen.sumOf { it.bytes })} move into show folders or tidy paths. " +
                                "Each file is copied, checked, then removed from its old place; folders left empty go. Started downloads move with their partial files.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    p.groups.forEach { (show, torrents) ->
                        item(key = "g:$show") {
                            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = show !in unticked, onCheckedChange = { on -> unticked = if (on) unticked - show else unticked + show })
                                Column(Modifier.weight(1f).clickable(enabled = torrents.all { it.place != null }) { collect = torrents.map { it.torrentId } }) {
                                    Text(show, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "${torrents.size} torrent(s) · ${app.softfog.tbdm.download.formatBytes(torrents.sumOf { it.bytes })}" + if (torrents.all { it.place != null }) " · tap to rename or change" else "",
                                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        items(torrents, key = { "t:${it.torrentId}" }) { t ->
                            Column(Modifier.fillMaxWidth().padding(start = 48.dp, bottom = 2.dp)) {
                                Text(t.name, style = MaterialTheme.typography.bodySmall)
                                Text(
                                    "→ " + (t.place?.folder?.replace("/", " › ") ?: t.sorted ?: "?") + when {
                                        t.tidyOnly -> " (already there; paths tidied)"
                                        t.place?.flat == true -> " (its own folder left out)"
                                        else -> ""
                                    },
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    if (p.unknown.isNotEmpty()) {
                        item(key = "unknown") {
                            Text(
                                "No show found in the name: tap one to collect it by hand",
                                style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                            )
                        }
                        items(p.unknown, key = { "u:${it.torrentId}" }) { t ->
                            Text(
                                t.name, style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.fillMaxWidth().clickable { collect = listOf(t.torrentId) }.padding(vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = chosen.isNotEmpty(), onClick = { vm.organize(chosen); onDismiss() }) { Text("Tidy ${chosen.size}") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
