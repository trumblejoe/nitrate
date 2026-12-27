package dev.nitrate.core.comingup

import dev.nitrate.core.effects.Day
import dev.nitrate.core.model.AirDates
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.partners.GroupIds
import dev.nitrate.core.partners.GroupWatchSession
import dev.nitrate.core.partners.PartyTime
import dev.nitrate.core.partners.WatchGroup
import dev.nitrate.core.partners.WatchParty
import dev.nitrate.core.partners.WithChip
import dev.nitrate.core.playlists.BroadcastWords
import dev.nitrate.core.rows.MediaRow
import dev.nitrate.core.rows.RowDisplay
import dev.nitrate.core.words.Clock
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.words

/**
 * An episode airing in the days asked for; [followed]: its show is a favourite, begun, or one of the user's watch
 * groups' titles. [airs]: its show's usual time where it's broadcast, when the server's metadata has one.
 */
data class UpcomingEpisode(val episode: MediaItem, val followed: Boolean, val airs: Clock? = null)

/** One line of the Coming up calendar, on [day] (days since 1 January 1970, where it happens). */
sealed interface ComingUpEntry {
    val day: Long
    val key: String
}

/** A show's episodes airing that day, in order; [airs]: the show's usual time, in its channel's own time zone (as the day is), when it's known. */
data class EpisodesAiring(
    override val day: Long, val seriesId: String?, val seriesName: String, val episodes: List<MediaItem>, val followed: Boolean, val airs: Clock? = null,
) : ComingUpEntry {
    override val key get() = "episodes/$day/${seriesId ?: episodes.first().id}"

    /** The episode, when there's only one that day (the only case its name is worth showing). */
    val single: MediaItem? get() = episodes.singleOrNull()

    /** "S3:E5", "S3:E1–E8", "8 episodes" when they aren't one run of a season. */
    val numbers: Words get() {
        val first = episodes.first()
        val last = episodes.last()
        val season = first.seasonNumber
        val from = first.indexNumber
        val to = last.indexNumber
        val run = season != null && from != null && to != null && episodes.all { it.seasonNumber == season } && to - from == episodes.size - 1
        return when {
            episodes.size == 1 && season == 0 && from != null -> words("df_special_number", from)
            episodes.size == 1 && season != null && from != null -> words("coming_episode", season, from)
            episodes.size == 1 -> words("df_special")
            run && season != 0 -> words("coming_episode_run", season!!, from!!, to!!)
            else -> plural("coming_episodes", episodes.size, episodes.size)
        }
    }

    /** Everything that airs that day is in the library already. */
    val here: Boolean get() = episodes.none { it.isMissing }
}

/** A watch group's Group Watch Session, at the group's own time; [live]: it's going on now (planned or not, so without a time). */
data class SessionPlanned(
    override val day: Long, val groupId: String, val group: Words, val startsAtMs: Long, val clock: Words, val part: String?, val going: Boolean, val live: Boolean = false,
) : ComingUpEntry {
    override val key get() = "session/$groupId/$startsAtMs"
}

/** The next part of a watch group's title opens to the group, by its schedule. */
data class PartOpens(override val day: Long, val groupId: String, val group: Words, val titleId: String, val titleName: String, val opensAtMs: Long, val clock: Words, val episode: Boolean = true) : ComingUpEntry {
    override val key get() = "opens/$groupId/$titleId"
}

/** Titles coming round that day on a playlist's or show's broadcast schedule, the user's own or (with [groupId]) a watch group's. */
data class TitlesComeRound(override val day: Long, val titleId: String, val titleName: String, val groupId: String?, val group: Words?, val items: List<MediaItem>) : ComingUpEntry {
    override val key get() = "round/$day/${groupId.orEmpty()}/$titleId"
}

/** What comes round (each title with its day) on the broadcast schedule of [titleId], followed by [group] or (null) the user. */
data class ScheduledPlaylist(val titleId: String, val name: String, val group: WatchGroup?, val items: List<Pair<Long, MediaItem>>)

