package dev.raven.core.partners

import dev.raven.core.words.Clock
import dev.raven.core.words.DayDate
import dev.raven.core.words.Weekday
import dev.raven.core.words.Words
import dev.raven.core.words.joined
import dev.raven.core.words.listed
import dev.raven.core.words.plural
import dev.raven.core.words.words
import dev.raven.core.model.AirDates
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.plugins.GuardAction
import dev.raven.core.plugins.GuardChoice
import dev.raven.core.plugins.GuardDecision
import dev.raven.core.plugins.PlaybackGuard
import dev.raven.core.plugins.PluginHost
import dev.raven.core.plugins.step
import dev.raven.core.writing.UserRef
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.update

/**
 * One of a watch group's titles (a show, a film, a playlist or a collection), with what the
 * group's schedule holds back in it now: [lockedFromId] and everything after it isn't out yet (it
 * opens at [opensAtMs], [opensDay] 0 = Sunday in the schedule's time zone, or once someone watches
 * the part before it); with Together on, [togetherFromId] is the first part nobody in the group
 * has watched with it.
 */
data class GroupTitle(
    val id: String,
    val name: String,
    val lockedFromId: String? = null,
    val opensAtMs: Long? = null,
    val opensDay: Int? = null,
    val togetherFromId: String? = null,
    /** The other members who can't open all of it on this server (empty: everyone can). */
    val reach: List<MemberReach> = emptyList(),
    /** On its broadcast schedule: the day [lockedFromId] comes round (days since 1 January 1970). */
    val opensOn: Long? = null,
    /** The order the group watches its parts in, where that isn't the title's own (its broadcast schedule's); null: it is. */
    val order: List<String>? = null,
    /** The year its broadcast schedule starts in, when the group follows it on that; null: at the group's own pace. */
    val broadcastYear: Int? = null,
    /** The user's own playlist of the same list, where this is the group's own copy of it (each person has one). */
    val ownId: String? = null,
) {
    /**
     * "Sam can't open The Bear on this server…" for each member short of it, or null: what the
     * group sees so a title nobody told them was off-limits doesn't just sit unwatched.
     */
    val reachNote: Words? get() = reach.takeIf { it.isNotEmpty() }?.map { it.note(name) }?.joined(words("words_space"))
}

/** Where the user stopped a part watching it for a group, and when ([atMs]). */
data class GroupResume(val positionMs: Long, val atMs: Long)

/** A member who can open only [parts] of a title's [of] parts on this server (0: none of it). */
data class MemberReach(val name: String, val parts: Int, val of: Int) {
    fun note(title: String): Words =
        if (parts <= 0) words("partners_reach_none", name, title)
        else words("partners_reach_some", name, parts, of, title)
}

/**
 * People and the titles they watch together ([titles]: e.g. Severance and The Bear with Tommy),
 * with one schedule and one Live Group Session; [others] are the members besides the user. A
 * pair is a group of two; one title can be in several groups. [seriesId]/[seriesName] and the
 * lock fields are the first title's (all there was before groups had several).
 *
 * The user's groups ([PartnersInfo.groups]) have one title each, with the group's progress in it: a
 * group of several titles is there once for each, and twice for a title watched both at its own pace
 * and on its broadcast schedule ([GroupIds]). [PartnersInfo.whole] has each group once, with all of them.
 */
data class WatchGroup(
    val id: String,
    val seriesId: String,
    val seriesName: String,
    val others: List<UserRef>,
    val sinceMs: Long,
    /** How the titles are let out, and the Together switch ([GroupSchedule.together]); null: all at once, Together off. */
    val schedule: GroupSchedule? = null,
    /** A change to the schedule waiting for votes. */
    val pending: ScheduleChange? = null,
    /** The first title's first part not out yet (it and everything after it), if any. */
    val lockedFromId: String? = null,
    val opensAtMs: Long? = null,
    /** The day [lockedFromId] opens (0 = Sunday), in the schedule's time zone. */
    val opensDay: Int? = null,
    /** With Together on: the first title's first part nobody in the group has watched with it. */
    val togetherFromId: String? = null,
    /**
     * What the user watched as far as this group goes (the parts of its titles in the group's
     * own record, Companion features `grouprecord`/`groupwatch`: every group keeps one). Null
     * from a server without it: Jellyfin's watched state is the group's progress then.
     */
    val ownRecord: Set<String>? = null,
    /** The group's next (or current) Live Group Session, when it has a time ([GroupSchedule.party]; Companion feature `party`). */
    val party: WatchParty? = null,
    /** The group's titles as the server sent them (Companion feature `groupwatch`); empty from older servers: [titles] is then the one title. */
    val titleList: List<GroupTitle> = emptyList(),
    /**
     * The user's resume points in this group (Companion feature `groupresume`): parts stopped
     * part-way while watching them for it, by part id. Apart from Jellyfin's resume point, which a
     * later solo play moves: the group's card resumes from here.
     */
    val resume: Map<String, GroupResume> = emptyMap(),
    /** The parts the user finished lately in this group, each with when everyone in it had (Companion feature `groupbreaks`). */
    val finished: Map<String, GroupFinish> = emptyMap(),
    /** The breaks in the group's playlists passed for everyone in it, each by the part it comes after. */
    val breaksPassed: Set<String> = emptySet(),
    /** Every title of the whole group, where this is only one of them. */
    val groupTitles: List<GroupTitle> = emptyList(),
    /** On a whole group ([PartnersInfo.whole]) whose titles each have a session of their own: all of them, the soonest ([party]) first. */
    val titleParties: List<WatchParty> = emptyList(),
    /** What its members call it ("Sunday Night Movies"; Companion feature `groupnames`: any of them may change it); empty: it goes by their names. */
    val name: String = "",
) {
    /**
     * A whole group once for each of its sessions: itself, named by the title the next one plays; or, where
     * each title has its own, one for each, with that title and its id ([GroupIds]).
     */
    val sessions: List<WatchGroup> get() = if (titleParties.isEmpty()) listOf(copy(seriesName = party?.playsTitle ?: seriesName)) else titleParties.map { p ->
        val title = titles.firstOrNull { it.id == GroupIds.title(p.groupId) } ?: titles.first()
        copy(id = p.groupId, seriesId = title.id, seriesName = title.name, party = p, titleList = listOf(title), titleParties = emptyList())
    }

    /** The whole group's id, which its people, chat, schedule and sessions go by ([id] may name one of its titles). */
    val wholeId: String get() = GroupIds.whole(id)

    /** Every title of the whole group; one watched both at its own pace and on its broadcast schedule is there twice. */
    val allTitles: List<GroupTitle> get() = groupTitles.ifEmpty { titles }

    /** Whether [titleId] is one of the whole group's titles at its own pace (not only on its broadcast schedule): what adding it would give. */
    fun hasAtOwnPace(titleId: String): Boolean = allTitles.any { it.id == titleId && it.broadcastYear == null }

    /** The year this title's broadcast schedule starts in, when this is the group following it on that. */
    val broadcastYear: Int? get() = titles.singleOrNull()?.broadcastYear

    /** On a title's broadcast schedule while the group watches it at its own pace as well: its name says which it is. */
    val besideOwnPace: Boolean get() = broadcastYear != null && allTitles.count { it.id == titles.single().id } > 1

    /** The group's titles, each with what the schedule holds back in it (older servers: the one title, from the fields above). */
    val titles: List<GroupTitle> get() = titleList.ifEmpty { listOf(GroupTitle(seriesId, seriesName, lockedFromId, opensAtMs, opensDay, togetherFromId)) }

    /** "Sam", "Frank, Tommy and Jane"; "Sam (broadcast schedule)" where they watch the title at their own pace too. */
    val label: Words get() = WatchPartners.names(others.map { it.name }).let { if (besideOwnPace) words("partners_on_broadcast", it) else it }

    /** What the group is called: its [name], else its people ([label]). */
    val called: Words get() = if (name.isBlank()) label else WithChip.nameOf(this)

    /** How its title here is paced ("Every Thursday, 7pm", "Broadcast schedule"): the schedule's words without what goes only for the group's other titles. */
    val paceLine: Words get() {
        val s = (schedule ?: GroupSchedule()).copy(together = false, party = null)
        return when {
            titles.size > 1 -> s.label
            broadcastYear != null -> words("partners_pace_label_broadcast")
            else -> s.copy(broadcasts = emptyMap()).label
        }
    }

    /** "Severance and The Bear". */
    val titleNames: Words get() = WatchPartners.names(titles.distinctBy { it.id }.map { it.name })

    /** The Together switch: spoilers by the group's progress, and playing what it hasn't watched from anywhere but its card asks first. */
    val together: Boolean get() = schedule?.together == true

    /** "If someone plays ahead: Don't allow" ([GroupSchedule.locked]), on a schedule that holds something back. */
    val locked: Boolean get() = schedule?.let { it.locked && it.active } == true

    /** Whether [titleId] is one of the group's titles. */
    fun holds(titleId: String): Boolean = titles.any { it.id == titleId }

    /** Whether the group watches [titleId], or its own copy of that playlist of the user's ([GroupTitle.ownId]). */
    fun watches(titleId: String): Boolean = titles.any { it.id == titleId || it.ownId == titleId }

    /** Whether [itemId] isn't out yet by the schedule, given its title's parts in [order]. */
    fun locks(itemId: String, order: List<String>): Boolean = titles.any { from(it.lockedFromId, itemId, it.order ?: order) }

    /** Whether nobody in the group has watched [itemId] with it yet (known with Together on; the server marks it then). */
    fun unwatchedByGroup(itemId: String, order: List<String>): Boolean = titles.any { from(it.togetherFromId, itemId, it.order ?: order) }

    /** Together on and the group hasn't watched [itemId] yet: playing it from anywhere but the group's card asks first. */
    fun needsTogether(itemId: String, order: List<String>): Boolean = together && unwatchedByGroup(itemId, order)

    /** When the title holding [itemId] lets its next part out: "Thursday 7pm" (null: once someone watches the open one). */
    fun opensLabelFor(itemId: String, order: List<String>): Words? =
        titles.firstOrNull { from(it.lockedFromId, itemId, it.order ?: order) }?.let(::opens)

    /** The moment [opensLabelFor] words, for putting one before another. */
    fun opensAtFor(itemId: String, order: List<String>): Long? =
        titles.firstOrNull { from(it.lockedFromId, itemId, it.order ?: order) }?.opensAtMs

    /** When the first held-back part opens: "Thursday 7pm". */
    val opensLabel: Words? get() = titles.firstOrNull { it.lockedFromId != null }.let { if (it != null) opens(it) else opens(opensDay) }

    /**
     * Whether the group follows [titleId] on its broadcast schedule. Years of it aren't out yet, so only the
     * group's own card and page hold it to the dates: anywhere else its titles are free to watch.
     */
    fun followsBroadcast(titleId: String): Boolean = titles.any { it.id == titleId && it.broadcastYear != null }

    /** The titles the group's schedule asks about when they're played from [card] (a group's id), or from anywhere else. */
    fun asksAbout(titleId: String, card: String?): Boolean = holds(titleId) && (card == id || !followsBroadcast(titleId))

    private fun opens(title: GroupTitle): Words? =
        if (followsBroadcast(title.id)) title.opensOn?.let { Words("", listOf(DayDate(it))) } else opens(title.opensDay ?: opensDay)

    private fun opens(day: Int?): Words? = schedule?.let { s -> day?.let { words("partners_opens_at", Weekday(it), Clock(s.hour, s.minute)) } }

    private fun from(fromId: String?, itemId: String, order: List<String>): Boolean {
        val from = fromId?.let(order::indexOf)?.takeIf { it >= 0 } ?: return false
        return order.indexOf(itemId) >= from
    }
}

