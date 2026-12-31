package dev.raven.core.partners

import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.model.UserState
import dev.raven.core.rows.MediaRow
import dev.raven.core.words.Words
import dev.raven.core.words.mentions
import dev.raven.core.words.words
import dev.raven.core.writing.UserRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TogetherTabsTest {
    // Noon UTC on a Thursday.
    private val now = 1_800_000_000_000L.let { it - it % 86_400_000L } + 12 * 3_600_000L
    private val hour = 3_600_000L

    private fun parts(show: String) = (1..4).map { MediaItem("$show-$it", "Part $it", ItemKind.EPISODE, seriesId = show, seriesName = show, seasonNumber = 1, indexNumber = it, runtimeMs = 40 * 60_000L) }
    private fun group(id: String, show: String, vararg people: String, name: String = "", party: WatchParty? = null) =
        WatchGroup(id, show, show, people.map { UserRef("u-$it", it) }, 0, party = party, name = name)

    /** The standings of [group] on its show: how many parts the user and each of the others watched with it. */
    private fun stand(group: WatchGroup, mine: Int, vararg theirs: Int) = group.seriesId to KeepUp.of(
        group.seriesId, parts(group.seriesId), group.others.zip(theirs.toList()).map { (p, n) -> PartnerProgress(group.id, p.id, p.name, (1..n).map { "${group.seriesId}-$it" }.toSet(), null, null) },
    ).copy(own = mapOf(group.id to (1..mine).map { "${group.seriesId}-$it" }.toSet()))

    private fun next(group: WatchGroup, mine: Int, positionMs: Long = 0) =
        parts(group.seriesId)[mine].copy(watchGroupId = group.id, user = UserState(positionMs = positionMs))

    private fun row(vararg items: MediaItem) = MediaRow(TogetherRow.KEY, TogetherRow.TITLE, items.toList() + TogetherRow.start, dev.raven.core.rows.RowDisplay())

    /** The words as their codes, with the names and numbers in them. */
    private fun Words.said(): String = if (key.isEmpty()) args.joinToString("") { (it as? Words)?.said() ?: it.toString() } else key + if (args.isEmpty()) "" else args.joinToString(",", "(", ")") { (it as? Words)?.said() ?: it.toString() }

    @Test fun theMostPressingGroupComesFirst() {
        val waiting = group("a", "Alpha", "Will", name = "Sci-Fi Shows")
        val behind = group("b", "Bravo", "Kim")
        val partWay = group("c", "Charlie", "Suzy", "Kim")
        val tonight = group("d", "Delta", "Will", name = "Sunday Night Movies", party = WatchParty("d", now + 9 * hour, now + 9 * hour))
        val invite = IncomingRequest("rq", "u-Jane", "Jane", "Echo", "Echo", "g9", listOf("Jane", "Tom"), 0)
        val info = PartnersInfo(listOf(waiting, behind, partWay, tonight), listOf(invite), emptyList())
        val standings = mapOf(stand(waiting, 3, 1), stand(behind, 0, 2), stand(partWay, 1, 1, 1), stand(tonight, 1, 1))
        val row = row(next(waiting, 3), next(behind, 0), next(partWay, 1, 16 * 60_000L), next(tonight, 1), MediaItem("Echo", "Echo", ItemKind.SERIES))

        val tabs = TogetherTabs.of(row, info, standings, now)
        assertEquals(listOf("invite:rq", "d", "c", "b", "a"), tabs.map { it.id })
        assertEquals(listOf("Jane", "Sunday Night Movies", "words_list_pair(Suzy,Kim)", "Kim", "Sci-Fi Shows"), tabs.map { it.name.said() })
        assertEquals(listOf("partners_tab_invited", "partners_watch_live_tonight(Clock(hour=21, minute=0))", "partners_tab_left(runtime_m(24))", "partners_standing_behind", "partners_tab_waiting"), tabs.map { it.status.said() })
        assertEquals(listOf(true, true, false, false, false), tabs.map { it.bright })
        assertEquals(listOf("Jane", "Tom"), tabs[0].people.map { it.name })
        // The invite is mentioned while another name is shown, never beside itself.
        assertEquals("invite:rq", TogetherTabs.elsewhere(tabs, tabs[1])?.id)
        assertEquals(null, TogetherTabs.elsewhere(tabs, tabs[0]))

        // The row opens on the first; one chosen shows its own cards and the start card, and a group gone falls back.
        assertEquals(listOf("Echo", TogetherRow.START_ID), TogetherTabs.only(row, tabs, null).items.map { it.id })
        assertEquals(listOf("Charlie-2", TogetherRow.START_ID), TogetherTabs.only(row, tabs, "c").items.map { it.id })
        assertEquals("invite:rq", TogetherTabs.shown(tabs, "gone")?.id)
    }

    @Test fun anInviteIntoANamedGroupSaysBoth() {
        val g = group("a", "Alpha", "Will")
        val invite = IncomingRequest("rq", "u-Jane", "Jane", "Echo", "Echo", "g9", listOf("Jane"), 0, groupName = "Horror Club")
        val tab = TogetherTabs.of(row(next(g, 1), MediaItem("Echo", "Echo", ItemKind.SERIES)), PartnersInfo(listOf(g), listOf(invite), emptyList()), mapOf(stand(g, 1, 1)), now).first()
        assertEquals("Horror Club" to words("partners_tab_invited_by", "Jane"), tab.name.said() to tab.status)
    }

    /** A group of several titles is one name, all its cards under it, the most pressing first. */
    @Test fun severalTitlesAreOneGroup() {
        fun run(show: String) = group("g~$show", show, "Will").copy(groupTitles = listOf(GroupTitle("Alpha", "Alpha"), GroupTitle("Bravo", "Bravo")))
        val (alpha, bravo) = run("Alpha") to run("Bravo")
        val other = group("h", "Charlie", "Will")
        val info = PartnersInfo(listOf(alpha, bravo, other), emptyList(), emptyList())
        val standings = mapOf(stand(alpha, 2, 1), stand(bravo, 1, 1), stand(other, 0, 1))
        val row = row(next(alpha, 2), next(bravo, 1, 60_000L), next(other, 0))
        val tabs = TogetherTabs.of(row, info, standings, now)
        assertEquals(listOf("g", "h"), tabs.map { it.id })
        assertEquals(listOf("Bravo-2", "Alpha-3", TogetherRow.START_ID), TogetherTabs.only(row, tabs, "g").items.map { it.id })
        // The same people twice, neither named: told apart by title.
        assertEquals(listOf("partners_on_title(Will,Alpha)", "partners_on_title(Will,Charlie)"), tabs.map { it.name.said() })
    }

    /** What isn't out yet goes by its date, whoever's turn it is: next week's before one months away on its broadcast schedule. */
    @Test fun whatComesSoonerIsFirst() {
        val day = 24 * hour
        fun run(show: String, held: Int, inDays: Int, year: Int? = null): WatchGroup {
            val title = GroupTitle(show, show, "$show-$held", now + inDays * day, opensDay = 4.takeIf { year == null }, opensOn = (now / day + inDays).takeIf { year != null }, broadcastYear = year)
            return group("g~$show", show, "Will").copy(schedule = GroupSchedule(cadence = GroupSchedule.WEEKLY, broadcasts = year?.let { mapOf(show to it) }.orEmpty()), titleList = listOf(title), groupTitles = listOf(GroupTitle("Films", "Films"), GroupTitle("Show", "Show")))
        }
        val films = run("Films", held = 2, inDays = 7)
        val show = run("Show", held = 1, inDays = 300, year = 2027)
        val other = group("h", "Charlie", "Will")
        // The user has seen the first film and Will hasn't: Will's turn there, nobody's in the show.
        val standings = mapOf(stand(films, 1, 0), stand(show, 0, 0), stand(other, 0, 1))
        val (film, episode) = next(films, 1) to next(show, 0)

        // The group alone in the row.
        val alone = PartnersInfo(listOf(films, show), emptyList(), emptyList())
        val cards = TogetherCards(cards = listOf(TogetherCard(episode, show.id, "Show", Turn.YOURS), TogetherCard(film, films.id, "Films", Turn.WAITING)))
        assertEquals(listOf("Films-2", "Show-1"), TogetherTabs.inOrder(cards, alone, standings, now).cards.map { it.item.id })

        // And beside another.
        val tabs = TogetherTabs.of(row(episode, film, next(other, 0)), PartnersInfo(listOf(films, show, other), emptyList(), emptyList()), standings, now)
        assertEquals(listOf(film.cardId, episode.cardId), tabs.first { it.id == "g" }.cards)
    }

    @Test fun partWayComesFirstAndWaitingOnTheOthersLast() {
        val (begun, yours, waiting) = Triple(group("a", "Alpha", "Will"), group("b", "Bravo", "Kim"), group("c", "Charlie", "Suzy"))
        val info = PartnersInfo(listOf(begun, yours, waiting), emptyList(), emptyList())
        val cards = TogetherCards(cards = listOf(
            TogetherCard(next(waiting, 2), "c", "Charlie", Turn.WAITING), TogetherCard(next(yours, 1), "b", "Bravo", Turn.YOURS), TogetherCard(next(begun, 1, 60_000L), "a", "Alpha", Turn.CATCH_UP),
        ))
        val ordered = TogetherTabs.inOrder(cards, info, mapOf(stand(begun, 1, 2), stand(yours, 1, 1), stand(waiting, 2, 1)), now)
        assertEquals(listOf("Alpha-2", "Bravo-2", "Charlie-3"), ordered.cards.map { it.item.id })
    }

    /** A group on a break says so beside its name, after what can be watched now. */
    @Test fun aBreakIsSaidBesideTheGroupsName() {
        val (resting, yours) = group("a", "Alpha", "Will") to group("b", "Bravo", "Kim")
        val list = MediaItem("Alpha", "Alpha", ItemKind.PLAYLIST, watchGroupId = "a", onBreak = dev.raven.core.model.BreakNote(now + 28 * 24 * hour, next = Words.plain("Part 3")))
        val tabs = TogetherTabs.of(row(list, next(yours, 1)), PartnersInfo(listOf(resting, yours), emptyList(), emptyList()), mapOf(stand(resting, 2, 2), stand(yours, 1, 1)), now)
        assertEquals(listOf("b", "a"), tabs.map { it.id })
        assertEquals("plbreak_now(plbreak_left_days(28))", tabs.last().status.said())
    }

    @Test fun oneGroupAloneLeavesTheRowAsItIs() {
        val g = group("a", "Alpha", "Will")
        val row = row(next(g, 1))
        val tabs = TogetherTabs.of(row, PartnersInfo(listOf(g), emptyList(), emptyList()), mapOf(stand(g, 1, 1)), now)
        assertTrue(tabs.isEmpty())
        assertEquals(row, TogetherTabs.only(row, tabs, null))
    }

    @Test fun whereEachPersonIsOnTheTitle() {
        val g = group("a", "Alpha", "Will", "Kim", "Suzy")
        val places = WatchPartners.places(next(g, 2), "a", g.others + UserRef("u-new", "Tom"), mapOf(stand(g, 2, 3, 1, 2)))
        assertEquals(mapOf("u-Will" to "partners_place_ahead(1)", "u-Kim" to "partners_place_behind(1)", "u-Suzy" to "partners_standing_level"), places.mapValues { it.value.said() })
        // The page says so beside their names: the card's own line leaves it out.
        val info = PartnersInfo(listOf(g), emptyList(), emptyList())
        val standing = TogetherRow.cardLine(next(g, 2), info, mapOf(stand(g, 2, 3, 1, 2)), inTogetherRow = true, people = false)!!
        assertEquals("partners_standing_between" to dev.raven.core.words.Words.NONE, standing.word.said() to standing.partners)
    }

    @Test fun aNamedGroupIsCalledByItsName() {
        val g = group("a", "Alpha", "Will", "Kim", name = "Sunday Night Movies")
        assertEquals("Sunday Night Movies", g.called.said())
        assertTrue(Viewing.group(g).mentions("Sunday Night Movies"))
        assertEquals(g.label, g.copy(name = "").called)
        assertTrue(!Viewing.group(g.copy(name = "")).mentions("Sunday Night Movies"))
    }
}
