package dev.raven.core.partners

import dev.raven.core.words.DayDate
import dev.raven.core.words.Words
import dev.raven.core.words.joined
import dev.raven.core.words.plural
import dev.raven.core.words.words
import dev.raven.core.model.ItemKind
import dev.raven.core.playlists.BreakNow
import dev.raven.core.playlists.PlaylistBreaks
import dev.raven.core.playlists.PlaylistGuideWords
import dev.raven.core.model.MediaItem

/** Whose move it is in a shared show: the user's, the user's to catch up, or the others'. */
enum class Turn { YOURS, CATCH_UP, WAITING }

/** One of the user's group titles as the Companion gives it: its parts in watching order, those the user has watched themselves, and where the others are. */
class TitleStanding(val id: String, val order: List<String>, val mine: Set<String>, val episodes: Boolean, val progress: List<PartnerProgress>) {
    fun keepUp(groups: List<WatchGroup>) = KeepUp.of(id, order, mine, episodes, progress, groups)
}

/** Where everyone is in all the user's group titles, and the [cards] Home's row shows for them (`GET /Raven/Home/Together`). */
class GroupTitles(val titles: List<TitleStanding>, val cards: List<MediaItem>) {
    /** With the user's own [states] put right in place; the same object when none of them is here. */
    fun with(states: Map<String, dev.raven.core.model.UserState>): GroupTitles {
        if (titles.none { t -> t.order.any { it in states } } && cards.none { it.id in states }) return this
        return GroupTitles(
            titles.map { t -> TitleStanding(t.id, t.order, t.order.filter { id -> states[id]?.played ?: (id in t.mine) }.toSet(), t.episodes, t.progress) },
            cards.map { c -> states[c.id]?.let { c.copy(user = it) } ?: c },
        )
    }
}

/**
 * One title the user watches with one or more groups (a show, a film, a playlist or a collection):
 * the title itself (when known), what it holds in watching order, where everyone is, and the
 * user's groups holding it ([groupIds]; by default every group the standings name).
 */
class SharedShow(
    val series: MediaItem?,
    val episodes: List<MediaItem>,
    val keepUp: KeepUp,
    val groupIds: List<String> = TogetherRow.groupsOf(keepUp),
    /** The groups on a break in it (a playlist's, core `PlaylistBreaks`): their card is the title itself until it's over, saying so ([MediaItem.onBreak]). */
    val onBreak: Map<String, BreakNow> = emptyMap(),
)

/**
 * One card of Home's Watching together row: [item] (carrying [MediaItem.watchGroupId]) is the
 * user's next part of title [titleId] by group [groupId]'s record, else the title while waiting on
 * the others; [turn] whose move it is there. Playing it starts from that group's card
 * ([PlayOrigin.of]).
 */
data class TogetherCard(val item: MediaItem, val groupId: String, val titleId: String, val turn: Turn)

/** What holding OK (or a long press) on a card of the row offers. */
sealed interface TogetherChoice {
    val label: Words

    /** Accept an invite into a group ([IncomingRequest.willSee] is already on the card's prompt). */
    data class Accept(val request: IncomingRequest) : TogetherChoice { override val label = words("partners_choice_accept") }

    data class Decline(val request: IncomingRequest) : TogetherChoice { override val label = words("partners_choice_decline") }

    /**
     * Mark what [who] has seen and the user hasn't as watched for the user; [groupId]: the
     * group (by its own record) it's caught up in, where it's counted instead (older servers: null, Jellyfin's state).
     */
    data class CatchUp(val who: String, val episodeIds: List<String>, val noun: String = "episode", val groupId: String? = null) : TogetherChoice {
        override val label = words("partners_choice_catch_up", who, WatchPartners.count(episodeIds.size, noun))
    }

    /** The user watched [episodeId] in the same room as the group: count it for them too. */
    data class WatchedWith(val groupId: String, val names: Words, val episodeId: String, val episodeLabel: String) : TogetherChoice {
        override val label = words("partners_choice_watched_with", names, episodeLabel)
    }

    /**
     * Mark [itemIds] watched ([watched]) or unwatched for the user in group [groupId]'s own record
     * only ("Mark S1:E3 watched for this group", "Mark everything up to here watched").
     */
    data class Mark(val groupId: String, val itemIds: List<String>, val watched: Boolean, override val label: Words, val ofEpisode: Boolean = true) : TogetherChoice

    /**
     * "Watching in the same room": [item] plays with the group's [present] members here, counting for
     * them too (who's here can be changed in the player).
     */
    data class InTheRoom(val groupId: String, val titleId: String, val item: MediaItem, val present: List<String>, override val label: Words = words("partners_choice_in_room")) : TogetherChoice

    /** Add a title to group [group] (any member may). */
    data class AddTitle(val group: WatchGroup, override val label: Words = words("partners_choice_add_title")) : TogetherChoice

    /** Remove title [titleId] from group [group] (any member may; a group keeps at least one; what was watched stays in the record). */
    data class RemoveTitle(val group: WatchGroup, val titleId: String, val name: String, override val label: Words = words("partners_choice_remove_title", name)) : TogetherChoice {
        /** Asked first: it goes for everyone in the group. */
        val question: Words get() = words("partners_remove_title_question", name)
        val about: Words get() = words("partners_remove_title_about")
    }

    /** "Start a Live Group Session": one for the group on [episode] (its members told at once, "Join"), then it plays (counting for the group). */
    data class WatchNow(val episode: MediaItem, val groupId: String, val userIds: List<String>, val names: Words) : TogetherChoice {
        override val label = words("partners_choice_watch_now", names)
    }

