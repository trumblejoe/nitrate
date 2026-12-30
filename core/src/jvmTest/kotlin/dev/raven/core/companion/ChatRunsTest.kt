package dev.raven.core.companion

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChatRunsTest {
    private fun said(who: String, atMs: Long, new: Boolean = false, reply: Reply? = null) =
        ConversationLine.Message(TimelineNote("$who$atMs", who, who, "e1", atMs, ChatKind.TEXT, "Hello"), mine = false, between = false, new = new, reply = reply)

    @Test fun onePersonsMessagesCloseTogetherAreOneRun() {
        assertTrue(ChatRuns.joins(said("Will", 1_000), said("Will", 30_000)))
        assertFalse(ChatRuns.joins(said("Will", 1_000), said("Suzy", 2_000)))
        assertFalse(ChatRuns.joins(said("Will", 1_000), said("Will", 90_000)))
        assertFalse(ChatRuns.joins(null, said("Will", 1_000)))
    }

    @Test fun aReplyOrTheFirstNewOneStartsItsOwn() {
        assertFalse(ChatRuns.joins(said("Will", 1_000), said("Will", 2_000, reply = Reply.Gone)))
        assertFalse(ChatRuns.joins(said("Will", 1_000), said("Will", 2_000, new = true)))
    }
}
