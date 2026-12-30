package app.softfog.tbdm.ui.rules

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.softfog.tbdm.data.PatternBuilder
import app.softfog.tbdm.data.PatternBuilder.How
import app.softfog.tbdm.data.PatternBuilder.Pick
import app.softfog.tbdm.data.PatternBuilder.Role
import app.softfog.tbdm.data.ShowRule
import app.softfog.tbdm.ui.tree.LibraryViewModel

/** The builder's name, what each of its pieces is, and the pattern it last wrote; kept while other tabs show. */
class BuilderState(name: String = "", picks: List<Pick> = emptyList(), last: String = "") {
    var name by mutableStateOf(name)
        private set
    var picks by mutableStateOf(picks)
        private set
    var last by mutableStateOf(last)
    var selected by mutableIntStateOf(-1)
    val pieces get() = PatternBuilder.pieces(name)

    fun use(newName: String) {
        name = newName
        picks = PatternBuilder.guess(newName)
        selected = -1
    }

    fun set(pick: Pick) { picks = PatternBuilder.set(picks, selected, pick) }

    fun build(): PatternBuilder.Built? = PatternBuilder.build(pieces, picks)?.also { last = it.pattern }

    companion object {
        val Saver = listSaver<BuilderState, String>(
            save = { s -> listOf(s.name, s.last) + s.picks.map { "${it.role}|${it.how}|${it.group.orEmpty()}" } },
            restore = { l ->
                BuilderState(l[0], l.drop(2).map { p -> p.split('|').let { (r, h, g) -> Pick(Role.valueOf(r), How.valueOf(h), g.ifEmpty { null }) } }, l[1])
            },
        )
    }
}

/** Starts from the first picked torrent's name, else a name the rule must match; else the user picks one. */
@Composable
fun rememberBuilder(vm: LibraryViewModel, start: ShowRule, picked: List<Long>): BuilderState {
    val state = rememberSaveable(saver = BuilderState.Saver) { BuilderState() }
    LaunchedEffect(Unit) {
        if (state.name.isEmpty()) (picked.firstOrNull()?.let { vm.torrentNameOf(it) } ?: start.examples.firstOrNull { it.matches }?.name)?.takeIf { it.isNotBlank() }?.let(state::use)
    }
    return state
}

private val GROUP_NAME = Regex("""[A-Za-z][A-Za-z0-9]*""")

