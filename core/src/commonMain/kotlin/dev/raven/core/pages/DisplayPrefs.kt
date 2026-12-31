package dev.raven.core.pages

import dev.raven.core.words.Words
import dev.raven.core.words.words
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.model.formatOneDecimal
import dev.raven.core.model.formatRuntime
import dev.raven.core.model.showPictured
import dev.raven.core.rows.ArtworkFirst
import dev.raven.core.rows.MediaRow
import dev.raven.core.rows.RowDisplay
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * What the user wants shown about items, everywhere in the app. Per user, synced with their
 * other devices. Defaults show everything.
 */
@Serializable
data class DisplayPrefs(
    val communityRating: Boolean = true,
    val criticRating: Boolean = true,
    /** Age rating, e.g. PG-13. */
    val officialRating: Boolean = true,
    val year: Boolean = true,
    val runtime: Boolean = true,
    /** "Ends at 9:55 PM" after the runtime on facts lines and beside Play: when what's started now would finish. */
    val endTime: Boolean = true,
    val genres: Boolean = true,
    val overview: Boolean = true,
    val tagline: Boolean = true,
    /** 4K, HDR, Dolby Vision, Atmos... */
    val qualityBadges: Boolean = true,
    val cardTitles: CardTitles = CardTitles.BY_ROW,
    val progressBars: Boolean = true,
    /** How progress shows on cards: a bar, a small circle, or nothing; null = from [progressBars] (saved before this). */
    val progressStyle: ProgressStyle? = null,
    val watchedMarks: Boolean = true,
    val unwatchedCounts: Boolean = true,
    val logos: Boolean = true,
    /** An episode's card: its show's poster (its own picture only when the show has none), or its own picture. */
    val episodePictures: EpisodePictures = EpisodePictures.SHOW,
    val cast: Boolean = true,
    val similar: Boolean = true,
    /** The details-page parts turned off (core `details/DetailsPart`); empty: all of them show. */
    val detailsOff: Set<dev.raven.core.details.DetailsPart> = emptySet(),
    /** Blurs unwatched episode stills and hides their descriptions. */
    val hideSpoilers: Boolean = false,
    /** The first-run setup's spoilers question was answered, on any device: not asked again. */
    val spoilersAsked: Boolean = false,
    /** Theme music on details pages; null: the device's default (on for TV, off for phones). */
    val themeMusic: Boolean? = null,
    /** A title's theme video playing silently behind its details page, in place of its still artwork (core `themes/ThemeVideos`). */
    val themeVideos: Boolean = false,
    /**
     * Start with the audio-described track (a narrator describing what's on screen) when a title
     * has one in its language; off: avoid it when it would otherwise start. A pick for a show wins.
     */
    val describedAudio: Boolean = false,
    /**
     * Skip the credits to a scene during or after them, when Raven knows where it is (the
     * server's credit markers, chapters, or thumbnails confirmed by the title's tags); otherwise
     * it's offered. Off: only offered.
     */
    val creditScenes: Boolean = true,
    /** TV: minutes with nothing pressed (outside the player) before the ambient screensaver (0: never). */
    val tvAmbientMinutes: Int = dev.raven.core.ambient.Ambient.DEFAULT_MINUTES,
    /**
     * Easy mode: only the essential menu stops and player controls, no Customize, and a confirmation
     * before signing out or removing something; larger text unless [textSize] is chosen. Read in
     * those places only (docs/features/settings.md "Easy mode").
     */
    val easyMode: Boolean = false,
    /** How large words are ([textShown]); null: not chosen, so Standard, or Large in Easy mode. */
    val textSize: TextSize? = null,
    /** The Catch up page comes before playing a show after this many days away; 0: never. */
    val recapAfterDays: Int = 14,
    /** The same for video playlists, set separately; 0: never. */
    val playlistRecapAfterDays: Int = 14,
    /** Shared shows whose spoiler hiding goes by the user's own progress, not the furthest-behind member's. */
    val ownSpoilerShows: Set<String> = emptySet(),
    /** Older apps' group chat on or off per watch group id; no longer read (one setting, [chatOn]), kept under its name. */
    val groupChat: Map<String, Boolean> = emptyMap(),
    /** Group chat in the player (the group's conversation popping up, writing), on unless turned off; one setting for every group. */
    val chatOn: Boolean = true,
    /** Music playlists that carry on from the first track not played yet (shared on every device, like spoiler hiding); stored under its old name, from when Catch up went by it. */
    val recapPlaylists: Set<String> = emptySet(),
    /** The look of every screen (core `look/AppTheme`): colours, fonts, corners and the focus frame. */
    val appTheme: dev.raven.core.look.AppTheme = dev.raven.core.look.AppTheme.DEFAULT,
    /** The style picked (core `pages/Styles`), what's changed since read against it; null: the user's own (nothing picked yet). */
    val style: AppStyle? = null,
    /** Easy mode has suggested its style once ([StyleSuggestion]): never again. */
    val easyStyleAsked: Boolean = false,
    /** The view a library opens in until one is chosen there (a style sets it: Posters, Artwork or List). */
    val libraryView: BrowseView = BrowseView.GRID,
    /** The accent: the theme's own, taken from each title's artwork, or one fixed colour. */
    val accent: AccentMode = AccentMode.THEME,
    /** Pure black backgrounds (OLED). */
    val trueBlack: Boolean = false,
    /**
     * How TV pages lay out their rows ([PageArrangement]). Stored under its old name, so Full art
     * and Rows read as they were; the old separate "stacked" switch is gone, so stacked rows saved
     * that way come back as Rows one at a time.
     */
    @SerialName("tvHome") val tvArrangement: PageArrangement = PageArrangement.FULL_ART,
    /** Row, page and seasonal effects (TV). */
    val effects: dev.raven.core.effects.EffectsPrefs = dev.raven.core.effects.EffectsPrefs(),
    /** Each page's animated theme, by page key (Home, a library, a custom page). */
    val pageThemes: Map<String, dev.raven.core.effects.PageTheme> = emptyMap(),
    /**
     * Title themes (a title's own cutout standing on its page) on or off, by page key; missing: the
     * default (`themes/TitleThemes.on`). Kept apart from each show's own choices, so turning a page
     * off and on again loses nothing.
     */
    val titleThemes: Map<String, Boolean> = emptyMap(),
    /** What each page draws behind it (by page key; missing = the focused title's picture). */
    val pageBackdrops: Map<String, dev.raven.core.effects.PageBackdrop> = emptyMap(),
    /** What plays before titles: verses, scenes, the server's intros (off until switched on). */
    val prerolls: dev.raven.core.preroll.PrerollPrefs = dev.raven.core.preroll.PrerollPrefs(),
    /** Where the TV library's A–Z bar sits in the All view. */
    val tvLetterBar: LetterBarPlace = LetterBarPlace.AUTO,
    /**
     * Where the TV's main menu sits. Always written: settings saved before the overlay menu became
     * the default have no `tvMenu` (the left rail, then the default, wasn't written), and [decode]
     * keeps those on the rail.
     */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault
    val tvMenu: TvMenuStyle = TvMenuStyle.OVERLAY,
    /** Keep the menu invisible until you move onto it (any menu but the dial). */
    val tvMenuAutoHide: Boolean = false,
    /** The side rail stays in view, as a column of icons at the page's edge, marking the open page; ◀ (or ▶) still opens it whole. */
    val tvRailStays: Boolean = false,
    /** How a details page's title and facts are laid out (both apps). */
    val detailsLayout: DetailsLayout = DetailsLayout.STANDARD,
    /** How a details page looks (core `details/DetailsLooks`): a look whole or mixed from its parts; Classic keeps [detailsLayout] and [showLayout] (TV for now). */
    val detailsStyle: dev.raven.core.details.DetailsStyle = dev.raven.core.details.DetailsStyle(),
    /** How a show's page is arranged below (and around) its title (TV for now). */
    val showLayout: ShowLayout = ShowLayout.CLASSIC,
    /** How a season's page shows its episodes (TV for now). */
    val seasonLayout: SeasonLayout = SeasonLayout.CLASSIC,
    /** The TV menu (pop-up card, rail, bar or dial) on solid black, so it stands out over page themes and art. */
    val tvMenuBlack: Boolean = false,
    /** The overlay pop-up ([TvMenuStyle.OVERLAY]): which arrow at the page's edge opens it (Menu always does). */
    val tvPopupKey: PopupKey = PopupKey.LEFT,
    /** Where the title's caption sits (rows one at a time, full art, showcases). */
    val tvCaptionCorner: CaptionCorner = CaptionCorner.ALTERNATE,
    val tvCaptionSize: CaptionSize = CaptionSize.NORMAL,
    /** The look of every row without one of its own ("Use on every row", [RowLooks]); null: each row as it comes. */
    val rowLook: dev.raven.core.rows.RowDisplay? = null,
    /** Rows one at a time: where the row in use sits, and whether it runs the page's full length. */
    val tvRowPlace: RowPlace = RowPlace.BOTTOM,
    val tvRowExtent: RowExtent = RowExtent.FULL,
    /** Full art: ▲▼ step along the row as ◀▶ do, going to the row above or below only past its first or last title. */
    val tvUpDownAlong: Boolean = false,
    /** How the focused card shows (per page through [PageLook.focusStyle]). */
    val tvFocusStyle: FocusStyle = FocusStyle.THEME,
    /** Cards' corners and the gap between them (per page through [PageLook]). */
    val tvCardCorners: CardCorners = CardCorners.ROUNDED,
    val tvCardSpacing: CardSpacing = CardSpacing.NORMAL,
    /**
     * A library's full list (All and the other list tabs) on TV, its layout: details and artwork (the focused
     * title's logo, facts and description held at the top, its picture behind) or, off, posters first (two big
     * rows of posters on a plain ground, one line about the focused one, the jump bar only when needed). The
     * Default Layout's; each section can have its own ([BrowseOptions.gridDetails], [TabView.gridDetails]).
     */
    val tvGridDetails: Boolean = false,
    /** Rows one at a time and full art: a slim marker saying which row this is ("3 / 9"). */
    val tvRowMarker: Boolean = true,
    /** A small clock in the page's top corner. */
    val tvClock: Boolean = false,
    /** Home's Continue Watching and Next Up: the cards already started say "In progress", to tell them from the next episodes (`ContinueAndNext.marks`). */
    val inProgressLabels: Boolean = false,
    /** How many titles each row loads at first, on every page (`rows/RowTitles`). */
    val rowTitles: Int = dev.raven.core.rows.RowTitles.DEFAULT,
    /** TV: a contrast box behind a caption's words instead of the shade along the screen's edge. */
    val tvCaptionBox: Boolean = false,
    /** Pages with a layout of their own (by top-level page key, [PageLooks.ownerOf]); the rest use the fields above. */
    val pageLooks: Map<String, PageLook> = emptyMap(),
    /** Pages with information of their own (likewise by key, [PageInformation]); the rest use the fields above. */
    val pageInformation: Map<String, PageInformation> = emptyMap(),
    /** The menu's stops in order (rail and bars), as [MenuStops] ids; null until arranged. */
    val tvMenuStops: List<String>? = null,
    /** The dial's spots, `ring * 4 + spoke` (up, right, down, left), null for an empty spot. */
    val tvDialStops: List<String?>? = null,
    /** Menu groups (TV): a stop `group:<id>` opening in place onto its member stops (`MenuGroups`). */
    val tvMenuGroups: List<MenuGroup> = emptyList(),
    /** Stops kept on the menu's "More" page, in order; null = the default list (`MenuStops.defaultMore`). */
    val tvMoreStops: List<String>? = null,
    /**
     * Stops the user hid (Menu stops, "Not shown"). A stop in none of the saved lists and not here is
     * new since they were arranged (a library added, Playlists once there's a playlist) and goes where
     * it would by default.
     */
    val tvHiddenStops: Set<String> = emptySet(),
    /** Group suggestions answered "Not now" (`MenuGroups.suggestionKey`), never offered again. */
    val tvGroupSuggestionsDismissed: Set<String> = emptySet(),
    /** Phones, tablets and Windows: how Home opens (the TV has [tvArrangement]). */
    val mobileHome: MobileHome = MobileHome.LARGE_TITLE,
    /** Phones and tablets: the Library page's own order of libraries (ids), apart from the TV menu's; null: the server's ([LibraryOrder]). */
    val mobileLibraryOrder: List<String>? = null,
    /** Phones and tablets: libraries left off the Library page (ids), shown again from its Arrange sheet. */
    val mobileHiddenLibraries: Set<String> = emptySet(),
    /** Playlists pinned to Home as tabs (TV), id → name, in order. */
    val homePlaylists: Map<String, String> = emptyMap(),
    /** Playlists added to the menu as stops `playlist:<id>` (TV), id → name. */
    val menuPlaylists: Map<String, String> = emptyMap(),
    /** TV rail and dial: show every page's sections, not only the open page's ([PageSections.shownInMenu]). */
    val tvMenuShowAllSections: Boolean = false,
) {
    /**
     * Easy mode on or off. Turned on, details pages start on Minimal (core `details/DetailsPreset`)
     * unless the user already chose their own parts; turned off, the parts stay as they are.
     */
    fun withEasyMode(on: Boolean): DisplayPrefs = copy(
        easyMode = on,
        detailsOff = if (on && detailsOff.isEmpty()) dev.raven.core.details.DetailsPreset.MINIMAL.off else detailsOff,
    )

    /** Whether a details page shows [part] (Customize this page → Fine-tune). */
    fun shows(part: dev.raven.core.details.DetailsPart): Boolean = part !in detailsOff

    /** How progress shows on cards (from the old [progressBars] switch until a style is chosen). */
    val progress: ProgressStyle get() = progressStyle ?: if (progressBars) ProgressStyle.BAR else ProgressStyle.NONE

    /** The text size in use: the one chosen, else Large in Easy mode and Standard otherwise. */
    val textShown: TextSize get() = textSize ?: if (easyMode) TextSize.LARGE else TextSize.STANDARD

    /** Progress shown as [style]; None also turns the bars off everywhere else (details pages, the player). */
    fun withProgress(style: ProgressStyle): DisplayPrefs = copy(progressStyle = style, progressBars = style != ProgressStyle.NONE)

    /** Whether group chat starts on for a playback (any group's): the user's setting, [chatOn]; never in easy mode. */
    fun groupChatOn(@Suppress("UNUSED_PARAMETER") groupIds: Collection<String> = emptyList()): Boolean = chatOn && !easyMode

    companion object {
        /**
         * Display settings saved as [raw] JSON. Settings saved before the overlay menu became the
         * default have no `tvMenu` and keep the left rail they had; new users (nothing saved) get
         * [TvMenuStyle.OVERLAY].
         */
        fun decode(json: kotlinx.serialization.json.Json, raw: String): DisplayPrefs {
            val obj = json.parseToJsonElement(raw) as? kotlinx.serialization.json.JsonObject
                ?: return json.decodeFromString(serializer(), raw)
            // (What this version can't read costs only itself.)
            val fixed = if ("tvMenu" in obj) obj
            else kotlinx.serialization.json.JsonObject(obj + ("tvMenu" to kotlinx.serialization.json.JsonPrimitive(TvMenuStyle.LEFT.name)))
            return dev.raven.core.settings.SettingsJson.decode(json, serializer(), fixed.toString()) ?: json.decodeFromJsonElement(serializer(), fixed)
        }
    }
}

