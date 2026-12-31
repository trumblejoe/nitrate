package dev.raven.core.companion

import dev.raven.core.words.Words
import dev.raven.core.words.english
import dev.raven.core.MediaServer
import dev.raven.core.partners.Viewing
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import dev.raven.core.words.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatThreadsTest {
    // Tuesday 2026-11-24, 21:00 UTC.
    private val now = 1_795_554_000_000L
    private val hour = 3_600_000L
    private val day = 24 * hour

    @Test fun threadsAreNamedByTheDevicesOwnDates() {
        assertEquals("2026/11/24", Threads.date(now - hour, 0))
        assertEquals("2025/12/30", Threads.date(now - 329 * day, 0))
        // In the device's own time zone: 21:00 UTC is already the next day three hours ahead.
        assertEquals("2026/11/25", Threads.date(now, 180))
        assertEquals("Started 2026/11/24", Threads.name(ChatThread("t", now - hour)) { 0 }.english())
        assertEquals("14 messages", Threads.detail(ChatThread("t", count = 14)).english())
        assertEquals("No messages", Threads.detail(ChatThread("t")).english())
        val groups = listOf(ThreadGroup("g1", "The Bear", "show", false, listOf(ChatThread("now", now, current = true), ChatThread("old", now - 30 * day))))
        assertEquals("Chat · Will", Threads.line(null, groups, "Will") { 0 }.english())
        assertEquals("Replaying 2026/10/25 · Will", Threads.line("old", groups, "Will") { 0 }.english())
        assertEquals("Replaying an earlier conversation", Threads.line("gone", groups, null) { 0 }.english())
        assertEquals("Not a favorite", Threads.heart(ChatThread("t")).english())
    }

    @Test fun individualThreadsAreNamedAndSaidShared() {
        val wills = ChatThread("w", now - 4 * day, owner = "will", sharedBy = "Will")
        val mine = ChatThread("m", now - day, owner = "me", sharedWith = listOf(ThreadShare(groupId = "g1", name = "Tommy & Suzy"), ThreadShare(userId = "u", name = "Kim")))
        assertEquals("Chat · Individual", Threads.line(null, emptyList(), Viewing.INDIVIDUAL.english()) { 0 }.english())
        assertEquals("Replaying Will's chat · 2026/11/20", Threads.line("w", emptyList(), null, listOf(wills)) { 0 }.english())
        assertEquals("Replay Will's chat · 2026/11/20", ChatPick.label(ChatPick.Replay("w"), emptyList(), listOf(wills)) { 0 }.english())
        assertEquals("Shared with Tommy & Suzy and Kim", Threads.sharing(mine).english())
        assertEquals("Not shared", Threads.sharing(mine.copy(sharedWith = emptyList())).english())
        assertEquals("Will · 2026/11/20", Threads.listed(wills) { 0 }.english())
        assertEquals("Now · 2026/11/23", Threads.listed(ChatThread("n", now - day, current = true, owner = "me")) { 0 }.english())
        assertEquals("2026/11/23", Threads.listed(mine) { 0 }.english())
        assertTrue(mine.individual)
        assertFalse(ChatThread("g").individual)
        val lists = ChatLists(solo = listOf(mine, wills), soloOn = true)
        assertEquals(listOf("m"), lists.mine.map { it.id })
        assertEquals(listOf("w"), lists.sharedWithMe.map { it.id })
    }
}

class TimelineChatThreadsTest {
    private val unused: MediaServer = java.lang.reflect.Proxy.newProxyInstance(MediaServer::class.java.classLoader, arrayOf(MediaServer::class.java)) { _, method, _ ->
        error("not used: ${method.name}")
    } as MediaServer

    private fun note(id: String, at: Long, user: String = "tommy", thread: String = "now", group: String = "g1") =
        TimelineNote(id, user, user, "ep1", at, ChatKind.TEXT, id, listOf(group), chatId = thread)

