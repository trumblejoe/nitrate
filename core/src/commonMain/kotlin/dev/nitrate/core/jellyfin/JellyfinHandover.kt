package dev.nitrate.core.jellyfin

import dev.nitrate.core.account.SignInAsk
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.request.delete
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.Serializable
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** A sign-in passed between the user's own devices, locked (Companion `/Nitrate/Handover`). */
@OptIn(ExperimentalEncodingApi::class)
internal class JellyfinHandover(private val c: JellyfinClient, private val identity: ClientIdentity) {
    suspend fun ask(publicKey: ByteArray) = put("Mine", HandoverAskPostDto(identity.deviceName, Base64.encode(publicKey)))

    suspend fun sent(): ByteArray? =
        JellyfinJson.decodeFromString<HandoverSealedDto>(c.get("Nitrate", "Handover", "Mine").bodyAsText()).sealed?.let { Base64.decode(it) }

    suspend fun stop() {
        c.http.delete(c.url("Nitrate", "Handover", "Mine")) { with(c) { auth() } }
    }

    suspend fun asks(): List<SignInAsk> =
        JellyfinJson.decodeFromString<List<HandoverAskDto>>(c.get("Nitrate", "Handover").bodyAsText()).mapNotNull { a ->
            runCatching { SignInAsk(a.deviceId, a.deviceName, Base64.decode(a.publicKey)) }.getOrNull()
        }

    suspend fun send(deviceId: String, sealed: ByteArray): Boolean = try {
        put(deviceId, HandoverSealedDto(Base64.encode(sealed)))
        true
    } catch (e: ClientRequestException) {
        if (e.response.status.value == 404) false else throw e
    }

    private suspend inline fun <reified T : Any> put(last: String, body: T) {
        c.http.put(c.url("Nitrate", "Handover", last)) {
            with(c) { auth() }
            contentType(ContentType.Application.Json)
            setBody(body)
        }
    }
}

@Serializable
internal data class HandoverAskPostDto(val deviceName: String, val publicKey: String)

@Serializable
internal data class HandoverSealedDto(val sealed: String? = null)

@Serializable
internal data class HandoverAskDto(val deviceId: String, val deviceName: String = "", val publicKey: String)
