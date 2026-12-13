package app.softfog.tbdm.ui.history

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.R
import app.softfog.tbdm.data.JournalEntity
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.download.formatDuration
import app.softfog.tbdm.ui.LocalTime
import app.softfog.tbdm.ui.tree.AppNavBar
import app.softfog.tbdm.ui.tree.Dest
import app.softfog.tbdm.ui.tree.DownloadStrip
import app.softfog.tbdm.ui.tree.LibraryViewModel
import app.softfog.tbdm.ui.tree.rememberDownloadStarter
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * History (D-062): the dashboard on top (period, totals, bytes per day), the log of the same period
 * below (the Android Data usage layout). The last 7 days are listed in full; older downloads sit
 * under collapsible Year > Month > Week headers with their totals. Reads the download journal.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(vm: LibraryViewModel, onNavigate: (Dest) -> Unit, onOpenLog: () -> Unit) {
    val all by vm.history.collectAsStateWithLifecycle()
    // Account markers only while History mixes accounts (D-080).
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val markers = remember(all, accounts) {
        if (all.mapNotNullTo(HashSet()) { it.account }.size > 1) accounts.associateBy { it.id } else emptyMap()
    }
    val queue by vm.queue.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val startDownloads = rememberDownloadStarter(vm, snackbar)
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    var periodKey by rememberSaveable { mutableStateOf("7") }
    val period = periodOf(periodKey)
    val entries = remember(all, periodKey, today) { HistoryModel.inPeriod(all, period, today, zone) }
    val totals = remember(entries) { Totals.of(entries) }
    val daily = remember(all, periodKey, today) { HistoryModel.daily(all, period, today, zone) }
    val sections = remember(entries, today) { HistoryModel.sections(entries, today, zone) }
    val months = remember(all) { HistoryModel.months(all, zone) }
    val open = remember { mutableStateMapOf<String, Boolean>() }

    Scaffold(
        topBar = {
            androidx.compose.foundation.layout.Column {
            TopAppBar(navigationIcon = { app.softfog.tbdm.ui.remote.DrawerButton() }, title = {
                Column {
                    Text("History")
                    Text("${all.size} downloads · ${formatBytes(all.sumOf { it.size })} in all", style = MaterialTheme.typography.labelMedium)
                }
            })
            app.softfog.tbdm.ui.common.OfflineBanner()
            }
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.fillMaxWidth()) {
                    DownloadStrip(vm, onStart = startDownloads, onOpenQueue = { onNavigate(Dest.Transfers) }, onOpenLog = onOpenLog)
                    AppNavBar(Dest.History, queue.count { it.job.pending }, onNavigate)
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
      androidx.compose.runtime.CompositionLocalProvider(app.softfog.tbdm.ui.tree.LocalAccountMarkers provides markers) {
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item(key = "periods") { PeriodChips(periodKey, months, onPick = { periodKey = it }) }
            item(key = "totals") { TotalsCard(period.label, totals) }
            item(key = "chart") { DailyChart(daily) }
            if (all.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "No downloads recorded yet. Every file TBxDM downloads from now on is listed here, with its time and speed.",
                        style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(24.dp),
                    )
                }
            } else if (entries.isEmpty()) {
                item(key = "none") { Text("No downloads in this period.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp)) }
            }
            if (sections.recent.isNotEmpty()) {
                item(key = "recentHeader") { SectionHeader("Last 7 days", Totals.of(sections.recent), expanded = null, onClick = {}) }
                items(sections.recent, key = { "e${it.id}" }) { EntryLine(it) }
            }
            sections.older.forEach { y ->
                val yk = "y${y.year}"
                item(key = yk) { SectionHeader(y.year.toString(), y.totals, open[yk] == true) { open[yk] = open[yk] != true } }
                if (open[yk] == true) y.months.forEach { m ->
                    val mk = "m${m.month}"
                    item(key = mk) { SectionHeader(monthName(m.month), m.totals, open[mk] == true, indent = 1) { open[mk] = open[mk] != true } }
                    if (open[mk] == true) m.weeks.forEach { w ->
                        val wk = "w${w.start}"
                        item(key = wk) { SectionHeader("Week of ${LocalTime.shortDate(w.start.atStartOfDay(zone).toInstant().toEpochMilli())}", w.totals, open[wk] == true, indent = 2) { open[wk] = open[wk] != true } }
                        if (open[wk] == true) entryItems(w.entries)
                    }
                }
            }
        }
      }
    }
}

private fun LazyListScope.entryItems(list: List<JournalEntity>) = items(list, key = { "e${it.id}" }) { EntryLine(it) }

private fun periodOf(key: String): Period = when {
    key == "30" -> Period.LastDays(30)
    key == "month" -> Period.ThisMonth
    key.startsWith("m:") -> runCatching { Period.Month(YearMonth.parse(key.removePrefix("m:"))) }.getOrDefault(Period.LastDays(7))
    else -> Period.LastDays(7)
}

