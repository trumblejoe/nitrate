package dev.raven.core.pages

import dev.raven.core.words.Words
import dev.raven.core.words.words
import kotlinx.serialization.Serializable

/**
 * One page's own layout on TV (Home, a library, a custom page, More from… pages), by its top-level
 * page key ([PageKeys]). Anything left null follows the layout every page uses ([DisplayPrefs]'s
 * own tv fields), so a page only differs where the user made it differ. A library's sections and Home's
 * pinned pages go with the page they're on.
 */
@Serializable
data class PageLook(
    /** Full art, rows one at a time, or stacked rows. */
    val arrangement: PageArrangement? = null,
    val captionCorner: CaptionCorner? = null,
    val captionSize: CaptionSize? = null,
    val rowPlace: RowPlace? = null,
    val rowExtent: RowExtent? = null,
    /** Full art: ▲▼ step along the row too, changing rows only past its first or last title. */
    val upDownAlong: Boolean? = null,
    /** How the focused card shows. */
    val focusStyle: FocusStyle? = null,
    /** Cards' corners and the gap between them. */
    val cardCorners: CardCorners? = null,
    val cardSpacing: CardSpacing? = null,
) {
    val isEmpty: Boolean get() = this == PageLook()
}

/** Per-page layouts: reading a page's, changing one, and making one the layout for every page. */
object PageLooks {
    /** The page a [pageKey] (a tab's included) takes its layout from. */
    fun ownerOf(pageKey: String): String = when {
        pageKey.startsWith("library/") -> pageKey.split('/').take(2).joinToString("/")
        else -> pageKey
    }

    /** Every page's layout as it stands, before this page's own choices. */
    fun defaults(prefs: DisplayPrefs, pageKey: String): PageLook = PageLook(
        arrangement = prefs.tvArrangement,
        captionCorner = prefs.tvCaptionCorner,
        captionSize = prefs.tvCaptionSize,
        rowPlace = prefs.tvRowPlace,
        rowExtent = prefs.tvRowExtent,
        upDownAlong = prefs.tvUpDownAlong,
        focusStyle = prefs.tvFocusStyle,
        cardCorners = prefs.tvCardCorners,
        cardSpacing = prefs.tvCardSpacing,
    )

    /** The page's layout in full: its own choices over every page's. */
    fun resolved(prefs: DisplayPrefs, pageKey: String): PageLook {
        val base = defaults(prefs, pageKey)
        val own = prefs.pageLooks[ownerOf(pageKey)] ?: return base
        return PageLook(
            arrangement = own.arrangement ?: base.arrangement,
            captionCorner = own.captionCorner ?: base.captionCorner,
            captionSize = own.captionSize ?: base.captionSize,
            rowPlace = own.rowPlace ?: base.rowPlace,
            rowExtent = own.rowExtent ?: base.rowExtent,
            upDownAlong = own.upDownAlong ?: base.upDownAlong,
            focusStyle = own.focusStyle ?: base.focusStyle,
            cardCorners = own.cardCorners ?: base.cardCorners,
            cardSpacing = own.cardSpacing ?: base.cardSpacing,
        )
    }

    /** Whether the page has any layout of its own. */
    fun hasOwn(prefs: DisplayPrefs, pageKey: String): Boolean = prefs.pageLooks[ownerOf(pageKey)]?.isEmpty == false

    /** [stored] settings as a page with [pageKey] sees them: its layout (in the tv fields) and its information, where every screen reads them. */
    fun forPage(stored: DisplayPrefs, pageKey: String?): DisplayPrefs {
        val prefs = PageInformation.forPage(stored, pageKey)
        if (pageKey == null || prefs.pageLooks[ownerOf(pageKey)] == null) return prefs
        val look = resolved(prefs, pageKey)
        return prefs.copy(
            tvArrangement = look.arrangement ?: prefs.tvArrangement,
            tvCaptionCorner = look.captionCorner ?: prefs.tvCaptionCorner,
            tvCaptionSize = look.captionSize ?: prefs.tvCaptionSize,
            tvRowPlace = look.rowPlace ?: prefs.tvRowPlace,
            tvRowExtent = look.rowExtent ?: prefs.tvRowExtent,
            tvUpDownAlong = look.upDownAlong ?: prefs.tvUpDownAlong,
            tvFocusStyle = look.focusStyle ?: prefs.tvFocusStyle,
            tvCardCorners = look.cardCorners ?: prefs.tvCardCorners,
            tvCardSpacing = look.cardSpacing ?: prefs.tvCardSpacing,
        )
    }

