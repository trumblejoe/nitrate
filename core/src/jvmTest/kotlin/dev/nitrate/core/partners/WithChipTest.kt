package dev.nitrate.core.partners

import dev.nitrate.core.words.english
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.UserState
import dev.nitrate.core.writing.UserRef
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import dev.nitrate.core.words.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The player's "With…" chip: which situation a playback is in, and what choosing in its panel does. */
@OptIn(ExperimentalCoroutinesApi::class)
class WithChipTest {
    private fun ep(n: Int, played: Boolean) =
        MediaItem("e$n", "Episode $n", ItemKind.EPISODE, seriesId = "bear", seasonNumber = 1, indexNumber = n, user = UserState(played = played))

    private val eps = (1..10).map { ep(it, played = it <= 3) }
    private val tommySuzy = WatchGroup("ts", "bear", "The Bear", listOf(UserRef("t", "Tommy"), UserRef("s", "Suzy")), 0)
    private val kim = WatchGroup("k", "bear", "The Bear", listOf(UserRef("k", "Kim")), 0)
    private val progress = listOf(
        PartnerProgress("ts", "t", "Tommy", (1..3).map { "e$it" }.toSet(), "S1 E3", "e4"),
        PartnerProgress("ts", "s", "Suzy", (1..3).map { "e$it" }.toSet(), "S1 E3", "e4"),
        PartnerProgress("k", "k", "Kim", (1..3).map { "e$it" }.toSet(), "S1 E3", "e4"),
    )

    private fun standings(vararg groups: WatchGroup) = mapOf("bear" to KeepUp.of("bear", eps, progress, groups.toList()))
    private fun info(vararg groups: WatchGroup) = PartnersInfo(groups.toList(), emptyList(), emptyList())
    private val film = MediaItem("f", "Alone", ItemKind.MOVIE)

    /** A Live Group Session on [itemId] with [names] (the user, "Me", among them). */
    private fun session(itemId: String, vararg names: String, mine: Boolean = false) = GroupWatchSession(
        "s1", "ts", itemId, "S1:E4", "The Bear", "Tommy", mine, GroupWatchSession.PLAYING, 0L, 0, 0, false, 0L,
        names.map { SessionMember(it.lowercase(), it, it == "Me", 0) }, true, 0L,
    )

    /** Cards off the Watching together row: the people mark for a title watched with a group, never a standing or an invite. */
    @Test fun aGroupsCopyOfAPlaylistAndTheUsersOwnAreOneTitle() {
        val copy = GroupTitle("copy", "Release order", ownId = "own")
        val g = WatchGroup("g1", "copy", "Release order", listOf(UserRef("will", "Will")), 0, titleList = listOf(copy))
        val info = info(g)
        val own = MediaItem("own", "Release order", ItemKind.PLAYLIST)
        // The pill's choices and the card's people mark are there on the user's own; its plays aren't the group's.
        assertEquals(listOf(g), Viewing.groupsOn(own, info, emptyMap()))
        assertTrue(Viewing.withAGroup(own, info, emptyMap()))
        assertTrue(info.on("own").isEmpty())
        assertEquals("copy", Viewing.playlistFor("own", "g1", info))
        assertEquals("own", Viewing.playlistFor("copy", null, info))
        // Neither has another: the page stays.
        assertEquals("copy", Viewing.playlistFor("copy", "g1", info))
        assertEquals("own", Viewing.playlistFor("own", null, info))
        val handmade = info(g.copy(titleList = listOf(GroupTitle("made", "Road trip"))))
        assertEquals("made", Viewing.playlistFor("made", null, handmade))
        assertEquals("made", Viewing.playlistFor("made", "g1", handmade))
    }

    @Test fun cardsOffTheTogetherRowCarryOnlyThePeopleMark() {
        val st = standings(kim)
        val show = MediaItem("bear", "The Bear", ItemKind.SERIES)
        assertTrue(Viewing.withAGroup(show, info(kim), st))
        assertTrue(Viewing.withAGroup(eps[4], info(kim), st))
        assertFalse(Viewing.withAGroup(film, info(kim), st))
        // A group's own card is the group's: just its people mark (lit by the group's record), no second one.
        assertFalse(Viewing.withAGroup(eps[3].copy(watchGroupId = "k"), info(kim), st))
        // The standing only on a group's card; an invite only in the Watching together row.
        assertNull(TogetherRow.cardLine(show, info(kim), st, inTogetherRow = false))
        assertTrue(TogetherRow.cardLine(eps[3].copy(watchGroupId = "k"), info(kim), st, inTogetherRow = true) != null)
        val invited = PartnersInfo(listOf(kim), listOf(IncomingRequest("r", "j", "Jessica", "bear", "The Bear", null, listOf("Jessica"), 0)), emptyList())
        assertNull(TogetherRow.cardLine(show, invited, st, inTogetherRow = false))
        assertEquals("Invited", TogetherRow.cardLine(show, invited, st, inTogetherRow = true)?.word?.english())
    }

