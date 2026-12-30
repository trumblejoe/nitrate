package dev.raven.core.remote

import dev.raven.core.words.Words
import dev.raven.core.companion.ChatKind
import dev.raven.core.companion.Moments
import dev.raven.core.companion.Notes
import dev.raven.core.companion.ReplyGroup
import dev.raven.core.companion.ThreadGroup
import dev.raven.core.companion.Threads
import dev.raven.core.companion.TimelineNote
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The chat of what the user's TV is playing, as it shows it, told to the user's phones so their
 * remote can chat through the TV ([RemoteChatDo]): the phone sends nothing to the server itself;
 * the TV posts what it's handed at its own position, in its chat, for its group. Sent like
 * [RemotePrompt]s, between the user's own sessions: on each change, and again every
 * [RemotePrompt.REPEAT_MS] while the TV plays it; [GONE] when it stops.
 */
@Serializable
data class RemoteChatState(
    /** The TV's device id (the phone matches it to the session it's controlling). */
    val deviceId: String,
    val itemId: String,
    val on: Boolean,
    /** Which conversation and who with: "Group chat · Will", "Replaying 2026/10/02 · Will". */
    val line: String,
    /** The last few messages up to where the TV is (never further on). */
    val recent: List<Line> = emptyList(),
    /** The title's own emojis and the usual ones, first in the emoji list. */
    val emojis: List<String> = emptyList(),
    /** The replies list, by heading. */
    val replies: List<Replies> = emptyList(),
    /** In a Live Group Session: the phone offers one-press reactions, and those that fill the screen. */
    val session: Boolean = false,
) {
    @Serializable data class Replies(val name: String, val lines: List<String>)

    @Serializable data class Line(val name: String, val at: String, val text: String, val reaction: Boolean = false, val userId: String = "")

    companion object {
        const val STATE = "Raven.ChatState"
        const val GONE = "Raven.ChatGone"
        /** How many recent messages go to the phone. */
        const val RECENT = 6

        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

        fun encode(s: RemoteChatState) = json.encodeToString(serializer(), s)
        fun decode(text: String): RemoteChatState? = runCatching { json.decodeFromString(serializer(), text) }.getOrNull()

        /** The state of a TV's chat, from what its player shows ([offsetAt]: the TV's offset from UTC in minutes, for a replay's date). */
        suspend fun of(
            deviceId: String,
            itemId: String,
            on: Boolean,
            who: String?,
            replaying: String?,
            threads: List<ThreadGroup>,
            history: List<TimelineNote>,
            emojis: List<String>,
            replies: List<ReplyGroup>,
            say: suspend (Words) -> String,
            session: Boolean = false,
            offsetAt: (Long) -> Int,
        ) = RemoteChatState(
            deviceId = deviceId,
            itemId = itemId,
            on = on,
            line = say(Threads.line(replaying.takeIf { on }, threads, who, offsetAt = offsetAt)),
            recent = if (on) history.takeLast(RECENT).map { Line(it.userName, Moments.clock(it.positionMs), say(Notes.text(it)), it.kind == ChatKind.REACTION, it.userId) } else emptyList(),
            emojis = emojis,
            replies = replies.map { g -> Replies(say(g.name), g.lines.map { say(it) }) },
            session = session,
        )
    }
}

/** What a phone's remote asks the TV's chat to do: send a message or reaction, or turn it on or off (for this playback). */
@Serializable
data class RemoteChatDo(val kind: Kind, val text: String? = null, val on: Boolean? = null) {
    enum class Kind { TEXT, REACTION, TURN }

    companion object {
        const val HEADER = "Raven.ChatDo"
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
        fun encode(d: RemoteChatDo) = json.encodeToString(serializer(), d)
        fun decode(text: String): RemoteChatDo? = runCatching { json.decodeFromString(serializer(), text) }.getOrNull()
    }
}
