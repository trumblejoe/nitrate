package dev.nitrate.core.pages

/**
 * What a row's or page's look can't show because the display profile's What's shown hides it (or,
 * for card titles, sets it for every row): the note each such option carries, else null. What's
 * shown is the base; a look only hides more.
 */
object ShownBy {
    fun titles(prefs: DisplayPrefs): String? = when (prefs.cardTitles) {
        CardTitles.BY_ROW -> null
        CardTitles.ALWAYS -> "Always on: Titles under cards"
        CardTitles.NEVER -> "Off: Titles under cards"
    }
    fun logos(prefs: DisplayPrefs): String? = if (prefs.logos) null else "Off in What's shown"
    fun ratings(prefs: DisplayPrefs): String? = if (prefs.communityRating || prefs.criticRating) null else "Off in What's shown"
    fun overview(prefs: DisplayPrefs): String? = if (prefs.overview) null else "Off in What's shown"
}
