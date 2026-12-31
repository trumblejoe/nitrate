package dev.raven.core.jellyfin

import dev.raven.core.partners.IncomingRequest
import dev.raven.core.partners.OutgoingRequest
import dev.raven.core.partners.PartnerProgress
import dev.raven.core.partners.PartnersInfo
import dev.raven.core.partners.Privacy
import dev.raven.core.partners.WatchGroup
import dev.raven.core.writing.UserRef
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.request.delete
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable internal data class PrivacyDto(val private: Boolean = false, val byAdmin: Boolean = false)
@Serializable internal data class PrivacyPutDto(val private: Boolean)
@Serializable internal data class PeopleDto(val id: String, val name: String = "")
@Serializable internal data class ScheduleDto(
    val cadence: String = "binge", val day: Int = 4, val hour: Int = 19, val minute: Int = 0, val softLock: Boolean = false, val timeZone: String = "",
    val together: Boolean = false, val party: PartyTimeDto? = null, val locked: Boolean = false,
    val weekdays: List<Int> = emptyList(), val everyWeeks: Int = 1, val everyDays: Int = 2, val monthDay: Int = 1, val perRelease: Int = 1,
    val firstLocked: Boolean = false, val sequential: Boolean = false, val titleOrder: List<String> = emptyList(), val broadcasts: List<BroadcastStartDto> = emptyList(),
)
@Serializable internal data class BroadcastStartDto(val titleId: String, val year: Int, val carry: Boolean = false)
@Serializable internal data class ChangeDto(val id: String, val fromName: String = "", val proposed: ScheduleDto = ScheduleDto(), val yes: List<String> = emptyList(), val no: List<String> = emptyList(), val voted: Boolean = false, val at: String? = null)
@Serializable internal data class GroupDto(
    val id: String, val seriesId: String, val seriesName: String = "", val others: List<PeopleDto> = emptyList(), val since: String? = null,
    val schedule: ScheduleDto? = null, val pending: ChangeDto? = null, val lockedFromId: String? = null, val opensAt: String? = null, val opensDay: Int? = null,
    val togetherFromId: String? = null,
    val record: Boolean = false, val mine: List<String>? = null,
    val party: PartyDto? = null,
    val titles: List<TitleDto>? = null,
    val name: String = "",
)
@Serializable internal data class FinishedDto(val itemId: String, val at: String? = null, val waiting: List<String> = emptyList())
@Serializable internal data class GroupBreakDto(val afterId: String, val passed: Boolean)
@Serializable internal data class ResumeDto(val itemId: String, val positionMs: Long = 0, val at: String? = null)
@Serializable internal data class ResumePutDto(val itemId: String, val positionMs: Long)
@Serializable internal data class TitleDto(val id: String, val name: String = "", val lockedFromId: String? = null, val opensAt: String? = null, val opensDay: Int? = null, val togetherFromId: String? = null, val reach: List<ReachDto> = emptyList(), val opensOn: Long? = null, val order: List<String>? = null,
    /** What the group's progress in it is counted by, the year its broadcast schedule starts in, and the user's progress in it. */
    val runId: String? = null, val broadcastYear: Int? = null, val mine: List<String> = emptyList(), val resume: List<ResumeDto> = emptyList(),
    val finished: List<FinishedDto> = emptyList(), val breaksPassed: List<String> = emptyList(),
    /** Its own next session, where each of the group's titles has one. */
    val party: PartyDto? = null,
    /** The user's own playlist of the list this is the group's copy of. */
    val ownId: String? = null)

