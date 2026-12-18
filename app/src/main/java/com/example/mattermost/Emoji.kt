package com.example.mattermost

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.Role
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import android.content.res.AssetManager
import android.graphics.drawable.Animatable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.role
import kotlin.math.roundToInt
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal data class SystemEmoji(val names: List<String>, val glyph: String, val category: String) {
    val name: String get() = names.first()
}

internal data class CustomEmoji(val id: String, val name: String)

/** Mattermost's emojis, from `assets/emoji.tsv` (see `dev/make-emoji-table.py`). */
internal class EmojiTable(val entries: List<SystemEmoji>) {
    val glyphs: Map<String, String> = entries.flatMap { entry -> entry.names.map { it to entry.glyph } }.toMap()
    // The picker leaves out skin tone variants.
    val pickable: List<SystemEmoji> = entries.filter { it.category.isNotEmpty() }

    companion object {
        fun load(assets: AssetManager): EmojiTable = assets.open("emoji.tsv").bufferedReader().useLines { lines ->
            EmojiTable(lines.mapNotNull { line ->
                val (category, points, names) = line.split('\t').takeIf { it.size == 3 } ?: return@mapNotNull null
                val glyph = points.split('-').joinToString("") { String(Character.toChars(it.toInt(16))) }
                SystemEmoji(names.split(' '), glyph, category)
            }.toList())
        }
    }
}

/** The emojis messages can use: Mattermost's own and the server's custom ones. */
internal data class Emojis(
    val table: EmojiTable? = null,
    val custom: Map<String, CustomEmoji> = emptyMap(),
    // A still picture, or an animation of its own for each place that shows it.
    val image: suspend (CustomEmoji) -> Drawable? = { null },
) {
    fun glyph(name: String): String? = table?.glyphs?.get(name)
}

internal val LocalEmojis = compositionLocalOf { Emojis() }

private val emojiCode = Regex(":([a-z0-9_+-]+):")

/** [text] with Mattermost's emoji shortcodes replaced by their glyphs. */
internal fun Emojis.replaceCodes(text: String): String = emojiCode.replace(text) { glyph(it.groupValues[1]) ?: it.value }

internal val emojiCategories = listOf(
    "smileys-emotion" to "Smileys & emotion",
    "people-body" to "People & body",
    "animals-nature" to "Animals & nature",
    "food-drink" to "Food & drink",
    "travel-places" to "Travel & places",
    "activities" to "Activities",
    "objects" to "Objects",
    "symbols" to "Symbols",
    "flags" to "Flags",
)

/** The emoji that stands for each category in the picker's tabs. */
private val categoryIcons = mapOf(
    "smileys-emotion" to "grinning",
    "people-body" to "wave",
    "animals-nature" to "bear",
    "food-drink" to "hamburger",
    "travel-places" to "car",
    "activities" to "soccer",
    "objects" to "bulb",
    "symbols" to "symbols",
    "flags" to "checkered_flag",
)

/** A custom emoji's image, or its `:name:` until the image loads or if it can't. */
@Composable
internal fun CustomEmojiImage(emoji: CustomEmoji, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    val load = LocalEmojis.current.image
    var image by remember(emoji.id) { mutableStateOf<Drawable?>(null) }
    LaunchedEffect(emoji.id) { image = load(emoji) }
    val name = ":${emoji.name}:"
    when (val loaded = image) {
        null -> Text(name, modifier)
        is BitmapDrawable -> Image(loaded.bitmap.asImageBitmap(), name, modifier.size(size))
        else -> AnimatedPicture(loaded, name, modifier.size(size))
    }
}

