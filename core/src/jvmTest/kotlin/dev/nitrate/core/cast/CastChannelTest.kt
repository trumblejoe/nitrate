package dev.nitrate.core.cast

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Cast protocol pieces the PC speaks: frames on the wire, and the device's receiver status. */
class CastChannelTest {
    @Test
    fun `a frame goes out with its length and comes back the same`() {
        val frame = CastChannel.app("web-5", Cast.NAMESPACE, """{"command":"PlayNow","note":"é ${"x".repeat(300)}"}""")
        val bytes = frame.encode()
        assertEquals(bytes.size - 4, CastFrame.length(bytes.copyOfRange(0, 4)))
        assertEquals(frame, CastFrame.decode(bytes.copyOfRange(4, bytes.size)))
    }

    @Test
    fun `the protocol buffer fields are where every Cast device reads them`() {
        val bytes = CastChannel.connect("receiver-0").encode()
        // version 0, then source "sender-0" in field 2.
        assertEquals(listOf(0x08, 0x00, 0x12, 8), bytes.copyOfRange(4, 8).map { it.toInt() and 0xFF })
        assertEquals("sender-0", bytes.copyOfRange(8, 16).decodeToString())
    }

    @Test
    fun `the receiver status says where Jellyfin's receiver is, and when the device went back to its own screen`() {
        val up = CastFrame("receiver-0", "sender-0", CastChannel.RECEIVER_NS,
            """{"type":"RECEIVER_STATUS","requestId":1,"status":{"applications":[{"appId":"F007D354","sessionId":"s-1","transportId":"web-7","isIdleScreen":false}]}}""")
        assertEquals(CastChannel.Running("F007D354", "web-7", "s-1"), CastChannel.running(up, Cast.RECEIVER_APP_ID))
        assertFalse(CastChannel.idle(up))
        val home = CastFrame("receiver-0", "*", CastChannel.RECEIVER_NS,
            """{"type":"RECEIVER_STATUS","requestId":0,"status":{"applications":[{"appId":"E8C28D3C","sessionId":"b","transportId":"b","isIdleScreen":true}]}}""")
        assertNull(CastChannel.running(home, Cast.RECEIVER_APP_ID))
        assertTrue(CastChannel.idle(home))
        assertTrue(CastChannel.idle(CastFrame("receiver-0", "*", CastChannel.RECEIVER_NS, """{"type":"RECEIVER_STATUS","status":{}}""")))
    }

    @Test
    fun `a device found on the network is named as its owner named it`() {
        assertEquals(Triple("abc", "Living room TV", "Chromecast"), CastChannel.device(mapOf("id" to "abc", "fn" to "Living room TV", "md" to "Chromecast"), "Chromecast-abc"))
        assertEquals("Chromecast-abc", CastChannel.device(mapOf("id" to "abc"), "Chromecast-abc")?.second)
        assertNull(CastChannel.device(mapOf("fn" to "No id"), "x"))
    }
}
