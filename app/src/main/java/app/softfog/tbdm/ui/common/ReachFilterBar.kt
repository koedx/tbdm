package app.softfog.tbdm.ui.common

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.softfog.tbdm.R

/** Whether the pill style's filter field is being typed into, for the parts of the bottom bar that make room for it. */
@Stable
class ReachFilterState {
    /** The field has the whole row, from the tap on Search until it loses the focus. */
    var editing by mutableStateOf(false)
        internal set

    /** Typing with the keyboard up in the pill style: only the field stands above the keyboard. */
    var typing by mutableStateOf(false)
        internal set
}

/**
 * The filter in the reach bar (D-126), the same in the Library and Saved. Standard: Material's
 * search bar shape with the [actions] inside it (D-125). Pill: round buttons, of which Search
 * grows into the field across the row. While the filter holds text the field stays, beside the
 * other buttons once typing is over, so a filter that hides rows is never out of sight.
 */
@Composable
fun ReachFilterBar(
    query: String,
    onQuery: (String) -> Unit,
    state: ReachFilterState,
    supporting: (@Composable () -> Unit)?,
    actions: List<@Composable () -> Unit>,
) {
    if (LocalBars.current.pill) PillFilterBar(query, onQuery, state, supporting, actions)
    else FilterField(
        query, onQuery, supporting, Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), TextFieldDefaults.colors().unfocusedContainerColor,
    ) {
        Row {
            if (query.isNotEmpty()) IconAction(R.drawable.ic_close, "Clear filter", onClick = { onQuery("") })
            actions.forEach { it() }
        }
    }
}

@Composable
private fun PillFilterBar(
    query: String,
    onQuery: (String) -> Unit,
    state: ReachFilterState,
    supporting: (@Composable () -> Unit)?,
    actions: List<@Composable () -> Unit>,
) {
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    val keyboard by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
    val shown = state.editing || query.isNotEmpty()
    LaunchedEffect(keyboard, state.editing) {
        // The keyboard put away ends the typing, as a tap elsewhere does; Android itself keeps the focus.
        if (state.typing && !keyboard) focusManager.clearFocus()
        state.typing = state.editing && keyboard
    }
    // Back empties and closes the field, as × does.
    BackHandler(enabled = shown) { onQuery(""); focusManager.clearFocus(); state.editing = false }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        // As high with the buttons as with the field, so that opening it moves nothing.
        Row(Modifier.heightIn(min = 56.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (shown) {
                // From the button: the field takes the focus, and with it the keyboard, once it is there.
                if (state.editing) LaunchedEffect(Unit) { focus.requestFocus() }
                var had by remember { mutableStateOf(false) }
                FilterField(
                    query, onQuery, null,
                    Modifier.weight(1f).focusRequester(focus).onFocusChanged {
                        if (it.isFocused) { had = true; state.editing = true } else if (had) { had = false; state.editing = false }
                    },
                    pillColor(),
                    // Beside the buttons a phone has little room: the text matters more than the icon.
                    searchIcon = state.editing,
                    onSearch = { focusManager.clearFocus() },
                ) {
                    IconAction(R.drawable.ic_close, "Clear and close the filter", onClick = { onQuery(""); focusManager.clearFocus(); state.editing = false })
                }
            } else {
                BarSlot { IconAction(R.drawable.ic_search, "Filter", onClick = { state.editing = true }) }
                Spacer(Modifier.weight(1f))
            }
            if (!state.editing) actions.forEach { a -> BarSlot { a() } }
        }
        supporting?.let {
            ProvideTextStyle(LocalTextStyle.current.merge(MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant))) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp)) { it() }
            }
        }
    }
}

/** Filled, fully rounded, no outline: Material's search bar shape (D-125). */
@Composable
private fun FilterField(
    query: String,
    onQuery: (String) -> Unit,
    supporting: (@Composable () -> Unit)?,
    modifier: Modifier,
    container: Color,
    searchIcon: Boolean = true,
    onSearch: (() -> Unit)? = null,
    trailing: @Composable () -> Unit,
) = TextField(
    value = query,
    onValueChange = onQuery,
    placeholder = { Text("Filter (fzf syntax)", maxLines = 1) },
    singleLine = true,
    leadingIcon = if (searchIcon) ({ Icon(painterResource(R.drawable.ic_search), contentDescription = null) }) else null,
    supportingText = supporting,
    trailingIcon = trailing,
    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
    keyboardActions = KeyboardActions(onSearch = onSearch?.let { f -> { f() } }),
    shape = RoundedCornerShape(28.dp),
    colors = TextFieldDefaults.colors(
        focusedContainerColor = container,
        unfocusedContainerColor = container,
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
        disabledIndicatorColor = Color.Transparent,
    ),
    modifier = modifier,
)
