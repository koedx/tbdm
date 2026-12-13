package app.softfog.tbdm.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.softfog.tbdm.AppGraph
import app.softfog.tbdm.TbdmApp
import app.softfog.tbdm.api.TorBoxException
import app.softfog.tbdm.api.UserMe
import app.softfog.tbdm.data.Profile
import app.softfog.tbdm.log.AppLog
import app.softfog.tbdm.ui.LocalTime
import app.softfog.tbdm.ui.common.BackAction
import kotlinx.coroutines.launch

/**
 * Settings → TorBox accounts (spec 03-accounts-onboarding.md, D-108, D-118): each saved account
 * with its marker, key's last 4 characters, plan and last successful check; **Test key**,
 * **Replace key** and **Remove**; then **Add account**. The key is never shown or logged.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsScreen(onBack: () -> Unit, onKeyFixed: () -> Unit) {
    BackHandler(onBack = onBack)
    val graph = (LocalContext.current.applicationContext as TbdmApp).graph
    val profiles by graph.profiles.profiles.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    // One line of result per account: "Testing…", "Key works", or why not.
    val results = remember { mutableStateMapOf<String, String>() }
    var replacing by remember { mutableStateOf<Profile?>(null) }
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Profile?>(null) }
    var marking by remember { mutableStateOf<Profile?>(null) }
    var note by remember { mutableStateOf<String?>(null) }

    replacing?.let { p -> ReplaceKeyDialog(graph, p, onDismiss = { replacing = null }, onSaved = { email ->
        replacing = null
        results[p.id] = "Key replaced · $email"
        onKeyFixed()
    }) }
    if (adding) ReplaceKeyDialog(graph, null, onDismiss = { adding = false }, onSaved = { label ->
        adding = false
        note = "Added $label. The Library now shows it; switch accounts from the account name at the top of Library."
    })
    removing?.let { p -> RemoveAccountDialog(graph, p, onDismiss = { removing = null }, onDone = { removing = null; note = it }) }
    marking?.let { p -> MarkerDialog(p, onDismiss = { marking = null }, onSave = { letter, color ->
        marking = null
        scope.launch { graph.profiles.setMarker(p.id, letter, color) }
    }) }

    Scaffold(topBar = { TopAppBar(title = { Text("TorBox accounts") }, navigationIcon = { BackAction(onBack) }) }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(profiles, key = { it.id }) { p ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            // The marker (D-080): tap to change its letter or colour.
                            androidx.compose.material3.IconButton(onClick = { marking = p }) {
                                app.softfog.tbdm.ui.common.AccountMarker(p.letter, p.color, "Marker for ${p.label}: tap to change", size = 32.dp)
                            }
                            Text(p.label, style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            listOfNotNull(
                                "key …${p.last4}",
                                p.plan?.let { planName(it) },
                                p.checkedAt?.let { "checked ${LocalTime.dateTimeIso(it)}" } ?: "not checked yet",
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        results[p.id]?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                results[p.id] = "Testing with TorBox…"
                                scope.launch {
                                    results[p.id] = testKey(graph, p).also { if (it.startsWith("Key works")) onKeyFixed() }
                                }
                            }) { Text("Test key") }
                            OutlinedButton(onClick = { replacing = p }) { Text("Replace key") }
                            TextButton(onClick = { removing = p }) { Text("Remove") }
                        }
                    }
                }
            }
            item {
                Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                    OutlinedButton(onClick = { adding = true }) { Text("Add account") }
                    Text(
                        "All accounts share one download queue, one file at a time; Transfers and History mark each job with its account " +
                            "when more than one is queued. Keys are encrypted with a key held by Android Keystore and never leave this device.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

/** TorBox's plan numbers (UNVERIFIED, spec status.md). */
fun planName(plan: Int): String = when (plan) {
    0 -> "Free"
    1 -> "Essential"
    2 -> "Pro"
    3 -> "Standard"
    else -> "plan $plan"
}

