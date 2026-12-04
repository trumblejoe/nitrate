package dev.nitrate.core.family

import dev.nitrate.core.jellyfin.ClientIdentity
import dev.nitrate.core.jellyfin.JellyfinClient
import dev.nitrate.core.jellyfin.SessionStorage
import dev.nitrate.core.jellyfin.StoredSession
import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.playback.PlaybackSettingsRepository
import dev.nitrate.core.playback.caps
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Companion's children's time as the apps read and send it (the plugin's own JSON, PascalCase outside the limits). */
class FamilyClientTest {
    private val sent = mutableListOf<Pair<String, String?>>()
    private val engine = MockEngine { request ->
        val path = request.url.encodedPath
        val body = (request.body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString()
        sent += "${request.method.value} $path?${request.url.encodedQuery}" to body
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        when {
            path.endsWith("/Users/AuthenticateByName") -> respond("""{"User":{"Id":"$USER","Name":"joe"},"AccessToken":"tok"}""", headers = json)
            path.endsWith("/Nitrate/Family/Limits") -> respond("""{"mia":{"Name":"Mia","Limits":{"schoolDayMinutes":45,"bedtime":1140}},"bad":{"Name":"X","Limits":null}}""", headers = json)
            path.endsWith("/Nitrate/Family/Children") -> respond("""[{"UserId":"$USER","UserName":"Kids","ProfileId":"leo","Name":"Leo","Limits":{"weekendMinutes":120}}]""", headers = json)
            path.contains("/Nitrate/Family/") -> respond("""{"WatchedMs":3000000,"ExtraMs":900000,"FreeUntilMorning":false,"UsedOneMore":true,"Devices":{"tv":3000000}}""", headers = json)
            else -> respond("{}", headers = json)
        }
    }
    private val settings = object : PlaybackSettingsRepository {
        override val settings = MutableStateFlow(PlaybackSettings())
        override suspend fun current() = settings.value
        override suspend fun update(transform: (PlaybackSettings) -> PlaybackSettings) {}
    }
    private val sessions = object : SessionStorage {
        override suspend fun load(): StoredSession? = null
        override suspend fun save(session: StoredSession) {}
        override suspend fun clear() {}
    }
    private val server = JellyfinClient(engine, ClientIdentity("Nitrate", "1", "dev", "Test"), sessions, { caps() }, settings)

    @Test fun readsLimitsChildrenAndDays() = runBlocking {
        server.login("http://jf", "joe", "pw")
        val mine = server.familyLimits()
        assertEquals(setOf("mia"), mine.keys)
        assertEquals("Mia" to ChildLimits(schoolDayMinutes = 45, bedtime = 1140), mine["mia"])
        val leo = server.familyChildren().single()
        assertEquals("Leo", leo.name)
        assertEquals(120, leo.limits.weekendMinutes)
        assertEquals(USER_DASHED, leo.userId)
        val day = server.familyDay(null, "mia", "2026-12-04")
        assertEquals(FamilyDay(3_000_000, 900_000, false, true, mapOf("tv" to 3_000_000L)), day)
        assertTrue(sent.last().first.contains("day=2026-12-04"))
    }

    @Test fun sendsMinutesTimeAndLimitsNeverAPin() = runBlocking {
        server.login("http://jf", "joe", "pw")
        server.reportFamilyDay("mia", "2026-12-04", "tv:1", 60_000, usedOneMore = false, oneMoreMs = 0)
        val report = Json.parseToJsonElement(sent.last().second!!).jsonObject
        assertEquals("2026-12-04", report["Day"]!!.jsonPrimitive.content)
        assertEquals("tv1", report["DeviceId"]!!.jsonPrimitive.content)
        assertEquals("60000", report["WatchedMs"]!!.jsonPrimitive.content)
        server.giveFamilyTime(USER_DASHED, "mia", "2026-12-04", 15)
        assertTrue(sent.last().first.startsWith("POST /Nitrate/Family/Give/mia?userId=$USER"))
        assertEquals("15", Json.parseToJsonElement(sent.last().second!!).jsonObject["Minutes"]!!.jsonPrimitive.content)
        server.saveFamilyLimits(USER_DASHED, "mia", "Mia", ChildLimits(bedtime = 1200))
        val put = Json.parseToJsonElement(sent.last().second!!).jsonObject
        assertEquals("Mia", put["Name"]!!.jsonPrimitive.content)
        assertEquals("1200", put["Limits"]!!.jsonObject["bedtime"]!!.jsonPrimitive.content)
        server.saveFamilyLimits(USER_DASHED, "mia", "Mia", null)
        assertTrue(sent.last().first.startsWith("DELETE /Nitrate/Family/Limits/mia"))
        assertTrue(sent.none { (_, body) -> body?.contains("pin", ignoreCase = true) == true })
    }

    private companion object {
        const val USER = "0123456789abcdef0123456789abcdef"
        const val USER_DASHED = "01234567-89ab-cdef-0123-456789abcdef"
    }
}
