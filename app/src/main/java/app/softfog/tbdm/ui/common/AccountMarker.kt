package app.softfog.tbdm.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.softfog.tbdm.data.AccountMarkers
import app.softfog.tbdm.data.AccountTag

/** The colour of marker colour [index]. */
fun markerColor(index: Int): Color = Color(AccountMarkers.PALETTE[index.mod(AccountMarkers.PALETTE_SIZE)])

/**
 * An account marker (D-080): the account's letter in a filled circle of its colour. Read aloud as
 * the account's label, so it never relies on colour alone.
 */
@Composable
fun AccountMarker(letter: String, color: Int, label: String?, modifier: Modifier = Modifier, size: Dp = 20.dp) {
    Box(
        modifier.size(size).background(markerColor(color), CircleShape).semantics { contentDescription = label ?: letter },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            letter.take(1),
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.55f).sp,
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
fun AccountMarker(tag: AccountTag, modifier: Modifier = Modifier, size: Dp = 20.dp) =
    AccountMarker(tag.letter, tag.color, tag.label, modifier, size)
