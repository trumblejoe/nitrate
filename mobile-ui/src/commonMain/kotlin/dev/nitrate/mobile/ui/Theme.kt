package dev.nitrate.mobile.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.anton
import dev.nitrate.mobile.ui.res.archivo
import dev.nitrate.mobile.ui.res.cormorant
import dev.nitrate.mobile.ui.res.fraunces
import dev.nitrate.mobile.ui.res.inter
import dev.nitrate.mobile.ui.res.jost
import dev.nitrate.mobile.ui.res.manrope
import dev.nitrate.mobile.ui.res.newsreader
import dev.nitrate.mobile.ui.res.nunito
import dev.nitrate.mobile.ui.res.space_grotesk
import dev.nitrate.mobile.ui.res.work_sans
import dev.nitrate.mobile.ui.res.plex_mono_medium
import dev.nitrate.mobile.ui.res.plex_mono_regular
import dev.nitrate.mobile.ui.res.plex_mono_semibold
import dev.nitrate.mobile.ui.res.plex_sans

/** The base dark and light colours; the chosen theme (core `look/AppTheme`) replaces most of them. */
private val Dark = darkColorScheme(
    primary = Color(0xFFE8A33D),
    onPrimary = Color(0xFF1E1404),
    primaryContainer = Color(0xFF4A3410),
    onPrimaryContainer = Color(0xFFFFDDB0),
    secondary = Color(0xFF8FA6C8),
    secondaryContainer = Color(0xFF3A3020),
    onSecondaryContainer = Color(0xFFFFDDB0),
    tertiary = Color(0xFF8FA6C8),
    background = Color(0xFF0B0D12),
    onBackground = Color(0xFFECE6DC),
    surface = Color(0xFF0B0D12),
    onSurface = Color(0xFFECE6DC),
    surfaceVariant = Color(0xFF232836),
    onSurfaceVariant = Color(0xFFB9B2A6),
    surfaceContainerLowest = Color(0xFF080A0E),
    surfaceContainerLow = Color(0xFF12151C),
    surfaceContainer = Color(0xFF161A22),
    surfaceContainerHigh = Color(0xFF1D222C),
    // An off switch's track, and other raised parts: a step lighter, so they read on the dark glass.
    surfaceContainerHighest = Color(0xFF2B3141),
    // Material's split: outline for edges that must be seen (an off switch's thumb, outlined buttons,
    // fields), outlineVariant for quiet dividers.
    outline = Color(0xFF7D8598),
    outlineVariant = Color(0xFF3A4152),
    // Snackbars: dark, as the rest of the app, never Material's light lavender.
    inverseSurface = Color(0xFF2B3141),
    inverseOnSurface = Color(0xFFECE6DC),
    inversePrimary = Color(0xFFE8A33D),
)

private val Light = lightColorScheme(
    primary = Color(0xFF8A5300),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDDB0),
    onPrimaryContainer = Color(0xFF2C1700),
    secondary = Color(0xFF4F6280),
    secondaryContainer = Color(0xFFF3E1C4),
    onSecondaryContainer = Color(0xFF2C1700),
    tertiary = Color(0xFF4F6280),
    background = Color(0xFFFAF8F4),
    onBackground = Color(0xFF1B1A17),
    surface = Color(0xFFFAF8F4),
    onSurface = Color(0xFF1B1A17),
    surfaceVariant = Color(0xFFEDE6DA),
    onSurfaceVariant = Color(0xFF5D574D),
    surfaceContainer = Color(0xFFF1ECE4),
    surfaceContainerHigh = Color(0xFFEBE5DC),
    surfaceContainerHighest = Color(0xFFE3DCD1),
    outline = Color(0xFF8C8478),
    outlineVariant = Color(0xFFCFC6B8),
    inverseSurface = Color(0xFF2C2A26),
    inverseOnSurface = Color(0xFFF5F0E8),
    inversePrimary = Color(0xFFE8A33D),
)

/**
 * Light or dark for the whole app: null follows the system (phones and tablets), true is always
 * dark (the desktop, as video apps on a PC are: artwork reads best on dark, and a bright page glares
 * in a dim room), false always light (tests of the light look).
 */
val LocalForcedDark = androidx.compose.runtime.staticCompositionLocalOf<Boolean?> { null }

