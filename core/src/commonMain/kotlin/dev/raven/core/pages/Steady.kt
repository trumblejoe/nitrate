package dev.raven.core.pages

import dev.raven.core.rows.MediaRow
import dev.raven.core.rows.RowDisplay
import dev.raven.core.rows.RowStyle

/**
 * The Steady frame, shared by a page of rows ([PageArrangement.STEADY]) and a details page
 * (`details/DetailsTop.STEADY`): the words always in the same place, what to press under them, and the artwork
 * in the far top corner fading into the page before it reaches either, so words never sit on a bright picture.
 */
object Steady {
    /** How much of the screen's width and height the artwork takes, from its top corner. */
    const val ART_SHARE = 0.875f

    /** The artwork's fade on the words' side: (where across the picture, how much of the page's ground covers it). */
    val ART_SIDE = listOf(0f to 1f, 0.14f to 0.86f, 0.28f to 0.55f, 0.52f to 0f)

    /** The artwork's fade at its foot, where the cards or buttons are. */
    val ART_BOTTOM = listOf(0.52f to 0f, 0.84f to 0.72f, 1f to 1f)

    /**
     * A softer shade over the picture just where the words are (the top of the picture stays clear), so quiet words read even over white:
     * (where out from the words' edge, how dark), its reach across the picture, how tall it is for its width and
     * how far down it sits. It eases off slowly, so no edge shows.
     */
    val WORDS_SHADE = listOf(0f to 0.74f, 0.45f to 0.7f, 0.62f to 0.56f, 0.78f to 0.3f, 0.9f to 0.1f, 1f to 0f)
    const val WORDS_SHADE_REACH = 0.8f
    const val WORDS_SHADE_TALL = 0.45f
    const val WORDS_SHADE_AT = 0.6f

    /**
     * A list of titles in the frame ([BrowseView.STEADY]): its artwork is small, in the corner over the words, as
     * the posters have the rest: its share of the screen, and how much of it is kept (where, how much) down and across.
     * It's fainter along the top, under the page's name, and nearly gone where the words start.
     */
    const val CORNER_WIDE = 0.44f
    const val CORNER_TALL = 0.5f
    val CORNER_DOWN = listOf(0f to 0.3f, 0.3f to 0.9f, 0.5f to 0.85f, 0.8f to 0.16f, 1f to 0f)
    val CORNER_ACROSS = listOf(0f to 0.85f, 0.4f to 1f, 0.75f to 0.4f, 0.92f to 0f)

    /**
     * The view a library's other lists (Collections, music playlists) open in until one is chosen there: posters, or
     * Steady where the libraries themselves are ([DisplayPrefs.libraryView]), so the tabs of one library match.
     */
    fun listView(prefs: DisplayPrefs): BrowseView = if (prefs.libraryView == BrowseView.STEADY) BrowseView.STEADY else BrowseView.GRID

    /** The side a list of titles keeps its words on (true: the right, as the page's caption corner says). */
    fun listWordsEnd(prefs: DisplayPrefs): Boolean = prefs.tvCaptionCorner == CaptionCorner.BOTTOM_RIGHT || prefs.tvCaptionCorner == CaptionCorner.TOP_RIGHT

    /**
     * The side a page of rows keeps its words on (true: the right), or null where the page isn't in the Steady
     * frame: another arrangement, or a caption corner or row position chosen that the frame has no room for
     * (it's then laid out as rows one at a time, the caption keeping to one side).
     */
    fun wordsEnd(prefs: DisplayPrefs): Boolean? = when {
        prefs.tvArrangement != PageArrangement.STEADY || prefs.tvRowPlace != RowPlace.BOTTOM -> null
        prefs.tvCaptionCorner == CaptionCorner.TOP_LEFT || prefs.tvCaptionCorner == CaptionCorner.TOP_RIGHT -> null
        else -> prefs.tvCaptionCorner == CaptionCorner.BOTTOM_RIGHT
    }

    /** A row's look on a Steady page until the user picks one for it: wide cards with no words under them (the frame has them). */
    fun display(row: MediaRow): RowDisplay = row.defaultDisplay.normalized().let {
        it.copy(style = if (it.style == RowStyle.POSTER) RowStyle.WIDE else it.style, showTitles = false)
    }

    /** [rows] with the looks they start from in [prefs]' arrangement (the look chosen for every row, when there is one, is kept). */
    fun rows(prefs: DisplayPrefs, rows: List<MediaRow>): List<MediaRow> =
        if (prefs.tvArrangement != PageArrangement.STEADY || prefs.rowLook != null) rows else rows.map { it.copy(defaultDisplay = display(it)) }
}