/** Where the A–Z bar goes on TV library pages. */
@Serializable
enum class LetterBarPlace(val label: Words) {
    /** The side away from the menu rail (the right, unless the menu is on the right). */
    AUTO(words("dp_automatic")),
    LEFT(words("dp_left_side")),
    RIGHT(words("dp_right_side")),
    TOP(words("dp_above_titles")),
    OFF(words("dp_off")),
    ;

    /** Where it actually goes with the menu at [menu]: AUTO resolved, OFF as null. */
    fun resolve(menu: TvMenuStyle): LetterBarPlace? = when (this) {
        AUTO -> if (menu == TvMenuStyle.RIGHT) LEFT else RIGHT
        OFF -> null
        else -> this
    }
}

/** The corner of a title's caption on TV; [ALTERNATE] moves it side to side, row by row (or title by title). */
@Serializable
enum class CaptionCorner(val label: Words) {
    ALTERNATE(words("dp_alternate_sides")), TOP_LEFT(words("dp_top_left")), TOP_RIGHT(words("dp_top_right")), BOTTOM_LEFT(words("dp_bottom_left")), BOTTOM_RIGHT(words("dp_bottom_right")),
    /** Centred along the bottom, like a theatre programme (full art and showcases; rows one at a time keep it at the bottom left, beside their row). */
    BOTTOM_CENTRE(words("dp_bottom_centre"));

