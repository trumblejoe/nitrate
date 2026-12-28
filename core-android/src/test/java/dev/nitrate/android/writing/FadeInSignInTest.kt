package dev.nitrate.android.writing

import dev.nitrate.android.Sealing
import dev.nitrate.core.MediaServer
import dev.nitrate.core.account.SecretStore
import dev.nitrate.core.account.SignInAsk
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import java.lang.reflect.Proxy
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.spec.X509EncodedKeySpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A Fade In sign-in from the phone to the TV: only the TV reads it, and only the TV whose code was typed gets it. */
class FadeInSignInTest {
    /** The same locking as the Android Keystore's, with an ordinary key. */
    private class Store : SecretStore {
        var pair: KeyPair? = null
        val kept = mutableMapOf<String, ByteArray>()
        override fun newReceivingKey() = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().also { pair = it }.public.encoded
        override fun open(sealed: ByteArray) = pair?.let { runCatching { Sealing.open(it.private, sealed) }.getOrNull() }
        override fun dropReceivingKey() { pair = null }
        override fun seal(publicKey: ByteArray, secret: ByteArray) = Sealing.seal(KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(publicKey)), secret)
        override fun keep(name: String, secret: ByteArray) = true.also { kept[name] = secret }
        override fun kept(name: String) = kept[name]
        override fun forget(name: String) { kept.remove(name) }
    }

    /** The Companion's part; [swap] puts another key in the TV's place, as a server might. */
    private class Server(var swap: ByteArray? = null) {
        var key: ByteArray? = null
        var sealed: ByteArray? = null
        val as_: MediaServer = Proxy.newProxyInstance(MediaServer::class.java.classLoader, arrayOf(MediaServer::class.java)) { _, m, a ->
            when (m.name) {
                "canHandOver" -> true
                "askForSignIn" -> { key = a!![0] as ByteArray; sealed = null; Unit }
                "sentSignIn" -> sealed.also { sealed = null }
                "stopAskingForSignIn" -> { key = null; Unit }
                "signInAsks" -> listOfNotNull(key?.let { SignInAsk("tv", "Living room", swap ?: it) })
                "sendSignIn" -> { sealed = a!![1] as ByteArray; true }
                else -> error(m.name)
            }
        } as MediaServer
    }

    private val login = FadeInLogin("joe@example.com", "pässword \"1\"")

    @Test
    fun arrivesReadableOnlyOnTheTv() = runBlocking {
        val server = Server()
        val store = Store()
        val tv = FadeInSignIn(server.as_, store)
        val phone = FadeInSignIn(server.as_, Store())
        val code = CompletableDeferred<String>()
        val got = async { tv.receive("account") { code.complete(it) } }
        assertEquals(FadeInSignIn.CODE_LENGTH, code.await().length)
        assertEquals(FadeInSignIn.Sent.WRONG_CODE, phone.send("AAAAA-AAAAA", login))
        assertEquals(FadeInSignIn.Sent.SENT, phone.send(FadeInSignIn.shown(code.await()).lowercase(), login))
        val seen = server.sealed!!.decodeToString()
        assertFalse(login.password in seen || login.email in seen)
        assertEquals(login.password, got.await().password)
        assertEquals(login.email, tv.kept("account")!!.email)
        assertNull("the receiving key goes", store.pair)
        assertNull("and the ask", server.key)
        assertNull(tv.kept("another account"))
        tv.forget("account")
        assertNull(tv.kept("account"))
    }

    @Test
    fun anotherKeyInTheTvsPlaceIsNoticed() = runBlocking {
        val server = Server(swap = Store().newReceivingKey())
        val code = CompletableDeferred<String>()
        val got = async { FadeInSignIn(server.as_, Store()).receive("account") { code.complete(it) } }
        assertEquals(FadeInSignIn.Sent.WRONG_CODE, FadeInSignIn(server.as_, Store()).send(code.await(), login))
        assertNull(server.sealed)
        got.cancelAndJoin()
        assertNull("stopped waiting", server.key)
    }

    @Test
    fun aChangedOrCutMessageDoesNotOpen() {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val sealed = Sealing.seal(pair.public, ByteArray(3_000) { it.toByte() })
        assertArrayEquals(ByteArray(3_000) { it.toByte() }, Sealing.open(pair.private, sealed))
        for (i in listOf(0, 2, 40, sealed.size - 1)) assertTrue(runCatching { Sealing.open(pair.private, sealed.copyOf().also { it[i] = (it[i] + 1).toByte() }) }.isFailure)
        for (n in listOf(0, 3, 200, 262, sealed.size - 1)) assertTrue(runCatching { Sealing.open(pair.private, sealed.copyOf(n)) }.isFailure)
    }

    @Test
    fun codesAreReadHoweverTyped() {
        assertEquals("0011A2B3C4", FadeInSignIn.tidy(" oO1l a-2b3c4 ").let { it })
        assertEquals("ABCDE-12345", FadeInSignIn.shown("ABCDE12345"))
        assertEquals("FadeInLogin", login.toString())
    }
}
