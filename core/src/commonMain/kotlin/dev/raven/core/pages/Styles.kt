package dev.raven.core.pages

import dev.raven.core.details.DetailsLook
import dev.raven.core.details.DetailsStyle
import dev.raven.core.details.DetailsTitleStyle
import dev.raven.core.details.DetailsTop
import dev.raven.core.details.DetailsTouch
import dev.raven.core.details.ResumeStyle
import dev.raven.core.look.AppTheme
import dev.raven.core.words.Words
import dev.raven.core.words.words
import kotlinx.serialization.Serializable

/**
 * A complete look (`docs/features/styles.md`): one choice that sets the theme and every layout that goes
 * with it, so the pages look the way the theme was designed. One per theme, named after it (each app words
 * the name as it words the theme), and [STEADY], a layout with a name of its own ([label]) that goes with any
 * theme: it leaves the user's theme, accent and menu alone ([sets]). Picking one sets only [StyleSetting]s; what pages show, spoilers, chat,
 * effects and Easy mode are never touched, and pages with a layout of their own ([DisplayPrefs.pageLooks])
 * keep it, listed among the changes. [GLASS] is exactly the settings' defaults.
 */
@Serializable
enum class AppStyle(val theme: AppTheme?, val detail: Words, val label: Words? = null) {
    GLASS(AppTheme.GLASS, words("style_glass_detail")),
    MARQUEE(AppTheme.MARQUEE, words("style_marquee_detail")),
    EDITORIAL(AppTheme.EDITORIAL, words("style_editorial_detail")),
    PAPER(AppTheme.PAPER, words("style_paper_detail")),
    SIGNAL(AppTheme.SIGNAL, words("style_signal_detail")),
    DRENCH(AppTheme.DRENCH, words("style_drench_detail")),
    VELVET(AppTheme.VELVET, words("style_velvet_detail")),
    ARCHIVE(AppTheme.ARCHIVE, words("style_archive_detail")),
    POSTER_BOARD(AppTheme.POSTER_BOARD, words("style_poster_board_detail")),
    SOFT(AppTheme.SOFT, words("style_soft_detail")),
    STEADY(null, words("style_steady_detail"), label = words("style_steady"));

    /** Whether this style has a say in [setting] (else it stays the user's, and is never a change). */
    fun sets(setting: StyleSetting): Boolean = theme != null || setting !in THEME_AND_MENU

    /** The style's own settings, on top of [prefs] (everything a style leaves alone stays as it is). */
    fun settle(prefs: DisplayPrefs): DisplayPrefs = StyleSetting.entries.filter { sets(it) }.fold(prefs) { p, s -> s.write(p, settings) }