    /** Centred on the page rather than in a corner (see [BOTTOM_CENTRE]). */
    val centred: Boolean get() = this == BOTTOM_CENTRE

    /** Where it lands for a row (or title) at [place] in the page, with the row at [rowPlace]: (top, right side). */
    fun resolve(place: Int, rowPlace: RowPlace = RowPlace.BOTTOM): Pair<Boolean, Boolean> = when (this) {
        ALTERNATE -> (rowPlace == RowPlace.TOP) to (place % 2 == 1)
        TOP_LEFT -> true to false
        TOP_RIGHT -> true to true
        BOTTOM_LEFT -> false to false
        BOTTOM_RIGHT -> false to true
        BOTTOM_CENTRE -> false to false
    }
}

/** A title's caption on TV: [COMPACT] is the label, a smaller title and its facts, no description. */
@Serializable
enum class CaptionSize(val label: Words, val detail: Words) {
    NORMAL(words("dp_normal"), words("dp_title_facts_two_line")),
    COMPACT(words("dp_compact"), words("dp_smaller_title_facts_no")),
    /** The title's logo in place of its name (when it has one), its facts, no description. */
    MINIMAL(words("dp_minimal"), words("dp_title_s_logo_facts")),
}

/** Where the row in use sits, one row at a time: along the top or bottom, or as a column down the left or right. */
@Serializable
enum class RowPlace(val label: Words) {
    BOTTOM(words("dp_along_bottom")), TOP(words("dp_along_top")), LEFT(words("dp_down_left")), RIGHT(words("dp_down_right"));
    val horizontal get() = this == BOTTOM || this == TOP
}

