package dev.nitrate.android.nights

import dev.nitrate.android.words.said
import dev.nitrate.android.words.string
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.joined
import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.CollectionKind
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.nights.Candidate
import dev.nitrate.core.nights.Deal
import dev.nitrate.core.nights.GroupPlace
import dev.nitrate.core.nights.GuestRules
import dev.nitrate.core.nights.Mood
import dev.nitrate.core.nights.NightCandidates
import dev.nitrate.core.nights.NightNews
import dev.nitrate.core.nights.NightPerson
import dev.nitrate.core.nights.NightTime
import dev.nitrate.core.nights.Pick
import dev.nitrate.core.nights.ServerNight
import dev.nitrate.core.nights.Taste
import dev.nitrate.core.nights.Votes
import dev.nitrate.core.partners.KeepUp
import dev.nitrate.core.partners.PartnersInfo
import dev.nitrate.core.partners.TogetherChoice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Everything a movie night's screens show, on TV and phone alike. */
data class NightState(
    /** The host first, then the other accounts on this device, then the people from the host's watch groups. */
    val people: List<NightPerson> = emptyList(),
    /** Who's ticked as here (account ids; the host always is). */
    val here: Set<String> = emptySet(),
    /** The accounts signed in on this device (ticking them counts their history, with the Companion). */
    val onDevice: Set<String> = emptySet(),
    val time: NightTime = NightTime.TWO_HOURS,
    val mood: Mood = Mood.ANYTHING,
    /** The oldest age a pick may be rated for, guests or not (Any: no limit). */
    val age: dev.nitrate.core.nights.AgeLimit = dev.nitrate.core.nights.AgeLimit.ANY,
    /** Watched before: how much having watched a title keeps it out, for everyone here (Mostly unwatched at first). */
    val watched: dev.nitrate.core.nights.WatchedBefore = dev.nitrate.core.nights.WatchedBefore.DEFAULT,
    val picks: List<Pick> = emptyList(),
    /** Browse more: the rest of what fits tonight's choices, best first, after [picks] (core `Deal.more`). */
    val more: List<Pick> = emptyList(),
    val dealing: Boolean = false,
    /** This device's votes, without the Companion (voter id → pick); with it the votes are [night]'s. */
    val votes: Map<String, String> = emptyMap(),
    /** "Nothing fits": said where the picks would be. */
    val note: Words? = null,
    /** The night on the Companion (feature `nights`): votes from phones, guests and tonight's queue. */
    val night: ServerNight? = null,
    /** The guests' page (the QR code), host only. */
    val guestUrl: String? = null,
    /** The film and TV libraries (id → name), for From. */
    val libraries: Map<String, String> = emptyMap(),
    /** From: the libraries the deal draws from and guests add from (all at first). */
    val from: Set<String> = emptySet(),
    /** The libraries as items (their kind decides films or shows). */
    val libraryItems: List<MediaItem> = emptyList(),
    val error: String? = null,
) {
    val dealt get() = picks.isNotEmpty()

    /** Pick id → votes: the Companion's when there's a night, else this device's. */
    fun tally(): Map<String, Int> = night?.tally ?: Votes.tally(picks, votes)

    val anyVotes: Boolean get() = tally().values.any { it > 0 }

    /** "3 of 5 have voted" (accounts here and guests). */
    val voted: Words get() {
        val n = night ?: return words("night_voted", votes.size, here.size)
        return words("night_voted", n.votes, n.here.size + n.guests.size)
    }

    /** The winner by the votes; a tie goes to [focusedId] when it's among the leaders. */
    fun winner(focusedId: String?): Pick? {
        if (picks.isEmpty()) return null
        val t = tally()
        val top = picks.maxOf { t[it.id] ?: 0 }
        val leaders = picks.filter { (t[it.id] ?: 0) == top }
        return leaders.firstOrNull { it.id == focusedId } ?: leaders.first()
    }
}