/** A month of the calendar. */
data class ComingUpMonth(val year: Int, val month: Int) {
    val firstDay: Long get() = Day(year, month, 1).epochDay
    val length: Int get() = Day.monthLength(year, month)
    fun plus(months: Int): ComingUpMonth = (year * 12 + month - 1 + months).let { ComingUpMonth(it / 12, it % 12 + 1) }

    /** "October 2027". */
    val label: Words get() = words("coming_month", AirDates.monthName(month), year)

    /** Its weeks, Sunday first: each day, or null before the first and after the last. */
    val weeks: List<List<Long?>> get() {
        val before = Day(year, month, 1).dayOfWeek % 7
        return (List<Long?>(before) { null } + List(length) { firstDay + it }).chunked(7).map { it + List(7 - it.size) { null } }
    }

    companion object {
        fun of(day: Long): ComingUpMonth = Day.fromEpochDay(day).let { ComingUpMonth(it.year, it.month) }
    }
}

data class ComingUpDay(val day: Long, val entries: List<ComingUpEntry>)

/**
 * The next seven days at a glance, for the TV menu's Coming up stop and the phone's calendar button: the
 * calendar's own lines ([ComingUp.days]), for the shows the user follows. Kept by its days, so it stays
 * right past midnight until it's read again. [failed]: it could not be read.
 */
data class ComingUpWeek(val days: List<ComingUpDay>, val failed: Boolean = false) {
    /** How many things are on [today] (a Group Watch Session the user isn't going to doesn't count). */
    fun countOn(today: Long): Int = days.firstOrNull { it.day == today }?.entries.orEmpty().count { it !is SessionPlanned || it.going }

    /** "2 today", or "Live now" while a watch group's session is going on, for the stop's own line; null with nothing on. */
    fun todayWords(today: Long): Words? = if (days.any { d -> d.day == today && d.entries.any { it is SessionPlanned && it.live } }) words("partners_live_now") else countOn(today).takeIf { it > 0 }?.let { words("coming_week_today", it) }

    /** What stands in for the days when none are shown. */
    val emptyWords: Words get() = if (failed) FAILED else EMPTY

    companion object {
        val READING = words("coming_week_reading")
        private val EMPTY = words("coming_week_empty")
        private val FAILED = words("coming_week_failed")
        fun more(count: Int): Words = plural("coming_week_more", count, count)
    }

    /** The days from [today] on, holding at most [lines] entries, and how many more there are. */
    fun from(today: Long, lines: Int = Int.MAX_VALUE): Pair<List<ComingUpDay>, Int> {
        val coming = days.filter { it.day >= today }
        var room = lines
        val shown = coming.mapNotNull { d -> d.entries.take(room).takeIf { it.isNotEmpty() }?.let { room -= it.size; ComingUpDay(d.day, it) } }
        return shown to coming.sumOf { it.entries.size } - shown.sumOf { it.entries.size }
    }
}

/**
 * The Coming up calendar: what airs in the next weeks of the shows the user follows, and what
 * their watch groups have planned. Air dates are whole days, as the server keeps them, with the show's usual time beside them; a group's
 * times are its own (the schedule's time zone), as everywhere else in the app. An episode is only
 * known before it airs when the server's metadata has listed it.
 */
object ComingUp {
    /** How far ahead the page looks. */
    const val DAYS = 28

    /** How far ahead the months go: a long playlist's broadcast schedule runs for years. */
    const val MONTHS = 360

    /** How far ahead the menu's stop, the phone's calendar button ([ComingUpWeek]) and the row for the user's own pages look. */
    const val ROW_DAYS = 7

    val TITLE = words("coming_row_title")

    private const val DAY_MS = 86_400_000L

    /** Today where the user is, [offsetMs] east of UTC. */
    fun today(nowMs: Long, offsetMs: Long): Long = AirDates.dayNumber(nowMs, offsetMs)