/**
 * How a group lets its titles out: all at once ([BINGE]), or one new part of each title every 2
 * days, every 3 days or weekly on [day], at [hour]:[minute] in the server's time zone. Anything
 * someone in the group has watched with it always stays open; only what nobody has watched yet is
 * paced. [locked] is "If someone plays ahead" (stored as `Locked`; off, "Ask first", by default
 * and for schedules stored before it): off, playing ahead of the schedule says when it opens and
 * offers to watch it for oneself; on ("Don't allow"), Raven refuses a part not out yet from
 * anywhere, and with Together on plays what the group hasn't watched yet only together.
 * [together] is the Together switch (stored as the older "together only"; off by default and for
 * schedules stored before it): on, spoilers are hidden by the group's progress and playing a part
 * the group hasn't watched yet from anywhere but its card asks first; off, the group only tracks
 * progress and pace. [softLock] is the old Locked/Ask first choice, kept so older servers and apps
 * read it, and ignored (never reused for [locked]).
 */
data class GroupSchedule(
    val cadence: String = BINGE,
    val day: Int = 4,
    val hour: Int = 19,
    val minute: Int = 0,
    val softLock: Boolean = false,
    val together: Boolean = false,
    /** The group's recurring Live Group Session (null: none). It holds nothing back. */
    val party: PartyTime? = null,
    /** "If someone plays ahead": false "Ask first" (the default), true "Don't allow". Only matters while [active]. */
    val locked: Boolean = false,
    /** [WEEKLY]'s days (0 = Sunday); empty: the older single [day]. */
    val weekdays: List<Int> = emptyList(),
    /** [WEEKLY] every week (1) or every other week (2). */
    val everyWeeks: Int = 1,
    /** [EVERY_FEW_DAYS]: every how many days (2–7). */
    val everyDays: Int = 2,
    /** [MONTHLY]: the day of the month (1–28). */
    val monthDay: Int = 1,
    /** How many parts each release opens (1–3). */
    val perRelease: Int = 1,
    /** The first part waits for the first release (else it's open at once). */
    val firstLocked: Boolean = false,
    /** The group's titles go one after another ([titleOrder]); else each keeps its own pace (separate, the default). */
    val sequential: Boolean = false,
    /** The titles' order when [sequential] (ids; the rest after, in the group's order). */
    val titleOrder: List<String> = emptyList(),
    /**
     * The titles followed on their broadcast schedule ([dev.raven.core.playlists.BroadcastSchedule]), each with the
     * year that starts in: their parts open on their own days; the pace is for the group's other titles.
     */
    val broadcasts: Map<String, Int> = emptyMap(),
    /**
     * Those of [broadcasts] asked for beside the group's own pace that begin with what it has watched so
     * far, rather than fresh. Only said when one is asked for: the server never sends it back once it's agreed.
     */
    val carry: Set<String> = emptySet(),
) {
    /** Whether the pace holds anything back. */
    val paced get() = cadence in PACED

    val limits get() = paced || broadcasts.isNotEmpty()

    /** With [titleId] on its broadcast schedule from [year] ([carried]: beginning with what was watched so far); null: at the group's pace only. */
    fun broadcasting(titleId: String, year: Int?, carried: Boolean = false): GroupSchedule = copy(
        broadcasts = if (year == null) broadcasts - titleId else broadcasts + (titleId to year),
        carry = if (year != null && carried) carry + titleId else carry - titleId,
    )

    /** [WEEKLY]'s days, the older single [day] when none are listed. */
    val days: List<Int> get() = weekdays.ifEmpty { listOf(day.coerceIn(0, 6)) }.sorted()

    /** Whether it holds anything back: paced, or Together on. */
    val active get() = limits || together

    /** "Together" / "Together off". */
    val how: Words get() = howLabel(together)

    /** "7:00 PM", "19:30", as the user's language writes it. */
    val clock: Words get() = clockOf(hour, minute)

    /** The pace in a few words, for "ahead of your weekly schedule": "weekly", "every 2 days"... */
    val pace: Words get() = when (cadence) {
        DAILY -> words("partners_pace_daily")
        DAYS2 -> words("partners_pace_every_days", 2)
        DAYS3 -> words("partners_pace_every_days", 3)
        EVERY_FEW_DAYS -> words("partners_pace_every_days", everyDays.coerceIn(2, 7))
        WEEKLY -> if (everyWeeks >= 2) words("partners_pace_every_other_week") else words("partners_pace_weekly")
        MONTHLY -> words("partners_pace_monthly")
        else -> words("partners_pace_binge")
    }

    /**
     * "Binge", "Every 2 days, 7pm", "Thursdays 7pm", with ", together" when Together is on,
     * "Broadcast schedule" where only that holds titles back (else ", broadcast schedules" after the pace), ", locked" when playing ahead isn't allowed, and the Live Group Session's time.
     */
    val label: Words get() = listOfNotNull(
        if (!paced && broadcasts.isNotEmpty()) words("partners_pace_label_broadcast") else paceLabel,
        words("partners_schedule_broadcast").takeIf { paced && broadcasts.isNotEmpty() },
        words("partners_schedule_together").takeIf { together },
        words("partners_schedule_locked").takeIf { locked && active },
        partyLabel,
    ).joined(words("words_comma"))

    /**
     * The pace alone: "Daily, 7pm", "Every 4 days, 7pm", "Thursdays 7pm", "Mon, Wed and Fri 9pm",
     * "Every other Thursday 7pm", "Monthly on the 1st, 8pm", "Binge"; ", 2 at a time" when a release opens more than one.
     */
    val paceLabel: Words get() = listOfNotNull(
        when (cadence) {
            DAILY -> words("partners_pace_label_daily", clock)
            DAYS2 -> words("partners_pace_label_every_days", 2, clock)
            DAYS3 -> words("partners_pace_label_every_days", 3, clock)
            EVERY_FEW_DAYS -> words("partners_pace_label_every_days", everyDays.coerceIn(2, 7), clock)
            WEEKLY -> {
                val d = days
                when {
                    d.size == 1 && everyWeeks >= 2 -> words("partners_pace_label_other_day", Weekday(d[0]), clock)
                    d.size == 1 -> words("partners_pace_label_day", Weekday(d[0]), clock)
                    everyWeeks >= 2 -> words("partners_pace_label_other_days", listed(d.map { Weekday(it, short = true) }), clock)
                    else -> words("partners_pace_label_days", listed(d.map { Weekday(it, short = true) }), clock)
                }
            }
            MONTHLY -> words("partners_pace_label_monthly", monthDay.coerceIn(1, 28), clock)
            else -> words("partners_pace_label_binge")
        },
        words("partners_pace_at_a_time", perRelease.coerceIn(1, 3)).takeIf { paced && perRelease > 1 },
    ).joined(words("words_comma"))

    /**
     * What accepting an invite agrees to, one short point each (the invite's prompt lists them):
     * the pace, playing ahead, Together, the Live Group Session's time. Empty when nothing's kept.
     * Where some of [titles] follow their broadcast schedule, each way says which titles it's for;
     * a pace left with no title isn't said, unless the group is [running] already (a title can be
     * watched both ways there).
     */
    fun termLines(titles: List<GroupTitle> = emptyList(), running: Boolean = false): List<Words> = buildList {
        val (broadcast, others) = titles.partition { it.id in broadcasts }
        broadcast.forEach { add(words("partners_terms_title_broadcast", it.name, broadcasts.getValue(it.id))) }
        if (limits) {
            if (broadcast.isNotEmpty() && others.isNotEmpty()) add(words("partners_terms_title_pace", WatchPartners.names(others.map { it.name }), paceLabel))
            else if (paced && (broadcast.isEmpty() || running)) add(words("partners_terms_pace", paceLabel))
            if (paced && firstLocked) add(words("partners_terms_first_locked"))
            if (paced && sequential) add(words("partners_terms_sequential"))
            add(if (locked) words("partners_terms_ahead_no") else words("partners_terms_ahead_yes"))
        }
        if (together) add(if (locked) words("partners_terms_together_locked") else words("partners_terms_together_ask"))
        party?.takeIf { it.set }?.let { add(if (it.separate) words("partners_schedule_sessions_each", it.label) else words("partners_terms_session", it.label)) }
    }

    /** The pace picked in a picker ([pickerCadence]: the older every 2/3 days read as every few days, keeping their count). */
    fun picked(id: String): GroupSchedule = when {
        id == EVERY_FEW_DAYS && cadence == DAYS2 -> copy(cadence = id, everyDays = 2)
        id == EVERY_FEW_DAYS && cadence == DAYS3 -> copy(cadence = id, everyDays = 3)
        id == WEEKLY && weekdays.isEmpty() -> copy(cadence = id, weekdays = listOf(day.coerceIn(0, 6)))
        // No releases left for a session to follow.
        id == BINGE -> copy(cadence = id, party = party?.withoutReleases())
        else -> copy(cadence = id)
    }

    /**
     * When [titleId]'s session (null: the group's one) comes round after the one set for [lastMs], in the
     * server's time zone [offsetMinutes] from UTC; null: no more. With each release, counted on from that one.
     */
    fun sessionAfter(titleId: String?, lastMs: Long, offsetMinutes: Int): Long? {
        val time = party?.of(titleId) ?: return null
        if (!time.withReleases) return time.nextAfter(lastMs, offsetMinutes)
        if (!paced) return null
        val last = (lastMs + offsetMinutes * 60_000L).floorDiv(PartyTime.DAY_MS)
        fun week(day: Long) = (day - PartyTime.weekday(day)).floorDiv(7L)
        val next = (last + 1..last + 62).firstOrNull { day ->
            when (cadence) {
                DAYS2 -> (day - last) % 2 == 0L
                DAYS3 -> (day - last) % 3 == 0L
                EVERY_FEW_DAYS -> (day - last) % everyDays.coerceIn(2, 7) == 0L
                WEEKLY -> PartyTime.weekday(day) in days && (everyWeeks < 2 || (week(day) - week(last)) % 2 == 0L)
                MONTHLY -> AirDates.civil(day * PartyTime.DAY_MS).day == monthDay.coerceIn(1, 28)
                else -> true
            }
        } ?: return null
        return lastMs + (next - last) * PartyTime.DAY_MS
    }

    /** [WEEKLY] with [weekday] added or taken off (one always stays). */
    fun toggleDay(weekday: Int): GroupSchedule {
        val now = days
        val next = if (weekday in now) now - weekday else now + weekday
        return if (next.isEmpty()) this else copy(weekdays = next.sorted(), day = next.min())
    }

    /** [titles] in the order a [sequential] schedule plays them ([titleOrder] first, the rest as they are). */
    fun ordered(titles: List<GroupTitle>): List<GroupTitle> =
        titleOrder.mapNotNull { id -> titles.firstOrNull { it.id == id } } + titles.filter { it.id !in titleOrder }

    /** [titleId] moved [delta] places in [ordered] (the order then kept in [titleOrder]). */
    fun moved(titles: List<GroupTitle>, titleId: String, delta: Int): GroupSchedule {
        val list = ordered(titles).toMutableList()
        val at = list.indexOfFirst { it.id == titleId }.takeIf { it >= 0 } ?: return this
        val to = (at + delta).coerceIn(0, list.lastIndex)
        list.add(to, list.removeAt(at))
        return copy(titleOrder = list.map { it.id })
    }

    /** "Ask first" / "Don't allow". */
    val playAhead: Words get() = playAheadLabel(locked)

    /** The play-ahead choice's one line, for the pickers. */
    val lockNote: Words get() = when {
        !locked -> LOCK_OFF
        together && limits -> LOCK_ON
        together -> words("partners_lock_on_together")
        else -> words("partners_lock_on_paced")
    }

    /** "Live Group Session: Thursdays 8pm" (null without a time). */
    val partyLabel: Words? get() = party?.takeIf { it.set }?.let { if (it.separate) words("partners_schedule_sessions_each", it.label) else words("partners_schedule_session", it.label) }

    /** Whether there's anything to keep: it holds something back, or the group has a party time. */
    val kept get() = active || party?.set == true

    /** What accepting an invite agrees to, for the invite's text (empty when the schedule holds nothing back). */
    val terms: Words get() {
        val meet = party?.takeIf { it.set }?.let { if (it.separate) words("partners_invite_terms_meet_each", it.label) else words("partners_invite_terms_meet", it.label) }
        if (!active) return if (meet == null) Words.NONE else listOf(meet, words("partners_invite_terms_agrees")).joined(words("words_space"))
        return listOfNotNull(
            words("partners_invite_terms_pace", label).takeIf { limits },
            (if (locked) words("partners_invite_terms_ahead_no") else words("partners_invite_terms_ahead_yes")).takeIf { limits },
            (if (locked) words("partners_invite_terms_together_locked") else words("partners_invite_terms_together_ask")).takeIf { together },
            meet,
            words("partners_invite_terms_agrees"),
        ).joined(words("words_space"))
    }

    /** What the Keep pace switch does when it's on, under it whether it's on or off. */
    val togetherNote: Words get() = if (locked) words("partners_together_about_locked") else words("partners_together_about")

    /** The schedule picker's note under its choices. */
    val note: Words get() = listOfNotNull(
        words("partners_schedule_note_open"),
        words("partners_schedule_note_locked").takeIf { locked && active },
        words("partners_schedule_note_raven_only"),
    ).joined(words("words_space"))

    companion object {
        const val BINGE = "binge"
        const val DAYS2 = "days2"
        const val DAYS3 = "days3"
        const val WEEKLY = "weekly"
        const val DAILY = "daily"
        const val EVERY_FEW_DAYS = "days"
        const val MONTHLY = "monthly"

        /** Every pace that rations parts (the older every-2 and every-3 days included). */
        val PACED = setOf(DAILY, DAYS2, DAYS3, EVERY_FEW_DAYS, WEEKLY, MONTHLY)

        /** The paces offered, in order (every 2 and 3 days are now Every few days). */
        val CADENCES = listOf(BINGE to words("partners_cadence_binge"), DAILY to words("partners_cadence_daily"), EVERY_FEW_DAYS to words("partners_cadence_every_few_days"), WEEKLY to words("partners_cadence_weekly"), MONTHLY to words("partners_cadence_monthly"))

        /** What the paces mean, beside them. */
        val CADENCE_NOTE = words("partners_cadence_note")

        /** The older every-2/3-days paces read as Every few days in the pickers. */
        fun pickerCadence(cadence: String) = if (cadence == DAYS2 || cadence == DAYS3) EVERY_FEW_DAYS else cadence

        /** The minutes a release can fall on. */
        val MINUTES = listOf(0, 15, 30, 45)

        /** Parts each release opens, as offered. */
        val PER_RELEASE = (1..3).map { it to plural("partners_parts", it, it) }

        /** The first part: open at once (the default), or waiting for the first release. */
        val FIRST_CHOICES = listOf(false to words("partners_first_open_now"), true to words("partners_first_on_release"))

        /** Separate (the default) or Sequential. */
        val ORDER_CHOICES = listOf(false to words("partners_order_separate"), true to words("partners_order_sequential"))

        /** What Separate and Sequential mean, and when a playlist is better. */
        val ORDER_NOTE = words("partners_order_note")

        /** The days of the week, Sunday first (0), for the weekly pickers. */
        val DAYS = (0..6).map { Weekday(it) }

        /** What a Live Group Session is, under its heading. */
        val SESSION_NOTE = words("partners_session_note")

        /** The Together switch, as offered: off (the default) or on. */
        val HOW = listOf(false to words("partners_how_off"), true to words("partners_how_on"))

        fun howLabel(together: Boolean) = HOW.first { it.first == together }.second

        /** The play-ahead choice's heading. */
        val PLAY_AHEAD = words("partners_play_ahead")

        /** The play-ahead choice, as offered: Ask first (the default) or Don't allow. */
        val LOCK_CHOICES = listOf(false to words("partners_lock_ask_first"), true to words("partners_lock_do_not_allow"))

        fun playAheadLabel(locked: Boolean) = LOCK_CHOICES.first { it.first == locked }.second

        /** What Ask first means, in one line. */
        val LOCK_OFF = words("partners_lock_off_note")

        /** What Don't allow means (paced, Together on), in one line. */
        val LOCK_ON = words("partners_lock_on_note")

        /** The Companion feature that keeps [locked]; older plugins drop it, so the choice isn't offered there. */
        const val LOCK_FEATURE = "schedulelock"

        /** [hour]:[minute] as the user's language writes a time of day. */
        fun clockOf(hour: Int, minute: Int): Words = Words("", listOf(Clock(hour, minute)))
    }
}