    /** "Ask to watch together": ask the group to start a Live Group Session of [episode] (someone else hosts it), now or later. */
    data class AskToWatch(val episode: MediaItem, val groupId: String, val names: Words) : TogetherChoice {
        override val label = words("partners_live_ask", names)

        /** What it plays, spoiler-safe: "S1:E4 of The Bear" (never an episode's name), or a film's title. */
        val what: Words get() = if (episode.kind == ItemKind.EPISODE) SessionWords.what(TogetherRow.shortLabel(episode), episode.seriesName.orEmpty()) else Words.plain(episode.name)
    }

    /**
     * "Watch live together…": the two ways into a Live Group Session, asked in one place: the user
     * starts it ([now]), or asks someone in the group to ([ask]).
     */
    data class WatchLive(val now: WatchNow, val ask: AskToWatch, override val label: Words = words("partners_choice_watch_live")) : TogetherChoice {
        val startAbout: Words get() = words("partners_live_start_about", now.names)
        val askLabel: Words get() = ask.label
    }

    /** Invite someone else into group [groupId]. */
    data class Invite(val groupId: String, val names: Words) : TogetherChoice {
        override val label = words("partners_choice_invite", names)
    }

    /** Spoiler hiding for this show by the user's own progress only ([on]), or by the group's again (shows only). */
    data class OwnSpoilers(val seriesId: String, val on: Boolean) : TogetherChoice {
        override val label = if (on) words("partners_spoilers_mine") else words("partners_spoilers_group")
        val about: Words get() = if (on) words("partners_spoilers_mine_about") else words("partners_spoilers_group_about")
    }

    /** "Spoilers: Group's progress": whose progress hides spoilers of the show [name] now ([own]: the user's), opening the two ([options]). */
    data class SpoilersBy(val seriesId: String, val name: String, val own: Boolean) : TogetherChoice {
        override val label = if (own) words("partners_choice_spoilers_mine") else words("partners_choice_spoilers_group")
        val options: List<OwnSpoilers> get() = listOf(OwnSpoilers(seriesId, on = false), OwnSpoilers(seriesId, on = true))
        /** How far it goes: this show, everywhere for this user, nobody else. */
        val reach: Words get() = words("partners_spoilers_reach", name)
    }

    /** Opens the group's schedule, to ask for a change (a group's own menu). */
    data class Schedule(val group: WatchGroup) : TogetherChoice { override val label = words("partners_choice_schedule") }

    /** Opens the title's details; from a group's card, carrying that group ([groupId]) so plays there count for it. */
    data class OpenShow(val seriesId: String, override val label: Words = words("partners_choice_open_show"), val groupId: String? = null) : TogetherChoice

    /** Opens group [groupId]'s page on its title [titleId] (from Home's Watching together row). */
    data class GroupPage(val groupId: String, val titleId: String?, override val label: Words) : TogetherChoice

    /** Leave group [group] (asked to confirm first). */
    data class Leave(val group: WatchGroup) : TogetherChoice { override val label = words("partners_choice_leave", group.label) }

    /** A yes or no to the group's waiting schedule change. */
    data class Vote(val groupId: String, val changeId: String, val yes: Boolean, val proposed: GroupSchedule, val from: String) : TogetherChoice {
        override val label = if (yes) words("partners_choice_agree", from, proposed.label) else words("partners_choice_keep")
    }

    /**
     * The group's next Live Group Session: "Watch live · Tonight 8:15 PM · S1:E4…", opening its question (start, postpone, not tonight).
     * Opens the same prompt as its reminder (Join, +15/+30/+60 min, Not tonight, Can't make it),
     * so nothing depends on catching the reminder.
     */
    data class Party(val group: WatchGroup, val party: WatchParty, val nowMs: Long) : TogetherChoice {
        override val label = if (party.skipped) party.line(nowMs) else words("partners_choice_party", party.line(nowMs))
    }

    /** Pick a title and people to start watching with ([TogetherRow.start]'s card). */
    data object Start : TogetherChoice { override val label = words("partners_choice_start") }
}

/**
 * Home's row of what's watched with groups, "With your groups", right
 * below the user's own: invites waiting first, then one card per group and title (the user's next
 * part of it by that group's record, else the title while waiting on the others), the most pressing
 * first ([TogetherTabs.inOrder]), then a card to start watching with someone.
 */
object TogetherRow {
    /** The row's key, kept from when it was "Up next together": display settings are saved against it. */
    const val KEY = "home/up_next_together"
    val TITLE = words("row_watching_together")
    const val START_ID = "raven-together-start"

    /** The last card: picks a title and people. Not a server item (no art; the card shows its name). */
    /** Named where screens show it ([Spoilers.safe]: [START_NAME], [START_ABOUT]). */
    val start = MediaItem(START_ID, "", ItemKind.OTHER)

    /** The start card's name and description. */
    val START_NAME = dev.raven.core.words.words("together_start_name")
    val START_ABOUT = dev.raven.core.words.words("together_start_about")

    fun isStart(item: MediaItem) = item.id == START_ID

    private fun real(episodes: List<MediaItem>) = WatchPartners.countable(episodes)

    /** The user's next part of a title: the first (in order) they haven't finished. */
    fun yourNext(episodes: List<MediaItem>): MediaItem? = real(episodes).firstOrNull { !it.user.played }

    /** Whose move it is: someone ahead (catch up), else someone behind (waiting), else the user's; each partner against the user's place in their group. */
    fun turn(k: KeepUp): Turn = turnIn(k, null)

