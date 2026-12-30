package dev.raven.core.partners

import dev.raven.core.playlists.BroadcastWords
import dev.raven.core.words.Words
import dev.raven.core.words.words
import dev.raven.core.model.MediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** "Watching in the same room": the members of group [groupId] watching here with the user ([present], user ids). */
data class SameRoom(val groupId: String, val present: List<String>)

/**
 * What the player's "With…" chip says about a playback: who it counts with ([context], from
 * [WatchPartners.contextFor]), the user's [groups] on the title (what "Counts for" offers), the
 * others in this device's Live Group Session ([session], names; [inSession] even before anyone
 * joins; [startedByMe] when the user started it) and who's in the room ([room]).
 */
data class WithChip(
    val context: PlayContext,
    val groups: List<WatchGroup>,
    val inSession: Boolean = false,
    val session: List<String> = emptyList(),
    val room: SameRoom? = null,
    val startedByMe: Boolean = false,
    /** The watchlist it's played from, by name (it counts there alone); null: none, or a group's after all. */
    val list: String? = null,
) {
    /** Shown only for a title shared with a group, played from a watchlist, or while in a Live Group Session. */
    val shown: Boolean get() = groups.isNotEmpty() || inSession || list != null

    /** The group "Counts for" has chosen now (null: just the user). */
    val group: WatchGroup? get() = context.groups.firstOrNull()

    /** The names of who's in the room besides the user (by the room's group's members). */
    val roomNames: List<String> get() {
        val r = room ?: return emptyList()
        val members = groups.firstOrNull { GroupIds.same(it.id, r.groupId) }?.others.orEmpty()
        return r.present.mapNotNull { id -> members.firstOrNull { it.id == id }?.name }
    }

    /**
     * The group panel's top line, what this play is for (chosen before it started, locked while it
     * plays): "In a Live Group Session with Tommy, Suzy", "In the room with Tommy", "Group · Tommy &
     * Suzy", "Individual".
     */
    val label: Words get() = when {
        inSession -> if (session.isEmpty()) words("partners_chip_session_waiting") else words("partners_chip_session_with", and(session))
        roomNames.isNotEmpty() -> words("partners_chip_room_with", and(roomNames))
        isList -> Words.plain(list!!)
        context.justMe -> Viewing.INDIVIDUAL
        context.groups.singleOrNull()?.name?.isNotBlank() == true -> Viewing.group(context.groups.single())
        else -> words("partners_viewing_group_named", and(context.groups.flatMap { g -> g.others.map { it.name } }.distinct()))
    }

    /**
     * The player's group button, the viewing label (it opens the group panel): the group's name
     * ("Tommy & Suzy", drawn with the people mark), "Individual" (with the check), "Tommy · in the
     * room", or "Live Group Session · Tommy, Suzy".
     */
    val button: Words get() = when {
        inSession -> if (session.isEmpty()) words("partners_chip_session") else words("partners_chip_session_named", and(session))
        roomNames.isNotEmpty() -> words("partners_chip_in_room", and(roomNames))
        else -> group?.let { nameOf(it) } ?: list?.let { Words.plain(it) } ?: Viewing.INDIVIDUAL
    }

    /** Whether the pill is one of the user's watchlists. */
    val isList: Boolean get() = !isGroup && list != null

    /** Whether the pill is Group (the people mark) rather than Individual (the check). */
    val isGroup: Boolean get() = inSession || roomNames.isNotEmpty() || group != null

    /** Initials for the button's avatars: the people of the group it counts for, or in the session (at most three). */
    val initials: List<String> get() = when {
        inSession -> session
        roomNames.isNotEmpty() -> roomNames
        else -> group?.others?.map { it.name }.orEmpty()
    }.take(3).map { it.trim().take(1).uppercase() }.filter { it.isNotEmpty() }

    /** Who's here, for the panel: "You, Tommy and Suzy, in a Live Group Session", "You and Tommy, in the room", "Watching on your own". */
    val who: Words get() = when {
        inSession && session.isNotEmpty() -> words("partners_who_session", WatchPartners.names(session))
        inSession -> words("partners_who_session_alone")
        roomNames.isNotEmpty() -> words("partners_who_room", WatchPartners.names(roomNames))
        else -> words("partners_who_alone")
    }

    companion object {
        /**
         * Whose chat the player's chat line names: the play's group ("Will"), a live session's
         * ([chatTitle]), else "Individual" (the viewer's own thread; never a group's name when the
         * play is Individual).
         */
        fun chatWho(chip: WithChip?, chatTitle: String?): Words =
            chip?.group?.let { nameOf(it) } ?: chatTitle?.takeIf { chip == null || chip.isGroup }?.let { Words.plain(it) } ?: Viewing.INDIVIDUAL

        /** A group's line in "Counts for": its name ("Sunday Night Movies"), else its people ("Tommy & Suzy"); "Tommy (broadcast schedule)" where they watch the title at their own pace too. */
        fun nameOf(g: WatchGroup): Words =
            (if (g.name.isNotBlank()) Words.plain(g.name) else if (g.others.isEmpty()) Words.plain(g.seriesName) else and(g.others.map { it.name })).let { if (g.besideOwnPace) words("partners_on_broadcast", it) else it }

        /** "you and Tommy", "you, Tommy & Suzy", "you, Tommy, Suzy, Kim & 2 more" (who a playback counts for). */
        fun youAnd(names: List<String>): Words = when {
            names.isEmpty() -> words("partners_you")
            names.size == 1 -> words("partners_you_and_one", names[0])
            else -> words("partners_you_and_many", and(names))
        }

        /** "Tommy", "Tommy & Suzy", "Tommy, Suzy & Kim", "Tommy, Suzy, Kim & 2 more". */
        fun and(names: List<String>): Words = when {
            names.isEmpty() -> Words.NONE
            names.size == 1 -> Words.plain(names[0])
            names.size == 2 -> words("partners_amp_two", names[0], names[1])
            names.size == 3 -> words("partners_amp_three", names[0], names[1], names[2])
            else -> words("partners_amp_more", names[0], names[1], names[2], names.size - 3)
        }

        /**
         * The chip for [item]: its context ([WatchPartners.contextFor] with [with] and the
         * session's names), and this device's Live Group Session [session] (who's in it by name,
         * the user left out). Null for a title the user shares with no group, outside a session.
         */
        fun of(
            item: MediaItem?,
            info: PartnersInfo?,
            standings: Map<String, KeepUp>,
            session: GroupWatchSession?,
            selfName: String?,
            with: WatchingWith? = null,
            room: SameRoom? = null,
            /** Where the playback started (a group's card, "for myself"). */
            origin: PlayOrigin = PlayOrigin.Elsewhere,
            /** The watchlist it's played from, by name. */
            list: String? = null,
        ): WithChip? {
            if (item == null) return null
            val inIt = session?.takeIf { it.live && it.itemId == item.id }
            val others = inIt?.others.orEmpty().map { it.name }.filter { !it.equals(selfName, ignoreCase = true) }.distinct()
            val context = WatchPartners.contextFor(item, info, standings, others, with, origin, liveGroup = inIt?.runId)
            val groups = context.titleId?.let { info?.on(it) }.orEmpty()
            val chip = WithChip(
                context, groups, inSession = inIt != null, session = others,
                room = room?.takeIf { r -> groups.any { GroupIds.same(it.id, r.groupId) } && r.present.isNotEmpty() }, startedByMe = inIt?.startedByMe == true, list = list,
            )
            return chip.takeIf { it.shown }
        }
    }
}

