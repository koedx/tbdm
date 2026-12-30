package app.softfog.tbdm.ui.rules

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.softfog.tbdm.data.PatternExplain
import app.softfog.tbdm.data.PatternReference
import app.softfog.tbdm.data.RuleExample
import app.softfog.tbdm.data.RuleTest
import app.softfog.tbdm.data.ShowFolders
import app.softfog.tbdm.data.ShowRule
import app.softfog.tbdm.ui.common.BackAction
import app.softfog.tbdm.ui.tree.LibraryViewModel
import kotlinx.coroutines.delay

private val ExamplesSaver = Saver<List<RuleExample>, String>(
    save = { ShowFolders.encodeRules(listOf(ShowRule(0, "", "", it))) },
    restore = { ShowFolders.decodeRules(it).firstOrNull()?.examples.orEmpty() },
)

/**
 * The show rule tester and builder (spec 17-auto-sorting.md, Rule tester): the pattern and the
 * folder name on top, then Test (what it does to this library), Build (make it from a name),
 * Explain and Reference. [picked] are the torrents being collected. Save waits for the check, so a
 * pattern that can't be read or would hang is never stored.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RuleEditor(vm: LibraryViewModel, start: ShowRule, picked: List<Long>, title: String, saveLabel: String, onSave: (ShowRule) -> Unit, onClose: () -> Unit) {
    var pattern by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(start.pattern, TextRange(start.pattern.length))) }
    var template by rememberSaveable { mutableStateOf(start.template) }
    var examples by rememberSaveable(stateSaver = ExamplesSaver) { mutableStateOf(start.examples) }
    var tab by rememberSaveable { mutableIntStateOf(if (start.pattern.isBlank()) 1 else 0) }
    val rule = start.copy(pattern = pattern.text, template = template, examples = examples)

    // The report belongs to the rule it was made for: while they differ, the check is still to come.
    var tested by remember { mutableStateOf<Pair<ShowRule, RuleTest.Report>?>(null) }
    LaunchedEffect(rule) {
        delay(350)
        tested = rule to vm.testShowRule(rule, picked.toSet())
    }
    val report = tested?.second
    val current = tested?.first == rule
    val unknown = remember(rule) { ShowFolders.unknownTokens(template, ShowFolders.groupNames(pattern.text)) }
    val noFolder = template.isBlank()
    val canSave = current && report?.error == null && unknown.isEmpty() && !noFolder

    var asking by remember { mutableStateOf(false) }
    val close = { if (rule != start) asking = true else onClose() }
    BackHandler(onBack = close)
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("Discard changes?") },
        text = { Text("The rule stays as it was.") },
        confirmButton = { TextButton(onClick = { asking = false; onClose() }) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text("Keep editing") } },
    )

    val colors = groupColors()
    val builder = rememberBuilder(vm, start, picked)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) }, navigationIcon = { BackAction(close) },
                actions = { TextButton(enabled = canSave, onClick = { onSave(rule) }) { Text(saveLabel) } },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).imePadding()) {
            item(key = "fields") {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val error = report?.error?.takeIf { current }
                    OutlinedTextField(
                        value = pattern, onValueChange = { pattern = it },
                        label = { Text("Pattern (regular expression)") },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        visualTransformation = colors.pattern,
                        // Suggestions and capitals would change what is typed.
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
                        supportingText = {
                            Text(
                                when {
                                    !current -> "Checking…"
                                    error != null -> error
                                    else -> "Matches ${report!!.matching} of ${report.total} torrents" + if (report.wrong > 0) " · ${report.wrong} not as you marked" else ""
                                },
                            )
                        },
                        isError = error != null && pattern.text.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val ignores = pattern.text.startsWith(IGNORE_CASE)
                    FilterChip(selected = ignores, onClick = {
                        val text = if (ignores) pattern.text.removePrefix(IGNORE_CASE) else IGNORE_CASE + pattern.text
                        pattern = TextFieldValue(text, TextRange(text.length))
                    }, label = { Text("Ignore case") })
                    OutlinedTextField(
                        value = template, onValueChange = { template = it }, singleLine = true,
                        label = { Text("Show folder name") },
                        supportingText = {
                            Text(
                                when {
                                    unknown.isNotEmpty() -> "No group named ${unknown.joinToString { "{$it}" }} in the pattern"
                                    noFolder -> "Enter the folder's name, or tap {title}"
                                    else -> "Shows › " + (report?.rows?.firstOrNull { it.matches }?.folder?.substringBefore('/')?.takeIf { current } ?: template)
                                },
                            )
                        },
                        isError = unknown.isNotEmpty() || noFolder,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        (ShowFolders.groupNames(pattern.text) + ShowFolders.STANDARD).distinct().forEach { g ->
                            AssistChip(onClick = { template = (template.trimEnd() + " {$g}").trim() }, label = { Text("{$g}") })
                        }
                    }
                }
            }
            item(key = "tabs") {
                PrimaryTabRow(selectedTabIndex = tab) {
                    listOf("Test", "Build", "Explain", "Reference").forEachIndexed { i, label ->
                        Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label, maxLines = 1, softWrap = false) })
                    }
                }
            }
            when (tab) {
                0 -> {
                    val shown = report?.takeIf { it.error == null }
                    if (shown == null) item(key = "none") { Note(if (report == null || !current) "Checking…" else "The names show here once the pattern can be used.") }
                    else {
                        item(key = "h1") { Header(if (shown.rows.isEmpty()) "Nothing in the library matches" else "Tap a name to mark it \"must match\" or \"must not\"") }
                        items(shown.rows, key = { "r:${it.torrentId}:${it.name}" }) { r -> NameRow(r, colors) { examples = RuleTest.mark(examples, r.name, r.matches) } }
                        if (shown.close.isNotEmpty()) {
                            item(key = "h2") { Header("Close, but no match") }
                            items(shown.close, key = { "c:${it.torrentId}:${it.name}" }) { r -> NameRow(r, colors) { examples = RuleTest.mark(examples, r.name, false) } }
                        }
                    }
                }
                1 -> item(key = "build") {
                    BuildTab(builder, vm, colors, edited = pattern.text.isNotBlank() && pattern.text != builder.last, onBuilt = { b ->
                        pattern = TextFieldValue(b.pattern, TextRange(b.pattern.length)); template = b.template
                    })
                }
                2 -> {
                    val read = PatternExplain.explain(pattern.text)
                    if (read.parts.isEmpty()) item(key = "none") { Note("Each part of the pattern is explained here.") }
                    items(read.parts) { p -> Meaning(p.text, p.meaning, (p.depth * 12).dp) }
                    read.nested?.let { n -> item(key = "nested") { Note("${n.text} repeats a repeat: that can be slow on long names.") } }
                }
                else -> {
                    item(key = "h") { Header("Tap to put it in the pattern, at the cursor or around the selection") }
                    items(PatternReference.entries, key = { it.name }) { r ->
                        Meaning(r.before + (if (r.after.isEmpty()) "" else "…" + r.after), "${r.label}. ${r.meaning}.", onClick = { pattern = wrap(pattern, r.before, r.after) })
                    }
                }
            }
        }
    }
}

private const val IGNORE_CASE = "(?i)"

/** [before] and [after] put around the selection, or at the cursor; the cursor goes where typing continues. */
internal fun wrap(v: TextFieldValue, before: String, after: String): TextFieldValue {
    val a = v.selection.min.coerceIn(0, v.text.length)
    val b = v.selection.max.coerceIn(a, v.text.length)
    val inside = v.text.substring(a, b)
    // Only a piece that wraps keeps the selection; the others replace nothing and go after it.
    val text = v.text.substring(0, a) + (if (after.isEmpty()) inside + before else before + inside + after) + v.text.substring(b)
    val at = a + inside.length + before.length + if (after.isNotEmpty() && inside.isNotEmpty()) after.length else 0
    return TextFieldValue(text, TextRange(at))
}