/**
 * Follows the system's light/dark setting (unless [LocalForcedDark] says), with the user's accent and
 * true-black choices. A light theme (Paper) is light wherever it's chosen, phones in dark mode and
 * the desktop too: choosing it is choosing light. Pages drawn over artwork stay dark ([AlwaysDark]).
 */
@Composable
fun NitrateTheme(content: @Composable () -> Unit) = NitrateTheme(
    dark = if (LocalDisplayPrefs.current.appTheme.tokens.light) false else LocalForcedDark.current ?: isSystemInDarkTheme(),
    content = content,
)

/**
 * Dark whatever the system says: pages drawn over artwork (details), whose words sit on the
 * picture and its dark fade, as video apps keep them. A light theme shows its dark twin here.
 */
@Composable
fun AlwaysDark(content: @Composable () -> Unit) = NitrateTheme(dark = true, content = content)

/**
 * The chosen theme's dark colours (Display → Theme). Phones in light mode keep the light page and
 * take only the theme's accent (its light shade) and shapes.
 */
private fun darkSchemeOf(t: dev.nitrate.core.look.ThemeTokens) = Dark.copy(
    primary = Color(t.accent),
    onPrimary = Color(t.onAccent),
    primaryContainer = androidx.compose.ui.graphics.lerp(Color(t.ground), Color(t.accent), 0.3f),
    onPrimaryContainer = Color(t.ink),
    secondaryContainer = androidx.compose.ui.graphics.lerp(Color(t.ground), Color(t.accent), 0.28f),
    onSecondaryContainer = Color(t.ink),
    inversePrimary = Color(t.accent),
    background = Color(t.ground),
    onBackground = Color(t.ink),
    surface = Color(t.ground),
    onSurface = Color(t.ink),
    surfaceVariant = Color(t.raisedHigh),
    onSurfaceVariant = Color(t.inkMuted),
    surfaceContainerLowest = androidx.compose.ui.graphics.lerp(Color(t.ground), Color.Black, 0.3f),
    surfaceContainerLow = androidx.compose.ui.graphics.lerp(Color(t.ground), Color(t.raised), 0.5f),
    surfaceContainer = Color(t.raised),
    surfaceContainerHigh = androidx.compose.ui.graphics.lerp(Color(t.raised), Color(t.raisedHigh), 0.6f),
    surfaceContainerHighest = Color(t.raisedHigh),
    outline = androidx.compose.ui.graphics.lerp(Color(t.line), Color(t.inkMuted), 0.5f),
    outlineVariant = Color(t.line),
    inverseSurface = Color(t.raisedHigh),
    inverseOnSurface = Color(t.ink),
)

/**
 * The light page: a dark theme keeps the base light colours and takes only its light accent; a light
 * theme (Paper) is drawn in its own colours throughout.
 */
private fun lightSchemeOf(t: dev.nitrate.core.look.ThemeTokens) = if (!t.light) {
    Light.copy(primary = Color(t.lightAccent), inversePrimary = Color(t.accent))
} else {
    Light.copy(
        primary = Color(t.accent),
        onPrimary = Color(t.onAccent),
        primaryContainer = androidx.compose.ui.graphics.lerp(Color(t.ground), Color(t.accent), 0.14f),
        onPrimaryContainer = Color(t.ink),
        secondary = Color(t.inkMuted),
        secondaryContainer = androidx.compose.ui.graphics.lerp(Color(t.ground), Color(t.accent), 0.14f),
        onSecondaryContainer = Color(t.ink),
        tertiary = Color(t.inkMuted),
        background = Color(t.ground),
        onBackground = Color(t.ink),
        surface = Color(t.ground),
        onSurface = Color(t.ink),
        surfaceVariant = Color(t.raisedHigh),
        onSurfaceVariant = Color(t.inkMuted),
        surfaceContainerLowest = Color(t.raised),
        surfaceContainerLow = androidx.compose.ui.graphics.lerp(Color(t.ground), Color(t.raised), 0.5f),
        surfaceContainer = Color(t.raised),
        surfaceContainerHigh = androidx.compose.ui.graphics.lerp(Color(t.raised), Color(t.raisedHigh), 0.5f),
        surfaceContainerHighest = Color(t.raisedHigh),
        outline = androidx.compose.ui.graphics.lerp(Color(t.line), Color(t.inkMuted), 0.5f),
        outlineVariant = Color(t.line),
        inverseSurface = Color(t.ink),
        inverseOnSurface = Color(t.ground),
        inversePrimary = Color(t.lightAccent),
    )
}

