package dev.nitrate.core.jellyfin

import dev.nitrate.core.account.ComeBack
import dev.nitrate.core.account.DeviceKeys
import dev.nitrate.core.account.TrustedDevice
import dev.nitrate.core.model.SessionState
import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.playback.PlaybackSettingsRepository
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A device whose sign-in the server refused comes back with its key; a passing refusal costs nothing. */
class ComeBackTest {
    private val home = "http://192.168.1.20:8096"
    private val away = "https://media.example.net"
    private val user = "0f8fad5b-d9cb-469f-a165-70867728950e"
    private val mom = StoredSession(home, "old", user, "mom", "Home", localUrl = home, remoteUrl = away, serverId = "srv", primary = true)

    private var goodToken = "new"
    private var me = HttpStatusCode.OK
    private var answer = """{"State":"Waiting"}"""
    private var hasCompanion = true
    private val asked = mutableListOf<String>()
    private var proof: Pair<String, ByteArray>? = null

    private class Keys : DeviceKeys {
        val pairs = mutableMapOf<String, KeyPair>()
        override fun publicKey(account: String, make: Boolean): ByteArray? =
            (if (make) pairs.getOrPut(account) { KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair() } else pairs[account])?.public?.encoded
        override fun sign(account: String, message: ByteArray): ByteArray? = pairs[account]?.let { p ->
            Signature.getInstance("SHA256withECDSA").run { initSign(p.private); update(message); sign() }
        }
        override fun forget(account: String) { pairs.remove(account) }
    }

    private val keys = Keys()
    private val storage = MemorySessionStorage(listOf(mom))
    private val settings = object : PlaybackSettingsRepository {
        override val settings = MutableStateFlow(PlaybackSettings())
        override suspend fun current() = settings.value
        override suspend fun update(transform: (PlaybackSettings) -> PlaybackSettings) { settings.value = transform(settings.value) }
    }

    private val engine = MockEngine { request ->
        val path = request.url.encodedPath
        fun json(text: String, status: HttpStatusCode = HttpStatusCode.OK) = respond(text, status, headersOf(HttpHeaders.ContentType, "application/json"))
        // Away from home: only the public address answers.
        if (request.url.host != "media.example.net") throw java.net.ConnectException("away")
        asked += "${request.method.value} $path"
        val token = Regex("Token=\"([^\"]*)\"").find(request.headers["Authorization"].orEmpty())?.groupValues?.get(1)
        when {
            path == "/System/Info/Public" -> json("""{"Id":"srv","ServerName":"Home"}""")
            path == "/Users/Me" -> when {
                me != HttpStatusCode.OK -> json("{}", me)
                token == goodToken -> json("""{"Id":"$user","Name":"mom"}""")
                else -> json("{}", HttpStatusCode.Unauthorized)
            }
            !hasCompanion && path.startsWith("/Nitrate") -> json("{}", HttpStatusCode.NotFound)
            path == "/Nitrate/Trusted/Nonce" -> { assertEquals(null, token); json("""{"Nonce":"n-1"}""") }
            path == "/Nitrate/Trusted/Return" -> {
                val body = JellyfinJson.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
                proof = body.getValue("Nonce").jsonPrimitive.content to Base64.getDecoder().decode(body.getValue("Signature").jsonPrimitive.content)
                json(answer)
            }
            else -> json("{}")
        }
    }

    private fun client() = JellyfinClient(engine, ClientIdentity("Nitrate TV", "1.0", "tv-1", "Living room TV"), storage, { error("not asked") }, settings, deviceKeys = keys)

    @Test fun waitsThenComesBackWithItsAddressesKept() = runBlocking {
        val client = client()
        assertEquals(SessionState.EXPIRED, client.restoreSession())
        val public = keys.publicKey(mom.key, make = true)!!
        assertEquals(ComeBack.WAITING, client.comeBack(mom.key))
        // The proof is over exactly what the Companion checks, with the key it was left.
        val (nonce, signature) = proof!!
        val good = Signature.getInstance("SHA256withECDSA").run {
            initVerify(java.security.KeyFactory.getInstance("EC").generatePublic(java.security.spec.X509EncodedKeySpec(public)))
            update("nitrate-return-v1\n0f8fad5bd9cb469fa16570867728950e\ntv-1\n$nonce".encodeToByteArray())
            verify(signature)
        }
        assertTrue(good)
        answer = """{"State":"Done","AccessToken":"new"}"""
        assertEquals(ComeBack.BACK, client.comeBack(mom.key))
        assertEquals(mom.copy(accessToken = "new"), storage.load())
        assertEquals(SessionState.VALID, client.switchAccount(mom.key))
    }

    @Test fun aSignInThatWorksAfterAllIsKept() = runBlocking {
        goodToken = "old"
        assertEquals(ComeBack.BACK, client().comeBack(mom.key))
        assertFalse(asked.any { "Trusted" in it })
    }

    @Test fun onlyA401MeansSignedOut() = runBlocking {
        goodToken = "old"
        for (passing in listOf(HttpStatusCode.Forbidden, HttpStatusCode.BadGateway)) {
            me = passing
            assertEquals(SessionState.UNREACHABLE, client().restoreSession())
            assertEquals(ComeBack.AWAY, client().comeBack(mom.key))
        }
        me = HttpStatusCode.OK
        assertEquals(SessionState.VALID, client().restoreSession())
    }

    @Test fun aSignInLostWhileOpenIsNoticed() = runBlocking {
        goodToken = "old"
        val client = client()
        client.restoreSession()
        var refused = 0
        client.refusedListener = { refused++ }
        me = HttpStatusCode.Forbidden
        client.checkSession()
        assertEquals(0, refused)
        me = HttpStatusCode.OK
        goodToken = "new"
        client.checkSession()
        assertEquals(1, refused)
    }

    @Test fun withoutAKeyOrTheCompanionItSignsInAsUsual() = runBlocking {
        assertEquals(ComeBack.NOT_TRUSTED, client().comeBack(mom.key))
        assertFalse(asked.any { "Trusted" in it })
        keys.publicKey(mom.key, make = true)
        hasCompanion = false
        assertEquals(ComeBack.NOT_TRUSTED, client().comeBack(mom.key))
        assertEquals("old", storage.load()?.accessToken)
    }

    @Test fun signingOutLeavesNothingToComeBackWith() = runBlocking {
        goodToken = "old"
        val client = client()
        client.restoreSession()
        client.trustThisDevice()
        assertTrue("PUT /Nitrate/Trusted/Mine" in asked)
        assertTrue(mom.key in keys.pairs)
        client.logout()
        // Told while its sign-in still works.
        assertTrue(asked.indexOf("DELETE /Nitrate/Trusted/Mine") in 0 until asked.indexOf("POST /Sessions/Logout"))
        assertFalse(mom.key in keys.pairs)
    }

    @Test fun administratorsHearOfWaitingAndLatelyReturnedDevices() {
        val quiet = TrustedDevice("u", "mom", "a", "TV", "Nitrate TV", auto = true, canAuto = true, returnedAtMs = 1, returnedAlone = true)
        val now = 10L * 24 * 60 * 60_000
        val devices = listOf(quiet, quiet.copy(deviceId = "b", returnedAtMs = now - 1), quiet.copy(deviceId = "c", askedAtMs = 5), quiet.copy(deviceId = "d", askedAtMs = 5, approved = true))
        assertEquals(listOf("b", "c"), TrustedDevice.news(devices, now).map { it.deviceId })
    }
}