@Serializable internal data class ReachDto(val name: String = "", val parts: Int = 0, val of: Int = 0)
@Serializable internal data class TitleRefDto(val id: String, val name: String = "")
@Serializable internal data class GroupMarkDto(val itemIds: List<String>, val watched: Boolean, val groupIds: List<String>? = null)
@Serializable internal data class GroupMarkOutDto(val groupIds: List<String> = emptyList())
@Serializable internal data class GroupSessionDto(val sessionId: String)
@Serializable internal data class IncomingDto(val id: String, val fromId: String, val fromName: String = "", val seriesId: String, val seriesName: String = "", val groupId: String? = null, val willSee: List<String> = emptyList(), val at: String? = null, val schedule: ScheduleDto? = null, val titles: List<TitleRefDto>? = null, val groupName: String = "")
@Serializable internal data class GroupNameDto(val name: String)
@Serializable internal data class VoteDto(val yes: Boolean)
@Serializable internal data class OutgoingDto(val id: String, val to: String = "", val seriesId: String, val seriesName: String = "", val groupId: String? = null, val at: String? = null, val titles: List<TitleRefDto>? = null)
@Serializable internal data class PartnersDto(val groups: List<GroupDto> = emptyList(), val incoming: List<IncomingDto> = emptyList(), val outgoing: List<OutgoingDto> = emptyList())
@Serializable internal data class AskDto(val toUserId: String?, val toName: String?, val seriesId: String, val seriesName: String, val groupId: String?, val schedule: ScheduleDto? = null, val titles: List<TitleRefDto>? = null, val batch: String? = null, val name: String? = null)
@Serializable internal data class ProgressDto(val groupId: String, val userId: String, val userName: String = "", val watched: List<String> = emptyList(), val last: String? = null, val nextId: String? = null, val runId: String? = null)
@Serializable internal data class TitleStandingDto(val id: String, val order: List<String> = emptyList(), val mine: List<String> = emptyList(), val episodes: Boolean = false, val progress: List<ProgressDto> = emptyList())
@Serializable internal data class GroupTitlesDto(val titles: List<TitleStandingDto> = emptyList(), val cards: List<ItemDto> = emptyList())
@Serializable internal data class TogetherDto(val itemId: String, val groupId: String)
@Serializable internal data class TogetherOutDto(val markedFor: List<String> = emptyList())
@Serializable internal data class WatchedWithDto(val itemIds: List<String>, val present: List<String>)
@Serializable internal data class WatchedWithOutDto(val countedFor: List<String> = emptyList())
@Serializable internal data class InviteDto(val id: String, val fromUserId: String, val fromName: String = "", val groupId: String, val itemId: String? = null, val itemName: String? = null, val at: String? = null)
@Serializable internal data class PartyLaterDto(val minutes: Int)
@Serializable internal data class PartyCantDto(val cant: Boolean)
@Serializable internal data class PartySessionDto(val sessionId: String)
@Serializable internal class PartyEmptyDto
@Serializable internal data class InvitePostDto(val userIds: List<String>, val groupId: String, val itemId: String?, val itemName: String?)

/** The Companion plugin's watch partners and privacy (`/Raven/Partners`, `/Raven/Privacy`); outside the OpenAPI contract test. */
internal class JellyfinPartners(private val client: JellyfinClient) {

    suspend fun privacy(): Privacy = call { client.get("Raven", "Privacy") }.decode<PrivacyDto>().let { Privacy(it.private, it.byAdmin) }

    suspend fun setPrivacy(on: Boolean): Privacy = call {
        client.http.put(client.url("Raven", "Privacy")) { json(PrivacyPutDto(on)) }
    }.decode<PrivacyDto>().let { Privacy(it.private, it.byAdmin) }

    suspend fun people(): List<UserRef> = call { client.get("Raven", "Partners", "People") }.decode<List<PeopleDto>>().map { UserRef(normalizeId(it.id), it.name) }

    suspend fun list(): PartnersInfo = call { client.get("Raven", "Partners") }.decode<PartnersDto>().let { d ->
        PartnersInfo(
            d.groups.flatMap { it.toModels() },
            d.incoming.map {
                IncomingRequest(
                    normalizeId(it.id), normalizeId(it.fromId), it.fromName, normalizeId(it.seriesId), it.seriesName, it.groupId?.let(::normalizeId), it.willSee, ms(it.at), it.schedule?.toModel(),
                    titles(it.titles, it.seriesId, it.seriesName), it.groupName,
                )
            },
            d.outgoing.map { it.toModel() },
        )
    }

    suspend fun playing(itemId: String): List<WatchGroup> =
        call { client.get("Raven", "Partners", "Playing", itemId) }.decode<List<GroupDto>>().flatMap { it.toModels() }

