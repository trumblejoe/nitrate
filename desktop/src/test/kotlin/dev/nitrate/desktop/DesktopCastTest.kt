package dev.nitrate.desktop

import dev.nitrate.core.cast.Cast
import dev.nitrate.core.cast.CastChannel
import dev.nitrate.core.cast.CastFrame
import dev.nitrate.core.cast.CastStatus
import dev.nitrate.mobile.platform.CastDevice
import dev.nitrate.mobile.platform.DesktopCast
import java.io.DataInputStream
import java.io.File
import java.util.Collections
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Casting from the PC against a pretend Chromecast on this machine (TLS with its own certificate,
 * as a real one has): the receiver started, Jellyfin's messages carried both ways, the line kept
 * alive, and the receiver stopped on Stop casting.
 */
class DesktopCastTest {
    /** A Chromecast's side of the protocol: answers LAUNCH with Jellyfin's receiver running, keeps what the app is sent. */
    private class PretendChromecast {
        val heard: MutableList<CastFrame> = Collections.synchronizedList(mutableListOf())
        private val server: javax.net.ssl.SSLServerSocket
        val port: Int
        @Volatile private var out: java.io.OutputStream? = null

        init {
            val dir = kotlin.io.path.createTempDirectory("cast-test").toFile()
            val store = File(dir, "device.p12")
            // A self-made certificate, as a Chromecast's isn't from an authority the PC knows.
            val keytool = File(System.getProperty("java.home"), "bin/keytool").absolutePath
            ProcessBuilder(keytool, "-genkeypair", "-alias", "cast", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=Chromecast",
                "-validity", "2", "-storetype", "PKCS12", "-keystore", store.absolutePath, "-storepass", "secret", "-keypass", "secret")
                .redirectErrorStream(true).start().waitFor()
            val keys = java.security.KeyStore.getInstance("PKCS12").apply { store.inputStream().use { load(it, "secret".toCharArray()) } }
            val kmf = javax.net.ssl.KeyManagerFactory.getInstance(javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, "secret".toCharArray()) }
            val context = javax.net.ssl.SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }
            server = context.serverSocketFactory.createServerSocket(0) as javax.net.ssl.SSLServerSocket
            port = server.localPort
            thread(isDaemon = true) { runCatching { serve(server.accept()) } }
        }

        private fun write(frame: CastFrame) = synchronized(this) { out?.write(frame.encode()); out?.flush() }

        private fun serve(socket: java.net.Socket) {
            out = socket.outputStream
            val input = DataInputStream(socket.inputStream)
            val header = ByteArray(4)
            while (true) {
                input.readFully(header)
                val body = ByteArray(CastFrame.length(header))
                input.readFully(body)
                val frame = CastFrame.decode(body) ?: continue
                heard += frame
                when (CastChannel.type(frame)) {
                    "LAUNCH" -> {
                        write(CastFrame("receiver-0", frame.source, CastChannel.RECEIVER_NS,
                            """{"type":"RECEIVER_STATUS","requestId":1,"status":{"applications":[{"appId":"${Cast.RECEIVER_APP_ID}","sessionId":"s-1","transportId":"web-9","isIdleScreen":false}]}}"""))
                        // The device checks the sender is there.
                        write(CastFrame("receiver-0", frame.source, CastChannel.HEARTBEAT, """{"type":"PING"}"""))
                    }
                    "STOP" -> { socket.close(); return }
                }
                if (frame.destination == "web-9" && frame.namespace == Cast.NAMESPACE) {
                    write(CastFrame("web-9", frame.source, Cast.NAMESPACE, """{"type":"playbackprogress","itemId":"m1"}"""))
                }
            }
        }

        fun close() = runCatching { server.close() }
    }

    private fun waitFor(what: String, check: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!check()) {
            if (System.currentTimeMillis() > end) error("timed out waiting for $what")
            Thread.sleep(20)
        }
    }

    @Test
    fun `casts to Jellyfin's receiver, carries its messages both ways, and stops it on Stop casting`() {
        val device = PretendChromecast()
        try {
            val cast = DesktopCast()
            cast.parse = { message -> if ("playbackprogress" in message) CastStatus(itemId = "m1", positionMs = 5_000) else null }
            cast.add(CastDevice("cc-1", "Living room TV", "Chromecast"), "127.0.0.1", device.port)
            assertEquals(listOf("Living room TV"), cast.state.value.devices.map { it.name })

            cast.connect("cc-1")
            waitFor("connected") { cast.state.value.connected?.id == "cc-1" }
            assertTrue(device.heard.any { CastChannel.type(it) == "LAUNCH" && Cast.RECEIVER_APP_ID in it.payload }, "starts Jellyfin's receiver")
            waitFor("the app connected") { device.heard.any { it.destination == "web-9" && CastChannel.type(it) == "CONNECT" } }
            waitFor("the device's ping answered") { device.heard.any { CastChannel.type(it) == "PONG" } }

            cast.send("""{"command":"PlayNow","options":{"items":[{"Id":"m1"}]}}""")
            waitFor("the message carried") { device.heard.any { it.namespace == Cast.NAMESPACE && "PlayNow" in it.payload } }
            waitFor("the receiver's status read") { cast.state.value.status?.itemId == "m1" }

            cast.disconnect()
            waitFor("the receiver stopped") { device.heard.any { CastChannel.type(it) == "STOP" && "s-1" in it.payload } }
            assertEquals(null, cast.state.value.connected)
        } finally {
            device.close()
        }
    }
}