    private inner class Server : MediaServer by unused {
        var notes = listOf(note("a", 10_000), note("b", 40_000), note("other", 20_000, group = "g2"))
        val older = listOf(note("o1", 15_000, thread = "old"), note("o2", 30_000, thread = "old"))
        val pinned = mutableListOf<Pair<String?, List<String>?>>()
        val along = mutableListOf<String?>()
        var started = 0
        var noteLoads = 0
        val favourites = mutableListOf<Pair<String, Boolean>>()
        var refuse = false
        val threads get() = listOf(
            ThreadGroup("g1", "The Bear", "show", canStart = true, threads = listOf(ChatThread("now", 2, 2, current = true), ChatThread("old", 1, 2))),
            ThreadGroup("g2", "The Bear", "show", canStart = false, threads = listOf(ChatThread("theirs", 1, 1, current = true))),
        )
        override suspend fun titleThreads(itemId: String) = TitleThreads(listOf(NoteGroup("g1", "The Bear"), NoteGroup("g2", "The Bear")), threads, notes, quick = quick[itemId])
        val quick = mutableMapOf<String, TitleReplies>()
        override suspend fun titleNotes(itemId: String): TitleNotes { noteLoads++; return TitleNotes(emptyList(), emptyList()) }
        override suspend fun threadNotes(itemId: String, threadId: String) = if (threadId == "old") older else emptyList()
        override suspend fun pinNote(itemId: String, positionMs: Long, kind: ChatKind, text: String, sessionId: String?, groupIds: List<String>?): TimelineNote {
            pinned += sessionId to groupIds
            return TimelineNote("n${pinned.size}", "me", "me", itemId, positionMs, kind, text, groupIds.orEmpty(), chatId = "now")
        }
        override suspend fun startThread(itemId: String, groupId: String) { started++ }
        override suspend fun favouriteThread(itemId: String, threadId: String, favourite: Boolean) {
            if (refuse) throw ChatForbidden()
            favourites += threadId to favourite
        }
        override suspend fun playAlong(sessionId: String, itemId: String, chatId: String?) { along += chatId }
        override suspend fun sessionChat(sessionId: String, itemId: String) = SessionChat("now", along.lastOrNull(), "me", if (along.lastOrNull() == "old") older else emptyList())
        override suspend fun chatMessages(groupId: String, after: Long, waitMs: Int): ChatPage = kotlinx.coroutines.awaitCancellation()
    }

    @Test fun aTitlesOwnQuickRepliesComeWithItsConversationsAndNeverStayForTheNext() = runTest(UnconfinedTestDispatcher()) {
        val server = Server().apply { quick["ep1"] = TitleReplies(listOf("Carmy"), listOf("🍳")) }
        val chat = TimelineChat(server, backgroundScope, { "me" }, null, threadsOn = { true }) { 0 }
        assertEquals(QuickPicks.PLAIN, chat.picks.value)
        chat.start("ep1", 0) { true }
        assertEquals("🍳", chat.picks.value.emojis.first())
        // The next title has none kept yet: the usual ones.
        chat.start("ep2", 0) { true }
        assertEquals(QuickPicks.PLAIN, chat.picks.value)
    }

    @Test fun theGroupsConversationPopsUpAsItsReachedAndWhatsWrittenGoesIntoIt() = runTest(UnconfinedTestDispatcher()) {
        val server = Server()
        val chat = TimelineChat(server, backgroundScope, { "me" }, null, threadsOn = { true }) { 0 }
        val popped = mutableListOf<String>()
        backgroundScope.launch { chat.popups.collect { popped += it.id } }
        chat.start("ep1", 0) { true }
        chat.focus(listOf("g1"))
        advanceUntilIdle()
        assertTrue(chat.hasThreads.value)
        // Only the group this counts for.
        assertEquals(listOf("g1"), chat.threads.value.map { it.groupId })
        (0..45L).forEach { chat.at(it * 1_000) }
        assertEquals(listOf("a", "b"), popped)
        assertTrue(chat.send("so good", ChatKind.TEXT, 45_000).isSuccess)
        assertEquals(listOf<Pair<String?, List<String>?>>(null to listOf("g1")), server.pinned)
        assertEquals(listOf("a", "b", "n1"), chat.history.value.map { it.id })
        assertEquals(0, server.noteLoads)
    }

