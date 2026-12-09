package dev.nitrate.core.look

import kotlinx.serialization.Serializable

/**
 * The look of every screen: colours, fonts, corners, edges and how focus shows. A theme changes only
 * how things are drawn, never what a page shows or how its rows are laid out (that stays the user's,
 * per page and per row). Chosen per display profile and synced (`DisplayPrefs.appTheme`, stored by
 * name); each app names them in its strings file and builds its Material theme from [tokens].
 * Listed in the order the picker offers them.
 */
@Serializable
enum class AppTheme {
    /** Cool navy and frosted glass over the artwork, round shapes, a white focus glow. */
    GLASS,

    /** Warm black, one amber accent, serif titles, small corners, an amber focus frame. */
    MARQUEE,

    /** A film magazine: black and white, square edges, big grotesque titles; focus inverts. */
    EDITORIAL,

    /** Warm paper, ink-black words, one red accent; a light theme with a dark twin for TV and the player. */
    PAPER,

    /** Graphite and one bright mint, chunky rounded shapes; focus fills buttons and frames cards. */
    SIGNAL,

    /** The whole screen takes the colours of the chosen title; heavy, tight titles. */
    DRENCH,

    /** An old picture palace: plum, brass gold, fine double lines, serif titles. */
    VELVET,

    /** A film archive's catalogue: green-grey, signal yellow, monospaced labels, square edges. */
    ARCHIVE,

    /** Pasted-up posters: thick outlines, hard offset shadows, a loud yellow, tall condensed titles. */
    POSTER_BOARD,

    /** Dusk lilac, round everything, a soft lilac halo: gentle, for families and Easy mode. */
    SOFT;