    /** [turn] among the partners of [groupIds] only (null: every group). */
    internal fun turnIn(k: KeepUp, groupIds: Set<String>?): Turn {
        val inShow = k.order.toSet()
        val members = k.progress.filter { groupIds == null || it.groupId in groupIds }.distinctBy { it.userId }
        if (members.any { p -> p.watched.any { it in inShow && it !in k.mineIn(p.groupId) } }) return Turn.CATCH_UP
        if (members.any { p -> k.mineIn(p.groupId).any { it in inShow && it !in p.watched } }) return Turn.WAITING
        return Turn.YOURS
    }

    /** The groups the standings for a title name: those with a record of the user's, and those with partners in it. */
    fun groupsOf(k: KeepUp): List<String> = (k.own.keys + k.progress.map { it.groupId }).distinct()

    /**
     * A title's cards, whose move first: for each group holding it, the user's next part by that
     * group's record, else (waiting there, all seen) the title; nothing where everyone's done.
     * One person at episode 3 with Tommy and 8 with Suzy has a card for each; the same episode
     * next in two groups is two cards, each for its group.
     */
    fun cardsOf(show: SharedShow): List<TogetherCard> =
        show.groupIds.mapNotNull { g ->
            val turn = turnIn(show.keepUp, setOf(g))
            val next = show.onBreak[g]?.let { b -> show.series?.let { b.pictured(it).copy(onBreak = b.note) } } ?: nextOf(show, g) ?: show.series?.takeIf { turn == Turn.WAITING }
            next?.let { TogetherCard(it.copy(watchGroupId = g), g, show.keepUp.seriesId, turn) }
        }.sortedBy { it.turn.ordinal }

    /** The user's next part of a title with group [g], in the order that group watches it. */
    private fun nextOf(show: SharedShow, g: String): MediaItem? = show.keepUp.nextIn(g)?.let { id -> show.episodes.firstOrNull { it.id == id } }

    /** A title's first card: the user's next part of it in one of their groups, else (waiting, all seen) the title. */
    fun card(show: SharedShow): MediaItem? = cardsOf(show).firstOrNull()?.item

    /** Whether a title's cards need the title itself: in one of the user's groups on it they've seen everything. */
    fun needsTitle(episodes: List<MediaItem>, k: KeepUp): Boolean = groupsOf(k).any { g -> real(episodes).none { it.id !in k.mineIn(g) } }

    /** The row's cards: [invites] (each the invited title) first, then each group's cards by whose turn it is. */
    fun cards(invites: List<MediaItem>, shows: List<SharedShow>): TogetherCards =
        TogetherCards(invites.distinctBy { it.id }, shows.flatMap { cardsOf(it) }.sortedBy { it.turn.ordinal })

    /** The row's items ([cards]), then [start] (alone when there's neither an invite nor a shared title). */
    fun items(invites: List<MediaItem>, shows: List<SharedShow>): List<MediaItem> = cards(invites, shows).items

    /** Rows whose cards answer for watching together: this one (Continue Watching and Next Up are the user's own). */
    val ROW_KEYS = setOf(KEY)

    /** Whether [item]'s card is about watching together: the start card, an invite, or a title the user shares with a group. */
    fun isShared(item: MediaItem, info: PartnersInfo?, standings: Map<String, KeepUp>): Boolean {
        if (isStart(item) || inviteFor(item, info) != null) return true
        val title = titleOf(item, standings) ?: return false
        return title in standings || info?.on(title).orEmpty().isNotEmpty()
    }

    /** The invite a card stands for (a title's card while someone's asking the user to watch it with them). */
    fun inviteFor(item: MediaItem, info: PartnersInfo?): IncomingRequest? =
        if (item.kind == ItemKind.EPISODE || isStart(item)) null else info?.incoming?.firstOrNull { r -> r.titles.any { it.id == item.id } }

    /**
     * The group title a card belongs to: the title itself, else the shared title holding it (its
     * show first), else its show. A part in several is in the one group [groupId]'s progress is of
     * (its card's group, by default).
     */
    fun titleOf(item: MediaItem, standings: Map<String, KeepUp>, groupId: String? = item.watchGroupId): String? {
        if (item.id in standings) return item.id
        if (groupId != null) {
            GroupIds.title(groupId)?.takeIf { item.id in standings[it]?.order.orEmpty() }?.let { return it }
            standings.values.firstOrNull { groupId in it.own && item.id in it.order }?.let { return it.seriesId }
        }
        item.seriesId?.let { s -> standings[s]?.takeIf { item.id in it.order }?.let { return s } }
        standings.entries.firstOrNull { item.id in it.value.order }?.let { return it.key }
        return if (item.kind == ItemKind.SERIES) item.id else item.seriesId
    }

