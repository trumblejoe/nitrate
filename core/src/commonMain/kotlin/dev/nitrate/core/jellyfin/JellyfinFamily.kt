package dev.nitrate.core.jellyfin

import dev.nitrate.core.family.ChildLimits
import dev.nitrate.core.family.FamilyChild
import dev.nitrate.core.family.FamilyDay
import io.ktor.client.request.delete
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

@Serializable internal data class ChildProfileDto(val name: String = "", val limits: JsonElement? = null)
@Serializable internal data class ChildListedDto(val userId: String, val userName: String = "", val profileId: String, val name: String = "", val limits: JsonElement? = null)
@Serializable internal data class ChildDayDto(val watchedMs: Long = 0, val extraMs: Long = 0, val freeUntilMorning: Boolean = false, val usedOneMore: Boolean = false, val devices: Map<String, Long> = emptyMap())
@Serializable internal data class ChildDayPostDto(val day: String, val deviceId: String, val watchedMs: Long, val usedOneMore: Boolean, val oneMoreMs: Long)
@Serializable internal data class ChildGivePostDto(val day: String, val minutes: Int?)

/**
 * The Companion's children's screen time (`/Nitrate/Family`): limits per account and display profile
 * (set by admins), each day's minutes from every device, and time given. Never a PIN. Outside the
 * OpenAPI contract test.
 */
internal class JellyfinFamily(private val client: JellyfinClient) {
    private val limitsJson = Json { ignoreUnknownKeys = true }

    private fun limitsOf(e: JsonElement?): ChildLimits? = e?.let { runCatching { limitsJson.decodeFromJsonElement(ChildLimits.serializer(), it) }.getOrNull() }

    private fun dashless(id: String) = id.replace("-", "")

    /** [userId]'s children's profiles (null: the caller's own), profile id → (name, limits). */
    suspend fun limits(userId: String?): Map<String, Pair<String, ChildLimits>> =
        client.get("Nitrate", "Family", "Limits", query = mapOf("userId" to userId?.let(::dashless))).decode<Map<String, ChildProfileDto>>()
            .mapNotNull { (id, p) -> limitsOf(p.limits)?.let { id to (p.name to it) } }.toMap()

    suspend fun children(): List<FamilyChild> =
        client.get("Nitrate", "Family", "Children").decode<List<ChildListedDto>>()
            .mapNotNull { c -> limitsOf(c.limits)?.let { FamilyChild(normalizeId(c.userId), c.userName, c.profileId, c.name, it) } }

    suspend fun save(userId: String, profileId: String, name: String, limits: ChildLimits?) {
        val url = client.url("Nitrate", "Family", "Limits", profileId, query = mapOf("userId" to dashless(userId)))
        if (limits == null) {
            client.http.delete(url) { with(client) { auth() } }
        } else {
            client.http.put(url) {
                with(client) { auth() }
                contentType(ContentType.Application.Json)
                setBody(ChildProfileDto(name, limitsJson.encodeToJsonElement(ChildLimits.serializer(), limits)))
            }
        }
    }

    suspend fun day(userId: String?, profileId: String, day: String): FamilyDay =
        client.get("Nitrate", "Family", "Day", profileId, query = mapOf("day" to day, "userId" to userId?.let(::dashless))).decode<ChildDayDto>().model()

    suspend fun report(profileId: String, day: String, deviceId: String, watchedMs: Long, usedOneMore: Boolean, oneMoreMs: Long): FamilyDay =
        client.http.post(client.url("Nitrate", "Family", "Day", profileId)) {
            with(client) { auth() }
            contentType(ContentType.Application.Json)
            setBody(ChildDayPostDto(day, deviceId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(64), watchedMs, usedOneMore, oneMoreMs))
        }.decode<ChildDayDto>().model()

    suspend fun give(userId: String?, profileId: String, day: String, minutes: Int?): FamilyDay =
        client.http.post(client.url("Nitrate", "Family", "Give", profileId, query = mapOf("userId" to userId?.let(::dashless)))) {
            with(client) { auth() }
            contentType(ContentType.Application.Json)
            setBody(ChildGivePostDto(day, minutes))
        }.decode<ChildDayDto>().model()

    private suspend inline fun <reified T> io.ktor.client.statement.HttpResponse.decode(): T = JellyfinJson.decodeFromString(bodyAsText())

    private fun ChildDayDto.model() = FamilyDay(watchedMs, extraMs, freeUntilMorning, usedOneMore, devices)
}