/** A member's request to change a group's schedule, waiting for votes ([voted]: the user already answered). */
data class ScheduleChange(val id: String, val fromName: String, val proposed: GroupSchedule, val yes: List<String>, val no: List<String>, val voted: Boolean, val atMs: Long)

/**
 * An invite to join someone's watch-together group right now ([groupId], a SyncPlay group), with
 * what's playing when known. Open for a few hours on the server; joining or turning it down
 * dismisses it.
 */
@kotlinx.serialization.Serializable
data class WatchInvite(
    val id: String,
    val fromUserId: String,
    val fromName: String,
    val groupId: String,
    val itemId: String?,
    val itemName: String?,
    val atMs: Long,
) {
    /** "Will invites you to watch with them: Raven" (or just "… to watch with them" when nothing's playing yet). */
    val text: Words get() = itemName?.let { words("partners_watch_invite_item", fromName, it) } ?: words("partners_watch_invite", fromName)

    companion object {
        /**
         * How often the apps look for invites while open (older apps' only; Raven's own sessions
         * tell the group's apps at once), besides each time the app comes back into view.
         */
        const val CHECK_MS = 2 * 60_000L
    }
}

/**
 * An invite someone sent the user: into [groupId], or a new group with them (null).
 * [willSee] is everyone who learns the user's name and progress by accepting.
 */
