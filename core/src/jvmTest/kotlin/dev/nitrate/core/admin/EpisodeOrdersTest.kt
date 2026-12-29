package dev.nitrate.core.admin

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which version of a show its settings mean, and what choosing another one saves. */
class EpisodeOrdersTest {
    private val aired = EpisodeVersion("aired", "aired", true, seasons = listOf(0 to 2, 1 to 9, 2 to 6))
    private val netflix = EpisodeVersion("netflix", "digital", true, mapOf("en" to "Netflix version"), seasons = listOf(1 to 13, 2 to 9))
    private val otherStream = EpisodeVersion("stream", "digital", false, mapOf("en" to "Another service"), seasons = listOf(1 to 22))
    private val fan = EpisodeVersion("fan-film", "fan", false, mapOf("en" to "The film"), madeBy = listOf("Sam"), seasons = listOf(1 to 1))
    private val versions = listOf(fan, netflix, aired, otherStream)

    private val show = ItemMetadata("s", providerIds = mapOf("Tvdb" to "1"))
    private fun choose(id: String, meta: ItemMetadata = show) = EpisodeOrders.choices(versions, meta).single { it.id == id }.result
    private fun chosen(meta: ItemMetadata, of: List<EpisodeVersion> = versions) = EpisodeOrders.choices(of, meta).single { it.chosen }.id

    @Test fun theDatabasesVersionsComeFirstThenTheOrdersItHasNoneFor() {
        val ids = EpisodeOrders.choices(versions, show).map { it.id }
        assertEquals(listOf("version:aired", "version:netflix", "version:stream", "version:fan-film"), ids.take(4))
        assertFalse("order:digital" in ids)
        assertFalse("order:aired" in ids)
        assertTrue("order:dvd" in ids)
    }

    @Test fun aTypesDefaultIsChosenByJellyfinsSettingAlone() {
        val m = choose("version:netflix", show.copy(providerIds = show.providerIds + (EpisodeOrders.KEY to "fan-film")))
        assertEquals("digital", m.displayOrder)
        assertEquals(mapOf("Tvdb" to "1"), m.providerIds)
        assertNull(choose("version:aired", m).displayOrder)
    }

    @Test fun anyOtherVersionIsNamedOnTheShow() {
        val second = choose("version:stream")
        assertEquals("digital" to "stream", second.displayOrder to second.providerIds[EpisodeOrders.KEY])
        val film = choose("version:fan-film", second)
        assertNull(film.displayOrder)
        assertEquals("fan-film", film.providerIds[EpisodeOrders.KEY])
        assertEquals("1", film.providerIds["Tvdb"])
        // One of Jellyfin's own orders un-names it.
        assertEquals(mapOf("Tvdb" to "1"), choose("order:dvd", film).providerIds)
    }

    @Test fun everyChoiceIsTheOneInUseOnceSaved() {
        for (choice in EpisodeOrders.choices(versions, show)) assertEquals(choice.id, chosen(choice.result))
        assertEquals("version:netflix", chosen(show.copy(displayOrder = "digital", providerIds = mapOf("nitratedborder" to "gone"))))
        // Without the database: Jellyfin's orders as they were.
        assertEquals("order:aired", chosen(show, emptyList()))
        assertEquals("order:digital", chosen(show.copy(displayOrder = "digital"), emptyList()))
    }

    @Test fun jellyfinFetchesAgainByItselfOnlyWhenItsOwnSettingChanged() {
        val film = choose("version:fan-film")
        assertTrue(EpisodeOrders.changed(show, film) && EpisodeOrders.needsRefresh(show, film))
        val netflix = choose("version:netflix")
        assertTrue(EpisodeOrders.changed(show, netflix))
        assertFalse(EpisodeOrders.needsRefresh(show, netflix))
        assertFalse(EpisodeOrders.changed(show, show.copy(name = "Renamed")))
    }

    @Test fun aVersionIsToldByItsNameAndItsEpisodesPerSeason() {
        assertEquals(Words.plain("Netflix version"), netflix.name)
        assertEquals(words("episode_order_aired"), aired.name)
        assertEquals(EpisodeNumbering.DVD.label, EpisodeVersion("dvd", "dvd", true).name)
        assertEquals(words("episode_order_per_season", "9, 6"), aired.counts) // specials aside
        assertEquals("episode_order_total", EpisodeVersion("aired", "aired", true, seasons = (1..30).map { it to 20 }).counts.key)
        assertEquals(words("episode_order_made_by", "Sam"), fan.about)
        assertNull(aired.about)
    }
}
