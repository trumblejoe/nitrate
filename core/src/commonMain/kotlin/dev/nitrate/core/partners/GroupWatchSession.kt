package dev.nitrate.core.partners

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.words
import kotlin.math.abs

/**
 * One person in a Group Watch Session, as the server last heard ([positionMs] already moved on to
 * [GroupWatchSession.serverTimeMs] while playing).
 */
data class SessionMember(
    val id: String,
    val name: String,
    val me: Boolean,
    val positionMs: Long,
    val paused: Boolean = false,
    /** Sets the group's pace: whoever started it while they're in it, else who joined first. */
    val leader: Boolean = false,
    /** Joined in time to start together. */
    val together: Boolean = true,
)

/**
 * A Group Watch Session (Companion feature `sessions`): a watch group watching one part ([itemId])
 * at the same moment, each on their own player. Times are the server's clock ([serverTimeMs] is
 * its clock as it answered; [SessionClock] turns them into this device's).
 */
data class GroupWatchSession(
    val id: String,
    val groupId: String,
    val itemId: String,
    /** "S1:E4", or a film's name. */
    val partLabel: String?,
    /** The group's titles' names. */
    val title: String,
    val startedBy: String,
    val startedByMe: Boolean,
    val state: String,
    /** The moment every player starts (server clock; null while it gathers). */
    val startAtMs: Long?,
    /** Where in the part everyone starts. */
    val startMs: Long,
    /** Where the group was at [serverTimeMs]. */
    val positionMs: Long,
    val paused: Boolean,
    /** Until when joining still starts together (server clock). */
    val gatherUntilMs: Long,
    val members: List<SessionMember>,
    /** Whether the user is in it. */
    val joined: Boolean,
    val serverTimeMs: Long,
    /**
     * The ordinary channel it watches live (Companion feature [CHANNEL_FEATURE]; null: one part of the
     * group's titles). [title] is then the channel's name, [partLabel] the program's, and it goes from
     * program to program by itself; nothing in it counts for the group.
     */
    val channelId: String? = null,
    /** Which of the channel's programs, counted from where the group tuned in. */
    val program: Int = 0,
    /** This device is still finishing [program] while the group has gone on to the next (`GroupSessions`). */
    val finishing: Boolean = false,
    /** Which of the group's progress it counts for ([GroupIds]): [itemId]'s in the title it was started from. */
    val runId: String = groupId,
    /** It can go on with another of the group's titles as a part ends (its players don't go on by themselves). */
    val continues: Boolean = false,
    /** What it can go on with, a part having ended for someone, while they choose. */
    val choosing: SessionChoosing? = null,
) {
    val live: Boolean get() = state != ENDED

    /** Joining now starts together with the rest (it hasn't started yet). */
    val startsTogether: Boolean get() = state == WAITING || state == STARTING

    /** Everyone in it but the user. */
    val others: List<SessionMember> get() = members.filter { !it.me }

    val me: SessionMember? get() = members.firstOrNull { it.me }

    /** What stays the same while it plays on: who is in it, what it plays and whether it has started, for the cards that say it's live. */
    val summary: GroupWatchSession get() = copy(
        state = if (startsTogether) WAITING else state, startAtMs = null, positionMs = 0, paused = false, gatherUntilMs = 0, serverTimeMs = 0, choosing = null,
        members = members.map { it.copy(positionMs = 0, paused = false) }.sortedBy { it.id },
    )

    /** Who sets the pace. */
    val leader: SessionMember? get() = members.firstOrNull { it.leader }

    /** What it plays, for prompts: "S1:E4 of The Bear", "The Bear on Comedy" (a channel), or the title. */
    val what: Words get() = if (channelId != null && !partLabel.isNullOrEmpty()) words("partners_on_channel", partLabel, title) else SessionWords.what(partLabel, title)

    companion object {
        const val WAITING = "waiting"
        const val STARTING = "starting"
        const val PLAYING = "playing"
        const val ENDED = "ended"

        /** The Companion feature. */
        const val FEATURE = "sessions"

        /** The Companion feature for watching a channel in one. */
        const val CHANNEL_FEATURE = "channelsessions"

        /** How long one started from a phone's remote waits for the group (its starter says when with Start now). */
        const val REMOTE_GATHER_MINUTES = 15
    }
}