data class IncomingRequest(
    val id: String,
    val fromId: String,
    val fromName: String,
    val seriesId: String,
    val seriesName: String,
    val groupId: String?,
    val willSee: List<String>,
    val atMs: Long,
    /** The group's schedule, which accepting agrees to. */
    val schedule: GroupSchedule? = null,
    /** What the group watches ([seriesId] is the first). */
    val titles: List<GroupTitle> = listOf(GroupTitle(seriesId, seriesName)),
    /** What the group is called ([WatchGroup.name]); empty: nobody has named it. */
    val groupName: String = "",
) {
    /** "Severance and The Bear". */
    val titleNames: Words get() = WatchPartners.names(titles.map { it.name })
}

/**
 * An invite laid out for its prompt (both apps): who and what as labelled lines, then what the
 * group's schedule asks as short points ([GroupSchedule.termLines]), and what accepting agrees to.
 */
data class InviteSummary(val heading: Words, val lines: List<Pair<Words, Words>>, val rules: List<Words>, val agrees: Words?) {
    companion object {
        fun of(r: IncomingRequest): InviteSummary {
            val others = r.willSee.filter { it != r.fromName }
            val lines = listOfNotNull(
                words("partners_invite_what") to r.titleNames,
                // Only them: the heading says it.
                if (others.isEmpty()) null else words("partners_invite_with") to WatchPartners.names(listOf(r.fromName) + others),
                words("partners_invite_who_sees") to words("partners_invite_who_sees_line", WatchPartners.names(r.willSee)),
                words("partners_invite_viewing") to Viewing.EXPLAINED,
            )
            val rules = r.schedule?.termLines(r.titles, running = r.groupId != null).orEmpty()
            return InviteSummary(
                words("partners_invite_heading", r.fromName), lines, rules,
                if (rules.isEmpty()) null else words("partners_invite_agrees"),
            )
        }
    }
}

/** An invite the user sent: always just "waiting" until accepted or lapsed (nothing says whether the account exists). */
data class OutgoingRequest(
    val id: String,
    val to: String,
    val seriesId: String,
    val seriesName: String,
    val groupId: String?,
    val atMs: Long,
    val titles: List<GroupTitle> = listOf(GroupTitle(seriesId, seriesName)),
) {
    /** "Severance and The Bear". */
    val titleNames: Words get() = WatchPartners.names(titles.map { it.name })
}

/** The user's watch groups ([groups]: each with one of its titles and the progress in it, [WatchGroup]) and invites. */
data class PartnersInfo(
    val groups: List<WatchGroup>,
    val incoming: List<IncomingRequest>,
    val outgoing: List<OutgoingRequest>,
    /** The groups' Live Group Sessions going on now ([GroupWatchSession.summary]: who is in them, not where they are). */
    val live: List<GroupWatchSession> = emptyList(),
) {
    /** Each of the user's groups once, with all its titles: for what belongs to its people rather than to a title. */
    val whole: List<WatchGroup> by lazy {
        groups.groupBy { it.wholeId }.map { (id, each) ->
            if (each.size == 1) each.single().copy(id = id)
            else each.first().copy(
                id = id, titleList = each.flatMap { it.titles }, groupTitles = emptyList(),
                ownRecord = each.mapNotNull { it.ownRecord }.takeIf { it.isNotEmpty() }?.flatten()?.toSet(),
                resume = emptyMap(), finished = emptyMap(), breaksPassed = emptySet(),
            ).let { g ->
                // Each title with a session of its own: they're all the group's, the soonest first.
                if (g.schedule?.party?.separate != true) g
                else each.mapNotNull { it.party }.distinctBy { it.groupId }.sortedBy { it.startsAtMs }.let { g.copy(party = it.firstOrNull(), titleParties = it) }
            }
        }
    }

    /** Each of the groups' sessions ([WatchGroup.sessions]). */
    val sessions: List<WatchGroup> get() = whole.flatMap { it.sessions }

    /**
     * The Live Group Session going on now that a card of group [groupId]'s tells of: the one for that
     * card's progress, or for the same people where the session names none of the user's groups exactly.
     * A channel watched together counts for no title, so no card tells of it.
     */
    fun liveOn(groupId: String?): GroupWatchSession? = if (groupId == null) null else live.filter { it.live && it.channelId == null }.let { on ->
        on.firstOrNull { it.runId == groupId } ?: on.firstOrNull { s -> GroupIds.same(s.runId, groupId) && groups.none { it.id == s.runId } }
    }

    /** The user's groups one of whose titles is [titleId]. */
    fun on(titleId: String) = groups.filter { it.holds(titleId) }

    /** The group with [id]; when it no longer has it (a title was added or removed since), the same people's first. */
    fun group(id: String?): WatchGroup? = groups.withId(id)

    /** With [itemIds] marked watched (or not) in the user's record of each of [groupIds], as the server will have them once it's saved. */
    fun marked(groupIds: List<String>, itemIds: List<String>, watched: Boolean): PartnersInfo {
        val ids = groupIds.flatMap(::each).map { it.id }.toSet()
        return copy(groups = groups.map { g ->
            if (g.id !in ids) g else g.copy(ownRecord = g.ownRecord.orEmpty().let { if (watched) it + itemIds else it - itemIds.toSet() })
        })
    }

    /** The whole group [id] is of. */
    fun wholeGroup(id: String?): WatchGroup? = whole.firstOrNull { GroupIds.same(it.id, id) }

    /** What [id] can mean: that group, or each of the whole group's when it names no title (or one it no longer has). */
    fun each(id: String): List<WatchGroup> = groups.filter { it.id == id }.ifEmpty { groups.filter { GroupIds.same(it.id, id) } }
}

/** Where another member of one of the user's groups ([groupId]) is in one of its titles, by the group's record. */
data class PartnerProgress(val groupId: String, val userId: String, val userName: String, val watched: Set<String>, val last: String?, val nextId: String?)

/**
 * Where the user stands in one shared show: the episodes in order (specials left out), the ones
 * the user has finished, and every group member's progress.
 */
data class KeepUp(
    val seriesId: String,
    val order: List<String>,
    val mine: Set<String>,
    val progress: List<PartnerProgress>,
    /** What the title's parts are called: "episode" for a show, else "title". */
    val noun: String = "episode",
    /**
     * The user's place in each group holding the title by the group's own record (group id → the
     * parts watched as far as that group goes, [WatchGroup.ownRecord]); these are the title's groups
     * ([TogetherRow.groupsOf], one card each). Groups without one (older servers) go by [mine],
     * Jellyfin's watched state.
     */
    val own: Map<String, Set<String>> = emptyMap(),
    /**
     * The records of the user's other groups, for this title's parts: a record is kept per part, so a
     * show's episodes in another group's playlist read that group's record here too, never [mine]
     * ([mineIn] only; these groups don't hold the title and get no card for it).
     */
    val otherRecords: Map<String, Set<String>> = emptyMap(),
    /** The order each group watches the title in, where that isn't [order] (its broadcast schedule's: [GroupTitle.order]). */
    val orders: Map<String, List<String>> = emptyMap(),
) {
    /** One film on its own (nothing to keep pace through, only who's seen it). */
    val single get() = order.size == 1

    /** What the user has watched as far as group [groupId] goes: its own record; else (older servers, or no group) Jellyfin's watched state ([mine]). */
    fun mineIn(groupId: String?): Set<String> = groupId?.let { own[it] ?: otherRecords[it] } ?: mine

    /** The title's parts in the order group [groupId] watches them (null: the title's own). */
    fun orderIn(groupId: String?): List<String> = groupId?.let { orders[it] } ?: order

    /** The part that's next as far as group [groupId] goes; null when all are watched. */
    fun nextIn(groupId: String?): String? = mineIn(groupId).let { seen -> orderIn(groupId).firstOrNull { it !in seen } }

    /** The first part (index in [orderIn]) the user hasn't watched as far as group [groupId] goes; [order]'s size when all are. */
    fun nextIndexIn(groupId: String?): Int {
        val seen = mineIn(groupId)
        return orderIn(groupId).indexOfFirst { it !in seen }.let { if (it < 0) order.size else it }
    }

    companion object {
        /**
         * [seriesId] is the group's title (a show, film, playlist or collection); [items] what it
         * holds, in order; [groups] the user's groups (those holding this title give [own], the
         * others with a record [otherRecords]: never the user's own Watched for a group that keeps one).
         */
        fun of(seriesId: String, items: List<MediaItem>, progress: List<PartnerProgress>, groups: List<WatchGroup> = emptyList()): KeepUp {
            val real = WatchPartners.countable(items)
            return of(seriesId, real.map { it.id }, real.filter { it.user.played }.map { it.id }.toSet(), real.all { it.kind == ItemKind.EPISODE }, progress, groups)
        }

        /** The same from the title's parts by id ([order], those the user has watched themselves [mine], [episodes]: every one is an episode). */
        fun of(seriesId: String, order: List<String>, mine: Set<String>, episodes: Boolean, progress: List<PartnerProgress>, groups: List<WatchGroup>): KeepUp {
            val ids = order.toSet()
            val (holding, others) = groups.filter { it.ownRecord != null }.partition { it.holds(seriesId) }
            fun records(list: List<WatchGroup>) = list.associate { g -> g.id to g.ownRecord!!.filter { it in ids }.toSet() }
            return KeepUp(seriesId, order, mine, progress, if (episodes) "episode" else "title", records(holding), records(others),
                orders = holding.mapNotNull { g -> g.titles.firstOrNull { it.id == seriesId }?.order?.let { g.id to it } }.toMap())
        }
    }
}