    /**
     * The page: the [days] days from [today] on (a month's first day, when it shows one to come) that have
     * something, each day's lines by their time, then those without one: what comes round on broadcast schedules
     * ([schedules]; theirs is the whole day) and the shows whose time isn't known.
     */
    fun days(
        upcoming: List<UpcomingEpisode>, groups: List<WatchGroup>, nowMs: Long, today: Long, everyShow: Boolean = false, days: Int = DAYS,
        schedules: List<ScheduledPlaylist> = emptyList(),
        /** The groups' titles by id, for telling a show's next episode from a list's next title. */
        titles: Map<String, MediaItem> = emptyMap(),
    ): List<ComingUpDay> {
        val window = today until today + days
        val entries = groups.flatMap { g -> g.sessions.flatMap { sessions(it, nowMs, window) } } + groups.flatMap { opens(it, nowMs, window, titles) }.sortedBy(::at) +
            schedules.flatMap { comingRound(it, window) } + airing(upcoming.filter { everyShow || it.followed }, window)
        return entries.groupBy { it.day }.entries.sortedBy { it.key }.map { (day, of) -> ComingUpDay(day, of.sortedBy { e -> e.time?.let { it.hour * 60 + it.minute } ?: Int.MAX_VALUE }) }
    }

    /**
     * [days] with the Group Watch Sessions going on now ([live], of [groups]) first [today], each in
     * place of the one its group had planned for today. Kept apart from [days]: they come and go while
     * the rest stays as read.
     */
    fun withLive(days: List<ComingUpDay>, live: List<GroupWatchSession>, groups: List<WatchGroup>, today: Long): List<ComingUpDay> {
        val on = live.filter { it.live }.mapNotNull { s ->
            val group = groups.firstOrNull { GroupIds.same(it.id, s.groupId) } ?: return@mapNotNull null
            val own = if (group.schedule?.party?.separate == true) group.sessions.firstOrNull { GroupIds.title(it.id) == GroupIds.title(s.runId) } else null
            SessionPlanned(today, (own ?: group).id, WithChip.nameOf(group), 0, Words.NONE, s.partLabel, going = true, live = true)
        }.distinctBy { it.groupId }
        if (on.isEmpty()) return days
        val planned = days.firstOrNull { it.day == today }?.entries.orEmpty()
        val replaced = on.mapNotNull { l -> planned.firstOrNull { it is SessionPlanned && it.groupId == l.groupId } }.toSet()
        return (days.filter { it.day != today } + ComingUpDay(today, on + planned.filterNot { it in replaced })).sortedBy { it.day }
    }

    /** [groups] with only the titles in [shown] (what this device may show: its lock on grown-up titles), groups left with none dropped. */
    fun shownGroups(groups: List<WatchGroup>, shown: Set<String>): List<WatchGroup> =
        groups.mapNotNull { g -> g.titles.filter { it.id in shown }.takeIf { it.isNotEmpty() }?.let { kept -> g.copy(titleList = kept, titleParties = g.titleParties.filter { p -> kept.any { it.id == GroupIds.title(p.groupId) } }) } }

    /**
     * The row for the user's own pages (core `AppRows`), day by day: the next episodes still to come of the shows the user follows, one for each show
     * and day, and the next title of each broadcast schedule they're up to date with ([rounds], with its day);
     * null with none.
     */
    fun row(upcoming: List<UpcomingEpisode>, key: String, display: RowDisplay, limit: Int, rounds: List<Pair<Long, MediaItem>> = emptyList()): MediaRow? {
        val airing = upcoming.filter { it.followed && it.episode.isMissing }
            .sortedWith(ORDER)
            .distinctBy { dayOf(it.episode) to (it.episode.seriesId ?: it.episode.id) }
            .map { (dayOf(it.episode) ?: 0L) to it.episode }
        return (airing + rounds).sortedBy { it.first }.take(limit).takeIf { it.isNotEmpty() }
            ?.let { list -> MediaRow(key, TITLE, list.map { it.second }, display, comingUp = true) }
    }