/**
 * A playback that counted for a group from its card finished and is also the user's immediate next
 * part in other groups: "Also count it for Suzy, where it's next too?" ([question]), answered
 * "Just this group" or "All groups where it's next" ([CHOICES]). It already counted for the card's
 * group; "All" adds it to [counting]'s [Counting.alsoNext] ([itemIds]: several parts asked about at once).
 */
data class CountAsk(val itemIds: List<String>, val what: String, val counting: Counting) {
    /** "Also count it for Suzy, where it is also next?" */
    val question: Words get() = words("partners_count_ask", WatchPartners.names(Viewing.names(counting.alsoNext, counting.groups)))

    /** The groups "All groups where it's next" adds. */
    val others: List<String> get() = counting.alsoNext.map { it.id }

    /** The same question about one more part: asked once, for both. */
    fun sameAs(other: CountAsk): Boolean = counting.recordFor(true) == other.counting.recordFor(true)

    companion object {
        val JUST_THIS = words("partners_count_just_this")
        val ALL = words("partners_count_all")
        val CHOICES = listOf(JUST_THIS, ALL)
    }
}

/**
 * The two ways something is watched: Individual (the user's own Watched marks and resume points)
 * or Group (a watch group's record and resume point for the user, apart from Individual). A page
 * is one or the other, said by its pill; the words are these.
 */
