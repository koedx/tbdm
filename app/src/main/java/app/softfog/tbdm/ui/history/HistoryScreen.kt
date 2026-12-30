package app.softfog.tbdm.ui.history

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.R
import app.softfog.tbdm.data.SessionOutcome
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.download.formatDuration
import app.softfog.tbdm.ui.LocalTime
import app.softfog.tbdm.ui.tree.AppNavBar
import app.softfog.tbdm.ui.tree.Dest
import app.softfog.tbdm.ui.tree.DownloadStrip
import app.softfog.tbdm.ui.tree.LibraryViewModel
import app.softfog.tbdm.ui.tree.rememberDownloadStarter
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * History (D-062, D-128): a usage chart like Android's Data usage and Battery usage. Day, Week,
 * Month or Year; ‹ › (or a swipe) step the period; tapping a bar shows that hour, day or month,
 * long press opens it on the finer scale. The total and the log below follow what is shown,
 * newest first. Reads the download journal and its sessions (D-141): bars hold bytes when they
 * were fetched, and a file downloaded over several sessions is one line that opens to list them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(vm: LibraryViewModel, onNavigate: (Dest) -> Unit, onOpenLog: () -> Unit) {
    val journal by vm.history.collectAsStateWithLifecycle()
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val all = remember(journal, sessions) { HistoryModel.roots(journal, sessions) }
    val pieces = remember(all) { HistoryModel.usage(all) }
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
    // The usage chart's state (D-128): scale, the period shown (its first day) and the tapped bar.
    var scaleName by rememberSaveable { mutableStateOf(Scale.Week.name) }
    val scale = Scale.valueOf(scaleName)
    var startDay by rememberSaveable { mutableStateOf(Window.of(Scale.Week, today).start.toEpochDay()) }
    var selected by rememberSaveable { mutableStateOf(-1) }
    val window = Window(scale, LocalDate.ofEpochDay(startDay))
    val go: (Window) -> Unit = { w -> scaleName = w.scale.name; startDay = w.start.toEpochDay(); selected = -1 }
    val inWindow = remember(all, window) { HistoryModel.inWindow(all, window, zone) }
    val bars = remember(inWindow, pieces, window) { HistoryModel.bars(inWindow, pieces, window, zone) }
    val slice = bars.getOrNull(selected)?.slice
    val shown = remember(inWindow, slice) { if (slice == null) inWindow else HistoryModel.between(inWindow, slice.from, slice.to, zone) }
    val totals = remember(shown) { Totals.of(shown) }
    val groups = remember(shown, scale, slice) { HistoryModel.groups(shown, HistoryModel.grain(scale, slice != null), zone) }
    val first = remember(all) { HistoryModel.firstDay(all, zone) }
    val open = app.softfog.tbdm.ui.common.rememberSavedFolds()

    Scaffold(
        topBar = {
            androidx.compose.foundation.layout.Column {
            TopAppBar(navigationIcon = { app.softfog.tbdm.ui.remote.DrawerButton() }, title = {
                Column {
                    Text("History")
                    Text("${journal.size} downloads · ${formatBytes(journal.sumOf { it.size })} in all", style = MaterialTheme.typography.labelMedium)
                }
            })
            app.softfog.tbdm.ui.common.OfflineBanner()
            }
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.fillMaxWidth()) {
                    DownloadStrip(vm, onStart = startDownloads, onOpenQueue = { onNavigate(Dest.Transfers) }, onOpenLog = onOpenLog)
                    // The footer line with the version, as on every core view (D-146).
                    app.softfog.tbdm.ui.common.FooterLine()
                    AppNavBar(Dest.History, queue.count { it.job.pending }, onNavigate, onAdd = { onNavigate(Dest.Library); vm.manage.openAdd() })
                }
            }
        },
        snackbarHost = { app.softfog.tbdm.ui.common.TbSnackbarHost(snackbar) },
    ) { padding ->
      androidx.compose.runtime.CompositionLocalProvider(app.softfog.tbdm.ui.tree.LocalAccountMarkers provides markers) {
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item(key = "scale") {
                ScaleSwitch(scale) { go(Window.of(it, if (window.start <= today && today < window.end) today else window.start)) }
            }
            item(key = "period") {
                PeriodLine(
                    title = if (slice != null) sliceTitle(scale, slice, today) else windowTitle(window, today),
                    selected = slice != null, onClear = { selected = -1 },
                    back = HistoryModel.canStep(window, -1, first, today).takeIf { it }?.let { { go(window.step(-1)) } },
                    forward = HistoryModel.canStep(window, 1, first, today).takeIf { it }?.let { { go(window.step(1)) } },
                )
            }
            item(key = "totals") {
                val windowBytes = bars.sumOf { it.bytes }
                TotalsLine(totals, slice?.let { bars[selected].bytes } ?: windowBytes, of = if (slice != null) windowBytes to windowTitle(window, today) else null)
            }
            item(key = "chart") {
                UsageChart(
                    bars, selected, scale,
                    onTap = { i -> selected = if (selected == i) -1 else i },
                    onLongPress = { i -> scale.finer?.let { f -> go(Window.of(f, bars[i].slice.from.toLocalDate())) } },
                    onSwipe = { by -> if (HistoryModel.canStep(window, by, first, today)) go(window.step(by)) },
                )
            }
            if (all.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "No downloads recorded yet. Every file TBxDM downloads from now on is listed here, with its time and speed.",
                        style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(24.dp),
                    )
                }
            } else if (shown.isEmpty()) {
                item(key = "none") { Text(if (slice != null) "Nothing downloaded then." else "No downloads in this period.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp)) }
            }
            groups.forEach { g ->
                val k = "g${g.grain}${g.start}"
                // A whole Year's months fold (they can hold hundreds of files); hours and days are listed open.
                val folds = g.grain == Grain.Month
                item(key = k) { SectionHeader(groupTitle(g, today), g.totals, if (folds) open[k] == true else null) { open[k] = open[k] != true } }
                if (!folds || open[k] == true) items(g.entries, key = { "r" + it.key }) { r ->
                    val rk = "r" + r.key
                    EntryLine(r, open[rk] == true) { open[rk] = open[rk] != true }
                }
            }
        }
      }
    }
}