/** How far the row in use runs: the page's full width (or height), or part of it. */
@Serializable
enum class RowExtent(val label: Words) { FULL(words("dp_full_length")), PARTIAL(words("dp_part_way")) }

/** Card corners on TV: rounded (the TV's own) or square, for poster walls with clean edges. */
@Serializable
enum class CardCorners(val label: Words) { ROUNDED(words("dp_rounded")), SQUARE(words("dp_square")) }

/** How Home opens on phones, tablets and Windows, and how its rows look until one is changed. Saved by name: never rename one. */
@Serializable
enum class MobileHome(val label: Words, val detail: Words) {
    LARGE_TITLE(words("dp_home_large_title"), words("dp_home_large_title_detail")),
    ARTWORK_ROWS(words("dp_home_artwork_rows"), words("dp_home_artwork_rows_detail"));

    /** A built-in row's look on this Home until the user picks one for it. */
    fun display(row: MediaRow): RowDisplay = when (this) {
        LARGE_TITLE -> row.defaultDisplay.copy(showTitles = true)
        ARTWORK_ROWS -> ArtworkFirst.display(row)
    }
}

/**
 * How a library's full list is laid out on phones, tablets, iPhone, iPad and desktop: [FIXED] pins
 * the bar at the top, [SCROLLING] lets it go as the posters scroll. Each list's
 * own ([BrowseOptions.gridLayout]). (TV's own two
 * layouts are [DisplayPrefs.tvGridDetails].)
 */