    /**
     * What holding OK on [item] (or "Watch group…" on its details page) offers: an invite's
     * Accept/Decline; for a shared title, what waits for an answer first (a schedule change's vote, the
     * Live Group Session, catching up to whoever's ahead), then for its part (the item itself, else
     * the user's next part with that group) watching it live together ([canWatchNow]: the server has
     * Live Group Sessions) or in the same room, marking it for the group (with "Mark everything up to
     * here watched" when earlier parts aren't in the record yet), then the group's page, the title,
     * and whose progress hides its spoilers (shows in a Together group; [ownSpoilers]: the shows that
     * go by the user's own). What is the whole group's is on its page and in [groupChoices]. A group's
     * card ([MediaItem.watchGroupId]) offers its group's only; with several groups each choice names
     * its group. [sections] puts them under headings.
     */
    fun choices(
        item: MediaItem,
        info: PartnersInfo?,
        standings: Map<String, KeepUp>,
        episodes: List<MediaItem>,
        canWatchNow: Boolean,
        ownSpoilers: Set<String>,
        /** Now, for the Live Group Session's "Tonight's Live Group Session: 8:15". */
        nowMs: Long = 0L,
        /** The server takes asks to watch together (Companion feature `asks`). */
        canAsk: Boolean = false,
        /** Offer each group's page (Home's Watching together row; not a details page's choices). */
        groupPages: Boolean = false,
    ): List<TogetherChoice> {
        if (isStart(item)) return listOf(TogetherChoice.Start)
        val series = titleOf(item, standings) ?: return emptyList()
        val keepUp = standings[series]
        inviteFor(item, info)?.let { r ->
            return listOf(TogetherChoice.Accept(r), TogetherChoice.Decline(r), TogetherChoice.OpenShow(series, words("partners_choice_open_it")))
        }
        val groups = info?.on(series).orEmpty().filter { item.watchGroupId == null || it.id == item.watchGroupId }
        // What belongs to the group's people is offered once, whichever of its progress in the title.
        val people = groups.distinctBy { it.wholeId }
        val ids = groups.map { it.id }.toSet()
        val several = groups.size > 1
        fun whose(g: WatchGroup) = Viewing.group(g)
        fun tag(w: Words, g: WatchGroup) = tagged(w, g.takeIf { several })
        val isShow = keepUp?.noun != "title" && (item.kind == ItemKind.EPISODE || item.kind == ItemKind.SERIES)
        val out = mutableListOf<TogetherChoice>()
        val ordered = real(episodes)
        // What waits for an answer first: a schedule change to vote on, each group's Live Group Session, someone to catch up to.
        people.forEach { g -> out += pressing(g, nowMs) }
        if (keepUp != null) {
            // Each partner against the user's place in their group (its own record).
            keepUp.progress.filter { it.groupId in ids }.distinctBy { it.userId }
                .map { p -> p to keepUp.orderIn(p.groupId).filter { it in p.watched && it !in keepUp.mineIn(p.groupId) } }
                .filter { it.second.isNotEmpty() }
                .sortedByDescending { it.second.size }
                .forEach { (p, ids) -> out += TogetherChoice.CatchUp(p.userName, ids, keepUp.noun, p.groupId.takeIf { it in keepUp.own }) }
        }
        // The part each group's choices are about: the item itself, else the user's next part with that group.
        fun partOf(g: WatchGroup): MediaItem? = when {
            keepUp == null -> item.takeIf { it.isPlayable }
            item.id in keepUp.order -> ordered.firstOrNull { it.id == item.id } ?: item
            else -> keepUp.nextIn(g.id)?.let { id -> ordered.firstOrNull { it.id == id } }
        }
        groups.forEach { g ->
            val part = partOf(g)?.takeIf { it.isPlayable } ?: return@forEach
            if (canWatchNow) {
                val now = TogetherChoice.WatchNow(part, g.id, g.others.map { it.id }, g.label)
                out += if (!canAsk) now else TogetherChoice.WatchLive(now, TogetherChoice.AskToWatch(part, g.id, g.label), if (several) words("partners_choice_watch_live_with", g.label) else words("partners_choice_watch_live"))
            }
            out += TogetherChoice.InTheRoom(g.id, series, part, g.others.map { it.id }, tag(words("partners_choice_in_room"), g))
        }
        // The part named only where it isn't the card's own; the group only where there are several.
        fun mark(g: WatchGroup, part: MediaItem, watched: Boolean): TogetherChoice.Mark {
            val label = when {
                several -> if (watched) words("partners_choice_mark_watched", shortLabel(part), whose(g)) else words("partners_choice_mark_unwatched", shortLabel(part), whose(g))
                part.id == item.id -> if (watched) words("partners_choice_mark_group") else words("partners_choice_unmark_group")
                watched -> words("partners_choice_mark_part_group", shortLabel(part))
                else -> words("partners_choice_unmark_part_group", shortLabel(part))
            }
            return TogetherChoice.Mark(g.id, listOf(part.id), watched, label, part.isEpisode)
        }
        groups.forEach { g ->
            val part = partOf(g) ?: return@forEach
            // Where the user stands isn't known yet: the part itself can still be marked for the group.
            if (keepUp == null) { out += mark(g, part, watched = true); return@forEach }
            val mine = keepUp.mineIn(g.id)
            if (part.id in mine) { out += mark(g, part, watched = false); return@forEach }
            out += mark(g, part, watched = true)
            val order = keepUp.orderIn(g.id)
            val upTo = order.indexOf(part.id).takeIf { it >= 0 }?.let { at -> order.take(at + 1).filter { it !in mine } }.orEmpty()
            if (upTo.size > 1) out += TogetherChoice.Mark(g.id, upTo, watched = true, tag(words("partners_choice_mark_up_to", WatchPartners.count(upTo.size, keepUp.noun)), g), part.isEpisode)
        }
        // What belongs to the whole group (its titles, people and schedule) is on its page, never here.
        if (groupPages) groups.forEach { g -> out += TogetherChoice.GroupPage(g.id, series, tag(words("partners_choice_group_page"), g)) }
        out += TogetherChoice.OpenShow(series, if (isShow) words("partners_choice_open_show") else words("partners_choice_open_it"), item.watchGroupId)
        if (isShow && groups.any { it.together }) out += TogetherChoice.SpoilersBy(series, item.seriesName ?: item.name, own = series in ownSpoilers)
        return out
    }