@Composable
internal fun Header(text: String) =
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp))

@Composable
internal fun Note(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))

/** A piece of a pattern beside what it means. */
@Composable
private fun Meaning(text: String, meaning: String, indent: androidx.compose.ui.unit.Dp = 0.dp, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), modifier = Modifier.width(136.dp).padding(start = indent.coerceAtMost(48.dp)))
        Text(meaning, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
    HorizontalDivider()
}

/** A name with the groups marked, where it goes, and what the user marked it. */
@Composable
private fun NameRow(r: RuleTest.Row, colors: GroupColors, onMark: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Mark", onClick = onMark).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(colors.mark(r.name, r.spans), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
            Text(
                (if (r.picked) "picked · " else "") + (r.folder?.let { "→ Shows › " + it.replace("/", " › ") } ?: "no match") +
                    (if (r.torrentId == null) " · not in the library now" else "") +
                    (r.earlier?.let { " · the rule \"${it.template}\" above takes it first" } ?: "") + if (r.wrong) " · not what you marked" else "",
                style = MaterialTheme.typography.labelMedium,
                color = if (r.wrong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            when (r.want) { true -> "must match"; false -> "must not"; null -> "mark" },
            style = MaterialTheme.typography.labelMedium,
            color = if (r.wrong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        )
    }
    HorizontalDivider()
}
