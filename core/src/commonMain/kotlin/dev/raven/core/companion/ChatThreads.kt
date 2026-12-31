package dev.raven.core.companion

import dev.raven.core.words.Words
import dev.raven.core.words.words
import dev.raven.core.words.plural
import dev.raven.core.partners.PartyTime

/**
 * One conversation of a watch group on one of its titles (Companion `threads`), as the viewer sees
 * it on one part: everything any member writes on any part of that title, whenever they watch,
 * goes into the group's current thread. The group's creator can start a new one (a rewatch); the
 * older ones are kept and can be replayed.
 */
data class ChatThread(
    val id: String,
    /** When it was started. */
    val startedMs: Long = 0,
    /** How many of its messages on this part the viewer may read. */
    val count: Int = 0,
    /** The group's current thread: what's written goes here, and its messages pop up as they're reached. */
    val current: Boolean = false,
    /** The viewer made it a favourite: the server's time rules never delete it. */
    val favourite: Boolean = false,
    /** An Individual thread's owner (user id; null: a group's thread). */
    val owner: String? = null,
    /** Someone else's Individual thread shared with the viewer: its owner's name ("Will"). */
    val sharedBy: String? = null,
    /** When it was shared with the viewer. */
    val sharedAtMs: Long = 0,
    /** The owner's own: who it's shared with now. */
    val sharedWith: List<ThreadShare> = emptyList(),
) {
    /** An Individual thread (the viewer's own, or shared with them). */
    val individual: Boolean get() = owner != null
}

/**
 * A title's chats as its details page lists them: each group's threads, and the viewer's own
 * Individual threads with those shared with them ([soloOn]: the server keeps Individual chat).
 */
data class ChatLists(val groups: List<ThreadGroup> = emptyList(), val solo: List<ChatThread> = emptyList(), val soloOn: Boolean = false) {
    val mine: List<ChatThread> get() = solo.filter { it.sharedBy == null }
    val sharedWithMe: List<ChatThread> get() = solo.filter { it.sharedBy != null }

    /** Every thread listed, to find a picked one by id. */
    val all: List<ChatThread> get() = groups.flatMap { it.threads } + solo
}

/** Who an Individual thread is shared with: one of the owner's watch groups ([groupId]) or a person ([userId]), by name. */
data class ThreadShare(val groupId: String? = null, val userId: String? = null, val name: String, val atMs: Long = 0)

/** Who the owner can share an Individual thread with: their watch groups on its title, and the people they can see (never private accounts). */
data class ShareChoices(val groups: List<NoteGroup>, val people: List<SharePerson>)

/** A person to share with. */
data class SharePerson(val id: String, val name: String)

/** One of the viewer's watch groups on a title, with its threads on it (the current one first). */
data class ThreadGroup(
    val groupId: String,
    /** The group's titles' names. */
    val title: String,
    /** The group's title holding this part. */
    val titleId: String,
    /** The viewer made the group: they may start a new thread. */
    val canStart: Boolean,
    val threads: List<ChatThread>,
) {
    val current: ChatThread? get() = threads.firstOrNull { it.current }
    val older: List<ChatThread> get() = threads.filter { !it.current }
}

/**
 * A part's conversations for the viewer: their groups on it, each group's threads, and the current
 * threads' messages they may read; with Individual chat (`solothreads`, [soloOn]) their own Individual
 * threads (the current one first) and those shared with them ([solo]).
 */
data class TitleThreads(
    val groups: List<NoteGroup>,
    val threads: List<ThreadGroup>,
    val notes: List<TimelineNote>,
    val solo: List<ChatThread> = emptyList(),
    val soloOn: Boolean = false,
    /** The part's own quick replies, as the Companion keeps them; null when it has none yet. */
    val quick: TitleReplies? = null,
) {
    /** The viewer's own Individual threads. */
    val mine: List<ChatThread> get() = solo.filter { it.sharedBy == null }

    /** Others' Individual threads shared with the viewer. */
    val sharedWithMe: List<ChatThread> get() = solo.filter { it.sharedBy != null }
}

/**
 * A Live Group Session's conversation on one title: the thread everyone there writes into
 * ([chatId], the group's current one), and the older thread someone there picked to replay for
 * everyone ([along], by [by]) with its messages as the viewer gets them (brought ones only for the session).
 */
data class SessionChat(val chatId: String?, val along: String?, val by: String?, val notes: List<TimelineNote>)