    /** What of [g] waits for the user: a schedule change's vote, then its Live Group Session. */
    private fun pressing(g: WatchGroup, nowMs: Long): List<TogetherChoice> = buildList {
        g.pending?.takeIf { !it.voted }?.let { p ->
            add(TogetherChoice.Vote(g.id, p.id, yes = true, proposed = p.proposed, from = p.fromName))
            add(TogetherChoice.Vote(g.id, p.id, yes = false, proposed = p.proposed, from = p.fromName))
        }
        g.party?.let { add(TogetherChoice.Party(g, it, nowMs)) }
    }

    /**
     * What holding OK on a group's name in Home's row (a long press on the phone) offers, all of it
     * the whole group's: what waits for the user, its page, its schedule, titles and people. [easy]
     * (Easy mode): without changing its titles or leaving.
     */
    fun groupChoices(group: WatchGroup, nowMs: Long, easy: Boolean = false): List<TogetherChoice> = buildList {
        addAll(pressing(group, nowMs))
        add(TogetherChoice.GroupPage(group.id, null, words("partners_choice_group_page")))
        add(TogetherChoice.Schedule(group))
        if (!easy) add(TogetherChoice.AddTitle(group))
        add(TogetherChoice.Invite(group.id, group.label))
        if (!easy) add(TogetherChoice.Leave(group))
    }

    /** Some of a panel's choices, under their heading (null: none). */
    data class ChoiceSection(val heading: Words?, val choices: List<TogetherChoice>)

    /**
     * [choices] as their panel groups them: what waits for an answer, "Watch S1:E3", "This episode"
     * (its marks), "More". An invite's answers, or a group's own menu, stand as they are.
     */
    fun sections(choices: List<TogetherChoice>): List<ChoiceSection> {
        val watch = choices.filter { it is TogetherChoice.WatchLive || it is TogetherChoice.WatchNow || it is TogetherChoice.InTheRoom }
        val marks = choices.filterIsInstance<TogetherChoice.Mark>()
        if (watch.isEmpty() && marks.isEmpty()) return listOf(ChoiceSection(null, choices)).filter { it.choices.isNotEmpty() }
        val first = choices.filter { it is TogetherChoice.Vote || it is TogetherChoice.Party || it is TogetherChoice.CatchUp }
        val part = watch.map { c ->
            when (c) {
                is TogetherChoice.WatchLive -> c.now.episode
                is TogetherChoice.WatchNow -> c.episode
                is TogetherChoice.InTheRoom -> c.item
                else -> null
            }
        }.distinctBy { it?.id }.singleOrNull()
        return listOf(
            ChoiceSection(null, first),
            ChoiceSection(part?.let { words("partners_section_watch_part", shortLabel(it)) } ?: words("partners_section_watch"), watch),
            ChoiceSection(if (marks.any { it.ofEpisode }) words("partners_section_episode") else words("partners_section_title"), marks),
            ChoiceSection(words("partners_section_more"), choices - first.toSet() - watch.toSet() - marks.toSet()),
        ).filter { it.choices.isNotEmpty() }
    }

    /**
     * What the choices' panel says under the title: each group and where its people are ("Bows &
     * Blasters · Kim is level with you"), a session going on, and when a part not out yet opens. The
     * schedule itself is on the group's page.
     */
    fun panelLines(item: MediaItem, info: PartnersInfo?, standings: Map<String, KeepUp>, nowMs: Long = kotlin.time.Clock.System.now().toEpochMilliseconds()): List<Words> {
        val title = titleOf(item, standings)
        val groups = info?.on(title ?: "").orEmpty().filter { item.watchGroupId == null || it.id == item.watchGroupId }
        if (title == null || groups.isEmpty() || inviteFor(item, info) != null) return listOfNotNull(line(item, info, standings)?.long)
        val stands = groups.distinctBy { it.wholeId }.map { g ->
            val where = standings[title]?.let { WatchPartners.standing(item, it, setOf(g.id)) }?.long
            // Not named, it goes by its people, whom the standing names already.
            if (g.name.isBlank() && where != null) where else listOfNotNull(g.called, where).joined()
        }
        val live = info?.liveOn(item.watchGroupId)?.let { liveLine(it, item, null).long }
        val opens = PartLock.of(item, info, standings)?.takeIf { !it.together }?.let { l ->
            l.opens?.let { words("partners_panel_opens", shortLabel(item), it) } ?: words("partners_panel_opens_later", shortLabel(item))
        }
        val rest = item.onBreak?.takeIf { it.lasts(nowMs) }?.let { listOf(PlaylistBreaks.line(it, nowMs), PlaylistGuideWords.next(it.next)).joined() }
        return listOfNotNull(rest) + stands + listOfNotNull(live, opens)
    }

    /**
     * The standing on a card, only where it belongs: the Watching together row's cards (a group's
     * card, an invite, the start card). Elsewhere (library pages, other rows) a title watched with a
     * group carries just the people mark ([Viewing.withAGroup]), never "Level" or "Behind".
     */
    fun cardLine(item: MediaItem, info: PartnersInfo?, standings: Map<String, KeepUp>, inTogetherRow: Boolean, people: Boolean = true): Standing? =
        if (item.watchGroupId != null || ofPlaylist(item) || inTogetherRow && (isStart(item) || inviteFor(item, info) != null)) line(item, info, standings, people = people) else null

