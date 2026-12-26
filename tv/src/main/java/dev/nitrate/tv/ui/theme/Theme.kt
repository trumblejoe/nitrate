package dev.nitrate.tv.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Shapes
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme
import dev.nitrate.core.look.AppTheme
import dev.nitrate.core.look.ThemeFont
import dev.nitrate.core.look.ThemeTokens

/**
 * The chosen theme's values (its dark tokens), for what Material's roles don't cover: focus marks,
 * edges, fades. The same local the shared views and the phone read (show-views `look/ThemeMarks`).
 */
val LocalThemeTokens = dev.nitrate.showviews.look.LocalThemeTokens

/** The colour of the frame or glow round whatever has focus. */
val ThemeTokens.focusColor: Color get() = Color(focus)

/**
 * The TV's Material colours from a theme. Every role is set (none left at the library's lavender
 * defaults): chosen parts take muted accent tones, focused ones the theme's ink, so chosen and
 * focused never look alike.
 */
private fun schemeOf(t: ThemeTokens, fixedAccent: Color?, trueBlack: Boolean): androidx.tv.material3.ColorScheme {
    val ground = if (trueBlack) Color.Black else Color(t.ground)
    val raised = if (trueBlack) Color(0xFF0E0E10) else Color(t.raised)
    val raisedHigh = if (trueBlack) Color(0xFF1A1A1E) else Color(t.raisedHigh)
    val ink = Color(t.ink)
    val accent = fixedAccent ?: Color(t.accent)
    val fills = t.focusMark == dev.nitrate.core.look.FocusMark.FILL || t.focusMark == dev.nitrate.core.look.FocusMark.JUMP
    // Words on the accent: the theme's own pairing, or dark or white on a colour the user fixed.
    val onAccent = when {
        fixedAccent == null -> Color(t.onAccent)
        fixedAccent.luminance() > 0.4f -> Color(0xFF111111)
        else -> Color.White
    }
    return darkColorScheme(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = lerp(ground, accent, 0.35f),
        onPrimaryContainer = lerp(ink, accent, 0.25f),
        // A chosen chip's edge and its pressed fill.
        secondary = lerp(accent, ink, 0.35f),
        onSecondary = onAccent,
        // A chosen chip's fill (the library shows it at 40%) and its words.
        secondaryContainer = lerp(ground, accent, 0.55f),
        onSecondaryContainer = lerp(ink, accent, 0.2f),
        tertiary = Color(t.inkMuted),
        onTertiary = ground,
        // Focused buttons and list items turn to the theme's ink, words on them to its ground; where
        // the theme's focus fills (Signal, Drench, Poster board), to the focus colour.
        inverseSurface = if (fills) Color(t.focus) else ink,
        inverseOnSurface = if (fills) Color(t.onAccent) else raised,
        // The accent where it sits on ink (a focused list item's value).
        inversePrimary = lerp(accent, Color.Black, 0.55f),
        borderVariant = lerp(raised, Color(t.line), 0.6f),
        surfaceTint = accent,
        background = ground,
        onBackground = ink,
        surface = raised,
        onSurface = ink,
        surfaceVariant = raisedHigh,
        onSurfaceVariant = Color(t.inkMuted),
        border = Color(t.line),
    )
}