/**
 * Build: a real name cut into pieces; tap one and say what it is, and the pattern above is written
 * from all of them. [edited]: the pattern above isn't the one Build wrote, and a change here replaces it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BuildTab(state: BuilderState, vm: LibraryViewModel, colors: GroupColors, edited: Boolean, onBuilt: (PatternBuilder.Built) -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    fun change(pick: Pick) { state.set(pick); state.build()?.let(onBuilt) }
    if (choosing) NamePickDialog(vm, state.name, onPick = { choosing = false; state.use(it); state.build()?.let(onBuilt) }, onDismiss = { choosing = false })
    if (naming) GroupNameDialog(onPick = { naming = false; change(Pick(Role.Custom, How.Exact, it)) }, onDismiss = { naming = false })

    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.name.isEmpty()) {
            Text("Start from a real name: tap its pieces and say what each one is. TBxDM writes the pattern.", style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { choosing = true }) { Text("Choose a name…") }
            return@Column
        }
        Text(state.name, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { choosing = true }) { Text("Another name…") }
            if (edited) TextButton(onClick = { state.build()?.let(onBuilt) }) { Text("Build from this name") }
        }
        if (edited) Text("The pattern above was written another way. A change here replaces it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            state.pieces.forEachIndexed { i, piece ->
                val pick = state.picks[i]
                val (back, front) = pieceColors(pick, colors)
                Surface(
                    onClick = { state.selected = if (state.selected == i) -1 else i },
                    shape = MaterialTheme.shapes.small, color = back, contentColor = front,
                    border = BorderStroke(if (state.selected == i) 2.dp else 1.dp, if (state.selected == i) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.semantics { contentDescription = "${piece.text}, ${label(pick.role, pick.group)}"; selected = state.selected == i },
                ) { Text(piece.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)) }
            }
        }
        val piece = state.pieces.getOrNull(state.selected)
        if (piece == null) {
            Text("Tap a piece. Outlined ones are ignored.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        val pick = state.picks[state.selected]
        Text("\"${piece.text}\" is", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val number = piece.text.toIntOrNull() != null
            Role.entries.filter { number || it !in NUMBERS }.forEach { r ->
                FilterChip(
                    selected = pick.role == r, label = { Text(label(r, pick.group.takeIf { pick.role == r })) },
                    onClick = { if (r == Role.Custom) naming = true else if (r != pick.role) change(Pick(r, if (r in NUMBERS) How.Any else How.Exact)) },
                )
            }
        }
        val hows = hows(pick, piece.text)
        if (hows.isNotEmpty()) {
            Text("It matches", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                hows.forEach { (how, text) -> FilterChip(selected = pick.how == how, onClick = { change(pick.copy(how = how)) }, label = { Text(text) }) }
            }
        }
    }
}

private val NUMBERS = setOf(Role.Year, Role.Season, Role.Episode)

private fun label(role: Role, group: String?): String = when (role) {
    Role.Title -> "Title"
    Role.Year -> "Year"
    Role.Season -> "Season"
    Role.Episode -> "Episode"
    Role.Custom -> group?.let { "{$it}" } ?: "Something else to keep…"
    Role.Fixed -> "Text that must be there"
    Role.Ignore -> "Ignored"
}

/** How a piece may match, in the words for its role. */
private fun hows(pick: Pick, text: String): List<Pair<How, String>> = when (pick.role) {
    Role.Ignore -> emptyList()
    Role.Year -> listOf(How.Any to "any year", How.Optional to "any year, or none", How.Exact to "only $text")
    Role.Season, Role.Episode -> listOf(How.Any to "any number", How.Exact to "only $text")
    Role.Title -> listOf(How.Exact to "this title", How.Any to "any title")
    Role.Custom -> listOf(How.Exact to "this text", How.Any to "any text", How.Optional to "this text, or nothing")
    Role.Fixed -> listOf(How.Exact to "\"$text\"", How.Any to "any word", How.Optional to "\"$text\", or nothing")
}

@Composable
private fun pieceColors(pick: Pick, colors: GroupColors): Pair<Color, Color> = when (pick.role) {
    Role.Ignore -> Color.Transparent to MaterialTheme.colorScheme.onSurfaceVariant
    Role.Fixed -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    Role.Custom -> colors.background("other") to colors.text("other")
    else -> pick.role.name.lowercase().let { colors.background(it) to colors.text(it) }
}

/** The library's names, narrowed by the words typed; what is typed can be used as it is. */
@Composable
private fun NamePickDialog(vm: LibraryViewModel, current: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var typed by rememberSaveable { mutableStateOf("") }
    val all by produceState<List<String>>(emptyList()) { value = vm.torrentNamesNow() }
    val words = typed.lowercase().split(' ', '.', '_').filter { it.isNotEmpty() }
    val shown = remember(all, typed) { all.filter { n -> n != current && n.lowercase().let { l -> words.all { it in l } } }.take(100) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Name to build from") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(typed, { typed = it }, label = { Text("Find, or paste a name") }, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(shown) { n -> Text(n, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth().clickable { onPick(n) }.padding(vertical = 10.dp)) }
                }
            }
        },
        confirmButton = { TextButton(enabled = PatternBuilder.pieces(typed).isNotEmpty(), onClick = { onPick(typed.trim()) }) { Text("Use what I typed") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun GroupNameDialog(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    val ok = GROUP_NAME.matches(name) && name !in setOf("title", "year", "season", "episode")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Keep it as") },
        text = {
            OutlinedTextField(
                name, { name = it.trim() }, singleLine = true, label = { Text("Name") }, isError = name.isNotEmpty() && !ok,
                supportingText = { Text(if (name.isEmpty() || ok) "Use it in the folder name as {${name.ifEmpty { "network" }}}" else "Letters and digits, starting with a letter, and not title, year, season or episode") },
            )
        },
        confirmButton = { TextButton(enabled = ok, onClick = { onPick(name) }) { Text("Keep") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
