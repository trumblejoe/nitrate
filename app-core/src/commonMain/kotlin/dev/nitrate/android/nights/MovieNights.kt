package dev.nitrate.android.nights

import dev.nitrate.core.MediaServer
import dev.nitrate.core.nights.Candidate
import dev.nitrate.core.nights.Deal
import dev.nitrate.core.nights.GroupPlace
import dev.nitrate.core.nights.Mood
import dev.nitrate.core.nights.NightCandidates
import dev.nitrate.core.nights.NightPerson
import dev.nitrate.core.nights.NightTime
import dev.nitrate.core.nights.Pick
import dev.nitrate.core.nights.Taste
import dev.nitrate.core.nights.Votes
import dev.nitrate.core.partners.KeepUp
import dev.nitrate.core.partners.PartnersInfo
import dev.nitrate.core.partners.TogetherChoice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Everything a movie night's screens show, on TV and phone alike. */
data class NightState(
    /** The host first, then the people from the host's watch groups. */
    val people: List<NightPerson> = emptyList(),
    /** Who's ticked as here (account ids; the host always is). */
    val here: Set<String> = emptySet(),
    val time: NightTime = NightTime.TWO_HOURS,
    val mood: Mood = Mood.ANYTHING,
    val picks: List<Pick> = emptyList(),
    val dealing: Boolean = false,
    /** Voter id → the pick they chose (one vote each, the latest counting). */
    val votes: Map<String, String> = emptyMap(),
    /** "Nothing fits": said where the picks would be. */
    val note: String? = null,
) {
    val dealt get() = picks.isNotEmpty()
    fun tally(): Map<String, Int> = Votes.tally(picks, votes)
    /** "1 of 3 have voted". */
    val voted: String get() = "${votes.keys.count { v -> people.any { it.id == v && it.id in here } }} of ${here.size} have voted"
}

/** How the winner plays: in the room with a group (counts as Group), or the host's own (Individual). */
sealed interface NightPlay {
    val pick: Pick
    data class Individual(override val pick: Pick) : NightPlay
    data class InTheRoom(override val pick: Pick, val choice: TogetherChoice.InTheRoom) : NightPlay
}

/**
 * This device's movie night ("What should we watch?", docs/features/partners.md "Movie night"):
 * who's here (the host and anyone from their watch groups, ticked as in the room, the same honest
 * choice as "We're in the same room"), the time and mood, the three [Pick]s and the votes. Nothing
 * is asked of the server until Deal; what was gathered is kept for the night and asked again only
 * when who's here changes. Cleared on switching or signing out ([end]).
 */
class MovieNights(
    private val server: MediaServer,
    private val scope: CoroutineScope,
    private val partners: () -> PartnersInfo?,
    private val standings: () -> Map<String, KeepUp>,
    private val host: () -> Pair<String, String>?,
    private val diaryOn: () -> Boolean,
) {
    private val stateFlow = MutableStateFlow(NightState())
    val state: StateFlow<NightState> = stateFlow

    private var gathered: Pair<Set<String>, List<Candidate>>? = null
    private var taste: Taste? = null
    private val dealtBefore = mutableSetOf<String>()
    private var round = 0
    private var job: Job? = null

    /** Opens the night: the host and the people of their watch groups, nobody else ticked yet. */
    fun open() {
        // A night already open here carries on (coming back to the page keeps who, time, mood and picks).
        if (stateFlow.value.people.isNotEmpty()) return
        val (id, name) = host() ?: return
        val others = partners()?.groups.orEmpty().flatMap { it.others }.distinctBy { it.id }.sortedBy { it.name.lowercase() }
        stateFlow.value = NightState(
            people = listOf(NightPerson(id, name, NightPerson.Kind.HERE)) + others.map { NightPerson(it.id, it.name, NightPerson.Kind.HERE) },
            here = setOf(id),
        )
    }

    fun toggle(personId: String) {
        val s = stateFlow.value
        if (personId == host()?.first) return
        stateFlow.value = s.copy(here = if (personId in s.here) s.here - personId else s.here + personId)
    }

    fun setTime(time: NightTime) { stateFlow.value = stateFlow.value.copy(time = time) }
    fun setMood(mood: Mood) { stateFlow.value = stateFlow.value.copy(mood = mood) }

    /** Deals three (Deal again: the ones just dealt go last). */
    fun deal() {
        if (job?.isActive == true) return
        val s = stateFlow.value
        stateFlow.value = s.copy(dealing = true, note = null)
        job = scope.launch {
            val candidates = gathered?.takeIf { it.first == s.here }?.second
                ?: NightCandidates.gather(server, partners(), standings(), s.here).also { gathered = s.here to it }
            val t = taste ?: ((if (diaryOn()) runCatching { Taste.of(server.diary()) }.getOrNull() else null) ?: Taste()).also { taste = it }
            val dealt = Deal.deal(candidates, s.time, s.mood, t, dealtBefore = dealtBefore.toSet(), seed = round++)
            val picks = NightCandidates.filledOut(server, dealt, s.time)
            dealtBefore += picks.map { it.id }
            stateFlow.value = stateFlow.value.copy(
                picks = picks, dealing = false, votes = emptyMap(),
                note = if (picks.isEmpty()) "Nothing here fits ${s.time.label.lowercase()}${if (s.mood != Mood.ANYTHING) " and ${s.mood.label.lowercase()}" else ""}. Try more time or another mood." else null,
            )
        }
    }

    /** Back to who, time and mood (the picks put away). */
    fun change() { stateFlow.value = stateFlow.value.copy(picks = emptyList(), votes = emptyMap(), note = null) }

    /** [voter]'s vote (one each, changeable until it plays). */
    fun vote(voter: String, pickId: String) {
        val s = stateFlow.value
        if (s.picks.none { it.id == pickId }) return
        stateFlow.value = s.copy(votes = s.votes + (voter to pickId))
    }

    fun winner(focusedId: String? = null): Pick? = stateFlow.value.let { Votes.winner(it.picks, it.votes, focusedId) }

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

    /** Screenshot tests: shows [s] as if it had been chosen and dealt. */
    fun showForTests(s: NightState) { stateFlow.value = s }

    /** Ends the night here (switching or signing out too): nothing about it is kept. */
    fun end() {
        job?.cancel()
        gathered = null
        taste = null
        dealtBefore.clear()
        round = 0
        stateFlow.value = NightState()
    }
}