    suspend fun ask(
        toUserId: String?, toName: String?, seriesId: String, seriesName: String, groupId: String?,
        schedule: dev.raven.core.partners.GroupSchedule? = null, titles: List<dev.raven.core.partners.GroupTitle>? = null, batch: String? = null, name: String? = null,
    ): OutgoingRequest = call {
        client.http.post(client.url("Raven", "Partners", "Requests")) {
            json(AskDto(toUserId, toName?.trim(), seriesId, seriesName, groupId?.let(::whole), schedule?.toDto(), titles?.map { TitleRefDto(it.id, it.name) }, batch, name))
        }
    }.decode<OutgoingDto>().toModel()

    /** Adds a title to the group (any member may). */
    suspend fun addTitle(groupId: String, titleId: String, name: String) {
        call { client.http.post(client.url("Raven", "Partners", "Groups", whole(groupId), "Titles")) { json(TitleRefDto(titleId, name)) } }
    }

    /** Names the group for everyone in it (any member may); empty takes its name away. */
    suspend fun rename(groupId: String, name: String) {
        call { client.http.put(client.url("Raven", "Partners", "Groups", whole(groupId), "Name")) { json(GroupNameDto(name)) } }
    }

    /** Removes a title from the group (any member may; a group keeps at least one); only its broadcast schedule, or the group's own pace, where [groupId] says which. */
    suspend fun removeTitle(groupId: String, titleId: String) {
        call { 
            client.http.delete(
                client.url(
                    "Raven", "Partners", "Groups", whole(groupId), "Titles", titleId,
                    query = if (dev.raven.core.partners.GroupIds.title(groupId) == null) emptyMap() else mapOf("broadcast" to dev.raven.core.partners.GroupIds.isBroadcast(groupId)),
                ),
            ) { with(client) { auth() } }
        }
    }

    /** Marks [itemIds] watched (or not) for the user in each of [groupIds]' own records only; returns the groups marked. */
    suspend fun mark(groupIds: List<String>, itemIds: List<String>, watched: Boolean): List<String> =
        call { client.http.post(client.url("Raven", "Partners", "Mark")) { json(GroupMarkDto(itemIds, watched, groupIds)) } }
            .decode<GroupMarkOutDto>().groupIds.map(::normalizeId)

    /** Where the user stopped [itemId] watching it for group [groupId] (0: clear). */
    suspend fun resume(groupId: String, itemId: String, positionMs: Long) {
        call { client.http.put(client.url("Raven", "Partners", "Groups", groupId, "Resume")) { json(ResumePutDto(itemId, positionMs)) } }
    }

    /** Passes the break after [afterId] in one of the group's playlists for everyone in it, or brings it back. */
    suspend fun passBreak(groupId: String, afterId: String, passed: Boolean) {
        call { client.http.put(client.url("Raven", "Partners", "Groups", groupId, "Break")) { json(GroupBreakDto(afterId, passed)) } }
    }

    /** Says live (SyncPlay) session [sessionId] was started for group [groupId]: what it plays to the end counts for the group. */
    suspend fun sessionFor(groupId: String, sessionId: String) {
        call { client.http.put(client.url("Raven", "Partners", "Groups", groupId, "Session")) { json(GroupSessionDto(sessionId)) } }
    }

    /** Asks the group to change its schedule (it takes effect once more than half agree). */
    suspend fun proposeSchedule(groupId: String, schedule: dev.raven.core.partners.GroupSchedule) {
        call { client.http.post(client.url("Raven", "Partners", "Groups", whole(groupId), "Schedule")) { json(schedule.toDto()) } }
    }

    /** Says yes or no to the group's waiting schedule change. */
    suspend fun voteSchedule(groupId: String, changeId: String, yes: Boolean) {
        call { client.http.post(client.url("Raven", "Partners", "Groups", whole(groupId), "Schedule", changeId, "Vote")) { json(VoteDto(yes)) } }
    }

    suspend fun accept(id: String): WatchGroup = call { client.http.post(client.url("Raven", "Partners", "Requests", id, "Accept")) { with(client) { auth() } } }.decode<GroupDto>().toModels().first()

    suspend fun decline(id: String) {
        call { client.http.post(client.url("Raven", "Partners", "Requests", id, "Decline")) { with(client) { auth() } } }
    }

    suspend fun cancel(id: String) {
        call { client.http.delete(client.url("Raven", "Partners", "Requests", id)) { with(client) { auth() } } }
    }

    suspend fun leave(groupId: String) {
        call { client.http.delete(client.url("Raven", "Partners", "Groups", whole(groupId))) { with(client) { auth() } } }
    }

