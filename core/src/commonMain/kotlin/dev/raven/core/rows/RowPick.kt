package dev.raven.core.rows

import dev.raven.core.words.Words
import dev.raven.core.words.words

/** The looks of rows offered first (TV Customize → Rows), each a style with its size and titles in one choice; everything else a row can do is under Fine-tune. */
enum class RowPick(val label: Words, val detail: Words) {
    POSTERS(words("rowpick_posters"), words("rowpick_posters_detail")),
    LARGE_POSTERS(words("rowpick_large_posters"), words("rowpick_large_posters_detail")),
    ARTWORK_TITLES(words("rowpick_artwork_titles"), words("rowpick_artwork_titles_detail")),
    ARTWORK_LOGOS(words("rowpick_artwork_logos"), words("rowpick_artwork_logos_detail")),
    ONE_TITLE(words("rowpick_one_title"), words("rowpick_one_title_detail"));

    /** [on] with this look, its other choices (effects, load more) kept. */
    fun apply(on: RowDisplay): RowDisplay = when (this) {
        POSTERS -> on.copy(style = RowStyle.POSTER, size = RowSize.MEDIUM)
        LARGE_POSTERS -> on.copy(style = RowStyle.POSTER, size = RowSize.LARGE)
        ARTWORK_TITLES -> on.copy(style = RowStyle.WIDE, cards = true, showTitles = true, logoCards = false)
        ARTWORK_LOGOS -> on.copy(style = RowStyle.WIDE, cards = true, logoCards = true)
        ONE_TITLE -> on.copy(style = RowStyle.WIDE, cards = false)
    }

    companion object {
        /** The one [display] is, or null (Film strip, small posters, artwork without its titles…). */
        fun matching(display: RowDisplay): RowPick? = display.normalized().let { d ->
            when {
                d.cardsHidden -> ONE_TITLE
                d.style == RowStyle.POSTER -> when (d.size) { RowSize.MEDIUM -> POSTERS; RowSize.LARGE -> LARGE_POSTERS; RowSize.SMALL -> null }
                d.style != RowStyle.WIDE -> null
                d.logoCards -> ARTWORK_LOGOS
                d.showTitles -> ARTWORK_TITLES
                else -> null
            }
        }
    }
}