/** One of the group's titles a session can go on with: its next part ([partLabel]: "S1:E4", or a film's name). */
data class SessionOption(val runId: String, val titleId: String, val title: String, val partId: String, val partLabel: String?) {
    /** The part under the title's name (null: a film on its own, already named). */
    val part: Words? get() = partLabel?.takeIf { it.isNotBlank() && it != title }?.let(Words::plain)
}

/** What a session's people choose from once a part has ended, until [untilMs] (the server's clock); with no choice it's over for them. */
data class SessionChoosing(val untilMs: Long, val options: List<SessionOption>)

/** A join's answer: the session, where this player starts, and whether it starts together with the rest (at the countdown). */
data class SessionJoin(val session: GroupWatchSession, val startMs: Long, val together: Boolean)

/**
 * What the Companion told this app about a Group Watch Session (a "Nitrate.Party" message of kind
 * `session`): [event] ([STARTED], [COUNTDOWN], [JOINED], [LEFT], [PAUSE], [PLAY], [SEEK], [ENDED]),
 * by whom ([byName], [byMe]), where ([positionMs]) and the session as the user sees it.
 */
data class SessionNews(
    val event: String,
    val groupId: String,
    val seriesName: String,
    val others: List<String>,
    val byName: String?,
    val byMe: Boolean,
    val positionMs: Long,
    val session: GroupWatchSession,
) {
    companion object {
        const val KIND = "session"
        const val STARTED = "started"
        const val COUNTDOWN = "countdown"
        const val JOINED = "joined"
        const val LEFT = "left"
        const val PAUSE = "pause"
        const val PLAY = "play"
        const val SEEK = "seek"
        const val ENDED = "ended"

        /** A channel's next program, for those who have finished the last. */
        const val NEXT = "next"

        /** A part has ended for someone: what to go on with is being chosen ([GroupWatchSession.choosing]). */
        const val CHOOSING = "choosing"

        fun decode(text: String): SessionNews? = dev.nitrate.core.jellyfin.decodeSessionNews(text)
    }
}

/**
 * The difference between the server's clock and this device's, from answers that carry the
 * server's time: the server's time is taken as the middle of the round trip, and the sample with
 * the shortest round trip so far wins (the least room for error).
 */
class SessionClock(offsetMs: Long = 0) {
    /** Server time minus this device's time. */
    var offsetMs: Long = offsetMs
        private set
    private var bestTripMs = Long.MAX_VALUE

    /** An answer carrying the server's time [serverMs], asked at [sentMs] and answered at [receivedMs] (this device's clock). */
    fun sample(serverMs: Long, sentMs: Long, receivedMs: Long) {
        val trip = (receivedMs - sentMs).coerceAtLeast(0)
        if (trip > bestTripMs) return
        bestTripMs = trip
        offsetMs = serverMs - (sentMs + receivedMs) / 2
    }

    /** The server's time when this device says [localMs]. */
    fun serverAt(localMs: Long): Long = localMs + offsetMs

    /** This device's time for the server's [serverMs]. */
    fun localAt(serverMs: Long): Long = serverMs - offsetMs
}

/**
 * Something about the others in a Group Watch Session the player shows over the video, with the
 * one thing it offers ([action], null: only words). Never acted on by itself: pausing or jumping
 * because someone else did is the user's choice.
 */
sealed interface SessionNotice {
    val text: Words
    val action: Words?

    /** How long it shows. */
    val showMs: Long get() = 10_000

    /** "Sam paused · Pause too". */
    data class Paused(val by: String, val positionMs: Long) : SessionNotice {
        override val text get() = words("partners_notice_paused", by)
        override val action get() = words("partners_notice_pause_too")
    }

    /** "Sam is playing again · Play too". */
    data class Played(val by: String) : SessionNotice {
        override val text get() = words("partners_notice_played", by)
        override val action get() = words("partners_notice_play_too")
    }

    /** "Sam jumped to 24:10 · Jump too". */
    data class Jumped(val by: String, val positionMs: Long) : SessionNotice {
        override val text get() = words("partners_notice_jumped", by, SessionSync.clock(positionMs))
        override val action get() = words("partners_notice_jump_too")
    }

