package app.softfog.tbdm.ui.names

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.softfog.tbdm.R

/** The sort menu's Names rows (D-133): Clean or Raw, the current one checked. */
@Composable
fun NamesMenuRows(clean: Boolean, onPick: (Boolean) -> Unit) {
    Text(
        "Names", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
    )
    listOf(true to "Clean", false to "Raw").forEach { (value, label) ->
        DropdownMenuItem(
            text = { Text(label) },
            trailingIcon = { if (clean == value) Icon(painterResource(R.drawable.ic_check), contentDescription = "Current") },
            onClick = { onPick(value) },
        )
    }
}

/** Settings → Name display's summary line. */
fun nameDisplaySummary(clean: Boolean, t: NameTemplates): String =
    (if (clean) "Clean" else "Raw (Clean from the Library's sort menu)") + " · torrents ${t.torrent.ifBlank { "(raw)" }} · files ${t.file.ifBlank { "(torrent's)" }}"

/** Release names the preview starts from when the library has none of its own. */
private val SAMPLE_TORRENTS = listOf(
    "Severance.S02.1080p.ATVP.WEB-DL.DDP5.1.HEVC-FLUX",
    "Dune.Part.Two.2024.2160p.UHD.BluRay.REMUX.HDR10.TrueHD.7.1.Atmos-FGT",
)
private val SAMPLE_FILES = listOf(
    "Severance.S02.1080p.ATVP.WEB-DL.DDP5.1.HEVC-FLUX" to "Severance.S02E01.Hello.Ms.Cobel.1080p.ATVP.WEB-DL.DDP5.1.HEVC-FLUX.mkv",
    "Severance.S02.1080p.ATVP.WEB-DL.DDP5.1.HEVC-FLUX" to "Severance.S02E01.Hello.Ms.Cobel.English.srt",
)

/**
 * Settings → Name display (D-133): a template builder. Two templates, torrents and files; tap a
 * variable chip to add it at the cursor (a chip already in the template takes it out). The preview
 * shows the library's own names: what the template leaves out appears as badges, never dropped.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NameDisplayDialog(current: NameTemplates, libraryNames: List<String>, onSave: (NameTemplates) -> Unit, onDismiss: () -> Unit) {
    var which by remember { mutableIntStateOf(0) }
    var torrent by remember { mutableStateOf(TextFieldValue(current.torrent, TextRange(current.torrent.length))) }
    var file by remember { mutableStateOf(TextFieldValue(current.file, TextRange(current.file.length))) }
    val field = if (which == 0) torrent else file
    fun set(v: TextFieldValue) { if (which == 0) torrent = v else file = v }
    val templates = NameTemplates(torrent.text, file.text)
    val samples = remember(libraryNames) { libraryNames.filter { ReleaseName.parse(it) != null }.take(3).ifEmpty { SAMPLE_TORRENTS } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Name display") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf("Torrents", "Files").forEachIndexed { i, label ->
                        SegmentedButton(selected = which == i, onClick = { which = i }, shape = SegmentedButtonDefaults.itemShape(i, 2)) { Text(label) }
                    }
                }
                OutlinedTextField(
                    value = field, onValueChange = ::set, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (which == 0) "Torrent template" else "File template") },
                    supportingText = { Text(if (which == 0) "Empty shows the raw name" else "Empty uses the torrent template") },
                )
                val used = NameDisplay.varsIn(field.text)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NameVar.entries.forEach { v ->
                        FilterChip(
                            selected = v in used,
                            onClick = { set(if (v in used) remove(field, v.chip) else insert(field, v.chip)) },
                            label = { Text(v.chip) },
                        )
                    }
                    listOf("·", "( )", "-").forEach { sep ->
                        SuggestionChip(onClick = { set(insert(field, sep)) }, label = { Text(sep) })
                    }
                }
                HorizontalDivider()
                Text("Preview", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                if (which == 0) samples.forEach { raw -> PreviewLine(raw, NameDisplay.show(raw, templates, isFile = false)) }
                else SAMPLE_FILES.forEach { (parent, raw) -> PreviewLine(raw, NameDisplay.show(raw, templates, isFile = true, parent = ReleaseName.parse(parent))) }
                Text(
                    "Facts the template leaves out show in the line under the name. Raw names are in the sort menu and the details sheet.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(templates); onDismiss() }) { Text("Save") } },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    torrent = TextFieldValue(NameTemplates.DEFAULT_TORRENT, TextRange(NameTemplates.DEFAULT_TORRENT.length))
                    file = TextFieldValue(NameTemplates.DEFAULT_FILE, TextRange(NameTemplates.DEFAULT_FILE.length))
                }) { Text("Defaults") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Composable
private fun PreviewLine(raw: String, shown: ShownName) {
    Column(Modifier.padding(vertical = 2.dp)) {
        Text(shown.name, style = MaterialTheme.typography.bodyMedium)
        if (shown.badges.isNotEmpty()) Text(shown.badges.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (shown.cleaned) Text(raw, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, maxLines = 1)
    }
}

/** [text] at the cursor, spaced from its neighbours. */
internal fun insert(v: TextFieldValue, text: String): TextFieldValue {
    val at = v.selection.end.coerceIn(0, v.text.length)
    val before = v.text.substring(0, at)
    val after = v.text.substring(at)
    val piece = (if (before.isNotEmpty() && !before.endsWith(" ")) " " else "") + text + (if (after.isNotEmpty() && !after.startsWith(" ")) " " else "")
    val out = before + piece + after
    return TextFieldValue(out, TextRange(before.length + piece.length))
}

/** [token] taken out of the template, with the space after it. */
internal fun remove(v: TextFieldValue, token: String): TextFieldValue {
    val out = v.text.replace(token, "").replace(Regex("""\s+"""), " ").trim()
    return TextFieldValue(out, TextRange(out.length))
}