    /** Every [StyleSetting] as this style has it (on the defaults, so [GLASS] is exactly them). */
    val settings: DisplayPrefs by lazy {
        val d = DisplayPrefs()
        when (this) {
            GLASS -> d
            MARQUEE -> d.copy(
                tvCaptionCorner = CaptionCorner.BOTTOM_LEFT, cardTitles = CardTitles.ALWAYS,
                detailsStyle = DetailsLook.CREDITS.style, showLayout = ShowLayout.CINEMATIC, seasonLayout = SeasonLayout.LIST,
            )
            EDITORIAL -> d.copy(
                tvArrangement = PageArrangement.STACKED, tvCaptionCorner = CaptionCorner.TOP_LEFT, tvCaptionSize = CaptionSize.COMPACT,
                tvCardCorners = CardCorners.SQUARE, tvCardSpacing = CardSpacing.ROOMY, cardTitles = CardTitles.ALWAYS, tvMenu = TvMenuStyle.TOP,
                // Its own mix: no Drench, the theme being black and white.
                detailsStyle = DetailsStyle(DetailsTop.ARTWORK, DetailsTitleStyle.TITLE_CARD, ResumeStyle.BUTTON, setOf(DetailsTouch.RINGS, DetailsTouch.FACES)),
                showLayout = ShowLayout.MAGAZINE, seasonLayout = SeasonLayout.GRID,
            )
            PAPER -> d.copy(
                tvArrangement = PageArrangement.ROWS, tvCaptionCorner = CaptionCorner.TOP_LEFT,
                tvCardSpacing = CardSpacing.ROOMY, cardTitles = CardTitles.ALWAYS, tvMenu = TvMenuStyle.LEFT,
                // Drenched poster without the drench.
                detailsStyle = DetailsStyle(DetailsTop.POSTER, DetailsTitleStyle.SERIF, ResumeStyle.BUTTON, setOf(DetailsTouch.RINGS, DetailsTouch.FACES)),
                showLayout = ShowLayout.POSTER,
            )
            SIGNAL -> d.copy(
                tvArrangement = PageArrangement.ROWS, tvCaptionCorner = CaptionCorner.BOTTOM_LEFT, tvCaptionSize = CaptionSize.COMPACT,
                tvMenu = TvMenuStyle.RADIAL, detailsStyle = DetailsLook.FULL_FRAME.style,
                showLayout = ShowLayout.CINEMATIC, seasonLayout = SeasonLayout.TIMELINE, libraryView = BrowseView.ARTWORK,
                mobileHome = MobileHome.ARTWORK_ROWS,
            ).withProgress(ProgressStyle.CIRCLE)
            DRENCH -> d.copy(
                tvCaptionCorner = CaptionCorner.BOTTOM_CENTRE, cardTitles = CardTitles.NEVER,
                showLayout = ShowLayout.POSTER, seasonLayout = SeasonLayout.TIMELINE, libraryView = BrowseView.ARTWORK,
                mobileHome = MobileHome.ARTWORK_ROWS,
            )
            VELVET -> d.copy(
                tvCaptionCorner = CaptionCorner.BOTTOM_CENTRE, tvCardSpacing = CardSpacing.ROOMY,
                detailsStyle = DetailsLook.CREDITS.style, showLayout = ShowLayout.CINEMATIC, seasonLayout = SeasonLayout.LIST,
            )
            ARCHIVE -> d.copy(
                tvArrangement = PageArrangement.STACKED, tvCaptionCorner = CaptionCorner.TOP_LEFT, tvCaptionSize = CaptionSize.COMPACT,
                tvCardCorners = CardCorners.SQUARE, tvCardSpacing = CardSpacing.TIGHT, cardTitles = CardTitles.ALWAYS,
                tvMenu = TvMenuStyle.LEFT, tvRailStays = true,
                detailsStyle = DetailsLook.CLASSIC.style, detailsLayout = DetailsLayout.CATALOGUE, libraryView = BrowseView.LIST,
            )
            POSTER_BOARD -> d.copy(
                tvArrangement = PageArrangement.ROWS, tvCaptionCorner = CaptionCorner.TOP_LEFT, tvCaptionSize = CaptionSize.MINIMAL,
                tvCardCorners = CardCorners.SQUARE, tvCardSpacing = CardSpacing.ROOMY, cardTitles = CardTitles.NEVER, tvMenu = TvMenuStyle.TOP,
                detailsStyle = DetailsStyle(DetailsTop.POSTER, DetailsTitleStyle.BILLING, ResumeStyle.BUTTON, setOf(DetailsTouch.RINGS, DetailsTouch.FACES)),
                showLayout = ShowLayout.POSTER, seasonLayout = SeasonLayout.GRID,
            )
            SOFT -> d.copy(
                tvCaptionCorner = CaptionCorner.BOTTOM_LEFT, tvCardSpacing = CardSpacing.ROOMY, cardTitles = CardTitles.ALWAYS,
                seasonLayout = SeasonLayout.TIMELINE,
            )
            // Home's layout as the Look of the same name has it, so Look reads Steady too.
            STEADY -> PageLooks.applyEverywhere(d, LayoutPreset.STEADY).copy(tvFocusStyle = FocusStyle.OUTLINE, detailsStyle = DetailsLook.STEADY.style, libraryView = BrowseView.STEADY)
        }.let { if (theme != null) it.copy(appTheme = theme) else it }
    }

    companion object {
        /** The styles offered first in Customize; the rest are under More styles. */
        val RECOMMENDED = listOf(GLASS, MARQUEE, EDITORIAL, PAPER, SIGNAL, DRENCH, VELVET, STEADY)

        /** The style Easy mode suggests (once: [StyleSuggestion]). */
        val EASY = SOFT

        private val THEME_AND_MENU = setOf(StyleSetting.THEME, StyleSetting.ACCENT, StyleSetting.MENU, StyleSetting.RAIL_STAYS)
    }
}

/**
 * One setting a style sets: its name (a change line says "Home: Stacked rows"), whether only the TV has it
 * ([tvOnly]) or only the other apps do ([mobileOnly]),
 * how it's read ([read], compared to find what was changed) and how a style's value is written back.
 * [value] words what's chosen; null for the theme, which each app names as it names the themes.
 */