    @Test fun anOlderThreadIsReplayedTooAndTheDetailsPagePickStartsIt() = runTest(UnconfinedTestDispatcher()) {
        val server = Server()
        val chat = TimelineChat(server, backgroundScope, { "me" }, null, threadsOn = { true }) { 0 }
        val popped = mutableListOf<String>()
        backgroundScope.launch { chat.popups.collect { popped += it.id } }
        chat.start("ep1", 0, ChatPick.Replay("old")) { false }
        chat.focus(listOf("g1"))
        advanceUntilIdle()
        assertTrue(chat.on.value)
        assertEquals("old", chat.replaying.value)
        (0..45L).forEach { chat.at(it * 1_000) }
        assertEquals(listOf("a", "o1", "o2", "b"), popped)
        assertTrue(chat.play(null).isSuccess)
        assertNull(chat.replaying.value)
        assertEquals(listOf("a", "b"), chat.history.value.map { it.id })
        // Off from the details page, though the setting is on.
        chat.start("ep1", 0, ChatPick.Off) { true }
        advanceUntilIdle()
        assertFalse(chat.on.value)
    }

    @Test fun inAGroupWatchSessionAReplayPlaysForEveryone() = runTest(UnconfinedTestDispatcher()) {
        val server = Server()
        val live = GroupChat(server, backgroundScope) { "me" }
        live.follow("sess")
        val chat = TimelineChat(server, backgroundScope, { "me" }, live, threadsOn = { true }) { 0 }
        chat.start("ep1", 0) { true }
        advanceUntilIdle()
        assertTrue(chat.play("old").isSuccess)
        advanceUntilIdle()
        assertEquals(listOf<String?>("old"), server.along)
        assertEquals("old", chat.replaying.value)
        assertTrue(chat.send("hi", ChatKind.TEXT, 0).isSuccess)
        assertEquals("sess", server.pinned.single().first)
    }

    @Test fun theCreatorStartsANewThreadAndHeartsChangeOnlyOnceTheServerSaysSo() = runTest(UnconfinedTestDispatcher()) {
        val server = Server()
        val chat = TimelineChat(server, backgroundScope, { "me" }, null, threadsOn = { true }) { 0 }
        chat.start("ep1", 0) { true }
        advanceUntilIdle()
        assertTrue(chat.startThread("g1").isSuccess)
        assertEquals(1, server.started)
        assertTrue(chat.favourite("old", true).isSuccess)
        assertEquals(listOf("old" to true), server.favourites)
        assertTrue(chat.threads.value.first().threads.first { it.id == "old" }.favourite)
        server.refuse = true
        assertTrue(chat.favourite("old", false).isFailure)
        assertTrue(chat.threads.value.first().threads.first { it.id == "old" }.favourite)
    }

    @Test fun withoutThreadsItIsAsBefore() = runTest(UnconfinedTestDispatcher()) {
        val server = Server()
        val chat = TimelineChat(server, backgroundScope, { "me" }, null, threadsOn = { false }) { 0 }
        chat.start("ep1", 0) { true }
        advanceUntilIdle()
        assertEquals(1, server.noteLoads)
        assertFalse(chat.hasThreads.value)
        assertTrue(chat.play("old").isFailure)
    }

    /** Individual chat (`solothreads`): watching Individual, the chat is the viewer's own thread, and a group's never shows it. */
    private inner class SoloServer(val withGroup: Boolean) : MediaServer by unused {
        val soloPinned = mutableListOf<String>()
        var soloStarted = 0
        val mineNow = TimelineNote("s1", "me", "me", "ep1", 12_000, ChatKind.TEXT, "my own", chatId = "solo")
        override suspend fun titleThreads(itemId: String) = TitleThreads(
            if (withGroup) listOf(NoteGroup("g1", "The Bear")) else emptyList(),
            if (withGroup) listOf(ThreadGroup("g1", "The Bear", "show", false, listOf(ChatThread("now", 2, 1, current = true)))) else emptyList(),
            (if (withGroup) listOf(note("a", 10_000)) else emptyList()) + mineNow,
            solo = listOf(ChatThread("solo", 3, 1, current = true, owner = "me"), ChatThread("wills", 1, 4, owner = "will", sharedBy = "Will")),
            soloOn = true,
        )
        override suspend fun pinSoloNote(itemId: String, positionMs: Long, kind: ChatKind, text: String): TimelineNote {
            soloPinned += text
            return TimelineNote("s${soloPinned.size + 1}", "me", "me", itemId, positionMs, kind, text, chatId = "solo")
        }
        override suspend fun pinNote(itemId: String, positionMs: Long, kind: ChatKind, text: String, sessionId: String?, groupIds: List<String>?): TimelineNote =
            TimelineNote("g", "me", "me", itemId, positionMs, kind, text, groupIds.orEmpty(), chatId = "now")
        override suspend fun startSoloThread(itemId: String) { soloStarted++ }
        override suspend fun chatMessages(groupId: String, after: Long, waitMs: Int): ChatPage = kotlinx.coroutines.awaitCancellation()
    }