@Serializable
enum class GridLayout(val label: Words, val phoneDetail: Words) {
    FIXED(words("dp_fixed_grid"), words("dp_tabs_sort_filters_bar")),
    SCROLLING(words("dp_scrolling_grid"), words("dp_tabs_bar_scroll_away")),
}

/** The gap between cards in a row on TV, in dp. */
@Serializable
enum class CardSpacing(val label: Words, val dp: Int) { TIGHT(words("dp_tight"), 8), NORMAL(words("dp_normal"), 18), ROOMY(words("dp_roomy"), 30) }

/**
 * How large words are on every screen, on top of the device's own text size. On the phone everything
 * grows a little with them ([phoneScale]: touch targets, spacing) and words more so ([phoneText]);
 * TV screens are laid out for a fixed width, so only their words grow ([tvText]).
 */
@Serializable
enum class TextSize(val label: Words, val tvText: Float, val phoneScale: Float, val phoneText: Float) {
    STANDARD(words("dp_text_standard"), 1f, 1f, 1f),
    LARGE(words("dp_text_large"), 1.2f, 1.1f, 1.15f),
    LARGER(words("dp_text_larger"), 1.35f, 1.15f, 1.3f);

    /** The next one, back to the first after the last (the TV's line steps through them). */
    fun next(): TextSize = entries[(ordinal + 1) % entries.size]
}

