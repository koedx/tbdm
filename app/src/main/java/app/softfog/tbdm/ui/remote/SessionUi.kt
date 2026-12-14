package app.softfog.tbdm.ui.remote

import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.lifecycle.viewmodel.initializer
import kotlinx.coroutines.flow.map
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.remote.ConnState
import app.softfog.tbdm.remote.HostUpdate
import kotlinx.coroutines.launch
import app.softfog.tbdm.remote.Pairing
import app.softfog.tbdm.remote.RemoteClient
import app.softfog.tbdm.remote.SYNC_PROTOCOL
import app.softfog.tbdm.ui.LocalTime

/**
 * The attached session the screens show, or null for this device (D-110). Screens that read
 * something outside the view model (speed limit, battery saver, Diagnostics, Power) ask the host
 * through it instead of this device.
 */
val LocalRemote = staticCompositionLocalOf<RemoteClient?> { null }

/**
 * Above the top bar of every screen of an attached session (spec 18-sessions.md): "On Phone ·
 * Connected · battery 84% · 1 attached", in the secondary container colour, so it is always clear
 * whose data is shown. Tap for Speed limit, the host's update (D-116), Reconnect and Disconnect.
 */
@Composable
fun SessionStrip(
    client: RemoteClient,
    onSpeed: () -> Unit,
    onDisconnect: () -> Unit,
    onSay: (String) -> Unit = {},
    onReview: () -> Unit = {},
    onSendAll: () -> Unit = {},
) {
    val peer by client.peer.collectAsStateWithLifecycle()
    val state by client.state.collectAsStateWithLifecycle()
    val info by client.info.collectAsStateWithLifecycle()
    val receivedAt by client.receivedAt.collectAsStateWithLifecycle()
    val proto by client.hostProto.collectAsStateWithLifecycle()
    val role by client.role.collectAsStateWithLifecycle()
    val staged by client.outbox.collectAsStateWithLifecycle()
    val name = peer.display
    // The host's battery (D-103), so a run that drains it too fast shows at a glance.
    val power = info?.battery?.let { " · battery $it%" + if (info?.charging == true) ", charging" else "" } ?: ""
    val asOf = receivedAt?.let { " (as of ${LocalTime.dateTime(it)})" } ?: ""
    val attached = info?.attached?.size ?: 0
    // The host's version (D-119): a mismatch is the first thing to rule out when something looks wrong.
    val hostVersion = info?.version
    val mismatch = hostVersion != null && hostVersion != app.softfog.tbdm.AppInfo.APP_VERSION
    val version = hostVersion?.let { " · v$it" } ?: ""
    val text = when (val s = state) {
        ConnState.Connecting -> "On $name · Connecting…$asOf"
        is ConnState.Pairing -> "Pairing: accept on $name if it shows ${Pairing.spaced(s.code)}"
        ConnState.Connected -> if ((proto ?: SYNC_PROTOCOL) < SYNC_PROTOCOL) "On $name · Update TBxDM on $name for this view"
            else "On $name${role.strip}$version · Connected$power · $attached attached"
        is ConnState.Reconnecting -> "On $name · Reconnecting in ${s.inSeconds} s$asOf · ${s.why}"
        is ConnState.Failed -> s.why
    }
    var menu by remember { mutableStateOf(false) }
    // The host's updater (D-116): what it offers and what it is doing, in a second line.
    val update = info?.update
    val connected = state == ConnState.Connected
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun send(text: String) = scope.launch { onSay(runCatching { client.update(text).message }.getOrElse { it.message } ?: "") }
    val updateLine = update?.status ?: update?.label?.let { "Update $it available on $name" }
    // The soft tone of SoftFog Core's dev-channel card (D-119), not a loud one: the strip is always there.
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Box(Modifier.statusBarsPadding()) {
            Column(Modifier.fillMaxWidth().clickable { menu = true }.padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text(text, style = if (state is ConnState.Pairing) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelMedium)
                if (connected && mismatch) androidx.compose.foundation.layout.Row(
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp),
                ) {
                    androidx.compose.material3.Icon(
                        androidx.compose.ui.res.painterResource(app.softfog.tbdm.R.drawable.ic_warning), contentDescription = null,
                        tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(14.dp),
                    )
                    Text(
                        "$name runs v$hostVersion, this device v${app.softfog.tbdm.AppInfo.APP_VERSION}: update both",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error,
                    )
                }
                // In battery saver a host with its screen off reports progress once a minute (D-096): say so, never look frozen.
                if (connected && info?.saver == true) Text("Battery saver on $name: progress updates less often", style = MaterialTheme.typography.labelSmall)
                if (state is ConnState.Pairing) Text("The code must match on both devices. Waiting up to 2 minutes.", style = MaterialTheme.typography.bodySmall)
                // What this device may do there (D-120), so a refused tap is no surprise.
                if (connected && role == app.softfog.tbdm.remote.Role.Guest) Text("Guest on $name: you see the queue's progress; others' file names are hidden", style = MaterialTheme.typography.labelSmall)
                if (connected && role == app.softfog.tbdm.remote.Role.Viewer) Text("View only: $name lets this device look, not change", style = MaterialTheme.typography.labelSmall)
                if (connected && updateLine != null) Text(updateLine, style = MaterialTheme.typography.labelMedium)
                // Staged changes (D-124): made while not connected; once it is, the user reviews them before they're sent.
                if (staged.isNotEmpty()) androidx.compose.foundation.layout.Row(
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp),
                ) {
                    androidx.compose.material3.Icon(
                        androidx.compose.ui.res.painterResource(app.softfog.tbdm.R.drawable.ic_cloud_upload), contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        "${staged.size} change${if (staged.size == 1) "" else "s"} waiting" + if (connected) "" else " · review when $name is back",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (connected) {
                        androidx.compose.material3.TextButton(onClick = onReview) { Text("Review") }
                        androidx.compose.material3.TextButton(onClick = onSendAll) { Text("Send all") }
                    }
                }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                val owner = role == app.softfog.tbdm.remote.Role.Owner
                if (owner) DropdownMenuItem(text = { Text("Speed limit on $name…") }, onClick = { menu = false; onSpeed() })
                if (connected && owner && update != null) {
                    val offered = update.offered
                    when {
                        update.busy || update.needsTap -> DropdownMenuItem(text = { Text("Cancel the update on $name") }, onClick = { menu = false; send(HostUpdate.CANCEL) })
                        offered != null -> DropdownMenuItem(text = { Text("Update $name to ${update.label ?: offered}") }, onClick = { menu = false; send(HostUpdate.INSTALL + offered) })
                        else -> DropdownMenuItem(text = { Text("Check $name for updates") }, onClick = { menu = false; send(HostUpdate.CHECK) })
                    }
                }
                if (staged.isNotEmpty()) DropdownMenuItem(text = { Text("Waiting changes (${staged.size})…") }, onClick = { menu = false; onReview() })
                DropdownMenuItem(text = { Text("Reconnect") }, onClick = { menu = false; client.reconnect() })
                DropdownMenuItem(text = { Text("Disconnect") }, onClick = { menu = false; onDisconnect() })
            }
        }
    }
}

