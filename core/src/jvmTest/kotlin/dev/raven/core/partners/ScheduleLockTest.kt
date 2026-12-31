package dev.raven.core.partners

import dev.raven.core.words.Words
import dev.raven.core.words.english
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.model.UserState
import dev.raven.core.plugins.GuardAction
import dev.raven.core.plugins.GuardDecision
import dev.raven.core.plugins.PluginHost
import dev.raven.core.writing.UserRef
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import dev.raven.core.words.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "If someone plays ahead: Ask first / Do not allow" in a group's schedule, and where a playback started from a details page. */
class ScheduleLockTest {
    private fun ep(n: Int, played: Boolean = false) =
        MediaItem("e1-$n", "Episode $n", ItemKind.EPISODE, seriesId = "bear", seasonNumber = 1, indexNumber = n, user = UserState(played = played))

    private val eps = (1..4).map { ep(it) }
    private val sam = UserRef("sam", "Sam")
    private val kim = UserRef("kim", "Kim")
    private val weekly = GroupSchedule(GroupSchedule.WEEKLY, day = 4, hour = 19)

    /** Episode 3 isn't out yet (opens Thursday 7pm), and nobody in the group has watched it. */
    private fun group(id: String, who: UserRef, schedule: GroupSchedule, notOut: Boolean = schedule.limits) =
        WatchGroup(id, "bear", "Bear", listOf(who), 0, schedule, lockedFromId = if (notOut) "e1-3" else null, opensDay = if (notOut) 4 else null,
            togetherFromId = if (schedule.together) "e1-3" else null)

    private val noStore = object : dev.raven.core.plugins.PluginStorage {
        override val enabledOverrides = kotlinx.coroutines.flow.flowOf(emptyMap<String, Boolean>())
        override suspend fun setEnabled(pluginId: String, enabled: Boolean) {}
        override fun raw(pluginId: String) = kotlinx.coroutines.flow.flowOf<String?>(null)
        override suspend fun saveRaw(pluginId: String, value: String) {}
    }

    private fun server(vararg groups: WatchGroup): dev.raven.core.MediaServer =
        java.lang.reflect.Proxy.newProxyInstance(dev.raven.core.MediaServer::class.java.classLoader, arrayOf(dev.raven.core.MediaServer::class.java)) { _, m, _ ->
            when (m.name) {
                "companion" -> dev.raven.core.companion.CompanionInfo("1", setOf("partners"))
                "companionOffers" -> true
                "partners" -> PartnersInfo(groups.toList(), emptyList(), emptyList())
                "titleItems" -> eps
                "getUserId" -> "me"
                else -> throw UnsupportedOperationException(m.name)
            }
        } as dev.raven.core.MediaServer

    /** Play waits for this check: what can't hold the title is never read, and a list that doesn't hold it isn't read whole. */
    @Test fun onlyTitlesThatHoldWhatPlaysAreRead() = runBlocking {
        val read = mutableListOf<String>()
        fun title(id: String, kind: ItemKind) = MediaItem(id, id, kind)
        val cards = listOf(title("bear", ItemKind.SERIES), title("alien", ItemKind.MOVIE), title("trip", ItemKind.PLAYLIST), title("mine", ItemKind.PLAYLIST), title("saga", ItemKind.BOX_SET))
        val g = WatchGroup("g1", "bear", "Bear", listOf(sam), 0, GroupSchedule(together = true), titleList = (cards.map { it.id } + "gone").map { GroupTitle(it, it, togetherFromId = "e1-3") })
        val other = MediaItem("got-1", "Winter", ItemKind.EPISODE, seriesId = "got", seasonNumber = 1, indexNumber = 1)
        val server = java.lang.reflect.Proxy.newProxyInstance(dev.raven.core.MediaServer::class.java.classLoader, arrayOf(dev.raven.core.MediaServer::class.java)) { _, m, args ->
            when (m.name) {
                "companionOffers" -> true
                "partners" -> PartnersInfo(listOf(g), emptyList(), emptyList())
                "cardsFor" -> cards.filter { it.id in args[0] as List<*> }
                "titleEntries" -> if ((args[0] as MediaItem).id == "mine") listOf(title("bear", ItemKind.SERIES)) else listOf(title("dune", ItemKind.MOVIE), title("loki", ItemKind.SERIES))
                "titleItems" -> { synchronized(read) { read += args[0] as String }; eps }
                "getUserId" -> "me"
                else -> throw UnsupportedOperationException(m.name)
            }
        } as dev.raven.core.MediaServer
        val host = PluginHost(server, noStore)
        // Nothing holds it: only the title the server didn't tell of is looked into.
        assertEquals(GuardDecision.Allow, WatchPartnersPlugin().beforePlay(other, host, null))
        assertEquals(listOf("gone"), read)
        read.clear()
        // The show itself and the playlist listing it are read, and the group still asks.
        assertTrue(WatchPartnersPlugin().beforePlay(eps[2], host, null) is GuardDecision.Ask)
        assertEquals(listOf("bear", "gone", "mine"), read.sorted())
    }

