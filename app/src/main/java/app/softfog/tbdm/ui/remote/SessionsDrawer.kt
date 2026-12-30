@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.softfog.tbdm.ui.remote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.AppGraph
import app.softfog.tbdm.R
import app.softfog.tbdm.remote.Peer
import app.softfog.tbdm.ui.LocalTime
import app.softfog.tbdm.ui.common.IconAction

/** Opens the Sessions drawer (spec 18-sessions.md); null where there is no drawer. */
val LocalOpenDrawer = staticCompositionLocalOf<(() -> Unit)?> { null }

/** How many devices are attached to this device's session, for the badge on ☰. */
val LocalAttachedCount = staticCompositionLocalOf { 0 }

/**
 * ☰ at the top left of the main views (D-077), badged with the number of devices attached here.
 * In the pill bar style it stands beside the pill instead ([inBar]), and not at the top.
 */
@Composable
fun DrawerButton(inBar: Boolean = false) {
    if (app.softfog.tbdm.ui.common.LocalBars.current.pill != inBar) return
    val open = LocalOpenDrawer.current ?: return
    val n = LocalAttachedCount.current
    if (n == 0) IconAction(R.drawable.ic_menu, "Menu", onClick = open)
    else BadgedBox(badge = { Badge { Text("$n") } }) { IconAction(R.drawable.ic_menu, "Menu ($n attached here)", onClick = open) }
}

@Composable
fun ProvideDrawer(open: () -> Unit, attached: Int, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalOpenDrawer provides open, LocalAttachedCount provides attached, content = content)

/**
 * The drawer's content (D-077, D-115): Sessions (This device, remembered hosts, Add session), then
 * the places used now and then (Storage, TorBox account, Remote access, Diagnostics, Updates),
 * and Settings last. [currentId] is the open remote session's peer id, null for this device.
 */
@Composable
fun SessionsDrawerSheet(
    graph: AppGraph,
    currentId: String?,
    onLocal: () -> Unit,
    onOpen: (Peer) -> Unit,
    onAdd: () -> Unit,
    onRemoteAccess: () -> Unit,
    onStorage: () -> Unit,
    onAccount: () -> Unit,
    onDiagnostics: () -> Unit,
    onUpdates: () -> Unit,
    onSettings: () -> Unit,
    onAddTorrent: () -> Unit = {},
    stats: DrawerStats? = null,
    onRefreshStats: () -> Unit = {},
) {
    val peers by graph.peers.peers.collectAsStateWithLifecycle()
    val hosting by graph.peers.hosting.collectAsStateWithLifecycle()
    val attached by graph.host.attached.collectAsStateWithLifecycle()
    val name by graph.peers.deviceName.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Peer?>(null) }
    val account by graph.profiles.activeProfile.collectAsStateWithLifecycle(initialValue = null)
    val offer by app.softfog.core.SoftFog.updater.offer.collectAsStateWithLifecycle()
    ModalDrawerSheet {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
            Text("Sessions", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp))
            // Queue, battery and free space, read when the drawer opens (D-140).
            DrawerStatsLine(stats, onRefreshStats)
            NavigationDrawerItem(
                label = { Column { Text("This device"); Text(name, style = MaterialTheme.typography.labelSmall) } },
                selected = currentId == null,
                onClick = onLocal,
                icon = { Icon(painterResource(R.drawable.ic_library), null) },
            )
            peers.filter { it.kind == Peer.Kind.Host }.forEach { p ->
                NavigationDrawerItem(
                    label = {
                        Column {
                            Text(p.display)
                            Text(
                                listOfNotNull(p.secondary, "${p.address}:${p.port}", p.lastSeen?.let { "seen " + LocalTime.shortDateTimeIso(it) }).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    },
                    selected = currentId == p.id,
                    onClick = { onOpen(p) },
                    icon = { Icon(painterResource(R.drawable.ic_devices), null) },
                    badge = { IconAction(R.drawable.ic_more_vert, "Edit ${p.display}", onClick = { editing = p }) },
                )
            }
            NavigationDrawerItem(label = { Text("Add session…") }, selected = false, onClick = onAdd, icon = { Icon(painterResource(R.drawable.ic_add_circle), null) })
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            // Add torrent (D-126): also in the Library's top bar; no floating button over the list.
            NavigationDrawerItem(
                label = { Column { Text("Add torrent…"); Text("Magnet link, hash or .torrent file", style = MaterialTheme.typography.labelSmall) } },
                selected = false,
                onClick = onAddTorrent,
                icon = { Icon(painterResource(R.drawable.ic_add), null) },
            )
            NavigationDrawerItem(
                label = { Column { Text("Remote access"); Text(if (hosting) "Hosting · ${attached.size} attached" else "Not hosting", style = MaterialTheme.typography.labelSmall) } },
                selected = false,
                onClick = onRemoteAccess,
                icon = { Icon(painterResource(R.drawable.ic_visibility), null) },
            )
            NavigationDrawerItem(
                label = { Column { Text("Storage"); Text("Download location and storage volumes", style = MaterialTheme.typography.labelSmall) } },
                selected = false,
                onClick = onStorage,
                icon = { Icon(painterResource(R.drawable.ic_folder_open), null) },
            )
            NavigationDrawerItem(
                label = { Column { Text("TorBox account"); Text(account?.label ?: "No account", style = MaterialTheme.typography.labelSmall) } },
                selected = false,
                onClick = onAccount,
                icon = { Icon(painterResource(R.drawable.ic_account_circle), null) },
            )
            NavigationDrawerItem(
                label = { Column { Text("Diagnostics"); Text("Self-check, log and power records", style = MaterialTheme.typography.labelSmall) } },
                selected = false,
                onClick = onDiagnostics,
                icon = { Icon(painterResource(R.drawable.ic_check_circle), null) },
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            NavigationDrawerItem(label = { Text("Settings") }, selected = false, onClick = onSettings, icon = { Icon(painterResource(R.drawable.ic_settings), null) })
            Spacer(Modifier.height(8.dp))
            // The version footer (D-119): this build at a glance, a tap opens About with its update card.
            // It replaces D-115's Updates item, which said the same in a row of its own.
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClickLabel = "About and updates", onClick = onUpdates)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("TBxDM " + app.softfog.tbdm.AppInfo.HUD, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    offer.available?.let { Text("${it.label} available · tap to update", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
                }
                if (offer.available != null) Badge()
            }
            Spacer(Modifier.height(8.dp))
        }
    }
    editing?.let { p ->
        EditPeerDialog(p, isHost = true, onDismiss = { editing = null }, onSave = { graph.peers.upsert(it); editing = null }, onForget = { graph.sessions.forget(p); editing = null })
    }
}

