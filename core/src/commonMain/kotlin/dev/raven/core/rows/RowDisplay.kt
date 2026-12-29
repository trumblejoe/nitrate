package dev.raven.core.rows

import dev.raven.core.words.Words
import dev.raven.core.words.words
import kotlinx.serialization.Serializable
import dev.raven.core.model.MediaItem

/** How a row of items is drawn. Each style picks its own image type and aspect ratio. */
@Serializable
enum class RowStyle(val label: Words, val detail: Words) {
    /** 2:3 Primary images. */
    POSTER(words("rowstyle_poster"), words("rowstyle_poster_detail")),

    /** 16:9 Thumb images, falling back to backdrops. */
    WIDE(words("rowstyle_wide"), words("rowstyle_wide_detail")),

    /** Retired: shown as [WIDE] (see [RowDisplay.normalized]); kept so saved settings still read. */
    SHOWCASE(words("rowstyle_showcase"), words("rowstyle_wide_detail")),

    /** Retired: shown as [WIDE] with its cards hidden (see [RowDisplay.normalized]). */
    FULL_SHOWCASE(words("rowstyle_full_showcase"), words("rowstyle_wide_detail")),

    /** A tilted strip of film; the frame in the gate (focused, or centred on a phone) is named below it. */
    FILM_STRIP(words("rowstyle_film_strip"), words("rowstyle_film_strip_detail")),

    /** Two titles to a card, split by a lightning bolt; pick a side. */
    LIGHTNING(words("rowstyle_lightning"), words("rowstyle_lightning_detail")),

    /** Half colour, half monochrome under tattoo-like linework, with the title up the edge. */
    CRESSIDA(words("rowstyle_cressida"), words("rowstyle_cressida_detail")),
    ;

    /** Moves through the styles that can be chosen, round from the last to the first. */
    fun step(by: Int): RowStyle {
        val i = choices.indexOf(this).let { if (it < 0) choices.indexOf(WIDE) else it }
        return choices[(i + by).mod(choices.size)]
    }

    companion object {
        /** The styles offered in pickers, Fast-forward/Rewind and the row menus. */
        val choices: List<RowStyle> = listOf(POSTER, WIDE, FILM_STRIP, LIGHTNING, CRESSIDA)
    }
}

/** Shapes the decorative row styles share, so the phone and TV draw them alike. Fractions of the card. */
object RowArt {
    /** The lightning bolt from top to bottom, as (x, y) fractions. */
    val bolt: List<Pair<Float, Float>> = listOf(0.60f to 0f, 0.43f to 0.34f, 0.61f to 0.38f, 0.36f to 0.70f, 0.55f to 0.73f, 0.41f to 1f)

    /** Where the bolt crosses height [y] (0–1), for telling which side a touch landed on. */
    fun boltX(y: Float): Float {
        for (i in 0 until bolt.lastIndex) {
            val (x0, y0) = bolt[i]
            val (x1, y1) = bolt[i + 1]
            if (y in minOf(y0, y1)..maxOf(y0, y1) && y1 != y0) return x0 + (x1 - x0) * (y - y0) / (y1 - y0)
        }
        return bolt.last().first
    }

    /** Cressida: where colour gives way to the marked side, and how far the seam bows. */
    const val CRESSIDA_SPLIT = 0.47f
    const val CRESSIDA_BOW = 0.08f
}

@Serializable
enum class RowSize(val label: Words, val posterHeightDp: Int, val wideHeightDp: Int, val bannerHeightDp: Int) {
    SMALL(words("rowsize_small"), 180, 120, 160),
    MEDIUM(words("rowsize_medium"), 220, 150, 220),
    LARGE(words("rowsize_large"), 280, 190, 300),
}

/** Per-row display options. Anything left at the row's default is not stored. */
@Serializable
data class RowDisplay(
    val style: RowStyle = RowStyle.POSTER,
    val size: RowSize = RowSize.MEDIUM,
    val showTitles: Boolean = false,
    val showcase: ShowcaseOptions = ShowcaseOptions(),
    /** The linework over a Cressida row's marked side. */
    val ink: CressidaInk = CressidaInk.IVY,
    /** How the ink is coloured: picked per card from its artwork, the app accent, or [inkArgb]. */
    val inkTint: InkTint = InkTint.SMART,
    /** The ink colour when [inkTint] is CUSTOM (ARGB). */
    val inkArgb: Long = InkPalette.GOLD,
    /** What a card does when clicked (posters and wide cards). */
    val clickEffect: dev.raven.core.effects.ClickEffect = dev.raven.core.effects.ClickEffect.NONE,
    /** What now and then happens to a card while browsing, and how often. */
    val cardSpark: dev.raven.core.effects.CardSpark = dev.raven.core.effects.CardSpark.NONE,
    val sparkRate: dev.raven.core.effects.SparkRate = dev.raven.core.effects.SparkRate.SOMETIMES,
    /**
     * Artwork only: false hides the cards, leaving the focused title's picture as the page's
     * background with its caption, stepped through with ◀▶ (what Full Showcase was).
     */
    val cards: Boolean = true,
    /** TV: this row's caption (for the title in focus); null = the page's (`DisplayPrefs.tvCaptionSize`). */
    val captionSize: dev.raven.core.pages.CaptionSize? = null,
    /** Reaching the end of the row fetches more of it (rows that can say how: [MediaRow.more]). */
    val loadMore: Boolean = false,
    /** Past the last card ◀▶ go round to the first (and back from the first to the last). */
    val wrapRound: Boolean = false,
    /** Titles under the cards only on the focused one (with [showTitles]); the room is kept so nothing moves. */
    val titlesOnFocus: Boolean = false,
    /** Wide cards: the title's logo over its picture instead of words under it (words when there's no logo). */
    val logoCards: Boolean = false,
) {
    /**
     * The look [by] places on, round the list: each style in [RowStyle.choices], Artwork followed by
     * Artwork with its cards hidden (Fast-forward/Rewind and the Edit page's quick choice).
     */
    fun stepped(by: Int): RowDisplay {
        val looks = RowStyle.choices.flatMap { if (it == RowStyle.WIDE) listOf(it to true, it to false) else listOf(it to true) }
        val now = normalized()
        val i = looks.indexOf(now.style to (now.cards || now.style != RowStyle.WIDE)).coerceAtLeast(0)
        val (style, cards) = looks[(i + by).mod(looks.size)]
        return now.copy(style = style, cards = cards)
    }

    /** What the style is called, the cards-hidden form of Artwork included. */
    val styleLabel: Words get() = if (cardsHidden) words("rowstyle_cards_hidden") else style.label

    /** Artwork with its cards hidden: one title at a time over the page's background. */
    val cardsHidden: Boolean get() = style == RowStyle.WIDE && !cards

    /**
     * The retired showcase styles as they show now, the stored value left as it is: Showcase is
     * plain Artwork, Full Showcase is Artwork with the cards hidden.
     */
    fun normalized(): RowDisplay = when (style) {
        RowStyle.SHOWCASE -> copy(style = RowStyle.WIDE)
        RowStyle.FULL_SHOWCASE -> copy(style = RowStyle.WIDE, cards = false)
        else -> this
    }
}