    /** The group's own numbers, by this device's days; [me] is the user, told apart from the others. */
    suspend fun stats(groupId: String, offsetMs: Long, me: String?): dev.raven.core.stats.GroupStats =
        call { client.get("Raven", "Partners", "Groups", whole(groupId), "Stats", query = mapOf("offsetMinutes" to offsetMs / 60_000)) }.decode<GroupStatsDto>().let { d ->
            dev.raven.core.stats.GroupStats(
                sinceMs = ms(d.since), parts = d.parts, watchedMs = d.watchedMs, together = d.together, togetherMs = d.togetherMs, togetherDays = d.togetherDays, weekday = d.weekday,
                titles = d.titles.map { dev.raven.core.stats.GroupTitleStats(normalizeId(it.id), it.name, it.parts, it.everyone, it.some, it.broadcast) },
                people = d.members.map { m -> normalizeId(m.id).let { id -> dev.raven.core.stats.GroupPersonStats(id.takeIf { it != me?.let(::normalizeId) }, m.name, m.parts) } },
            )
        }

    private fun ProgressDto.toModel() =
        PartnerProgress(runId ?: normalizeId(groupId), normalizeId(userId), userName, watched.map(::normalizeId).toSet(), last, nextId?.let(::normalizeId))

    /** All the user's group titles in one answer (Companion feature `standings`). */
    suspend fun standings(): dev.raven.core.partners.GroupTitles =
        client.get("Raven", "Home", "Together").decode<GroupTitlesDto>().let { all ->
            dev.raven.core.partners.GroupTitles(
                all.titles.map { t ->
                    dev.raven.core.partners.TitleStanding(normalizeId(t.id), t.order.map(::normalizeId), t.mine.map(::normalizeId).toSet(), t.episodes, t.progress.map { it.toModel() })
                },
                all.cards.map { it.toMediaItem() },
            )
        }

    suspend fun progress(seriesId: String): List<PartnerProgress> = try {
        client.get("Raven", "Partners", "Progress", query = mapOf("seriesId" to seriesId)).decode<List<ProgressDto>>().map { it.toModel() }
    } catch (e: ClientRequestException) {
        // No Companion plugin (or an older one): nobody to keep in step with.
        if (e.response.status == HttpStatusCode.NotFound) emptyList() else throw e
    }

    suspend fun together(itemId: String, groupId: String): List<String> =
        call { client.http.post(client.url("Raven", "Partners", "Together")) { json(TogetherDto(itemId, groupId)) } }.decode<TogetherOutDto>().markedFor.map(::normalizeId)

    /** "Watching in the same room": [itemIds] watched with group [groupId]'s members [present] (the user counts as there). */
    suspend fun watchedWith(groupId: String, itemIds: List<String>, present: List<String>): List<String> =
        call { client.http.post(client.url("Raven", "Partners", "Groups", groupId, "Watched")) { json(WatchedWithDto(itemIds, present)) } }
            .decode<WatchedWithOutDto>().countedFor.map(::normalizeId)

    /** Invites people to a watch-together group (`/Raven/Together/Invites`); always "sent". */
    suspend fun invite(groupId: String, userIds: List<String>, itemId: String?, itemName: String?) {
        call { client.http.post(client.url("Raven", "Together", "Invites")) { json(InvitePostDto(userIds, groupId, itemId, itemName)) } }
    }

    /** The signed-in user's open watch-together invites (none without a plugin that has them). */
    suspend fun invites(): List<dev.raven.core.partners.WatchInvite> = try {
        client.get("Raven", "Together", "Invites").decode<List<InviteDto>>().map {
            dev.raven.core.partners.WatchInvite(it.id, normalizeId(it.fromUserId), it.fromName, it.groupId, it.itemId?.let(::normalizeId), it.itemName, ms(it.at))
        }
    } catch (e: ClientRequestException) {
        if (e.response.status == HttpStatusCode.NotFound) emptyList() else throw e
    }

    suspend fun dismissInvite(id: String) {
        call { client.http.delete(client.url("Raven", "Together", "Invites", id)) { with(client) { auth() } } }
    }