    /** A Companion that says what the groups have to say about one title is asked just that. */
    @Test fun theGroupsAreNotReadWhereTheCompanionTellsOfOneTitle() = runBlocking {
        val asked = mutableListOf<String>()
        val g = WatchGroup("g1", "bear", "Bear", listOf(sam), 0, GroupSchedule(together = true), titleList = listOf(GroupTitle("bear", "Bear", togetherFromId = eps[1].id, order = eps.map { it.id })))
        val server = java.lang.reflect.Proxy.newProxyInstance(dev.raven.core.MediaServer::class.java.classLoader, arrayOf(dev.raven.core.MediaServer::class.java)) { _, m, args ->
            asked += m.name
            when (m.name) {
                "companionOffers" -> true
                "partnersPlaying" -> if (args[0] == "elsewhere") emptyList<WatchGroup>() else listOf(g)
                "getUserId" -> "me"
                else -> throw UnsupportedOperationException(m.name)
            }
        } as dev.raven.core.MediaServer
        val host = PluginHost(server, noStore)
        assertEquals(GuardDecision.Allow, WatchPartnersPlugin().beforePlay(MediaItem("elsewhere", "Dune", ItemKind.MOVIE), host, null))
        assertEquals(GuardDecision.Allow, WatchPartnersPlugin().beforePlay(eps[0], host, null))
        assertTrue(WatchPartnersPlugin().beforePlay(eps[2], host, null) is GuardDecision.Ask)
        assertTrue("$asked", asked.none { it == "partners" || it == "cardsFor" || it == "titleItems" })
    }

    private class Session(var names: List<String>, var id: String? = null) : dev.raven.core.plugins.TogetherSession {
        override fun participants() = names
        override fun sessionId() = id
        override suspend fun start(item: MediaItem, groupId: String, userIds: List<String>, names: Words) {}
    }

    private val card = PlayOrigin.GroupCard("g1")
    private val origins = listOf(null, PlayOrigin.Elsewhere, card, PlayOrigin.ForMyself)

    private fun ask(d: GuardDecision) = d as GuardDecision.Ask

    @Test fun theChoiceIsPartOfTheLabelAndTheInvite() {
        assertEquals("Every Thursday, 7:00 PM, keep pace, locked", weekly.copy(together = true, locked = true).label?.english())
        assertEquals("Every Thursday, 7:00 PM, locked", weekly.copy(locked = true).label)
        // Binge with Together off holds nothing back: nothing to lock.
        assertEquals("Binge", GroupSchedule(locked = true).label)
        assertFalse(group("g", sam, GroupSchedule(locked = true)).locked)
        assertTrue(group("g", sam, weekly.copy(locked = true)).locked)
        assertEquals("Do not allow", weekly.copy(locked = true).playAhead)
        assertEquals("Ask first", weekly.playAhead)
        assertTrue(weekly.copy(locked = true).terms.english().contains("Playing ahead is not allowed"))
        assertTrue(weekly.terms.english().contains("Nothing is locked"))
        assertTrue(GroupSchedule(together = true, locked = true).terms.english().contains("plays only when you watch it together"))
        // The old SoftLock is never read as the new choice.
        assertFalse(weekly.copy(softLock = true).locked)
    }

