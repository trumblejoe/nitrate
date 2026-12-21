package dev.nitrate.mobile.ui

import dev.nitrate.showviews.look.surfaceEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import dev.nitrate.core.look.DarkGlass

/** The title a dialog or sheet belongs to tints it (its artwork's colour): set by details pages; null elsewhere (plain dark glass). */
val LocalDialogTint = compositionLocalOf<Color?> { null }

/** Words on dark glass: the title's, and the softer body's. */
private val GlassTitle = Color(0xFFF4F1F8)
private val GlassBody = Color(0xFFCDC8D6)

/**
 * What's inside glass draws on it, not over it: Material's own surface colour (list rows, chips'
 * resting fill) is clear there, everything else as the app's dark theme has it. Glass is dark in
 * light mode too, so its words and controls always take the dark scheme's colours.
 */
@Composable
private fun OnGlass(content: @Composable () -> Unit) = AlwaysDark {
    val scheme = MaterialTheme.colorScheme
    MaterialTheme(colorScheme = scheme.copy(surface = Color.Transparent), typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) { content() }
}

/**
 * Dark glass (core `DarkGlass`), tinted with [LocalDialogTint] where there is one, with the theme's
 * edge (show-views `surfaceEdge`: Glass's light edge, Velvet's double line, Poster board's outline…),
 * in [shape].
 */
@Composable
fun Modifier.darkGlass(shape: Shape, solid: Boolean = false): Modifier {
    val tint = LocalDialogTint.current
    // The glass in the app theme's own colours.
    val tokens = LocalDisplayPrefs.current.appTheme.darkTokens
    val base = DarkGlass.plainFor(tokens)
    val pane = DarkGlass.tinted(tint?.toArgb()?.toLong()?.and(0xFFFFFFFFL), base).map { Color(it) }
    return this.clip(shape)
        // Over a page's words (a dialog), nothing shows through: sharp text behind would fight its own.
        .then(if (solid) Modifier.background(Color(base[2] or 0xFF000000), shape) else Modifier)
        .background(Brush.verticalGradient(pane), shape)
        .surfaceEdge(tokens, shape, DarkGlass.EDGE.map { Color(it) })
}

/** A dialog's or sheet's corners in the theme: a little rounder than its panels, none in the square themes. */
@Composable
fun glassCorner(): androidx.compose.ui.unit.Dp = (LocalDisplayPrefs.current.appTheme.tokens.cornerLarge * 7 / 6).dp

/**
 * Every dialog's frame (in place of Material's `AlertDialog`, the same slots): dark glass, tinted by
 * the title where there is one; the title in white, the words under it softer, the buttons at the end.
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun NitrateDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(usePlatformDefaultWidth = false),
) {
    // Our own width (Material's 280–560 dp, kept off the screen's edges), not the platform's: a
    // dialog window sized by the platform could flip between two widths on every frame when its
    // contents' width followed the window's (a list of switches), and never settle.
    BasicAlertDialog(onDismissRequest = onDismissRequest, modifier = modifier.padding(horizontal = 24.dp, vertical = 24.dp), properties = properties) {
        OnGlass {
        Column(Modifier.darkGlass(RoundedCornerShape(glassCorner()), solid = true).padding(24.dp)) {
            icon?.let {
                Box(Modifier.padding(bottom = 16.dp).align(Alignment.CenterHorizontally)) {
                    CompositionLocalProvider(LocalContentColor provides accentColor()) { it() }
                }
            }
            title?.let {
                Box(Modifier.padding(bottom = 16.dp)) {
                    CompositionLocalProvider(LocalContentColor provides GlassTitle) { ProvideTextStyle(glassTitleStyle()) { it() } }
                }
            }
            text?.let {
                Box(Modifier.weight(1f, fill = false).padding(bottom = 24.dp)) {
                    CompositionLocalProvider(LocalContentColor provides GlassBody) { ProvideTextStyle(MaterialTheme.typography.bodyMedium) { it() } }
                }
            }
            DialogButtons {
                dismissButton?.invoke()
                confirmButton()
            }
        }
        }
    }
}

/**
 * Every bottom sheet's frame (in place of Material's `ModalBottomSheet`): dark glass with rounded top
 * corners and its own grab handle, reaching down under the navigation bar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NitrateSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    /** Solid over pages (nothing behind shows through its words); see-through only over playing video. */
    solid: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0) },
    ) {
        Column(Modifier.fillMaxWidth().darkGlass(RoundedCornerShape(topStart = glassCorner(), topEnd = glassCorner()), solid = solid).windowInsetsPadding(BottomSheetDefaults.windowInsets)) {
            Box(
                Modifier.align(Alignment.CenterHorizontally).padding(vertical = 12.dp).size(width = 36.dp, height = 4.dp)
                    .background(Color.White.copy(alpha = 0.35f), RoundedCornerShape(2.dp)),
            )
            OnGlass { CompositionLocalProvider(LocalContentColor provides GlassTitle) { content() } }
        }
    }
}

