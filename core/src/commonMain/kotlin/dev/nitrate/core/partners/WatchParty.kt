package dev.nitrate.core.partners

import dev.nitrate.core.words.Clock
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.words

/**
 * A watch group's recurring Group Watch Session (Companion feature `party`; called "party" in code
 * and stored data, which keep their names): one or more weekdays
 * ([days], 0 = Sunday) at [hour]:[minute] in the server's time zone, kept with the group's
 * schedule ([GroupSchedule.party]) and changed by a majority like the rest of it. It holds nothing
 * back: it's when the group meets to watch its next part together in one watch party.
 */
data class PartyTime(
    val days: List<Int>, val hour: Int = 20, val minute: Int = 0,
    /** How the sessions share out a group's titles: [ONE], [TURNS] or [EACH]. */
    val titles: String = ONE,
    /** Each title's own time, for [EACH] (one without days has no session). */
    val each: List<PartyTitle> = emptyList(),
) {
    /** Whether each title has a session of its own. */
    val separate: Boolean get() = titles == EACH

    /** Whether it names a time at all. */
    val set: Boolean get() = if (separate) each.any { it.time.days.isNotEmpty() } else days.isNotEmpty()

    /** When [titleId]'s session is: the group's time, unless each title has its own (null: it has none). */
    fun of(titleId: String?): PartyTime? = if (!separate) this else each.firstOrNull { it.titleId == titleId }?.time

    /**
     * The same times with a group's [all] titles shared out another way. Going over to one session
     * each, the titles start on days following one another, so that no two are at the same time.
     */
    fun sharing(way: String, all: List<GroupTitle>): PartyTime = when {
        way == titles -> this
        way == EACH -> copy(titles = EACH, each = all.distinctBy { it.id }.mapIndexed { i, t -> PartyTitle(t.id, t.name, PartyTime(days.map { (it + i) % 7 }.sorted(), hour, minute)) })
        separate -> (each.firstOrNull { it.time.days.isNotEmpty() }?.time ?: PartyTime(days, hour, minute)).copy(titles = way)
        else -> copy(titles = way)
    }

    /** With [title]'s own session at [time]. */
    fun with(title: GroupTitle, time: PartyTime): PartyTime = copy(
        each = PartyTitle(title.id, title.name, time).let { own -> if (each.any { it.titleId == title.id }) each.map { if (it.titleId == title.id) own else it } else each + own },
    )

    /** "Thursdays at 8:00 PM"; ", each title in turn" after it; "The Bear (Thursdays at 8:00 PM) and Severance (Fridays at 9:00 PM)" where each has its own. */
    val label: Words get() = when {
        separate -> WatchPartners.names(each.filter { it.time.days.isNotEmpty() }.map { words("partners_party_title_at", it.name, it.time.when_) })
        titles == TURNS -> words("partners_party_in_turn", when_)
        else -> when_
    }

    /** "Thursdays 8pm", "Mondays and Thursdays 8:30pm", "Every day 8pm". */
    private val when_: Words get() {
        val d = days.distinct().sorted().filter { it in 0..6 }
        val when_ = when {
            d.size == 7 -> words("partners_party_every_day")
            else -> WatchPartners.names(d.map { EVERY[it] })
        }
        return words("partners_party_days_at", when_, Clock(hour, minute))
    }

    /**
     * The first time after [nowMs] it's set for, with the server's time zone [offsetMinutes] from
     * UTC (as the server last said; a clock change between loads is put right at the next load).
     */
    fun nextAfter(nowMs: Long, offsetMinutes: Int): Long? {
        if (days.isEmpty()) return null
        val offsetMs = offsetMinutes * 60_000L
        val localNow = nowMs + offsetMs
        val today = localNow.floorDiv(DAY_MS)
        for (i in 0..7) {
            val day = today + i
            if (weekday(day) !in days) continue
            val at = day * DAY_MS + (hour * 60 + minute) * 60_000L - offsetMs
            if (at > nowMs) return at
        }
        return null
    }

    companion object {
        /** One session for all the group's titles: the one watched most lately, unless a member chose another for that session. */
        const val ONE = "one"

        /** One session for all the titles, taking them in turn. */
        const val TURNS = "turns"

        /** A session of its own for each title. */
        const val EACH = "each"

        /** The ways to share out several titles, with what each means under it. */
        val WAYS: List<Triple<String, Words, Words>> = listOf(
            Triple(ONE, words("partners_party_way_one"), words("partners_party_way_one_note")),
            Triple(TURNS, words("partners_party_way_turns"), words("partners_party_way_turns_note")),
            Triple(EACH, words("partners_party_way_each"), words("partners_party_way_each_note")),
        )

        /** "Sundays" … "Saturdays": a weekly day in a sentence. */
        val EVERY = listOf(
            words("partners_every_sunday"), words("partners_every_monday"), words("partners_every_tuesday"), words("partners_every_wednesday"),
            words("partners_every_thursday"), words("partners_every_friday"), words("partners_every_saturday"),
        )

        const val DAY_MS = 86_400_000L

        /** 0 = Sunday for a day count since 1 January 1970 (a Thursday). */
        fun weekday(day: Long): Int = (day + 4).mod(7L).toInt()
    }
}

