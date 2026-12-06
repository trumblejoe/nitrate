package dev.nitrate.core.cast

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * One message on a Cast device's channel (Google's open Cast v2 protocol, as every sender that
 * isn't Google's own framework speaks it: the PC): a text [payload] from [source] to [destination]
 * on [namespace]. On the wire, a 4-byte big-endian length, then the message as protocol buffers
 * (`CastMessage`: version 1, source 2, destination 3, namespace 4, payload type 5, text 6).
 */
data class CastFrame(val source: String, val destination: String, val namespace: String, val payload: String) {
    /** The frame as sent: its length, then its fields. */
    fun encode(): ByteArray {
        val body = ArrayList<Byte>()
        fun varint(v: Long) {
            var x = v
            while (true) {
                if (x and 0x7FL.inv() == 0L) { body += x.toByte(); return }
                body += ((x and 0x7F) or 0x80).toByte()
                x = x ushr 7
            }
        }
        fun field(n: Int, s: String) {
            val bytes = s.encodeToByteArray()
            varint(((n shl 3) or 2).toLong())
            varint(bytes.size.toLong())
            bytes.forEach { body += it }
        }
        varint((1 shl 3).toLong()); varint(0) // CASTV2_1_0
        field(2, source)
        field(3, destination)
        field(4, namespace)
        varint((5 shl 3).toLong()); varint(0) // STRING
        field(6, payload)
        val n = body.size
        return byteArrayOf((n ushr 24).toByte(), (n ushr 16).toByte(), (n ushr 8).toByte(), n.toByte()) + body.toByteArray()
    }

    companion object {
        /** A frame's length from its first 4 bytes. */
        fun length(header: ByteArray): Int =
            ((header[0].toInt() and 0xFF) shl 24) or ((header[1].toInt() and 0xFF) shl 16) or ((header[2].toInt() and 0xFF) shl 8) or (header[3].toInt() and 0xFF)

        /** A frame's fields (after its length), or null for one carrying no text (binary payloads, which Nitrate never needs). */
        fun decode(body: ByteArray): CastFrame? {
            var i = 0
            fun varint(): Long {
                var shift = 0
                var out = 0L
                while (true) {
                    val b = body[i++].toInt() and 0xFF
                    out = out or ((b and 0x7F).toLong() shl shift)
                    if (b and 0x80 == 0) return out
                    shift += 7
                }
            }
            val text = HashMap<Int, String>()
            while (i < body.size) {
                val key = varint().toInt()
                val n = key ushr 3
                when (key and 7) {
                    0 -> varint()
                    2 -> {
                        val len = varint().toInt()
                        text[n] = body.decodeToString(i, i + len)
                        i += len
                    }
                    else -> return null
                }
            }
            return CastFrame(text[2] ?: return null, text[3] ?: return null, text[4] ?: return null, text[6] ?: return null)
        }
    }
}

/**
 * The Cast device's own channels, around the app's: connecting, keeping the line alive, starting
 * and stopping the receiver app and hearing where it is. [requestId]s count up per connection.
 */
object CastChannel {
    const val SENDER = "sender-0"
    const val RECEIVER = "receiver-0"
    const val CONNECTION = "urn:x-cast:com.google.cast.tp.connection"
    const val HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat"
    const val RECEIVER_NS = "urn:x-cast:com.google.cast.receiver"

    /** How often the line is kept alive (the device drops a sender quiet for longer than about 10 s). */
    const val PING_MS = 5_000L

    fun connect(to: String) = CastFrame(SENDER, to, CONNECTION, """{"type":"CONNECT"}""")
    fun close(to: String) = CastFrame(SENDER, to, CONNECTION, """{"type":"CLOSE"}""")
    fun ping() = CastFrame(SENDER, RECEIVER, HEARTBEAT, """{"type":"PING"}""")
    fun pong(to: String) = CastFrame(SENDER, to, HEARTBEAT, """{"type":"PONG"}""")
    fun launch(appId: String, requestId: Int) = CastFrame(SENDER, RECEIVER, RECEIVER_NS, json("LAUNCH", requestId) { put("appId", appId) })
    fun stop(sessionId: String, requestId: Int) = CastFrame(SENDER, RECEIVER, RECEIVER_NS, json("STOP", requestId) { put("sessionId", sessionId) })
    fun status(requestId: Int) = CastFrame(SENDER, RECEIVER, RECEIVER_NS, json("GET_STATUS", requestId) {})

    /** A message to the app on [namespace] (Jellyfin's receiver: [Cast.NAMESPACE]). */
    fun app(transportId: String, namespace: String, payload: String) = CastFrame(SENDER, transportId, namespace, payload)

    private fun json(type: String, requestId: Int, more: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) =
        buildJsonObject { put("type", type); put("requestId", requestId); more() }.toString()

    /** A frame's message type ("PING", "RECEIVER_STATUS", "CLOSE"…), or null. */
    fun type(frame: CastFrame): String? =
        runCatching { Json.parseToJsonElement(frame.payload).jsonObject["type"]?.jsonPrimitive?.contentOrNull }.getOrNull()

    /** The app running on the device, as its RECEIVER_STATUS says: where to send to it and its session. */
    data class Running(val appId: String, val transportId: String, val sessionId: String)

    /**
     * From a RECEIVER_STATUS: [appId] while it runs (null: it isn't, or this isn't a status). A
     * status naming no app at all means the device went back to its own screen.
     */
    fun running(frame: CastFrame, appId: String): Running? {
        if (frame.namespace != RECEIVER_NS) return null
        val root = runCatching { Json.parseToJsonElement(frame.payload).jsonObject }.getOrNull() ?: return null
        if (root["type"]?.jsonPrimitive?.contentOrNull != "RECEIVER_STATUS") return null
        val apps = (root["status"] as? JsonObject)?.get("applications")?.let { runCatching { it.jsonArray }.getOrNull() } ?: return null
        return apps.mapNotNull { it as? JsonObject }.firstOrNull { it["appId"]?.jsonPrimitive?.contentOrNull == appId }?.let { a ->
            Running(
                appId,
                a["transportId"]?.jsonPrimitive?.contentOrNull ?: return null,
                a["sessionId"]?.jsonPrimitive?.contentOrNull ?: return null,
            )
        }
    }

    /** Whether a RECEIVER_STATUS says the device is idle on its own screen (no app running, or only its backdrop). */
    fun idle(frame: CastFrame): Boolean {
        if (frame.namespace != RECEIVER_NS) return false
        val root = runCatching { Json.parseToJsonElement(frame.payload).jsonObject }.getOrNull() ?: return false
        if (root["type"]?.jsonPrimitive?.contentOrNull != "RECEIVER_STATUS") return false
        val apps = (root["status"] as? JsonObject)?.get("applications")?.let { runCatching { it.jsonArray }.getOrNull() } ?: return true
        return apps.mapNotNull { it as? JsonObject }.all { it["isIdleScreen"]?.jsonPrimitive?.booleanOrNull == true }
    }

    /**
     * A device found on the network (DNS-SD `_googlecast._tcp`): its TXT record's `id`, `fn` (the
     * name people gave it) and `md` (model). Null without an id.
     */
    fun device(txt: Map<String, String>, fallbackName: String): Triple<String, String, String?>? {
        val id = txt["id"]?.takeIf { it.isNotBlank() } ?: return null
        return Triple(id, txt["fn"]?.takeIf { it.isNotBlank() } ?: fallbackName, txt["md"]?.takeIf { it.isNotBlank() })
    }
}