/** A variable font file as a family: one face per weight, each set on the file's weight axis. */
@Composable
private fun variable(res: org.jetbrains.compose.resources.FontResource) = androidx.compose.ui.text.font.FontFamily(
    listOf(300, 400, 500, 600, 700, 800, 900).map { w ->
        org.jetbrains.compose.resources.Font(
            res, androidx.compose.ui.text.font.FontWeight(w),
            variationSettings = androidx.compose.ui.text.font.FontVariation.Settings(androidx.compose.ui.text.font.FontVariation.weight(w)),
        )
    },
)

/** A theme typeface, from the fonts bundled with the app. */
@Composable
private fun dev.nitrate.core.look.ThemeFont.family(): androidx.compose.ui.text.font.FontFamily = when (this) {
    dev.nitrate.core.look.ThemeFont.INTER -> variable(Res.font.inter)
    dev.nitrate.core.look.ThemeFont.FRAUNCES -> variable(Res.font.fraunces)
    dev.nitrate.core.look.ThemeFont.PLEX_SANS -> variable(Res.font.plex_sans)
    dev.nitrate.core.look.ThemeFont.NUNITO -> variable(Res.font.nunito)
    dev.nitrate.core.look.ThemeFont.SPACE_GROTESK -> variable(Res.font.space_grotesk)
    dev.nitrate.core.look.ThemeFont.NEWSREADER -> variable(Res.font.newsreader)
    dev.nitrate.core.look.ThemeFont.MANROPE -> variable(Res.font.manrope)
    dev.nitrate.core.look.ThemeFont.ARCHIVO -> variable(Res.font.archivo)
    dev.nitrate.core.look.ThemeFont.CORMORANT -> variable(Res.font.cormorant)
    dev.nitrate.core.look.ThemeFont.JOST -> variable(Res.font.jost)
    dev.nitrate.core.look.ThemeFont.WORK_SANS -> variable(Res.font.work_sans)
    // One weight only: every weight asks for that file, so nothing is drawn with a fake bold.
    dev.nitrate.core.look.ThemeFont.ANTON -> androidx.compose.ui.text.font.FontFamily(
        listOf(400, 500, 600, 700, 800, 900).map { w -> org.jetbrains.compose.resources.Font(Res.font.anton, androidx.compose.ui.text.font.FontWeight(w)) },
    )
    dev.nitrate.core.look.ThemeFont.PLEX_MONO -> androidx.compose.ui.text.font.FontFamily(
        org.jetbrains.compose.resources.Font(Res.font.plex_mono_regular, androidx.compose.ui.text.font.FontWeight.Normal),
        org.jetbrains.compose.resources.Font(Res.font.plex_mono_medium, androidx.compose.ui.text.font.FontWeight.Medium),
        org.jetbrains.compose.resources.Font(Res.font.plex_mono_semibold, androidx.compose.ui.text.font.FontWeight.SemiBold),
        org.jetbrains.compose.resources.Font(Res.font.plex_mono_semibold, androidx.compose.ui.text.font.FontWeight.Bold),
    )
}

@Composable
private fun typographyOf(t: dev.nitrate.core.look.ThemeTokens): androidx.compose.material3.Typography {
    val b = androidx.compose.material3.Typography()
    val title = t.titleFont.family(); val body = t.bodyFont.family(); val label = t.labelFont.family()
    fun androidx.compose.ui.text.TextStyle.with(f: androidx.compose.ui.text.font.FontFamily) = copy(fontFamily = f)
    return b.copy(
        displayLarge = b.displayLarge.with(title), displayMedium = b.displayMedium.with(title), displaySmall = b.displaySmall.with(title),
        headlineLarge = b.headlineLarge.with(title), headlineMedium = b.headlineMedium.with(title), headlineSmall = b.headlineSmall.with(title),
        titleLarge = b.titleLarge.with(body), titleMedium = b.titleMedium.with(body), titleSmall = b.titleSmall.with(body),
        bodyLarge = b.bodyLarge.with(body), bodyMedium = b.bodyMedium.with(body), bodySmall = b.bodySmall.with(body),
        labelLarge = b.labelLarge.with(label), labelMedium = b.labelMedium.with(label), labelSmall = b.labelSmall.with(label),
    )
}

