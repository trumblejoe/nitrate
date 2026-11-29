package dev.nitrate.tv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import androidx.compose.ui.graphics.luminance

/** Warm amber accent, like light through nitrate film, on near-black. */
val NitrateAmber = Color(0xFFE8A33D)
val NitrateBackground = Color(0xFF0B0D12)
val NitrateSurface = Color(0xFF161A22)

// Every role set (none left at the library's lavender defaults): chips and other selectable parts
// read them, chosen in amber tones, focused in cream, so chosen and focused never look alike.
private val NitrateColors = darkColorScheme(
    primary = NitrateAmber,
    onPrimary = Color(0xFF1E1404),
    primaryContainer = Color(0xFF5C3B0B),
    onPrimaryContainer = Color(0xFFFFDDB0),
    // A chosen chip's edge and its pressed fill.
    secondary = Color(0xFFF2C77E),
    onSecondary = Color(0xFF2A1A04),
    // A chosen chip's fill (the library shows it at 40%) and its words.
    secondaryContainer = Color(0xFF8A5A14),
    onSecondaryContainer = Color(0xFFFFDDB0),
    tertiary = Color(0xFF8FA6C8),
    onTertiary = Color(0xFF0E1726),
    inverseSurface = Color(0xFFECE6DC),
    inverseOnSurface = Color(0xFF161A22),
    inversePrimary = Color(0xFF7A4F12),
    borderVariant = Color(0xFF2A3040),
    surfaceTint = NitrateAmber,
    background = NitrateBackground,
    onBackground = Color(0xFFECE6DC),
    surface = NitrateSurface,
    onSurface = Color(0xFFECE6DC),
    surfaceVariant = Color(0xFF232836),
    onSurfaceVariant = Color(0xFFB9B2A6),
    border = Color(0xFF3A4152),
)

/** Amber on near-black, or the user's accent and true-black choices. */
@Composable
fun NitrateTheme(content: @Composable () -> Unit) {
    val prefs = dev.nitrate.tv.ui.components.LocalDisplayPrefs.current
    var scheme = NitrateColors
    prefs.accent.argb?.let { scheme = scheme.copy(primary = Color(it)) }
    if (prefs.trueBlack) scheme = scheme.copy(background = Color.Black, surface = Color(0xFF0E0E10), surfaceVariant = Color(0xFF1A1A1E))
    MaterialTheme(colorScheme = scheme) {
        // Text outside a tv Surface (most screens, and dialogs) would otherwise default to black.
        androidx.compose.runtime.CompositionLocalProvider(androidx.tv.material3.LocalContentColor provides scheme.onSurface, content = content)
    }
}

/**
 * The accent for words inside something focusable (a list item's value, a ✓): amber on the dark page,
 * dark amber once the item is focused and turns cream (amber on cream could hardly be read). It
 * follows the item's own content colour, which a focused TV surface makes dark.
 */
@Composable
fun accentText(): Color =
    if (androidx.tv.material3.LocalContentColor.current.luminance() < 0.4f) androidx.tv.material3.MaterialTheme.colorScheme.inversePrimary
    else androidx.tv.material3.MaterialTheme.colorScheme.primary