object Viewing {
    val INDIVIDUAL = words("partners_viewing_individual")
    val GROUP = words("partners_viewing_group")

    /** "Will", "Tommy & Suzy": a group as its pill and choices name it. */
    fun name(g: WatchGroup): Words = WithChip.nameOf(g)

    /**
     * [groups] named beside each other ([others] named elsewhere in the same words): the same people's say
     * which title it is, "Will (Superheroes)", where that's what tells them apart.
     */
    fun names(groups: List<WatchGroup>, others: List<WatchGroup> = emptyList()): List<Words> = groups.map { g ->
        val apart = (groups + others).any { it.wholeId == g.wholeId && it.titles.first().id != g.titles.first().id }
        if (apart) words("partners_on_title", name(g), g.titles.first().name) else name(g)
    }

    /**
     * What a page's one pill chooses between: Individual (with [scheduled], also on its broadcast
     * schedule, a record of its own) and each of its [groups]. In no group, the user's two ways by
     * themselves; empty where there's nothing to choose. A show with a [rewatch] under way has that beside Individual;
     * then each watchlist the title is on ([lists]: what its place there is kept under, and the list's name).
     */
    fun choices(groups: List<WatchGroup>, scheduled: Boolean = false, rewatch: Boolean = false, lists: List<Pair<String, String>> = emptyList()): List<ViewingWay> {
        val own = when {
            // A show being watched again: the user's own marks, and the rewatch's.
            rewatch -> listOf(ViewingWay(null, false, INDIVIDUAL), ViewingWay(null, false, words("partners_on_rewatch", INDIVIDUAL), rewatch = true))
            groups.isEmpty() && !scheduled && lists.isEmpty() -> return emptyList()
            groups.isEmpty() && scheduled -> listOf(ViewingWay(null, false, BroadcastWords.runOwnPace), ViewingWay(null, true, BroadcastWords.runSchedule))
            else -> listOfNotNull(ViewingWay(null, false, INDIVIDUAL), if (scheduled) ViewingWay(null, true, words("partners_on_broadcast", INDIVIDUAL)) else null)
        }
        return own + lists.map { (run, name) -> ViewingWay(null, false, Words.plain(name), list = run) } + names(groups).mapIndexed { i, name -> ViewingWay(groups[i], false, name) }
    }

    /** The one of [choices] a page shows: [group]'s, else Individual, at one's own pace, on the [broadcast] schedule, as the [rewatch] or from a watchlist ([list]). */
    fun current(choices: List<ViewingWay>, group: WatchGroup?, broadcast: Boolean = false, rewatch: Boolean = false, list: String? = null): ViewingWay? =
        if (group != null) choices.firstOrNull { it.group?.id == group.id }
        else if (list != null) choices.firstOrNull { it.list == list }
        else if (rewatch) choices.firstOrNull { it.rewatch }
        else choices.firstOrNull { it.group == null && it.list == null && it.broadcast == broadcast } ?: choices.firstOrNull { it.group == null }

