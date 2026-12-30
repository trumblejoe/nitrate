package dev.raven.core.jellyfin

import dev.raven.core.model.Person
import dev.raven.core.playback.PlaybackSettings
import dev.raven.core.playback.PlaybackSettingsRepository
import dev.raven.core.playback.caps
import dev.raven.core.search.CloseMatches
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Close matches come from the Companion as ids and people; without its feature nothing is asked. */
class CloseMatchesClientTest {
    private val asked = mutableListOf<String>()
    private var features = "\"closematches\""

    private val engine = MockEngine { request ->
        val path = request.url.encodedPath
        synchronized(asked) { asked += path }
        respond(
            when (path) {
                "/Raven/Companion" -> """{"Version":"1","Features":[$features]}"""
                "/Raven/Search/Close" -> """{"Titles":["bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb","dddddddd-dddd-dddd-dddd-dddddddddddd"],"People":[{"Id":"cccccccc-cccc-cccc-cccc-cccccccccccc","Name":"Sigourney Weaver","ImageTag":"t"}]}"""
                else -> """{"Items":[{"Id":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb","Name":"Alien","Type":"Movie"}]}"""
            },
            HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
        )
    }

    private val settings = object : PlaybackSettingsRepository {
        override val settings = MutableStateFlow(PlaybackSettings())
        override suspend fun current() = settings.value
        override suspend fun update(transform: (PlaybackSettings) -> PlaybackSettings) { settings.value = transform(settings.value) }
    }

    private fun client() = JellyfinClient(
        engine, ClientIdentity("Raven", "1.0", "dev1", "Test"),
        MemorySessionStorage(listOf(StoredSession("http://jf.example:8096", "token", "user-1", "sam"))), { caps() }, settings,
    ).also { runBlocking { it.restoreSession() } }

    @Test fun titlesBecomeCardsAndPeopleKeepTheirPicture() = runBlocking {
        val close = client().closeMatches(" alein ")
        // (One the server no longer gives this person is simply left out.)
        assertEquals(listOf("Alien"), close.titles.map { it.name })
        assertEquals(listOf(Person("cccccccc-cccc-cccc-cccc-cccccccccccc", "Sigourney Weaver", null, "t")), close.people)
    }

    @Test fun nothingIsAskedWithoutTheFeatureOrEnoughLetters() = runBlocking {
        assertEquals(CloseMatches(), client().closeMatches("al"))
        features = ""
        assertEquals(CloseMatches(), client().closeMatches("alein"))
        assertTrue(asked.none { it == "/Raven/Search/Close" })
    }
}
