package dev.raven.core.partners

import dev.raven.core.words.english
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import org.junit.Assert.assertEquals
import dev.raven.core.words.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The guided setup of a new watch group: what, who, the pace, the Live Group Session, Together. */
class GroupSetupTest {
    private val severance = MediaItem("sev", "Severance", ItemKind.SERIES)
    private val bear = MediaItem("bear", "The Bear", ItemKind.SERIES)

    @Test fun aTitleLeftOutTakesItsBroadcastScheduleWithIt() {
        val s = GroupSetup().toggle(severance).toggle(bear).let { it.copy(schedule = it.schedule.broadcasting("sev", 2027).broadcasting("bear", 2030)) }
        assertEquals(mapOf("bear" to 2030), s.toggle(severance).schedule.broadcasts)
    }

    @Test fun stepsOnlyGoOnWithWhatTheyNeedAndBackStepsBack() {
        var s = GroupSetup()
        assertEquals("Step 1 of 6 · What to watch", s.heading?.english())
        assertFalse(s.canGoOn)
        assertEquals(s, s.next())
        assertNull(s.back())
        s = s.toggle(severance).toggle(bear).toggle(severance).toggle(severance)
        assertEquals(listOf("bear", "sev"), s.titles.map { it.id })
        s = s.next()
        assertEquals(GroupSetup.Step.WHO, s.step)
        assertFalse(s.canGoOn)
        // Several people: ticked ones and typed names, all invited into one group.
        s = s.pick("tommy")
        assertTrue(s.canGoOn)
        s = s.type("suzy, jessica , Suzy")
        s = s.pick("will").pick("will").pick("kim")
        assertEquals(listOf("tommy" to null, "kim" to null, null to "suzy", null to "jessica"), s.invitees)
        // An older server: one person, a typed name and a pick clearing each other.
        var one = GroupSetup(step = GroupSetup.Step.WHO, several = false).pick("tommy").type("suzy")
        assertEquals(listOf(null to "suzy"), one.invitees)
        one = one.pick("tommy")
        assertEquals("", one.typed)
        assertEquals(listOf("tommy" to null), one.invitees)
        s = s.next().next().next()
        assertEquals(GroupSetup.Step.TOGETHER, s.step)
        assertFalse(s.last)
        assertEquals(GroupSetup.Step.NAME, s.next().step)
        assertTrue(s.next().last)
        // A server that doesn't take the name with the invites: no page for it.
        s = s.copy(naming = false)
        assertTrue(s.last)
        assertEquals(s, s.next())
        assertEquals("Step 5 of 5 · Keep pace", s.heading.english())
        assertEquals(GroupSetup.Step.SESSION, s.back()!!.step)
        s = s.copy(schedule = s.schedule.copy(together = true))
        assertEquals("The Bear and Severance · Binge, keep pace", s.summary)
        // Under the switch, on or off: what it does; with playing ahead not allowed, that instead of asking.
        assertEquals(GroupSchedule().togetherNote, s.schedule.togetherNote)
        assertTrue("asks before" in s.schedule.togetherNote.english() && "only when you watch it together" in s.schedule.copy(locked = true).togetherNote.english())
    }

    @Test fun everyoneInvitedTogetherSharesOneBatch() = kotlinx.coroutines.runBlocking {
        val asked = mutableListOf<Pair<String?, String?>>()
        val batches = mutableSetOf<String?>()
        val names = mutableSetOf<String?>()
        val unused = java.lang.reflect.Proxy.newProxyInstance(dev.raven.core.MediaServer::class.java.classLoader, arrayOf(dev.raven.core.MediaServer::class.java)) { _, m, _ -> error("not used: ${m.name}") } as dev.raven.core.MediaServer
        val server = object : dev.raven.core.MediaServer by unused {
            override suspend fun askPartner(toUserId: String?, toName: String?, seriesId: String, seriesName: String, groupId: String?, schedule: GroupSchedule?, titles: List<GroupTitle>?, batch: String?, name: String?): OutgoingRequest {
                asked += toUserId to toName; batches += batch; names += name
                return OutgoingRequest("r${asked.size}", toName ?: toUserId!!, seriesId, seriesName, null, 0)
            }
        }
        val setup = GroupSetup(titles = listOf(GroupTitle("bear", "The Bear"))).pick("tommy").type("suzy")
        assertEquals(2, setup.send(server, batchId = "b1").size)
        assertEquals(listOf("tommy" to null, null to "suzy"), asked)
        assertEquals(setOf<String?>("b1"), batches)
        // One person: no batch.
        batches.clear(); GroupSetup(titles = listOf(GroupTitle("bear", "The Bear"))).pick("tommy").send(server, batchId = "b2")
        assertEquals(setOf<String?>(null), batches)
        // The group's name goes with every invite, where the server takes it; a blank one is none.
        assertEquals(setOf<String?>(null), names)
        names.clear(); setup.copy(name = " Horror Club ").send(server)
        assertEquals(setOf<String?>("Horror Club"), names)
        names.clear(); setup.copy(name = "Horror Club", naming = false).send(server); setup.copy(name = "  ").send(server)
        assertEquals(setOf<String?>(null), names)
    }

    @Test fun aRandomNameIsAnotherEachTimeAndNotOneInUse() {
        val all = GroupNames.RANDOM.map { it.english() }
        assertEquals(all.size, all.toSet().size)
        assertTrue(all.all { it.length <= WatchPartners.NAME_LENGTH })
        repeat(50) { assertEquals("c", GroupNames.another(listOf("a", "b", "c"), "a", listOf("b"))) }
        assertEquals("b", GroupNames.another(listOf("a", "b"), "a", listOf("a", "b")))
    }
}