private fun monthName(m: YearMonth): String =
    m.month.getDisplayName(TextStyle.FULL, Locale.getDefault()) + if (m.year != LocalDate.now().year) " ${m.year}" else ""

/** 7 days · 30 days · This month · a chosen month (D-062). */
@Composable
private fun PeriodChips(key: String, months: List<YearMonth>, onPick: (String) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = key == "7", onClick = { onPick("7") }, label = { Text("7 days") })
        FilterChip(selected = key == "30", onClick = { onPick("30") }, label = { Text("30 days") })
        FilterChip(selected = key == "month", onClick = { onPick("month") }, label = { Text("This month") })
        Box {
            val chosen = key.startsWith("m:")
            FilterChip(
                selected = chosen, onClick = { menu = true },
                label = { Text(if (chosen) monthName(YearMonth.parse(key.removePrefix("m:"))) else "Month") },
                trailingIcon = { Icon(painterResource(R.drawable.ic_expand_more), contentDescription = null, modifier = Modifier.size(18.dp)) },
            )
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (months.isEmpty()) DropdownMenuItem(text = { Text("No months yet") }, onClick = { menu = false }, enabled = false)
                months.forEach { m -> DropdownMenuItem(text = { Text(monthName(m)) }, onClick = { menu = false; onPick("m:$m") }) }
            }
        }
    }
}

@Composable
private fun TotalsCard(label: String, t: Totals) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Stat("Files", t.files.toString())
            Stat("Downloaded", formatBytes(t.bytes))
            Stat("Avg speed", if (t.seconds > 0) "${formatBytes(t.avgBytesPerSecond)}/s" else "–")
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp))
    }
}

@Composable
private fun Stat(name: String, value: String) {
    Column {
        Text(value, style = MaterialTheme.typography.titleMedium)
        Text(name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Bytes per day as bars, oldest left; the tallest day and the first and last dates are labelled. */
@Composable
private fun DailyChart(days: List<Pair<LocalDate, Long>>) {
    if (days.isEmpty()) return
    val max = days.maxOf { it.second }.coerceAtLeast(1)
    val bar = MaterialTheme.colorScheme.primary
    val base = MaterialTheme.colorScheme.outlineVariant
    val locale = LocalConfiguration.current.locales[0]
    val fmt = remember(locale) { DateTimeFormatter.ofPattern("MMM d", locale) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Per day · peak ${formatBytes(days.maxOf { it.second })}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Canvas(
            Modifier.fillMaxWidth().height(88.dp).padding(top = 4.dp)
                .semantics { contentDescription = "Bytes downloaded per day, ${days.size} days" },
        ) {
            val slot = size.width / days.size
            val w = (slot * 0.7f).coerceAtLeast(1f)
            days.forEachIndexed { i, (_, bytes) ->
                val h = size.height * bytes / max
                if (bytes > 0) drawRect(bar, topLeft = Offset(i * slot + (slot - w) / 2, size.height - h), size = Size(w, h))
            }
            drawLine(base, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1f)
        }
        Row(Modifier.fillMaxWidth()) {
            Text(fmt.format(days.first().first), style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
            Text(fmt.format(days.last().first), style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** A Year, Month or Week header with its totals; [expanded] null for a header that doesn't fold. */
@Composable
private fun SectionHeader(title: String, t: Totals, expanded: Boolean?, indent: Int = 0, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().then(if (expanded != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(start = (12 + indent * 16).dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (expanded != null) Icon(
            painterResource(if (expanded) R.drawable.ic_expand_more else R.drawable.ic_chevron_right),
            contentDescription = if (expanded) "Collapse" else "Expand", tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f).padding(start = 4.dp))
        Text(
            "${t.files} · ${formatBytes(t.bytes)}" + if (t.seconds > 0) " · ${formatBytes(t.avgBytesPerSecond)}/s" else "",
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    HorizontalDivider()
}

/** One download: name; size, start–end (local), duration, average and peak speed; where it went. */
@Composable
private fun EntryLine(e: JournalEntity) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        val marker = e.account?.let { app.softfog.tbdm.ui.tree.LocalAccountMarkers.current[it] }
        androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
            marker?.let { app.softfog.tbdm.ui.common.AccountMarker(it, size = 18.dp) }
            Text(e.path.substringAfterLast('/'), style = MaterialTheme.typography.bodyMedium)
        }
        Text(
            "${formatBytes(e.size)} · ${LocalTime.shortDateTimeIso(e.startedAt)}–${LocalTime.timeIso(e.finishedAt)} · ${formatDuration(e.seconds)}",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "avg ${formatBytes(e.avgBytesPerSecond)}/s · peak ${formatBytes(e.peakBytesPerSecond)}/s" + if (e.resumed) " · resumed (last session ${formatBytes(e.bytesFetched)})" else "",
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
        )
        Text("→ ${e.destination}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
    HorizontalDivider()
}