/** A variable font file as a family: one face per weight, each set on the file's weight axis. */
private fun variable(res: Int) = FontFamily(
    listOf(300, 400, 500, 600, 700, 800, 900).map { w ->
        androidx.compose.ui.text.font.Font(res, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
    },
)

private val Inter by lazy { variable(dev.nitrate.tv.R.font.inter) }
private val Fraunces by lazy { variable(dev.nitrate.tv.R.font.fraunces) }
private val PlexSans by lazy { variable(dev.nitrate.tv.R.font.plex_sans) }
private val Nunito by lazy { variable(dev.nitrate.tv.R.font.nunito) }
private val SpaceGrotesk by lazy { variable(dev.nitrate.tv.R.font.space_grotesk) }
private val Newsreader by lazy { variable(dev.nitrate.tv.R.font.newsreader) }
private val Manrope by lazy { variable(dev.nitrate.tv.R.font.manrope) }
private val Archivo by lazy { variable(dev.nitrate.tv.R.font.archivo) }
private val Cormorant by lazy { variable(dev.nitrate.tv.R.font.cormorant) }
private val Jost by lazy { variable(dev.nitrate.tv.R.font.jost) }
private val WorkSans by lazy { variable(dev.nitrate.tv.R.font.work_sans) }

/** Anton has one weight: every weight asks for that file, so nothing is drawn with a fake bold. */
private val Anton by lazy {
    FontFamily(listOf(400, 500, 600, 700, 800, 900).map { w -> androidx.compose.ui.text.font.Font(dev.nitrate.tv.R.font.anton, FontWeight(w)) })
}
private val PlexMono by lazy {
    FontFamily(
        androidx.compose.ui.text.font.Font(dev.nitrate.tv.R.font.plex_mono_regular, FontWeight.Normal),
        androidx.compose.ui.text.font.Font(dev.nitrate.tv.R.font.plex_mono_medium, FontWeight.Medium),
        androidx.compose.ui.text.font.Font(dev.nitrate.tv.R.font.plex_mono_semibold, FontWeight.SemiBold),
        androidx.compose.ui.text.font.Font(dev.nitrate.tv.R.font.plex_mono_semibold, FontWeight.Bold),
    )
}

/** A theme typeface, from the fonts bundled with the app. */
private fun ThemeFont.family(): FontFamily = when (this) {
    ThemeFont.INTER -> Inter
    ThemeFont.FRAUNCES -> Fraunces
    ThemeFont.PLEX_SANS -> PlexSans
    ThemeFont.PLEX_MONO -> PlexMono
    ThemeFont.NUNITO -> Nunito
    ThemeFont.SPACE_GROTESK -> SpaceGrotesk
    ThemeFont.NEWSREADER -> Newsreader
    ThemeFont.MANROPE -> Manrope
    ThemeFont.ARCHIVO -> Archivo
    ThemeFont.CORMORANT -> Cormorant
    ThemeFont.JOST -> Jost
    ThemeFont.ANTON -> Anton
    ThemeFont.WORK_SANS -> WorkSans
}

private fun typographyOf(t: ThemeTokens): Typography {
    val base = Typography()
    val title = t.titleFont.family()
    val body = t.bodyFont.family()
    val label = t.labelFont.family()
    fun TextStyle.with(f: FontFamily) = copy(fontFamily = f)
    return base.copy(
        displayLarge = base.displayLarge.with(title), displayMedium = base.displayMedium.with(title), displaySmall = base.displaySmall.with(title),
        headlineLarge = base.headlineLarge.with(title), headlineMedium = base.headlineMedium.with(title), headlineSmall = base.headlineSmall.with(title),
        titleLarge = base.titleLarge.with(body), titleMedium = base.titleMedium.with(body), titleSmall = base.titleSmall.with(body),
        bodyLarge = base.bodyLarge.with(body), bodyMedium = base.bodyMedium.with(body), bodySmall = base.bodySmall.with(body),
        labelLarge = base.labelLarge.with(label), labelMedium = base.labelMedium.with(label), labelSmall = base.labelSmall.with(label),
    )
}

private fun shapesOf(t: ThemeTokens) = Shapes(
    extraSmall = RoundedCornerShape(t.cornerSmall.dp / 2),
    small = RoundedCornerShape(t.cornerSmall.dp),
    medium = RoundedCornerShape(t.cornerMedium.dp),
    large = RoundedCornerShape(t.cornerLarge.dp),
    extraLarge = RoundedCornerShape(t.cornerLarge.dp * 4 / 3),
)

/**
 * The chosen theme (Display → Theme), with the user's accent and true-black choices over it. The TV
 * is always dark: a light theme (Paper) shows its dark twin.
 */
@Composable
fun NitrateTheme(content: @Composable () -> Unit) {
    val prefs = dev.nitrate.tv.ui.components.LocalDisplayPrefs.current
    // Drench follows the title in front (show-views `look/Drenching`); the first theme holds the state.
    val drench = dev.nitrate.showviews.look.LocalDrench.current ?: androidx.compose.runtime.remember { dev.nitrate.showviews.look.DrenchState() }
    val tokens = dev.nitrate.showviews.look.rememberDrenched(prefs.appTheme, prefs.appTheme.darkTokens, drench)
    val scheme = schemeOf(tokens, prefs.accent.argb?.let { Color(it) }, prefs.trueBlack)
    MaterialTheme(colorScheme = scheme, shapes = shapesOf(tokens), typography = typographyOf(tokens)) {
        // Text outside a tv Surface (most screens, and dialogs) would otherwise default to black.
        CompositionLocalProvider(
            androidx.tv.material3.LocalContentColor provides scheme.onSurface,
            LocalThemeTokens provides tokens,
            dev.nitrate.showviews.look.LocalDrench provides drench,
            content = content,
        )
    }
}

/**
 * A switch in the theme's colours. tv-material's own takes its colours from a copy cached on the
 * first colour scheme, so a changed theme, accent or True black would never reach it: every TV
 * switch is this one.
 */
@Composable
fun ThemedSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier, enabled: Boolean = true) {
    val c = MaterialTheme.colorScheme
    val off = 0.38f
    androidx.tv.material3.Switch(
        checked = checked, onCheckedChange = onCheckedChange, modifier = modifier, enabled = enabled,
        colors = androidx.tv.material3.SwitchDefaults.colors(
            checkedThumbColor = c.onPrimary, checkedTrackColor = c.primary, checkedBorderColor = c.primary, checkedIconColor = c.primary,
            uncheckedThumbColor = c.onSurfaceVariant, uncheckedTrackColor = c.surfaceVariant, uncheckedBorderColor = c.border, uncheckedIconColor = c.surfaceVariant,
            disabledCheckedThumbColor = c.surface, disabledCheckedTrackColor = c.onSurface.copy(alpha = off),
            disabledCheckedBorderColor = Color.Transparent, disabledCheckedIconColor = c.onSurface.copy(alpha = off),
            disabledUncheckedThumbColor = c.onSurface.copy(alpha = off), disabledUncheckedTrackColor = c.surfaceVariant.copy(alpha = off),
            disabledUncheckedBorderColor = c.onSurface.copy(alpha = 0.12f), disabledUncheckedIconColor = c.surfaceVariant.copy(alpha = off),
        ),
    )
}