    /** "12 s behind Sam · Catch up" / "12 s ahead of Sam · Go back to Sam": [targetMs] is where they are. */
    data class Drift(val name: String, val apartMs: Long, val targetMs: Long) : SessionNotice {
        val behind: Boolean get() = apartMs > 0
        override val text get() = if (behind) words("partners_notice_behind", SessionSync.apart(abs(apartMs)), name) else words("partners_notice_ahead", SessionSync.apart(abs(apartMs)), name)
        override val action get() = if (behind) words("partners_notice_catch_up") else words("partners_notice_go_back", name)
        override val showMs: Long get() = 15_000
    }

    /** "Suzy joined". */
    data class Joined(val name: String) : SessionNotice {
        override val text get() = words("partners_notice_joined", name)
        override val action: Words? get() = null
        override val showMs: Long get() = 5_000
    }

    /** "Suzy left". */
    data class Left(val name: String) : SessionNotice {
        override val text get() = words("partners_notice_left", name)
        override val action: Words? get() = null
        override val showMs: Long get() = 5_000
    }

    /** "Tommy ended the Group Watch Session": the player carries on alone. */
    data class Ended(val by: String?) : SessionNotice {
        override val text get() = by?.let { words("partners_notice_ended_by", it) } ?: words("partners_notice_ended")
        override val action: Words? get() = null
    }
}

/** The pure rules of keeping a Group Watch Session's players together. */
object SessionSync {
    /** Each player reports where it is this often (and at once on a pause, a play after one, or a jump). */
    const val REPORT_MS = 10_000L

    /** Further apart than this from the group's leader, the player offers to catch up. */
    const val DRIFT_MS = 10_000L

    /** After "Catch up" (or a jump) the drift isn't offered again for this long, so it settles first. */
    const val SETTLE_MS = 20_000L

    /** Where member [m] of [s] is at the server's [serverNowMs]. */
    fun positionOf(s: GroupWatchSession, m: SessionMember, serverNowMs: Long): Long =
        if (m.paused || !started(s, serverNowMs)) m.positionMs
        else m.positionMs + (serverNowMs - maxOf(s.serverTimeMs, s.startAtMs ?: s.serverTimeMs)).coerceAtLeast(0)

    /** Where the group is at the server's [serverNowMs]: its start until the countdown ends, then its leader's pace. */
    fun groupPosition(s: GroupWatchSession, serverNowMs: Long): Long = when {
        !started(s, serverNowMs) -> s.startMs
        s.paused -> s.positionMs
        else -> s.positionMs + (serverNowMs - maxOf(s.serverTimeMs, s.startAtMs ?: s.serverTimeMs)).coerceAtLeast(0)
    }

    /** Whether the countdown is over at [serverNowMs]. */
    fun started(s: GroupWatchSession, serverNowMs: Long): Boolean = s.startAtMs?.let { serverNowMs >= it } ?: false

    /** Whole seconds left of the countdown ("3, 2, 1"), null outside it. */
    fun countdown(s: GroupWatchSession, serverNowMs: Long): Int? {
        val at = s.startAtMs ?: return null
        val left = at - serverNowMs
        return if (left <= 0) null else ((left + 999) / 1000).toInt()
    }

    /**
     * Where a player joining [s] at [serverNowMs] starts: everyone in the first minute starts
     * together at the start; later, where the group is now, or the beginning ([fromStart]).
     */
    fun joinAt(s: GroupWatchSession, serverNowMs: Long, fromStart: Boolean): Long = when {
        s.startsTogether -> s.startMs
        fromStart -> 0
        else -> groupPosition(s, serverNowMs)
    }

    /**
     * Whom this player keeps pace with: the leader, unless that's the user (then nobody: the
     * others keep pace with them); with no leader, the one in the middle of the others.
     */
    fun reference(s: GroupWatchSession, serverNowMs: Long): SessionMember? {
        val leader = s.leader
        if (leader != null) return leader.takeIf { !it.me }
        val others = s.others.sortedBy { positionOf(s, it, serverNowMs) }
        return others.getOrNull(others.size / 2)
    }