    /** Changes this page's own layout ([change] gets its full layout and returns the new one). */
    fun change(prefs: DisplayPrefs, pageKey: String, change: (PageLook) -> PageLook): DisplayPrefs {
        val owner = ownerOf(pageKey)
        val base = defaults(prefs, owner)
        val next = change(resolved(prefs, owner))
        // Keep only what differs from the Default Layout.
        val own = PageLook(
            arrangement = next.arrangement.takeIf { it != base.arrangement },
            captionCorner = next.captionCorner.takeIf { it != base.captionCorner },
            captionSize = next.captionSize.takeIf { it != base.captionSize },
            rowPlace = next.rowPlace.takeIf { it != base.rowPlace },
            rowExtent = next.rowExtent.takeIf { it != base.rowExtent },
            upDownAlong = next.upDownAlong.takeIf { it != base.upDownAlong },
            focusStyle = next.focusStyle.takeIf { it != base.focusStyle },
            cardCorners = next.cardCorners.takeIf { it != base.cardCorners },
            cardSpacing = next.cardSpacing.takeIf { it != base.cardSpacing },
        )
        return prefs.copy(pageLooks = if (own.isEmpty) prefs.pageLooks - owner else prefs.pageLooks + (owner to own))
    }

    /** This page goes back to the layout every page uses. */
    /**
     * The choices made in [set] (those left null stay as they are), for [pageKey]'s page alone or, with [everyPage],
     * in the Default Layout: this page follows it there, other pages keep the choices of their own.
     */
    fun choose(prefs: DisplayPrefs, pageKey: String, set: PageLook, everyPage: Boolean): DisplayPrefs {
        val owner = ownerOf(pageKey)
        val target = resolved(prefs, owner).with(set)
        return change(if (everyPage) applyEverywhere(prefs, set) else prefs, owner) { target }
    }

    /**
     * The choices made in [set] for every page: only the Default Layout changes. A page with a layout of its own keeps
     * all of it, so it looks the same afterwards (one now the same as the default is no longer its own).
     */
    fun chooseForEvery(prefs: DisplayPrefs, set: PageLook): DisplayPrefs {
        val before = ownLayouts(prefs).associateWith { resolved(prefs, it) }
        return before.entries.fold(applyEverywhere(prefs, set).copy(pageLooks = emptyMap())) { p, (page, look) -> change(p, page) { look } }
    }

    private fun PageLook.with(set: PageLook) = PageLook(
        arrangement = set.arrangement ?: arrangement,
        captionCorner = set.captionCorner ?: captionCorner,
        captionSize = set.captionSize ?: captionSize,
        rowPlace = set.rowPlace ?: rowPlace,
        rowExtent = set.rowExtent ?: rowExtent,
        upDownAlong = set.upDownAlong ?: upDownAlong,
        focusStyle = set.focusStyle ?: focusStyle,
        cardCorners = set.cardCorners ?: cardCorners,
        cardSpacing = set.cardSpacing ?: cardSpacing,
    )

    /** The pages (owner keys) with a layout of their own. */
    fun ownLayouts(prefs: DisplayPrefs): List<String> = prefs.pageLooks.filterValues { !it.isEmpty }.keys.toList()

    /** Of [pageKeys], those using the Default Layout (no layout of their own): what a change to it changes. */
    fun usingDefault(prefs: DisplayPrefs, pageKeys: List<String>): List<String> {
        val own = ownLayouts(prefs).toSet()
        return pageKeys.filter { ownerOf(it) !in own }
    }

    /**
     * [pageKey]'s layout becomes the Default Layout, and the page uses it from now on. Pages with a
     * layout of their own keep it.
     */
    fun saveAsDefault(prefs: DisplayPrefs, pageKey: String): DisplayPrefs =
        useEverywhere(prefs, pageKey).copy(pageLooks = prefs.pageLooks - ownerOf(pageKey))

    fun reset(prefs: DisplayPrefs, pageKey: String): DisplayPrefs = prefs.copy(pageLooks = prefs.pageLooks - ownerOf(pageKey))

    /**
     * This page's layout becomes every page's, and no page keeps one of its own (so they all match,
     * as "Use on every page" promises).
     */
    fun useEverywhere(prefs: DisplayPrefs, pageKey: String): DisplayPrefs {
        val look = resolved(prefs, pageKey)
        return prefs.copy(
            tvArrangement = look.arrangement ?: prefs.tvArrangement,
            tvCaptionCorner = look.captionCorner ?: prefs.tvCaptionCorner,
            tvCaptionSize = look.captionSize ?: prefs.tvCaptionSize,
            tvRowPlace = look.rowPlace ?: prefs.tvRowPlace,
            tvRowExtent = look.rowExtent ?: prefs.tvRowExtent,
            tvUpDownAlong = look.upDownAlong ?: prefs.tvUpDownAlong,
            tvFocusStyle = look.focusStyle ?: prefs.tvFocusStyle,
            tvCardCorners = look.cardCorners ?: prefs.tvCardCorners,
            tvCardSpacing = look.cardSpacing ?: prefs.tvCardSpacing,
            pageLooks = emptyMap(),
        )
    }
}

