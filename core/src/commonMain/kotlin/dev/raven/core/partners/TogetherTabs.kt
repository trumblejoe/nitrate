package dev.raven.core.partners

import dev.raven.core.model.MediaItem
import dev.raven.core.model.formatRuntime
import dev.raven.core.playlists.PlaylistBreaks
import dev.raven.core.rows.ContinueAndNext
import dev.raven.core.rows.MediaRow
import dev.raven.core.words.Words
import dev.raven.core.words.words
import dev.raven.core.writing.UserRef
import kotlin.time.Clock

/**
 * One of the Watching together row's groups, as its line of names has it: what it's called, the one
 * thing to know about it now ([status], [bright] when there's a time to be there for), who is in it
 * besides the user, and its cards. An invite is one too, before every group.
 */
data class TogetherTab(
    /** The whole group's id, or [TogetherTabs.INVITE] with the invite's. */
    val id: String,
    val name: Words,
    val status: Words,
    val bright: Boolean,
    val people: List<UserRef>,
    /** Its cards (`MediaItem.cardId`), the most pressing first. */
    val cards: List<String>,
    /** The group as its most pressing card has it (its progress in that card's title): what its page opens on; null: an invite. */
    val opens: String? = null,
    /** Waiting on the user this moment (an invite, a session live now): said even while another name is the one shown. */
    val urgent: Boolean = false,
)

/**
 * The Watching together row in two levels: a line of the user's groups, and the chosen one's cards
 * alone under it, so each group is a glance away however many titles they all have. With one group
 * (and no invite) there's nothing to choose between: no line, the row as it is.
 */
object TogetherTabs {
    const val INVITE = "invite:"

    /** How pressing a card is, most first: what puts the groups in order, and which of a group's cards speaks for it. */
    private enum class Need { INVITED, LIVE, TODAY, PART_WAY, NEXT, BEHIND, LATER, WAITING }

    private class Says(val need: Need, val status: Words, val bright: Boolean = false, val atMs: Long = 0)

    private val pressing = compareBy<Says>({ it.need }, { it.atMs })

    /**
     * [cards] with the most pressing first, whichever group each is of: live now, today's session, part
     * way, next, behind, what comes later (the soonest first), waiting on the others. Their progress is the group's by now.
     */
    fun inOrder(cards: TogetherCards, info: PartnersInfo, standings: Map<String, KeepUp>, nowMs: Long = Clock.System.now().toEpochMilliseconds()): TogetherCards =
        cards.copy(cards = cards.cards.map { it to says(it.item, info, standings, nowMs) }.sortedWith(compareBy(pressing) { it.second }).map { it.first })

    /** The groups [row]'s cards are of, the most pressing first; empty where there's nothing to choose between. */
    fun of(row: MediaRow, info: PartnersInfo?, standings: Map<String, KeepUp>, nowMs: Long = Clock.System.now().toEpochMilliseconds()): List<TogetherTab> {
        if (row.key !in TogetherRow.ROW_KEYS || info == null) return emptyList()
        val invites = row.items.filter { it.watchGroupId == null }.mapNotNull { item -> TogetherRow.inviteFor(item, info)?.let { it to item } }
            .groupBy({ it.first }, { it.second.cardId }).map { (r, cards) ->
                val named = r.groupName.isNotBlank()
                TogetherTab(
                    INVITE + r.id, Words.plain(if (named) r.groupName else r.fromName),
                    if (named) words("partners_tab_invited_by", r.fromName) else words("partners_tab_invited"), bright = true,
                    people = r.willSee.ifEmpty { listOf(r.fromName) }.map { UserRef(if (it == r.fromName) r.fromId else "", it) }, cards = cards, urgent = true,
                )
            }
        val groups = row.items.filter { it.watchGroupId != null }.groupBy { GroupIds.whole(it.watchGroupId!!) }.mapNotNull { (id, items) ->
            val group = info.wholeGroup(id) ?: return@mapNotNull null
            val said = items.map { it to says(it, info, standings, nowMs) }.sortedWith(compareBy(pressing) { it.second })
            val first = said.first().second
            Triple(group, first, TogetherTab(group.id, group.called, first.status, first.bright, group.others, said.map { it.first.cardId }, opens = said.first().first.watchGroupId, urgent = first.need == Need.LIVE))
        }.sortedWith(compareBy(pressing) { it.second })
        if (invites.size + groups.size < 2) return emptyList()
        // Two groups of the same people, neither named: each with its first title, or nothing would tell them apart.
        return invites + groups.map { (group, _, tab) ->
            if (groups.count { it.third.name == tab.name } < 2) tab else tab.copy(name = words("partners_on_title", tab.name, group.titles.first().name))
        }
    }