    /**
     * "12 s behind Sam · Catch up": this player at [myPositionMs] is more than [DRIFT_MS] from whom
     * it keeps pace with ([reference], playing; this player paused or not: [myPaused], so Catch up
     * also plays on). Null when close enough, before the start, or when they're paused (a pause has
     * its own notice).
     */
    fun drift(s: GroupWatchSession, myPositionMs: Long, @Suppress("UNUSED_PARAMETER") myPaused: Boolean, serverNowMs: Long): SessionNotice.Drift? {
        if (!s.live || s.finishing || !started(s, serverNowMs)) return null
        val ref = reference(s, serverNowMs) ?: return null
        if (ref.paused) return null
        val theirs = positionOf(s, ref, serverNowMs)
        val apart = theirs - myPositionMs
        if (abs(apart) <= DRIFT_MS) return null
        // Rounded to whole seconds, as said.
        return SessionNotice.Drift(ref.name, apart / 1000 * 1000, theirs)
    }

    /** What the player shows for [news] (null: nothing, e.g. what the user did themselves). */
    fun noticeOf(news: SessionNews): SessionNotice? {
        if (news.byMe && news.event != SessionNews.ENDED) return null
        val by = news.byName ?: "Someone"
        return when (news.event) {
            SessionNews.PAUSE -> SessionNotice.Paused(by, news.positionMs)
            SessionNews.PLAY -> SessionNotice.Played(by)
            SessionNews.SEEK -> SessionNotice.Jumped(by, news.positionMs)
            SessionNews.JOINED -> SessionNotice.Joined(by)
            SessionNews.LEFT -> SessionNotice.Left(by)
            SessionNews.ENDED -> if (news.byMe) null else SessionNotice.Ended(news.byName)
            else -> null
        }
    }

    /** "24:10", "1:02:03". */
    fun clock(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val sec = total % 60
        val ss = sec.toString().padStart(2, '0')
        return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$ss" else "$m:$ss"
    }

    /** "12 s", "3 min", "1 min 20 s". */
    fun apart(ms: Long): Words {
        val s = ms / 1000
        return when {
            s < 60 -> words("partners_apart_seconds", s)
            s % 60 == 0L -> words("partners_apart_minutes", s / 60)
            else -> words("partners_apart_both", s / 60, s % 60)
        }
    }
}

/** A choice of [SessionPrompt]. */
sealed interface SessionChoice {
    val label: Words

    /** Join: together at the countdown, or at where the group is now. */
    data class Join(override val label: Words = words("partners_party_join")) : SessionChoice

    /** "Start from the beginning" (a late joiner). */
    data object FromStart : SessionChoice { override val label = words("partners_session_from_start") }

    /** From the group's card: what pressing it does without a session. */
    data object OnMyOwn : SessionChoice { override val label = words("partners_session_on_my_own") }

    data object NotNow : SessionChoice { override val label = words("partners_session_not_now") }

    /** The starter: "Start now" without waiting for the rest. */
    data object StartNow : SessionChoice { override val label = words("partners_session_start_now") }
}

/** Words about sessions and asks. */
object SessionWords {
    /** What it plays: "S1:E4 of The Bear", or the title ("something" without either). */
    fun what(partLabel: String?, title: String): Words {
        val t = title.takeIf { it.isNotBlank() }
        return when {
            partLabel != null && t != null -> words("partners_part_of", partLabel, t)
            partLabel != null -> Words.plain(partLabel)
            t != null -> Words.plain(t)
            else -> words("partners_something")
        }
    }
}

/**
 * "Tommy started a Group Watch Session · S1:E4 of The Bear": the join prompt (both apps; outside the
 * player a dialog/sheet, in another player a note that never takes focus). Late: "Join at 12:30"
 * and "Start from the beginning".
 */