    @Test fun individualWritesIntoTheViewersOwnThreadAndGroupViewingNeverShowsIt() = runTest(UnconfinedTestDispatcher()) {
        val server = SoloServer(withGroup = true)
        val chat = TimelineChat(server, backgroundScope, { "me" }, null, threadsOn = { true }, soloOn = { true }) { 0 }
        chat.start("ep1", 0) { true }
        chat.focus(emptyList())
        advanceUntilIdle()
        assertTrue(chat.soloAvailable.value)
        assertTrue(chat.individual)
        (0..20L).forEach { chat.at(it * 1_000) }
        // Only the viewer's own thread: not the group's "a".
        assertEquals(listOf("s1"), chat.history.value.map { it.id })
        assertTrue(chat.send("alone", ChatKind.TEXT, 20_000).isSuccess)
        assertEquals(listOf("alone"), server.soloPinned)
        assertTrue(chat.startSoloThread().isSuccess)
        assertEquals(1, server.soloStarted)
        // The same title watched Group: the group's conversation, never the Individual thread.
        chat.start("ep1", 0) { true }
        chat.focus(listOf("g1"))
        advanceUntilIdle()
        (0..20L).forEach { chat.at(it * 1_000) }
        assertEquals(listOf("a"), chat.history.value.filter { it.userId != "me" || it.chatId != "solo" }.map { it.id })
        assertTrue(chat.history.value.none { it.chatId == "solo" })
    }

    @Test fun individualChatWorksOnTitlesWithNoGroupButNotWithoutTheFeature() = runTest(UnconfinedTestDispatcher()) {
        val server = SoloServer(withGroup = false)
        val chat = TimelineChat(server, backgroundScope, { "me" }, null, threadsOn = { true }, soloOn = { true }) { 0 }
        chat.start("ep1", 0) { true }
        advanceUntilIdle()
        assertTrue(chat.available)
        assertTrue(chat.send("alone", ChatKind.TEXT, 1_000).isSuccess)
        assertEquals(listOf("alone"), server.soloPinned)
        // Listed at once, though the clock was last told 0 (paused), and what was written before too once reached.
        assertEquals(listOf("alone"), chat.history.value.map { it.text })
        assertTrue(chat.send("😂", ChatKind.REACTION, 13_000).isSuccess)
        assertEquals(listOf("alone", "my own", "😂"), chat.history.value.map { it.text })
        // Still there whichever way the chip says Individual, and when the title is opened again.
        chat.focus(emptyList())
        chat.focus(null)
        assertEquals(3, chat.history.value.size)
        chat.start("ep1", 0) { true }
        advanceUntilIdle()
        (0..13L).forEach { chat.at(it * 1_000) }
        assertEquals(listOf("my own"), chat.history.value.map { it.text })
        // An app on a server without it: as before, nothing is sent.
        val older = TimelineChat(server, backgroundScope, { "me" }, null, threadsOn = { true }, soloOn = { false }) { 0 }
        older.start("ep1", 0) { true }
        older.focus(emptyList())
        advanceUntilIdle()
        assertFalse(older.available)
        assertTrue(older.send("alone", ChatKind.TEXT, 1_000).isFailure)
        assertEquals(listOf("alone", "😂"), server.soloPinned)
    }
}
