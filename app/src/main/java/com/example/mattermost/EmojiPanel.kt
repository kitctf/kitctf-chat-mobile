package com.example.mattermost

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal enum class PanelPhase {
    Hidden,
    /** Asked for: the keyboard that was up is on its way out while the panel grows into its place. */
    Opening,
    /** The panel is where the keyboard was. */
    Open,
    /** The keyboard is on its way back while the panel shrinks out of its place. */
    ToKeyboard,
}

/**
 * The emoji panel that takes the keyboard's place under the message field, as in messengers. It is as tall as the
 * keyboard was, less what the keyboard still takes while it comes or goes, so that nothing else moves when one
 * swaps for the other.
 */
internal class EmojiPanelState(private val preferences: android.content.SharedPreferences, default: Int) {
    var phase by mutableStateOf(PanelPhase.Hidden)
    /** How tall the keyboard was last, in pixels, including what it covers of the navigation bar. */
    var keyboardHeight by mutableIntStateOf(preferences.getInt(KEY, 0).takeIf { it > 0 } ?: default)
        private set

    val shown get() = phase != PanelPhase.Hidden

    fun remember(height: Int) {
        keyboardHeight = height
        preferences.edit().putInt(KEY, height).apply()
    }

    private companion object {
        const val KEY = "keyboard_height"
    }
}

@Composable
internal fun rememberEmojiPanel(): EmojiPanelState {
    val context = LocalContext.current
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    val state = remember {
        EmojiPanelState(context.getSharedPreferences("emoji", Context.MODE_PRIVATE), with(density) { 300.dp.roundToPx() })
    }
    LaunchedEffect(state.phase) {
        when (state.phase) {
            PanelPhase.Opening -> {
                withTimeoutOrNull(1_000) { snapshotFlow { ime.getBottom(density) }.first { it == 0 } }
                state.phase = PanelPhase.Open
            }
            // The keyboard coming back by itself, as when the field is tapped, brings the panel to its end.
            PanelPhase.Open -> {
                snapshotFlow { ime.getBottom(density) }.first { it > 0 }
                state.phase = PanelPhase.ToKeyboard
            }
            PanelPhase.ToKeyboard -> {
                withTimeoutOrNull(1_500) { snapshotFlow { ime.getBottom(density) }.first { it >= state.keyboardHeight * 97 / 100 } }
                state.phase = PanelPhase.Hidden
            }
            PanelPhase.Hidden -> Unit
        }
    }
    // The keyboard's height once it has settled, for the panel to take the same room.
    val smallest = with(density) { 150.dp.roundToPx() }
    LaunchedEffect(Unit) {
        snapshotFlow { ime.getBottom(density) }.collectLatest { height ->
            delay(300)
            if (height > smallest && state.phase == PanelPhase.Hidden && height != state.keyboardHeight) state.remember(height)
        }
    }
    return state
}

/** The panel for [state], to go under the message field; [onPick] gets each emoji picked, and [onSearch] the search tab. */
@Composable
internal fun EmojiPanel(state: EmojiPanelState, recent: List<String>, onPick: (String) -> Unit, onSearch: () -> Unit) {
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    val navigationBar = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
    Box(
        Modifier.fillMaxWidth().clipToBounds().layout { measurable, constraints ->
            val full = state.keyboardHeight
            // Laid out at its full height and shown as much of it as the keyboard leaves, so that nothing in it is
            // measured again for every frame of the keyboard's movement.
            val shown = (full - ime.getBottom(this)).coerceIn(0, full)
            val placeable = measurable.measure(constraints.copy(minHeight = full, maxHeight = full))
            layout(placeable.width, shown) { placeable.place(0, 0) }
        },
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.fillMaxSize().padding(bottom = navigationBar)) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                EmojiBrowser("", recent, onPick, Modifier.weight(1f)) {
                    SearchTab(onSearch)
                }
            }
        }
    }
}

@Composable
private fun RowScope.SearchTab(onClick: () -> Unit) {
    Box(
        Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick)
            .semantics { contentDescription = "Search emojis" },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
