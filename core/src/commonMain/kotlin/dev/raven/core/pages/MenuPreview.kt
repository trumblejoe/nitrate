package dev.raven.core.pages

import dev.raven.core.model.MediaItem
import dev.raven.core.rows.MediaRow

/**
 * The titles a page's preview shows in the TV menu's pop-up: what's waiting there for the user
 * rather than a random sample. From the rows last loaded for the page, as it shows them: titles in
 * progress first (its Continue Watching row, and any title part watched), then Next Up, then
 * Recently Added (newest first); only after those, a handful picked at random from the rest, a
 * different handful each time the menu opens.
 */
object MenuPreview {
    /** Why a title is in the preview: the apps name it under the row and mark progress. */
    enum class Why { IN_PROGRESS, NEXT_UP, RECENT, PICKED }

    data class Pick(val item: MediaItem, val why: Why)

    /** A page's titles for the preview: [leading] in order, then [rest] to pick from at random. */
    data class Pool(val leading: List<Pick> = emptyList(), val rest: List<MediaItem> = emptyList()) {
        val isEmpty: Boolean get() = leading.isEmpty() && rest.isEmpty()

        /**
         * [count] titles: [leading] first, then [rest] shuffled with [seed] (the same seed gives the
         * same handful, so moving back to a section while the menu is open shows what it showed).
         */
        fun pick(count: Int, seed: Int): List<Pick> {
            val first = leading.take(count)
            if (first.size == count) return first
            val taken = first.map { it.item.id }.toSet()
            val more = rest.filter { it.id !in taken }.shuffled(kotlin.random.Random(seed)).take(count - first.size)
            return first + more.map { Pick(it, Why.PICKED) }
        }

        /** This pool, or [other] where this one has nothing. */
        fun or(other: Pool): Pool = if (isEmpty) other else this
    }

    /** At most this many titles kept in a pool's [Pool.rest]. */
    const val REST_KEPT = 60

    /** A pool from [rows] (the page's shown rows, in the user's order). */
    fun pool(rows: List<MediaRow>): Pool {
        val seen = mutableSetOf<String>()
        val leading = mutableListOf<Pick>()
        fun add(items: List<MediaItem>, why: Why) = items.forEach { if (seen.add(it.id)) leading += Pick(it, why) }
        val all = rows.flatMap { it.items }
        // Continue Watching and Next Up in one row: each title by whether it's been started.
        val both = rows.filter { it.key.endsWith("/continue_and_next") }
        add(rows.filter { it.kind() == Why.IN_PROGRESS }.flatMap { it.items } + both.flatMap { it.items }.filter(dev.raven.core.rows.ContinueAndNext::started) + all.filter { it.user.positionMs > 0 && !it.user.played }, Why.IN_PROGRESS)
        add(rows.filter { it.kind() == Why.NEXT_UP }.flatMap { it.items } + both.flatMap { it.items }, Why.NEXT_UP)
        add(rows.filter { it.kind() == Why.RECENT }.flatMap { it.items }, Why.RECENT)
        val rest = all.filter { it.id !in seen }.distinctBy { it.id }.take(REST_KEPT)
        return Pool(leading, rest)
    }

    /** A pool of [items] with nothing leading (a list with no rows: a Collections library, playlists). */
    fun of(items: List<MediaItem>): Pool = Pool(rest = items.distinctBy { it.id }.take(REST_KEPT))

    /** Which kind of row [this] is, by the last part of its key (library, Home and app rows alike). */
    private fun MediaRow.kind(): Why? = when (key.substringAfterLast('/')) {
        "continue_watching" -> Why.IN_PROGRESS
        "next_up" -> Why.NEXT_UP
        "recently_added" -> Why.RECENT
        else -> if (key.startsWith("home/latest/")) Why.RECENT else null
    }
}