enum class StyleSetting(val label: Words, val tvOnly: Boolean = false, val mobileOnly: Boolean = false) {
    THEME(words("style_set_theme")),
    ACCENT(words("style_set_accent")),
    HOME(words("style_set_home"), tvOnly = true),
    MOBILE_HOME(words("style_set_home"), mobileOnly = true),
    CAPTION_CORNER(words("style_set_caption_corner"), tvOnly = true),
    CAPTION_SIZE(words("style_set_caption_size"), tvOnly = true),
    ROW_PLACE(words("style_set_row_place"), tvOnly = true),
    ROW_EXTENT(words("style_set_row_extent"), tvOnly = true),
    CARD_CORNERS(words("style_set_card_corners"), tvOnly = true),
    CARD_SPACING(words("style_set_card_spacing"), tvOnly = true),
    /** "Use on every row": a style leaves each row as it comes. */
    ROW_LOOK(words("style_set_row_look")),
    CARD_TITLES(words("style_set_card_titles")),
    PROGRESS(words("style_set_progress"), tvOnly = true),
    FOCUS(words("style_set_focus"), tvOnly = true),
    MENU(words("style_set_menu"), tvOnly = true),
    RAIL_STAYS(words("style_set_rail_stays"), tvOnly = true),
    DETAILS_LOOK(words("style_set_details_look")),
    DETAILS_LAYOUT(words("style_set_details_layout")),
    SHOW_LAYOUT(words("style_set_show_layout")),
    SEASON_LAYOUT(words("style_set_season_layout")),
    LIBRARY_VIEW(words("style_set_library_view"));

    fun read(p: DisplayPrefs): Any = when (this) {
        THEME -> p.appTheme
        ACCENT -> p.accent
        HOME -> p.tvArrangement
        MOBILE_HOME -> p.mobileHome
        CAPTION_CORNER -> p.tvCaptionCorner
        CAPTION_SIZE -> p.tvCaptionSize
        ROW_PLACE -> p.tvRowPlace
        ROW_EXTENT -> p.tvRowExtent
        CARD_CORNERS -> p.tvCardCorners
        CARD_SPACING -> p.tvCardSpacing
        ROW_LOOK -> p.rowLook ?: AS_THEY_COME
        CARD_TITLES -> p.cardTitles
        PROGRESS -> p.progress
        FOCUS -> p.tvFocusStyle
        MENU -> p.tvMenu
        RAIL_STAYS -> p.tvRailStays
        // Any Classic is Classic: its parts are only kept for when a look is picked again.
        DETAILS_LOOK -> if (p.detailsStyle.classic) DetailsLook.CLASSIC.style else p.detailsStyle
        DETAILS_LAYOUT -> p.detailsLayout
        SHOW_LAYOUT -> p.showLayout
        SEASON_LAYOUT -> p.seasonLayout
        LIBRARY_VIEW -> p.libraryView
    }

    /** [p] with this setting as [from] has it (untouched where it already is: nothing stored that wasn't chosen). */
    fun write(p: DisplayPrefs, from: DisplayPrefs): DisplayPrefs = if (read(p) == read(from)) p else when (this) {
        THEME -> p.copy(appTheme = from.appTheme)
        ACCENT -> p.copy(accent = from.accent)
        HOME -> p.copy(tvArrangement = from.tvArrangement)
        MOBILE_HOME -> p.copy(mobileHome = from.mobileHome)
        CAPTION_CORNER -> p.copy(tvCaptionCorner = from.tvCaptionCorner)
        CAPTION_SIZE -> p.copy(tvCaptionSize = from.tvCaptionSize)
        ROW_PLACE -> p.copy(tvRowPlace = from.tvRowPlace)
        ROW_EXTENT -> p.copy(tvRowExtent = from.tvRowExtent)
        CARD_CORNERS -> p.copy(tvCardCorners = from.tvCardCorners)
        CARD_SPACING -> p.copy(tvCardSpacing = from.tvCardSpacing)
        ROW_LOOK -> p.copy(rowLook = from.rowLook)
        CARD_TITLES -> p.copy(cardTitles = from.cardTitles)
        PROGRESS -> p.withProgress(from.progress)
        FOCUS -> p.copy(tvFocusStyle = from.tvFocusStyle)
        MENU -> p.copy(tvMenu = from.tvMenu)
        RAIL_STAYS -> p.copy(tvRailStays = from.tvRailStays)
        DETAILS_LOOK -> p.copy(detailsStyle = from.detailsStyle)
        DETAILS_LAYOUT -> p.copy(detailsLayout = from.detailsLayout)
        SHOW_LAYOUT -> p.copy(showLayout = from.showLayout)
        SEASON_LAYOUT -> p.copy(seasonLayout = from.seasonLayout)
        LIBRARY_VIEW -> p.copy(libraryView = from.libraryView)
    }

