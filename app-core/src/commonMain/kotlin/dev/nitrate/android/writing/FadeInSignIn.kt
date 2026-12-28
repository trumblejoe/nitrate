package dev.nitrate.android.writing

import dev.nitrate.core.MediaServer
import dev.nitrate.core.account.SecretStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okio.ByteString.Companion.toByteString

/** An email and password for Fade In Access. Never written down as they are, nor said in a log. */
@Serializable
class FadeInLogin(val email: String, val password: String) {
    override fun toString() = "FadeInLogin"
}

/**
 * Signing a TV in to Fade In Access from the phone: the phone locks the email and password with a key made in the
 * TV's secure storage, the Companion passes the locked copy on, and only the TV can open it, where it's kept in the
 * same storage for the next time. The code on the TV comes from that key, so typing it on the phone proves the key
 * is the TV's own and not one put in its place on the way.
 */
class FadeInSignIn(private val server: MediaServer, private val secrets: SecretStore?) {
    enum class Sent { SENT, WRONG_CODE, FAILED }

    /** Whether this device can send or receive one here. */
    suspend fun available(): Boolean = secrets != null && runCatching { server.canHandOver() }.getOrDefault(false)

    suspend fun kept(account: String): FadeInLogin? = io { secrets?.kept(name(account))?.let(::read) }

    suspend fun forget(account: String) { io { secrets?.forget(name(account)) } }

    /**
     * Waits for the phone: [onCode] gets the code to show, again whenever a wait runs out and a new one starts.
     * Answers what came, already kept for [account]; throws when the server can't be asked.
     */
    suspend fun receive(account: String, onCode: (String) -> Unit): FadeInLogin {
        val store = checkNotNull(secrets)
        try {
            while (true) {
                val key = checkNotNull(io { store.newReceivingKey() })
                server.askForSignIn(key)
                onCode(code(key))
                val login = withTimeoutOrNull(WAIT_MS) {
                    var found: FadeInLogin? = null
                    while (found == null) {
                        delay(POLL_MS)
                        // A moment without the network is no reason to start over.
                        val sealed = runCatching { server.sentSignIn() }.getOrNull() ?: continue
                        found = io { store.open(sealed)?.let(::read) } ?: break
                    }
                    found
                } ?: continue
                io { store.keep(name(account), Json.encodeToString(FadeInLogin.serializer(), login).encodeToByteArray()) }
                return login
            }
        } finally {
            withContext(NonCancellable) {
                io { store.dropReceivingKey() }
                withTimeoutOrNull(STOP_MS) { runCatching { server.stopAskingForSignIn() } }
            }
        }
    }

    /** Sends [login] to the user's TV showing [typed]. */
    suspend fun send(typed: String, login: FadeInLogin): Sent {
        val store = secrets ?: return Sent.FAILED
        return runCatching {
            val tv = server.signInAsks().firstOrNull { code(it.publicKey) == tidy(typed) } ?: return Sent.WRONG_CODE
            val sealed = io { store.seal(tv.publicKey, Json.encodeToString(FadeInLogin.serializer(), login).encodeToByteArray()) } ?: return Sent.FAILED
            if (server.sendSignIn(tv.deviceId, sealed)) Sent.SENT else Sent.WRONG_CODE
        }.getOrElse { if (it is kotlin.coroutines.cancellation.CancellationException) throw it else Sent.FAILED }
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }
    private fun name(account: String) = "fadein|$account"
    private fun read(bytes: ByteArray) = runCatching { Json.decodeFromString(FadeInLogin.serializer(), bytes.decodeToString()) }.getOrNull()

    companion object {
        /** Letters and digits that can't be taken for each other (no I, L, O, U). */
        private const val SIGNS = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        const val CODE_LENGTH = 10
        private const val WAIT_MS = 9 * 60_000L
        private const val POLL_MS = 2_000L
        private const val STOP_MS = 5_000L

        /** The first 50 bits of the key's SHA-256: too many for another key with the same code to be found in time. */
        fun code(publicKey: ByteArray): String {
            val hash = publicKey.toByteString().sha256()
            val bits = (0 until 7).fold(0L) { n, i -> (n shl 8) or (hash[i].toLong() and 0xff) } ushr 6
            return (CODE_LENGTH - 1 downTo 0).map { SIGNS[((bits ushr (it * 5)) and 31).toInt()] }.joinToString("")
        }

        /** The code as shown: "ABCDE-12345". */
        fun shown(code: String): String = code.chunked(CODE_LENGTH / 2).joinToString("-")

        /** What was typed, whatever its case, spaces and dash, and with the look-alikes meant. */
        fun tidy(typed: String): String = typed.uppercase().map { if (it == 'O') '0' else if (it == 'I' || it == 'L') '1' else it }.filter { it in SIGNS }.joinToString("")
    }
}
