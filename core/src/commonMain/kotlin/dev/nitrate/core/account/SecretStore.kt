package dev.nitrate.core.account

/**
 * The device's own secure storage for secrets that aren't Nitrate's to know (a password for another
 * service): keys made there never leave it, and what's kept is useless anywhere else. Calls may take
 * a moment, never on the main thread; null (or nothing done) where the device can't.
 */
interface SecretStore {
    /** Makes a fresh key for receiving one secret from another device and answers its public half (RSA, SubjectPublicKeyInfo). */
    fun newReceivingKey(): ByteArray?

    /** Opens what was [seal]ed for the last [newReceivingKey]. */
    fun open(sealed: ByteArray): ByteArray?

    /** The receiving key goes: nothing sealed for it can be opened any more. */
    fun dropReceivingKey()

    /** Locks [secret] so that only the device holding [publicKey]'s other half can open it. */
    fun seal(publicKey: ByteArray, secret: ByteArray): ByteArray?

    /** Keeps [secret] on this device under [name]; false when it couldn't. */
    fun keep(name: String, secret: ByteArray): Boolean

    fun kept(name: String): ByteArray?

    fun forget(name: String)
}

/** One of the user's own devices waiting for a sign-in from their phone (Companion feature [FEATURE]). */
class SignInAsk(val deviceId: String, val deviceName: String, val publicKey: ByteArray) {
    companion object {
        const val FEATURE = "handover"
    }
}