@Serializable
enum class InkTint(val label: Words) {
    /** Chosen from each card's artwork so it stands out without clashing. */
    SMART(words("inktint_smart")),
    ACCENT(words("inktint_accent")),
    CUSTOM(words("inktint_custom")),
}

/** Designs for the Cressida style's ink. */
@Serializable
enum class CressidaInk(val label: Words) {
    IVY(words("cressida_ivy")),
    TRIBAL(words("cressida_tribal")),
    DRAGON(words("cressida_dragon")),
    WESTERN_DRAGON(words("cressida_western_dragon")),
    CONSTELLATION(words("cressida_constellation")),
    WAVES(words("cressida_waves")),
    DECO(words("cressida_deco")),
    MAGIC(words("cressida_magic")),
    SONGBIRD(words("cressida_songbird")),
    FLAMES(words("cressida_flames")),
    PHOENIX(words("cressida_phoenix")),
    GEOMETRY(words("cressida_geometry")),
    THORNS(words("cressida_thorns")),
    CIRCUIT(words("cressida_circuit")),
    ;

    companion object {
        /** The designs offered first wherever one is chosen; the rest are under More designs. */
        val RECOMMENDED = listOf(IVY, WAVES, DECO, CONSTELLATION, SONGBIRD)
    }
}

@Serializable
data class ShowcaseOptions(
    val showLogo: Boolean = true,
    val showDetails: Boolean = true,
    val showRatings: Boolean = true,
    val showOverview: Boolean = true,
    /** Off the last item to the first and the first to the last, except towards a menu rail on that side. */
    val infiniteScroll: Boolean = true,
    /** Cycle through an item's backdrops while it is shown. */
    val rotateArtwork: Boolean = false,
)

/** The phone Home's Artwork rows (`pages/MobileHome`): poster rows as titled artwork. */
object ArtworkFirst {
    fun display(row: MediaRow): RowDisplay = when {
        row.defaultDisplay.style != RowStyle.POSTER -> row.defaultDisplay
        else -> row.defaultDisplay.copy(style = RowStyle.WIDE, showTitles = true)
    }
}

/**
 * A row on the home or a library page.
 * [key] is stable across app versions and is what display settings are saved against.
 */
@Serializable
data class MediaRow(
    val key: String,
    val title: Words,
    val items: List<MediaItem>,
    val defaultDisplay: RowDisplay,
    /** How to fetch more of this row (`MediaServer.moreOfRow`); null when it can't. */
    val more: RowMore? = null,
    /** Started titles and next episodes together (`ContinueAndNext`), wherever the row is shown. */
    val mixesNext: Boolean = false,
    /** Its cards say days ("Due tonight"): never kept past this moment (epoch ms), when the user's day turns. */
    val keepUntilMs: Long? = null,
)

/**
 * The request that made a row, opaque outside the server client (which alone knows its API), so
 * the row can be continued from where it ends.
 */
@Serializable
data class RowMore(val path: List<String>, val params: Map<String, String>)

/** View options for the Playlists library page. */
@Serializable
data class PlaylistLibraryView(
    val image: PlaylistTileImage = PlaylistTileImage.WIDE,
    /** Whether how far through each playlist is shows, and how; hidden, nothing on the page or a stack's says it. */
    val progress: PlaylistProgress = PlaylistProgress.BAR,
    val groupByTag: Boolean = false,
    /** Playlists that are versions of one series as one tile (core `playlists/PlaylistStacks`). */
    val stacks: Boolean = true,
)

@Serializable
enum class PlaylistTileImage(val label: Words, val columns: Int) {
    /** Thumb or backdrop, else stylized art from the primary image. */
    WIDE(words("pltile_wide"), 3),

    /** The playlist's square primary image (usually the server's collage). */
    SQUARE(words("pltile_square"), 6),
}

@Serializable
enum class PlaylistProgress(val label: Words) { NONE(words("plprogress_none")), COUNT(words("plprogress_count")), BAR(words("plprogress_bar")) }