    /**
     * The line under a card: the start card's hint, an invite ("Sam invites you"), else where the
     * user stands in the shared show ([WatchPartners.standing]). A group's card begins with its next
     * Live Group Session, when that's within the week ([WatchParty.liveAt]), or the part its schedule
     * lets out ([release]). While a session is going on the card says that instead ([liveLine]).
     * [people] false: without where each of the group is, where the page says so beside their names ([TogetherTab.people]).
     */
    fun line(
        item: MediaItem, info: PartnersInfo?, standings: Map<String, KeepUp>,
        nowMs: Long = kotlin.time.Clock.System.now().toEpochMilliseconds(),
        people: Boolean = true,
    ): Standing? {
        val rest = item.onBreak?.takeIf { it.lasts(nowMs) }
        val stands = standingOf(item, info, standings).let { if (people || item.watchGroupId == null || ofPlaylist(item)) it else it?.copy(partners = Words.NONE) }
        info?.liveOn(item.watchGroupId)?.let { return liveLine(it, item, stands) }
        val st = stands ?: if (rest != null) Standing(Words.NONE, Words.NONE) else return null
        val party = sessionOn(item, info)
        val which = which(item, info, standings)
        val release = release(item, info, standings)
        val everyone = st.partners.takeIf { it != Words.NONE }
        val partners = if (rest != null) listOfNotNull(PlaylistBreaks.line(rest, nowMs), everyone).joined() else everyone
        fun scheduled(tag: Words, at: Words, bright: Boolean, vararg rest: Words?): Standing = listOfNotNull(*rest).let { under ->
            Standing(
                (listOf(at) + under).joined(), st.long, word = listOf(tag, at).joined(), partners = if (under.isEmpty()) Words.NONE else under.joined(),
                bright = bright, tag = tag,
            )
        }
        // Its time has come: what it plays is named where the card is of another part (the user is past it).
        party?.takeIf { it.ready(nowMs) }?.let { p ->
            val plays = p.partLabel?.takeIf { p.partId != item.id && it.isNotBlank() }?.let(Words::plain)
            return scheduled(WatchParty.WATCH_LIVE, p.waitsFor, true, words("partners_watch_live_set", p.clock), plays, release?.out, partners, which)
        }
        // The one to be there for comes first; a part that comes out before it is said under it.
        party?.liveAt(nowMs)?.let { return scheduled(WatchParty.WATCH_LIVE, it, true, release?.out, partners, which) }
        // On a break: that it is one and how long is left, what follows, then where everyone stands.
        if (rest != null) {
            val standing = listOfNotNull(st.word.takeIf { it != Words.NONE }, everyone)
            val now = PlaylistBreaks.line(rest, nowMs)
            val under = listOfNotNull(PlaylistGuideWords.next(rest.next), which).joined()
            val left = rest.endsAtMs?.let { PlaylistBreaks.left(it, nowMs) } ?: words("plbreak_waiting_for", WatchPartners.names(rest.waitingFor))
            return Standing(
                (listOf(left, under) + standing).joined(), listOf(listOf(now, under).joined(), st.long).filter { it != Words.NONE }.joined(words("words_space")),
                word = now, partners = under, tag = words("plbreak_name"), brief = now, stands = if (standing.isEmpty()) Words.NONE else standing.joined(),
            )
        }
        release?.let { return scheduled(it.name, it.at, false, partners, which).let { s -> if (it.waiting) s.copy(brief = it.at) else s } }
        if (which == null) return st
        return st.copy(short = listOf(st.short, which).joined(), partners = listOfNotNull(partners, which).joined())
    }

    /** A part a group's schedule lets out: what it's called ([name]), when to watch it ([at]) and, not out yet, "Episode out Thursday 7:00 PM" ([out]; [waiting], until [atMs] where that's known). */
    internal data class Release(val name: Words, val at: Words, val out: Words?, val waiting: Boolean = false, val atMs: Long? = null) {
        val label: Words get() = listOf(name, at).joined()
    }

    /**
     * What [item]'s group's schedule says of it: "New episode · Thursday 7:00 PM" while it isn't out, then
     * "New episode · Watch any time" ("Watch together" where the group plays it only together) until the
     * user has watched it with the group. Only the newest part is new: further back it's catching up.
     */
    internal fun release(item: MediaItem, info: PartnersInfo?, standings: Map<String, KeepUp>): Release? {
        val episode = item.isEpisode
        val name = if (episode) words("partners_new_episode") else words("partners_new_release")
        PartLock.of(item, info, standings)?.takeIf { !it.together }?.let { l ->
            // A date in its short form ("Tue, Nov 9, 2027"): these lines are narrow.
            val at = l.opens?.let { o -> o.copy(args = o.args.map { if (it is DayDate) it.copy(short = true) else it }) }
                ?: return Release(name, words("partners_new_later"), null, waiting = true, atMs = l.opensAtMs)
            return Release(name, at, if (episode) words("partners_episode_out", at) else words("partners_release_out", at), waiting = true, atMs = l.opensAtMs)
        }
        val g = info?.group(item.watchGroupId ?: return null) ?: return null
        val schedule = g.schedule?.takeIf { it.limits } ?: return null
        val k = standings[titleOf(item, standings) ?: return null] ?: return null
        val order = k.orderIn(g.id)
        val at = order.indexOf(item.id)
        if (at < 0 || item.id in k.mineIn(g.id)) return null
        val held = g.titles.mapNotNull { t -> t.lockedFromId?.let { order.indexOf(it) }?.takeIf { it >= 0 } }.minOrNull() ?: return null
        if (held - at !in 1..schedule.perRelease.coerceAtLeast(1)) return null
        return Release(name, if (g.locked && g.needsTogether(item.id, order)) PartLock.WATCH_TOGETHER else words("partners_watch_any_time"), null)
    }

