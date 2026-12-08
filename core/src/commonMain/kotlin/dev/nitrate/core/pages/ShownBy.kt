package dev.nitrate.core.pages

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
/**
 * What a row's or page's look can't show because the display profile's What's shown hides it (or,
 * for card titles, sets it for every row): the note each such option carries, else null. What's
 * shown is the base; a look only hides more.
 */
object ShownBy {
    fun titles(prefs: DisplayPrefs): Words? = when (prefs.cardTitles) {
        CardTitles.BY_ROW -> null
        CardTitles.ALWAYS -> words("shownby_always_titles_under_cards")
        CardTitles.NEVER -> words("shownby_off_titles_under_cards")
    }
    fun logos(prefs: DisplayPrefs): Words? = if (prefs.logos) null else words("shownby_off_what_s_shown")
    fun ratings(prefs: DisplayPrefs): Words? = if (prefs.communityRating || prefs.criticRating) null else words("shownby_off_what_s_shown")
    fun overview(prefs: DisplayPrefs): Words? = if (prefs.overview) null else words("shownby_off_what_s_shown")
}