/** When one of a group's titles has its own session. */
data class PartyTitle(val titleId: String, val name: String, val time: PartyTime)

/** A postponement that took effect: "Suzy pushed it back 15 min". */
data class PartyDelay(val name: String, val minutes: Int, val mine: Boolean)

/** A postponement (+30, +60) or "Not tonight" waiting for the group's votes ([voted]: the user answered; [mine]: the user asked). */
data class PartyAsk(val id: String, val fromName: String, val kind: String, val minutes: Int, val yes: List<String>, val no: List<String>, val voted: Boolean, val mine: Boolean) {
    val skip get() = kind == SKIP

    /** "Suzy asks to postpone by 30 minutes", "Suzy asks to skip tonight's Group Watch Session". */
    val text: Words get() = if (skip) words("partners_party_ask_skip", fromName) else plural("partners_party_ask_later", minutes, fromName, minutes)

    companion object {
        const val LATER = "later"
        const val SKIP = "skip"
    }
}

/**
 * A group's next (or current) watch party as the user sees it: set for [atMs], starting at
 * [startsAtMs] after postponements, playing [partId] ("S1:E4" or a film's name in [partLabel]),
 * and what happened to it. [nextAtMs] is the one after, so a phone can set its reminder for it
 * too; [offsetMinutes] is the server's time zone's offset, for showing times as the group set them.
 */
data class WatchParty(
    val groupId: String,
    val atMs: Long,
    val startsAtMs: Long,
    val partId: String? = null,
    val partLabel: String? = null,
    val delays: List<PartyDelay> = emptyList(),
    /** The user may still push it back 15 minutes (once each per night, before it starts). */
    val canPushBack: Boolean = true,
    val ask: PartyAsk? = null,
    /** The others who can't make it. */
    val cantMake: List<String> = emptyList(),
    val iCantMake: Boolean = false,
    val skipped: Boolean = false,
    val started: Boolean = false,
    val startedBy: String? = null,
    val sessionId: String? = null,
    val nextAtMs: Long = atMs + 7 * PartyTime.DAY_MS,
    val offsetMinutes: Int = 0,
    /** Which of the group's progress [partId] is next in ([GroupIds]); null: not known. */
    val runId: String? = null,
    /** The name of the title [partId] is from, where the session is for several titles. */
    val playsTitle: String? = null,
    /** Who chose that title for this session (null: nobody did). */
    val chosenBy: String? = null,
    val chosenByMe: Boolean = false,
) {
    /** "8:00", "8:15" (the group's time, as set). */
    val clock: Words get() = clockAt(startsAtMs, offsetMinutes)

    /**
     * When it is, for the group's card on Home, beside "Watch live": "Tonight 8:15 PM", "Thursday 8:00 PM"; null
     * when it's off, the user can't make it, its time has come ([missed]) or it's a week away or more.
     */
    fun liveAt(nowMs: Long): Words? = if (going && nowMs < startsAtMs && daysAway(nowMs) < 7) at(nowMs) else null

    /** Whether it starts later today. */
    fun todayAt(nowMs: Long): Boolean = going && nowMs < startsAtMs && daysAway(nowMs) == 0L

    /**
     * Its time gone by with nobody having started it: "Live session was set for 8:15 PM"; null otherwise
     * (one going on now is said by the session itself, [TogetherRow.line]).
     */
    fun missed(nowMs: Long): Words? =
        if (going && !started && nowMs >= startsAtMs && nowMs < startsAtMs + GRACE_MS) words("partners_watch_live_past", clock) else null

    private fun daysAway(nowMs: Long): Long {
        val offsetMs = offsetMinutes * 60_000L
        return (startsAtMs + offsetMs).floorDiv(PartyTime.DAY_MS) - (nowMs + offsetMs).floorDiv(PartyTime.DAY_MS)
    }

    private fun at(nowMs: Long): Words = when (daysAway(nowMs)) {
        0L -> if ((startsAtMs + offsetMinutes * 60_000L).mod(PartyTime.DAY_MS) >= EVENING_MS) words("partners_watch_live_tonight", clock) else words("partners_watch_live_today", clock)
        1L -> words("partners_watch_live_tomorrow", clock)
        else -> words("partners_watch_live_day", dayOf(startsAtMs, offsetMinutes), clock)
    }

    /** When this party's reminder is due: 15 minutes before it starts. */
    val reminderAtMs: Long get() = startsAtMs - LEAD_MS

    /** Whether it's on and the user is going (else no reminder for it). */
    val going: Boolean get() = !skipped && !iCantMake

    /**
     * When this device should remind the user next (null: nothing to remind of): this party's
     * reminder while it's still ahead and on, else the next one's.
     */
    fun nextReminderAt(nowMs: Long): Long? = when {
        going && reminderAtMs > nowMs -> reminderAtMs
        nextAtMs - LEAD_MS > nowMs -> nextAtMs - LEAD_MS
        else -> null
    }

    /** Whether it's tonight's, near enough to join now (from an hour before until it's over). */
    fun joinable(nowMs: Long): Boolean = !skipped && nowMs >= startsAtMs - JOIN_EARLY_MS && nowMs < startsAtMs + GRACE_MS

    /** "Watch live · Tonight 8:15 PM · S1:E4", "Live session was set for 8:15 PM · S1:E4", "Tonight's Group Watch Session is off". */
    fun line(nowMs: Long): Words {
        val tonight = startsAtMs - nowMs < 18 * 3_600_000L
        if (skipped) return if (tonight) words("partners_party_tonight_off") else words("partners_party_next_off")
        val head = missed(nowMs) ?: listOf(WATCH_LIVE, at(nowMs)).joined()
        return listOfNotNull(head, partLabel?.let { Words.plain(it) }).joined()
    }

    companion object {
        /** What a planned Group Watch Session is called wherever it says when: be there at that time. */
        val WATCH_LIVE = words("partners_watch_live")

        const val LEAD_MS = 15 * 60_000L
        const val JOIN_EARLY_MS = 60 * 60_000L
        const val GRACE_MS = 3 * 3_600_000L

        /** From 5 PM on it's "tonight". */
        const val EVENING_MS = 17 * 3_600_000L

        /** "8:00 PM" at [ms] in a zone [offsetMinutes] from UTC. */
        fun clockAt(ms: Long, offsetMinutes: Int): Words {
            val minutes = (ms + offsetMinutes * 60_000L).floorDiv(60_000L).mod(24 * 60L).toInt()
            return Words("", listOf(Clock(minutes / 60, minutes % 60)))
        }

        /** "Thursday" at [ms] in a zone [offsetMinutes] from UTC. */
        fun dayOf(ms: Long, offsetMinutes: Int): Words =
            Words("", listOf(GroupSchedule.DAYS[PartyTime.weekday((ms + offsetMinutes * 60_000L).floorDiv(PartyTime.DAY_MS))]))
    }
}

