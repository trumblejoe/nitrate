package dev.nitrate.core.jellyfin

import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.playback.PlaybackSettingsRepository
import dev.nitrate.core.playback.caps
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A frame cutout comes with its scene (the frame, blurred by the Companion) and its place in it; a backdrop's has none. */
class CutoutScenesTest {
    private val owner = "1".repeat(32)
    private val frame = "a".repeat(32)
    private val backdrop = "b".repeat(32)

    private val engine = MockEngine { request ->
        val body = when (request.url.encodedPath) {
            "/Nitrate/Companion" -> """{"Version":"1","Features":["cutouts"]}"""
            "/Nitrate/Cutouts/$owner" -> """{"Cutouts":[{"Id":"$frame","Kind":"frame","Width":400,"Height":800,"Place":{"Left":0.25,"Top":0.1,"Width":0.3,"Height":0.9}},{"Id":"$backdrop","Kind":"backdrop","Width":400,"Height":800}],"Making":false}"""
            else -> "{}"
        }
        respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
    }

    private val settings = object : PlaybackSettingsRepository {
        override val settings = MutableStateFlow(PlaybackSettings())
        override suspend fun current() = settings.value
        override suspend fun update(transform: (PlaybackSettings) -> PlaybackSettings) { settings.value = transform(settings.value) }
    }

    @Test fun aFrameCarriesItsScene() = runBlocking {
        val client = JellyfinClient(
            engine, ClientIdentity("Nitrate", "1.0", "dev1", "Test"),
            MemorySessionStorage(listOf(StoredSession("http://jf.example:8096", "token", "user-1", "sam"))), { caps() }, settings,
        ).also { it.restoreSession() }
        val answer = client.titleCutouts(owner)
        assertEquals(2, answer.pictures.size)
        val scene = answer.scenes[answer.pictures[0]]!!
        assertEquals("http://jf.example:8096/Nitrate/Cutouts/$owner/$frame/scene", scene.url)
        assertEquals(0.25f, scene.left)
        assertEquals(0.9f, scene.height)
        assertNull(answer.scenes[answer.pictures[1]])
    }
}
