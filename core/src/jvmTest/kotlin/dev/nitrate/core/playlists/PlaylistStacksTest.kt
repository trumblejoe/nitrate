package dev.nitrate.core.playlists

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.UserState
import dev.nitrate.core.words.english
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistStacksTest {
    private fun list(id: String, name: String) = MediaItem(id, name, ItemKind.PLAYLIST)
    private fun film(id: String, year: Long) = MediaItem(id, "Film $id", ItemKind.MOVIE, premiereDateMs = year)
    private fun ep(id: String, n: Int, year: Long) = MediaItem(id, "Name $id", ItemKind.EPISODE, seasonNumber = 1, indexNumber = n, premiereDateMs = year)

    private val marvel = (1..8).map { film("m$it", it.toLong()) } + (1..4).map { ep("e$it", it, 8L + it) }
    private val dc = (1..8).map { film("d$it", it.toLong()) }

    private fun stacks(vararg lists: Triple<String, String, List<MediaItem>?>, apart: Set<String> = emptySet()) =
        PlaylistStacks.of(lists.map { list(it.first, it.second) }, lists.mapNotNull { l -> l.third?.let { l.first to it } }.toMap(), apart)

    @Test fun marvelAndDcAreEachOneStack() {
        val s = stacks(
            Triple("a", "DC Chronological Order", dc.reversed()), Triple("b", "DC Release Order", dc),
            Triple("c", "Marvel - Chronological", marvel.reversed()), Triple("d", "Marvel (Release)", marvel), Triple("e", "Marvel: Sacred Timeline", marvel.drop(4).reversed()),
            Triple("f", "Rainy day", listOf(marvel[0], dc[0])),
        )
        assertEquals(listOf("DC", "Marvel", "Rainy day"), s.map { it.name })
        assertEquals(setOf("Release", "Chronological", "Sacred Timeline"), s[1].versions.map { it.name }.toSet())
        assertFalse(s[2].several)
        val says = s[1].versions.associate { it.name to it.difference?.english() }
        assertEquals("In the order they came out. Starts with Film m1.", says["Release"])
        // An episode is said by its number, never its name.
        assertEquals("The same titles as Release. In the order the story happens. Starts with S1:E4.", says["Chronological"])
        assertEquals("Leaves out 4 films. In the order the story happens.", says["Sacred Timeline"])
    }

    @Test fun theirNamesStackThemUntilTheirContentsAreRead() {
        val s = stacks(Triple("a", "Star Trek Release Order", null), Triple("b", "Star Trek Chronological", null), Triple("c", "Star Wars Release Order", null))
        assertEquals(listOf("Star Trek", "Star Wars Release Order"), s.map { it.name })
        assertNull(s[0].versions[0].difference)
        assertNull(s[0].versions[0].status)
    }

    @Test fun contentsDecideOnceKnown() {
        // The same name with nothing in common: apart. Music (no video) never stacks.
        assertEquals(2, stacks(Triple("a", "Kids complete", marvel), Triple("b", "Kids essentials", dc)).size)
        assertEquals(2, stacks(Triple("a", "Kids complete", emptyList()), Triple("b", "Kids essentials", emptyList())).size)
        // A film night picked out of Marvel isn't a version of it; nearly the same titles under another name are.
        assertEquals(2, stacks(Triple("a", "Marvel", marvel), Triple("b", "Friday films", marvel.take(3))).size)
        assertEquals(1, stacks(Triple("a", "Marvel", marvel), Triple("b", "MCU in order", marvel.drop(1))).size)
        // Part of the series, named for it.
        assertEquals("Leaves out 4 episodes.", stacks(Triple("a", "Marvel", marvel), Triple("b", "Marvel Movies", marvel.take(8))).single().versions[1].difference?.english())
        assertEquals("The same as Release.", stacks(Triple("a", "Marvel Release", marvel), Triple("b", "Marvel Everything", marvel)).single().versions.last().difference?.english())
    }

    @Test fun keptSeparateStaysOut() {
        val s = stacks(Triple("a", "DC Release", dc), Triple("b", "DC Chronological", dc.reversed()), Triple("c", "DC Timeline", dc.reversed()), apart = setOf("b"))
        assertEquals(listOf("DC", "DC Chronological"), s.map { it.name })
        assertEquals(2, s[0].versions.size)
    }

    @Test fun aNameThatIsOnlyAVersionKeepsIt() {
        assertEquals("Release Order", PlaylistStacks.base("Release Order"))
        assertEquals("Toy Story", PlaylistStacks.base("Toy Story Chronological Order"))
        assertEquals("Marvel", PlaylistStacks.base("Marvel in Chronological Order"))
        assertEquals("MCU", PlaylistStacks.base("MCU: The Sacred Timeline"))
        assertEquals("The Night Reel", PlaylistStacks.base("Chronological: The Night Reel"))
    }

    @Test fun theOneBeingWatchedComesFirstAndCarriesOn() {
        val sat = dc.reversed().mapIndexed { i, e -> e.copy(user = UserState(played = i < 2, lastPlayedMs = if (i == 1) 9L else null)) }
        val s = stacks(Triple("a", "DC Release", dc), Triple("b", "DC Chronological", sat)).single()
        assertEquals("Chronological", s.versions.first().name)
        assertEquals("d6", s.watching?.carryOn?.id)
        assertEquals("2 of 8 watched", s.watching?.status?.line?.english())
        val done = sat.map { it.copy(user = it.user.copy(played = true)) }
        assertNull(stacks(Triple("a", "DC Release", dc), Triple("b", "DC Chronological", done)).single().watching?.playlist)
    }

    @Test fun whatIsUnderWayIsEachVersionLastPlayedFirst() {
        val day = 86_400_000L
        fun sat(list: List<MediaItem>, at: Long, done: Boolean = false) = list.mapIndexed { i, e -> e.copy(user = UserState(played = done || i == 0, lastPlayedMs = if (i == 0) at else null)) }
        val s = stacks(
            Triple("a", "DC Release", sat(dc, 90 * day)), Triple("b", "DC Chronological", sat(dc.reversed(), 95 * day)),
            Triple("c", "Marvel", sat(marvel, 99 * day)), Triple("d", "Rainy day", sat(listOf(film("r1", 1), film("r2", 2)), 98 * day, done = true)),
            Triple("e", "Long ago", sat(listOf(film("l1", 1), film("l2", 2)), 1 * day)),
        )
        val under = PlaylistStacks.underWay(s, nowMs = 100 * day)
        assertEquals(listOf("Marvel/Marvel", "DC/Chronological", "DC/Release"), under.map { "${it.name}/${it.front.name}" })
        assertEquals(1, PlaylistStacks.underWay(s, nowMs = 100 * day, max = 1).size)
    }

    @Test fun oneDateOutOfPlaceIsStillReleaseOrder() {
        val many = (1..60).map { film("x$it", it.toLong()) }
        assertTrue(PlaylistStacks.inReleaseOrder(many.toMutableList().also { it.add(30, it.removeAt(40)) }))
        assertFalse(PlaylistStacks.inReleaseOrder(many.shuffled(kotlin.random.Random(1))))
    }
}
