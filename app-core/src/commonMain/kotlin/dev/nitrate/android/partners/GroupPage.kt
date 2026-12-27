package dev.nitrate.android.partners

import dev.nitrate.android.AppContainer
import dev.nitrate.core.companion.ChatKind
import dev.nitrate.core.companion.Conversations
import dev.nitrate.core.companion.GroupConversation
import dev.nitrate.core.companion.Notes
import dev.nitrate.core.companion.ShownConversation
import dev.nitrate.core.companion.TimelineNote
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.partners.GroupMarks
import dev.nitrate.core.partners.KeepUp
import dev.nitrate.core.partners.PartnerProgress
import dev.nitrate.core.partners.TogetherRow
import dev.nitrate.core.partners.GroupIds
import dev.nitrate.core.partners.WatchGroup
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.WordsException
import dev.nitrate.core.words.words
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Where one person in a watch group is in one of its titles, for the group's page. */
data class MemberPlace(
    /** Null for the user. */
    val userId: String?,
    val name: String,
    /** The last part they watched with the group (null: none yet). */
    val last: MediaItem?,
    /** Its index in the title's parts (-1: none yet). */
    val index: Int,
)

/** What a watch group's page shows for one of its titles. */
data class GroupPageState(
    /** The group, with its progress in the title shown. */
    val group: WatchGroup? = null,
    /** The group once for each of its titles (twice for one watched both at its own pace and on its broadcast schedule), to choose from. */
    val each: List<WatchGroup> = emptyList(),
    /** The whole group with all its titles: its people, schedule and invites. */
    val whole: WatchGroup? = null,
    /** The title shown (one of the group's titles). */
    val titleId: String? = null,
    val title: MediaItem? = null,
    /** The title's parts in order, as the user has them. */
    val parts: List<MediaItem> = emptyList(),
    /** The group's next part for the user, by the group's record (what Play plays); null: all watched. */
    val next: MediaItem? = null,
    /** The parts the user has watched with the group (its own record). */
    val seen: Set<String> = emptySet(),
    /** Everyone's place in the title, the user last. */
    val places: List<MemberPlace> = emptyList(),
    /** The conversation as the user may see it now (null: not loaded, or the server has none). */
    val shown: ShownConversation? = null,
    val conversation: GroupConversation? = null,
    /** The server keeps group conversations (Companion `groupconversation`). */
    val chatOn: Boolean = false,
    val loading: Boolean = true,
    /** Why the title can't be opened or watched here (null: it can). */
    val problem: Words? = null,
    /** The group's titles as their covers need them, by id ([groupCovers]). */
    val covers: Map<String, MediaItem> = emptyMap(),
)

/**
 * Titles by id with what their covers need: a group knows only a title's id and name, and the server
 * gives a picture's address only with the title's own image tag. One request; one the user can't open is left out.
 */
suspend fun groupCovers(server: dev.nitrate.core.MediaServer, ids: List<String>): Map<String, MediaItem> =
    if (ids.isEmpty()) emptyMap() else runCatching { server.cardsFor(ids.distinct()) }.getOrDefault(emptyList()).associateBy { it.id }

/**
 * A watch group's page (both apps): the group's title, its parts, everyone's place in it and the
 * group's conversation on it, shown by the spoiler rule ([Conversations.shown]). Polls the
 * conversation while [follow] runs; marks what's shown read when the page shows it ([markRead]).
 */
