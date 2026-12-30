package dev.raven.core.search

import dev.raven.core.model.MediaItem
import dev.raven.core.model.Person
import dev.raven.core.model.SearchResults

/**
 * Names close to what was typed, closest first (Companion feature [FEATURE]: misspelled, joined up, out of
 * order, or a title's initials). Beside what a search found, they are offered only where it found little.
 */
data class CloseMatches(
    /** Films, shows and collections. */
    val titles: List<MediaItem> = emptyList(),
    val people: List<Person> = emptyList(),
) {
    val isEmpty get() = titles.isEmpty() && people.isEmpty()

    /** What to show beside [found]: nothing it has already, and only the kinds it found little of. */
    fun beside(found: SearchResults?): CloseMatches {
        if (found == null) return CloseMatches()
        val ids = (found.movies + found.shows + found.collections).map { it.id }.toSet()
        val people = found.people.map { it.id }.toSet()
        return CloseMatches(
            if (ids.size > LITTLE) emptyList() else titles.filter { it.id !in ids },
            if (people.size > LITTLE) emptyList() else this.people.filter { it.id !in people },
        )
    }

    companion object {
        const val FEATURE = "closematches"

        /** Fewer letters than this could be anything (the Companion's own rule too). */
        const val MIN_QUERY = 3

        /** This many exact matches or fewer is little. */
        private const val LITTLE = 3

        /** Whether close matches are worth asking for, once a search for [query] found [found]. */
        fun wanted(query: String, found: SearchResults?): Boolean = found != null && query.trim().length >= MIN_QUERY &&
            (found.movies.size + found.shows.size + found.collections.size <= LITTLE || found.people.size <= LITTLE)
    }
}