private val Locale0: Locale get() = Locale.getDefault()
private fun fmt(p: String) = DateTimeFormatter.ofPattern(p, Locale0)
private fun monthTitle(d: LocalDate, today: LocalDate) =
    d.month.getDisplayName(TextStyle.FULL, Locale0) + if (d.year != today.year) " ${d.year}" else ""
private fun dayTitle(d: LocalDate, today: LocalDate) = when (d) {
    today -> "Today, " + fmt("MMM d").format(d)
    today.minusDays(1) -> "Yesterday, " + fmt("MMM d").format(d)
    else -> fmt(if (d.year == today.year) "EEE, MMM d" else "EEE, MMM d, yyyy").format(d)
}

/** "Dec 8 – 14", "Nov 30 – Dec 6", "December", "2026", "Today, Dec 14". */
private fun windowTitle(w: Window, today: LocalDate): String = when (w.scale) {
    Scale.Day -> dayTitle(w.start, today)
    Scale.Week -> {
        val last = w.end.minusDays(1)
        val y = if (last.year != today.year) ", ${last.year}" else ""
        fmt("MMM d").format(w.start) + " – " + (if (last.month == w.start.month) fmt("d") else fmt("MMM d")).format(last) + y
    }
    Scale.Month -> monthTitle(w.start, today)
    Scale.Year -> w.start.year.toString()
}

/** The tapped bar: "21:00–22:00", "Thu, Dec 11", "November". */
private fun sliceTitle(scale: Scale, s: Slice, today: LocalDate): String = when (scale) {
    Scale.Day -> fmt("HH:mm").format(s.from) + "–" + fmt("HH:mm").format(s.to) + ", " + fmt("MMM d").format(s.from)
    Scale.Week, Scale.Month -> dayTitle(s.from.toLocalDate(), today)
    Scale.Year -> monthTitle(s.from.toLocalDate(), today)
}

private fun groupTitle(g: LogGroup, today: LocalDate): String = when (g.grain) {
    Grain.Hour -> fmt("HH:00").format(g.start) + if (g.start.toLocalDate() != today) " · " + fmt("MMM d").format(g.start) else ""
    Grain.Day -> dayTitle(g.start.toLocalDate(), today)
    Grain.Month -> monthTitle(g.start.toLocalDate(), today)
}

/** Day · Week · Month · Year (D-128), Material's segmented button. */
@Composable
private fun ScaleSwitch(scale: Scale, onPick: (Scale) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Scale.entries.forEachIndexed { i, s ->
            SegmentedButton(selected = s == scale, onClick = { onPick(s) }, shape = SegmentedButtonDefaults.itemShape(i, Scale.entries.size)) { Text(s.label) }
        }
    }
}