/** How far into something you are, on cards. */
@Serializable
enum class ProgressStyle(val label: Words) { BAR(words("dp_bar")), CIRCLE(words("dp_circle")), NONE(words("dp_none")) }

/**
 * How the focused card shows on TV. The theme's own (the default) draws the app theme's focus mark
 * (core `look/FocusMark`); Grow is the TV's own way; the others keep rows still.
 */
@Serializable
enum class FocusStyle(val label: Words, val note: Words) {
    THEME(words("dp_theme_s_own"), words("dp_focus_as_theme_shows_it")),
    GROW(words("dp_grow"), words("dp_focused_card_grows_little")),
    OUTLINE(words("dp_outline"), words("dp_white_frame_nothing_moves")),
    GLOW(words("dp_glow"), words("dp_soft_glow_accent_colour")),
    LIFT(words("dp_lift"), words("dp_rises_slightly_shadow_under")),
}

/** How a TV page lays out its rows. */
@Serializable
enum class PageArrangement(val label: Words, val note: Words) {
    /** The focused title fills the screen; Left/Right step through a row, Up/Down change rows. */
    FULL_ART(words("dp_full_art"), words("dp_one_title_time_across")),

    /** The row in use as a strip of cards, the focused title's picture around it, the caption in a corner. */
    ROWS(words("dp_rows_one_time"), words("dp_row_use_picture_around")),

    /** Every row down the page, the focused title's summary at the top. */
    STACKED(words("dp_stacked_rows"), words("dp_every_row_down_page")),

    /** One row at a time, the words always in one place above it, the picture fading in from the far side ([Steady]). */
    STEADY(words("dp_steady"), words("dp_steady_note")),
    ;

    val fullArt get() = this == FULL_ART
    val oneAtATime get() = this == ROWS || this == STEADY
    val stacked get() = this == STACKED
    fun next() = entries[(ordinal + 1) % entries.size]
}

