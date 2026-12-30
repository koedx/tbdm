package app.softfog.tbdm.ui.tree

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.softfog.tbdm.R
import app.softfog.tbdm.ui.common.BarSlot
import app.softfog.tbdm.ui.common.IconAction
import app.softfog.tbdm.ui.common.LocalBars
import app.softfog.tbdm.ui.common.PillNames
import app.softfog.tbdm.ui.common.pillColor

/** The view shown before this one. Every view has a bar of its own, and the highlight slides over from there. */
class NavTrail { var last: Dest? = null }

val LocalNavTrail = staticCompositionLocalOf { NavTrail() }

private const val SLIDE_MS = 300

/**
 * The navigation bar in the pill style (Settings → Display → Bar style): the four views in a pill,
 * ☰ at its left and Add torrent at its right. The highlight slides from view to view; with
 * animations off in Android it jumps.
 */
@Composable
fun PillNavBar(current: Dest, transfers: Int, onSelect: (Dest) -> Unit, onAdd: () -> Unit) {
    val screen = LocalConfiguration.current
    val names = PillNames.fitting(screen.screenWidthDp, screen.fontScale, LocalBars.current.allNames)
    val trail = LocalNavTrail.current
    val from = remember { trail.last ?: current }
    val way = remember { Animatable(if (from == current) 1f else 0f) }
    LaunchedEffect(current) {
        trail.last = current
        way.animateTo(1f, tween(SLIDE_MS, easing = FastOutSlowInEasing))
    }
    val places = remember { mutableStateMapOf<Dest, Rect>() }
    val mark = MaterialTheme.colorScheme.secondaryContainer
    Row(
        Modifier.fillMaxWidth().windowInsetsPadding(NavigationBarDefaults.windowInsets).padding(10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarSlot(PART) { app.softfog.tbdm.ui.remote.DrawerButton(inBar = true) }
        Row(
            Modifier.background(pillColor(), CircleShape).padding(vertical = 4.dp, horizontal = 6.dp)
                .drawBehind {
                    val to = places[current] ?: return@drawBehind
                    val r = lerp(places[from] ?: to, to, way.value)
                    drawRoundRect(mark, Offset(r.left, r.top), Size(r.width, r.height), CornerRadius(r.height / 2))
                }
                .selectableGroup(),
        ) {
            Dest.entries.forEach { d ->
                val here = d == current
                val ink = if (here) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                val count = if (d == Dest.Transfers) transfers else 0
                Row(
                    Modifier.onPlaced { places[d] = it.boundsInParent() }
                        .height(48.dp).widthIn(min = 48.dp).clip(CircleShape)
                        .selectable(selected = here, role = Role.Tab, onClick = { onSelect(d) })
                        .semantics { contentDescription = if (count > 0) "${d.label}, $count to download" else d.label }
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BadgedBox(badge = { if (count > 0) Badge(Modifier.clearAndSetSemantics {}) { Text(if (count > 99) "99+" else "$count") } }) {
                        Icon(painterResource(d.icon), contentDescription = null, tint = ink)
                    }
                    if (names == PillNames.All || (names == PillNames.Current && here)) Text(
                        d.label, color = ink, maxLines = 1, style = MaterialTheme.typography.labelLarge, modifier = Modifier.clearAndSetSemantics {},
                    )
                }
            }
        }
        BarSlot(PART) { IconAction(R.drawable.ic_add, "Add torrent", onClick = onAdd) }
    }
}

private val PART = 56.dp
