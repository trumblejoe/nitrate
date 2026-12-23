package dev.nitrate.core.pages

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
/**
 * One section of a page: what the TV menu offers under the page's stop (the overlay's right side,
 * the rail's indented lines, the top bar's second row, the dial's centre) and what the phone's page
 * name opens. Sections replace the tabs pages used to draw on themselves.
 *
 * A library's sections are its tabs ([LibraryTabs], saved per library under `tabs:<libraryId>`, the
 * same stored list and ids as before), with a music library's All split into Albums and Artists.
 * Home's are Home itself, then the custom pages pinned to it ([CustomPage.pinned]), then the
 * playlists pinned to it ([DisplayPrefs.homePlaylists], ids `playlist:<id>`).
 */
data class PageSection(
    /** Stable within its page: a library tab's id, `artists`, `home`, a custom page's id or `playlist:<id>`. */
    val id: String,
    val label: Words,
    /** The library tab it shows, on a library page. */
    val tab: LibraryTab? = null,
    /** A music library's Artists list (All shown by artist). */
    val artists: Boolean = false,
    /** The custom page pinned to Home it shows. */
    val customPageId: String? = null,
    /** The playlist pinned to Home it shows. */
    val playlistId: String? = null,
) {
    val isHome: Boolean get() = id == HOME
    companion object {
        const val HOME = "home"
        const val ARTISTS = "artists"
        const val PLAYLIST_PREFIX = "playlist:"
    }
}

object PageSections {
    /** The keys of every built-in section name (tab kinds, Albums, Artists, Home), to write them outside composition. */
    val labelKeys: Array<String>
        get() = (LibraryTabKind.entries.map { it.label } + listOf(words("psec_albums"), words("psec_artists"), words("psec_home"))).map { it.key }.toTypedArray()

    /** A library's sections in the user's order: its shown tabs, a music library's All as Albums and Artists. */
    fun forLibrary(saved: List<LibraryTab>, hasRecommended: Boolean, music: Boolean = false): List<PageSection> =
        LibraryTabs.shown(LibraryTabs.resolve(saved, hasRecommended, music)).flatMap { tab ->
            if (music && tab.kind == LibraryTabKind.ALL) listOf(
                PageSection(tab.id, tab.title?.takeIf { it.isNotBlank() }?.let { Words.plain(it) } ?: words("psec_albums"), tab = tab),
                PageSection(PageSection.ARTISTS, words("psec_artists"), tab = tab, artists = true),
            ) else listOf(PageSection(tab.id, tab.label, tab = tab))
        }

    /** Home's sections: Home, then the pages pinned to it, then the playlists pinned to it. */
    fun forHome(customPages: List<CustomPage>, homePlaylists: Map<String, String>): List<PageSection> =
        listOf(PageSection(PageSection.HOME, words("psec_home"))) +
            customPages.filter { it.pinned }.map { PageSection(it.id, Words.plain(it.title), customPageId = it.id) } +
            homePlaylists.map { (id, name) -> PageSection(PageSection.PLAYLIST_PREFIX + id, Words.plain(name), playlistId = id) }

    /** The section [by] steps from [current] (Channel and Page keys); null past either end or for an unknown one. */
    fun step(sections: List<PageSection>, current: String, by: Int): PageSection? {
        val at = sections.indexOfFirst { it.id == current }
        if (at < 0) return null
        return sections.getOrNull(at + by)
    }

    /** The section showing: [current] while the page still has it, else the first. */
    fun showing(sections: List<PageSection>, current: String?): PageSection? =
        sections.firstOrNull { it.id == current } ?: sections.firstOrNull()

    /**
     * Whether the rail and the dial show a stop's sections: a page with more than one,
     * when it's the page open, or every such page with "Show every library's sections" (not in easy
     * mode). The overlay's two columns show the focused stop's sections whatever this says; the
     * top bar shows none (the page's own switcher has them).
     */
    fun shownInMenu(prefs: DisplayPrefs, isCurrentPage: Boolean, count: Int): Boolean =
        count > 1 && (isCurrentPage || (prefs.tvMenuShowAllSections && !prefs.easyMode))
}