    @Test fun lockedRefusesWhatIsNotOutYetFromAnywhere() = runBlocking {
        val plugin = WatchPartnersPlugin()
        val host = PluginHost(server(group("g1", sam, weekly.copy(locked = true))), noStore, Session(emptyList()))
        for (origin in origins) {
            val refused = ask(plugin.beforePlay(eps[2], host, origin))
            assertEquals("Opens Thursday 7:00 PM", refused.title.english())
            assertEquals(listOf("OK"), refused.choices.map { it.label })
            assertEquals(GuardAction.Cancel, refused.choices.single().action)
            assertTrue(refused.message.english(), refused.message.english().contains("Sam") && refused.message.english().contains("does not allow playing ahead"))
            // Everything after it too.
            assertEquals(listOf("OK"), ask(plugin.beforePlay(eps[3], host, origin)).choices.map { it.label })
            // Catching up to what's out stays free.
            assertEquals(GuardDecision.Allow, plugin.beforePlay(eps[1], host, origin))
        }
        // Even with Sam in the session: the schedule hasn't let it out.
        val withSam = PluginHost(server(group("g1", sam, weekly.copy(locked = true))), noStore, Session(listOf("me", "Sam")))
        assertEquals(listOf("OK"), ask(plugin.beforePlay(eps[2], withSam)).choices.map { it.label })
        // Rewatching something the user has seen stays free of the lock (asked as Ask first).
        assertEquals(listOf("Watch as Individual", "Not now"), ask(plugin.beforePlay(eps[2].copy(user = UserState(played = true)), host)).choices.map { it.label })
    }

    /** A session can't be started on what the lock refuses (everyone was left in one nobody could play). */
    @Test fun aSessionIsNotStartedOnWhatTheLockRefuses() = runBlocking {
        val plugin = WatchPartnersPlugin()
        val host = PluginHost(server(group("g1", sam, weekly.copy(locked = true))), noStore, Session(emptyList()))
        assertTrue(plugin.refusedInSession(host, "g1", eps[2])!!.english().contains("does not allow playing ahead"))
        assertNull(plugin.refusedInSession(host, "g1", eps[1]))
        // Seen already, another group, or Ask first: nothing stops the session.
        assertNull(plugin.refusedInSession(host, "g1", eps[2].copy(user = UserState(played = true))))
        assertNull(plugin.refusedInSession(host, "other", eps[2]))
        val askFirst = PluginHost(server(group("g1", sam, weekly)), noStore, Session(emptyList()))
        assertNull(plugin.refusedInSession(askFirst, "g1", eps[2]))
    }

    @Test fun togetherAndLockedPlaysOnlyTogether() = runBlocking {
        val plugin = WatchPartnersPlugin()
        val g = group("g1", sam, GroupSchedule(together = true, locked = true))
        val session = Session(emptyList())
        val host = PluginHost(server(g), noStore, session)
        for (origin in origins) {
            val only = ask(plugin.beforePlay(eps[2], host, origin))
            assertEquals("Sam has not watched this yet", only.title.english())
            assertEquals(listOf("Start a Live Group Session", "Watching in the same room", "Not now"), only.choices.map { it.label }?.english())
            assertEquals(GuardDecision.Allow, plugin.beforePlay(eps[1], host, origin))
        }
        // Without Live Group Sessions: the same room, or not now.
        assertEquals(listOf("Watching in the same room", "Not now"), ask(plugin.beforePlay(eps[2], PluginHost(server(g), noStore))).choices.map { it.label })
        // In a live session with Sam: plays as today.
        session.names = listOf("me", "sam")
        assertEquals(GuardDecision.Allow, plugin.beforePlay(eps[2], host))
        // In a session this device started for the group, before anyone has joined: that's watching together.
        session.names = listOf("me")
        session.id = "sp1"
        assertTrue(plugin.beforePlay(eps[2], host) is GuardDecision.Ask)
        plugin.watchingNow(host, "g1", "sp1")
        assertEquals(GuardDecision.Allow, plugin.beforePlay(eps[2], host))
        // Another session later: not any more.
        session.id = "sp2"
        assertTrue(plugin.beforePlay(eps[2], host) is GuardDecision.Ask)
        // In the same room with Sam: plays.
        session.id = null
        plugin.setRoom(host, "bear", SameRoom("g1", listOf("sam")))
        assertEquals(GuardDecision.Allow, plugin.beforePlay(eps[2], host))
    }