/**
 * What the Companion tells a member's open apps about a group's watch party at once (a Jellyfin
 * message between sessions with the header [HEADER], never shown as a message): the reminder 15
 * minutes before ([REMINDER]), a postponement ([PUSHED]), a request to agree to ([ASKED]), tonight
 * being off ([SKIPPED]), the start-without question ([WITHOUT]), anything else ([CHANGED]).
 */
data class PartyNews(
    val kind: String,
    val groupId: String,
    val seriesName: String,
    val others: List<String>,
    val byName: String?,
    val byMe: Boolean,
    val minutes: Int,
    val party: WatchParty?,
) {
    companion object {
        const val HEADER = "Nitrate.Party"
        const val REMINDER = "reminder"
        const val PUSHED = "pushed"
        const val ASKED = "asked"
        const val SKIPPED = "skipped"
        const val WITHOUT = "without"
        const val CHANGED = "changed"

        /** Not from the server: the user opened tonight's party by hand (a card's group choices, Settings). */
        const val OPEN = "open"

        /** The news in a message's text (null when it isn't any). */
        fun decode(text: String): PartyNews? = dev.nitrate.core.jellyfin.decodePartyNews(text)
    }
}

/**
 * What to ask the user about a group's watch party, and the buttons: the reminder ("Watch
 * live with Tommy & Suzy · 8:00 · S1:E4": Join, +15/+30/+60 min, Not tonight, Can't make it), a
 * postponement to agree to, the start-without question, or news to acknowledge. Easy mode keeps
 * only Join and Not tonight.
 */