    private inline fun <reified T> io.ktor.client.request.HttpRequestBuilder.json(body: T) {
        with(client) { auth() }
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    private suspend fun call(block: suspend () -> HttpResponse): HttpResponse = try {
        block()
    } catch (e: ClientRequestException) {
        val why = runCatching { dev.raven.core.companion.CompanionSaid.said(e.response.bodyAsText()) }.getOrNull()
        throw dev.raven.core.words.WordsException(why ?: dev.raven.core.words.words("server_refused_request", e.response.status.value))
    }

    private suspend inline fun <reified T> HttpResponse.decode(): T = unpacked()

    /** What's the whole group's goes by its own id ([dev.raven.core.partners.GroupIds]). */
    private fun whole(groupId: String) = dev.raven.core.partners.GroupIds.whole(groupId)

    private fun ms(iso: String?) = iso?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() } ?: 0L

    /** The group once for each of its titles, with the progress in it ([WatchGroup]). */
    private fun GroupDto.toModels(): List<WatchGroup> {
        val group = WatchGroup(
            normalizeId(id), normalizeId(seriesId), seriesName, others.map { UserRef(normalizeId(it.id), it.name) }, ms(since),
            schedule?.toModel(),
            pending?.let { dev.raven.core.partners.ScheduleChange(it.id, it.fromName, it.proposed.toModel(), it.yes, it.no, it.voted, ms(it.at)) },
            lockedFromId?.let(::normalizeId), opensAt?.let(::ms), opensDay, togetherFromId?.let(::normalizeId),
            ownRecord = if (record) mine.orEmpty().map(::normalizeId).toSet() else null,
            party = party?.toModel(), name = name,
        )
        val each = titles.orEmpty()
        val all = each.map { it.toModel() }
        if (each.isEmpty()) return listOf(group)
        return each.zip(all) { dto, title ->
            group.copy(
                id = dto.runId ?: group.id, seriesId = title.id, seriesName = title.name,
                lockedFromId = title.lockedFromId, opensAtMs = title.opensAtMs, opensDay = title.opensDay, togetherFromId = title.togetherFromId,
                ownRecord = if (record) dto.mine.map(::normalizeId).toSet() else null,
                resume = dto.resume.associate { normalizeId(it.itemId) to dev.raven.core.partners.GroupResume(it.positionMs, ms(it.at)) },
                finished = dto.finished.associate { normalizeId(it.itemId) to dev.raven.core.partners.GroupFinish(it.at?.let(::ms), it.waiting) },
                breaksPassed = dto.breaksPassed.map(::normalizeId).toSet(),
                party = if (group.schedule?.party?.separate == true) dto.party?.toModel() else group.party,
                titleList = listOf(title), groupTitles = if (all.size > 1) all else emptyList(),
            )
        }
    }

    private fun TitleDto.toModel() = dev.raven.core.partners.GroupTitle(
        normalizeId(id), name, lockedFromId?.let(::normalizeId), opensAt?.let(::ms), opensDay, togetherFromId?.let(::normalizeId),
        reach.map { r -> dev.raven.core.partners.MemberReach(r.name, r.parts, r.of) }, opensOn, order?.map(::normalizeId), broadcastYear, ownId?.let(::normalizeId),
    )

    private fun titles(dtos: List<TitleRefDto>?, seriesId: String, seriesName: String) =
        dtos?.takeIf { it.isNotEmpty() }?.map { dev.raven.core.partners.GroupTitle(normalizeId(it.id), it.name) }
            ?: listOf(dev.raven.core.partners.GroupTitle(normalizeId(seriesId), seriesName))

    private fun ScheduleDto.toModel() = toScheduleModel()

    private fun dev.raven.core.partners.GroupSchedule.toDto() =
        ScheduleDto(
            cadence, day, hour, minute, softLock, together = together, party = party?.toDto(), locked = locked,
            weekdays = weekdays, everyWeeks = everyWeeks, everyDays = everyDays, monthDay = monthDay, perRelease = perRelease,
            firstLocked = firstLocked, sequential = sequential, titleOrder = titleOrder, broadcasts = broadcasts.map { BroadcastStartDto(it.key, it.value, it.key in carry) },
        )

    // ---- Live Group Sessions (Companion feature `party`; "party" in the API) ----
    // By the whole of the group's id: it names the title, where each has a session of its own.