data class SessionPrompt(val sessionId: String, val title: Words, val text: Words, val choices: List<SessionChoice>) {
    companion object {
        val TITLE = words("partners_setup_session")

        /**
         * The prompt for [s] at the server's [serverNowMs]; null when the user is in it already or it's over.
         * [onMyOwn]: asked by pressing the group's card, which can still be played alone.
         */
        fun of(s: GroupWatchSession, serverNowMs: Long, easy: Boolean = false, onMyOwn: Boolean = false): SessionPrompt? {
            if (!s.live || s.joined) return null
            val not = listOfNotNull(SessionChoice.OnMyOwn.takeIf { onMyOwn }, SessionChoice.NotNow)
            val started = if (s.startedByMe) words("partners_session_you_started", s.what) else words("partners_session_started", s.startedBy, s.what)
            return if (s.startsTogether) SessionPrompt(
                s.id, TITLE, listOfNotNull(started, with(s)).joined(), listOf(SessionChoice.Join()) + not,
            ) else {
                val at = SessionSync.groupPosition(s, serverNowMs)
                val join = SessionChoice.Join(words("partners_session_join_at", SessionSync.clock(at)))
                SessionPrompt(
                    s.id, TITLE, words("partners_session_they_are_at", started, SessionSync.clock(at)),
                    // A channel is watched live: never from the beginning.
                    if (easy || s.channelId != null) listOf(join) + not
                    else listOf(join, SessionChoice.FromStart) + not,
                )
            }
        }

        private fun with(s: GroupWatchSession): Words? =
            s.others.filter { it.name != s.startedBy }.map { it.name }.takeIf { it.isNotEmpty() }?.let { words("partners_session_with", WatchPartners.names(it)) }

        /**
         * What the starter sees while it gathers: "Waiting for Tommy & Suzy · Start now"
         * (null once it's counting down or playing, or for anyone else).
         */
        fun waiting(s: GroupWatchSession, group: WatchGroup?): Words? {
            if (s.state != GroupWatchSession.WAITING) return null
            if (s.program > 0) return if (s.channelId != null) words("partners_session_waiting_finish") else words("partners_session_waiting_finish_part")
            val inIt = s.members.map { it.id }.toSet()
            val missing = group?.others.orEmpty().filter { it.id !in inIt }.map { it.name }
            return if (missing.isEmpty()) words("partners_session_starting_together") else words("partners_session_waiting_join", WatchPartners.names(missing))
        }
    }
}

/**
 * A Group Watch Session as the phone's remote shows it (the TV hosting it): what it plays and
 * where it stands, "Waiting for Suzy · Kim is in · starts by itself in 12 min", and what its
 * starter may do from there.
 */
object SessionStatus {
    /** Who in [group] hasn't joined [s] yet. */
    fun waitingFor(s: GroupWatchSession, group: WatchGroup?): List<String> {
        val inIt = s.members.map { it.id }.toSet()
        return group?.others.orEmpty().filter { it.id !in inIt }.map { it.name }
    }

    fun line(s: GroupWatchSession, group: WatchGroup?): Words {
        val others = s.others.map { it.name }
        return when (s.state) {
            GroupWatchSession.WAITING -> {
                val waiting = waitingFor(s, group)
                val left = ((s.gatherUntilMs - s.serverTimeMs) / 60_000).coerceAtLeast(0)
                listOfNotNull(
                    waiting.takeIf { it.isNotEmpty() }?.let { words("partners_status_waiting", WatchPartners.names(it)) } ?: words("partners_status_everyone"),
                    others.takeIf { it.isNotEmpty() && waiting.isNotEmpty() }?.let { if (it.size == 1) words("partners_status_is_in", it[0]) else words("partners_status_are_in", WatchPartners.names(it)) },
                    if (left >= 1) words("partners_status_starts_in", left) else words("partners_status_starts_soon"),
                ).joined()
            }
            GroupWatchSession.STARTING -> words("partners_status_starting")
            GroupWatchSession.PLAYING -> if (others.isEmpty()) words("partners_status_playing_alone") else words("partners_status_watching_with", WatchPartners.names(others))
            else -> words("partners_status_ended")
        }
    }

    /** The starter can start it without waiting for the rest. */
    fun canStartNow(s: GroupWatchSession) = s.startedByMe && s.state == GroupWatchSession.WAITING

    /** The starter can end it for everyone. */
    fun canEnd(s: GroupWatchSession) = s.startedByMe && s.live
}

/**
 * "Ask to watch together" (Companion feature [FEATURE]): a member asks their group to start a
 * Group Watch Session of one part, now or a postpone step later; the first to take it hosts it
 * (their app starts the session and plays it), and the asker joins as usual.
 */