    /** A group's page: "New episode · Thursday 7:00 PM" for its next part ([item], as its card plays it); null with nothing scheduled. */
    fun releaseLine(item: MediaItem, info: PartnersInfo?, standings: Map<String, KeepUp>): Words? = release(item, info, standings)?.label

    /**
     * A group's page: "Live now", else its next live session ("Watch live · Tonight 8:15 PM · S1:E4"); null with none, or tonight's over.
     * Unless each title has a session of its own, a group has one for all its titles: on the page of a title it doesn't play, the line names the one it does
     * ("Watch live · Tonight 8:15 PM · S1:E4 · from The Bear").
     */
    fun sessionLine(group: WatchGroup, info: PartnersInfo?, nowMs: Long): Words? {
        val separate = group.schedule?.party?.separate == true
        info?.live?.firstOrNull { it.live && it.channelId == null && GroupIds.same(it.runId, group.id) && (!separate || GroupIds.title(it.runId) == GroupIds.title(group.id)) }?.let { s ->
            return listOfNotNull(if (s.startsTogether) words("partners_live_starting") else words("partners_live_now"), s.partLabel?.takeIf { it.isNotBlank() }?.let(Words::plain), fromOther(group, info, s.runId)).joined()
        }
        val p = group.party ?: return null
        return if (p.started && nowMs >= p.startsAtMs) null else listOfNotNull(p.line(nowMs), fromOther(group, info, p.runId).takeIf { p.partLabel != null && !p.skipped }).joined()
    }

    /** "from The Bear" where a session of [group]'s people plays another of their titles ([runId]) than the one shown; else null. */
    private fun fromOther(group: WatchGroup, info: PartnersInfo?, runId: String?): Words? =
        runId?.takeIf { it != group.id }?.let { id -> info?.groups?.firstOrNull { it.id == id } }?.titles?.firstOrNull()?.let { words("partners_session_from", it.name) }

    /**
     * A group's card while its Live Group Session is going on: "Live now" ("Starting" while it can still
     * be started together), who is in it and which part it plays.
     */
    private fun liveLine(s: GroupWatchSession, item: MediaItem, stands: Standing?): Standing {
        val word = if (s.startsTogether) words("partners_live_starting") else words("partners_live_now")
        val others = s.others.map { it.name }
        val who = when {
            others.isEmpty() -> words("partners_live_you").takeIf { s.joined }
            s.startsTogether && !s.joined -> plural("partners_live_waiting", others.size, WatchPartners.names(others))
            else -> plural("partners_live_watching", others.size, WatchPartners.names(others))
        }
        // A film's part is its name, which the card has already.
        val part = s.partLabel?.takeIf { it.isNotBlank() && it != item.name }?.let(Words::plain)
        val rest = listOfNotNull(who, part)
        return Standing(
            short = rest.ifEmpty { listOf(word) }.joined(), long = listOfNotNull(listOf(word).plus(rest).joined(), stands?.long).joined(words("words_space")),
            word = word, partners = if (rest.isEmpty()) Words.NONE else rest.joined(), bright = true, tag = word, live = true,
        )
    }

    /** [row] with the cards whose Live Group Session is going on in front (the row's other cards as they were). */
    fun liveFirst(row: dev.raven.core.rows.MediaRow, info: PartnersInfo?): dev.raven.core.rows.MediaRow {
        if (row.key !in ROW_KEYS || info == null || info.live.isEmpty()) return row
        val (live, rest) = row.items.partition { info.liveOn(it.watchGroupId) != null }
        return if (live.isEmpty() || row.items.take(live.size) == live) row else row.copy(items = live + rest)
    }

    /** The Live Group Session [item]'s card (a group's) tells of: the group's next, on the card of the title it plays, where that's known. */
    internal fun sessionOn(item: MediaItem, info: PartnersInfo?): WatchParty? {
        val id = item.watchGroupId ?: return null
        val party = info?.group(id)?.party ?: return null
        return party.takeIf { p -> p.runId == null || p.runId == id || info.group(p.runId) == null }
    }

    /** The group of [item]'s card, its session's time having come with nobody having started it: pressing the card asks to; else null. */
    fun readyOn(item: MediaItem, info: PartnersInfo?, nowMs: Long = kotlin.time.Clock.System.now().toEpochMilliseconds()): WatchGroup? {
        val party = sessionOn(item, info)?.takeIf { it.ready(nowMs) } ?: return null
        return info?.group(item.watchGroupId)?.takeIf { info.liveOn(it.id) == null }?.copy(party = party)
    }

    /** Whether [item] is a playlist's card, which says so: the playlist's name and, on its broadcast schedule, what's due or when the next is ("Marvel · Due tonight"). */
    fun ofPlaylist(item: MediaItem): Boolean = item.playlistCard && (item.isRewatch || item.playlistName != null || item.onSchedule != null)

    /** What tells a group's card from its others: its broadcast schedule, or the title, where another of the group's titles holds the same part. */
    private fun which(item: MediaItem, info: PartnersInfo?, standings: Map<String, KeepUp>): Words? {
        val g = info?.group(item.watchGroupId ?: return null) ?: return null
        val title = g.titles.firstOrNull() ?: return null
        val several = g.allTitles.any { it.id != title.id && item.id in standings[it.id]?.order.orEmpty() }
        return when {
            several && g.besideOwnPace -> words("partners_on_broadcast", title.name)
            several -> Words.plain(title.name)
            g.besideOwnPace -> dev.raven.core.playlists.BroadcastWords.runSchedule
            else -> null
        }
    }