/**
 * Named layouts ("Looks") that set every layout choice at once, for picking a style without going
 * through each switch; the switches stay below for fine-tuning. Applied to every page
 * ([PageLooks.applyEverywhere]) or one page ([PageLooks.applyToPage]).
 */
enum class LayoutPreset(val label: Words, val detail: Words, val look: PageLook) {
    CINEMATIC(
        words("plook_cinematic"), words("plook_one_title_fills_screen"),
        PageLook(PageArrangement.FULL_ART, CaptionCorner.BOTTOM_LEFT, CaptionSize.NORMAL, RowPlace.BOTTOM, RowExtent.FULL, false, FocusStyle.THEME, CardCorners.ROUNDED, CardSpacing.NORMAL),
    ),
    CLASSIC(
        words("plook_classic_rows"), words("plook_rows_stacked_down_page"),
        PageLook(PageArrangement.STACKED, CaptionCorner.TOP_LEFT, CaptionSize.NORMAL, RowPlace.BOTTOM, RowExtent.FULL, false, FocusStyle.THEME, CardCorners.ROUNDED, CardSpacing.NORMAL),
    ),
    SHOWCASE(
        words("plook_showcase"), words("plook_one_row_time_over"),
        PageLook(PageArrangement.ROWS, CaptionCorner.ALTERNATE, CaptionSize.NORMAL, RowPlace.BOTTOM, RowExtent.PARTIAL, false, FocusStyle.THEME, CardCorners.ROUNDED, CardSpacing.ROOMY),
    ),
    COMPACT(
        words("plook_compact"), words("plook_stacked_rows_short_captions"),
        PageLook(PageArrangement.STACKED, CaptionCorner.TOP_LEFT, CaptionSize.COMPACT, RowPlace.BOTTOM, RowExtent.FULL, false, FocusStyle.OUTLINE, CardCorners.SQUARE, CardSpacing.TIGHT),
    ),
    MINIMAL(
        words("plook_minimal"), words("plook_one_row_time_logos"),
        PageLook(PageArrangement.ROWS, CaptionCorner.BOTTOM_LEFT, CaptionSize.MINIMAL, RowPlace.BOTTOM, RowExtent.FULL, false, FocusStyle.GLOW, CardCorners.ROUNDED, CardSpacing.NORMAL),
    ),
    STEADY(
        words("plook_steady"), words("plook_steady_detail"),
        PageLook(PageArrangement.STEADY, CaptionCorner.BOTTOM_LEFT, CaptionSize.NORMAL, RowPlace.BOTTOM, RowExtent.FULL, false, FocusStyle.OUTLINE, CardCorners.ROUNDED, CardSpacing.NORMAL),
    ),
    ;

    companion object {
        /** The preset a page's full layout is, if it's exactly one of them (else it's been fine-tuned). */
        fun matching(look: PageLook): LayoutPreset? = entries.firstOrNull { it.look == look }
    }
}

/** The Default Layout takes [look]; pages with a layout of their own keep it. */
fun PageLooks.applyEverywhere(prefs: DisplayPrefs, look: PageLook): DisplayPrefs = prefs.copy(
    tvArrangement = look.arrangement ?: prefs.tvArrangement,
    tvCaptionCorner = look.captionCorner ?: prefs.tvCaptionCorner,
    tvCaptionSize = look.captionSize ?: prefs.tvCaptionSize,
    tvRowPlace = look.rowPlace ?: prefs.tvRowPlace,
    tvRowExtent = look.rowExtent ?: prefs.tvRowExtent,
    tvUpDownAlong = look.upDownAlong ?: prefs.tvUpDownAlong,
    tvFocusStyle = look.focusStyle ?: prefs.tvFocusStyle,
    tvCardCorners = look.cardCorners ?: prefs.tvCardCorners,
    tvCardSpacing = look.cardSpacing ?: prefs.tvCardSpacing,
)

fun PageLooks.applyEverywhere(prefs: DisplayPrefs, preset: LayoutPreset): DisplayPrefs = applyEverywhere(prefs, preset.look)

/** Just [pageKey]'s page takes [look] (kept as what differs from the Default Layout). */
fun PageLooks.applyToPage(prefs: DisplayPrefs, pageKey: String, look: PageLook): DisplayPrefs = change(prefs, pageKey) { look }

fun PageLooks.applyToPage(prefs: DisplayPrefs, pageKey: String, preset: LayoutPreset): DisplayPrefs = applyToPage(prefs, pageKey, preset.look)