    @Test fun askFirstElsewhereNowAsksForWhatIsNotOutYet() = runBlocking {
        val plugin = WatchPartnersPlugin()
        // Together off, paced: from the library it says when it opens (it used to say nothing).
        val host = PluginHost(server(group("g1", sam, weekly)), noStore, Session(emptyList()))
        val a = ask(plugin.beforePlay(eps[2], host))
        assertEquals("Opens Thursday 7:00 PM", a.title.english())
        assertEquals(listOf("Watch as Individual", "Not now"), a.choices.map { it.label })
        assertEquals(a.choices.map { it.label }, ask(plugin.beforePlay(eps[2], host, card)).choices.map { it.label })
        // "Watch as Individual" asks nothing more; what's out plays.
        assertEquals(GuardDecision.Allow, plugin.beforePlay(eps[2], host, PlayOrigin.ForMyself))
        assertEquals(GuardDecision.Allow, plugin.beforePlay(eps[1], host))
        // Together off and binge: nothing to ask.
        assertEquals(GuardDecision.Allow, plugin.beforePlay(eps[2], PluginHost(server(group("g1", sam, GroupSchedule())), noStore)))
    }

    @Test fun theStrictestGroupDecidesAndIsNamed() = runBlocking {
        val plugin = WatchPartnersPlugin()
        // Sam's group asks first (together); Kim's doesn't allow playing ahead and 3 isn't out there.
        val host = PluginHost(server(group("g1", sam, GroupSchedule(together = true)), group("g2", kim, weekly.copy(locked = true))), noStore, Session(emptyList()))
        val refused = ask(plugin.beforePlay(eps[2], host))
        assertEquals(listOf("OK"), refused.choices.map { it.label }?.english())
        assertTrue(refused.message.english(), refused.message.english().contains("Kim") && !refused.message.english().contains("Sam"))
        // From Sam's card too: Kim's lock still applies.
        assertEquals(listOf("OK"), ask(plugin.beforePlay(eps[2], host, PlayOrigin.GroupCard("g1"))).choices.map { it.label })
        // Sam's group says not out yet (ask first); Kim's plays only together: watching together wins.
        val both = PluginHost(server(group("g1", sam, weekly), group("g2", kim, GroupSchedule(together = true, locked = true))), noStore, Session(emptyList()))
        val only = ask(plugin.beforePlay(eps[2], both))
        assertEquals("Kim has not watched this yet", only.title.english())
        assertFalse(only.choices.any { it.label.english() == "Watch as Individual" })
        // Nothing locked in either: the first group's question, as before.
        val open = PluginHost(server(group("g1", sam, GroupSchedule(together = true)), group("g2", kim, GroupSchedule(together = true))), noStore, Session(emptyList()))
        assertEquals("Sam has not watched this yet", ask(plugin.beforePlay(eps[2], open)).title.english())
    }

    @Test fun aDetailsPageOpenedFromAGroupsCardPlaysFromThatCard() = runBlocking {
        val g = group("g1", sam, weekly.copy(locked = true))
        val info = PartnersInfo(listOf(g), emptyList(), emptyList())
        val standings = mapOf("bear" to KeepUp.of("bear", eps, emptyList(), info.groups))
        // The card's item carries its group; the details page it opens keeps it for parts of the title.
        val cardItem = eps[2].copy(watchGroupId = "g1")
        val group = cardItem.watchGroupId
        assertEquals(card, PlayOrigin.fromDetails(group, eps[2], info, standings))
        assertEquals(card, PlayOrigin.fromDetails(group, MediaItem("bear", "Bear", ItemKind.SERIES), info, standings))
        assertEquals(card, PlayOrigin.fromDetails(group, eps[0], info, standings))
        // A trailer or something similar on the page: elsewhere.
        assertNull(PlayOrigin.fromDetails(group, MediaItem("other", "Other", ItemKind.MOVIE), info, standings))
        // Opened any other way: elsewhere.
        assertNull(PlayOrigin.fromDetails(null, eps[2], info, standings))
        // A group the user has since left: elsewhere.
        assertNull(PlayOrigin.fromDetails("gone", eps[2], info, standings))
        // And the guard and the player get it, just as from the card.
        val plugin = WatchPartnersPlugin()
        val host = PluginHost(server(group("g1", sam, weekly)), noStore)
        val from = PlayOrigin.fromDetails(group, eps[1], info, standings)
        assertEquals(GuardDecision.Allow, plugin.beforePlay(eps[1], host, from))
        assertEquals(card, plugin.takeOrigin(host, eps[1]))
        assertEquals(listOf(g), WatchPartners.countingFor(from!!, eps[1], info, standings).groups)
    }
}