    @Test fun saysWhichSituationThePlaybackIsIn() {
        val st = standings(tommySuzy)
        // Started anywhere but a group's card: no group, even where it's the next part.
        assertEquals("Individual", WithChip.of(eps[3], info(tommySuzy), st, null, "Me")!!.label?.english())
        val on = WithChip.of(eps[3], info(tommySuzy), st, null, "Me", origin = PlayOrigin.GroupCard("ts"))!!
        assertEquals("Group · Tommy & Suzy", on.label)
        // It counts for the group while the user watches on their own.
        assertEquals("Watching on your own", on.who)
        assertEquals("Group · Kim", WithChip.of(eps[3], info(kim), standings(kim), null, "Me", origin = PlayOrigin.GroupCard("k"))!!.label)
        assertEquals("You and Tommy, in the room", WithChip.of(eps[3], info(tommySuzy), st, null, "Me", room = SameRoom("ts", listOf("t")))!!.who)
        // No group, chosen.
        assertEquals("Individual", WithChip.of(eps[3], info(tommySuzy), st, null, "Me", with = WatchingWith.JustMe)!!.label)
        // A Live Group Session: the user left out.
        assertEquals("In a Live Group Session with Tommy & Suzy", WithChip.of(eps[3], info(tommySuzy), st, session("e4", "Me", "Tommy", "Suzy"), "Me")!!.label)
        assertEquals("In a Live Group Session · waiting for others", WithChip.of(eps[3], info(tommySuzy), st, session("e4", "Me"), "Me")!!.label)
        // A session on another part (this player isn't in it): counted as usual.
        assertEquals("Group · Tommy & Suzy", WithChip.of(eps[3], info(tommySuzy), st, session("e9", "Me", "Tommy"), "Me", origin = PlayOrigin.GroupCard("ts"))!!.label)
        // In the same room with some of the group.
        assertEquals("In the room with Tommy", WithChip.of(eps[3], info(tommySuzy), st, null, "Me", room = SameRoom("ts", listOf("t")))!!.label)
        // Unshared and no session: no chip; a session on an unshared title still shows one.
        assertNull(WithChip.of(film, info(tommySuzy), st, null, "Me"))
        assertEquals("In a Live Group Session with Kim", WithChip.of(film, info(tommySuzy), st, session("f", "Me", "Kim"), "Me")!!.label)
        assertEquals("Tommy, Suzy, Kim & 2 more", WithChip.and(listOf("Tommy", "Suzy", "Kim", "Lee", "Sam")))
    }

    @Test fun startedElsewhereItCountsForNoGroupUntilChosen() {
        // Next only with Tommy & Suzy (Kim's group has watched it), started elsewhere: still no group, nothing guessed.
        val kimAhead = kim.copy(ownRecord = (1..4).map { "e$it" }.toSet())
        val chip = WithChip.of(eps[3], info(tommySuzy, kimAhead), standings(tommySuzy, kimAhead), null, "Me")!!
        // Next in both groups and started elsewhere: it counts for neither until chosen.
        val st = standings(tommySuzy, kim)
        val neither = WithChip.of(eps[3], info(tommySuzy, kim), st, null, "Me")!!
        assertEquals("Individual", neither.label?.english())
        val chosen = WithChip.of(eps[3], info(tommySuzy, kim), st, null, "Me", with = WatchingWith.Group("k"))!!
        assertEquals("Group · Kim", chosen.label)
    }

