package dev.nitrate.android

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dev.nitrate.core.account.SecretStore
import java.io.File
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.spec.MGF1ParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

/** [SecretStore] in the Android Keystore; what's kept is a file outside Android's backups, unreadable without its key. */
internal class AndroidSecretStore(context: Context) : SecretStore {
    private val folder = File(context.noBackupFilesDir, "secrets")
    private val store by lazy { KeyStore.getInstance(STORE).apply { load(null) } }

    @Synchronized
    override fun newReceivingKey(): ByteArray? = runCatching {
        dropReceivingKey()
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, STORE).run {
            initialize(
                KeyGenParameterSpec.Builder(RECEIVING, KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(2048)
                    .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA1)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
                    .build(),
            )
            generateKeyPair().public.encoded
        }
    }.getOrNull()

    @Synchronized
    override fun open(sealed: ByteArray): ByteArray? = runCatching { Sealing.open(store.getKey(RECEIVING, null) as PrivateKey, sealed) }.getOrNull()

    @Synchronized
    override fun dropReceivingKey() { runCatching { store.deleteEntry(RECEIVING) } }

    override fun seal(publicKey: ByteArray, secret: ByteArray): ByteArray? =
        runCatching { Sealing.seal(KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(publicKey)), secret) }.getOrNull()

    @Synchronized
    override fun keep(name: String, secret: ByteArray): Boolean = runCatching {
        val cipher = Cipher.getInstance(Sealing.AES).apply { init(Cipher.ENCRYPT_MODE, keepingKey()); updateAAD(name.encodeToByteArray()) }
        folder.mkdirs()
        file(name).writeBytes(cipher.iv + cipher.doFinal(secret))
    }.isSuccess

    @Synchronized
    override fun kept(name: String): ByteArray? = runCatching {
        val bytes = file(name).takeIf { it.exists() }?.readBytes() ?: return null
        Cipher.getInstance(Sealing.AES).run {
            init(Cipher.DECRYPT_MODE, keepingKey(), GCMParameterSpec(128, bytes, 0, Sealing.IV))
            updateAAD(name.encodeToByteArray())
            doFinal(bytes, Sealing.IV, bytes.size - Sealing.IV)
        }
    }.getOrNull()

    @Synchronized
    override fun forget(name: String) { file(name).delete() }

    private fun file(name: String) = File(folder, MessageDigest.getInstance("SHA-256").digest(name.encodeToByteArray()).joinToString("") { "%02x".format(it) })

    private fun keepingKey(): SecretKey = store.getKey(KEEPING, null) as? SecretKey
        ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).run {
            init(
                KeyGenParameterSpec.Builder(KEEPING, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(256)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            generateKey()
        }

    private companion object {
        const val STORE = "AndroidKeyStore"
        const val RECEIVING = "nitrate-secret-receiving"
        const val KEEPING = "nitrate-secret-keeping"
    }
}

/** A secret locked for one key: a fresh AES-256-GCM key, itself locked with RSA-OAEP, then the secret under it. */
internal object Sealing {
    const val AES = "AES/GCM/NoPadding"
    const val IV = 12
    private const val RSA = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding"
    private const val VERSION: Byte = 1
    private val purpose = "nitrate-handover-v1".encodeToByteArray()

    // Android's keystore does OAEP's mask with SHA-1 whatever the digest, so both sides say so (it takes nothing from its strength).
    private val oaep = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT)

    fun seal(key: PublicKey, secret: ByteArray): ByteArray {
        val once = KeyGenerator.getInstance("AES").run { init(256); generateKey() }
        val wrapped = Cipher.getInstance(RSA).run { init(Cipher.ENCRYPT_MODE, key, oaep); doFinal(once.encoded) }
        val cipher = Cipher.getInstance(AES).apply { init(Cipher.ENCRYPT_MODE, once); updateAAD(purpose) }
        return byteArrayOf(VERSION, (wrapped.size shr 8).toByte(), wrapped.size.toByte()) + wrapped + cipher.iv + cipher.doFinal(secret)
    }

    fun open(key: PrivateKey, sealed: ByteArray): ByteArray {
        require(sealed.size > 3 && sealed[0] == VERSION) { "Not sealed here" } // English on purpose: never shown
        val iv = 3 + ((sealed[1].toInt() and 0xff) shl 8) + (sealed[2].toInt() and 0xff)
        require(sealed.size > iv + IV) { "Cut short" } // English on purpose: never shown
        val once = Cipher.getInstance(RSA).run { init(Cipher.DECRYPT_MODE, key, oaep); doFinal(sealed, 3, iv - 3) }
        return Cipher.getInstance(AES).run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(once, "AES"), GCMParameterSpec(128, sealed, iv, IV))
            updateAAD(purpose)
            doFinal(sealed, iv + IV, sealed.size - iv - IV)
        }
    }
}
