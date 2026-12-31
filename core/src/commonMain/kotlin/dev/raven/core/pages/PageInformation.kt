package dev.raven.core.pages

import kotlinx.serialization.Serializable

/**
 * What one page writes and marks about its titles, in place of every page's (`DisplayPrefs.pageInformation`): the whole
 * of it, so the page looks the same whatever every page's becomes. Taglines, cast and similar titles are only on a
 * title's page, and so are always every page's.
 */
@Serializable
data class PageInformation(
    val communityRating: Boolean = true,
    val criticRating: Boolean = true,
    val officialRating: Boolean = true,
    val year: Boolean = true,
    val runtime: Boolean = true,
    val endTime: Boolean = true,
    val genres: Boolean = true,
    val overview: Boolean = true,
    val qualityBadges: Boolean = true,
    val watchedMarks: Boolean = true,
    val unwatchedCounts: Boolean = true,
    val logos: Boolean = true,
    val progress: ProgressStyle = ProgressStyle.BAR,
    val episodePictures: EpisodePictures = EpisodePictures.SHOW,
) {
    private fun on(p: DisplayPrefs): DisplayPrefs = p.copy(
        communityRating = communityRating, criticRating = criticRating, officialRating = officialRating, year = year, runtime = runtime,
        endTime = endTime, genres = genres, overview = overview, qualityBadges = qualityBadges,
        watchedMarks = watchedMarks, unwatchedCounts = unwatchedCounts, logos = logos, episodePictures = episodePictures,
    ).withProgress(progress)

    companion object {
        fun of(p: DisplayPrefs) = PageInformation(
            p.communityRating, p.criticRating, p.officialRating, p.year, p.runtime, p.endTime, p.genres, p.overview, p.qualityBadges,
            p.watchedMarks, p.unwatchedCounts, p.logos, p.progress, p.episodePictures,
        )

        fun hasOwn(prefs: DisplayPrefs, pageKey: String): Boolean = PageLooks.ownerOf(pageKey) in prefs.pageInformation

        /** [prefs] as [pageKey]'s page sees them: its own information in the fields every screen reads. */
        fun forPage(prefs: DisplayPrefs, pageKey: String?): DisplayPrefs =
            pageKey?.let { prefs.pageInformation[PageLooks.ownerOf(it)] }?.on(prefs) ?: prefs

        /** The level [pageKey]'s page is at, or null once single facts were chosen. */
        fun level(prefs: DisplayPrefs, pageKey: String): InformationLevel? {
            val here = forPage(prefs, pageKey)
            return InformationLevel.entries.firstOrNull { of(it.apply(here)) == of(here) }
        }

        /** [change] made for [pageKey]'s page alone; one now the same as every page's is no longer its own. */
        fun change(prefs: DisplayPrefs, pageKey: String, change: (DisplayPrefs) -> DisplayPrefs): DisplayPrefs {
            val next = of(change(forPage(prefs, pageKey)))
            return if (next == of(prefs)) likeEveryPage(prefs, pageKey) else prefs.copy(pageInformation = prefs.pageInformation + (PageLooks.ownerOf(pageKey) to next))
        }

        /** [change] made for every page: pages with information of their own keep it. */
        fun changeEvery(prefs: DisplayPrefs, change: (DisplayPrefs) -> DisplayPrefs): DisplayPrefs =
            change(prefs).let { after -> after.copy(pageInformation = after.pageInformation.filterValues { it != of(after) }) }

        fun likeEveryPage(prefs: DisplayPrefs, pageKey: String): DisplayPrefs = prefs.copy(pageInformation = prefs.pageInformation - PageLooks.ownerOf(pageKey))
    }
}