    @Test fun theCompanyKeepsChoicesAcrossAShowAndCountsTheRoom() = runTest(UnconfinedTestDispatcher()) {
        val st = standings(tommySuzy, kim)
        val recorded = mutableListOf<String>()
        val chosen = mutableListOf<String>()
        // As the plugin keeps them for this run of the app (the guard's "Watching in the same room" set one).
        val rooms = mutableMapOf("bear" to SameRoom("ts", listOf("t", "s")))
        val choices = mutableMapOf<String, WatchingWith>()
        val company = WatchCompany(
            backgroundScope, MutableStateFlow(info(tommySuzy, kim)), MutableStateFlow(st), MutableStateFlow(null), { "Me" },
            chosen = { choices[it] },
            onChosen = { t, w -> choices[t] = w; chosen += "$t ${(w as? WatchingWith.Group)?.groupId ?: "me"}" },
            room = { rooms[it] },
            onRoom = { t, r -> if (r == null) rooms -= t else rooms[t] = r },
            record = { g, items, present -> recorded += "$g $items $present" },
        )
        // The guard's "Watching in the same room" carries into the player.
        company.start(eps[3], st)
        advanceUntilIdle()
        assertEquals("In the room with Tommy & Suzy", company.chip.value!!.label?.english())
        // Not to the end: nothing counted; to the end: counted once for those there.
        company.left("e4", 10_000, 60_000)
        company.left("e4", 55_000, 60_000)
        company.left("e4", 60_000, 60_000, ended = true)
        assertEquals(listOf("ts [e4] [t, s]"), recorded)
        // Rolling on keeps the room; only Tommy there now.
        company.start(eps[4], st)
        company.sameRoom("ts", listOf("t"))
        advanceUntilIdle()
        assertEquals("In the room with Tommy", company.chip.value!!.label)
        // Counting for another group ends the room.
        company.countFor(WatchingWith.Group("k"))
        advanceUntilIdle()
        assertEquals("Group · Kim", company.chip.value!!.label)
        assertEquals(listOf("bear ts", "bear k"), chosen)
        company.left("e5", 60_000, 60_000, ended = true)
        assertEquals(1, recorded.size)
        assertTrue(rooms.isEmpty())
        // Another title starts afresh.
        company.start(film, st)
        advanceUntilIdle()
        assertNull(company.chip.value)
        assertNull(company.choice)
        // A later player on the show (the next episode) keeps "Counts for".
        val next = WatchCompany(backgroundScope, MutableStateFlow(info(tommySuzy, kim)), MutableStateFlow(st), MutableStateFlow(null), { "Me" }, chosen = { choices[it] })
        next.start(eps[5], st)
        advanceUntilIdle()
        assertEquals("Group · Kim", next.chip.value!!.label)
    }

    @Test fun aGroupWatchIsSaidWithTheOwnStateFromBefore() = runTest(UnconfinedTestDispatcher()) {
        val st = standings(tommySuzy, kim)
        val said = mutableListOf<String>()
        val handed = mutableMapOf<String, PlayOrigin>("e4" to PlayOrigin.GroupCard("ts"))
        val company = WatchCompany(
            backgroundScope, MutableStateFlow(info(tommySuzy, kim)), MutableStateFlow(st), MutableStateFlow(null), { "Me" },
            originOf = { handed.remove(it.id) },
            forGroups = { item, groups, before -> said += "$item $groups ${before.played} ${before.positionMs}" },
        )
        // Handed to the player before it played: unwatched, left at 2 minutes on the user's own.
        val own = eps[3].copy(user = eps[3].user.copy(played = false, positionMs = 120_000))
        company.start(own, st)
        advanceUntilIdle()
        assertEquals(listOf("e4 [ts] false 120000"), said)
        // The same item handed again later (now with what the playback did to it): the state from before stays.
        company.start(own.copy(user = own.user.copy(played = true, positionMs = 0)), st)
        advanceUntilIdle()
        assertEquals(1, said.size)
        // "Change" to just the user: it's theirs after all.
        company.countFor(WatchingWith.JustMe)
        advanceUntilIdle()
        assertEquals("e4 [] false 120000", said.last())
        // A playback that's the user's own from the start says nothing.
        val solo = WatchCompany(backgroundScope, MutableStateFlow(info(tommySuzy, kim)), MutableStateFlow(st), MutableStateFlow(null), { "Me" },
            forGroups = { item, groups, _ -> said += "solo $item $groups" })
        solo.start(eps[5], st)
        advanceUntilIdle()
        assertTrue(said.none { it.startsWith("solo") })
    }

