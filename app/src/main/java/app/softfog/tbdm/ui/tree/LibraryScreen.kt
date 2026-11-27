package app.softfog.tbdm.ui.tree

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.AppInfo
import app.softfog.tbdm.data.Profile
import app.softfog.tbdm.data.TorrentEntity
import app.softfog.tbdm.download.formatBytes
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * The library, drawn from the cache at once and refreshed in the background. A flat,
 * newest-first list for now; the tree (spec 05-tree-ui.md) replaces it in v0.1 step 5.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(vm: LibraryViewModel, profile: Profile) {
    val torrents by vm.torrents.collectAsStateWithLifecycle()
    val refresh by vm.refresh.collectAsStateWithLifecycle()
    val refreshedAt by vm.refreshedAt.collectAsStateWithLifecycle()
    val keyRejected by vm.keyRejected.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text("TBxDM")
                            Text(profile.label, style = MaterialTheme.typography.labelMedium)
                        }
                    },
                    actions = {
                        TextButton(onClick = { vm.refresh(bypassCache = true) }, enabled = refresh == RefreshState.Idle) {
                            Text("Refresh")
                        }
                    },
                )
                // Thin bar + text while refreshing; gone when done (D-010).
                (refresh as? RefreshState.Running)?.let { r ->
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(
                        if (r.pages == 0) "Refreshing library…" else "Refreshing library… page ${r.pages}, ${r.torrents} torrents",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                if (keyRejected) {
                    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "TorBox rejected the API key. Replace it in Settings (coming in the next builds).",
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            }
        },
        bottomBar = {
            val list = torrents.orEmpty()
            Surface(tonalElevation = 2.dp) {
                Text(
                    "all: ${list.size} torrents · ${list.sumOf { it.fileCount }} files · ${formatBytes(list.sumOf { it.size })}" +
                        "   │   ${refreshedAt?.let { "cache: $it" } ?: "no cache yet"}   │   ${AppInfo.HUD}",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = false,
            onRefresh = { vm.refresh(bypassCache = true) },
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            val list = torrents
            when {
                list == null -> Unit
                list.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (refresh is RefreshState.Running) "Loading your library…" else "No cached library yet. Refresh when online.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(list.sortedByDescending { it.createdAt ?: 0 }, key = { it.id }) { t ->
                        TorrentRow(t)
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun TorrentRow(t: TorrentEntity) {
    ListItem(
        // Long names wrap and are never cut off (spec 05-tree-ui.md, Rows).
        headlineContent = { Text(t.name) },
        supportingContent = {
            Text(
                "${t.fileCount} files · ${t.createdAt?.let(::formatDate) ?: "date unknown"} · ${formatBytes(t.size)}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    )
}

private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC)

private fun formatDate(epochMillis: Long): String = DATE.format(Instant.ofEpochMilli(epochMillis))