    /** The one of [tabs] shown: the [chosen] one while it's there, else the most pressing. */
    fun shown(tabs: List<TogetherTab>, chosen: String?): TogetherTab? = tabs.firstOrNull { it.id == chosen } ?: tabs.firstOrNull()

    /** Of the names not [shown], the one to mention beside it: the most pressing that's [TogetherTab.urgent]; null: none is. */
    fun elsewhere(tabs: List<TogetherTab>, shown: TogetherTab?): TogetherTab? = tabs.firstOrNull { it.urgent && it.id != shown?.id }

    /** [row] with only the shown group's cards ([of], [shown]) and the start card; as it is with nothing to choose between. */
    fun only(row: MediaRow, tabs: List<TogetherTab>, chosen: String?): MediaRow {
        if (row.key !in TogetherRow.ROW_KEYS) return row
        val tab = shown(tabs, chosen) ?: return row
        val byCard = row.items.associateBy { it.cardId }
        return row.copy(items = tab.cards.mapNotNull(byCard::get) + row.items.filter(TogetherRow::isStart))
    }

    /** What a group's card says of the group, in a word or two. */
    private fun says(item: MediaItem, info: PartnersInfo, standings: Map<String, KeepUp>, nowMs: Long): Says {
        val id = item.watchGroupId!!
        info.liveOn(id)?.let { return Says(Need.LIVE, if (it.startsTogether) words("partners_live_starting") else words("partners_live_now"), bright = true) }
        val session = TogetherRow.sessionOn(item, info)
        if (session?.ready(nowMs) == true) return Says(Need.LIVE, session.waitsFor, bright = true, atMs = session.startsAtMs)
        val at = session?.liveAt(nowMs)
        if (at != null && session.todayAt(nowMs)) return Says(Need.TODAY, at, bright = true, atMs = session.startsAtMs)
        if (ContinueAndNext.started(item)) {
            val left = item.runtimeMs?.let { it - item.user.positionMs }?.takeIf { it >= 60_000 }
            return Says(Need.PART_WAY, left?.let { words("partners_tab_left", formatRuntime(it)) } ?: ContinueAndNext.IN_PROGRESS)
        }
        if (at != null) return Says(Need.LATER, at, bright = true, atMs = session.startsAtMs)
        item.onBreak?.takeIf { it.lasts(nowMs) }?.let { return Says(if (it.endsAtMs == null) Need.WAITING else Need.LATER, PlaylistBreaks.line(it, nowMs), atMs = it.endsAtMs ?: 0) }
        val out = TogetherRow.release(item, info, standings)
        if (out?.waiting == true) return Says(Need.LATER, out.at, atMs = out.atMs ?: Long.MAX_VALUE)
        val title = TogetherRow.titleOf(item, standings)
        val k = standings[title] ?: return Says(Need.NEXT, out?.name ?: words("partners_tab_next"))
        // The title itself in place of a part: nothing of it is left for the user.
        if (item.id == title && !k.single) return Says(Need.WAITING, words("partners_tab_waiting"))
        return when (TogetherRow.turnIn(k, setOf(id))) {
            Turn.WAITING -> if (out != null) Says(Need.NEXT, out.name) else Says(Need.WAITING, words("partners_tab_waiting"))
            Turn.CATCH_UP -> Says(Need.BEHIND, words("partners_standing_behind"))
            Turn.YOURS -> Says(Need.NEXT, out?.name ?: words("partners_tab_next"))
        }
    }
}