    /** What [p] has chosen, in words (null: the theme, named by each app). */
    fun value(p: DisplayPrefs): Words? = when (this) {
        THEME -> null
        ACCENT -> p.accent.label
        HOME -> p.tvArrangement.label
        MOBILE_HOME -> p.mobileHome.label
        CAPTION_CORNER -> p.tvCaptionCorner.label
        CAPTION_SIZE -> p.tvCaptionSize.label
        ROW_PLACE -> p.tvRowPlace.label
        ROW_EXTENT -> p.tvRowExtent.label
        CARD_CORNERS -> p.tvCardCorners.label
        CARD_SPACING -> p.tvCardSpacing.label
        ROW_LOOK -> p.rowLook?.normalized()?.styleLabel ?: words("style_rows_as_they_come")
        CARD_TITLES -> p.cardTitles.label
        PROGRESS -> p.progress.label
        FOCUS -> p.tvFocusStyle.label
        MENU -> p.tvMenu.label
        RAIL_STAYS -> if (p.tvRailStays) words("style_on") else words("style_off")
        DETAILS_LOOK -> DetailsLook.matching(p.detailsStyle)?.label ?: words("style_own_mix")
        DETAILS_LAYOUT -> p.detailsLayout.label
        SHOW_LAYOUT -> p.showLayout.label
        SEASON_LAYOUT -> p.seasonLayout.label
        LIBRARY_VIEW -> p.libraryView.label
    }

    /** Which part of the look it belongs to, as Customize divides it. */
    val part: StylePart get() = when (this) {
        THEME, ACCENT -> StylePart.COLORS
        MENU, RAIL_STAYS -> StylePart.MENU
        HOME, MOBILE_HOME, CAPTION_CORNER, CAPTION_SIZE, ROW_PLACE, ROW_EXTENT, CARD_CORNERS, CARD_SPACING, FOCUS -> StylePart.LAYOUT
        ROW_LOOK, CARD_TITLES, PROGRESS -> StylePart.ROWS
        DETAILS_LOOK, DETAILS_LAYOUT, SHOW_LAYOUT, SEASON_LAYOUT -> StylePart.TITLES
        LIBRARY_VIEW -> StylePart.LIBRARIES
    }

    /** Whether this app has the setting at all (phones, tablets, iPhone and Windows leave out the TV's own, the TV theirs). */
    fun on(tv: Boolean): Boolean = if (tv) !mobileOnly else !tvOnly

    private companion object { const val AS_THEY_COME = "" }
}

/** The parts of the look a style replaces, in the order they're listed before it does. */
enum class StylePart(val label: Words) {
    COLORS(words("style_part_colors")),
    LAYOUT(words("style_part_layout")),
    ROWS(words("style_part_rows")),
    TITLES(words("style_part_titles")),
    LIBRARIES(words("style_part_libraries")),
    MENU(words("style_part_menu")),
}

/** One part of the look a style would change: the [first] setting of it that differs, and how many [more] do. */
data class StylePartChange(val part: StylePart, val first: StyleSetting, val more: Int) {
    /** "Dial → Side rail"; "Stacked rows → Full art, and 3 more"; "Card titles: Always → Never", where the part's name alone wouldn't say what that is. */
    fun says(now: Words, next: Words): Words {
        val change = if (first in PLAIN) words("style_part_change", now, next) else words("style_part_change_named", first.label, now, next)
        return if (more == 0) change else words("style_part_more", change, more)
    }

    private companion object {
        /** The settings their part is known by. */
        val PLAIN = setOf(StyleSetting.THEME, StyleSetting.HOME, StyleSetting.MOBILE_HOME, StyleSetting.DETAILS_LOOK, StyleSetting.LIBRARY_VIEW, StyleSetting.MENU)
    }
}

/** Something changed since the style was picked: a setting, a page with a layout of its own ([Page.pageKey]), a library shown in a view of its own, or a row with a look of its own ([Row.key]). */
sealed interface StyleChange {
    data class Setting(val setting: StyleSetting) : StyleChange
    data class Page(val pageKey: String) : StyleChange
    data class Library(val libraryId: String) : StyleChange
    data class Row(val key: String) : StyleChange
}