private suspend fun testKey(graph: AppGraph, p: Profile): String = try {
    val me = graph.api(graph.profiles.apiKey(p)).me()
    if (p.accountId != null && me.id != p.accountId) {
        "This key now belongs to ${me.email}, not this account"
    } else {
        graph.profiles.markChecked(p.id, me.id, me.email, me.plan)
        AppLog.i("Settings") { "Key test passed for ${me.email}" }
        "Key works · ${me.email}"
    }
} catch (e: TorBoxException.Unauthorized) {
    AppLog.i("Settings") { "Key test: TorBox rejected the key" }
    "TorBox rejected this key: replace it"
} catch (e: TorBoxException) {
    "Couldn't check: ${e.message}"
}

/**
 * Replace key, or Add account when [profile] is null (D-118): the onboarding key step in a dialog
 * (masked field, Paste, Show, Check & save). Offline, a new account can be saved unchecked.
 */
@Composable
private fun ReplaceKeyDialog(graph: AppGraph, profile: Profile?, onDismiss: () -> Unit, onSaved: (String) -> Unit) {
    // Kept only in memory for this dialog; never saved in instance state.
    var key by remember { mutableStateOf("") }
    var visible by rememberSaveable { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // Add account, offline: the key can be saved and checked on its first refresh (onboarding's rule).
    var offline by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!checking) onDismiss() },
        title = { Text(if (profile == null) "Add account" else "Replace key") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (profile == null) "Paste the API key of another TorBox account (TorBox → Settings → API key). It is checked with TorBox, then the Library shows it."
                    else "For ${profile.label}. The new key is checked with TorBox before it's saved; the cache and queue stay.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it; error = null },
                    label = { Text(if (profile == null) "API key" else "New API key") },
                    singleLine = true,
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    isError = error != null,
                    supportingText = { error?.let { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { clipboard.getText()?.text?.let { key = it.trim() } }) { Text("Paste") }
                    TextButton(onClick = { visible = !visible }) { Text(if (visible) "Hide" else "Show") }
                }
                if (profile == null && offline) TextButton(enabled = !checking, onClick = {
                    val trimmed = key.trim()
                    scope.launch {
                        val sorting = currentAutoSort(graph)
                        val p = graph.profiles.saveKey(trimmed, accountId = null, email = null, plan = null, checked = false)
                        graph.library(p).setAutoSort(sorting)
                        AppLog.i("Accounts") { "Account added without checking (offline)" }
                        onSaved(p.label)
                    }
                }) { Text("Save without checking") }
            }
        },
        confirmButton = {
            TextButton(enabled = !checking, onClick = {
                val trimmed = key.trim()
                if (trimmed.isEmpty()) { error = "Paste the new key first"; return@TextButton }
                checking = true
                scope.launch {
                    val me: UserMe? = try {
                        graph.api(trimmed).me()
                    } catch (e: TorBoxException.Unauthorized) {
                        error = "TorBox rejected this key. Check it and try again."; null
                    } catch (e: TorBoxException.Network) {
                        if (profile == null) { offline = true; error = "${e.message}. Save it unchecked, or try again when online." }
                        else error = "${e.message}. Replacing a key needs a connection to check it."
                        null
                    } catch (e: TorBoxException) {
                        error = e.message; null
                    }
                    when {
                        me == null -> Unit
                        // A new account (D-118); a key of an account already saved replaces that account's key.
                        profile == null -> {
                            val known = graph.profiles.profiles.first().firstOrNull { it.accountId == me.id }
                            val sorting = currentAutoSort(graph)
                            val p = graph.profiles.saveKey(trimmed, me.id, me.email, me.plan, checked = true)
                            graph.library(p).setAutoSort(sorting)
                            AppLog.i("Accounts") { if (known != null) "Key replaced for ${me.email} (added again)" else "Account added: ${me.email}" }
                            onSaved(if (known != null) "${me.email} (already saved: its key was replaced)" else me.email)
                        }
                        // A key for another account would mix two libraries in one cache (D-108).
                        profile.accountId != null && me.id != profile.accountId ->
                            error = "This key belongs to ${me.email}, not ${profile.label}. To use both, Add account."
                        else -> {
                            graph.profiles.replaceKey(profile.id, trimmed, me)
                            AppLog.i("Settings") { "API key replaced for ${me.email}" }
                            onSaved(me.email)
                        }
                    }
                    checking = false
                }
            }) {
                if (checking) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text("Check & save")
                }
            }
        },
        dismissButton = { TextButton(enabled = !checking, onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Add account from the Library's account switcher (D-119): the same dialog, without leaving the view. */
@Composable
fun AddAccountDialog(onDismiss: () -> Unit, onAdded: (String) -> Unit) {
    val graph = (LocalContext.current.applicationContext as TbdmApp).graph
    ReplaceKeyDialog(graph, null, onDismiss = onDismiss, onSaved = onAdded)
}

/** Auto-sorting is one setting for every account: a new account starts with the current value. */
private suspend fun currentAutoSort(graph: AppGraph): Boolean =
    graph.profiles.current()?.let { graph.library(it).autoSortNow() } ?: true

/**
 * Remove (D-118): asks first, then forgets the key; the account's cache, jobs and History go when
 * TBxDM next starts. Files already downloaded stay where they are. Refused while downloads run,
 * since the run reads every account's jobs.
 */
@Composable
private fun RemoveAccountDialog(graph: AppGraph, profile: Profile, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val jobs by androidx.compose.runtime.produceState<Int?>(null, profile.id) {
        value = runCatching { app.softfog.tbdm.data.LibraryDb.open(context, profile.id).dao().queueNow().count { it.job.pending } }.getOrNull()
    }
    val running = graph.downloads.state.collectAsState().value.running
    val others = graph.profiles.profiles.collectAsState(initial = emptyList()).value.size - 1
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Remove ${profile.label}?") },
        text = {
            Text(
                when {
                    running -> "Pause downloads first: the run reads every account's jobs."
                    else -> listOfNotNull(
                        "Its key goes from this device, with its cached library" +
                            (jobs?.takeIf { it > 0 }?.let { ", $it job(s) still to download" } ?: "") + " and its History.",
                        "Files already downloaded stay where they are.",
                        if (others <= 0) "It is the only account: TBxDM asks for a key again." else null,
                    ).joinToString(" ")
                },
            )
        },
        confirmButton = {
            TextButton(enabled = !running, onClick = {
                scope.launch {
                    graph.profiles.remove(profile.id)
                    AppLog.i("Accounts") { "Account removed" }
                    onDone("Removed ${profile.label}. Its cache is deleted the next time TBxDM starts.")
                }
            }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The account marker (D-080): its letter (blank for the email's first letter) and one of the fixed colours. */
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun MarkerDialog(profile: Profile, onDismiss: () -> Unit, onSave: (String?, Int) -> Unit) {
    var letter by remember { mutableStateOf(profile.markerLetter.orEmpty()) }
    var color by remember { mutableStateOf(profile.color) }
    val shown = letter.trim().take(1).uppercase().ifEmpty { profile.copy(markerLetter = null).letter }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Marker for ${profile.label}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Shown on Transfers and History rows when the queue holds more than one account's jobs.", style = MaterialTheme.typography.bodyMedium)
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    app.softfog.tbdm.ui.common.AccountMarker(shown, color, null, size = 40.dp)
                    OutlinedTextField(
                        value = letter,
                        onValueChange = { letter = it.trim().take(1) },
                        label = { Text("Letter") },
                        placeholder = { Text(profile.copy(markerLetter = null).letter) },
                        singleLine = true,
                        modifier = Modifier.width(120.dp),
                    )
                }
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (0 until app.softfog.tbdm.data.AccountMarkers.PALETTE_SIZE).forEach { i ->
                        androidx.compose.foundation.layout.Box(
                            Modifier.size(40.dp)
                                .then(if (i == color) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, androidx.compose.foundation.shape.CircleShape) else Modifier)
                                .padding(4.dp)
                                .clickable(onClickLabel = "Colour ${i + 1}") { color = i },
                        ) { app.softfog.tbdm.ui.common.AccountMarker(shown, i, "Colour ${i + 1}" + if (i == color) ", chosen" else "", size = 32.dp) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(letter.ifBlank { null }, color) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
