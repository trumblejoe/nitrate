package dev.nitrate.core.partners

import dev.nitrate.core.words.DayDate
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.words
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem

/** Whose move it is in a shared show: the user's, the user's to catch up, or the others'. */
enum class Turn { YOURS, CATCH_UP, WAITING }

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
    /** The groups on a break in it (a playlist's, core `PlaylistBreaks`): their card is the title itself until it's over. */
    val onBreak: Set<String> = emptySet(),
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
    data class Mark(val groupId: String, val itemIds: List<String>, val watched: Boolean, override val label: Words) : TogetherChoice

    /**
     * "Watching in the same room": [item] plays with the group's [present] members here, counting for
     * them too (who's here can be changed in the player).
     */
    data class InTheRoom(val groupId: String, val titleId: String, val item: MediaItem, val present: List<String>, override val label: Words = words("partners_choice_in_room")) : TogetherChoice

    /** Add a title to group [group] (any member may). */
    data class AddTitle(val group: WatchGroup, override val label: Words = words("partners_choice_add_title")) : TogetherChoice

    /** Remove title [titleId] from group [group] (any member may; a group keeps at least one; what was watched stays in the record). */
    data class RemoveTitle(val group: WatchGroup, val titleId: String, val name: String, override val label: Words = words("partners_choice_remove_title", name)) : TogetherChoice

    /** "Start a Group Watch Session": one for the group on [episode] (its members told at once, "Join"), then it plays (counting for the group). */
    data class WatchNow(val episode: MediaItem, val groupId: String, val userIds: List<String>, val names: Words) : TogetherChoice {
        override val label = words("partners_choice_watch_now", names)
    }

    /** "Ask to watch together": ask the group to start a Group Watch Session of [episode] (someone else hosts it), now or later. */
    data class AskToWatch(val episode: MediaItem, val groupId: String, val names: Words) : TogetherChoice {
        override val label = words("partners_choice_ask", names)

        /** What it plays, spoiler-safe: "S1:E4 of The Bear" (never an episode's name), or a film's title. */
        val what: Words get() = if (episode.kind == ItemKind.EPISODE) SessionWords.what(TogetherRow.shortLabel(episode), episode.seriesName.orEmpty()) else Words.plain(episode.name)
    }

    /** Invite someone else into group [groupId]. */
    data class Invite(val groupId: String, val names: Words) : TogetherChoice {
        override val label = words("partners_choice_invite", names)
    }

    /** Spoiler hiding for this show by the user's own progress only ([on]), or by the group's again (shows only). */
    data class OwnSpoilers(val seriesId: String, val on: Boolean) : TogetherChoice {
        override val label = if (on) words("partners_choice_own_spoilers") else words("partners_choice_group_spoilers")
    }

    /** Opens the title's details; from a group's card, carrying that group ([groupId]) so plays there count for it. */
    data class OpenShow(val seriesId: String, override val label: Words = words("partners_choice_open_show"), val groupId: String? = null) : TogetherChoice

    /** Opens group [groupId]'s page on its title [titleId] (from Home's Watching together row). */
    data class GroupPage(val groupId: String, val titleId: String, override val label: Words) : TogetherChoice

    /** Leave group [group] (asked to confirm first). */
    data class Leave(val group: WatchGroup) : TogetherChoice { override val label = words("partners_choice_leave", group.label) }

    /** A yes or no to the group's waiting schedule change. */
    data class Vote(val groupId: String, val changeId: String, val yes: Boolean, val proposed: GroupSchedule, val from: String) : TogetherChoice {
        override val label = if (yes) words("partners_choice_agree", from, proposed.label) else words("partners_choice_keep")
    }

    /**
     * The group's next Group Watch Session: "Tonight's Group Watch Session: 8:15 · S1:E4 · Postpone… · Not tonight".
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
 * part of it by that group's record, else the title while waiting on the others): part way first
 * ([begunFirst]), then by whose turn it is (the user's, catching up, waiting on the others), then a
 * card to start watching with someone.
 */
