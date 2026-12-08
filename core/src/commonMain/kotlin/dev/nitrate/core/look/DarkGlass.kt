package dev.nitrate.core.look

/**
 * The look every dialog, side panel and sheet shares (TV `SidePanel`, phone `NitrateDialog` and
 * `NitrateSheet`), and the TV's Dark glass tabs: smoked glass, a little of the page showing through,
 * a light edge along the top; tinted with the title's own colour where there is one (a details
 * page's artwork, the focused title), plain dark glass elsewhere. Colours as ARGB, so every app
 * draws the same panes.
 */
object DarkGlass {
    /** The pane from top to bottom, untinted. */
    val PLAIN: List<Long> = listOf(0xF21C2029, 0xF514171E, 0xF80C0E13)

    /** The pane in a theme's own colours (core `look/AppTheme`): its raised surface settling into its ground. */
    fun plainFor(theme: ThemeTokens): List<Long> = listOf(
        withAlpha(mix(theme.raised, theme.raisedHigh, 0.4f), 0xF2),
        withAlpha(mix(theme.raised, theme.ground, 0.5f), 0xF5),
        withAlpha(theme.ground, 0xF8),
    )

    /** The edge: bright along the top, fading down the sides. */
    val EDGE: List<Long> = listOf(0x52FFFFFF, 0x0FFFFFFF)

    /** The pane tinted by [tint] (a title's colour): its darkened colour at the top, settling into [base] (dark glass) below. */
    fun tinted(tint: Long?, base: List<Long> = PLAIN): List<Long> {
        if (tint == null) return base
        val top = mix(darkened(tint, 0.42f), base[0], 0.35f)
        val middle = mix(darkened(tint, 0.24f), base[1], 0.55f)
        return listOf(withAlpha(top, 0xF2), withAlpha(middle, 0xF5), base[2])
    }

    /** A tab pane (TV Dark glass tabs): the strip behind them, the open one, the focused one. */
    val TAB_STRIP: List<Long> = listOf(0x8C0E1016, 0x730A0C10)
    val TAB_OPEN: List<Long> = listOf(0x33FFFFFF, 0x14FFFFFF)
    val TAB_FOCUSED: List<Long> = listOf(0x4DFFFFFF, 0x26FFFFFF)

    private fun darkened(argb: Long, keep: Float): Long {
        fun c(shift: Int) = ((((argb shr shift) and 0xFF) * keep).toLong()) shl shift
        return (0xFFL shl 24) or c(16) or c(8) or c(0)
    }

    /** [a] with [amount] of [b] mixed in (opaque). */
    private fun mix(a: Long, b: Long, amount: Float): Long {
        fun c(shift: Int): Long {
            val x = ((a shr shift) and 0xFF).toFloat()
            val y = ((b shr shift) and 0xFF).toFloat()
            return (x + (y - x) * amount).toLong().coerceIn(0, 255) shl shift
        }
        return (0xFFL shl 24) or c(16) or c(8) or c(0)
    }

    private fun withAlpha(argb: Long, alpha: Int): Long = (alpha.toLong() shl 24) or (argb and 0xFFFFFF)
}