/** Plays an animated [drawable], scaled to fit. */
@Composable
private fun AnimatedPicture(drawable: Drawable, description: String, modifier: Modifier) {
    var frame by remember(drawable) { mutableIntStateOf(0) }
    DisposableEffect(drawable) {
        val handler = Handler(Looper.getMainLooper())
        drawable.callback = object : Drawable.Callback {
            override fun invalidateDrawable(who: Drawable) { frame++ }
            override fun scheduleDrawable(who: Drawable, what: Runnable, at: Long) { handler.postAtTime(what, who, at) }
            override fun unscheduleDrawable(who: Drawable, what: Runnable) { handler.removeCallbacks(what, who) }
        }
        (drawable as? Animatable)?.start()
        onDispose {
            (drawable as? Animatable)?.stop()
            drawable.callback = null
        }
    }
    Canvas(modifier.semantics {
        contentDescription = description
        role = Role.Image
    }) {
        // Reading it draws again for each new frame.
        @Suppress("UNUSED_EXPRESSION") frame
        val scale = minOf(size.width / drawable.intrinsicWidth, size.height / drawable.intrinsicHeight)
        val width = (drawable.intrinsicWidth * scale).roundToInt()
        val height = (drawable.intrinsicHeight * scale).roundToInt()
        val left = (size.width.roundToInt() - width) / 2
        val top = (size.height.roundToInt() - height) / 2
        drawable.setBounds(left, top, left + width, top + height)
        drawIntoCanvas { drawable.draw(it.nativeCanvas) }
    }
}

/** An emoji by name: its glyph, a custom emoji's image, or `:name:` when the server doesn't know it. */
@Composable
internal fun EmojiGlyph(name: String, size: Dp = 22.dp) {
    val emojis = LocalEmojis.current
    val glyph = emojis.glyph(name)
    val custom = emojis.custom[name]
    when {
        glyph != null -> Text(glyph)
        custom != null -> CustomEmojiImage(custom, size)
        else -> Text(":$name:")
    }
}

/** Up to [limit] emoji names for the composer: recent ones and names starting with [prefix] first. */
internal fun emojiSuggestions(prefix: String, recent: List<String>, emojis: Emojis, limit: Int = 8): List<String> {
    val table = emojis.table ?: return emptyList()
    val names = table.pickable.flatMap { it.names } + emojis.custom.keys
    val matches = names.filter { prefix in it }.distinct()
    return matches.sortedWith(compareBy<String>({ !it.startsWith(prefix) }, { it !in recent }, { recent.indexOf(it) }, { it.length }))
        .take(limit)
}

private sealed interface PickerItem {
    /** A section's heading; [icon] is the name of the emoji its tab shows. */
    data class Header(val label: String, val icon: String) : PickerItem
    data class Choice(val name: String, val section: String) : PickerItem
}