/**
 * Where the user stands in a shared title: one word for them ([word]: Ahead, Behind, Between,
 * Level), each partner with their own word ([partners]: "Kevin 2 ahead · Jane level · Kim 3
 * behind"), both together on one line ([short]), the summary's sentence ([long]). Words rather than signs, which are too small to read.
 *
 * With something scheduled [word] says that instead: "Watch live · Thursday 8:15 PM" ([bright]: be
 * there at that time) or "New episode · Watch any time" (watch when you like), with the rest under
 * it in [partners]. [tag] is its first part on its own, for a small card, whose [short] line has the rest.
 * [brief] is all a card says where the page captions it in full: "Watch live", "New episode" once it's out, the day until then.
 */
data class Standing(
    val short: Words, val long: Words, val word: Words = short, val partners: Words = Words.NONE,
    /** Its group watches at a set time, or is watching now: the only bright label. */
    val bright: Boolean = false,
    val tag: Words? = null,
    /** Its group is watching now. */
    val live: Boolean = false,
    val brief: Words = tag ?: word,
    /** On a break ([word] the break, [partners] what follows it): where everyone stands, on a line of its own under them. */
    val stands: Words = Words.NONE,
)

/** Whether the user is private (never listed, not findable by name), and whether an admin made it so. */
data class Privacy(val isPrivate: Boolean, val byAdmin: Boolean)

/** Watch partners logic: who's behind, what to warn about, what to mark. */
object WatchPartners {
    /** The Companion feature. */
    const val FEATURE = "partners"

    /** Groups can be named, by any member (`renameGroup`, [WatchGroup.name]). */
    const val NAMES_FEATURE = "groupnames"

    /** The Companion says what the groups have to say about one title (`partnersPlaying`). */
    const val PLAYING_FEATURE = "groupplaying"

    /** The longest name a group can have, as the server keeps it. */
    const val NAME_LENGTH = 40

    /** The Companion answers for all the user's group titles at once (`MediaServer.groupStandings`, Home's row). */
    const val STANDINGS_FEATURE = "standings"
    /** Groups' own resume points (`setGroupResume`, `WatchGroup.resume`). */
    const val RESUME_FEATURE = "groupresume"

    /**
     * Whether [item]'s place in Continue Watching was left by a playback for a group: one of
     * [groups] has a resume point on it at least as recent as Jellyfin's last play (a minute's
     * slack for the reports' timing). A later solo play makes it the user's own again.
     */
    fun resumedForGroup(item: MediaItem, groups: List<WatchGroup>): WatchGroup? {
        val last = item.user.lastPlayedMs ?: return null
        return groups.filter { g -> g.resume[item.id]?.let { it.atMs >= last - 60_000 } == true }.maxByOrNull { it.resume.getValue(item.id).atMs }
    }

    /**
     * Continue Watching without what's half-watched with a group, when Home's Watching together
     * row shows it ([togetherShown]: one home for each). With that row hidden the part stays here
     * as the group's card (carrying [MediaItem.watchGroupId], so it resumes and counts for the group).
     */
    fun continueWatching(items: List<MediaItem>, groups: List<WatchGroup>, togetherShown: Boolean): List<MediaItem> = items.mapNotNull { item ->
        val g = resumedForGroup(item, groups) ?: return@mapNotNull item
        if (togetherShown) null else item.copy(watchGroupId = g.id, user = item.user.copy(positionMs = g.resume.getValue(item.id).positionMs))
    }

    /** [card] (a group's) resuming where the user left it with that group, or from the start: never Jellyfin's solo resume point. */
    fun withGroupResume(card: MediaItem, group: WatchGroup?): MediaItem {
        if (group == null || card.kind == ItemKind.SERIES || card.kind == ItemKind.PLAYLIST || card.kind == ItemKind.BOX_SET) return card
        return card.copy(user = card.user.copy(positionMs = group.resume[card.id]?.positionMs ?: 0))
    }

    /** An invite's titles the user's account can't open on this server (each looked up once; only "unavailable" counts, not a dropped connection). */
    suspend fun unopenable(server: dev.raven.core.MediaServer, titles: List<GroupTitle>): List<GroupTitle> =
        titles.filter { t -> runCatching { server.getItem(t.id) }.exceptionOrNull() is dev.raven.core.ItemUnavailable }

    /** What the invite says when some of its titles won't open for the user, or null. */
    fun unopenableNote(titles: List<GroupTitle>): Words? = titles.takeIf { it.isNotEmpty() }?.let { t ->
        words("partners_unopenable", names(t.map { it.name }))
    }

    /** Partners who haven't seen [episode]. */
    fun behind(episode: MediaItem, progress: List<PartnerProgress>): List<PartnerProgress> = progress.filter { episode.id !in it.watched }

    /**
     * What of a title counts, in its order: everything but episodes not in the library. A show's
     * episodes come in viewing order already (`MediaServer.titleItems`: specials where they aired,
     * unplaced ones left out), the same order the Companion keeps; a playlist's own entries, specials
     * put in by hand too, all count.
     */
    fun countable(items: List<MediaItem>): List<MediaItem> = items.filter { !it.isMissing }

    /** "1 episode", "3 titles" ([noun]: [KeepUp.noun]'s "episode" or "title"). */
    fun count(n: Int, noun: String): Words = if (noun == "episode") plural("partners_count_episodes", n, n) else plural("partners_count_titles", n, n)

    /** "Sam", "Sam and Kim", "Sam, Kim and Lee". */
    fun names(names: List<Any>): Words = listed(names)

    /**
     * Spoiler hiding goes by whoever is furthest behind: an episode's description stays hidden
     * while the user or any partner on the show hasn't seen it (unless the user chose their own
     * progress for that show, [DisplayPrefs.ownSpoilerShows]).
     */
    fun hidesDescription(prefs: DisplayPrefs, item: MediaItem, progress: List<PartnerProgress>): Boolean =
        prefs.hideSpoilers && item.kind == ItemKind.EPISODE &&
            (!item.user.played || (item.seriesId !in prefs.ownSpoilerShows && progress.any { item.id !in it.watched }))

    /** Blurs an episode still by the same rule. */
    fun isSpoiler(prefs: DisplayPrefs, item: MediaItem, progress: List<PartnerProgress>): Boolean = hidesDescription(prefs, item, progress)

    /**
     * The partners whose progress spoiler hiding goes by: only those of groups with Together on
     * (a group with it off only tracks progress and pace). [info] null (not loaded): all of them.
     */
    fun spoilerProgress(progress: List<PartnerProgress>, info: PartnersInfo?): List<PartnerProgress> {
        val together = info?.groups?.filter { it.together }?.map { it.id }?.toSet() ?: return progress
        return progress.filter { it.groupId in together }
    }

    /**
     * Up next together for a show: the first episode (in order) someone hasn't seen yet, the
     * user or a partner. Null when everyone's seen everything.
     */
    fun nextTogether(episodes: List<MediaItem>, progress: List<PartnerProgress>): MediaItem? =
        dev.raven.core.episodes.UpNext.inOrder(episodes).firstOrNull { e -> !e.user.played || progress.any { e.id !in it.watched } }

    /** Partners shown on a card before "and N more". */
    const val SHOWN = 3

    /**
     * Where the user stands with their group(s) for [item]: their word (Ahead: nobody past them;
     * Behind: someone past them and nobody behind; Between: both; Level: all at the same place)
     * and each partner's, by how far through the title each has got. A film on its own reads
     * "seen" / "not yet".
     */
    fun standing(item: MediaItem, k: KeepUp, groupIds: Set<String>? = null): Standing? {
        val members = k.progress.filter { groupIds == null || it.groupId in groupIds }.distinctBy { it.userId }
        if (members.isEmpty()) return null
        val index = members.map { it.groupId }.distinct().associateWith { g -> k.orderIn(g).withIndex().associate { it.value to it.index + 1 } }
        fun reach(groupId: String, watched: Set<String>) = watched.maxOfOrNull { index.getValue(groupId)[it] ?: 0 } ?: 0
        // Each partner against the user's place in their group: its own record (older servers: Jellyfin's).
        val deltas = members.map { it to reach(it.groupId, it.watched) - reach(it.groupId, k.mineIn(it.groupId)) }.sortedByDescending { it.second }
        val myMine = members.map { it.groupId }.distinct().singleOrNull()?.let(k::mineIn) ?: k.mine
        val ahead = deltas.any { it.second > 0 }
        val behind = deltas.any { it.second < 0 }
        val word = when {
            ahead && behind -> words("partners_standing_between")
            ahead -> words("partners_standing_behind")
            behind -> words("partners_standing_ahead")
            else -> words("partners_standing_level")
        }
        fun says(p: PartnerProgress, d: Int) = when {
            k.single -> if (k.order.first() in p.watched) words("partners_says_seen", p.userName) else words("partners_says_not_yet", p.userName)
            d > 0 -> words("partners_says_ahead", p.userName, d)
            d < 0 -> words("partners_says_behind", p.userName, -d)
            else -> words("partners_says_level", p.userName)
        }
        val shown = deltas.take(SHOWN).map { (p, d) -> says(p, d) } + listOfNotNull((deltas.size - SHOWN).takeIf { it > 0 }?.let { words("partners_says_more", it) })
        val partners = shown.joined()
        val myWord = if (k.single) (if (k.order.first() in myMine) words("partners_standing_seen") else if (ahead) words("partners_standing_not_seen") else words("partners_standing_not_yet")) else word
        val long = deltas.map { (p, d) ->
            when {
                k.single -> says(p, d)
                d > 0 -> p.last?.let { words("partners_long_ahead_on", p.userName, it, count(d, k.noun)) } ?: words("partners_long_ahead_not_started", p.userName, count(d, k.noun))
                d < 0 -> p.last?.let { words("partners_long_behind_on", p.userName, it, count(-d, k.noun)) } ?: words("partners_long_behind_not_started", p.userName, count(-d, k.noun))
                else -> words("partners_long_level", p.userName)
            }
        }.joined(words("words_semicolon"))
        return Standing(listOf(myWord, partners).joined(), long, word = myWord, partners = partners)
    }