/** A checkbox in the theme's colours, for the same reason as [ThemedSwitch]. */
@Composable
fun ThemedCheckbox(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier) {
    val c = MaterialTheme.colorScheme
    androidx.tv.material3.Checkbox(
        checked = checked, onCheckedChange = onCheckedChange, modifier = modifier,
        colors = androidx.tv.material3.CheckboxDefaults.colors(
            checkedColor = c.primary, uncheckedColor = c.onSurfaceVariant, checkmarkColor = c.onPrimary,
            disabledCheckedColor = c.onSurface.copy(alpha = 0.38f), disabledUncheckedColor = c.onSurface.copy(alpha = 0.38f),
            disabledIndeterminateColor = c.onSurface.copy(alpha = 0.38f),
        ),
    )
}

/**
 * The accent for words inside something focusable (a list item's value, a ✓): the accent on the dark
 * page, its dark shade once the item is focused and turns to the theme's ink (accent on ink could
 * hardly be read). It follows the item's own content colour, which a focused TV surface makes dark.
 */
@Composable
fun accentText(): Color =
    if (androidx.tv.material3.LocalContentColor.current.luminance() < 0.4f) MaterialTheme.colorScheme.inversePrimary
    else MaterialTheme.colorScheme.primary

/**
 * Red for words inside something focusable (a track that goes, a failed task): the theme's on the dark
 * page, a dark red once the item is focused and turns bright (the page's pale red vanished on it).
 */
@Composable
fun errorText(): Color =
    if (androidx.tv.material3.LocalContentColor.current.luminance() < 0.4f) Color(0xFFB3261E) else MaterialTheme.colorScheme.error

/**
 * A shade or fade over artwork (the menu over the page, a caption's shade), in the theme's dark ground
 * rather than plain black: show-views `OnArt`. Words over it stay white.
 */
@Composable
fun scrim(alpha: Float = 1f): Color = dev.nitrate.showviews.look.OnArt.scrim(LocalThemeTokens.current, alpha)

/**
 * A pill (chips, menu stops, small buttons): fully round in the round themes (Glass, Signal, Soft),
 * the theme's small corner in the others, square in Editorial, Archive and Poster board.
 */
@Composable
fun pillShape(): androidx.compose.ui.graphics.Shape {
    val corner = LocalThemeTokens.current.cornerSmall
    return if (corner >= 8) RoundedCornerShape(50) else RoundedCornerShape(corner.dp)
}

/** A theme's name on screen. */
fun themeName(theme: AppTheme): Int = when (theme) {
    AppTheme.GLASS -> dev.nitrate.tv.R.string.theme_glass
    AppTheme.MARQUEE -> dev.nitrate.tv.R.string.theme_marquee
    AppTheme.EDITORIAL -> dev.nitrate.tv.R.string.theme_editorial
    AppTheme.PAPER -> dev.nitrate.tv.R.string.theme_paper
    AppTheme.SIGNAL -> dev.nitrate.tv.R.string.theme_signal
    AppTheme.DRENCH -> dev.nitrate.tv.R.string.theme_drench
    AppTheme.VELVET -> dev.nitrate.tv.R.string.theme_velvet
    AppTheme.ARCHIVE -> dev.nitrate.tv.R.string.theme_archive
    AppTheme.POSTER_BOARD -> dev.nitrate.tv.R.string.theme_poster_board
    AppTheme.SOFT -> dev.nitrate.tv.R.string.theme_soft
}

/** A theme in the picker: its accent on its own ground, edged with its line, so black-and-white Editorial shows too. */
@Composable
fun ThemeSwatch(theme: AppTheme) {
    val t = theme.darkTokens
    androidx.compose.foundation.layout.Box(
        androidx.compose.ui.Modifier.size(16.dp)
            .background(Color(t.ground), androidx.compose.foundation.shape.CircleShape)
            .border(1.dp, Color(t.line), androidx.compose.foundation.shape.CircleShape),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.size(8.dp).background(Color(t.accent), androidx.compose.foundation.shape.CircleShape))
    }
}