data class PartyPrompt(val groupId: String, val title: Words, val text: Words, val choices: List<PartyChoice>, val party: WatchParty) {
    companion object {
        /** "Tommy", "Tommy & Suzy", "Tommy, Suzy & Kim". */
        fun names(others: List<String>): Words = if (others.isEmpty()) words("partners_party_your_group") else WithChip.and(others)

        /**
         * The prompt for [news] (null: nothing to ask, e.g. the user did it themselves, or it's
         * a change that only updates what's shown).
         */
        fun of(news: PartyNews, easy: Boolean = false): PartyPrompt? {
            val p = news.party ?: return null
            val with = names(news.others)
            val by: Any = news.byName ?: words("partners_party_someone")
            val series = Words.plain(news.seriesName)
            return when (news.kind) {
                PartyNews.REMINDER -> if (!p.going) null else reminder(news.groupId, with, series, p, easy)
                PartyNews.OPEN -> if (p.skipped) PartyPrompt(
                    news.groupId, series, words("partners_party_off_this_time", with, news.seriesName),
                    listOf(PartyChoice.Ok), p,
                ) else reminder(news.groupId, with, series, p, easy)
                PartyNews.PUSHED -> if (news.byMe) null else PartyPrompt(
                    news.groupId, words("partners_party_moved"), words("partners_party_moved_by", by, news.minutes, p.clock),
                    listOf(PartyChoice.Ok), p,
                )
                PartyNews.ASKED -> {
                    val ask = p.ask ?: return null
                    if (news.byMe || ask.voted) null
                    else PartyPrompt(
                        news.groupId, words("partners_party_with", with), words("partners_party_agree", ask.text),
                        listOf(PartyChoice.Vote(ask.id, true), PartyChoice.Vote(ask.id, false)), p,
                    )
                }
                PartyNews.SKIPPED -> if (news.byMe) null else PartyPrompt(
                    news.groupId, words("partners_party_none_tonight"), words("partners_party_tonight_off_with", with, news.seriesName),
                    listOf(PartyChoice.Ok), p,
                )
                PartyNews.WITHOUT -> {
                    if (p.iCantMake || p.cantMake.isEmpty() || p.started) return null
                    val missing = names(p.cantMake)
                    PartyPrompt(
                        news.groupId, words("partners_party_with", with),
                        if (p.cantMake.size == 1) words("partners_party_without_one", missing) else words("partners_party_without_all", missing),
                        listOf(PartyChoice.Join, PartyChoice.NotTonight), p,
                    )
                }
                else -> null
            }
        }

        /** The reminder (also what opening tonight's party from a card or Settings shows). */
        fun reminder(groupId: String, with: Words, title: Words, p: WatchParty, easy: Boolean = false): PartyPrompt {
            val from = p.playsTitle?.takeIf { p.partLabel != null && it != p.partLabel }?.let { words("partners_session_from", it) }
            val text = listOfNotNull(words("partners_party_with", with), p.clock, p.partLabel?.let { Words.plain(it) }, from).joined()
            val choices = buildList {
                add(PartyChoice.Join)
                if (!easy) {
                    if (p.canPushBack) add(PartyChoice.Later(15))
                    if (p.ask == null || p.ask.mine) {
                        add(PartyChoice.Later(30))
                        add(PartyChoice.Later(60))
                    }
                }
                if (p.ask == null || p.ask.mine) add(PartyChoice.NotTonight)
                if (!easy && !p.iCantMake) add(PartyChoice.CantMake)
                p.ask?.takeIf { !it.voted && !it.mine && !easy }?.let { add(PartyChoice.Vote(it.id, true)); add(PartyChoice.Vote(it.id, false)) }
            }
            val note = listOfNotNull(
                text,
                if (p.chosenByMe) words("partners_party_you_chose") else p.chosenBy?.let { words("partners_party_they_chose", it) },
                p.ask?.takeIf { !it.mine }?.let { words("partners_party_sentence", it.text) },
                p.delays.lastOrNull()?.let { d -> if (d.mine) words("partners_party_you_postponed", d.minutes) else words("partners_party_they_postponed", d.name, d.minutes) },
            ).joined(words("words_newline"))
            return PartyPrompt(groupId, title, note, choices, p)
        }
    }
}

/** A button of a [PartyPrompt]. */
sealed interface PartyChoice {
    val label: Words

    /** Join (the first to join starts the watch party). */
    data object Join : PartyChoice { override val label = words("partners_party_join") }

    /** Push it back: 15 at once, 30 and 60 ask the group. */
    data class Later(val minutes: Int) : PartyChoice { override val label = words("partners_party_later", minutes) }

    /** Ask the group to skip tonight (if it doesn't pass, the user can't make it). */
    data object NotTonight : PartyChoice { override val label = words("partners_party_not_tonight") }

    /** Just the user can't make it; the others go ahead without them. */
    data object CantMake : PartyChoice { override val label = words("partners_party_cant_make") }

    data class Vote(val requestId: String, val yes: Boolean) : PartyChoice { override val label = if (yes) words("partners_party_yes") else words("partners_party_no") }

    data object Ok : PartyChoice { override val label = words("partners_party_ok") }
}

/** What joining tonight's party means: start it (the user's first), or join the live session already going (null while its starter sets it up). */
data class PartyJoin(val start: Boolean, val sessionId: String?, val partId: String?, val runId: String? = null)