class GroupPage(private val container: AppContainer, private val groupId: String, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(GroupPageState())
    val state: StateFlow<GroupPageState> = _state

    private var titleId: String? = null
    // Each title as it last showed: going back to one shows it at once while it's read again.
    private val had = mutableMapOf<String, GroupPageState>()
    private var job: Job? = null

    /** Shows [title] (one of the group's titles, or the id of one of [GroupPageState.each]; null: the one the page was opened for, else its first) and keeps the conversation fresh until [stop]. */
    fun follow(title: String? = null) {
        job?.cancel()
        job = scope.launch {
            // What the group agrees and chooses meanwhile (its next session's title, a postponement) shows at once.
            launch { container.partners.collect { info -> info?.let(::groupsNow) } }
            load(title)
            while (isActive) {
                delay(POLL_MS)
                if (_state.value.problem != null) load(title) else refreshConversation()
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    private fun groupsNow(info: dev.nitrate.core.partners.PartnersInfo) {
        val s = _state.value
        val each = info.each(GroupIds.whole(groupId))
        // A title added or removed changes the ids: the same title, under the one it has now.
        val group = each.firstOrNull { it.id == s.group?.id } ?: each.firstOrNull { of -> s.titleId?.let(of::holds) == true } ?: return
        _state.value = s.copy(group = group, each = each, whole = info.wholeGroup(groupId))
    }

    /** Whether the group's next session can play the title shown instead of the one it would ([dev.nitrate.core.partners.SessionTitles]). */
    fun canPlayInSession(s: GroupPageState, nowMs: Long): Boolean =
        s.group != null && container.sessionTitles() && dev.nitrate.core.partners.SessionTitles.canChoose(s.group, s.next != null, container.partners.value, nowMs)

    /** "Play this in the live session": chosen for the whole group at once; what to say of it. */
    suspend fun playInSession(): String? = _state.value.group?.let { container.parties.playTitle(it) }

    /** What the page follows once title [removed] (its group's id) has left: another of the group's, by the ids they have now. */
    fun afterRemoving(removed: String): String? = container.partners.value?.each(GroupIds.whole(groupId))?.firstOrNull { it.id != removed }?.id

    private suspend fun load(title: String?) {
        val whole = GroupIds.whole(groupId)
        val each = (container.partners.value?.each(whole)?.ifEmpty { null } ?: run { container.refreshPartners(); container.partners.value?.each(whole) }).orEmpty()
        val group = each.firstOrNull { it.id == title } ?: each.filter { title == null || it.holds(title) }.ifEmpty { each }.let { of -> of.firstOrNull { it.id == groupId } ?: of.firstOrNull() }
        val id = group?.titles?.firstOrNull()?.id
        titleId = id
        val before = _state.value
        before.group?.let { had[it.id] = before }
        val known = group?.let { had[it.id] }
        // Whether there's a conversation at all is the server's, the same for every title: its place stays while the title's own is read.
        _state.value = (known ?: GroupPageState(titleId = id, title = id?.let(before.covers::get), loading = group != null && id != null, chatOn = before.chatOn))
            .copy(group = group, each = each, whole = container.partners.value?.wholeGroup(groupId), covers = before.covers)
        if (group == null || id == null) return
        val server = container.server
        val asked = runCatching { server.getItem(id) }.onFailure { if (it is CancellationException) throw it }
        val item = asked.getOrNull()
        val keepUp = container.groupStandings.value[id] ?: runCatching { server.groupStandings()[id] }.getOrNull()
        val read = runCatching {
            asked.getOrThrow()
            when {
                item?.kind == ItemKind.SERIES -> server.allEpisodes(id)
                item?.kind == ItemKind.PLAYLIST && group.titles.none { it.id == id && it.order != null } -> server.titleItems(id)
                keepUp != null && keepUp.order.isNotEmpty() -> server.cardsFor(keepUp.orderIn(group.id))
                else -> server.titleItems(id)
            }
        }.onFailure { if (it is CancellationException) throw it }
        // Never the title itself in place of parts that couldn't be read: a playlist can't be played as a film.
        val parts = read.getOrDefault(emptyList())
        _state.value = _state.value.copy(
            title = item ?: _state.value.title, parts = parts, next = nextOf(group, parts, keepUp), seen = seenOf(group, parts, keepUp),
            places = if (read.isSuccess) placesOf(group, parts, keepUp) else emptyList(), loading = false,
            problem = read.exceptionOrNull()?.let { e ->
                val name = group.titles.first().name
                if (e is dev.nitrate.core.ItemUnavailable) words("partners_title_unavailable", name) else words("partners_title_failed", name)
            },
        )
        val ids = each.mapNotNull { it.titles.firstOrNull()?.id }
        if (ids.any { it !in _state.value.covers }) {
            val covers = groupCovers(server, ids)
            _state.value = _state.value.copy(covers = covers)
        }
        refreshConversation()
    }

    private fun seenOf(group: WatchGroup, parts: List<MediaItem>, keepUp: KeepUp?): Set<String> =
        keepUp?.mineIn(group.id) ?: group.ownRecord ?: parts.filter { it.user.played }.map { it.id }.toSet()

    private fun nextOf(group: WatchGroup, parts: List<MediaItem>, keepUp: KeepUp?): MediaItem? {
        val seen = seenOf(group, parts, keepUp)
        return parts.firstOrNull { it.id !in seen }
    }

    private fun placesOf(group: WatchGroup, parts: List<MediaItem>, keepUp: KeepUp?): List<MemberPlace> {
        val index = parts.withIndex().associate { it.value.id to it.index }
        fun lastOf(watched: Set<String>): Int = watched.mapNotNull { index[it] }.maxOrNull() ?: -1
        val others = keepUp?.progress.orEmpty().filter { it.groupId == group.id }
        val theirs = group.others.map { who ->
            val p: PartnerProgress? = others.firstOrNull { it.userId == who.id }
            val i = p?.let { lastOf(it.watched) } ?: -1
            MemberPlace(who.id, who.name, parts.getOrNull(i), i)
        }
        val mine = lastOf(keepUp?.mineIn(group.id) ?: group.ownRecord ?: emptySet())
        return theirs + MemberPlace(null, "", parts.getOrNull(mine), mine)
    }

    /** Reads the conversation again (after sending, and every [POLL_MS] while followed). */
    suspend fun refreshConversation() {
        val s = _state.value
        val group = s.group ?: return
        val id = titleId ?: return
        val conversation = runCatching { container.server.groupConversation(groupId, id) }.getOrNull()
        // Another title was chosen meanwhile: this answer isn't its.
        if (_state.value.group?.id != group.id) return
        _state.value = _state.value.copy(conversation = conversation, shown = conversation?.let { shownOf(group, id, s, it) }, chatOn = conversation != null)
    }

    private fun shownOf(group: WatchGroup, titleId: String, s: GroupPageState, conversation: GroupConversation): ShownConversation {
        val byId = s.parts.associateBy { it.id }
        return Conversations.shown(
            conversation, titleId, container.server.userId, episodic = s.title?.kind == ItemKind.SERIES,
            // Watched with the group (its record), or as far as the user has watched it themself.
            upTo = { id ->
                byId[id]?.let { if (it.id in s.seen) Long.MAX_VALUE else maxOf(Notes.listableUpTo(it), Notes.listableUpTo(GroupMarks.asGroupSees(group, it))) }
            },
        ) { id -> byId[id]?.let { TogetherRow.shortLabel(it) } }
    }

    /** Writes a message between parts into the group's conversation ([replyTo]: the message it answers); the refusal to show, or null. */
    suspend fun send(text: String, replyTo: TimelineNote? = null, kind: ChatKind = ChatKind.TEXT): Words? {
        val id = titleId ?: return null
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        return runCatching { container.server.writeToGroup(groupId, id, kind, trimmed, replyTo) }.fold(
            onSuccess = { refreshConversation(); null },
            onFailure = { e -> (e as? WordsException)?.words ?: words("chat_not_accepted") },
        )
    }

    /** Leaves ([on]) or takes back the user's [emoji] on [note]; the refusal to show, or null. */
    suspend fun react(note: TimelineNote, emoji: String, on: Boolean): Words? =
        runCatching { container.server.react(note, emoji, on) }.fold(
            onSuccess = { refreshConversation(); null },
            onFailure = { e -> (e as? WordsException)?.words ?: words("chat_not_accepted") },
        )

    /** The server keeps reactions and replies on messages (Companion `notereactions`, `notereplies`). */
    val reactionsOn: Boolean get() = container.companionOffers("notereactions")
    val repliesOn: Boolean get() = container.companionOffers("notereplies")

    /** The user has seen what's shown: the server notes it (the "new" counts go). */
    fun markRead() {
        val id = titleId ?: return
        val newest = _state.value.shown?.newestMs ?: return
        if (newest <= (_state.value.conversation?.readUpToMs ?: 0)) return
        scope.launch {
            container.server.markConversationRead(groupId, id, newest)
            _state.value = _state.value.let { s -> s.copy(conversation = s.conversation?.copy(readUpToMs = newest), shown = s.shown?.copy(newCount = 0)) }
        }
    }

    companion object {
        /** How often an open group page reads its conversation again. */
        const val POLL_MS = 20_000L
    }
}