/**
 * The reconnect review (D-124, spec 18-sessions.md, Offline): the staged changes, oldest first, each
 * with a tick and what changed on the host meanwhile ([Drift]). Stale ones start unticked. Send sends
 * the ticked ones in order; Drop unticked throws the rest away (Undo); Look first opens the host's
 * Library and keeps everything waiting. While not connected it only lists, and Drop still works.
 */
@Composable
internal fun StagedReview(
    client: RemoteClient,
    staged: List<app.softfog.tbdm.remote.Staged>,
    now: app.softfog.tbdm.remote.HostNow?,
    connected: Boolean,
    onLookFirst: () -> Unit,
    onUndoable: (String, () -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    val name = client.hostName()
    val notes = remember(staged, now) { staged.map { st -> now?.let { app.softfog.tbdm.remote.Drift.check(st.req, it, name) } } }
    // Unticked: the stale ones, and any the user unticks; kept by item so new arrivals start ticked.
    var unticked by remember(staged.isEmpty()) { mutableStateOf(staged.filterIndexed { i, _ -> notes[i]?.stale == true }.toSet()) }
    val ticked = staged.filter { it !in unticked }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (connected) "Send ${staged.size} change${if (staged.size == 1) "" else "s"} to $name?" else "Waiting for $name") },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                Text(
                    if (connected) "You made these while $name was away. It may have changed since then." else "Made while $name was away. When it's back, you review them here before they're sent.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (staged.isEmpty()) Text("Nothing is waiting.", modifier = Modifier.padding(top = 8.dp))
                staged.forEachIndexed { i, st ->
                    androidx.compose.foundation.layout.Row(
                        verticalAlignment = androidx.compose.ui.Alignment.Top,
                        modifier = Modifier.fillMaxWidth().clickable { unticked = if (st in unticked) unticked - st else unticked + st }.padding(top = 8.dp),
                    ) {
                        androidx.compose.material3.Checkbox(checked = st !in unticked, onCheckedChange = null, modifier = Modifier.padding(end = 8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(app.softfog.tbdm.remote.Staging.describe(st.req) + " · " + LocalTime.shortDateTimeIso(st.at), style = MaterialTheme.typography.bodyMedium)
                            notes[i]?.let { n ->
                                androidx.compose.foundation.layout.Row(
                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp),
                                ) {
                                    androidx.compose.material3.Icon(
                                        androidx.compose.ui.res.painterResource(app.softfog.tbdm.R.drawable.ic_warning), contentDescription = null,
                                        tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(14.dp),
                                    )
                                    Text(n.text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (connected) androidx.compose.material3.TextButton(enabled = ticked.isNotEmpty(), onClick = { client.sendStaged(ticked); onDismiss() }) {
                Text("Send ${ticked.size}")
            } else androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Close") }
        },
        dismissButton = {
            androidx.compose.foundation.layout.Row {
                val dropping = staged.filter { it in unticked }
                if (dropping.isNotEmpty()) androidx.compose.material3.TextButton(onClick = {
                    client.dropStaged(dropping)
                    onUndoable("Dropped ${dropping.size} waiting change${if (dropping.size == 1) "" else "s"}") { client.restoreStaged(dropping) }
                }) { Text("Drop unticked") }
                if (connected) androidx.compose.material3.TextButton(onClick = { onDismiss(); onLookFirst() }) { Text("Look first") }
            }
        },
    )
}

/** The stream groups each screen reads (D-111); core (queue, refresh time) always comes. */
fun groupsFor(dest: app.softfog.tbdm.ui.tree.Dest): Set<String> = when (dest) {
    app.softfog.tbdm.ui.tree.Dest.Library, app.softfog.tbdm.ui.tree.Dest.Transfers, app.softfog.tbdm.ui.tree.Dest.Saved ->
        setOf(app.softfog.tbdm.remote.Sync.Group.LIBRARY, app.softfog.tbdm.remote.Sync.Group.SAVED)
    app.softfog.tbdm.ui.tree.Dest.History -> setOf(app.softfog.tbdm.remote.Sync.Group.HISTORY)
}

/**
 * An attached session (D-110): the strip, then this device's own screens, given a view model
 * that reads the host's mirror and sends actions to the host.
 */
@Composable
fun AttachedSession(
    graph: app.softfog.tbdm.AppGraph,
    client: RemoteClient,
    dest: app.softfog.tbdm.ui.tree.Dest,
    onDisconnect: () -> Unit,
    onNavigate: (app.softfog.tbdm.ui.tree.Dest) -> Unit = {},
    screens: @Composable (app.softfog.tbdm.ui.tree.LibraryViewModel, app.softfog.tbdm.data.Profile) -> Unit,
) {
    val mirrorId by client.mirrorId.collectAsStateWithLifecycle()
    val info by client.info.collectAsStateWithLifecycle()
    val name = client.hostName()
    var speed by remember { mutableStateOf(false) }
    // The reconnect review (D-124): asked for from the strip; Send all opens it when something looks stale.
    var review by remember { mutableStateOf(false) }
    var sendAll by remember { mutableStateOf(false) }
    // The strip's own messages (the host's update replies) go to the screen's snackbar.
    val said = remember { kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 4) }
    androidx.compose.runtime.LaunchedEffect(client, dest) { client.want(groupsFor(dest)) }
    androidx.compose.runtime.CompositionLocalProvider(LocalRemote provides client) {
        Column(Modifier.fillMaxSize()) {
            SessionStrip(
                client, onSpeed = { speed = true }, onDisconnect = onDisconnect, onSay = { if (it.isNotBlank()) said.tryEmit(it) },
                onReview = { review = true }, onSendAll = { sendAll = true },
            )
            Box(Modifier.weight(1f).consumeWindowInsets(WindowInsets.statusBars)) {
                val id = mirrorId
                if (id == null) {
                    Text("Waiting for $name…", Modifier.padding(24.dp), style = MaterialTheme.typography.bodyLarge)
                } else {
                    val profile = app.softfog.tbdm.data.Profile(id, email = info?.account ?: name, last4 = "", keyIv = "", keyCiphertext = "")
                    // One view model per connection (D-119): after Disconnect and a new attach, a view model
                    // kept by the mirror's id alone still read the closed connection, so progress froze.
                    val vm: app.softfog.tbdm.ui.tree.LibraryViewModel = androidx.lifecycle.viewmodel.compose.viewModel(
                        key = id + "@" + System.identityHashCode(client),
                        factory = androidx.lifecycle.viewmodel.viewModelFactory {
                            initializer {
                                app.softfog.tbdm.ui.tree.LibraryViewModel(
                                    graph.mirrorLibrary(profile),
                                    graph.downloads,
                                    client.info.map { it?.destination ?: "" },
                                    graph.storage,
                                    remote = client,
                                )
                            }
                        },
                    )
                    // Another device's change on the host, as on the host itself (D-076).
                    androidx.compose.runtime.LaunchedEffect(client, vm) { client.notices.collect { vm.say(it) } }
                    androidx.compose.runtime.LaunchedEffect(vm) { said.collect { vm.say(it) } }
                    screens(vm, profile)
                    StagedChanges(client, vm, review, sendAll, onReview = { review = it }, onSendAllDone = { sendAll = false }, onNavigate = onNavigate)
                }
            }
        }
        if (speed) app.softfog.tbdm.ui.tree.SpeedLimitDialog(onDismiss = { speed = false })
    }
}

/**
 * Staged changes on reconnect (D-124): nothing is sent by itself. When the host is back with
 * changes waiting, a message says so; the strip's Review opens [StagedReview], and Send all sends
 * at once only when no change looks stale, else it opens the review.
 */
@Composable
private fun StagedChanges(
    client: RemoteClient,
    vm: app.softfog.tbdm.ui.tree.LibraryViewModel,
    review: Boolean,
    sendAll: Boolean,
    onReview: (Boolean) -> Unit,
    onSendAllDone: () -> Unit,
    onNavigate: (app.softfog.tbdm.ui.tree.Dest) -> Unit,
) {
    val staged by client.outbox.collectAsStateWithLifecycle()
    val state by client.state.collectAsStateWithLifecycle()
    val info by client.info.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    val watched by vm.saved.watchedKeys.collectAsStateWithLifecycle()
    val connected = state == ConnState.Connected
    val now = remember(queue, watched, info?.settings) {
        app.softfog.tbdm.remote.HostNow(
            queued = queue.associate { "f${it.torrentId}:${it.fileId}" to it.job },
            watched = watched,
            settings = info?.settings.orEmpty(),
        )
    }
    val name = client.hostName()
    androidx.compose.runtime.LaunchedEffect(connected) {
        if (connected && staged.isNotEmpty()) vm.say("$name is back. ${staged.size} change${if (staged.size == 1) " is" else "s are"} waiting: review them in the strip before they're sent.")
    }
    androidx.compose.runtime.LaunchedEffect(sendAll) {
        if (!sendAll) return@LaunchedEffect
        onSendAllDone()
        if (staged.any { app.softfog.tbdm.remote.Drift.check(it.req, now, name)?.stale == true }) onReview(true)
        else client.sendStaged(staged)
    }
    if (review) StagedReview(
        client, staged, now, connected,
        onLookFirst = { onNavigate(app.softfog.tbdm.ui.tree.Dest.Library) },
        onUndoable = { text, undo -> vm.offerUndo(text, undo) },
        onDismiss = { onReview(false) },
    )
}

/** Picks the host's download speed limit (Settings on an attached session, D-109). */
@Composable
internal fun RemoteSpeedDialog(current: Long, onPick: (Long) -> Unit, onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Host's download speed limit") },
        text = {
            Column {
                app.softfog.tbdm.download.RateLimiter.CHOICES.forEach { v ->
                    androidx.compose.foundation.layout.Row(
                        Modifier.fillMaxWidth().selectable(selected = v == current, role = androidx.compose.ui.semantics.Role.RadioButton, onClick = { onPick(v) }),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.RadioButton(selected = v == current, onClick = null)
                        Text(app.softfog.tbdm.ui.tree.speedLabel(v))
                    }
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/** The host's name as shown (nickname or advertised), followed in composition. */
@Composable
fun RemoteClient.hostName(): String = peer.collectAsStateWithLifecycle().value.display
