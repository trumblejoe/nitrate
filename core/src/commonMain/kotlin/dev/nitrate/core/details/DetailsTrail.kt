package dev.nitrate.core.details

/**
 * What Back does through titles' pages, the same in every app: it goes to the last different title,
 * not through every page looked at on the way. Moving about in one show (previous and next, another
 * episode, another season) takes the open page's place; its show's page stays beneath, for Back; a
 * page already passed through is returned to, not opened again; another title is a step of its own.
 */
object DetailsTrail {
    /** A page Back can lead to, as the rule sees it. */
    sealed interface Stop {
        /**
         * A title's page. [show]: the show it belongs to (a show's own page: itself; null: none, or not known);
         * [seasonId]: a show's page opened at that season. [group], [playlist], [collection]: what it was opened from.
         */
        data class Title(
            val itemId: String, val show: String? = null, val seasonId: String? = null,
            val group: String? = null, val playlist: String? = null, val collection: String? = null,
        ) : Stop {
            /** A page listing episodes: the show's, or a season's. */
            internal val isShow get() = seasonId == null && (show == null || show == itemId)
            internal val isSeason get() = seasonId != null
            private val family get() = show ?: itemId
            internal fun sameShow(other: Title) = family == other.family

            /** The same page, opened from the same place (the collection only when [to] names one). */
            internal fun samePage(to: Title) = itemId == to.itemId && seasonId == to.seasonId &&
                group == to.group && playlist == to.playlist && (to.collection == null || collection == to.collection)
        }

        /** A list titles are opened from (a person's, a playlist's, a library's): it may be left behind on the way back to a title. */
        data object List : Stop

        /** Anything else (Home, a player, settings): never closed by opening a title. */
        data object Other : Stop
    }

    /** What opening a title does; the numbers are places in the trail. */
    sealed interface Step {
        /** Its page opens on top. */
        data object Add : Step

        /** The page at [index] is shown again, those above it closed. */
        data class Return(val index: Int) : Step

        /** Its page opens in place of the one at [index] and those above it. */
        data class Replace(val index: Int) : Step
    }

    /** Opening [target] with [trail] open (the page showing last). */
    fun step(trail: List<Stop>, target: Stop.Title): Step {
        val reach = trail.indexOfLast { it is Stop.Other } + 1
        val passed = (trail.lastIndex downTo reach).firstOrNull { i -> (trail[i] as? Stop.Title)?.samePage(target) == true }
        // A season's page has its own bar of seasons, so it may show another by now: opened anew in its place.
        if (passed != null) return if (target.isSeason) Step.Replace(passed) else Step.Return(passed)

        // The pages of the same show on top of each other.
        var from = trail.size
        while (from > reach && (trail[from - 1] as? Stop.Title)?.sameShow(target) == true) from--
        if (from == trail.size) return Step.Add
        val run = trail.subList(from, trail.size).map { it as Stop.Title }
        // What stays beneath: the show's page; for an episode with none, the season it was picked from.
        val kept = if (target.isShow) -1 else {
            val show = run.indexOfLast { it.isShow }
            if (show < 0 && !target.isSeason) run.indexOfLast { it.isSeason } else show
        }
        val first = from + kept + 1
        return if (first == trail.size) Step.Add else Step.Replace(first)
    }
}
