package dev.nitrate.core.jellyfin

import dev.nitrate.core.account.ComeBack
import dev.nitrate.core.account.DeviceKeys
import dev.nitrate.core.account.TrustedDevice
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.plugins.ResponseException
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Trusted devices (Companion `/Nitrate/Trusted`): leaving this device's key while signed in, and
 * coming back with it once the sign-in is gone.
 */
@OptIn(ExperimentalEncodingApi::class)
internal class JellyfinTrusted(
    private val c: JellyfinClient,
    private val identity: ClientIdentity,
    private val sessions: SessionStorage,
    private val keys: DeviceKeys,
) {
    /** Leaves the current account's key with the server; the same key again changes nothing there. */
    suspend fun trust() {
        val account = c.accountKey ?: return
        val key = withContext(Dispatchers.IO) { keys.publicKey(account, make = true) } ?: return
        // The account may have been switched while the key was made: it must go with its own sign-in.
        if (c.accountKey != account) return
        c.http.put(c.url("Nitrate", "Trusted", "Mine")) {
            with(c) { auth() }
            contentType(ContentType.Application.Json)
            setBody(TrustPostDto(identity.deviceName, identity.clientName, Base64.encode(key)))
        }
    }

    /** Signing out on purpose: neither side keeps anything to come back with. */
    suspend fun forget(session: StoredSession, address: String) {
        val had = withContext(Dispatchers.IO) {
            (keys.publicKey(session.key, make = false) != null).also { keys.forget(session.key) }
        }
        if (!had) return
        runCatching {
            withTimeoutOrNull(FORGET_WAIT_MS) {
                c.http.delete("${address.trimEnd('/')}/Nitrate/Trusted/Mine") { header("Authorization", c.authHeader(session.accessToken)) }
            }
        }
    }

    /**
     * One try at bringing the saved account [key] back: whether its sign-in works after all, else
     * the proof. Works on the saved account alone, so an account open meanwhile isn't disturbed.
     */
    suspend fun comeBack(key: String): ComeBack {
        val session = sessions.all().firstOrNull { it.key == key } ?: return ComeBack.NOT_TRUSTED
        val address = answering(session) ?: return ComeBack.AWAY
        return try {
            if (works(address, session.accessToken)) return ComeBack.BACK
            if (withContext(Dispatchers.IO) { keys.publicKey(key, make = false) } == null) return ComeBack.NOT_TRUSTED
            val nonce = JellyfinJson.decodeFromString<ReturnNonceDto>(send(address, "Nonce") { setBody(ReturnNoncePostDto(session.userId, identity.deviceId)) }).nonce
            val proof = withContext(Dispatchers.IO) { keys.sign(key, TrustedDevice.message(session.userId, identity.deviceId, nonce)) } ?: return ComeBack.NOT_TRUSTED
            val answer = JellyfinJson.decodeFromString<ReturnResultDto>(
                send(address, "Return") { setBody(ReturnPostDto(session.userId, identity.deviceId, nonce, Base64.encode(proof), identity.version)) },
            )
            when (answer.state) {
                "Done" -> {
                    val token = answer.accessToken ?: return ComeBack.AWAY
                    // Only its token changes: its addresses and place among the accounts stay.
                    sessions.update((sessions.all().firstOrNull { it.key == key } ?: return ComeBack.NOT_TRUSTED).copy(accessToken = token))
                    ComeBack.BACK
                }
                "Waiting" -> ComeBack.WAITING
                // The nonce lapsed on the way (or the Companion was just updated): the next try has a new one.
                "Again" -> ComeBack.AWAY
                else -> ComeBack.NOT_TRUSTED
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ClientRequestException) {
            // No Companion, or one without this.
            if (e.response.status.value == 404) ComeBack.NOT_TRUSTED else ComeBack.AWAY
        } catch (e: Exception) {
            ComeBack.AWAY
        }
    }

    private suspend fun send(address: String, path: String, body: io.ktor.client.request.HttpRequestBuilder.() -> Unit): String =
        c.http.post("$address/Nitrate/Trusted/$path") {
            contentType(ContentType.Application.Json)
            body()
        }.bodyAsText()

    /** False only when the server says the sign-in is no good; anything else is thrown. */
    private suspend fun works(address: String, token: String): Boolean = try {
        c.http.get("$address/Users/Me") { header("Authorization", c.authHeader(token)) }
        true
    } catch (e: ClientRequestException) {
        if (e.response.status.value == 401) false else throw e
    }

    /** The first of the account's addresses where its own server answers. */
    private suspend fun answering(session: StoredSession): String? = session.addresses.firstOrNull { url ->
        withTimeoutOrNull(ADDRESS_WAIT_MS) {
            try {
                val info = JellyfinJson.decodeFromString<PublicSystemInfoDto>(c.http.get("$url/System/Info/Public").bodyAsText())
                info.id != null && (session.serverId == null || info.id == session.serverId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
        } == true
    }

    // ---- For administrators ----

    suspend fun all(): List<TrustedDevice> =
        JellyfinJson.decodeFromString<List<TrustedDeviceDto>>(c.get("Nitrate", "Trusted").bodyAsText()).map {
            TrustedDevice(
                userId = normalizeId(it.userId), userName = it.userName, deviceId = it.deviceId, deviceName = it.deviceName, app = it.app,
                auto = it.auto, canAuto = it.canAuto, askedAtMs = it.askedAt, approved = it.approved,
                returnedAtMs = it.returnedAt, returnedAlone = it.returnedAlone, returns = it.returns,
            )
        }

    suspend fun setAuto(userId: String, deviceId: String, on: Boolean) = refusable {
        c.http.put(c.url("Nitrate", "Trusted", userId, deviceId)) {
            with(c) { auth() }
            contentType(ContentType.Application.Json)
            setBody(TrustedAutoPostDto(on))
        }
    }

    suspend fun approve(userId: String, deviceId: String) = refusable {
        c.http.post(c.url("Nitrate", "Trusted", userId, deviceId, "Approve")) { with(c) { auth() } }
    }

    suspend fun remove(userId: String, deviceId: String) = refusable {
        c.http.delete(c.url("Nitrate", "Trusted", userId, deviceId)) { with(c) { auth() } }
    }

    /** The Companion's own reason, where it gave one. */
    private suspend fun refusable(ask: suspend () -> Any) {
        try {
            ask()
        } catch (e: ResponseException) {
            throw dev.nitrate.core.words.WordsException(
                runCatching { dev.nitrate.core.companion.CompanionSaid.said(e.response.bodyAsText()) }.getOrNull()
                    ?: if (e.response.status.value == 404) dev.nitrate.core.words.words("trusted_no_longer")
                    else dev.nitrate.core.words.words("server_refused_request", e.response.status.value),
            )
        }
    }

    private companion object {
        const val ADDRESS_WAIT_MS = 4_000L
        const val FORGET_WAIT_MS = 5_000L
    }
}

/** For devices that keep no keys: they come back only when their sign-in works again. */
internal object NoDeviceKeys : DeviceKeys {
    override fun publicKey(account: String, make: Boolean): ByteArray? = null
    override fun sign(account: String, message: ByteArray): ByteArray? = null
    override fun forget(account: String) = Unit
}

@Serializable
internal data class TrustPostDto(val deviceName: String, val app: String, val publicKey: String)

@Serializable
internal data class ReturnNoncePostDto(val userId: String, val deviceId: String)

@Serializable
internal data class ReturnNonceDto(val nonce: String)

@Serializable
internal data class ReturnPostDto(val userId: String, val deviceId: String, val nonce: String, val signature: String, val appVersion: String)

@Serializable
internal data class ReturnResultDto(val state: String = "", val accessToken: String? = null)

@Serializable
internal data class TrustedAutoPostDto(val auto: Boolean)

@Serializable
internal data class TrustedDeviceDto(
    val userId: String,
    val userName: String = "",
    val deviceId: String,
    val deviceName: String = "",
    val app: String = "",
    val auto: Boolean = false,
    val canAuto: Boolean = false,
    val askedAt: Long? = null,
    val approved: Boolean = false,
    val returnedAt: Long? = null,
    val returnedAlone: Boolean = false,
    val returns: Int = 0,
)