    /** The group's next (or current) watch party; null when it has none (or the server doesn't have them). */
    suspend fun party(groupId: String): dev.raven.core.partners.WatchParty? = try {
        val r = client.get("Raven", "Partners", "Groups", groupId, "Party")
        if (r.status == HttpStatusCode.NoContent) null else r.bodyAsText().takeIf { it.isNotBlank() && it != "null" }?.let { JellyfinJson.decodeFromString<PartyDto>(it).toModel() }
    } catch (e: ClientRequestException) {
        if (e.response.status == HttpStatusCode.NotFound) null else throw e
    }

    suspend fun partyLater(groupId: String, minutes: Int): dev.raven.core.partners.WatchParty? =
        partyCall { client.http.post(client.url("Raven", "Partners", "Groups", groupId, "Party", "Later")) { json(PartyLaterDto(minutes)) } }

    suspend fun partySkip(groupId: String): dev.raven.core.partners.WatchParty? =
        partyCall { client.http.post(client.url("Raven", "Partners", "Groups", groupId, "Party", "Skip")) { json(PartyEmptyDto()) } }

    suspend fun partyCantMake(groupId: String, cant: Boolean): dev.raven.core.partners.WatchParty? =
        partyCall { client.http.post(client.url("Raven", "Partners", "Groups", groupId, "Party", "CantMake")) { json(PartyCantDto(cant)) } }

    suspend fun partyVote(groupId: String, requestId: String, yes: Boolean): dev.raven.core.partners.WatchParty? =
        partyCall { client.http.post(client.url("Raven", "Partners", "Groups", groupId, "Party", "Requests", requestId, "Vote")) { json(VoteDto(yes)) } }

    suspend fun partyJoin(groupId: String): dev.raven.core.partners.PartyJoin =
        call { client.http.post(client.url("Raven", "Partners", "Groups", groupId, "Party", "Join")) { json(PartyEmptyDto()) } }
            .decode<PartyJoinDto>().let { dev.raven.core.partners.PartyJoin(it.start, it.sessionId, it.partId?.let(::normalizeId), it.runId) }

    /** The group's next session plays the title [groupId] names. */
    suspend fun partyTitle(groupId: String): dev.raven.core.partners.WatchParty? =
        partyCall { client.http.put(client.url("Raven", "Partners", "Groups", groupId, "Party", "Title")) { json(PartyEmptyDto()) } }

    suspend fun partyChoices(groupId: String): List<dev.raven.core.partners.PartyOption> =
        client.get("Raven", "Partners", "Groups", groupId, "Party", "Choices").decode<List<PartyOptionDto>>().map { it.toModel() }

    /** The group's next session plays [partId] of the title [runId] names. */
    suspend fun partyPart(runId: String, partId: String): dev.raven.core.partners.WatchParty? =
        partyCall { client.http.put(client.url("Raven", "Partners", "Groups", runId, "Party", "Part")) { json(PartyPartDto(partId)) } }

    suspend fun partySession(groupId: String, sessionId: String) {
        call { client.http.put(client.url("Raven", "Partners", "Groups", groupId, "Party", "Session")) { json(PartySessionDto(sessionId)) } }
    }

    private suspend fun partyCall(response: suspend () -> HttpResponse): dev.raven.core.partners.WatchParty? =
        call { response() }.bodyAsText().takeIf { it.isNotBlank() && it != "null" }?.let { JellyfinJson.decodeFromString<PartyDto>(it).toModel() }

    private fun OutgoingDto.toModel() = OutgoingRequest(normalizeId(id), to, normalizeId(seriesId), seriesName, groupId?.let(::normalizeId), ms(at), titles(titles, seriesId, seriesName))
}

@Serializable
internal data class GroupTitleStatsDto(val id: String, val name: String = "", val parts: Int = 0, val everyone: Int = 0, val some: Int = 0, val broadcast: Boolean = false)

@Serializable
internal data class GroupMemberStatsDto(val id: String, val name: String = "", val parts: Int = 0)

@Serializable
internal data class GroupStatsDto(
    val since: String? = null, val parts: Int = 0, val watchedMs: Long = 0, val together: Int = 0, val togetherMs: Long = 0, val togetherDays: Int = 0, val weekday: Int? = null,
    val titles: List<GroupTitleStatsDto> = emptyList(), val members: List<GroupMemberStatsDto> = emptyList(),
)
