package app.softfog.tbdm.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
 * Settings → TorBox accounts (spec 03-accounts-onboarding.md, D-108): each saved account with its
 * key's last 4 characters, plan and last successful check, and **Test key** and **Replace key**.
 * Add account and Remove come with multi-account support (D-080). The key is never shown or logged.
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

    replacing?.let { p -> ReplaceKeyDialog(graph, p, onDismiss = { replacing = null }, onSaved = { email ->
        replacing = null
        results[p.id] = "Key replaced · $email"
        onKeyFixed()
    }) }

    Scaffold(topBar = { TopAppBar(title = { Text("TorBox accounts") }, navigationIcon = { BackAction(onBack) }) }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(profiles, key = { it.id }) { p ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(p.label, style = MaterialTheme.typography.titleMedium)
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
                        }
                    }
                }
            }
            item {
                Text(
                    "Keys are encrypted with a key held by Android Keystore and never leave this device. " +
                        "Adding a second account comes with multi-account support.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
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

/** Replace key: the onboarding key step in a dialog (masked field, Paste, Show, Check & save). */
@Composable
private fun ReplaceKeyDialog(graph: AppGraph, profile: Profile, onDismiss: () -> Unit, onSaved: (String) -> Unit) {
    // Kept only in memory for this dialog; never saved in instance state.
    var key by remember { mutableStateOf("") }
    var visible by rememberSaveable { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!checking) onDismiss() },
        title = { Text("Replace key") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "For ${profile.label}. The new key is checked with TorBox before it's saved; the cache and queue stay.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it; error = null },
                    label = { Text("New API key") },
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
                        error = "${e.message}. Replacing a key needs a connection to check it."; null
                    } catch (e: TorBoxException) {
                        error = e.message; null
                    }
                    when {
                        me == null -> Unit
                        // A key for another account would mix two libraries in one cache (D-108).
                        profile.accountId != null && me.id != profile.accountId ->
                            error = "This key belongs to ${me.email}, not ${profile.label}. Adding a second account comes with multi-account support."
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
