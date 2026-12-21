package dev.nitrate.core.pages

import dev.nitrate.core.model.CollectionKind
import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryIconsTest {
    @Test fun theNameSaysWhatTheTypeCant() {
        assertEquals(LibraryIcon.ANIME, LibraryIcons.of("Anime", CollectionKind.MOVIES))
        assertEquals(LibraryIcon.ANIME, LibraryIcons.of("Anime Shows", CollectionKind.TV_SHOWS))
        assertEquals(LibraryIcon.KIDS, LibraryIcons.of("Kids' Movies", CollectionKind.MOVIES))
        assertEquals(LibraryIcon.KIDS, LibraryIcons.of("Family", CollectionKind.MOVIES))
        assertEquals(LibraryIcon.DOCUMENTARIES, LibraryIcons.of("Documentaries", CollectionKind.MOVIES))
        assertEquals(LibraryIcon.COMEDY, LibraryIcons.of("Stand-up", CollectionKind.MOVIES))
        assertEquals(LibraryIcon.SPORTS, LibraryIcons.of("Sports", CollectionKind.TV_SHOWS))
        assertEquals(LibraryIcon.HOLIDAY, LibraryIcons.of("Christmas", CollectionKind.MOVIES))
        assertEquals(LibraryIcon.MUSIC, LibraryIcons.of("Concerts", CollectionKind.MOVIES))
    }

    @Test fun wholeWordsOnly() {
        assertEquals(LibraryIcon.MOVIES, LibraryIcons.of("Skids and Docksides", CollectionKind.MOVIES))
        assertEquals(LibraryIcon.SHOWS, LibraryIcons.of("TV Shows", CollectionKind.TV_SHOWS))
    }

    @Test fun otherwiseTheType() {
        assertEquals(LibraryIcon.MOVIES, LibraryIcons.of("Movies", CollectionKind.MOVIES))
        assertEquals(LibraryIcon.BOOKS, LibraryIcons.of("Library", CollectionKind.BOOKS))
        assertEquals(LibraryIcon.PHOTOS, LibraryIcons.of("Holiday snaps", CollectionKind.PHOTOS))
        assertEquals(LibraryIcon.MOVIES, LibraryIcons.of("Films", null))
    }

    @Test fun aGroupGoesByItsNameThenItsMembers() {
        assertEquals("anime", LibraryIcons.group("Anime", listOf("movie", "tv"), { it.name.lowercase() }, "mixed"))
        assertEquals("movie", LibraryIcons.group("Favourites", listOf("movie", "movie"), { it.name.lowercase() }, "mixed"))
        assertEquals("mixed", LibraryIcons.group("Favourites", listOf("movie", "tv"), { it.name.lowercase() }, "mixed"))
    }
}