private fun shapesOf(t: dev.nitrate.core.look.ThemeTokens) = androidx.compose.material3.Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(t.cornerSmall.dp / 2),
    small = androidx.compose.foundation.shape.RoundedCornerShape(t.cornerSmall.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(t.cornerMedium.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(t.cornerLarge.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(t.cornerLarge.dp * 4 / 3),
)

@Composable
private fun NitrateTheme(dark: Boolean, content: @Composable () -> Unit) {
    val prefs = LocalDisplayPrefs.current
    // Drench follows the title in front (show-views `look/Drenching`); the first theme holds the state.
    val drench = dev.nitrate.showviews.look.LocalDrench.current ?: androidx.compose.runtime.remember { dev.nitrate.showviews.look.DrenchState() }
    val tokens = dev.nitrate.showviews.look.rememberDrenched(prefs.appTheme, if (dark) prefs.appTheme.darkTokens else prefs.appTheme.tokens, drench)
    var scheme = if (dark) darkSchemeOf(tokens) else lightSchemeOf(tokens)
    prefs.fixedAccent?.let {
        // Selected chips and similar highlights take a muted version of the accent.
        val container = androidx.compose.ui.graphics.lerp(scheme.background, it, 0.28f)
        scheme = scheme.copy(primary = it, onPrimary = contentOn(it), secondaryContainer = container, onSecondaryContainer = scheme.onBackground, primaryContainer = container)
    }
    if (prefs.trueBlack && dark) {
        scheme = scheme.copy(background = Color.Black, surface = Color.Black, surfaceContainer = Color(0xFF0E0E10), surfaceContainerHigh = Color(0xFF17171A))
    }
    // Words with no colour of their own follow the scheme too (dark pages inside a light app, and back).
    MaterialTheme(colorScheme = scheme, typography = typographyOf(tokens), shapes = shapesOf(tokens)) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides scheme.onSurface,
            // The theme as drawn here (light or dark), for focus marks, edges and fades (show-views `look`).
            dev.nitrate.showviews.look.LocalThemeTokens provides tokens,
            dev.nitrate.showviews.look.LocalDrench provides drench,
            content = content,
        )
    }
}

/**
 * Words and icons on the page itself (not over a picture, a dark fade or glass): white on a dark
 * page as always, the theme's ink on a light one, so light mode (a phone or tablet set to light)
 * reads. Over pictures, keep white.
 */
@Composable
fun onPage(): Color = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) Color.White else MaterialTheme.colorScheme.onBackground

/**
 * A shade or fade over artwork, in the theme's dark ground rather than plain black (show-views
 * `OnArt`; Paper's twin's ink): artwork always fades to dark, whatever the page. Words over it stay white.
 */
@Composable
fun scrim(alpha: Float = 1f): Color = dev.nitrate.showviews.look.OnArt.scrim(LocalDisplayPrefs.current.appTheme.darkTokens, alpha)

/**
 * A pill (chips, big buttons, badges): fully round in the round themes (Glass, Signal, Soft), the
 * theme's small corner in the others, square in Editorial, Archive and Poster board.
 */
@Composable
fun pillShape(): androidx.compose.ui.graphics.Shape {
    val corner = LocalDisplayPrefs.current.appTheme.tokens.cornerSmall
    return if (corner >= 8) androidx.compose.foundation.shape.RoundedCornerShape(50) else androidx.compose.foundation.shape.RoundedCornerShape(corner.dp)
}

/** "Good" in a check's result (speed, setup, servers): green, deeper on a light page so it reads. */
@Composable
fun okColor(): Color = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) Color(0xFF7BD88F) else Color(0xFF2E7D32)

/** "Could be better" in a check's result: amber, deeper on a light page so it reads. */
@Composable
fun warnColor(): Color = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) Color(0xFFFFB74D) else Color(0xFF9A5B00)

/** The faint fill or edge of glassy buttons and chips on the page: white on dark, ink on light. */
@Composable
fun pageWash(alpha: Float): Color = onPage().copy(alpha = alpha)
