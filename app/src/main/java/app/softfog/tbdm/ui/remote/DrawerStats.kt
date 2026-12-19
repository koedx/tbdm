package app.softfog.tbdm.ui.remote

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.softfog.tbdm.R
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.ui.common.IconAction
import java.io.File

/**
 * The ☰ drawer's stats line (D-140): queue, battery and free space at a glance. Read once when the
 * drawer opens and on ⟳, never polled, so it costs nothing while the drawer is closed. An attached
 * session shows the host's battery and free space (its queue is on its Transfers screen). Pure
 * text building, so it is unit-tested.
 */
data class DrawerStats(
    /** Whose figures: "This device" or the host's name. */
    val whose: String,
    val queued: Int? = null,
    val left: Long? = null,
    val battery: String? = null,
    val free: Long? = null,
    val total: Long? = null,
) {
    /** "5 queued · 7.4 GiB left", "battery 82%, charging, full in 40 min", "21 GiB free of 54 GiB". */
    fun lines(): List<String> = listOfNotNull(
        queued?.let { q -> if (q == 0) "queue empty" else "$q queued" + (left?.let { " · ${formatBytes(it)} left" } ?: "") },
        battery?.let { "battery $it" },
        free?.let { f -> formatBytes(f) + " free" + (total?.let { " of ${formatBytes(it)}" } ?: "") },
    )

    companion object {
        /** Free and total space of [folder]'s storage, from its nearest existing folder. */
        fun space(folder: String): Pair<Long?, Long?> {
            var f: File? = File(folder)
            while (f != null && !f.exists()) f = f.parentFile
            return if (f == null) null to null else f.usableSpace.takeIf { it > 0 } to f.totalSpace.takeIf { it > 0 }
        }
    }
}

@Composable
fun DrawerStatsLine(stats: DrawerStats?, onRefresh: () -> Unit) {
    Row(Modifier.padding(start = 16.dp, end = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stats?.whose ?: "Reading…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            stats?.lines()?.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        IconAction(R.drawable.ic_refresh, "Read again", onClick = onRefresh)
    }
}
