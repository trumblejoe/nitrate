package dev.nitrate.tv.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ButtonBorder
import androidx.tv.material3.ButtonColors
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ButtonGlow
import androidx.tv.material3.ButtonScale
import androidx.tv.material3.ButtonShape
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButtonDefaults

/*
 * The TV's buttons in the theme's shape. androidx.tv's own buttons are always fully round; these are the
 * same buttons (same parameters and defaults) with the theme's pill (`pillShape`): round in Glass, Signal
 * and Soft, the small corner in the others, square in Editorial, Archive and Poster board. Screens import
 * these instead of androidx.tv.material3's, so every button follows the theme without passing a shape.
 */

@Composable
fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    scale: ButtonScale = ButtonDefaults.scale(),
    glow: ButtonGlow = ButtonDefaults.glow(),
    shape: ButtonShape = ButtonDefaults.shape(pillShape()),
    colors: ButtonColors = ButtonDefaults.colors(),
    tonalElevation: Dp = 0.dp,
    border: ButtonBorder = ButtonDefaults.border(),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) = androidx.tv.material3.Button(
    onClick = onClick, modifier = modifier, onLongClick = onLongClick, enabled = enabled, scale = scale, glow = glow,
    shape = shape, colors = colors, tonalElevation = tonalElevation, border = border, contentPadding = contentPadding,
    interactionSource = interactionSource, content = content,
)

@Composable
fun OutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    scale: ButtonScale = OutlinedButtonDefaults.scale(),
    glow: ButtonGlow = OutlinedButtonDefaults.glow(),
    shape: ButtonShape = OutlinedButtonDefaults.shape(pillShape()),
    colors: ButtonColors = OutlinedButtonDefaults.colors(),
    tonalElevation: Dp = 0.dp,
    border: ButtonBorder = themedOutline(),
    contentPadding: PaddingValues = OutlinedButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) = androidx.tv.material3.OutlinedButton(
    onClick = onClick, modifier = modifier, onLongClick = onLongClick, enabled = enabled, scale = scale, glow = glow,
    shape = shape, colors = colors, tonalElevation = tonalElevation, border = border, contentPadding = contentPadding,
    interactionSource = interactionSource, content = content,
)

/** An outlined icon button (TV `RoundAction`): round in the round themes, the theme's small corner otherwise. */
@Composable
fun themedIconShape(): ButtonShape = androidx.tv.material3.OutlinedIconButtonDefaults.shape(pillShape())

/** An outlined icon button's edge in the same shape. */
@Composable
fun themedIconOutline(): ButtonBorder = themedOutline(icon = true)

/**
 * The edge of a dark-glass button standing on artwork (a details page's bar): a faint hairline at rest, so the
 * row reads as one set of buttons rather than a string of coloured rings, and the theme's own edge once focused.
 * Themes whose buttons are always outlined (Poster board) keep their line.
 */
@Composable
fun glassEdge(icon: Boolean = false): ButtonBorder {
    val tokens = LocalThemeTokens.current
    if (dev.nitrate.showviews.look.cardMark(tokens).restFrameWidth > 0.dp) return themedOutline(icon)
    val shape = pillShape()
    val rest = Border(BorderStroke(1.dp, androidx.compose.ui.graphics.Color.White.copy(alpha = 0.16f)), shape = shape)
    val focused = Border(BorderStroke(2.dp, MaterialTheme.colorScheme.onSurface), shape = shape)
    if (icon) return androidx.tv.material3.OutlinedIconButtonDefaults.border(
        border = rest, focusedBorder = focused, pressedBorder = focused,
        disabledBorder = rest, focusedDisabledBorder = rest,
    )
    return OutlinedButtonDefaults.border(border = rest, focusedBorder = focused, pressedBorder = focused, disabledBorder = rest, focusedDisabledBorder = rest)
}

/** An outlined button's edge, drawn in the theme's pill (the library's own default is always round). */
@Composable
internal fun themedOutline(icon: Boolean = false): ButtonBorder {
    val shape = pillShape()
    val scheme = MaterialTheme.colorScheme
    val rest = Border(BorderStroke(2.dp, scheme.border), shape = shape)
    val focused = Border(BorderStroke(2.dp, scheme.onSurface), shape = shape)
    if (icon) return androidx.tv.material3.OutlinedIconButtonDefaults.border(
        border = rest, focusedBorder = focused, pressedBorder = focused,
        disabledBorder = Border(BorderStroke(2.dp, scheme.border.copy(alpha = 0.4f)), shape = shape), focusedDisabledBorder = rest,
    )
    return OutlinedButtonDefaults.border(
        border = rest,
        focusedBorder = focused,
        pressedBorder = focused,
        disabledBorder = Border(BorderStroke(2.dp, scheme.border.copy(alpha = 0.4f)), shape = shape),
        focusedDisabledBorder = rest,
    )
}
