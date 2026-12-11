package dev.nitrate.core.companion

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.listed
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.words

/**
 * A watch group's whole conversation on one of its titles, as the group's page shows it (Companion
 * `groupconversation`): every message of the thread the viewer may read, on any part of the title or
 * written between parts, earliest written first, and how far the viewer has read it.
 */
data class GroupConversation(
    /** The thread shown (the group's current one unless an older one was asked for); null before anyone wrote. */
    val threadId: String? = null,
    val startedMs: Long = 0,
    /** The viewer made the group: they may start a new thread. */
    val canStart: Boolean = false,
    /** The group's threads on the title, newest first (the first is current). */
    val threads: List<ChatThread> = emptyList(),
    val notes: List<TimelineNote> = emptyList(),
    /** When the newest message the viewer had read in the current thread was written (0: none). */
    val readUpToMs: Long = 0,
)

/** One line of a conversation as the group's page shows it. */
sealed interface ConversationLine {
    /** Where the messages below it were written: a part ("S2:E4") or between parts. */
    data class Heading(val words: Words) : ConversationLine

    /** A message the viewer may see now. [between]: written between parts (no point in a part). */
    data class Message(val note: TimelineNote, val mine: Boolean, val between: Boolean, val new: Boolean) : ConversationLine
}

/** What the group's page shows of a conversation (see [Conversations.shown]). */
data class ShownConversation(
    val lines: List<ConversationLine>,
    /** "Tommy wrote 4 messages further on, in S2:E5 and S2:E6." (null: nothing further on). */
    val furtherOn: Words?,
    /** Messages by others the viewer hasn't read yet (only those shown: never one further on). */
    val newCount: Int,
    /** When the newest message shown was written: what the page marks read (0: none). */
    val newestMs: Long,
    /** The latest messages shown, newest last (the page's panel shows a few). */
    val latest: List<ConversationLine.Message>,
)

/**
 * The spoiler rule for a group's conversation, as in the player: the viewer sees a message only once
 * they have watched up to it; of messages further on, only who wrote them and on which parts. Their
 * own messages and those written between parts are always shown. No I/O.
 */
object Conversations {
    /** Written between parts: kept on the title itself, at no point in it. */
    fun between(note: TimelineNote, titleId: String): Boolean = note.positionMs < 0 || note.itemId == titleId

    /**
     * [conversation] as the viewer [selfId] may see it on the group's page for [titleId].
     * [upTo]: how far into a part the viewer has watched (`Long.MAX_VALUE` once watched, else the
     * resume point; null: a part the page doesn't know, kept back). [label]: a part's short name
     * ("S2:E4"), never an episode's name. [episodic]: the title is a show (its parts are episodes).
     */
    fun shown(
        conversation: GroupConversation,
        titleId: String,
        selfId: String?,
        episodic: Boolean,
        upTo: (itemId: String) -> Long?,
        label: (itemId: String) -> String?,
    ): ShownConversation {
        val lines = ArrayList<ConversationLine>()
        val hidden = ArrayList<TimelineNote>()
        var place: String? = null
        var newCount = 0
        var newest = 0L
        for (note in conversation.notes.sortedBy { it.atMs }) {
            val mine = note.userId == selfId
            val between = between(note, titleId)
            val seen = mine || between || (upTo(note.itemId)?.let { note.positionMs <= it } ?: false)
            if (!seen) {
                hidden += note
                continue
            }
            val here = if (between) BETWEEN else note.itemId
            if (here != place) {
                lines += ConversationLine.Heading(
                    when {
                        !between -> Words.plain(label(note.itemId) ?: "")
                        episodic -> words("conversation_between_episodes")
                        else -> words("conversation_not_while_watching")
                    },
                )
                place = here
            }
            val new = !mine && note.atMs > conversation.readUpToMs
            if (new) newCount++
            newest = maxOf(newest, note.atMs)
            lines += ConversationLine.Message(note, mine, between, new)
        }
        return ShownConversation(lines, furtherOn(hidden, label), newCount, newest, lines.filterIsInstance<ConversationLine.Message>().takeLast(LATEST))
    }

    /** "Tommy wrote 4 messages further on, in S2:E5 and S2:E6." */
    fun furtherOn(hidden: List<TimelineNote>, label: (String) -> String?): Words? {
        if (hidden.isEmpty()) return null
        val names = hidden.map { it.userName }.distinct()
        val parts = hidden.sortedBy { it.atMs }.map { it.itemId }.distinct().mapNotNull(label).distinct()
        val who = listed(names)
        return if (parts.isEmpty()) plural("conversation_further_on", hidden.size, who, hidden.size)
        else plural("conversation_further_on_in", hidden.size, who, hidden.size, listed(parts))
    }

    /** How many of the latest messages the group's page shows in its panel. */
    const val LATEST = 4

    private const val BETWEEN = "\u0000between"
}