@Serializable
enum class TvMenuStyle(val label: Words, val detail: Words) {
    /** Nothing on screen until called: a pop-up card of big tiles in the middle of the dimmed page (the default). */
    OVERLAY(words("dp_overlay"), words("dp_nothing_screen_while_you")),
    /** The side rail: hidden until called, then a column of icons and words at the edge, over the page. */
    LEFT(words("dp_side_rail"), words("dp_hidden_until_you_move")),
    RIGHT(words("dp_side_rail"), words("dp_hidden_until_you_move_2")),
    TOP(words("dp_top_bar"), words("dp_bar_top_while_you")),
    /** Kept so older saved settings still read; shown as Top/Bottom with "Fade in" on. */
    FADE(words("dp_fade"), words("dp_top_bottom_hidden_until")),
    RADIAL(words("dp_dial"), words("dp_rings_destinations_straight_up")),
    ;

    /** The side rail, on either side. */
    val rail: Boolean get() = this == LEFT || this == RIGHT

    /**
     * Search, Settings and Switch user leave the menu's stops: on the rail they live in the profile
     * corner (top right of every page), on the overlay in the pop-up's top row (Search and the
     * avatar, whose panel has Switch user and Settings), on the bar at its end. The dial keeps them.
     */
    val cornerStops: Boolean get() = this != RADIAL
}

/**
 * Which arrow at the page's edge opened the overlay pop-up (`DisplayPrefs.tvPopupKey`); stored by name.
 * No longer read: the overlay opens as the dial does (Menu, or Up past the page's top). Kept so saved
 * settings still read.
 */
@Serializable
enum class PopupKey(val label: Words) { LEFT(words("dp_left")), RIGHT(words("dp_right")), UP(words("dp_up")) }

@Serializable
/** A details page's layout: the title and its facts at the left (standard), centred like a theatre programme, or with the file's technical facts in a panel of their own. */
enum class DetailsLayout(val label: Words, val detail: Words) {
    STANDARD(words("dp_details_standard"), words("dp_details_standard_detail")),
    CENTRED(words("dp_details_centred"), words("dp_details_centred_detail")),
    CATALOGUE(words("dp_details_catalogue"), words("dp_details_catalogue_detail")),
}

/** A show's page: its rows one under another, or one of the arrangements beside. Saved by name: never rename one. */
@Serializable
enum class ShowLayout(val label: Words, val detail: Words) {
    CLASSIC(words("dp_show_classic"), words("dp_show_classic_detail")),
    CINEMATIC(words("dp_show_cinematic"), words("dp_show_cinematic_detail")),
    POSTER(words("dp_show_poster"), words("dp_show_poster_detail")),
    MAGAZINE(words("dp_show_magazine"), words("dp_show_magazine_detail")),
}

/** A season's page: its episodes one under another, or another arrangement. Saved by name: never rename one. */
@Serializable
enum class SeasonLayout(val label: Words, val detail: Words) {
    CLASSIC(words("dp_season_classic"), words("dp_season_classic_detail")),
    LIST(words("dp_season_list"), words("dp_season_list_detail")),
    TIMELINE(words("dp_season_timeline"), words("dp_season_timeline_detail")),
    GRID(words("dp_season_grid"), words("dp_season_grid_detail")),
}

enum class CardTitles(val label: Words) { BY_ROW(words("dp_each_row_set")), ALWAYS(words("dp_always")), NEVER(words("dp_never")) }

/** What an episode's card shows. Saved by name: never rename one. */
@Serializable
enum class EpisodePictures(val label: Words) { SHOW(words("dp_show_s_poster")), OWN(words("dp_episode_s_own_picture")) }

/** [item] as its card pictures it: an episode by its show unless the episode's own picture is chosen. */
fun DisplayPrefs.cardPicture(item: MediaItem): MediaItem =
    if (episodePictures == EpisodePictures.SHOW) item.showPictured() else item