    /** The last card of the row on the TV: opens the whole calendar. Not a server item (no art; the card shows its name, [CALENDAR_NAME], as the start card of Watching together does). */
    val calendar = MediaItem("nitrate-coming-up-calendar", "", dev.nitrate.core.model.ItemKind.OTHER)
    val CALENDAR_NAME = words("coming_calendar_name")
    val CALENDAR_ABOUT = words("coming_calendar_about")

    fun isCalendar(item: MediaItem) = item.id == calendar.id

    /** [row] with [calendar] last, when it's what's coming up. */
    fun withCalendar(row: MediaRow): MediaRow = if (!row.comingUp || row.items.isEmpty()) row else row.copy(items = row.items.filterNot(::isCalendar) + calendar)

    /** A show the user follows: a favourite, begun, or one of their watch groups' titles ([groupTitles]). */
    fun follows(show: MediaItem, groupTitles: Set<String>): Boolean =
        show.user.isFavorite || show.user.played || (show.user.playedPercentage ?: 0.0) > 0 || show.id in groupTitles

    /** "Today", "Tomorrow", else "Fri 21 Nov". */
    fun dayLabel(day: Long, today: Long): Words = when (day - today) {
        0L -> words("coming_today")
        1L -> words("coming_tomorrow")
        else -> AirDates.short(day * DAY_MS)
    }

    private val ORDER = compareBy<UpcomingEpisode>(
        { it.episode.premiereDateMs ?: 0 }, { it.episode.seriesName.orEmpty().lowercase() }, { it.episode.seriesId.orEmpty() },
        { it.episode.seasonNumber ?: 0 }, { it.episode.indexNumber ?: 0 },
    )

    private fun dayOf(episode: MediaItem): Long? = episode.premiereDateMs?.let { AirDates.dayNumber(it) }

    private fun airing(upcoming: List<UpcomingEpisode>, window: LongRange): List<EpisodesAiring> =
        upcoming.filter { u -> dayOf(u.episode)?.let { it in window } == true }.sortedWith(ORDER)
            .groupBy { dayOf(it.episode)!! to (it.episode.seriesId ?: it.episode.id) }
            .map { (at, of) ->
                val first = of.first().episode
                EpisodesAiring(at.first, first.seriesId, first.seriesName ?: first.name, of.map { it.episode }, of.any { it.followed }, of.firstNotNullOfOrNull { it.airs })
            }

    private fun comingRound(schedule: ScheduledPlaylist, window: LongRange): List<TitlesComeRound> =
        schedule.items.filter { it.first in window }.groupBy({ it.first }, { it.second }).map { (day, items) ->
            TitlesComeRound(day, schedule.titleId, schedule.name, schedule.group?.id, schedule.group?.let(WithChip::nameOf), items)
        }

    private fun sessions(group: WatchGroup, nowMs: Long, window: LongRange): List<SessionPlanned> {
        val party = group.party ?: return emptyList()
        val offsetMs = party.offsetMinutes * 60_000L
        fun planned(startsAtMs: Long, part: String?, going: Boolean) = SessionPlanned(
            AirDates.dayNumber(startsAtMs, offsetMs), group.id, WithChip.nameOf(group), startsAtMs, WatchParty.clockAt(startsAtMs, party.offsetMinutes), part, going,
        )
        return buildList {
            if (!party.skipped && nowMs < party.startsAtMs + WatchParty.GRACE_MS) add(planned(party.startsAtMs, party.partLabel, !party.iCantMake))
            // The ones after it: by the group's day and time, which part isn't known yet.
            var last = party.atMs
            while (true) {
                val next = group.schedule?.party?.of(GroupIds.title(group.id))?.nextAfter(last, party.offsetMinutes) ?: break
                if (AirDates.dayNumber(next, offsetMs) > window.last) break
                if (next > nowMs) add(planned(next, null, true))
                last = next
            }
        }.filter { it.day in window }
    }

