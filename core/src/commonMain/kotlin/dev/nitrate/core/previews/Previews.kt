package dev.nitrate.core.previews

import dev.nitrate.core.model.MediaItem

/**
 * Previews (docs/features/browsing.md "Previews"): the trailers Jellyfin already knows, one after
 * another with sound, full screen. Nothing is made or kept for it: a trailer file beside the title
 * plays as it is (no converting on the server), and a title with only a web trailer shows its
 * artwork with a button that opens the link. Asked of the server only while the page is open.
 */
object Previews {
    /** How many titles one visit asks for. */
    const val TITLES = 60

    /** How long a title whose trailer can't play here (web only, or a file that fails) stays before moving on. */
    const val STILL_MS = 12_000L

    /** Whether [item]'s trailer plays on the page (a file on the server). */
    fun playsHere(item: MediaItem): Boolean = item.localTrailerCount > 0

    /** [item]'s web trailer, opened outside the app, or null. */
    fun webTrailer(item: MediaItem): String? = item.remoteTrailers.firstOrNull()?.url

    /**
     * The order a visit plays [titles] in: those whose trailer plays here first, then those with only
     * a web trailer; within each, titles not yet watched before watched ones, each part [shuffled]
     * so every visit is different. Titles with no trailer at all are left out.
     */
    fun order(titles: List<MediaItem>, shuffled: (List<MediaItem>) -> List<MediaItem> = { it.shuffled() }): List<MediaItem> {
        val withTrailer = titles.distinctBy { it.id }.filter { playsHere(it) || webTrailer(it) != null }
        val (here, web) = withTrailer.partition(::playsHere)
        fun part(list: List<MediaItem>) = list.partition { !it.user.played }.let { (fresh, seen) -> shuffled(fresh) + shuffled(seen) }
        return part(here) + part(web)
    }

    /** The title after [index] in a list of [count], round again from the start. */
    fun next(index: Int, count: Int): Int = if (count == 0) 0 else (index + 1) % count

    /** The title before [index], round from the end. */
    fun previous(index: Int, count: Int): Int = if (count == 0) 0 else (index - 1 + count) % count
}