data class WatchAsk(
    val id: String,
    val groupId: String,
    val itemId: String,
    /** "S1:E4", or a film's name. */
    val partLabel: String?,
    /** The group's titles' names. */
    val title: String,
    val fromName: String,
    val fromMe: Boolean,
    /** When they'd like to start (server clock). */
    val atMs: Long,
    val state: String,
    /** Who said "Start it". */
    val takenBy: String?,
    val takenByMe: Boolean,
    /** Who said Not now. */
    val declined: List<String>,
    val serverTimeMs: Long,
    /** Which of the group's progress it's for ([GroupIds]). */
    val runId: String = groupId,
) {
    /** What it plays: "S1:E4 of The Bear", or the title. */
    val what: Words get() = SessionWords.what(partLabel, title)

    /** Still to be answered. */
    val open: Boolean get() = state == OPEN

    /** It's for later (not now). */
    val later: Boolean get() = atMs > serverTimeMs + 60_000

    companion object {
        const val OPEN = "open"
        const val TAKEN = "taken"
        const val DECLINED = "declined"
        const val CANCELLED = "cancelled"
        const val EXPIRED = "expired"

        /** The Companion feature. */
        const val FEATURE = "asks"

        /** When an ask may be for: now, or the postpone steps (minutes). */
        val WHEN = listOf(0, 15, 30, 60)

        /** How each [WHEN] reads on its button. */
        fun whenLabel(minutes: Int): Words = when (minutes) {
            0 -> words("partners_ask_when_now")
            60 -> words("partners_ask_when_hour")
            else -> words("partners_ask_when_minutes", minutes)
        }
    }
}

/** What the Companion tells an app about an ask (on the "Nitrate.Party" messages, kind [KIND]). */
data class AskNews(val event: String, val ask: WatchAsk, val byName: String?) {
    companion object {
        const val KIND = "ask"
        const val ASKED = "asked"
        const val TAKEN = "taken"
        const val DECLINED = "declined"
        const val CANCELLED = "cancelled"
        const val EXPIRED = "expired"
        /** A later ask's time came: whoever took it starts it now. */
        const val DUE = "due"

        fun decode(text: String): AskNews? = dev.nitrate.core.jellyfin.decodeAskNews(text)
    }
}

/**
 * The words around asks: the question to the group ("Grandma would like to watch S1:E4 of The Bear
 * together · now"), the reminder at its time for whoever took it, and what the asker hears back.
 */
object AskPrompt {
    /** The question to someone in the group. */
    fun question(a: WatchAsk, clock: (Long) -> Any): Pair<Words, Words> =
        words("partners_ask_question_title", a.fromName) to
            (if (a.later) words("partners_ask_question_later", a.what, clock(a.atMs), minutesUntil(a)) else words("partners_ask_question_now", a.what))

    /** "Start it" (now), or "Start it at 9:30". */
    fun startLabel(a: WatchAsk, clock: (Long) -> Any): Words = if (a.later) words("partners_ask_start_at", clock(a.atMs)) else words("partners_ask_start")

    /** For whoever took a later ask, when its time comes. */
    fun due(a: WatchAsk): Pair<Words, Words> = words("partners_ask_due_title") to words("partners_ask_due", a.fromName, a.what)

    /** What the asker hears ([news] about their own ask), or null when it needs no word. */
    fun toAsker(news: AskNews): Words? {
        val by: Any = news.byName ?: words("partners_party_someone")
        return when (news.event) {
            AskNews.TAKEN -> if (news.ask.later) words("partners_ask_taken_later", by, news.ask.what) else words("partners_ask_taken_now", by, news.ask.what)
            AskNews.DECLINED -> if (news.ask.state == WatchAsk.DECLINED) words("partners_ask_declined_all", news.ask.what) else words("partners_ask_declined", by)
            AskNews.EXPIRED -> words("partners_ask_expired", news.ask.what)
            else -> null
        }
    }

    private fun minutesUntil(a: WatchAsk) = ((a.atMs - a.serverTimeMs + 59_999) / 60_000).coerceAtLeast(1)
}
