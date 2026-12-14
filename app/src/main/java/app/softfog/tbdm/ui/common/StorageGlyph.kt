package app.softfog.tbdm.ui.common

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.softfog.tbdm.R
import app.softfog.tbdm.data.StorageKind

/**
 * Where saved copies are, as one glyph on a status line (D-123, spec 14-ui-conventions.md, Glyphs):
 * a phone for internal storage, `sd_card` for a card, `devices` for another device, and
 * `offline_pin` when the copies are on several kinds of place. Solid when a copy is visible now,
 * hollow when every copy is away (card out, another device).
 */
@Composable
fun StorageGlyph(kinds: Int, away: Boolean, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    val kind = StorageKind.single(kinds)
    val icon = when (kind) {
        StorageKind.Internal -> R.drawable.ic_phone
        StorageKind.Card -> if (away) R.drawable.ic_sd_card_outline else R.drawable.ic_sd_card
        StorageKind.Device -> R.drawable.ic_devices
        null -> if (away) R.drawable.ic_offline_pin_outline else R.drawable.ic_offline_pin
    }
    Icon(
        painterResource(icon),
        contentDescription = storageWord(kind, away),
        tint = if (away) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.tertiary,
        modifier = modifier.size(size),
    )
}

/** The glyph's word, for screen readers. */
fun storageWord(kind: StorageKind?, away: Boolean): String = when (kind) {
    StorageKind.Internal -> "Saved on internal storage"
    StorageKind.Card -> if (away) "Saved on an SD card that is out" else "Saved on an SD card"
    StorageKind.Device -> "Saved on another device"
    null -> if (away) "Saved, not on this device now" else "Saved"
}
