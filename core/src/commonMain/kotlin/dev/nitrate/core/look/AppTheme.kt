package dev.nitrate.core.look

import kotlinx.serialization.Serializable

/**
 * The look of every screen: colours, fonts, corners and the focus frame. A theme changes only how
 * things are drawn, never what a page shows or how its rows are laid out (that stays the user's,
 * per page and per row). Chosen per display profile and synced (`DisplayPrefs.appTheme`); each app
 * names them in its strings file and builds its Material theme from [tokens].
 */
@Serializable
enum class AppTheme {
    /** Cool navy and frosted glass over the artwork, round shapes, a white focus glow. */
    GLASS,

    /** Warm black, one amber accent, serif titles, small corners, an amber focus frame. */
    MARQUEE,

    /** A film archive's catalogue: green-grey, signal yellow, monospaced labels, square edges. */
    ARCHIVE,

    /** Dusk lilac, round everything, a soft lilac halo: gentle, for families and Easy mode. */
    SOFT;

    val tokens: ThemeTokens get() = when (this) {
        GLASS -> ThemeTokens(
            ground = 0xFF0A0F1C, raised = 0xFF141B2D, raisedHigh = 0xFF1F2840, line = 0xFF2A3550,
            ink = 0xFFEEF2FA, inkMuted = 0xFFA3AEC4, accent = 0xFF5B8CFF, onAccent = 0xFF0A0F1C,
            focus = 0xFFFFFFFF, lightAccent = 0xFF2F5BD3,
            cornerSmall = 8, cornerMedium = 14, cornerLarge = 24,
            titleFont = ThemeFont.INTER, bodyFont = ThemeFont.INTER, labelFont = ThemeFont.INTER,
        )
        MARQUEE -> ThemeTokens(
            ground = 0xFF0E0C0A, raised = 0xFF1C1915, raisedHigh = 0xFF2C2721, line = 0xFF4A4137,
            ink = 0xFFF4EFE8, inkMuted = 0xFFB8AC9C, accent = 0xFFF2A93B, onAccent = 0xFF1A1206,
            focus = 0xFFF2A93B, lightAccent = 0xFF8A5300,
            cornerSmall = 4, cornerMedium = 6, cornerLarge = 10,
            titleFont = ThemeFont.FRAUNCES, bodyFont = ThemeFont.INTER, labelFont = ThemeFont.INTER,
        )
        ARCHIVE -> ThemeTokens(
            ground = 0xFF111311, raised = 0xFF1B1E1A, raisedHigh = 0xFF262A25, line = 0xFF4A4F47,
            ink = 0xFFE6E8E1, inkMuted = 0xFFA3A89C, accent = 0xFFE8D44D, onAccent = 0xFF111311,
            focus = 0xFFE8D44D, lightAccent = 0xFF6E5F00,
            cornerSmall = 0, cornerMedium = 2, cornerLarge = 4,
            titleFont = ThemeFont.PLEX_SANS, bodyFont = ThemeFont.PLEX_SANS, labelFont = ThemeFont.PLEX_MONO,
        )
        SOFT -> ThemeTokens(
            ground = 0xFF1E1B2E, raised = 0xFF2A2640, raisedHigh = 0xFF34304D, line = 0xFF423C61,
            ink = 0xFFF6F3FF, inkMuted = 0xFFBDB6D9, accent = 0xFFB9A6FF, onAccent = 0xFF1E1B2E,
            focus = 0xFFB9A6FF, lightAccent = 0xFF5B45C4,
            cornerSmall = 12, cornerMedium = 20, cornerLarge = 28,
            titleFont = ThemeFont.NUNITO, bodyFont = ThemeFont.NUNITO, labelFont = ThemeFont.NUNITO,
        )
    }

    companion object {
        val DEFAULT = GLASS
    }
}

/**
 * One theme's values. Colours are ARGB. [ground] is the page, [raised] cards and panels,
 * [raisedHigh] a step above (an off switch's track, a focused row), [line] edges and dividers;
 * [ink] words on the page, [inkMuted] quieter words (both pass 4.5:1 on [ground] and [raised]);
 * [accent] the one highlight colour, with [onAccent] for words on it; [focus] the frame or glow
 * round whatever has focus; [lightAccent] the accent on a light page (phones in light mode).
 * Corners in dp: small for chips and badges, medium for cards and buttons, large for panels.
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
    val cornerSmall: Int,
    val cornerMedium: Int,
    val cornerLarge: Int,
    /** Page and card titles, big headings. */
    val titleFont: ThemeFont,
    /** Everything you read: descriptions, lists, buttons. */
    val bodyFont: ThemeFont,
    /** Small labels and facts (year, runtime, badges). */
    val labelFont: ThemeFont,
)

/**
 * The typefaces themes use (all under the SIL Open Font Licence). Each app maps them to its bundled
 * files, and until a family ships, to the nearest system face ([fallback]).
 */
enum class ThemeFont(val fallback: Fallback) {
    INTER(Fallback.SANS),
    FRAUNCES(Fallback.SERIF),
    PLEX_SANS(Fallback.SANS),
    PLEX_MONO(Fallback.MONO),
    NUNITO(Fallback.SANS);

    enum class Fallback { SANS, SERIF, MONO }
}
