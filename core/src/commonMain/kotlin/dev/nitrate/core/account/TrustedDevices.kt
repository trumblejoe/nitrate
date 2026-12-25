package dev.nitrate.core.account

import dev.nitrate.core.playback.agoLabel
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.words

/**
 * A key pair per account, made and kept in the device's own secure storage: the private half
 * never leaves it. What a device whose sign-in is gone proves itself with (Companion feature
 * [TrustedDevice.FEATURE]). Calls may take a moment; never on the main thread.
 */
interface DeviceKeys {
    /** The public half for [account] (P-256, SubjectPublicKeyInfo); made if there's none and [make]. Null where the device can't. */
    fun publicKey(account: String, make: Boolean): ByteArray?

    /** [message] signed (ECDSA with SHA-256, DER); null without a key. */
    fun sign(account: String, message: ByteArray): ByteArray?

    fun forget(account: String)
}

/** How a saved account whose sign-in was refused is coming back. */
enum class ComeBack {
    /** Signed in: the saved account works again. */
    BACK,

    /** The server knows this device and waits for an administrator's approval. */
    WAITING,

    /** The server doesn't trust this device (or can't): sign in as usual. */
    NOT_TRUSTED,

    /** The server can't be reached now. */
    AWAY,
}

/** A device the server trusts, as an administrator sees it. */
data class TrustedDevice(
    val userId: String,
    val userName: String,
    val deviceId: String,
    val deviceName: String,
    val app: String,
    /** It signs itself back in without asking. */
    val auto: Boolean,
    /** Whether that can be turned on (never for an administrator's own device). */
    val canAuto: Boolean,
    /** Since when it has been asking to come back; null when it isn't. */
    val askedAtMs: Long? = null,
    val approved: Boolean = false,
    val returnedAtMs: Long? = null,
    val returnedAlone: Boolean = false,
    val returns: Int = 0,
) {
    val key: String get() = "$userId|$deviceId"

    /** Waiting for an administrator's answer. */
    val waiting: Boolean get() = askedAtMs != null && !approved

    /** "Living room TV (Mom)". */
    val title: Words get() = words("trusted_device_of", deviceName, userName)

    /** Where it stands, in a line. */
    fun status(nowMs: Long): Words = when {
        waiting -> words("trusted_waiting", agoLabel(askedAtMs ?: nowMs, nowMs))
        approved -> words("trusted_approved")
        auto -> words("trusted_auto")
        else -> words("trusted_asks")
    }

    /** When it last came back and how often; null when it never had to. */
    fun history(nowMs: Long): Words? {
        val at = returnedAtMs ?: return null
        val ago = agoLabel(at, nowMs)
        return if (returnedAlone) plural("trusted_returned_alone", returns, ago, returns) else plural("trusted_returned_approved", returns, ago, returns)
    }

    companion object {
        /** The Companion's feature. */
        const val FEATURE = "trusted"

        /** How long a device having signed itself back in is still news. */
        private const val NEWS_MS = 24 * 60 * 60_000L

        /** What an administrator is told about: devices waiting, and ones that lately came back by themselves. */
        fun news(devices: List<TrustedDevice>, nowMs: Long): List<TrustedDevice> =
            devices.filter { it.waiting || (it.returnedAlone && nowMs - (it.returnedAtMs ?: 0) < NEWS_MS) }

        /** What a device signs: must match the Companion's `TrustedDevices.Message`. */
        fun message(userId: String, deviceId: String, nonce: String): ByteArray =
            listOf("nitrate-return-v1", userId.replace("-", "").lowercase(), deviceId, nonce).joinToString("\n").encodeToByteArray()
    }
}
