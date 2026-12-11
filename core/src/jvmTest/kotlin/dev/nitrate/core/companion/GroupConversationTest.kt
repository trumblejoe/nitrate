package dev.nitrate.core.companion

import dev.nitrate.core.words.english
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GroupConversationTest {
    private fun note(id: String, who: String, item: String, at: Long, positionMs: Long = 60_000) =
        TimelineNote(id, who, who.replaceFirstChar { it.uppercase() }, item, positionMs, ChatKind.TEXT, "words $id", atMs = at)

    private val labels = mapOf("e4" to "S2:E4", "e5" to "S2:E5", "e6" to "S2:E6")

    /** The viewer finished E4, is 10 minutes into E5 and hasn't started E6. */
    private fun upTo(item: String): Long? = when (item) {
        "e4" -> Long.MAX_VALUE
        "e5" -> 600_000
        "e6" -> 0
        else -> null
    }

    private fun shown(vararg notes: TimelineNote, readUpTo: Long = 0, episodic: Boolean = true) =
        Conversations.shown(GroupConversation("t", notes = notes.toList(), readUpToMs = readUpTo), "show", "me", episodic, ::upTo) { labels[it] }

    @Test fun onlyWhatTheViewerHasReachedIsShownAndWhatsFurtherOnIsOnlyCounted() {
        val s = shown(
            note("a", "tommy", "e4", 1),
            note("b", "suzy", "e5", 2, positionMs = 300_000),
            note("c", "tommy", "show", 3, positionMs = -1),
            note("d", "tommy", "e5", 4, positionMs = 900_000),
            note("e", "tommy", "e6", 5),
            note("f", "me", "e6", 6),
            note("g", "tommy", "gone", 7),
        )
        val messages = s.lines.filterIsInstance<ConversationLine.Message>()
        // Watched, reached, between episodes, and the viewer's own are shown, in the order written.
        assertEquals(listOf("a", "b", "c", "f"), messages.map { it.note.id })
        assertEquals(
            listOf("S2:E4", "S2:E5", "Between episodes", "S2:E6"),
            s.lines.filterIsInstance<ConversationLine.Heading>().map { it.words.english() },
        )
        // Further on (and on a part the page doesn't know): who and where, never what.
        assertEquals("Tommy wrote 3 messages further on, in S2:E5 and S2:E6.", s.furtherOn!!.english())
        assertEquals(6, s.newestMs)
    }

    @Test fun newCountsOnlyOthersShownMessagesSinceTheLastRead() {
        val s = shown(note("a", "tommy", "e4", 1), note("b", "suzy", "e4", 2), note("c", "me", "e4", 3), note("d", "tommy", "e6", 4), readUpTo = 1)
        assertEquals(1, s.newCount)
        assertEquals(listOf(false, true, false), s.lines.filterIsInstance<ConversationLine.Message>().map { it.new })
        assertEquals("Tommy wrote 1 message further on, in S2:E6.", s.furtherOn!!.english())
    }

    @Test fun aFilmGroupsMessagesOutsideThePlaybackAreNotWhileWatching() {
        val s = shown(note("a", "tommy", "show", 1, positionMs = -1), episodic = false)
        assertEquals("Not while watching", (s.lines.first() as ConversationLine.Heading).words.english())
        assertNull(s.furtherOn)
        assertEquals(1, s.latest.size)
    }

    @Test fun aReplyQuotesOnlyWhatTheViewerHasReached() {
        val s = shown(
            note("a", "tommy", "e4", 1),
            note("b", "tommy", "e6", 2),
            note("c", "suzy", "show", 3, positionMs = -1).copy(replyTo = "a"),
            note("d", "suzy", "show", 4, positionMs = -1).copy(replyTo = "b"),
            note("e", "suzy", "show", 5, positionMs = -1).copy(replyTo = "gone"),
        )
        val replies = s.lines.filterIsInstance<ConversationLine.Message>().associate { it.note.id to it.reply }
        assertEquals("a", (replies["c"] as Reply.Quoted).note.id)
        // Further on: who, never what.
        assertEquals(Reply.FurtherOn("Tommy"), replies["d"])
        assertEquals(Reply.Gone, replies["e"])
        assertNull(replies["a"])
    }

    @Test fun reactionsAreCountedPerEmojiWithTheViewersOwnMarked() {
        // The emoji themselves don't matter here.
        val reacted = note("a", "tommy", "e4", 1).copy(
            reactions = listOf(NoteReaction("suzy", "Suzy", "laugh"), NoteReaction("me", "Me", "laugh"), NoteReaction("suzy", "Suzy", "fire")),
        )
        val counts = (shown(reacted).lines.last() as ConversationLine.Message).reactions
        assertEquals(listOf(ReactionCount("laugh", 2, true, listOf("Suzy", "")), ReactionCount("fire", 1, false, listOf("Suzy"))), counts)
    }
}