/** ‹ title › ; a tapped bar's title carries × to go back to the whole period. */
@Composable
private fun PeriodLine(title: String, selected: Boolean, onClear: () -> Unit, back: (() -> Unit)?, forward: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { back?.invoke() }, enabled = back != null) { Icon(painterResource(R.drawable.ic_chevron_left), contentDescription = "Previous period") }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (selected) InputChip(
                selected = true, onClick = onClear, label = { Text("Whole period") },
                trailingIcon = { Icon(painterResource(R.drawable.ic_close), contentDescription = "Show the whole period", modifier = Modifier.size(16.dp)) },
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        IconButton(onClick = { forward?.invoke() }, enabled = forward != null) { Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = "Next period") }
    }
}

/**
 * The big number: bytes fetched in what is shown (what the bars hold, D-141), then files
 * finished and average speed; for a tapped bar, also the period's total.
 */
@Composable
private fun TotalsLine(t: Totals, bytes: Long, of: Pair<Long, String>?) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text(formatBytes(bytes), style = MaterialTheme.typography.headlineSmall)
        Text(
            listOfNotNull(
                "${t.files} ${if (t.files == 1) "file" else "files"} finished",
                if (t.seconds > 0) "avg ${formatBytes(t.avgBytesPerSecond)}/s" else null,
                of?.let { (bytes, label) -> "of ${formatBytes(bytes)} in $label" },
            ).joinToString(" · "),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * The usage chart (D-128): one bar per hour, day or month. Tap selects a bar (again: whole
 * period), long press opens it on the finer scale, a horizontal swipe steps the period.
 * Two dashed gridlines carry the scale's half and full height. Drawn with Canvas (no chart library).
 */
@Composable
private fun UsageChart(bars: List<Bar>, selected: Int, scale: Scale, onTap: (Int) -> Unit, onLongPress: (Int) -> Unit, onSwipe: (Int) -> Unit) {
    if (bars.isEmpty()) return
    val max = bars.maxOf { it.bytes }.coerceAtLeast(1)
    val on = MaterialTheme.colorScheme.primary
    val dim = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
    val empty = MaterialTheme.colorScheme.outlineVariant
    val grid = MaterialTheme.colorScheme.outlineVariant
    val highlight = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
    val labelStyle = MaterialTheme.typography.labelSmall
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val swipeAt = with(androidx.compose.ui.platform.LocalDensity.current) { 64.dp.toPx() }
    val labels = remember(bars, scale) { axisLabels(bars, scale) }
    // The gesture detectors outlive recompositions: read the latest callbacks, not the first ones.
    val tap by androidx.compose.runtime.rememberUpdatedState(onTap)
    val press by androidx.compose.runtime.rememberUpdatedState(onLongPress)
    val swipe by androidx.compose.runtime.rememberUpdatedState(onSwipe)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Canvas(
            Modifier.fillMaxWidth().height(140.dp)
                .semantics { contentDescription = "Bytes downloaded per ${if (scale == Scale.Day) "hour" else if (scale == Scale.Year) "month" else "day"}, ${bars.size} bars. Tap a bar to see it, long press to open it." }
                .pointerInput(bars.size) {
                    fun at(x: Float) = (x / (size.width / bars.size)).toInt().coerceIn(0, bars.size - 1)
                    detectTapGestures(onTap = { tap(at(it.x)) }, onLongPress = { press(at(it.x)) })
                }
                .pointerInput(bars.size) {
                    var dx = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { dx = 0f },
                        onDragEnd = { if (dx > swipeAt) swipe(-1) else if (dx < -swipeAt) swipe(1) },
                    ) { _, d -> dx += d }
                },
        ) {
            val top = 14.dp.toPx()
            val h = size.height - top
            val slot = size.width / bars.size
            val w = (slot * 0.72f).coerceAtLeast(1f)
            if (selected in bars.indices) drawRect(highlight, Offset(selected * slot, 0f), Size(slot, size.height))
            listOf(0.5f, 1f).forEach { f ->
                val y = size.height - f * h
                drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
            }
            bars.forEachIndexed { i, b ->
                val bh = if (b.bytes > 0) (h * b.bytes / max).coerceAtLeast(3f) else 1f
                val c = when { b.bytes == 0L -> empty; selected < 0 || selected == i -> on; else -> dim }
                drawRect(c, Offset(i * slot + (slot - w) / 2, size.height - bh), Size(w, bh))
            }
            listOf(0.5f, 1f).forEach { f ->
                val y = size.height - f * h
                val t = measurer.measure(formatBytes((max * f).toLong()), labelStyle.copy(color = labelColor))
                drawText(t, topLeft = Offset(size.width - t.size.width, y - t.size.height))
            }
        }
        Box(Modifier.fillMaxWidth().height(16.dp)) {
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                val slot = maxWidth / bars.size
                labels.forEach { (i, text) ->
                    Text(
                        text, style = labelStyle,
                        color = if (i == selected) MaterialTheme.colorScheme.onSurface else labelColor,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1, softWrap = false,
                        modifier = Modifier.width(slot * 3).offset(x = slot * i - slot),
                    )
                }
            }
        }
    }
}