/** Where the accent colour comes from. */
@Serializable
enum class AccentMode(val label: Words, val argb: Long?) {
    THEME(words("dp_theme_s_own"), null),
    ARTWORK(words("dp_from_artwork"), null),
    AMBER(words("dp_amber"), 0xFFE8A33D),
    CRIMSON(words("dp_crimson"), 0xFFE5484D),
    TEAL(words("dp_teal"), 0xFF2EC4B6),
    VIOLET(words("dp_violet"), 0xFF9B7BFF),
    SKY(words("dp_sky"), 0xFF5AB0FF),
}

/**
 * The facts line about [item], every screen's (cards' captions, details pages, lists, show views,
 * both apps): year, age rating, runtime, when it would end, ratings and quality labels, each only as
 * What's shown has it. [ratings] false leaves both ratings out (a row's look can); [endsAt] formats
 * the clock time something started now would end, given how long is left (the app's clock and
 * format), null leaving the end time out.
 */
fun DisplayPrefs.facts(item: MediaItem, ratings: Boolean = true, endsAt: ((remainingMs: Long) -> String)? = null): List<Words> = buildList {
    yearOf(item)?.let { add(Words.plain(it)) }
    if (officialRating) item.officialRating?.let { add(Words.plain(it)) }
    val length = item.runtimeMs?.takeIf { it > 0 && item.kind != ItemKind.SERIES }
    if (runtime) length?.let { add(formatRuntime(it)) }
    if (endTime && endsAt != null) length?.let { add(words("dp_ends_at", endsAt((it - item.user.positionMs).coerceAtLeast(0)))) }
    if (ratings) ratingsOf(item).forEach { add(it) }
    if (qualityBadges) item.badges.forEach { add(Words.plain(it)) }
}

/** [item]'s year as What's shown has it: a show's run ("2021–2024"), else its year; null when years are off or unknown. */
fun DisplayPrefs.yearOf(item: MediaItem): String? {
    if (!year) return null
    val start = item.productionYear ?: return null
    return if (item.kind == ItemKind.SERIES && item.endYear != null && item.endYear != start) "$start–${item.endYear}" else "$start"
}

/** [item]'s ratings as What's shown has them: "★ 7.8" and "91% critics". */
fun DisplayPrefs.ratingsOf(item: MediaItem): List<Words> = listOfNotNull(
    item.communityRating?.takeIf { communityRating }?.let { Words.plain("★ ${formatOneDecimal(it.toDouble())}") },
    item.criticRating?.takeIf { criticRating }?.let { words("dp_critics", it.toInt()) },
)

/** A label shown on artwork or a details page for picture and sound quality. */
object QualityBadges {
    /**
     * Badges from a video's size and streams: "4K" or "HD", the HDR format, and notable audio.
     * [videoRange] is Jellyfin's range type (HDR10, DOVI...), [audioCodecs] with profiles/titles.
     */
    fun of(width: Int?, height: Int?, videoRange: String?, audio: List<AudioInfo>): List<String> = buildList {
        val w = width ?: 0
        val h = height ?: 0
        when {
            w >= 3200 || h >= 2000 -> add("4K")
            w >= 1200 || h >= 700 -> add("HD")
        }
        val range = videoRange.orEmpty()
        when {
            range.startsWith("DOVI") -> add("Dolby Vision")
            range == "HDR10Plus" -> add("HDR10+")
            range == "HDR10" || range == "HDR" -> add("HDR")
            range == "HLG" -> add("HLG")
        }
        val text = audio.joinToString(" ") { "${it.codec} ${it.profile.orEmpty()} ${it.title.orEmpty()}" }.lowercase()
        when {
            "atmos" in text -> add("Atmos")
            "dts:x" in text || "dts-x" in text -> add("DTS:X")
            "truehd" in text -> add("TrueHD")
        }
        audio.maxOfOrNull { it.channels ?: 0 }?.let { ch ->
            when {
                ch >= 8 -> add("7.1")
                ch >= 6 -> add("5.1")
            }
        }
    }

    data class AudioInfo(val codec: String?, val profile: String?, val title: String?, val channels: Int?)
}
