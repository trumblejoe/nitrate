package dev.nitrate.core.receiver

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.network.selector.SelectorManager
import io.ktor.network.sockets.Datagram
import io.ktor.network.sockets.InetSocketAddress
import io.ktor.network.sockets.aSocket
import io.ktor.network.sockets.openReadChannel
import io.ktor.network.sockets.openWriteChannel
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.writeFully
import io.ktor.utils.io.core.buildPacket
import io.ktor.utils.io.core.writeText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.readString

/** Asking a receiver on the home network what it's playing, and finding receivers there. */
interface ReceiverReader {
    /** What [link] says it's playing now; null when it didn't answer. */
    suspend fun signal(link: ReceiverLink): ReceiverSignal?

    /** Receivers on the home network Nitrate can ask (UPnP search, a few seconds). */
    suspend fun find(): List<ReceiverLink>

    /** [link]'s firmware version, as it reports it; null when it doesn't say (or didn't answer). */
    suspend fun firmware(link: ReceiverLink): String? = null

    /** The input [link] plays from now (its TV input: sound back from the TV); null when it didn't say. */
    suspend fun input(link: ReceiverLink): dev.nitrate.core.playback.ReceiverInput? = null

    /** TVs, receivers and soundbars on the home network with their models (UPnP search, a few seconds). */
    suspend fun devices(): List<NetworkDevice> = emptyList()
}

/**
 * Receivers over the home network only (nothing leaves it): Denon/Marantz telnet, Yamaha's
 * MusicCast HTTP API, Onkyo/Pioneer/Integra eISCP, found by SSDP. [http] carries no server
 * credentials (it's never pointed at the Jellyfin server).
 */
class NetworkReceivers(private val http: HttpClient) : ReceiverReader {
    override suspend fun signal(link: ReceiverLink): ReceiverSignal? = runCatching {
        withTimeoutOrNull(ANSWER_MS) {
            when (link.brand) {
                ReceiverBrand.DENON -> ReceiverSignals.denon(ask(link.host, ReceiverSignals.DENON_PORT, ReceiverSignals.DENON_ASK.encodeToByteArray()).decodeToString().split('\r', '\n'))
                ReceiverBrand.YAMAHA -> ReceiverSignals.yamaha(http.get("http://${link.host}${ReceiverSignals.YAMAHA_PATH}").bodyAsText())
                ReceiverBrand.ONKYO -> ReceiverSignals.onkyo(ReceiverSignals.eiscpMessages(ask(link.host, ReceiverSignals.ONKYO_PORT, ReceiverSignals.eiscp(ReceiverSignals.ONKYO_ASK))))
            }
        }
    }.getOrNull()

    override suspend fun firmware(link: ReceiverLink): String? = runCatching {
        withTimeoutOrNull(ANSWER_MS) {
            when (link.brand) {
                ReceiverBrand.DENON -> ReceiverSignals.denonFirmware(ask(link.host, ReceiverSignals.DENON_PORT, ReceiverSignals.DENON_FIRMWARE.encodeToByteArray()).decodeToString().split('\r', '\n'))
                ReceiverBrand.YAMAHA -> ReceiverSignals.yamahaFirmware(http.get("http://${link.host}${ReceiverSignals.YAMAHA_DEVICE_PATH}").bodyAsText())
                ReceiverBrand.ONKYO -> ReceiverSignals.onkyoFirmware(ReceiverSignals.eiscpMessages(ask(link.host, ReceiverSignals.ONKYO_PORT, ReceiverSignals.eiscp(ReceiverSignals.ONKYO_FIRMWARE))))
            }
        }
    }.getOrNull()

    override suspend fun input(link: ReceiverLink): dev.nitrate.core.playback.ReceiverInput? = runCatching {
        withTimeoutOrNull(ANSWER_MS) {
            when (link.brand) {
                ReceiverBrand.DENON -> ReceiverSignals.denonInput(ask(link.host, ReceiverSignals.DENON_PORT, ReceiverSignals.DENON_INPUT.encodeToByteArray()).decodeToString().split('\r', '\n'))
                ReceiverBrand.YAMAHA -> ReceiverSignals.yamahaInput(http.get("http://${link.host}${ReceiverSignals.YAMAHA_STATUS_PATH}").bodyAsText())
                ReceiverBrand.ONKYO -> ReceiverSignals.onkyoInput(ReceiverSignals.eiscpMessages(ask(link.host, ReceiverSignals.ONKYO_PORT, ReceiverSignals.eiscp(ReceiverSignals.ONKYO_INPUT))))
            }
        }
    }.getOrNull()

    /** Sends [question] to [host]:[port] and gathers what comes back for a moment. */
    private suspend fun ask(host: String, port: Int, question: ByteArray): ByteArray {
        val selector = SelectorManager(Dispatchers.Default)
        val socket = aSocket(selector).tcp().connect(InetSocketAddress(host, port))
        try {
            val write = socket.openWriteChannel(autoFlush = true)
            val read = socket.openReadChannel()
            write.writeFully(question)
            val got = mutableListOf<Byte>()
            val buffer = ByteArray(1024)
            withTimeoutOrNull(LISTEN_MS) {
                while (true) {
                    val n = read.readAvailable(buffer)
                    if (n < 0) break
                    for (i in 0 until n) got += buffer[i]
                }
            }
            return got.toByteArray()
        } finally {
            socket.close()
            selector.close()
        }
    }

    override suspend fun find(): List<ReceiverLink> = runCatching {
        locations(listOf(ReceiverSignals.SSDP_SEARCH)).mapNotNull { url ->
            runCatching { withTimeoutOrNull(ANSWER_MS) { ReceiverSignals.described(http.get(url).bodyAsText(), ReceiverSignals.hostOf(url)) } }.getOrNull()
        }.distinctBy { it.host }
    }.getOrDefault(emptyList())

    override suspend fun devices(): List<NetworkDevice> = runCatching {
        locations(NetworkDevices.SEARCHES.map(NetworkDevices::search)).mapNotNull { url ->
            runCatching { withTimeoutOrNull(ANSWER_MS) { NetworkDevices.described(http.get(url).bodyAsText(), ReceiverSignals.hostOf(url)) } }.getOrNull()
        }.distinctBy { it.host + it.kind }
    }.getOrDefault(emptyList())

    /** The description addresses SSDP answers give for [searches], gathered for [FIND_MS]. */
    private suspend fun locations(searches: List<String>): Set<String> {
        val selector = SelectorManager(Dispatchers.Default)
        val socket = aSocket(selector).udp().bind(InetSocketAddress("0.0.0.0", 0))
        val locations = mutableSetOf<String>()
        try {
            searches.forEach { socket.send(Datagram(buildPacket { writeText(it) }, InetSocketAddress("239.255.255.250", 1900))) }
            withTimeoutOrNull(FIND_MS) {
                while (true) {
                    ReceiverSignals.ssdpLocation(socket.receive().packet.readString())?.let { locations += it }
                }
            }
        } finally {
            socket.close()
            selector.close()
        }
        return locations
    }

    companion object {
        /** How long a receiver has to answer. */
        const val ANSWER_MS = 3_000L

        /** How long an answer is gathered for once asked. */
        const val LISTEN_MS = 1_200L

        /** How long the search listens for receivers. */
        const val FIND_MS = 3_000L
    }
}