/**
 * Picks an emoji by name: recent ones first, then custom ones, then Mattermost's by category. Tabs along the bottom
 * jump to each section and show which one is in view.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EmojiPicker(recent: List<String>, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val emojis = LocalEmojis.current
    var query by remember { mutableStateOf("") }
    val items = remember(query, recent, emojis.table, emojis.custom) { pickerItems(query.trim(), recent, emojis) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        // The same size whatever it shows, like the reactions sheet: the grid fills what the search field and the
        // tabs leave.
        val statusBar = WindowInsets.statusBars.getTop(LocalDensity.current)
        Column(Modifier.fillMaxWidth().sheetHeight(statusBar)) {
            TextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Find an emoji") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                singleLine = true,
                shape = CircleShape,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            if (emojis.table == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
            else if (items.isEmpty()) Text("No matching emojis.", Modifier.padding(16.dp))
            val grid = rememberLazyGridState()
            val shown = rememberUpdatedState(items)
            val choose = rememberUpdatedState(onPick)
            val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textAlign = android.graphics.Paint.Align.CENTER } }
            val glyphSize = MaterialTheme.typography.headlineSmall.fontSize
            val scope = rememberCoroutineScope()
            val sections = remember(items) {
                items.withIndex().mapNotNull { (index, item) -> (item as? PickerItem.Header)?.let { index to it } }
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(48.dp),
                state = grid,
                modifier = Modifier.fillMaxWidth().weight(1f).touchStopsScroll(grid).pointerInput(grid) {
                    detectTapGestures { at ->
                        val hit = grid.layoutInfo.visibleItemsInfo.firstOrNull {
                            at.x >= it.offset.x && at.x < it.offset.x + it.size.width &&
                                at.y >= it.offset.y && at.y < it.offset.y + it.size.height
                        }
                        (shown.value.getOrNull(hit?.index ?: -1) as? PickerItem.Choice)?.let { choice ->
                            if (emojis.glyph(choice.name) != null) choose.value(choice.name)
                        }
                    }
                },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                items(
                    items,
                    key = { item -> if (item is PickerItem.Choice) "${item.section}:${item.name}" else (item as PickerItem.Header).label },
                    span = { item -> GridItemSpan(if (item is PickerItem.Header) maxLineSpan else 1) },
                ) { item ->
                    when (item) {
                        is PickerItem.Header -> Text(
                            item.label,
                            Modifier.padding(start = 4.dp, top = 12.dp, bottom = 4.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelLarge,
                        )
                        is PickerItem.Choice -> {
                            val glyph = emojis.glyph(item.name)
                            val pick = { onPick(item.name) }
                            if (glyph != null) Spacer(
                                // Drawn straight onto the canvas instead of as a Text of its own, and tapped through
                                // the grid below instead of a click handler of its own: a fling brings in many
                                // of these a frame, and anything more made scrolling it hitch on a phone.
                                Modifier.size(48.dp)
                                    .semantics {
                                        contentDescription = ":${item.name}:"
                                        onClick { pick(); true }
                                    }
                                    .drawBehind {
                                        paint.textSize = glyphSize.toPx()
                                        val metrics = paint.fontMetrics
                                        drawIntoCanvas {
                                            it.nativeCanvas.drawText(glyph, size.width / 2f,
                                                size.height / 2f - (metrics.ascent + metrics.descent) / 2f, paint)
                                        }
                                    },
                            ) else Box(
                                Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = pick)
                                    .semantics { contentDescription = ":${item.name}:" },
                                contentAlignment = Alignment.Center,
                            ) {
                                ProvideTextStyle(MaterialTheme.typography.headlineSmall) { EmojiGlyph(item.name, 30.dp) }
                            }
                        }
                    }
                }
            }
            if (sections.size > 1) {
                // The section whose heading was last scrolled past.
                val current by remember(sections) {
                    derivedStateOf { sections.lastOrNull { it.first <= grid.firstVisibleItemIndex }?.first ?: sections.first().first }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp).selectableGroup()) {
                    sections.forEach { (index, header) ->
                        val selected = index == current
                        Box(
                            Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(8.dp))
                                .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                                .selectable(selected, role = Role.Tab) { scope.launch { grid.scrollToItem(index) } }
                                .semantics { contentDescription = header.label },
                            contentAlignment = Alignment.Center,
                        ) {
                            ProvideTextStyle(MaterialTheme.typography.titleMedium) { EmojiGlyph(header.icon, 22.dp) }
                        }
                    }
                }
            }
        }
    }
}

private fun pickerItems(query: String, recent: List<String>, emojis: Emojis): List<PickerItem> {
    val table = emojis.table ?: return emptyList()
    if (query.isNotEmpty()) {
        val term = query.removePrefix(":").removeSuffix(":").lowercase()
        val names = table.pickable.mapNotNull { entry -> entry.names.firstOrNull { term in it }?.let { entry.name to it } } +
            emojis.custom.keys.filter { term in it }.map { it to it }
        // Names that start with the search term come first.
        return names.sortedBy { (_, matched) -> if (matched.startsWith(term)) 0 else 1 }
            .map { PickerItem.Choice(it.first, "search") }
    }
    val items = mutableListOf<PickerItem>()
    val known = recent.filter { it in table.glyphs || it in emojis.custom }
    if (known.isNotEmpty()) {
        items += PickerItem.Header("Recently used", "clock3")
        items += known.map { PickerItem.Choice(it, "recent") }
    }
    if (emojis.custom.isNotEmpty()) {
        val custom = emojis.custom.keys.sorted()
        items += PickerItem.Header("Custom", custom.first())
        items += custom.map { PickerItem.Choice(it, "custom") }
    }
    val byCategory = table.pickable.groupBy { it.category }
    for ((category, label) in emojiCategories) {
        val entries = byCategory[category].orEmpty()
        if (entries.isEmpty()) continue
        items += PickerItem.Header(label, categoryIcons.getValue(category))
        items += entries.map { PickerItem.Choice(it.name, category) }
    }
    return items
}