    private fun standingOf(item: MediaItem, info: PartnersInfo?, standings: Map<String, KeepUp>): Standing? {
        if (ofPlaylist(item)) {
            val says = listOfNotNull(if (item.isRewatch) words("rewatch_card") else item.playlistName?.let(Words::plain), item.onSchedule?.line, item.playlistPlace?.let { words("watchlist_place_of", it.at, it.of) })
            return Standing(says.joined(), says.joined(), word = says.first(), partners = says.getOrNull(1) ?: Words.NONE)
        }
        // On a watchlist: the user's own there, whatever groups the title is in.
        if (item.playlistCard && item.isListed) return null
        if (isStart(item)) return Standing(
            words("partners_start_short"), words("partners_start_long"), word = words("partners_start_word"), partners = words("partners_start_partners"),
        )
        inviteFor(item, info)?.let { r ->
            val asked = r.schedule?.takeIf { it.active }?.let { words("partners_invited_long_schedule", r.fromName, it.label) } ?: words("partners_invited_long", r.fromName)
            // Several titles are one invite and one card: it says how many, and which.
            val several = r.titles.size.takeIf { it > 1 }?.let { WatchPartners.count(it, "title") }
            val long = if (several == null) asked else listOf(words("partners_invited_long_several", r.fromName, r.titleNames), r.schedule?.takeIf { it.active }?.let { words("partners_invited_schedule", it.label) }).filterNotNull().joined(words("words_space"))
            return Standing(
                listOfNotNull(words("partners_invited_short", r.fromName), several).joined(), long,
                word = words("partners_invited_word"), partners = listOfNotNull(words("partners_invited_by", r.fromName), several).joined(),
            )
        }
        val title = titleOf(item, standings) ?: return null
        val k = standings[title] ?: return null
        // A group's card: where the user stands with that group; else with the group(s) this part would count for.
        val context = item.watchGroupId?.let { setOf(it) } ?: WatchPartners.contextFor(item, info, standings).groups.map { it.id }.toSet()
        val st = (if (context.isNotEmpty()) WatchPartners.standing(item, k, context) else null) ?: WatchPartners.standing(item, k) ?: return null
        // Held back by the group's schedule, or not watched by a Together group yet: that, in place of the user's word.
        PartLock.of(item, info, standings)?.let { l ->
            val why = if (l.together) words("partners_lock_together", l.group.label) else words("partners_lock_schedule", l.word, l.group.schedule?.label ?: Words.NONE)
            return Standing(listOf(l.word, st.partners).joined(), listOf(why, st.long).joined(words("words_space")), word = l.word, partners = st.partners)
        }
        // The standing is the whole title's: on one of its parts (a season's episodes on a details page)
        // it shows only on the part that's next with the group, else every episode read "Behind" alike.
        if (item.id != title && !k.single && item.id !in nextParts(k, context)) return null
        g@ for (g in info?.on(title).orEmpty().filter { item.watchGroupId == null || it.id == item.watchGroupId }) {
            val p = g.pending ?: continue@g
            if (!p.voted) return st.copy(long = words("partners_pending_long", p.fromName, p.proposed.label, st.long))
        }
        return st
    }

    /** The part that's next in [k] for each of [groupIds] (by each group's record), or the user's own next with none. */
    fun nextParts(k: KeepUp, groupIds: Set<String>): Set<String> =
        if (groupIds.isEmpty()) setOfNotNull(k.nextIn(null)) else groupIds.mapNotNull(k::nextIn).toSet()

    /** The group whose schedule hasn't let [item] out yet, if any; Together's question is [PartLock]'s. */
    fun lockOf(item: MediaItem, info: PartnersInfo?, standings: Map<String, KeepUp>): WatchGroup? =
        PartLock.of(item, info, standings)?.takeIf { !it.together }?.group

    /** What kind of title it is, for the picker ("Show", "Film"...). */
    fun kindLabel(item: MediaItem): Words? = when (item.kind) {
        ItemKind.SERIES -> words("partners_kind_show")
        ItemKind.MOVIE -> words("partners_kind_film")
        ItemKind.PLAYLIST -> words("partners_kind_playlist")
        ItemKind.BOX_SET -> words("partners_kind_collection")
        else -> null
    }

    /** [w], with "(with Tommy)" after it where the card belongs to several groups ([group] non-null). */
    fun tagged(w: Words, group: WatchGroup?): Words = group?.let { words("partners_choice_tagged", w, it.label) } ?: w

    /** What can be watched together: shows, films, playlists and collections. */
    val KINDS = listOf(ItemKind.SERIES, ItemKind.MOVIE, ItemKind.PLAYLIST, ItemKind.BOX_SET)

    /** "S1:E3" for an episode, else its name. */
    fun shortLabel(e: MediaItem) = if (e.kind == ItemKind.EPISODE) "S${e.seasonNumber ?: "?"}:E${e.indexNumber ?: "?"}" else e.name
}

/** Home's Watching together row: [invites] first, then one card per group and title ([TogetherCard]). */
data class TogetherCards(
    val invites: List<MediaItem> = emptyList(),
    val cards: List<TogetherCard> = emptyList(),
    /** Whether the server has watch groups at all: then the row always shows, with at least the start card. */
    val available: Boolean = true,
) {
    val isEmpty get() = invites.isEmpty() && cards.isEmpty()

    /**
     * The row's items: the invites, the cards, then the start card. On by default: with nothing
     * shared yet it's the start card alone, so watching with someone is always a card away (the
     * row is hidden like any other). Nothing without the Companion's watch groups.
     */
    val items: List<MediaItem> get() = if (!available) emptyList() else invites + cards.map { it.item } + TogetherRow.start
}