/** Where the user stands: their style and what they've changed since, or [style] null for "Your own". */
data class StyleState(val style: AppStyle?, val changes: List<StyleChange>)

object Styles {
    /** [prefs] with [style] picked: its settings, and pages with a layout of their own kept (listed as changes). */
    fun pick(prefs: DisplayPrefs, style: AppStyle): DisplayPrefs = style.settle(prefs).copy(style = style)

    /** [prefs] with [style] picked for everything: pages with a layout of their own take it too. */
    fun whole(prefs: DisplayPrefs, style: AppStyle): DisplayPrefs = reset(prefs.copy(style = style))

    /**
     * What picking [style] for everything would replace, said before it does: the settings it sets that are something
     * else now, and the pages (the TV's, on every app, since they go too), libraries and rows with a look of their own.
     */
    fun replaces(prefs: DisplayPrefs, style: AppStyle, tv: Boolean, libraryViews: Map<String, Set<BrowseView>> = emptyMap(), rows: Collection<String> = emptyList()): List<StyleChange> {
        val here = state(prefs.copy(style = style), tv, libraryViews, rows).changes
        return if (tv) here else here + state(prefs.copy(style = style), tv = true).changes.filterIsInstance<StyleChange.Page>()
    }

    /** The settings among [changes], by the part of the look they belong to. */
    fun byPart(changes: List<StyleChange>): List<StylePartChange> =
        changes.filterIsInstance<StyleChange.Setting>().groupBy { it.setting.part }.toList().sortedBy { it.first }
            .map { (part, of) -> StylePartChange(part, of.first().setting, of.size - 1) }

    /**
     * The user's style and what differs from it on this app ([tv]: the TV's own settings count too).
     * [libraryViews]: the views chosen in each library (by its id), and [rows]: the rows with a look of their
     * own (by key), both kept apart from [prefs].
     */
    fun state(prefs: DisplayPrefs, tv: Boolean, libraryViews: Map<String, Set<BrowseView>> = emptyMap(), rows: Collection<String> = emptyList()): StyleState {
        val style = prefs.style ?: return StyleState(null, emptyList())
        val settings = StyleSetting.entries.filter { style.sets(it) && it.on(tv) && it.read(prefs) != it.read(style.settings) }.map { StyleChange.Setting(it) }
        val pages = if (tv) prefs.pageLooks.filterValues { !it.isEmpty }.keys.sorted().map { StyleChange.Page(it) } else emptyList()
        val libraries = libraryViews.filterValues { views -> views.any { it != style.settings.libraryView } }.keys.sorted().map { StyleChange.Library(it) }
        return StyleState(style, settings + pages + libraries + rows.map { StyleChange.Row(it) })
    }

    /** [change] put back as the style has it. */
    fun undo(prefs: DisplayPrefs, change: StyleChange): DisplayPrefs {
        val style = prefs.style ?: return prefs
        return when (change) {
            is StyleChange.Setting -> change.setting.write(prefs, style.settings)
            is StyleChange.Page -> prefs.copy(pageLooks = prefs.pageLooks - change.pageKey)
            // Kept with the library, not here: `DisplaySettingsStore.useLibraryView`.
            is StyleChange.Library -> prefs
            // Kept with the rows: `DisplaySettingsStore.clearRowLooks`.
            is StyleChange.Row -> prefs
        }
    }

    /** Back to the style as it comes: every change undone, pages with their own layout included. */
    fun reset(prefs: DisplayPrefs): DisplayPrefs {
        val style = prefs.style ?: return prefs
        return style.settle(prefs).copy(pageLooks = emptyMap())
    }
}

/**
 * Easy mode suggests the [AppStyle.EASY] style, once: when it's turned on, on a style other than that one,
 * and never asked before. Answering either way (or turning Easy mode off) never asks again; it never
 * switches by itself.
 */
object StyleSuggestion {
    fun due(before: DisplayPrefs, after: DisplayPrefs): Boolean =
        !before.easyMode && after.easyMode && after.style != AppStyle.EASY && !after.easyStyleAsked

    /** [prefs] once answered: [take] picks the suggested style. */
    fun answer(prefs: DisplayPrefs, take: Boolean): DisplayPrefs =
        (if (take) Styles.pick(prefs, AppStyle.EASY) else prefs).copy(easyStyleAsked = true)
}