/**
 * A dialog's buttons as Material lays them out: side by side at the end when they all fit at their
 * full width, else one under another, each whole (never a label squeezed into a narrow column).
 */
@Composable
private fun DialogButtons(content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(content, Modifier.fillMaxWidth()) { measurables, constraints ->
        val across = 8.dp.roundToPx()
        val down = 2.dp.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val wanted = measurables.sumOf { it.maxIntrinsicWidth(Int.MAX_VALUE) } + across * (measurables.size - 1).coerceAtLeast(0)
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else wanted
        val placeables = measurables.map { it.measure(loose) }
        if (wanted <= width) {
            val height = placeables.maxOfOrNull { it.height } ?: 0
            layout(width, height) {
                var x = width - (placeables.sumOf { it.width } + across * (placeables.size - 1).coerceAtLeast(0))
                placeables.forEach { it.placeRelative(x, (height - it.height) / 2); x += it.width + across }
            }
        } else {
            val height = placeables.sumOf { it.height } + down * (placeables.size - 1).coerceAtLeast(0)
            layout(width, height) {
                // Stacked, the main action goes on top and the dismissing one at the bottom (Material's
                // order); side by side, dismiss sits left of confirm.
                var y = 0
                placeables.asReversed().forEach { it.placeRelative(width - it.width, y); y += it.height + down }
            }
        }
    }
}

/**
 * A tab in a tab row: the chosen one in the accent, the rest muted, so which is open reads from the
 * words as well as the underline (Material's own default draws them all alike).
 */
@Composable
fun NitrateTab(selected: Boolean, onClick: () -> Unit, text: @Composable () -> Unit) =
    androidx.compose.material3.Tab(
        selected = selected,
        onClick = onClick,
        text = text,
        selectedContentColor = MaterialTheme.colorScheme.primary,
        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )

/**
 * Tabs inside a task (Live TV, Manage item, Server admin, the writing story, the row builder,
 * Customize's scopes, Add to a list): one look everywhere. Fixed and sharing the width when there
 * are three or fewer, scrolling beyond that (Material's guidance), always see-through over the page
 * or the glass, with the same indicator and line under them.
 */
@Composable
fun TaskTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, edge: androidx.compose.ui.unit.Dp = ScreenPadding) {
    val index = selected.coerceIn(0, (labels.size - 1).coerceAtLeast(0))
    val tabs: @Composable () -> Unit = {
        labels.forEachIndexed { i, label -> NitrateTab(i == index, onClick = { onSelect(i) }) { androidx.compose.material3.Text(label, maxLines = 1) } }
    }
    if (labels.size <= 3) androidx.compose.material3.PrimaryTabRow(selectedTabIndex = index, modifier = modifier, containerColor = androidx.compose.ui.graphics.Color.Transparent, tabs = tabs)
    else androidx.compose.material3.PrimaryScrollableTabRow(selectedTabIndex = index, modifier = modifier, containerColor = androidx.compose.ui.graphics.Color.Transparent, edgePadding = edge, tabs = tabs)
}

/** The one title style for dialogs and sheets, so every glass surface reads the same. */
@Composable
fun glassTitleStyle(): androidx.compose.ui.text.TextStyle =
    MaterialTheme.typography.titleLarge.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