    /**
     * How far each of group [groupId]'s [people] is through [item]'s title beside the user, by user id: "2 ahead",
     * "Level" ("Watched", "Not yet" for a film on its own). Nobody whose place isn't known.
     */
    fun places(item: MediaItem, groupId: String, people: List<UserRef>, standings: Map<String, KeepUp>): Map<String, Words> {
        val k = TogetherRow.titleOf(item, standings, groupId)?.let { standings[it] } ?: return emptyMap()
        val at = k.orderIn(groupId).withIndex().associate { it.value to it.index + 1 }
        fun reach(watched: Set<String>) = watched.maxOfOrNull { at[it] ?: 0 } ?: 0
        val mine = reach(k.mineIn(groupId))
        return people.mapNotNull { who ->
            val p = k.progress.firstOrNull { it.groupId == groupId && it.userId == who.id } ?: return@mapNotNull null
            val by = reach(p.watched) - mine
            who.id to when {
                k.single -> if (k.order.first() in p.watched) words("partners_standing_seen") else words("partners_standing_not_yet")
                by > 0 -> words("partners_place_ahead", by)
                by < 0 -> words("partners_place_behind", -by)
                else -> words("partners_standing_level")
            }
        }.toMap()
    }

    /**
     * The user's groups for which [item] is their immediate next part, each by its own record
     * ([KeepUp.mineIn]: the first part of the title, in order, they haven't watched with the group).
     */
    fun nextIn(item: MediaItem, info: PartnersInfo?, standings: Map<String, KeepUp>): List<WatchGroup> {
        // Its own title's first, then any other holding it (another playlist with the same episode).
        val title = TogetherRow.titleOf(item, standings)
        return standings.values.filter { item.id in it.order }.sortedByDescending { it.seriesId == title }
            .flatMap { k -> info?.on(k.seriesId).orEmpty().filter { k.nextIn(it.id) == item.id } }.distinctBy { it.id }
    }

    /**
     * The groups besides [groupId] for which [item] is also the user's immediate next part: after
     * a playback from [groupId]'s card finishes, the app offers "Just this group / All groups
     * where it's next" when there are any.
     */
    fun alsoNextIn(item: MediaItem, groupId: String, info: PartnersInfo?, standings: Map<String, KeepUp>): List<WatchGroup> =
        nextIn(item, info, standings).filter { it.id != groupId }

    /**
     * Which groups a playback of [item] counts for, by where it started ([origin]): from a group's
     * card, that group (with the others it's next in as [Counting.alsoNext]); started anywhere
     * else (Continue Watching, the library, search, downloads) or "Watch individually", no group:
     * the group you came in through decides, nothing guesses. Live sessions are counted by the server for whoever's
     * there (the Companion's `TogetherRecorder`), not by this.
     */
    fun countingFor(origin: PlayOrigin, item: MediaItem, info: PartnersInfo?, standings: Map<String, KeepUp>): Counting = when (origin) {
        is PlayOrigin.GroupCard -> {
            val g = info?.group(origin.groupId)
            Counting(origin, listOfNotNull(g), g?.let { alsoNextIn(item, it.id, info, standings) }.orEmpty())
        }
        PlayOrigin.Elsewhere, PlayOrigin.ForMyself -> Counting(origin, emptyList())
    }

    /**
     * Who playing [item] counts with, for the player's chip and the cards: the user's own choice
     * ([with]: a group on the title, or just them); in a live session ([liveParticipants], names),
     * every group on the title with a member there; else, started anywhere but a group's card, just the user. Empty for a title
     * the user shares with nobody. [origin]: where the playback started (a group's card counts for
     * that group, "Watch individually" for none), after the user's own choice and a live session.
     */
    fun contextFor(
        item: MediaItem,
        info: PartnersInfo?,
        standings: Map<String, KeepUp>,
        liveParticipants: List<String> = emptyList(),
        with: WatchingWith? = null,
        origin: PlayOrigin = PlayOrigin.Elsewhere,
        /** The group a live session is for ([GroupWatchSession.runId]). */
        liveGroup: String? = null,
    ): PlayContext {
        val title = TogetherRow.titleOf(item, standings, liveGroup ?: (with as? WatchingWith.Group)?.groupId ?: (origin as? PlayOrigin.GroupCard)?.groupId ?: item.watchGroupId)
        val groups = title?.let { info?.on(it) }.orEmpty()
        if (title == null || groups.isEmpty()) return PlayContext(title, emptyList(), PlayContext.Reason.NONE)
        when (with) {
            WatchingWith.JustMe -> return PlayContext(title, emptyList(), PlayContext.Reason.CHOSEN)
            is WatchingWith.Group -> groups.withId(with.groupId)?.let { return PlayContext(title, listOf(it), PlayContext.Reason.CHOSEN) }
            null -> Unit
        }
        val present = liveParticipants.map { it.lowercase() }.toSet()
        if (present.isNotEmpty()) {
            val live = groups.filter { g -> g.others.any { it.name.lowercase() in present } }
            if (live.isNotEmpty()) return PlayContext(title, live.filter { it.id == liveGroup }.ifEmpty { live.distinctBy { it.wholeId } }, PlayContext.Reason.LIVE)
        }
        when (origin) {
            is PlayOrigin.GroupCard -> groups.withId(origin.groupId)?.let { return PlayContext(title, listOf(it), PlayContext.Reason.CARD) }
            PlayOrigin.ForMyself -> return PlayContext(title, emptyList(), PlayContext.Reason.CHOSEN)
            PlayOrigin.Elsewhere -> Unit
        }
        return PlayContext(title, emptyList(), PlayContext.Reason.NONE)
    }
}

/**
 * Where a playback started, which decides which groups it counts for ([WatchPartners.countingFor]):
 * a group's card on Home's Watching together row ([GroupCard], [MediaItem.watchGroupId]), anywhere
 * else ([Elsewhere]), or "Watch individually" from a guard's question ([ForMyself]: no group).
 */
sealed interface PlayOrigin {
    data class GroupCard(val groupId: String) : PlayOrigin
    data object Elsewhere : PlayOrigin
    data object ForMyself : PlayOrigin

    companion object {
        /** Where playing [card] starts from: its group's card, else elsewhere. */
        fun of(card: MediaItem): PlayOrigin = card.watchGroupId?.let(::GroupCard) ?: Elsewhere

        /**
         * Where a play from a details page opened from group [groupId]'s card starts (null
         * [groupId]: opened any other way): that group's card when [item] is a part of one of the
         * group's titles (the title holding it by [standings]), like playing the card itself; else
         * null (elsewhere: a trailer, an extra, something similar). [info] not loaded yet: the card's group.
         */
        fun fromDetails(groupId: String?, item: MediaItem, info: PartnersInfo?, standings: Map<String, KeepUp>): PlayOrigin? {
            if (groupId == null) return null
            if (info == null) return GroupCard(groupId)
            val g = info.group(groupId) ?: return null
            val title = TogetherRow.titleOf(item, standings, g.id) ?: return null
            return if (g.holds(title)) GroupCard(g.id) else null
        }
    }
}

/**
 * What a playback counts for ([WatchPartners.countingFor]): [groups] (empty: no group), and from a
 * group's card the other groups it's also next in ([alsoNext]). The app records it when the
 * playback finishes (Jellyfin's played threshold) with `MediaServer.markForGroups`.
 */
data class Counting(val origin: PlayOrigin, val groups: List<WatchGroup>, val alsoNext: List<WatchGroup> = emptyList()) {
    /** From a group's card and next in other groups too: ask "Just this group / All groups where it's next" when it finishes. */
    val asksAll: Boolean get() = origin is PlayOrigin.GroupCard && groups.isNotEmpty() && alsoNext.isNotEmpty()

    /** The group ids to record it for ([all]: with [alsoNext], "All groups where it's next"). */
    fun recordFor(all: Boolean = false): List<String> = (groups + if (all) alsoNext else emptyList()).map { it.id }.distinct()
}

/** Who a playback counts with, as the user chose it (the player's chip): one of their watch groups, or just them. */
sealed interface WatchingWith {
    /** Watching on their own: it counts for no group. */
    data object JustMe : WatchingWith

    /** Watching with group [groupId]. */
    data class Group(val groupId: String) : WatchingWith
}

/**
 * Who a playback of a part of a shared title counts with: [groups] (empty: just the user, or no
 * group on [titleId]), and why ([reason]).
 */
data class PlayContext(val titleId: String?, val groups: List<WatchGroup>, val reason: Reason) {
    enum class Reason {
        /** The user chose it ([WatchingWith]). */
        CHOSEN,

        /** In a live (SyncPlay) session with members of these groups. */
        LIVE,

        /** Played from this group's card ([PlayOrigin.GroupCard]). */
        CARD,

        /** No group: none on the title, or started anywhere but a group's card. */
        NONE,
    }

    val justMe get() = groups.isEmpty()

    /** "With Sam", "With Sam and Kim", "Just me". */
    val label: Words get() = if (groups.isEmpty()) words("partners_just_me") else words("partners_with", WatchPartners.names(groups.flatMap { g -> g.others.map { it.name } }.distinct()))
}

/**
 * Why playing a part of a shared title asks first: it isn't out yet by [group]'s schedule, or
 * ([together]) [group] has Together on and hasn't watched it yet. Nothing is ever refused.
 */
data class PartLock(val group: WatchGroup, val together: Boolean, val opens: Words? = null, val opensAtMs: Long? = null) {
    /** What asking first is headed with: "Opens Thursday 7pm", "Opens later", "Watch together". */
    val word: Words get() = if (together) WATCH_TOGETHER else opens?.let { words("partners_opens", it) } ?: words("partners_opens_later")

