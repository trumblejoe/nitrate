package dev.raven.core.pages

import dev.raven.core.words.Words
import dev.raven.core.words.words

/**
 * How much is written about titles, in one choice (TV Customize → Information): each level sets the facts of What's
 * shown together. Marks on cards, logos and a details page's own parts aren't facts, and stay as they are.
 */
enum class InformationLevel(val label: Words, val detail: Words) {
    MINIMAL(words("info_minimal"), words("info_minimal_detail")),
    STANDARD(words("info_standard"), words("info_standard_detail")),
    EVERYTHING(words("info_everything"), words("info_everything_detail"));

    fun apply(prefs: DisplayPrefs): DisplayPrefs {
        val more = this != MINIMAL
        val all = this == EVERYTHING
        return prefs.copy(
            year = true, runtime = true,
            officialRating = more, communityRating = more, genres = more, overview = more,
            criticRating = all, endTime = all, tagline = all, qualityBadges = all,
        )
    }

    companion object {
        /** The level [prefs] are at, or null once single facts were chosen. */
        fun matching(prefs: DisplayPrefs): InformationLevel? = entries.firstOrNull { it.apply(prefs) == prefs }
    }
}