    /** A Live Group Session over (ended, or left) before the player closes: the part is still the group's, never the user's own. */
    @Test fun aSessionOverBeforeThePlayerClosesIsStillTheGroups() = runTest(UnconfinedTestDispatcher()) {
        val st = standings(tommySuzy, kim)
        val said = mutableListOf<String>()
        val marked = mutableListOf<String>()
        val resumed = mutableListOf<String>()
        val asked = mutableListOf<CountAsk>()
        val live = MutableStateFlow<GroupWatchSession?>(session("e4", "Tommy"))
        val company = WatchCompany(
            backgroundScope, MutableStateFlow(info(tommySuzy, kim)), MutableStateFlow(st), live, { "Me" },
            // Chosen earlier on the title: the session has the last word.
            chosen = { WatchingWith.JustMe },
            mark = { g, items -> marked += "$g $items" }, resume = { g, item, _ -> resumed += "$g $item" }, ask = { asked += it },
            forGroups = { item, groups, _ -> said += "$item $groups" },
        )
        company.start(eps[3], st)
        advanceUntilIdle()
        live.value = null
        advanceUntilIdle()
        assertEquals(listOf("e4 [ts]"), said)
        assertEquals(listOf("ts"), company.chip.value?.context?.groups?.map { it.id })
        company.left("e4", 40_000, 60_000)
        company.left("e4", 60_000, 60_000, ended = true)
        advanceUntilIdle()
        assertEquals(listOf("ts e4"), resumed)
        assertEquals(listOf("[ts] [e4]"), marked)
        assertTrue(asked.isEmpty())
    }

    /** A channel watched live is no group's progress and no history of the user's, even for a title they'd chosen a group on. */
    @Test fun aChannelsProgramCountsForNobody() = runTest(UnconfinedTestDispatcher()) {
        val st = standings(tommySuzy, kim)
        val written = mutableListOf<String>()
        val said = mutableListOf<String>()
        val live = MutableStateFlow<GroupWatchSession?>(session("e4", "Tommy").copy(channelId = "c1", groupId = "ts"))
        val company = WatchCompany(
            backgroundScope, MutableStateFlow(info(tommySuzy, kim)), MutableStateFlow(st), live, { "Me" },
            chosen = { WatchingWith.Group("ts") },
            mark = { g, items -> written += "$g $items" }, resume = { g, item, _ -> written += "$g $item" },
            forGroups = { item, groups, _ -> said += "$item $groups" },
        )
        company.start(eps[3], st)
        advanceUntilIdle()
        // The server puts the user's own state back when it stops, as for any group watch.
        assertEquals(listOf("e4 [ts]"), said)
        company.playing("e4", 58_000, 60_000)
        // On to the next program before this player has closed.
        live.value = live.value!!.copy(itemId = "x", program = 1)
        advanceUntilIdle()
        company.left("e4", 60_000, 60_000, ended = true)
        advanceUntilIdle()
        assertEquals(1, said.size)
        // Closed part-way: no resume point of the group's either.
        company.left("e4", 40_000, 60_000)
        advanceUntilIdle()
        assertTrue(written.isEmpty())
    }

    @Test fun fromAGroupsCardItCountsThereAndAsksAboutTheOthersOnce() = runTest(UnconfinedTestDispatcher()) {
        // Episode 4 is next with Tommy & Suzy and with Kim; played from Tommy & Suzy's card.
        val st = standings(tommySuzy, kim)
        val marked = mutableListOf<String>()
        val asked = mutableListOf<CountAsk>()
        val playing = mutableMapOf<String, PlayOrigin>()
        val handed = mutableMapOf<String, PlayOrigin>("e4" to PlayOrigin.GroupCard("ts"))
        val company = WatchCompany(
            backgroundScope, MutableStateFlow(info(tommySuzy, kim)), MutableStateFlow(st), MutableStateFlow(null), { "Me" },
            originOf = { handed.remove(it.id) },
            onPlaying = { t, o -> playing[t] = o },
            mark = { groups, items -> marked += "$groups $items" },
            ask = { asked += it },
        )
        company.start(eps[3], st)
        advanceUntilIdle()
        assertEquals("Group · Tommy & Suzy", company.chip.value!!.label?.english())
        assertEquals(PlayOrigin.GroupCard("ts"), playing["bear"])
        // Not to the end: nothing; to the end: counted for the card's group, and asked about Kim's once.
        company.left("e4", 30_000, 60_000)
        company.left("e4", 55_000, 60_000)
        company.left("e4", 60_000, 60_000, ended = true)
        assertEquals(listOf("[ts] [e4]"), marked)
        assertEquals(1, asked.size)
        assertEquals("Also count it for Kim, where it is also next?", asked[0].question)
        assertEquals(listOf("k"), asked[0].others)
        assertEquals(listOf(CountAsk.JUST_THIS, CountAsk.ALL), CountAsk.CHOICES)
        // Up Next in the same title carries on from the card.
        company.start(eps[4], st)
        assertEquals(PlayOrigin.GroupCard("ts"), company.startedFrom)
        // "Change" → no group: nothing is counted.
        company.countFor(WatchingWith.JustMe)
        company.left("e5", 60_000, 60_000, ended = true)
        assertEquals(1, marked.size)
        // In a Live Group Session the server counts it, not the app.
        val live = WatchCompany(
            backgroundScope, MutableStateFlow(info(tommySuzy, kim)), MutableStateFlow(st),
            MutableStateFlow(session("e4", "Me", "Tommy")), { "Me" },
            mark = { groups, items -> marked += "$groups $items" },
        )
        live.start(eps[3], st, PlayOrigin.GroupCard("ts"))
        live.left("e4", 60_000, 60_000, ended = true)
        assertEquals(1, marked.size)
    }