/** Threads' words and rules (no I/O). */
object Threads {
    /**
     * The day a thread was started, on the device's own calendar: "2026/11/22" ([offsetMinutes]: the
     * device's time zone's offset from UTC at that moment).
     */
    fun date(ms: Long, offsetMinutes: Int): String {
        val (y, m, d) = civil((ms + offsetMinutes * 60_000L).floorDiv(PartyTime.DAY_MS))
        return "$y/" + m.toString().padStart(2, '0') + "/" + d.toString().padStart(2, '0')
    }

    private fun civil(day: Long): Triple<Long, Int, Int> {
        // Days since 1970-01-01 to year, month, day (Howard Hinnant's algorithm).
        val z = day + 719_468
        val era = z.floorDiv(146_097)
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
        val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
        val y = yoe + era * 400 + if (m <= 2) 1 else 0
        return Triple(y, m, d)
    }

    /** "14 messages", "1 message". */
    fun count(n: Int): Words = plural("chat_messages", n, n)

    /** A thread's name: "Started 2026/10/02" ([offsetAt]: the device's offset from UTC in minutes at a moment). */
    fun name(thread: ChatThread, offsetAt: (Long) -> Int): Words = words("chat_thread_started", date(thread.startedMs, offsetAt(thread.startedMs)))

    /** Its second line: "14 messages" (on this part), "No messages". */
    fun detail(thread: ChatThread): Words = if (thread.count == 0) words("chat_no_messages") else count(thread.count)

    /**
     * What a playback is in: "Chat · Will", "Chat · Individual", or a replay: "Replaying 2026/10/02 ·
     * Will", "Replaying Will's chat · 2026/11/28" (someone's Individual thread shared with the viewer).
     */
    fun line(replaying: String?, groups: List<ThreadGroup>, who: String?, solo: List<ChatThread> = emptyList(), offsetAt: (Long) -> Int): Words {
        val older = replaying?.let { id -> (groups.flatMap { it.threads } + solo).firstOrNull { it.id == id } }
        val what = when {
            older?.sharedBy != null -> words("chat_line_replaying", sharedName(older, offsetAt))
            older != null -> words("chat_line_replaying", date(older.startedMs, offsetAt(older.startedMs)))
            replaying != null -> words("chat_line_replaying_earlier")
            else -> words("chat_line_chat")
        }
        return if (who == null) what else words("chat_line_who", what, who)
    }

    /** Someone's Individual thread shared with the viewer: "Will's chat · 2026/11/28" (the day it was started). */
    fun sharedName(thread: ChatThread, offsetAt: (Long) -> Int): Words = date(thread.startedMs, offsetAt(thread.startedMs)).let { day ->
        thread.sharedBy?.let { words("chat_shared_name", it, day) } ?: words("chat_shared_name_someone", day)
    }

    /** Who the owner's Individual thread is shared with: "Not shared", "Shared with Will & Kim" (groups and people by name). */
    fun sharing(thread: ChatThread): Words =
        if (thread.sharedWith.isEmpty()) words("chat_not_shared") else words("chat_shared_with", dev.raven.core.words.listed(thread.sharedWith.map { it.name }))

    /** One of the user's own Individual threads: its count, and who it's shared with when it is ("14 messages · Shared with Will"). */
    fun mineDetail(thread: ChatThread): Words =
        if (thread.sharedWith.isEmpty()) detail(thread) else words("chat_detail_sharing", detail(thread), sharing(thread))

    /** A thread in a list, under its heading: its day ("2026/10/19"), the current one "Now · 2026/11/27", someone else's "Will · 2026/11/20". */
    fun listed(thread: ChatThread, offsetAt: (Long) -> Int): Words {
        val day = date(thread.startedMs, offsetAt(thread.startedMs))
        return when {
            thread.sharedBy != null -> words("chat_listed_by", thread.sharedBy, day)
            thread.current -> words("chat_listed_now", day)
            else -> Words.plain(day)
        }
    }

    /** A list's headings, with the people mark (Group) or the check (Individual, Shared). */
    val SHARED = words("chat_heading_shared")

    /** What the heart beside a thread says: "Favourite" or "Not a favourite". */
    fun heart(thread: ChatThread): Words = if (thread.favourite) FAVOURITE else NOT_FAVOURITE

    val FAVOURITE = words("chat_favourite")
    val NOT_FAVOURITE = words("chat_not_favourite")

    /** What a playback shows: the replayed thread's messages, then the current thread's (here), each once. */
    fun showing(along: List<TimelineNote>, here: List<TimelineNote>): List<TimelineNote> {
        val ids = HashSet<String>()
        return (along + here).filter { ids.add(it.id) }.sortedWith(compareBy({ it.positionMs }, { it.atMs }))
    }
}