    companion object {
        val WATCH_TOGETHER = words("partners_watch_together")

        /**
         * What asks first about [itemId] (a part of the title in [order]) among [groups]: not out
         * yet comes first, then a Together group that hasn't watched it ([together] false: only
         * not out yet, as from a group's own card).
         */
        fun of(itemId: String, order: List<String>, groups: List<WatchGroup>, together: Boolean = true): PartLock? {
            groups.firstOrNull { it.schedule?.limits == true && it.locks(itemId, order) }?.let { return PartLock(it, together = false, opens = it.opensLabelFor(itemId, order), opensAtMs = it.opensAtFor(itemId, order)) }
            if (together) groups.firstOrNull { it.needsTogether(itemId, order) }?.let { return PartLock(it, together = true) }
            return null
        }

        /**
         * What asks first about [item], as its card and spoiler hiding see it: on a group's card
         * ([MediaItem.watchGroupId]) that group's schedule only; anywhere else, every group on its
         * title (a part its schedule hasn't let out, in any group; one a Together group hasn't watched).
         */
        fun of(item: MediaItem, info: PartnersInfo?, standings: Map<String, KeepUp>): PartLock? {
            if (info == null || info.groups.none { it.schedule?.active == true }) return null
            val title = TogetherRow.titleOf(item, standings) ?: return null
            val order = standings[title]?.order ?: return null
            item.watchGroupId?.let { id -> return of(item.id, order, info.each(id), together = false) }
            return of(item.id, order, info.on(title).filter { it.asksAbout(title, card = null) })
        }
    }
}

/**
 * The watch-partners plugin. Before a part of a shared title plays it asks first when it isn't
 * out yet by a group's schedule, or when a group with Together on hasn't watched it yet and it's
 * played from anywhere but that group's card ("Start a Live Group Session", "Watch individually", "Not
 * now"); a group whose schedule doesn't allow playing ahead ([GroupSchedule.locked]) refuses what
 * isn't out yet and, with Together on, plays what it hasn't watched only together. Home's "Watching together" row ([TogetherRow]) and the cards'
 * lines keep everyone in step. Its switch turns the whole feature on or off.
 */
class WatchPartnersPlugin : PlaybackGuard {
    override val id = ID
    override val name = words("plugin_partners_name")
    override val description = words("plugin_partners_description")
    override val enabledByDefault = true

    private fun key(host: PluginHost, titleId: String) = "${runCatching { host.server.userId }.getOrNull()}|$titleId"

    /** "Counts for" as chosen on the player's chip, per account and title, for this run of the app: later parts play with it too. */
    private val chosen = kotlinx.coroutines.flow.MutableStateFlow<Map<String, WatchingWith>>(emptyMap())

    /** "Watching in the same room", per account and title, for this run of the app. */
    private val rooms = kotlinx.coroutines.flow.MutableStateFlow<Map<String, SameRoom>>(emptyMap())

    /** Where the guard's answer says an item now plays from ("Watch individually", "Start a Live Group Session"), per account and item, until it's asked for. */
    private val answered = kotlinx.coroutines.flow.MutableStateFlow<Map<String, PlayOrigin>>(emptyMap())

    /** Who the user chose to watch [titleId] with (the player's chip), if they did. */
    fun chosenOn(host: PluginHost, titleId: String): WatchingWith? = chosen.value[key(host, titleId)]

    /** The user chose who [titleId] counts with ("Counts for": a group, or just them). */
    fun choose(host: PluginHost, titleId: String, with: WatchingWith) {
        chosen.update { it + (key(host, titleId) to with) }
    }

    /** Who's in the room watching [titleId] with the user, if anyone. */
    fun roomOn(host: PluginHost, titleId: String): SameRoom? = rooms.value[key(host, titleId)]

    /** "Watching in the same room" for [titleId] ([room]; null: no longer), which also counts it for that group. */
    fun setRoom(host: PluginHost, titleId: String, room: SameRoom?) {
        rooms.update { if (room == null || room.present.isEmpty()) it - key(host, titleId) else it + (key(host, titleId) to room) }
        if (room != null && room.present.isNotEmpty()) choose(host, titleId, WatchingWith.Group(room.groupId))
    }

    /** Where the user's current (or last) playback of each title started, per account and title: Up Next carries it on. */
    private val playing = kotlinx.coroutines.flow.MutableStateFlow<Map<String, PlayOrigin>>(emptyMap())

    /**
     * Where playing [item] really starts from: what the user answered the guard's question with
     * ("Watch individually": [PlayOrigin.ForMyself]; "Start a Live Group Session", "Watching in the same room":
     * that group's card), else [given] (the card it was played from), else elsewhere. The answer is used once.
     */
    fun originOf(host: PluginHost, item: MediaItem, given: PlayOrigin? = null): PlayOrigin =
        takeOrigin(host, item) ?: given ?: PlayOrigin.Elsewhere

    /**
     * The player takes where [item]'s playback started, as the guards left it (the card it was
     * played from, or the guard's answer); null when nothing was said (a queue, a playback the
     * guards never saw). Used once: the player keeps it for the playback and its Up Next.
     */
    fun takeOrigin(host: PluginHost, item: MediaItem): PlayOrigin? {
        val k = key(host, "item:" + item.id)
        val said = answered.value[k] ?: return null
        answered.update { it - k }
        return said
    }

    /** The player says where its playback of [titleId] started ([origin]), so Up Next in the same title carries on from there. */
    fun nowPlaying(host: PluginHost, titleId: String, origin: PlayOrigin) {
        // The latest last: a part in several titles carries on in the one played last.
        playing.update { it - key(host, titleId) + (key(host, titleId) to origin) }
    }

    /**
     * Where Up Next's [next] plays from: the same title's playback carries on from where it
     * started (a group's card, or "for myself"); null when [next] is another title or it started elsewhere.
     */
    fun upNextOrigin(host: PluginHost, next: MediaItem, standings: Map<String, KeepUp>): PlayOrigin? {
        val titles = (standings.values.filter { next.id in it.order }.map { it.seriesId } + listOfNotNull(TogetherRow.titleOf(next, standings))).map { key(host, it) }.toSet()
        return playing.value.entries.lastOrNull { it.key in titles }?.value?.takeIf { it != PlayOrigin.Elsewhere }
    }

    override fun cancelled(item: MediaItem, host: PluginHost) {
        answered.update { it - key(host, "item:" + item.id) }
    }

    override fun noteOrigin(item: MediaItem, host: PluginHost, origin: PlayOrigin?) {
        if (origin != null) answer(host, item, origin) else cancelled(item, host)
    }

    private fun answer(host: PluginHost, item: MediaItem, origin: PlayOrigin) {
        answered.update { it + (key(host, "item:" + item.id) to origin) }
    }

    override suspend fun beforePlay(item: MediaItem, host: PluginHost): GuardDecision = beforePlay(item, host, null)

    /** The watch groups (ids) this device started a live session for ("Start a Live Group Session"), per account, with that session's id. */
    private val liveFor = kotlinx.coroutines.flow.MutableStateFlow<Map<String, String>>(emptyMap())

    /**
     * This device started live session [sessionId] (a SyncPlay group) for watch group [groupId]
     * ("Start a Live Group Session", a Live Group Session): while it's in that session, playing what the
     * group hasn't watched counts as watching together, even before anyone else has joined.
     */
    fun watchingNow(host: PluginHost, groupId: String, sessionId: String) {
        liveFor.update { it + (key(host, "live:${GroupIds.whole(groupId)}") to sessionId) }
    }

    /**
     * Why [item] can't be watched in a Live Group Session of [groupId], or null when it can: the
     * group doesn't allow playing ahead and its schedule hasn't let the part out yet, which no
     * session changes. Asked before a session starts, so nobody is left in one nobody can play.
     */
    suspend fun refusedInSession(host: PluginHost, groupId: String, item: MediaItem): Words? {
        if (item.user.played) return null
        if (!host.server.companionOffers(WatchPartners.FEATURE)) return null
        val playing = groupsPlaying(item, host)
        val each = playing?.filter { it.id == groupId || (GroupIds.title(groupId) == null && GroupIds.same(it.id, groupId)) }
            ?: runCatching { host.server.partners() }.getOrNull()?.each(groupId).orEmpty()
        // Out in one of the group's titles that holds it is enough, when it wasn't said which it's for.
        var why: Words? = null
        val orders = if (playing != null) ordersOf(each) else holding(each.flatMap { g -> g.titles.map { it.id } }.distinct(), item, host)
        for (g in each) for (title in g.titles.map { it.id }.distinct()) {
            val order = orders[title] ?: continue
            if (!g.locked || g.schedule?.limits != true || !g.locks(item.id, order)) return null
            why = why ?: refused(item, g, order).message
        }
        return why
    }

    /** The groups with something to say about [item], as the Companion tells them in one light answer; null: it can't, or didn't (every group is read instead). */
    private suspend fun groupsPlaying(item: MediaItem, host: PluginHost): List<WatchGroup>? = runCatching { host.server.partnersPlaying(item.id) }.getOrNull()

    /** The titles of [groups] ([groupsPlaying]), each with its parts in watching order; its own before a broadcast schedule's ([GroupTitle.order] goes first there anyway). */
    private fun ordersOf(groups: List<WatchGroup>): Map<String, List<String>> =
        groups.flatMap { it.titles }.sortedBy { it.broadcastYear != null }.distinctBy { it.id }.associate { it.id to it.order.orEmpty() }