/** How the winner plays: in the room with a group (counts as Group), or the host's own (Individual). */
sealed interface NightPlay {
    val pick: Pick
    data class Individual(override val pick: Pick) : NightPlay
    data class InTheRoom(override val pick: Pick, val choice: TogetherChoice.InTheRoom) : NightPlay
}

/** A night this user joined from their phone, with its three as items (asked once per deal). */
data class JoinedNight(val night: ServerNight, val items: List<MediaItem>)

/**
 * This device's movie night ("Tonight", docs/features/partners.md "Movie night").
 * Without the Companion's `nights`: the host and the people of their watch groups, ticked as in the
 * room (as "Watching in the same room"), the picks dealt from the host's own history. With it, a night
 * on the server: accounts signed in on this device count as here with their own history; people from
 * the host's watch groups are asked on their phones and count once they say yes; guests join by the
 * QR code; the deal is narrowed to what nobody here has seen and everyone here can open; votes come
 * from everyone's phones; the guests' queue takes a place in the deal. Nothing is asked of the server
 * until the page opens or Deal is pressed; news of the night comes over the server's own connection.
 * A phone asked to join sees the question ([asking]) and, once in, the night to vote in ([joined]).
 * Cleared on switching or signing out ([end]).
 */
class MovieNights(
    private val server: MediaServer,
    private val scope: CoroutineScope,
    private val partners: () -> PartnersInfo?,
    private val standings: () -> Map<String, KeepUp>,
    private val host: () -> Pair<String, String>?,
    private val diaryOn: () -> Boolean,
    private val nightsOn: () -> Boolean = { false },
    /** Leaves out what this device locks (its lock on grown-up titles): picks queued by guests or read by id skip the lists' own filter. */
    private val shown: suspend (List<MediaItem>) -> List<MediaItem> = { it },
    /** The age scale ratings are compared on (the Family lock's: the server's list, Nitrate's table for the rest). */
    private val ratingScale: suspend () -> dev.nitrate.core.family.RatingScale = { dev.nitrate.core.family.RatingScale.BUILT_IN },
    /** The host's own playlists under way: each one's next entry is dealt as a pick, the entries after it held back. */
    private val ownPlaylists: suspend () -> List<dev.nitrate.core.nights.PlaylistUnderWay> = { emptyList() },
) {
    private val stateFlow = MutableStateFlow(NightState())
    val state: StateFlow<NightState> = stateFlow

    private val askingFlow = MutableStateFlow<ServerNight?>(null)

    /** Someone's night this user is asked to join (a phone shows the question). */
    val asking: StateFlow<ServerNight?> = askingFlow

    private val joinedFlow = MutableStateFlow<JoinedNight?>(null)

    /** The night this user joined from their phone (someone else hosts it): its three to vote on. */
    val joined: StateFlow<JoinedNight?> = joinedFlow

    private var gathered: Pair<Triple<Set<String>, Set<String>, dev.nitrate.core.nights.WatchedBefore>, List<Candidate>>? = null
    private var taste: Taste? = null
    private val dealtBefore = mutableSetOf<String>()
    private var round = 0
    private var job: Job? = null
    private val answered = mutableSetOf<String>()

    /** Opens the night: who's here (the host ticked), and with the Companion a night on the server for votes and guests. */
    fun open() {
        // A night already open here carries on (coming back to the page keeps who, time, mood and picks).
        if (stateFlow.value.people.isNotEmpty()) return
        val (id, name) = host() ?: return
        val groupPeople = partners()?.groups.orEmpty().flatMap { it.others }.distinctBy { it.id }.sortedBy { it.name.lowercase() }
        stateFlow.value = NightState(
            people = listOf(NightPerson(id, name, NightPerson.Kind.HERE)) + groupPeople.map { NightPerson(it.id, it.name, NightPerson.Kind.HERE) },
            here = setOf(id),
        )
        scope.launch {
            // The other accounts signed in on this device (same server), between the host and the groups' people.
            val url = server.serverUrl
            val mine = runCatching { server.savedAccounts() }.getOrDefault(emptyList())
                .filter { it.serverUrl == url && it.userId != id }.distinctBy { it.userId }
            if (mine.isNotEmpty()) update { s ->
                val device = mine.map { NightPerson(it.userId, it.userName, NightPerson.Kind.HERE) }
                s.copy(people = s.people.take(1) + device + s.people.drop(1).filter { p -> device.none { it.id == p.id } }, onDevice = device.map { it.id }.toSet())
            }
            // From: every film and TV library, all ticked at first (with or without the Companion).
            val libraries = runCatching { server.views() }.getOrDefault(emptyList())
                .filter { it.collection == CollectionKind.MOVIES || it.collection == CollectionKind.TV_SHOWS || it.collection == CollectionKind.MIXED }
            update { it.copy(libraries = libraries.associate { l -> l.id to l.name }, libraryItems = libraries, from = libraries.map { l -> l.id }.toSet()) }
            if (!nightsOn()) return@launch
            runCatching { server.startNight(rulesOf(stateFlow.value, open = true)) }
                .onSuccess { n -> update { it.copy(night = n, guestUrl = n.code?.let(server::nightGuestUrl)) } }
                .onFailure { e -> val why = e.said(); update { it.copy(error = why) } }
        }
    }

    /**
     * Ticks [personId] in or out. With the Companion: an account on this device counts at once (its
     * own history), someone from the host's watch groups is asked on their phone and counts once they
     * say yes; without it, ticking says they're in the room.
     */
    fun toggle(personId: String) {
        val s = stateFlow.value
        if (personId == host()?.first) return
        val on = personId !in s.here
        val night = s.night
        if (night == null) {
            stateFlow.value = s.copy(here = if (on) s.here + personId else s.here - personId)
            return
        }
        if (personId in s.onDevice) {
            val here = if (on) s.here + personId else s.here - personId
            stateFlow.value = s.copy(here = here)
            serverSays { server.nightHere(night.id, (here intersect s.onDevice).toList()) }
        } else if (on && s.people.firstOrNull { it.id == personId }?.kind != NightPerson.Kind.WAITING) {
            stateFlow.value = s.copy(people = s.people.map { if (it.id == personId) it.copy(kind = NightPerson.Kind.WAITING) else it })
            serverSays { server.nightAsk(night.id, listOf(personId)) }
        }
    }

    fun setTime(time: NightTime) = update { it.copy(time = time) }
    fun setMood(mood: Mood) = update { it.copy(mood = mood) }
    /** The age limit, for the deal and for what guests may add. */
    fun setAge(age: dev.nitrate.core.nights.AgeLimit) { update { it.copy(age = age) }; syncGuests() }

    /** Watched before (Unwatched only, Mostly unwatched, Rewatches welcome), for the next deal. */
    fun setWatched(watched: dev.nitrate.core.nights.WatchedBefore) { update { it.copy(watched = watched) } }

    /** Ticks a library in or out of From (the deal and what guests may add); the last one stays. */
    fun toggleLibrary(id: String) {
        val s = stateFlow.value
        val from = if (id in s.from) s.from - id else s.from + id
        if (from.isEmpty()) return
        stateFlow.value = s.copy(from = from)
        syncGuests()
    }

    /** Whether guests may join now: the guests' only setting of their own. */
    fun setGuestsOpen(open: Boolean) {
        val night = stateFlow.value.night ?: return
        serverSays { server.setGuestRules(night.id, rulesOf(stateFlow.value, open)) }
    }

    /** What guests may add follows the picker: its libraries and age limit (whether they may join stays as set). */
    private fun syncGuests() {
        val s = stateFlow.value
        val night = s.night ?: return
        serverSays { server.setGuestRules(night.id, rulesOf(s, night.rules?.open ?: true)) }
    }

    private fun rulesOf(s: NightState, open: Boolean) = GuestRules(s.from.toList(), s.age.maxAge, open)

    /** Deals three (Deal again: the ones dealt before go last; once everything that fits has been dealt, a fresh random batch is gathered). */
    fun deal() {
        if (job?.isActive == true) return
        val s = stateFlow.value
        stateFlow.value = s.copy(dealing = true, note = null, error = null)
        job = scope.launch {
            // From: only the libraries ticked (null: all of them, so a collection's next film may come from any).
            val from = s.libraryItems.filter { it.id in s.from }.takeIf { it.size < s.libraryItems.size }
            val key = Triple(s.here, s.from, s.watched)
            suspend fun batch() = NightCandidates.gather(server, partners(), standings(), s.here, from = from, watched = s.watched)
            var gatheredNow = gathered?.takeIf { it.first == key }?.second ?: batch().also { gathered = key to it }
            // The host's own playlists under way: each one's next entry as a pick, the entries after it held back.
            val own = runCatching { ownPlaylists() }.getOrDefault(emptyList())
            val ahead = own.flatMap { it.ahead }.toSet()
            val night = stateFlow.value.night
            suspend fun poolOf(gathered: List<Candidate>): List<Candidate> {
                val candidates = (own.map { Candidate(listOf(it.next), playlist = it.name, fresh = !it.next.user.played) } + gathered)
                    .filterNot { it.first.id in ahead }.distinctBy { it.first.id }
                // On the Companion, for everyone here, the host included: what everyone can open, what nobody has yet to reach
                // in a playlist or collection they're partway through, and Watched before. Else the host's own Watched alone.
                val narrowed = if (night != null) runCatching { server.narrowNight(night.id, candidates.map { it.first.id }, s.watched) }.getOrNull() else null
                return if (narrowed != null) {
                    val keep = narrowed.keep.toSet()
                    candidates.filter { it.first.id in keep }.map { it.copy(fresh = it.first.id in narrowed.fresh) }
                } else {
                    candidates.filter { s.watched.keepsAlone(it.first.user.played) }
                }
            }
            val scale = ratingScale()
            var pool = poolOf(gatheredNow)
            // Deal again has shown everything that fits: a fresh random batch joins the earlier ones (a few requests, only on this press).
            if (dealtBefore.isNotEmpty() && Deal.exhausted(pool, s.time, s.mood, dealtBefore, s.age, scale)) {
                val more = (gatheredNow + batch()).distinctBy { it.first.id }
                if (more.size > gatheredNow.size) {
                    gatheredNow = more
                    gathered = key to more
                    pool = poolOf(more)
                }
            }
            val t = taste ?: ((if (diaryOn()) runCatching { Taste.of(server.diary()) }.getOrNull() else null) ?: Taste()).also { taste = it }
            val queued = queuedCandidates(night)
            val seed = round++
            val dealt = Deal.deal(
                pool, s.time, s.mood, t,
                queue = night?.queue.orEmpty().mapIndexed { i, q -> q.asQueued(i) },
                queued = { q -> queued[q.id] },
                dealtBefore = dealtBefore.toSet(), seed = seed,
                age = s.age, scale = scale,
            )
            // Browse more: the rest of what fits, in the deal's order (nothing more is asked of the server).
            val rest = Deal.more(pool, dealt, s.time, s.mood, t, dealtBefore.toSet(), seed, s.age, scale)
            val more = shown(rest.map { it.item }).map { it.id }.toSet().let { keep -> rest.filter { it.item.id in keep } }
            val picks = NightCandidates.filledOut(server, dealt, s.time).let { all -> shown(all.map { it.item }).map { it.id }.toSet().let { keep -> all.filter { it.item.id in keep } } }
            dealtBefore += picks.map { it.id }
            val updated = night?.let { n -> runCatching { server.setNightPicks(n.id, picks.map { it.id }) }.getOrNull() } ?: night
            update {
                it.copy(
                    picks = picks, more = more, dealing = false, votes = emptyMap(), night = updated,
                    note = if (picks.isEmpty()) noneFits(s) else null,
                )
            }
        }
    }

    /** The queue's top titles as the deal can play them: a film itself, a show its next part (a few requests, only when dealing). */
    private suspend fun queuedCandidates(night: ServerNight?): Map<String, Candidate> = kotlinx.coroutines.coroutineScope {
        night?.queue.orEmpty().sortedByDescending { it.ups }.take(5).map { q ->
            async {
                runCatching {
                    val item = server.getItem(q.itemId)
                    val first = if (item.kind == ItemKind.SERIES) dev.nitrate.core.playback.PlayTargets.nextOf(server, item.id) else item
                    first?.let { q.itemId to Candidate(listOf(it), showGenres = item.genres, showRating = item.officialRating) }
                }.getOrNull()
            }
        }.awaitAll().filterNotNull().toMap()
    }

    /** "Nothing in the library fits about 2 hours, light and 10+. Try more time, another mood or another age." */
    private fun noneFits(s: NightState): Words {
        val what = listOfNotNull(
            s.time.label,
            s.mood.takeIf { it != Mood.ANYTHING }?.label,
            s.age.takeIf { it != dev.nitrate.core.nights.AgeLimit.ANY }?.label,
        ).joined()
        val mood = s.mood != Mood.ANYTHING
        val age = s.age != dev.nitrate.core.nights.AgeLimit.ANY
        val tries = when {
            mood && age -> words("night_try_time_mood_age")
            mood -> words("night_try_time_mood")
            age -> words("night_try_time_age")
            else -> words("night_try_time")
        }
        return words("night_none_fits", what, tries)
    }

    /** Back to who, time and mood (the picks put away). */
    fun change() = update { it.copy(picks = emptyList(), more = emptyList(), votes = emptyMap(), note = null) }

    /** [voter]'s vote (one each, changeable until it plays): this device's own, or the host's on the Companion. */
    fun vote(voter: String, pickId: String) {
        val s = stateFlow.value
        if (s.picks.none { it.id == pickId }) return
        val night = s.night
        if (night != null) serverSays { server.voteInNight(night.id, pickId) }
        else stateFlow.value = s.copy(votes = s.votes + (voter to pickId))
    }

    fun winner(focusedId: String? = null): Pick? = stateFlow.value.winner(focusedId)

    /**
     * How [pick] plays: a group's part with members here counts in the group for them ("We're in the
     * same room": the apps run [NightPlay.InTheRoom.choice] then play from the group's card); else Individual.
     */
    fun playAs(pick: Pick): NightPlay {
        val groupId = pick.groupId ?: return NightPlay.Individual(pick)
        val group = partners()?.groups?.firstOrNull { it.id == groupId } ?: return NightPlay.Individual(pick)
        val hostId = host()?.first ?: return NightPlay.Individual(pick)
        val present = GroupPlace.present(group, stateFlow.value.here, hostId)
        return NightPlay.InTheRoom(pick, TogetherChoice.InTheRoom(groupId, pick.groupTitleId ?: pick.item.seriesId ?: pick.id, pick.item, present.toList()))
    }

    // ---- Guests and tonight's queue (host) ----

    fun removeQueued(itemId: String) {
        val night = stateFlow.value.night ?: return
        serverSays { server.removeFromNight(night.id, itemId) }
    }

    fun removeGuest(guestId: String) {
        val night = stateFlow.value.night ?: return
        serverSays { server.removeNightGuest(night.id, guestId) }
    }

    /** A queued title as it plays: a film itself, a show its next part. */
    suspend fun playable(itemId: String): MediaItem? = runCatching {
        val item = server.getItem(itemId)
        if (item.kind == ItemKind.SERIES) dev.nitrate.core.playback.PlayTargets.nextOf(server, item.id) else item
    }.getOrNull()

    // ---- News, and phones asked to join ----

    /** A night's news from the Companion. */
    fun heard(news: NightNews) {
        val mine = stateFlow.value.night
        when {
            mine?.id == news.nightId && news.event != NightNews.ENDED -> refresh()
            news.event == NightNews.ASKED -> scope.launch {
                if (news.nightId in answered) return@launch
                runCatching { server.night(news.nightId) }.onSuccess { n -> if (!n.joined) askingFlow.value = n }
            }
            news.event == NightNews.ENDED -> {
                if (askingFlow.value?.id == news.nightId) askingFlow.value = null
                if (joinedFlow.value?.night?.id == news.nightId) joinedFlow.value = null
            }
            joinedFlow.value?.night?.id == news.nightId -> scope.launch { loadJoined(news.nightId) }
        }
    }

    /** Reads the nights again (the app came back): an unanswered ask is asked, a joined night refreshed. */
    fun refreshAsks() {
        if (!nightsOn()) return
        scope.launch {
            val all = runCatching { server.movieNights() }.getOrNull() ?: return@launch
            if (askingFlow.value == null) askingFlow.value = all.firstOrNull { !it.joined && !it.isHost && it.id !in answered }
            all.firstOrNull { it.joined && !it.isHost }?.let { loadJoined(it.id) }
        }
    }

    /** Join (and vote from here) or not tonight. An error, if any. */
    suspend fun answer(night: ServerNight, join: Boolean): String? {
        answered += night.id
        askingFlow.value = null
        return runCatching { server.answerNight(night.id, join) }
            .onSuccess { n -> if (n != null) loadJoined(n.id) }
            .exceptionOrNull()?.let { it.said() ?: words("night_answer_failed").string() }
    }

    /** A vote from a phone in someone else's night. */
    fun voteJoined(pickId: String) {
        val j = joinedFlow.value ?: return
        scope.launch { runCatching { server.voteInNight(j.night.id, pickId) }.onSuccess { n -> joinedFlow.value = j.copy(night = n) } }
    }

    /** Leaves someone else's night. */
    fun leaveJoined() {
        val j = joinedFlow.value ?: return
        joinedFlow.value = null
        scope.launch { runCatching { server.leaveNight(j.night.id) } }
    }

    private suspend fun loadJoined(id: String) {
        val n = runCatching { server.night(id) }.getOrNull() ?: return
        val before = joinedFlow.value
        val items = if (before != null && before.night.picks.map { it.itemId } == n.picks.map { it.itemId }) before.items
        else shown(n.picks.mapNotNull { p -> runCatching { server.getItem(p.itemId) }.getOrNull() })
        joinedFlow.value = JoinedNight(n, items)
    }

    private fun refresh() {
        val night = stateFlow.value.night ?: return
        serverSays { server.night(night.id) }
    }

    /** Runs a call on the night and takes the night it answers with (who's here, votes, guests, queue). */
    private fun serverSays(call: suspend () -> ServerNight) {
        scope.launch {
            runCatching { call() }
                .onSuccess { n -> update { s -> s.copy(night = n, people = withKinds(s.people, n), here = s.here + n.here.map { it.id }, error = null) } }
                .onFailure { e -> val why = e.said(); update { it.copy(error = why) } }
        }
    }

    /** People asked show as waiting until they're in the night ([ServerNight.here]). */
    private fun withKinds(people: List<NightPerson>, n: ServerNight): List<NightPerson> = people.map { p ->
        if (p.kind == NightPerson.Kind.WAITING && n.here.any { it.id == p.id }) p.copy(kind = NightPerson.Kind.JOINED) else p
    }

    private fun update(f: (NightState) -> NightState) { stateFlow.value = f(stateFlow.value) }

    /** Screenshot tests: shows [s] as if it had been chosen and dealt. */
    fun showForTests(s: NightState) { stateFlow.value = s }

    /** Screenshot tests: a phone that joined someone's night. */
    fun joinedForTests(j: JoinedNight?) { joinedFlow.value = j }

    /** Screenshot tests: a phone asked to join someone's night. */
    fun askingForTests(n: ServerNight?) { askingFlow.value = n }

    /** Ends the night here (switching or signing out too; the host's ends on the Companion for everyone): nothing about it is kept. */
    fun end() {
        job?.cancel()
        val night = stateFlow.value.night
        if (night != null && night.isHost) scope.launch { runCatching { server.endNight(night.id) } }
        gathered = null
        taste = null
        dealtBefore.clear()
        round = 0
        answered.clear()
        askingFlow.value = null
        joinedFlow.value = null
        stateFlow.value = NightState()
    }
}