/** Which bars get a label under the chart: every hour divisible by 6, every weekday, every 7th day, every month. */
private fun axisLabels(bars: List<Bar>, scale: Scale): List<Pair<Int, String>> = when (scale) {
    Scale.Day -> listOf(0, 6, 12, 18).map { it to it.toString() }
    Scale.Week -> bars.map { it.slice.index to it.slice.from.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale0) }
    Scale.Month -> bars.filter { it.slice.index % 7 == 0 }.map { it.slice.index to (it.slice.index + 1).toString() }
    Scale.Year -> bars.map { it.slice.index to it.slice.from.month.getDisplayName(TextStyle.NARROW, Locale0) }
}

/** An hour, day or month header with its totals; [expanded] null for a header that doesn't fold. */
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

/**
 * One file (D-141): name; size, first start to finish (local), time spent and sessions; average
 * and peak speed; where it went. A file downloaded over several sessions opens (tap) to list
 * them, short tries folded. An unfinished file says how far it got.
 */
@Composable
private fun EntryLine(r: Root, expanded: Boolean, onToggle: () -> Unit) {
    val runs = remember(r.sessions) { HistoryModel.runs(r.sessions) }
    val count = runs.shown.size + runs.folded
    val many = count > 1
    val e = r.entry
    Column(
        Modifier.fillMaxWidth().then(if (many) Modifier.clickable(onClick = onToggle) else Modifier)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        val marker = r.account?.let { app.softfog.tbdm.ui.tree.LocalAccountMarkers.current[it] }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            marker?.let { app.softfog.tbdm.ui.common.AccountMarker(it, size = 18.dp) }
            Text(r.path.substringAfterLast('/'), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (many) Icon(
                painterResource(if (expanded) R.drawable.ic_expand_more else R.drawable.ic_chevron_right),
                contentDescription = if (expanded) "Hide sessions" else "Show sessions", tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            if (e != null) "${formatBytes(e.size)} · ${LocalTime.shortDateTimeIso(r.startedAt)}–${LocalTime.timeIso(e.finishedAt)} · ${formatDuration(r.seconds)}" + if (many) " in $count sessions" else ""
            else "Not finished · ${formatBytes(r.onDisk)} of ${formatBytes(r.size)} · last ${LocalTime.shortDateTimeIso(r.at)}" + if (many) " · $count sessions" else "",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val avg = if (r.seconds > 0) r.fetched / r.seconds else 0
        Text(
            "avg ${formatBytes(avg)}/s · peak ${formatBytes(r.peak)}/s" +
                if (e != null && r.sessions.isEmpty() && e.resumed) " · resumed (last session ${formatBytes(e.bytesFetched)})" else "",
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
        )
        if (many && expanded) Column(Modifier.padding(start = 12.dp, top = 4.dp)) {
            runs.shown.forEach { run ->
                Text(
                    "${LocalTime.shortDateTimeIso(run.startedAt)}–${LocalTime.timeIso(run.endedAt)} · ${formatBytes(run.fetched)} · ${formatBytes(run.avgBytesPerSecond)}/s · ${outcomeLabel(run)}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (runs.folded > 0) Text(
                "+ ${runs.folded} short ${if (runs.folded == 1) "try" else "tries"} · ${formatBytes(runs.foldedBytes)}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (e != null) Text("→ ${e.destination}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HorizontalDivider()
}

/** How a session ended, in words; a "running" row last checkpointed long ago was cut off (app stopped). */
private fun outcomeLabel(run: Run): String = when (run.outcome) {
    SessionOutcome.FINISHED -> "finished"
    SessionOutcome.PAUSED -> "paused"
    SessionOutcome.OFFLINE -> "connection lost"
    SessionOutcome.RETRY -> "server error, retried"
    SessionOutcome.FAILED -> "failed"
    SessionOutcome.SWITCHED -> "switched to an earlier file"
    else -> {
        val ago = runCatching { java.time.Duration.between(java.time.Instant.parse(run.endedAt), java.time.Instant.now()).toMillis() }.getOrDefault(Long.MAX_VALUE)
        if (ago < 2 * 60_000) "downloading" else "cut off"
    }
}