    private fun opens(group: WatchGroup, nowMs: Long, window: LongRange, titles: Map<String, MediaItem>): List<PartOpens> {
        val schedule = group.schedule ?: return emptyList()
        return group.titles.mapNotNull { t ->
            val at = t.opensAtMs?.takeIf { it > nowMs } ?: return@mapNotNull null
            // The day in the schedule's time zone: the one of that weekday nearest the moment.
            val utc = AirDates.dayNumber(at)
            val day = listOf(utc, utc - 1, utc + 1).firstOrNull { PartyTime.weekday(it) == t.opensDay } ?: utc
            PartOpens(day, group.id, WithChip.nameOf(group), t.id, t.name, at, schedule.clock, episode = titles[t.id].let { it == null || it.kind == ItemKind.SERIES }).takeIf { it.day in window }
        }.distinctBy { it.key }
    }

    private fun at(entry: ComingUpEntry): Long = when (entry) {
        is SessionPlanned -> entry.startsAtMs
        is PartOpens -> entry.opensAtMs
        is EpisodesAiring -> entry.day * DAY_MS
        is TitlesComeRound -> entry.day * DAY_MS
    }
}

/**
 * What the Coming up page shows: the episodes, the user's groups with their titles ([titles], by id, for
 * their pictures), and what comes round on the broadcast schedules they follow.
 */
data class ComingUpPage(
    val upcoming: List<UpcomingEpisode>, val groups: List<WatchGroup>, val titles: Map<String, MediaItem>, val schedules: List<ScheduledPlaylist> = emptyList(),
) {
    /** The title whose picture stands for [entry]. */
    fun pictureOf(entry: ComingUpEntry): MediaItem? = when (entry) {
        is EpisodesAiring -> entry.episodes.first()
        is TitlesComeRound -> entry.items.first()
        is PartOpens -> titles[entry.titleId]
        is SessionPlanned -> groups.firstOrNull { GroupIds.same(it.id, entry.groupId) }?.titles?.sortedBy { it.id != GroupIds.title(entry.groupId) }?.firstNotNullOfOrNull { titles[it.id] }
    }
}

/** The time of day an entry says; null for one that has only its day. */
private val ComingUpEntry.time: Clock? get() = when (this) {
    is EpisodesAiring -> airs
    is SessionPlanned -> clock.args.firstNotNullOfOrNull { it as? Clock }
    is PartOpens -> clock.args.firstNotNullOfOrNull { it as? Clock }
    is TitlesComeRound -> null
}

/** What an entry says under its name: "9:00 PM · S1:E4", "S3:E1–E8 · In your library"; [name]: a single episode's, as safe to show. */
fun ComingUpEntry.detail(name: String? = null): Words = when (this) {
    is EpisodesAiring -> listOfNotNull(airs?.let { Words("", listOf(it)) }, numbers, name?.takeIf { it.isNotBlank() && single != null }?.let(Words::plain), words("coming_here").takeIf { here }).joined()
    is SessionPlanned -> listOfNotNull(if (live) words("partners_live_now") else WatchParty.WATCH_LIVE, clock.takeIf { !live }, part?.let(Words::plain), words("coming_not_going").takeIf { !going }).joined()
    is PartOpens -> listOf(if (episode) words("partners_new_episode") else words("partners_new_release"), clock, Words.plain(titleName)).joined()
    is TitlesComeRound -> listOfNotNull(Words.plain(titleName), group?.let { words("coming_group", it) }).joined()
}

/** An entry's name: the show, the watch group, or what comes round ("The Night Reel S1:E3", never an episode's name). */
val ComingUpEntry.title: Words get() = when (this) {
    is EpisodesAiring -> Words.plain(seriesName)
    is SessionPlanned -> words("coming_group", group)
    is PartOpens -> words("coming_group", group)
    is TitlesComeRound -> Words.plain(items.joinToString(", ") { BroadcastWords.title(it) })
}
