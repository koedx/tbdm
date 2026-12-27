package app.softfog.tbdm.ui.tree

import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.data.TorrentEntity
import app.softfog.tbdm.data.TorrentLinks
import app.softfog.tbdm.ui.common.Copy

/**
 * Copy magnet link and Copy hash for [torrents], as menu items: from the details sheet's copy icon
 * and the selection bar's ⋮. They read the cached library only, so they work offline.
 */
@Composable
fun CopyTorrentItems(vm: LibraryViewModel, torrents: List<TorrentEntity>, onDone: () -> Unit) {
    val context = LocalContext.current
    val records by vm.manage.firstAdded.collectAsStateWithLifecycle()
    val magnets = remember(torrents, records) { TorrentLinks.magnets(torrents, records) }
    val hashes = remember(torrents) { TorrentLinks.hashes(torrents) }
    DropdownMenuItem(
        text = { Text(magnets.label("magnet link", "magnet links")) },
        enabled = magnets.found > 0,
        onClick = { Copy.text(context, "Magnet link", magnets.text, magnets.what("magnet link", "magnet links")); onDone() },
    )
    DropdownMenuItem(
        text = { Text(hashes.label("hash", "hashes")) },
        enabled = hashes.found > 0,
        onClick = { Copy.text(context, "Info hash", hashes.text, hashes.what("hash", "hashes")); onDone() },
    )
}
