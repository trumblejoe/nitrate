package dev.raven.core.search

import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.model.Person
import dev.raven.core.model.SearchResults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloseMatchesTest {
    private fun film(n: Int) = MediaItem(id = "f$n", name = "Film $n", kind = ItemKind.MOVIE)
    private fun person(n: Int) = Person("p$n", "Person $n")
    private val close = CloseMatches(listOf(film(1), film(9)), listOf(person(1), person(9)))

    @Test fun whatWasFoundIsNotSaidTwice() {
        assertEquals(CloseMatches(listOf(film(9)), listOf(person(9))), close.beside(SearchResults(movies = listOf(film(1)), people = listOf(person(1)))))
        assertEquals(close, close.beside(SearchResults()))
        assertTrue(close.beside(null).isEmpty)
    }

    @Test fun plentyFoundNeedsNoCloseOnes() {
        val films = (1..4).map(::film)
        val people = (1..4).map(::person)
        assertEquals(CloseMatches(emptyList(), listOf(person(9))), close.beside(SearchResults(movies = films, people = listOf(person(1)))))
        assertTrue(close.beside(SearchResults(movies = films, people = people)).isEmpty)
        assertFalse(CloseMatches.wanted("film", SearchResults(movies = films, people = people)))
        assertTrue(CloseMatches.wanted("film", SearchResults(movies = films)))
        assertTrue(CloseMatches.wanted("flim", SearchResults()))
        assertFalse(CloseMatches.wanted("fl ", SearchResults()))
        assertFalse(CloseMatches.wanted("flim", null))
    }
}