    /** The theme as designed: light for [PAPER], dark for the rest. */
    val tokens: ThemeTokens get() = when (this) {
        GLASS -> ThemeTokens(
            ground = 0xFF0A0F1C, raised = 0xFF141B2D, raisedHigh = 0xFF1F2840, line = 0xFF2A3550,
            ink = 0xFFEEF2FA, inkMuted = 0xFFA3AEC4, accent = 0xFF5B8CFF, onAccent = 0xFF0A0F1C,
            focus = 0xFFFFFFFF, lightAccent = 0xFF2F5BD3, alert = 0xFFFF6B6B,
            cornerSmall = 8, cornerMedium = 14, cornerLarge = 24,
            titleFont = ThemeFont.INTER, bodyFont = ThemeFont.INTER, labelFont = ThemeFont.INTER,
            focusMark = FocusMark.GLOW, surfaceStyle = SurfaceStyle.GLASS,
        )
        MARQUEE -> ThemeTokens(
            ground = 0xFF0E0C0A, raised = 0xFF1C1915, raisedHigh = 0xFF2C2721, line = 0xFF4A4137,
            ink = 0xFFF4EFE8, inkMuted = 0xFFB8AC9C, accent = 0xFFF2A93B, onAccent = 0xFF1A1206,
            focus = 0xFFF2A93B, lightAccent = 0xFF8A5300, alert = 0xFFF0715A,
            cornerSmall = 4, cornerMedium = 6, cornerLarge = 10,
            titleFont = ThemeFont.FRAUNCES, bodyFont = ThemeFont.INTER, labelFont = ThemeFont.INTER,
            focusMark = FocusMark.FRAME, surfaceStyle = SurfaceStyle.SOLID, focusWidth = 3,
        )
        EDITORIAL -> ThemeTokens(
            ground = 0xFF000000, raised = 0xFF141414, raisedHigh = 0xFF222222, line = 0xFF333333,
            ink = 0xFFFFFFFF, inkMuted = 0xFFA8A8A8, accent = 0xFFFFFFFF, onAccent = 0xFF000000,
            focus = 0xFFFFFFFF, lightAccent = 0xFF000000, alert = 0xFFFF5A4E,
            cornerSmall = 0, cornerMedium = 0, cornerLarge = 2,
            titleFont = ThemeFont.SPACE_GROTESK, bodyFont = ThemeFont.INTER, labelFont = ThemeFont.SPACE_GROTESK,
            focusMark = FocusMark.INVERT, surfaceStyle = SurfaceStyle.OPEN, focusWidth = 4,
        )
        PAPER -> ThemeTokens(
            ground = 0xFFF3EFE7, raised = 0xFFFFFFFF, raisedHigh = 0xFFE8E2D6, line = 0xFFCFC7B8,
            ink = 0xFF1B1A17, inkMuted = 0xFF6B655B, accent = 0xFFB3261E, onAccent = 0xFFFFFFFF,
            focus = 0xFFB3261E, lightAccent = 0xFFB3261E, alert = 0xFFB3261E,
            cornerSmall = 4, cornerMedium = 8, cornerLarge = 12,
            titleFont = ThemeFont.NEWSREADER, bodyFont = ThemeFont.INTER, labelFont = ThemeFont.INTER,
            focusMark = FocusMark.UNDERLINE, surfaceStyle = SurfaceStyle.SOLID, focusWidth = 4, light = true,
        )
        SIGNAL -> ThemeTokens(
            ground = 0xFF17181B, raised = 0xFF23252A, raisedHigh = 0xFF2E3036, line = 0xFF34363C,
            ink = 0xFFF1F2F4, inkMuted = 0xFFA4A8B0, accent = 0xFF3DDCB4, onAccent = 0xFF0B2A22,
            focus = 0xFF3DDCB4, lightAccent = 0xFF00745A, alert = 0xFFFF7A6B,
            cornerSmall = 8, cornerMedium = 12, cornerLarge = 18,
            titleFont = ThemeFont.MANROPE, bodyFont = ThemeFont.MANROPE, labelFont = ThemeFont.MANROPE,
            focusMark = FocusMark.FILL, surfaceStyle = SurfaceStyle.SOLID, focusWidth = 4,
        )
        DRENCH -> ThemeTokens(
            ground = 0xFF2A0E14, raised = 0xFF43161F, raisedHigh = 0xFF5C2A33, line = 0xFF7A2B38,
            ink = 0xFFFFF4EE, inkMuted = 0xFFE3B8AE, accent = 0xFFFF9A7A, onAccent = 0xFF2A0E14,
            focus = 0xFFFF9A7A, lightAccent = 0xFFA33A20, alert = 0xFFFFD36E,
            cornerSmall = 6, cornerMedium = 10, cornerLarge = 16,
            titleFont = ThemeFont.ARCHIVO, bodyFont = ThemeFont.ARCHIVO, labelFont = ThemeFont.ARCHIVO,
            focusMark = FocusMark.FILL, surfaceStyle = SurfaceStyle.SOLID, focusWidth = 4,
        )
        VELVET -> ThemeTokens(
            ground = 0xFF1A0F1E, raised = 0xFF2B1A31, raisedHigh = 0xFF382241, line = 0xFF4A3352,
            ink = 0xFFF5EDE0, inkMuted = 0xFFC9B7A6, accent = 0xFFD4AF6A, onAccent = 0xFF1A0F1E,
            focus = 0xFFD4AF6A, lightAccent = 0xFF7A5A1C, alert = 0xFFF07A68,
            cornerSmall = 2, cornerMedium = 2, cornerLarge = 2,
            titleFont = ThemeFont.CORMORANT, bodyFont = ThemeFont.JOST, labelFont = ThemeFont.JOST,
            focusMark = FocusMark.DRAWN, surfaceStyle = SurfaceStyle.RULED,
        )
        ARCHIVE -> ThemeTokens(
            ground = 0xFF111311, raised = 0xFF1B1E1A, raisedHigh = 0xFF262A25, line = 0xFF4A4F47,
            ink = 0xFFE6E8E1, inkMuted = 0xFFA3A89C, accent = 0xFFE8D44D, onAccent = 0xFF111311,
            focus = 0xFFE8D44D, lightAccent = 0xFF6E5F00, alert = 0xFFFF6B4A,
            cornerSmall = 0, cornerMedium = 2, cornerLarge = 4,
            titleFont = ThemeFont.PLEX_SANS, bodyFont = ThemeFont.PLEX_SANS, labelFont = ThemeFont.PLEX_MONO,
            focusMark = FocusMark.FRAME, surfaceStyle = SurfaceStyle.SOLID, focusWidth = 3,
        )
        POSTER_BOARD -> ThemeTokens(
            ground = 0xFF141414, raised = 0xFF262626, raisedHigh = 0xFF333333, line = 0xFFFFFFFF,
            ink = 0xFFFFFFFF, inkMuted = 0xFFBDBDBD, accent = 0xFFFFE14D, onAccent = 0xFF141414,
            focus = 0xFFFFE14D, lightAccent = 0xFF6B5A00, alert = 0xFFFF5C39,
            cornerSmall = 0, cornerMedium = 0, cornerLarge = 0,
            titleFont = ThemeFont.ANTON, bodyFont = ThemeFont.WORK_SANS, labelFont = ThemeFont.WORK_SANS,
            focusMark = FocusMark.JUMP, surfaceStyle = SurfaceStyle.OUTLINED, lineWidth = 2, focusWidth = 10,
        )
        SOFT -> ThemeTokens(
            ground = 0xFF1E1B2E, raised = 0xFF2A2640, raisedHigh = 0xFF34304D, line = 0xFF423C61,
            ink = 0xFFF6F3FF, inkMuted = 0xFFBDB6D9, accent = 0xFFB9A6FF, onAccent = 0xFF1E1B2E,
            focus = 0xFFB9A6FF, lightAccent = 0xFF5B45C4, alert = 0xFFFF8FA3,
            cornerSmall = 12, cornerMedium = 20, cornerLarge = 28,
            titleFont = ThemeFont.NUNITO, bodyFont = ThemeFont.NUNITO, labelFont = ThemeFont.NUNITO,
            focusMark = FocusMark.GLOW, surfaceStyle = SurfaceStyle.SOLID,
        )
    }

