package dev.nitrate.android

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dev.nitrate.core.account.DeviceKeys
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/**
 * [DeviceKeys] in the Android Keystore: the private halves can be used here but never read, copied
 * or backed up, and go with the app when it's uninstalled. A device whose keystore fails has no
 * key, and signs in as usual.
 */
internal class AndroidDeviceKeys : DeviceKeys {
    private val store by lazy { KeyStore.getInstance(STORE).apply { load(null) } }

    // Not the account key itself: some older keystores keep a key's alias in a file name.
    private fun alias(account: String) = "nitrate-return-" + MessageDigest.getInstance("SHA-256").digest(account.encodeToByteArray()).joinToString("") { "%02x".format(it) }

    @Synchronized
    override fun publicKey(account: String, make: Boolean): ByteArray? = runCatching {
        val alias = alias(account)
        store.getCertificate(alias)?.publicKey?.encoded ?: if (!make) null else {
            val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, STORE)
            generator.initialize(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .build(),
            )
            generator.generateKeyPair().public.encoded
        }
    }.getOrNull()

    @Synchronized
    override fun sign(account: String, message: ByteArray): ByteArray? = runCatching {
        val key = store.getKey(alias(account), null) as? PrivateKey ?: return null
        Signature.getInstance("SHA256withECDSA").run {
            initSign(key)
            update(message)
            sign()
        }
    }.getOrNull()

    @Synchronized
    override fun forget(account: String) {
        runCatching { store.deleteEntry(alias(account)) }
    }

    private companion object {
        const val STORE = "AndroidKeyStore"
    }
}