    /** "Group · Will", where a sentence names it. */
    fun group(g: WatchGroup): Words = words("partners_viewing_group_named", name(g))

    /** Said once, where it's decided: setting up a group, and the invite. */
    val EXPLAINED = words("partners_viewing_explained")

    /** The groups [item]'s title is in (the pill's choices besides Individual), in the order they hold it. */
    fun groupsOn(item: dev.raven.core.model.MediaItem, info: PartnersInfo?, standings: Map<String, KeepUp>): List<WatchGroup> {
        // One of their titles itself, also while nothing is known of its progress yet (just added).
        info?.on(item.id)?.takeIf { it.isNotEmpty() }?.let { return it }
        // The user's own playlist, which the group has a copy of.
        info?.groups?.filter { it.watches(item.id) }?.takeIf { it.isNotEmpty() }?.let { return it }
        val title = TogetherRow.titleOf(item, standings) ?: return emptyList()
        return info?.on(title).orEmpty()
    }

    /**
     * The playlist whose page shows [playlistId] in [groupId]'s viewing (null: Individual): a group watches
     * its own copy, the user their own, so the pill goes from one to the other. The same one where there's no other.
     */
    fun playlistFor(playlistId: String, groupId: String?, info: PartnersInfo?): String {
        val titles = (if (groupId == null) info?.groups else listOfNotNull(info?.group(groupId))).orEmpty().flatMap { it.titles }
        return if (groupId == null) titles.firstOrNull { it.id == playlistId }?.ownId ?: playlistId
        else titles.firstOrNull { it.id == playlistId || it.ownId == playlistId }?.id ?: playlistId
    }

    /**
     * A card anywhere but the Watching together row (a library page, Home's other rows) for a title
     * the user watches with a group: it carries the people mark beside its own marks (the check or
     * the unwatched count), never a standing line ([TogetherRow.cardLine]).
     */
    fun withAGroup(item: dev.raven.core.model.MediaItem, info: PartnersInfo?, standings: Map<String, KeepUp>): Boolean =
        item.watchGroupId == null && !item.isListed && !TogetherRow.isStart(item) && groupsOn(item, info, standings).isNotEmpty()
}

/** One choice of a page's viewing pill: a [group], or Individual (null), there also on the playlist's [broadcast] schedule, a show's [rewatch], or from a watchlist ([list]: what the title's place there is kept under, `PlaylistRuns.listed`). */
data class ViewingWay(val group: WatchGroup?, val broadcast: Boolean, val name: Words, val rewatch: Boolean = false, val list: String? = null)

/** Where the item playing had got to, sampled as it plays (with where it counts as watched). */
data class PlaySample(val itemId: String, val positionMs: Long, val durationMs: Long, val watchedAtMs: Long?) {
    companion object {
        fun of(itemId: String, positionMs: Long, durationMs: Long, segments: List<dev.raven.core.model.MediaSegment>) =
            PlaySample(itemId, positionMs, durationMs, dev.raven.core.playback.PlaybackMoments.watchedAtMs(durationMs, segments))
    }
}

/**
 * Who one playback is watched with, for the player's group button ("Group · Tommy"):
 * where it started ([start]'s origin: a group's card, the page's Group/Individual pill, elsewhere;
 * locked while it plays: [countFor] is only for the guard's answer before playing), who's in the room, all from data the app has already loaded
 * (the groups, where the user stands, this device's Live Group Session); nothing is polled. [start] as
 * each item starts (the same title rolling on keeps where it started and the choices; another
 * title starts afresh), [left] as it ends or the player leaves: a part played to the end (90 %)
 * counts once, for those in the room ([record], `watchedWithGroup`), else for the groups it
 * counts for ([mark], `markForGroups`; [WatchPartners.countingFor]), asking "Just this group / All
 * groups where it's next" through [ask] when it's next in others too. A Live Group Session is
 * counted by the server, not here.
 */