/** Nickname, note and (for a host) address and port; Forget/Remove asks first (spec 18-sessions.md). */
@Composable
fun EditPeerDialog(p: Peer, isHost: Boolean, onDismiss: () -> Unit, onSave: (Peer) -> Unit, onForget: () -> Unit) {
    var nick by remember(p) { mutableStateOf(p.nickname.orEmpty()) }
    var note by remember(p) { mutableStateOf(p.note.orEmpty()) }
    var address by remember(p) { mutableStateOf(p.address) }
    var port by remember(p) { mutableStateOf(p.port.toString()) }
    var role by remember(p) { mutableStateOf(p.role) }
    var confirmForget by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(p.display) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    listOfNotNull(
                        p.advertised.takeIf { it.isNotBlank() }?.let { "Calls itself \"$it\"" },
                        p.fp.takeIf { it.isNotEmpty() }?.let { "Id " + app.softfog.tbdm.remote.Pairing.pretty(it) },
                        p.lastIp?.let { "Last IP $it" },
                    ).joinToString("\n"),
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(nick, { nick = it }, label = { Text("Nickname (here only)") }, singleLine = true)
                OutlinedTextField(note, { note = it }, label = { Text("Note") })
                if (isHost) {
                    OutlinedTextField(address, { address = it.trim() }, label = { Text("Address") }, singleLine = true)
                    OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, label = { Text("Port") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                } else {
                    // What it may do here (D-120); a change reconnects it under the new role.
                    Text("Role", style = MaterialTheme.typography.titleSmall)
                    RolePicker(role) { role = it }
                }
                TextButton(onClick = { confirmForget = true }) { Text(if (isHost) "Forget this session…" else "Remove this device…") }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(p.copy(nickname = nick.trim().ifBlank { null }, note = note.trim().ifBlank { null }, address = address.ifBlank { p.address }, port = port.toIntOrNull()?.takeIf { it in 1..65535 } ?: p.port, role = if (isHost) p.role else role))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
    if (confirmForget) AlertDialog(
        onDismissRequest = { confirmForget = false },
        title = { Text(if (isHost) "Forget ${p.display}?" else "Remove ${p.display}?") },
        text = { Text(if (isHost) "It disappears from the drawer. Attaching again pairs again, with a code." else "It is disconnected and must pair again, with a code, to attach.") },
        confirmButton = { TextButton(onClick = { confirmForget = false; onForget() }) { Text(if (isHost) "Forget" else "Remove") } },
        dismissButton = { TextButton(onClick = { confirmForget = false }) { Text("Cancel") } },
    )
}

/** A small ⋮ menu helper. */
@Composable
internal fun OverflowMenu(items: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconAction(R.drawable.ic_more_vert, "More", onClick = { open = true })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            items.forEach { (label, action) -> DropdownMenuItem(text = { Text(label) }, onClick = { open = false; action() }) }
        }
    }
}