    /**
     * For a Companion that can't tell the groups playing [item] itself: those of [titles] that hold [item], in the order given, each with its parts in watching order.
     * Play waits for this, and most of a group's titles have nothing to do with what's played: another
     * show or film is ruled out by what it is, a playlist or collection by what it lists, and only one
     * that holds [item] is read whole (every show in it). All side by side, never one after another.
     */
    private suspend fun holding(titles: List<String>, item: MediaItem, host: PluginHost): Map<String, List<String>> = coroutineScope {
        val own = setOfNotNull(item.id, item.seriesId)
        val unsure = titles.filter { it !in own }
        // One question for them all; one that doesn't come back is read whole, as if it could hold it.
        val known = if (unsure.isEmpty()) emptyMap() else runCatching { host.server.cardsFor(unsure) }.getOrDefault(emptyList()).associateBy { it.id }
        titles.map { id ->
            async {
                val title = known[id]
                val may = when (title?.kind) {
                    null -> true
                    ItemKind.PLAYLIST, ItemKind.BOX_SET -> runCatching { host.server.titleEntries(title) }.getOrNull().orEmpty().any { it.id in own }
                    // An episode that doesn't say which show it's of could be any show's.
                    ItemKind.SERIES -> item.kind == ItemKind.EPISODE && item.seriesId == null
                    else -> false
                }
                val items = if (may) runCatching { host.server.titleItems(id) }.getOrNull() else null
                id to items?.let { WatchPartners.countable(it).map { part -> part.id } }?.takeIf { item.id in it }
            }
        }.awaitAll().mapNotNull { (id, order) -> order?.let { id to it } }.toMap()
    }

    /** How strict one group is about a playback, strictest last. */
    private enum class Strictness { ASK_TOGETHER, ASK_NOT_OUT, TOGETHER_ONLY, REFUSE }

    private data class Verdict(val level: Strictness, val group: WatchGroup)

    /**
     * Ask first (the schedule's default): from a group's card ([origin] [PlayOrigin.GroupCard]),
     * only that group's schedule asks, when the part isn't out yet ("Opens Thursday 7pm": Watch for
     * myself / Not now). From anywhere else: each group on the title asks when the part isn't out
     * yet, and a group with Together on when it hasn't watched it ("Start a Live Group Session", "We're in
     * the same room", "Watch individually", "Not now"); not while the user is in a live session or
     * the same room with someone from that group. "Watch individually" asks nothing more.
     *
     * Don't allow ([WatchGroup.locked]), from anywhere: a part the group's schedule hasn't let out
     * is refused ("Opens Thursday 7pm", OK only), and with Together on a part the group hasn't
     * watched plays only together ("Start a Live Group Session", "Watching in the same room", "Not now")
     * unless someone from the group is in the session or the room already. Catching up to what the
     * group has watched, and rewatching (the user has seen it), stay free of the lock. With several
     * groups on the title the strictest decides, and its question names it.
     */
    override suspend fun beforePlay(item: MediaItem, host: PluginHost, origin: PlayOrigin?): GuardDecision {
        // Handed to the player ([takeOrigin]); an answer to the question below takes its place.
        if (origin != null) answer(host, item, origin) else cancelled(item, host)
        if (!item.isPlayable) return GuardDecision.Allow
        if (!host.server.companionOffers(WatchPartners.FEATURE)) return GuardDecision.Allow
        val playing = step("its groups") { groupsPlaying(item, host) }
        val groups = playing ?: step("all groups") { runCatching { host.server.partners() }.getOrNull() }?.groups ?: return GuardDecision.Allow
        val card = (origin as? PlayOrigin.GroupCard)?.groupId
        val mine = origin == PlayOrigin.ForMyself
        fun held(g: WatchGroup) = g.schedule?.limits == true && g.titles.any { it.lockedFromId != null && g.asksAbout(it.id, card) }
        fun unseen(g: WatchGroup) = g.together && g.titles.any { it.togetherFromId != null && g.asksAbout(it.id, card) }
        val asking = groups.filter { g ->
            when {
                !held(g) && !unseen(g) -> false
                g.locked -> true
                mine -> false
                card != null -> g.id == card && held(g)
                else -> true
            }
        }
        if (asking.isEmpty()) return GuardDecision.Allow
        val together = host.together
        val present = together?.participants().orEmpty().map { it.lowercase() }.toSet()
        val session = runCatching { together?.sessionId() }.getOrNull()
        val orders = if (playing != null) ordersOf(asking) else step("their titles") { holding(asking.flatMap { g -> g.titles.map { it.id } }.distinct(), item, host) }
        for ((title, order) in orders) {
            val room = roomOn(host, title)
            val verdicts = asking.filter { it.asksAbout(title, card) }.mapNotNull { g ->
                // With someone from the group, in a live session or the same room (or a session started for it): that's watching together.
                val withThem = g.others.any { it.name.lowercase() in present || (GroupIds.same(room?.groupId, g.id) && it.id in room!!.present) } ||
                    (session != null && liveFor.value[key(host, "live:${g.wholeId}")] == session)
                verdict(g, item, order, card, mine, withThem)
            }
            // The strictest decides; among equals, the first group.
            val v = verdicts.maxByOrNull { it.level.ordinal } ?: continue
            return when (v.level) {
                Strictness.REFUSE -> refused(item, v.group, order)
                Strictness.TOGETHER_ONLY -> unwatched(item, v.group, title, host, alone = false)
                Strictness.ASK_NOT_OUT -> notOutYet(item, PartLock(v.group, together = false, opens = v.group.opensLabelFor(item.id, order)), host)
                Strictness.ASK_TOGETHER -> unwatched(item, v.group, title, host, alone = true)
            }
        }
        return GuardDecision.Allow
    }

    private fun verdict(g: WatchGroup, item: MediaItem, order: List<String>, card: String?, mine: Boolean, withThem: Boolean): Verdict? {
        val notOut = g.schedule?.limits == true && g.locks(item.id, order)
        val unseen = g.needsTogether(item.id, order)
        // Don't allow (rewatching what the user has seen stays free of it: asked as Ask first).
        if (g.locked && !item.user.played) return when {
            notOut -> Verdict(Strictness.REFUSE, g)
            unseen && !withThem -> Verdict(Strictness.TOGETHER_ONLY, g)
            else -> null
        }
        if (mine) return null
        if (card != null) return if (card == g.id && notOut) Verdict(Strictness.ASK_NOT_OUT, g) else null
        if (withThem) return null
        return when {
            notOut -> Verdict(Strictness.ASK_NOT_OUT, g)
            unseen -> Verdict(Strictness.ASK_TOGETHER, g)
            else -> null
        }
    }

    private fun forMyself(item: MediaItem, host: PluginHost) =
        GuardChoice(words("partners_guard_individually"), GuardAction.RunThenPlay { answer(host, item, PlayOrigin.ForMyself) })

    private fun notOutYet(item: MediaItem, lock: PartLock, host: PluginHost): GuardDecision.Ask {
        val g = lock.group
        val s = g.schedule!!
        val opens = lock.opens ?: words("partners_guard_opens_after")
        val what = item.copy(spoiler = true).episodeLabel ?: item.name
        return GuardDecision.Ask(
            title = lock.word,
            message = words("partners_guard_not_out", what, g.label, opens, s.label),
            choices = listOf(forMyself(item, host), GuardChoice(NOT_NOW, GuardAction.Cancel)),
        )
    }

    /** Don't allow, not out yet: "Opens Thursday 7pm", why, and only OK. */
    private fun refused(item: MediaItem, g: WatchGroup, order: List<String>): GuardDecision.Ask {
        val lock = PartLock(g, together = false, opens = g.opensLabelFor(item.id, order))
        val opens = lock.opens ?: words("partners_guard_opens_after")
        val what = item.copy(spoiler = true).episodeLabel ?: item.name
        return GuardDecision.Ask(
            title = lock.word,
            message = words("partners_guard_refused", what, g.label, g.schedule!!.label, opens),
            choices = listOf(GuardChoice(OK, GuardAction.Cancel)),
        )
    }

    /**
     * "Tommy & Suzy haven't watched this yet": Start a Live Group Session (for the group),
     * Watching in the same room (everyone in the group here; it counts for them too, changeable in
     * the player), Watch individually (no group; not when the group's schedule doesn't allow it,
     * [alone] false), Not now.
     */
    private fun unwatched(item: MediaItem, g: WatchGroup, titleId: String, host: PluginHost, alone: Boolean): GuardDecision.Ask {
        val what = item.copy(spoiler = true).episodeLabel ?: item.name
        val together = host.together?.takeIf { it.available() }?.let { t ->
            GuardChoice(START_SESSION, GuardAction.RunThenPlay(playIfFailed = false) {
                t.start(item, g.id, g.others.map { it.id }, g.label)
                answer(host, item, PlayOrigin.GroupCard(g.id))
            })
        }
        val room = GuardChoice(words("partners_guard_same_room"), GuardAction.RunThenPlay {
            setRoom(host, titleId, SameRoom(g.id, g.others.map { it.id }))
            answer(host, item, PlayOrigin.GroupCard(g.id))
        })
        return GuardDecision.Ask(
            title = unwatchedTitle(g),
            message = if (alone) words("partners_guard_unwatched_alone", what, g.label)
            else words("partners_guard_unwatched_locked", what, g.label, g.schedule!!.label),
            choices = listOfNotNull(together, room, if (alone) forMyself(item, host) else null, GuardChoice(NOT_NOW, GuardAction.Cancel)),
        )
    }

    companion object {
        const val ID = "watch-partners"

        /** The only choice when a group's schedule refuses a playback. */
        val OK = words("partners_guard_ok")

        /** Putting the question away. */
        val NOT_NOW = words("partners_guard_not_now")

        /** The guard's choice that starts a Live Group Session for the group. */
        val START_SESSION = words("partners_guard_start_session")

        /** "Tommy & Suzy have not watched this yet", "Tommy has not watched this yet". */
        fun unwatchedTitle(g: WatchGroup): Words = plural("partners_guard_unwatched_title", g.others.size, WithChip.nameOf(g))
    }
}

/** A part finished in a group: [atMs] when the last of them did (null while someone hasn't), [waitingFor] who hasn't yet. */
data class GroupFinish(val atMs: Long?, val waitingFor: List<String> = emptyList())
