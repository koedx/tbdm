package app.softfog.tbdm.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.TbdmApp
import app.softfog.tbdm.net.NetworkMonitor.Status
import kotlinx.coroutines.delay

/**
 * The connection banner under the top app bar on every main screen (D-104): "You're offline"
 * while Android reports no verified connection, then "Back online" for a few seconds. Driven by
 * Android's network callbacks, so it costs nothing while nothing changes.
 */
@Composable
fun OfflineBanner() {
    // This device's connection: on an attached session the host's own connection is what counts (D-109).
    if (app.softfog.tbdm.ui.remote.LocalRemote.current != null) return
    val net = (LocalContext.current.applicationContext as TbdmApp).graph.network
    val status by net.status.collectAsStateWithLifecycle()
    var wasOffline by remember { mutableStateOf(false) }
    var backOnline by remember { mutableStateOf(false) }
    LaunchedEffect(status) {
        if (status != Status.Online) { wasOffline = true; backOnline = false }
        else if (wasOffline) { wasOffline = false; backOnline = true; delay(3_000); backOnline = false }
    }
    val text = when {
        status == Status.Offline -> "You're offline. Downloads resume when you're back online. The library still works."
        status == Status.Limited -> "Connected, but the internet isn't reachable. Downloads resume when it is."
        backOnline -> "Back online"
        else -> null
    }
    AnimatedVisibility(visible = text != null) {
        Surface(
            color = if (status == Status.Online) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            Text(text ?: "", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        }
    }
}