object TogetherRow {
    /** The row's key, kept from when it was "Up next together": display settings are saved against it. */
    const val KEY = "home/up_next_together"
    val TITLE = words("row_watching_together")
    const val START_ID = "nitrate-together-start"

    /** The last card: picks a title and people. Not a server item (no art; the card shows its name). */
    /** Named where screens show it ([Spoilers.safe]: [START_NAME], [START_ABOUT]). */
    val start = MediaItem(START_ID, "", ItemKind.OTHER)

    /** The start card's name and description. */
    val START_NAME = dev.nitrate.core.words.words("together_start_name")
    val START_ABOUT = dev.nitrate.core.words.words("together_start_about")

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
            val next = show.series?.takeIf { g in show.onBreak } ?: nextOf(show, g) ?: show.series?.takeIf { turn == Turn.WAITING }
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

    /** [cards] with what's part way with a group first, as in the user's own row; what waits on the others stays last. Their progress is the group's by now. */
    fun begunFirst(cards: TogetherCards): TogetherCards =
        cards.copy(cards = cards.cards.sortedBy { c -> if (c.turn == Turn.WAITING) 2 else if (dev.nitrate.core.rows.ContinueAndNext.started(c.item)) 0 else 1 })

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
     * What holding OK on [item] (or "Watch group…" on its details page) offers, per group: an
     * invite's Accept/Decline; for a shared title, a waiting schedule change's vote and the Group
     * Watch Session first, then for its part (the item itself, else the user's next part with that
     * group): mark it watched or unwatched for this group (with "Mark everything up to here
     * watched" when earlier parts aren't in the record yet), catching up to whoever's ahead, Watch
     * now together ([canWatchNow]: the server has Group Watch Sessions), Watching in the same room, invite
     * someone, add a title or remove this one (its schedule is changed on the group's page only),
     * spoilers by the user's own progress (shows in a Together group; [ownSpoilers]: the shows
     * that already do), open it, start something new, leave. A group's card
     * ([MediaItem.watchGroupId]) offers its group's only; with several groups each choice names its group.
     */
    fun choices(
        item: MediaItem,
        info: PartnersInfo?,
        standings: Map<String, KeepUp>,
        episodes: List<MediaItem>,
        canWatchNow: Boolean,
        ownSpoilers: Set<String>,
        /** Now, for the Group Watch Session's "Tonight's Group Watch Session: 8:15". */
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
        // Changes to a group's schedule waiting for the user's vote come first, then each group's Group Watch Session.
        people.forEach { g ->
            val p = g.pending ?: return@forEach
            if (!p.voted) {
                out += TogetherChoice.Vote(g.id, p.id, yes = true, proposed = p.proposed, from = p.fromName)
                out += TogetherChoice.Vote(g.id, p.id, yes = false, proposed = p.proposed, from = p.fromName)
            }
        }
        people.forEach { g -> g.party?.let { out += TogetherChoice.Party(g, it, nowMs) } }
        if (groupPages) groups.forEach { g -> out += TogetherChoice.GroupPage(g.id, series, tag(words("partners_choice_group_page"), g)) }
        // The part each group's choices are about: the item itself, else the user's next part with that group.
        fun partOf(g: WatchGroup): MediaItem? = when {
            keepUp == null -> item.takeIf { it.isPlayable }
            item.id in keepUp.order -> ordered.firstOrNull { it.id == item.id } ?: item
            else -> keepUp.nextIn(g.id)?.let { id -> ordered.firstOrNull { it.id == id } }
        }
        // Where the user stands isn't known yet: the part itself can still be marked for the group.
        if (keepUp == null) groups.forEach { g ->
            val part = partOf(g) ?: return@forEach
            out += TogetherChoice.Mark(g.id, listOf(part.id), watched = true, words("partners_choice_mark_watched", shortLabel(part), whose(g)))
        }
        if (keepUp != null) groups.forEach { g ->
            val part = partOf(g) ?: return@forEach
            val mine = keepUp.mineIn(g.id)
            val what = shortLabel(part)
            if (part.id in mine) out += TogetherChoice.Mark(g.id, listOf(part.id), watched = false, words("partners_choice_mark_unwatched", what, whose(g)))
            else {
                out += TogetherChoice.Mark(g.id, listOf(part.id), watched = true, words("partners_choice_mark_watched", what, whose(g)))
                val order = keepUp.orderIn(g.id)
                val upTo = order.indexOf(part.id).takeIf { it >= 0 }?.let { at -> order.take(at + 1).filter { it !in mine } }.orEmpty()
                if (upTo.size > 1) out += TogetherChoice.Mark(g.id, upTo, watched = true, tag(words("partners_choice_mark_up_to", WatchPartners.count(upTo.size, keepUp.noun)), g))
            }
        }
        if (keepUp != null) {
            // Each partner against the user's place in their group (its own record).
            keepUp.progress.filter { it.groupId in ids }.distinctBy { it.userId }
                .map { p -> p to keepUp.orderIn(p.groupId).filter { it in p.watched && it !in keepUp.mineIn(p.groupId) } }
                .filter { it.second.isNotEmpty() }
                .sortedByDescending { it.second.size }
                .forEach { (p, ids) -> out += TogetherChoice.CatchUp(p.userName, ids, keepUp.noun, p.groupId.takeIf { it in keepUp.own }) }
        }
        groups.forEach { g ->
            val part = partOf(g)?.takeIf { it.isPlayable } ?: return@forEach
            if (canWatchNow) out += TogetherChoice.WatchNow(part, g.id, g.others.map { it.id }, g.label)
            if (canWatchNow && canAsk) out += TogetherChoice.AskToWatch(part, g.id, g.label)
            out += TogetherChoice.InTheRoom(g.id, series, part, g.others.map { it.id }, tag(words("partners_choice_in_room"), g))
        }
        people.forEach { g -> out += TogetherChoice.Invite(g.id, g.label) }
        groups.forEach { g ->
            if (g in people) out += TogetherChoice.AddTitle(g, tag(words("partners_choice_add_title"), g))
            if (g.allTitles.size > 1) g.titles.firstOrNull { it.id == series }?.let { t -> out += TogetherChoice.RemoveTitle(g, t.id, t.name, tag(words("partners_choice_remove_title", t.name), g)) }
        }
        if (isShow && groups.any { it.together }) out += TogetherChoice.OwnSpoilers(series, on = series !in ownSpoilers)
        out += TogetherChoice.OpenShow(series, if (isShow) words("partners_choice_open_show") else words("partners_choice_open_it"), item.watchGroupId)
        out += TogetherChoice.Start
        people.forEach { g -> out += TogetherChoice.Leave(g) }
        return out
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
     * Group Watch Session, when that's within the week ([WatchParty.liveAt]), or the part its schedule
     * lets out ([release]). While a session is going on the card says that instead ([liveLine]).
     * [people] false: without where each of the group is, where the page says so beside their names ([TogetherTab.people]).
     */
    fun line(
        item: MediaItem, info: PartnersInfo?, standings: Map<String, KeepUp>,
        nowMs: Long = kotlin.time.Clock.System.now().toEpochMilliseconds(),
        people: Boolean = true,
    ): Standing? {
        val stands = standingOf(item, info, standings).let { if (people || item.watchGroupId == null || ofPlaylist(item)) it else it?.copy(partners = Words.NONE) }
        info?.liveOn(item.watchGroupId)?.let { return liveLine(it, item, stands) }
        val st = stands ?: return null
        val party = sessionOn(item, info)
        val missed = party?.missed(nowMs)
        val which = which(item, info, standings)
        val release = release(item, info, standings)
        val partners = st.partners.takeIf { it != Words.NONE }
        fun scheduled(tag: Words, at: Words, bright: Boolean, vararg rest: Words?): Standing = listOfNotNull(*rest).let { under ->
            Standing(
                (listOf(at) + under).joined(), st.long, word = listOf(tag, at).joined(), partners = if (under.isEmpty()) Words.NONE else under.joined(),
                bright = bright, tag = tag,
            )
        }
        // The one to be there for comes first; a part that comes out before it is said under it.
        party?.liveAt(nowMs)?.let { return scheduled(WatchParty.WATCH_LIVE, it, true, release?.out, partners, which) }
        release?.let { return scheduled(it.name, it.at, false, missed, partners, which).let { s -> if (it.waiting) s.copy(brief = it.at) else s } }
        if (missed == null && which == null) return st
        return st.copy(short = listOfNotNull(missed, st.short, which).joined(), partners = listOfNotNull(missed, partners, which).joined())
    }

    /** A part a group's schedule lets out: what it's called ([name]), when to watch it ([at]) and, not out yet, "Episode out Thursday 7:00 PM" ([out]; [waiting]). */
    internal data class Release(val name: Words, val at: Words, val out: Words?, val waiting: Boolean = false) {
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
                ?: return Release(name, words("partners_new_later"), null, waiting = true)
            return Release(name, at, if (episode) words("partners_episode_out", at) else words("partners_release_out", at), waiting = true)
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
     * A group's card while its Group Watch Session is going on: "Live now" ("Starting" while it can still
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

    /** [row] with the cards whose Group Watch Session is going on in front (the row's other cards as they were). */
    fun liveFirst(row: dev.nitrate.core.rows.MediaRow, info: PartnersInfo?): dev.nitrate.core.rows.MediaRow {
        if (row.key !in ROW_KEYS || info == null || info.live.isEmpty()) return row
        val (live, rest) = row.items.partition { info.liveOn(it.watchGroupId) != null }
        return if (live.isEmpty() || row.items.take(live.size) == live) row else row.copy(items = live + rest)
    }

    /** The Group Watch Session [item]'s card (a group's) tells of: the group's next, on the card of the title it plays, where that's known. */
    internal fun sessionOn(item: MediaItem, info: PartnersInfo?): WatchParty? {
        val id = item.watchGroupId ?: return null
        val party = info?.group(id)?.party ?: return null
        return party.takeIf { p -> p.runId == null || p.runId == id || info.group(p.runId) == null }
    }

    /** Whether [item] is a playlist's card, which says so: the playlist's name and, on its broadcast schedule, what's due or when the next is ("Marvel · Due tonight"). */
    fun ofPlaylist(item: MediaItem): Boolean = item.playlistCard && (item.playlistName != null || item.onSchedule != null)

    /** What tells a group's card from its others: its broadcast schedule, or the title, where another of the group's titles holds the same part. */
    private fun which(item: MediaItem, info: PartnersInfo?, standings: Map<String, KeepUp>): Words? {
        val g = info?.group(item.watchGroupId ?: return null) ?: return null
        val title = g.titles.firstOrNull() ?: return null
        val several = g.allTitles.any { it.id != title.id && item.id in standings[it.id]?.order.orEmpty() }
        return when {
            several && g.besideOwnPace -> words("partners_on_broadcast", title.name)
            several -> Words.plain(title.name)
            g.besideOwnPace -> dev.nitrate.core.playlists.BroadcastWords.runSchedule
            else -> null
        }
    }

    private fun standingOf(item: MediaItem, info: PartnersInfo?, standings: Map<String, KeepUp>): Standing? {
        if (ofPlaylist(item)) {
            val says = listOfNotNull(item.playlistName?.let(Words::plain), item.onSchedule?.line)
            return Standing(says.joined(), says.joined(), word = says.first(), partners = says.getOrNull(1) ?: Words.NONE)
        }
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