    /**
     * The theme on a dark page: the TV, the player, and pages drawn over artwork. The same as
     * [tokens] for dark themes; a light theme's dark twin (Paper: ink ground, paper words).
     */
    val darkTokens: ThemeTokens get() = when (this) {
        PAPER -> tokens.copy(
            ground = 0xFF1B1A17, raised = 0xFF26241F, raisedHigh = 0xFF312E28, line = 0xFF4A453D,
            ink = 0xFFF3EFE7, inkMuted = 0xFFB8B0A2, accent = 0xFFFF8A7A, onAccent = 0xFF1B1A17,
            focus = 0xFFFF8A7A, alert = 0xFFFF8A7A, light = false,
        )
        else -> tokens
    }

    companion object {
        val DEFAULT = GLASS
    }
}

/**
 * One theme's values. Colours are ARGB. [ground] is the page, [raised] cards and panels,
 * [raisedHigh] a step above (an off switch's track, a focused row), [line] edges and dividers;
 * [ink] words on the page, [inkMuted] quieter words (both pass 4.5:1 on [ground] and [raised]);
 * [accent] the one highlight colour, with [onAccent] for words on it; [focus] the colour of whatever
 * shows focus ([focusMark]); [lightAccent] the accent on a light page (phones in light mode);
 * [alert] warnings and Live (3:1 on [ground]). Corners in dp: small for chips and badges, medium
 * for cards and buttons, large for panels. [lineWidth] is an edge's thickness and [focusWidth] the
 * focus frame's (or underline's, or shadow's offset), in dp. [light] marks a light theme, whose
 * dark twin is [AppTheme.darkTokens]. `AppThemeTest` checks every theme's contrast.
 */
data class ThemeTokens(
    val ground: Long,
    val raised: Long,
    val raisedHigh: Long,
    val line: Long,
    val ink: Long,
    val inkMuted: Long,
    val accent: Long,
    val onAccent: Long,
    val focus: Long,
    val lightAccent: Long,
    val alert: Long,
    val cornerSmall: Int,
    val cornerMedium: Int,
    val cornerLarge: Int,
    /** Page and card titles, big headings. */
    val titleFont: ThemeFont,
    /** Everything you read: descriptions, lists, buttons. */
    val bodyFont: ThemeFont,
    /** Small labels and facts (year, runtime, badges). */
    val labelFont: ThemeFont,
    val focusMark: FocusMark,
    val surfaceStyle: SurfaceStyle,
    val lineWidth: Int = 1,
    val focusWidth: Int = 2,
    val light: Boolean = false,
)

/** How whatever has focus shows it. Each app draws these in one place (its focus modifier). */
enum class FocusMark {
    /** A soft glow of the focus colour round the item, which grows a little (Glass, Soft). */
    GLOW,

    /** A solid frame of the focus colour just outside the item, and a small lift (Marquee, Archive). */
    FRAME,

    /** Buttons fill with the focus colour; cards take a frame of it (Signal, Drench). */
    FILL,

    /** Buttons turn to the ink colour with the ground's colour for their words; cards get a bar of ink beneath (Editorial). */
    INVERT,

    /** A bar of the focus colour under the item and a thin ink frame round it (Paper). */
    UNDERLINE,

    /** A thin frame drawn round the item with a gap, tracing itself in (Velvet). */
    DRAWN,

    /** The item jumps up and left and its hard shadow, in the focus colour, grows (Poster board). */
    JUMP,
}

/** How panels, sheets and raised parts are set apart from the page. */
enum class SurfaceStyle {
    /** Frosted glass over the art (Glass). */
    GLASS,

    /** Plain raised panels. */
    SOLID,

    /** No boxes: lines and space separate things (Editorial). */
    OPEN,

    /** Panels edged with fine double lines (Velvet). */
    RULED,

    /** Panels with a thick outline and a hard offset shadow (Poster board). */
    OUTLINED,
}

/**
 * The typefaces themes use, all under the SIL Open Font Licence and bundled with each app (TV
 * `res/font`, mobile-ui `composeResources/font`; licences in core-android's `assets/licenses`).
 */
enum class ThemeFont {
    INTER, FRAUNCES, PLEX_SANS, PLEX_MONO, NUNITO,
    SPACE_GROTESK, NEWSREADER, MANROPE, ARCHIVO, CORMORANT, JOST, ANTON, WORK_SANS,
}