class WatchCompany(
    private val scope: CoroutineScope,
    private val partners: StateFlow<PartnersInfo?>,
    private val standings: StateFlow<Map<String, KeepUp>>,
    private val session: StateFlow<GroupWatchSession?>,
    private val selfName: () -> String?,
    /** "Counts for" as chosen earlier on a title in this run of the app (the next episode keeps it). */
    private val chosen: (titleId: String) -> WatchingWith? = { null },
    /** The user chose who a title counts with. */
    private val onChosen: (titleId: String, with: WatchingWith) -> Unit = { _, _ -> },
    /** "Watching in the same room" for a title, as chosen earlier (the guard's question, or an earlier part). */
    private val room: (titleId: String) -> SameRoom? = { null },
    private val onRoom: (titleId: String, room: SameRoom?) -> Unit = { _, _ -> },
    /** Counts what was played to the end for the group and who was there (`watchedWithGroup`). */
    private val record: suspend (groupId: String, itemIds: List<String>, present: List<String>) -> Unit = { _, _, _ -> },
    /** Where an item's playback started, as the guards handed it over (null: not said). */
    private val originOf: (MediaItem) -> PlayOrigin? = { null },
    /** Where the playback of a title started, so Up Next carries on from there. */
    private val onPlaying: (titleId: String, origin: PlayOrigin) -> Unit = { _, _ -> },
    /** Counts what was played to the end in groups' records for the user (`markForGroups`). */
    private val mark: suspend (groupIds: List<String>, itemIds: List<String>) -> Unit = { _, _ -> },
    /** "Just this group / All groups where it's next", asked once the player has closed. */
    private val ask: (CountAsk) -> Unit = {},
    /** Where a part was left part-way while watching it for a group: the group's own resume point (`setGroupResume`). */
    private val resume: suspend (groupId: String, itemId: String, positionMs: Long) -> Unit = { _, _, _ -> },
    /**
     * Says a playback is watched for [groupIds] (empty: the user's own after all), with the user's own
     * state for it from before it started, so the server puts that back when it stops and a group
     * watch never shows in the user's own history (`MediaServer.groupPlay`).
     */
    private val forGroups: suspend (itemId: String, groupIds: List<String>, before: dev.raven.core.model.UserState) -> Unit = { _, _, _ -> },
    /**
     * Where the server writes run ([mark], [record], [resume], [forGroups]): one that outlives the
     * player. [left] runs as the player closes, when [scope] (the player screen's) is being
     * cancelled: launched there, a count never reached the server.
     */
    private val writes: CoroutineScope = scope,
    /** What plays from one of the user's watchlists: the list's name, by item. */
    private val onLists: Flow<Map<String, String>> = kotlinx.coroutines.flow.flowOf(emptyMap()),
) {
    private val item = MutableStateFlow<MediaItem?>(null)
    private val with = MutableStateFlow<WatchingWith?>(null)
    private val inRoom = MutableStateFlow<SameRoom?>(null)
    private val origin = MutableStateFlow<PlayOrigin>(PlayOrigin.Elsewhere)
    private val counted = mutableSetOf<String>()

    /** Programs watched live on a channel with a group: progress of no group's, whatever was chosen on their titles. */
    private val onChannel = mutableSetOf<String>()

    /** Parts played here in a Live Group Session: the group's to the end, also once the session is over or left. */
    private val inSession = mutableSetOf<String>()
    private var titleId: String? = null

    private val inputs = combine(item, with, inRoom, origin) { i, w, r, o -> Inputs(i, w, r, o) }

    /** Each item's own watch state as it was handed to the player (before it played), by id. */
    private val before = mutableMapOf<String, dev.raven.core.model.UserState>()

    /** What was last said to the server: the item and the groups it's watched for. */
    private var said: Pair<String, List<String>>? = null

    init {
        // Whenever who a playback is for changes (it starts, "Change", the room, a live session),
        // the server is told, with the user's own state from before it.
        scope.launch {
            combine(inputs, partners, standings, session) { x, _, _, p -> x.item?.let { it to groupsFor(it, p) } }
                .collect { now ->
                    val (playing, groups) = now ?: return@collect
                    val last = said
                    // A channel's session gone on to its next program, this one's player about to close: it was watched with the group.
                    val live = session.value
                    if (live?.channelId != null && live.itemId == playing.id) onChannel += playing.id
                    // A Live Group Session: from here on it's as if played from the group's card, so what's left of it
                    // once the session is over (ended by anyone, left, or the player closing) is still the group's.
                    if (live != null && live.live && live.channelId == null && live.itemId == playing.id && inSession.add(playing.id)) {
                        with.value = null
                        inRoom.value = null
                        origin.value = PlayOrigin.GroupCard(live.runId)
                        titleId?.let { onPlaying(it, origin.value) }
                    }
                    if (live?.channelId != null && live.itemId != playing.id && last?.first == playing.id) return@collect
                    // A new item that's the user's own: nothing to say.
                    if (groups.isEmpty() && last?.first != playing.id) return@collect
                    if (last == playing.id to groups) return@collect
                    said = playing.id to groups
                    runCatching { forGroups(playing.id, groups, before[playing.id] ?: playing.user) }
                }
        }
    }

    /** The groups [playing] is watched for now: a live session's, the room's, else what it counts for. */
    private fun groupsFor(playing: MediaItem, live: GroupWatchSession?): List<String> = when {
        live != null && live.live && live.itemId == playing.id -> listOf(live.runId)
        inRoom.value != null -> listOf(inRoom.value!!.groupId)
        // After a session its group holds, even while the groups are being read again.
        else -> counting(playing)?.groups?.map { it.id }.orEmpty().ifEmpty {
            listOfNotNull((origin.value as? PlayOrigin.GroupCard)?.groupId?.takeIf { playing.id in inSession && with.value == null })
        }
    }

    private data class Inputs(val item: MediaItem?, val with: WatchingWith?, val room: SameRoom?, val origin: PlayOrigin)

    /** The chip now (null: none to show). */
    val chip: StateFlow<WithChip?> = combine(inputs, partners, standings, session, onLists) { x, info, st, p, lists ->
        WithChip.of(x.item ?: return@combine null, info, st, p, selfName(), x.with, x.room, x.origin, list = lists[x.item.id])
    }.stateIn(scope, SharingStarted.Eagerly, null)

    /**
     * An item starts, from [from] (null: as the guards handed it over, else the same title carries
     * on from where it started, another title from elsewhere). Another title takes what was chosen
     * on it earlier in this run of the app (a show's next episode keeps it).
     */
    fun start(playing: MediaItem, standings: Map<String, KeepUp>, from: PlayOrigin? = null) {
        val said = from ?: originOf(playing)
        val title = TogetherRow.titleOf(playing, standings, (said as? PlayOrigin.GroupCard)?.groupId ?: playing.watchGroupId) ?: playing.id
        if (title != titleId) {
            titleId = title
            with.value = chosen(title)
            inRoom.value = room(title)
            origin.value = said ?: PlayOrigin.Elsewhere
        } else if (said != null) origin.value = said
        onPlaying(title, origin.value)
        // As handed to the player, before it played: what the server puts back after a group watch.
        if (playing.id !in before) before[playing.id] = playing.user
        item.value = playing
    }

    /** Where this playback started. */
    val startedFrom: PlayOrigin get() = origin.value

    /** "Change": a group on the title, or no group (the room goes with another choice). */
    fun countFor(choice: WatchingWith) {
        with.value = choice
        val title = titleId ?: return
        onChosen(title, choice)
        val r = inRoom.value
        if (r != null && (choice !is WatchingWith.Group || choice.groupId != r.groupId)) {
            inRoom.value = null
            onRoom(title, null)
        }
    }

    /** "Watching in the same room" with [present] (user ids) of group [groupId]; empty: nobody else after all. */
    fun sameRoom(groupId: String, present: List<String>) {
        val r = SameRoom(groupId, present).takeIf { present.isNotEmpty() }
        inRoom.value = r
        titleId?.let { onRoom(it, r) }
        if (r != null) countFor(WatchingWith.Group(groupId))
    }

    /** The choice to pass to the guards for what plays next in this player (null: as usual). */
    val choice: WatchingWith? get() = with.value

    /**
     * What playing [playing] counts for now: nothing in a Live Group Session (the server counts those)
     * or in the same room (counted for those there); the user's change ("Change": a group, or none);
     * else by where it started ([WatchPartners.countingFor]).
     */
    fun counting(playing: MediaItem? = item.value): Counting? {
        val i = playing ?: return null
        if (i.id in onChannel) return null
        if (session.value?.let { it.live && it.itemId == i.id } == true || inRoom.value != null) return null
        val info = partners.value
        return when (val w = with.value) {
            WatchingWith.JustMe -> Counting(PlayOrigin.ForMyself, emptyList())
            is WatchingWith.Group -> Counting(PlayOrigin.GroupCard(w.groupId), listOfNotNull(info?.group(w.groupId)))
            // After a session, only its own group: the others are never asked about, as in the session itself.
            null -> WatchPartners.countingFor(origin.value, i, info, standings.value).let { if (i.id in inSession) it.copy(alsoNext = emptyList()) else it }
        }
    }

    /**
     * [itemId] is at [positionMs] of [durationMs] while it plays: once it reaches where it counts as
     * watched ([watchedAtMs]: the credits, else 90 %; [dev.raven.core.playback.PlaybackMoments.watchedAtMs]),
     * it counts there and then, rather than only as the player closes (moving on as the ending
     * starts, or the player closing, can't lose it).
     */
    fun playing(itemId: String, positionMs: Long, durationMs: Long, watchedAtMs: Long? = null) {
        if (done(positionMs, durationMs, watchedAtMs)) count(itemId)
    }

    /**
     * [itemId] stopped at [positionMs] of [durationMs] (or [ended]): played to where it counts as
     * watched ([watchedAtMs], else Jellyfin's 90 %), it counts once, for everyone in the room, else
     * for the groups it counts for; left before that while watching for a group, the group's own
     * resume point.
     */
    fun left(itemId: String, positionMs: Long, durationMs: Long, ended: Boolean = false, watchedAtMs: Long? = null) {
        if (ended || done(positionMs, durationMs, watchedAtMs)) {
            count(itemId)
            return
        }
        // Left part-way while watching for a group (its card, or the room): the group's own
        // resume point, so its card carries on from here whatever the user plays on their own.
        if (itemId in counted || itemId in onChannel) return
        val playing = item.value?.takeIf { it.id == itemId } ?: return
        if (positionMs < RESUME_FROM) return
        val group = inRoom.value?.groupId ?: counting(playing)?.groups?.singleOrNull()?.id ?: return
        writes.launch { runCatching { resume(group, itemId, positionMs) } }
    }

    private fun done(positionMs: Long, durationMs: Long, watchedAtMs: Long?) =
        durationMs > 0 && positionMs >= (watchedAtMs ?: (durationMs * PLAYED_AT).toLong())

    /** [itemId] watched: counted once, for everyone in the room, else for the groups it counts for. */
    private fun count(itemId: String) {
        if (itemId in counted || itemId in onChannel) return
        val r = inRoom.value
        if (r != null) {
            counted += itemId
            writes.launch { runCatching { record(r.groupId, listOf(itemId), r.present) } }
            return
        }
        val playing = item.value?.takeIf { it.id == itemId } ?: return
        val c = counting(playing) ?: return
        if (c.groups.isEmpty()) return
        counted += itemId
        writes.launch { runCatching { mark(c.recordFor(), listOf(itemId)) } }
        if (c.asksAll) ask(CountAsk(listOf(itemId), playing.episodeLabel ?: playing.name, c))
    }

    companion object {
        /** Jellyfin's default "played" threshold. */
        const val PLAYED_AT = 0.9

        /** Less than this in, a part isn't worth resuming (Jellyfin's own minimum is 5 % or so). */
        const val RESUME_FROM = 30_000L
    }
}
