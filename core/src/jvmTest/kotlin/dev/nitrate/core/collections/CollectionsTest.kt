package dev.nitrate.core.collections

import dev.nitrate.core.details.CollectionPages
import dev.nitrate.core.jellyfin.CollectionDto
import dev.nitrate.core.jellyfin.CollectionShelfDto
import dev.nitrate.core.jellyfin.JellyfinJson
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.UserState
import dev.nitrate.core.words.code
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CollectionsTest {
    private fun film(id: String, year: Int, played: Boolean = false, at: Long? = null) = MediaItem(id, id, ItemKind.MOVIE, productionYear = year, user = UserState(played = played, lastPlayedMs = at))
    private fun show(id: String, year: Int, percent: Double? = null, at: Long? = null) = MediaItem(id, id, ItemKind.SERIES, productionYear = year, user = UserState(playedPercentage = percent, lastPlayedMs = at))
    private fun set(id: String, vararg titles: MediaItem, section: CollectionSection = CollectionSection.FRANCHISE) = ShelfCollection(MediaItem(id, id, ItemKind.BOX_SET), titles.toList(), section)

    @Test
    fun aShowUnderWayIsWhatContinues() {
        val s = CollectionPages.status(listOf(film("a", 1999), show("b", 2002, 40.0, 5), film("c", 2005, played = true)))
        assertEquals("b", s.next?.id)
        assertTrue(s.resuming)
        assertEquals(1, s.watched)
    }

    @Test
    fun continueIsThoseUnderWayTheLastPlayedFirst() {
        val shelf = CollectionShelf(listOf(
            set("old", film("a", 1999, true, 10), film("b", 2000)), set("new", film("c", 1999, true, 20), film("d", 2000)),
            set("done", film("e", 1999, true, 30)), set("fresh", film("f", 1999), section = CollectionSection.SERIES),
        ), detailed = true)
        assertEquals(listOf("new", "old"), shelf.underWay.map { it.id })
        assertEquals(listOf("new", "old", "done", "fresh"), shelf.shown(null, CollectionSort.UNDER_WAY).map { it.id })
        assertEquals(listOf(CollectionSection.FRANCHISE to 3, CollectionSection.SERIES to 1), shelf.sections)
        assertEquals(listOf("fresh"), shelf.shown(CollectionSection.SERIES, CollectionSort.NAME).map { it.id })
        // A section that has emptied shows everything.
        assertEquals(4, shelf.shown(CollectionSection.SMART, CollectionSort.NAME).size)
        assertEquals("coll_seen_of(1,2)", shelf.collections[0].short?.code())
        assertEquals("coll_titles(1)", shelf.collections[3].short?.code())
    }

    @Test
    fun withoutTheCompanionItIsAPlainList() {
        val shelf = CollectionShelf(listOf(ShelfCollection(MediaItem("a", "a", ItemKind.BOX_SET))))
        assertTrue(shelf.underWay.isEmpty() && shelf.sections.isEmpty())
        assertNull(shelf.collections[0].short)
        assertNull(shelf.collections[0].facts)
    }

    @Test
    fun missingShowOnlyWhenAskedForAndNeverCount() {
        val gone = MediaItem("q9", "Gone", ItemKind.MOVIE, productionYear = 2001, isMissing = true)
        val detail = CollectionDetail(CollectionSection.FRANCHISE, listOf(gone), listOf(NamedTitles("Saga", listOf("a", "q9"))), listOf(NamedTitles("Story", listOf("c", "a"))))
        val contents = listOf(film("a", 1999, true), show("c", 2005))
        val off = CollectionPages.view("x", contents, detail, CollectionsView())
        assertEquals(listOf("a", "c"), off.titles.map { it.id })
        assertEquals(1, off.missing)
        assertTrue(off.kinds && off.hasChoices)
        assertEquals(listOf("Saga" to 1), off.parts)
        val on = CollectionPages.view("x", contents, detail, CollectionsView(showMissing = true))
        assertEquals(listOf("a", "q9", "c"), on.titles.map { it.id })
        assertEquals(2, on.status.total)
        assertEquals("c", on.status.next?.id)
        // Another order: what it leaves out follows.
        val story = CollectionPages.view("x", contents, detail, CollectionsView(showMissing = true, orders = mapOf("x" to "Story")))
        assertEquals(listOf("c", "a", "q9"), story.titles.map { it.id })
        assertEquals("Story", story.order)
        assertEquals(listOf("a", "q9"), CollectionPages.view("x", contents, detail, CollectionsView(showMissing = true), part = "Saga").titles.map { it.id })
        assertEquals(listOf("c"), CollectionPages.view("x", contents, detail, CollectionsView(), kind = ItemKind.SERIES).titles.map { it.id })
        assertFalse(CollectionPages.view("x", contents.take(1), null, CollectionsView()).hasChoices)
    }

    @Test
    fun readsTheCompanionsShelf() {
        val a = "0123456789abcdef0123456789abcdef"
        val s = "11111111111111111111111111111111"
        val set = "22222222-2222-2222-2222-222222222222"
        val title = """{"Id":"$a","Type":"Movie","Name":"A","Year":1999,"PremiereMs":5,"Played":true,"PositionMs":0,"LastPlayedMs":9,"Primary":"p","Backdrop":null}"""
        val series = """{"Id":"$s","Type":"Series","Name":"S","Year":1990,"PremiereMs":1,"Played":false,"PositionMs":0,"Unplayed":3,"Episodes":4,"LastPlayedMs":8}"""
        val dto = JellyfinJson.decodeFromString<CollectionShelfDto>("""{"Titles":[$title,$series],"Collections":[{"Id":"$set","Kind":"franchise","Titles":[0,1],"Missing":2}]}""")
        val one = dto.on(listOf(MediaItem(set, "Set", ItemKind.BOX_SET), MediaItem("empty", "Empty", ItemKind.BOX_SET))).collections.single()
        assertEquals(listOf("S", "A"), one.titles.map { it.name })
        assertEquals(25.0, one.titles[0].user.playedPercentage)
        assertEquals("S", one.status.next?.name)
        assertEquals("p", one.titles[1].images.primary)
        val detail = JellyfinJson.decodeFromString<CollectionDto>("""{"Kind":"franchise","Titles":[$title],"Missing":[{"Key":"Q1","Type":"Series","Name":"Gone","Released":"2001"}],"Parts":[{"Name":"P","Titles":["$a","Q1"]}],"Orders":[]}""").toModel()
        assertEquals(2001, detail.missing.single().productionYear)
        assertEquals(ItemKind.SERIES, detail.missing.single().kind)
        assertEquals(listOf(one.titles[1].id, "Q1"), detail.parts.single().titles)
        assertTrue(detail.states.getValue(one.titles[1].id).played)
    }
}