    @Test fun aCountMadeAsThePlayerClosesStillReachesTheServer() = runTest(UnconfinedTestDispatcher()) {
        // The player screen's scope is cancelled as it closes, the moment the count is made: the
        // count runs on the lasting scope, so it isn't lost with it.
        val st = standings(tommySuzy, kim)
        val marked = mutableListOf<String>()
        val player = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.test.StandardTestDispatcher(testScheduler))
        val company = WatchCompany(
            player, MutableStateFlow(info(tommySuzy, kim)), MutableStateFlow(st), MutableStateFlow(null), { "Me" },
            originOf = { PlayOrigin.GroupCard("ts") },
            mark = { groups, items -> marked += "$groups $items" },
            writes = backgroundScope,
        )
        company.start(eps[3], st)
        advanceUntilIdle()
        company.left("e4", 60_000, 60_000)
        player.coroutineContext[kotlinx.coroutines.Job]!!.cancel()
        advanceUntilIdle()
        assertEquals(listOf("[ts] [e4]"), marked)
    }

    @Test fun itCountsAsItReachesTheCreditsWhileStillPlaying() = runTest(UnconfinedTestDispatcher()) {
        val st = standings(tommySuzy, kim)
        val marked = mutableListOf<String>()
        val company = WatchCompany(
            backgroundScope, MutableStateFlow(info(tommySuzy, kim)), MutableStateFlow(st), MutableStateFlow(null), { "Me" },
            originOf = { PlayOrigin.GroupCard("ts") },
            mark = { groups, items -> marked += "$groups $items" },
        )
        company.start(eps[3], st)
        advanceUntilIdle()
        // The ending starts at 86%: nothing before it, counted once as it's reached, not again on leaving.
        company.playing("e4", 50_000, 60_000, watchedAtMs = 51_600)
        assertTrue(marked.isEmpty())
        company.playing("e4", 52_000, 60_000, watchedAtMs = 51_600)
        company.left("e4", 53_000, 60_000, watchedAtMs = 51_600)
        assertEquals(listOf("[ts] [e4]"), marked)
    }

    @Test fun startedElsewhereNothingCountsForAGroup() = runTest(UnconfinedTestDispatcher()) {
        // Continue Watching, the library, downloads: even the one group it's next in isn't moved.
        val kimAhead = kim.copy(ownRecord = (1..4).map { "e$it" }.toSet())
        val st = standings(tommySuzy, kimAhead)
        val marked = mutableListOf<String>()
        val company = WatchCompany(backgroundScope, MutableStateFlow(info(tommySuzy, kimAhead)), MutableStateFlow(st), MutableStateFlow(null), { "Me" }, mark = { g, i -> marked += "$g $i" })
        company.start(eps[3], st)
        advanceUntilIdle()
        assertEquals("Individual", company.chip.value!!.label?.english())
        company.left("e4", 60_000, 60_000, ended = true)
        assertEquals(emptyList<String>(), marked)
        // "Watch as Individual": no group.
        val mine = WatchCompany(backgroundScope, MutableStateFlow(info(tommySuzy, kimAhead)), MutableStateFlow(st), MutableStateFlow(null), { "Me" }, mark = { g, i -> marked += "$g $i" })
        mine.start(eps[3], st, PlayOrigin.ForMyself)
        advanceUntilIdle()
        assertEquals("Individual", mine.chip.value!!.label)
        mine.left("e4", 60_000, 60_000, ended = true)
        assertEquals(emptyList<String>(), marked)
    }
}
