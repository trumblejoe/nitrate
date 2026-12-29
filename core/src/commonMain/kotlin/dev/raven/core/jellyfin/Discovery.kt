package dev.raven.core.jellyfin

import dev.raven.core.model.DiscoveredServer
import io.ktor.http.Url
import io.ktor.network.selector.SelectorManager
import io.ktor.network.sockets.Datagram
import io.ktor.network.sockets.InetSocketAddress
import io.ktor.network.sockets.SocketAddress
import io.ktor.network.sockets.aSocket
import io.ktor.utils.io.core.buildPacket
import io.ktor.utils.io.core.writeText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.readString

/** Where to look for servers: the addresses the question is broadcast to, and the [hosts] tried one by one. */
internal class HomeNetwork(val broadcasts: List<String>, val hosts: List<String>) {
    companion object {
        /** The network of a device whose own address is [own]; only a private (home) network is ever tried host by host. */
        fun of(own: List<Int>?): HomeNetwork {
            val everyone = "255.255.255.255"
            if (own == null || own.size != 4 || !isPrivate(own)) return HomeNetwork(listOf(everyone), emptyList())
            val net = own.take(3).joinToString(".")
            return HomeNetwork(listOf(everyone, "$net.255"), (1..254).filter { it != own[3] }.map { "$net.$it" })
        }

        private fun isPrivate(ip: List<Int>) =
            ip[0] == 10 || (ip[0] == 172 && ip[1] in 16..31) || (ip[0] == 192 && ip[1] == 168)
    }
}

/**
 * Finding Jellyfin servers on the home network, two ways:
 *
 * - Jellyfin's own: broadcast "Who is JellyfinServer?" to UDP 7359, and each server answers with a
 *   JSON description. Asked several times, as Wi-Fi drops broadcasts. The address in the answer is
 *   the server's own idea of it (inside Docker, one nobody else can reach), so it's checked with
 *   [identify], and where it doesn't answer, the address the reply came from is tried.
 * - When nothing has answered shortly: each address on the network is tried at Jellyfin's usual port.
 *   Broadcasts never arrive where a server is in a Docker bridge network, its discovery is off or
 *   behind a firewall, the router filters them, or on an iPhone (iOS lets only apps with Apple's
 *   multicast entitlement send them, which a sideloaded app can't have).
 *
 * [identify] says which server answers at an address, or null when none does.
 */
internal class ServerSearch(
    private val askPort: Int = 7359,
    private val webPort: Int = 8096,
    private val network: HomeNetwork? = null,
    private val identify: suspend (address: String) -> DiscoveredServer?,
) {
    fun servers(): Flow<DiscoveredServer> = channelFlow {
        val selector = SelectorManager(Dispatchers.Default)
        try {
            val net = network ?: HomeNetwork.of(ownAddress(selector))
            val found = Found(this)
            coroutineScope {
                launch { attempt { listen(selector, net, found, this@coroutineScope) } }
                launch {
                    delay(QUIET_MS)
                    if (found.none()) tryEach(selector, net, found)
                }
            }
            found.sendUnreached()
        } finally {
            selector.close()
        }
    }.flowOn(Dispatchers.Default)

    /** Servers sent on so far, each once; those that answered but couldn't be reached wait until the end. */
    private class Found(private val out: ProducerScope<DiscoveredServer>) {
        private val lock = Mutex()
        private val sent = mutableSetOf<String>()
        private val unreached = mutableListOf<DiscoveredServer>()

        suspend fun none() = lock.withLock { sent.isEmpty() }
        suspend fun add(server: DiscoveredServer) = lock.withLock { if (sent.add(key(server))) out.send(server) }
        suspend fun addUnreached(server: DiscoveredServer) { lock.withLock { unreached += server } }
        suspend fun sendUnreached() = lock.withLock { unreached.toList() }.forEach { add(it) }

        private fun key(server: DiscoveredServer) = server.id.ifEmpty { server.address }
    }

    /** Broadcasts the question a few times and hears answers for [LISTEN_MS]; answers are checked in [checks]. */
    private suspend fun listen(selector: SelectorManager, net: HomeNetwork, found: Found, checks: CoroutineScope) {
        val socket = aSocket(selector).udp().bind(InetSocketAddress("0.0.0.0", 0)) { broadcast = true }
        try {
            withTimeoutOrNull(LISTEN_MS) {
                launch {
                    repeat(ASKS) {
                        // One address refusing (no such network) mustn't stop the others.
                        net.broadcasts.forEach { to ->
                            attempt { socket.send(Datagram(buildPacket { writeText(QUESTION) }, InetSocketAddress(to, askPort))) }
                        }
                        delay(ASK_AGAIN_MS)
                    }
                }
                val heard = mutableSetOf<String>()
                while (true) {
                    val reply = socket.receive()
                    val text = attempt { reply.packet.readString() } ?: continue
                    if (heard.add(text)) checks.launch { check(text, reply.address, found) }
                }
            }
        } finally {
            socket.close()
        }
    }

    private suspend fun check(answer: String, from: SocketAddress, found: Found) {
        val dto = attempt { JellyfinJson.decodeFromString<ServerDiscoveryDto>(answer) } ?: return
        val stated = dto.address?.trimEnd('/') ?: return
        val reached = answerAddresses(stated, from.ipv4()?.joinToString("."), webPort).firstNotNullOfOrNull { address ->
            attempt { identify(address) }?.takeIf { dto.id == null || it.id.equals(dto.id, ignoreCase = true) }
        }
        if (reached != null) found.add(reached) else found.addUnreached(DiscoveredServer(dto.id.orEmpty(), dto.name ?: "Jellyfin", stated))
    }

    /** Knocks on [webPort] at every address of the network and asks those that open who they are. */
    private suspend fun tryEach(selector: SelectorManager, net: HomeNetwork, found: Found) = coroutineScope {
        val atOnce = Semaphore(KNOCKS_AT_ONCE)
        net.hosts.forEach { host ->
            launch {
                val open = atOnce.withPermit {
                    attempt {
                        withTimeoutOrNull(KNOCK_MS) { aSocket(selector).tcp().connect(InetSocketAddress(host, webPort)).close(); true }
                    } ?: false
                }
                if (open) attempt { identify("http://$host:$webPort") }?.let { found.add(it) }
            }
        }
    }

    /** This device's address on the network it reaches others through. Connecting a UDP socket only picks the route: nothing is sent. */
    private suspend fun ownAddress(selector: SelectorManager): List<Int>? = attempt {
        val socket = aSocket(selector).udp().connect(InetSocketAddress("192.0.2.1", 9))
        try { socket.localAddress.ipv4() } finally { socket.close() }
    }

    private fun SocketAddress.ipv4(): List<Int>? =
        (this as? InetSocketAddress)?.resolveAddress()?.takeIf { it.size == 4 }?.map { it.toInt() and 0xFF }

    /** [block]'s result, or null when it failed; being cancelled still cancels. */
    private inline fun <T> attempt(block: () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        null
    }

    private companion object {
        const val QUESTION = "Who is JellyfinServer?"
        const val LISTEN_MS = 3_000L
        const val ASKS = 4
        const val ASK_AGAIN_MS = 600L
        /** A server that hears the question answers well within this. */
        const val QUIET_MS = 1_500L
        const val KNOCK_MS = 700L
        const val KNOCKS_AT_ONCE = 64
    }
}

/** Where a server that answered may be reached: the address it [stated], else the one its reply came [from]. */
internal fun answerAddresses(stated: String, from: String?, webPort: Int = 8096): List<String> {
    if (from == null) return listOf(stated)
    val url = runCatching { Url(stated) }.getOrNull()
    return listOfNotNull(stated, url?.let { "${it.protocol.name}://$from:${it.port}${it.encodedPath.trimEnd('/')}" }, "http://$from:$webPort").distinct()
}

/**
 * Addresses to try for what the user typed: as given if it has a scheme, otherwise https and
 * http on the given port, or Jellyfin's defaults (8920/8096) and the standard ports.
 */
internal fun addressCandidates(input: String): List<String> {
    val trimmed = input.trim().trimEnd('/')
    if (trimmed.isEmpty()) return emptyList()
    if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) return listOf(trimmed)
    val hostPart = trimmed.substringBefore('/')
    val path = trimmed.removePrefix(hostPart)
    val hasPort = Regex(":\\d+$").containsMatchIn(hostPart) && !hostPart.startsWith("[") || hostPart.contains("]:")
    return if (hasPort) {
        listOf("https://$trimmed", "http://$trimmed")
    } else {
        listOf("https://$hostPart:8920$path", "http://$hostPart:8096$path", "https://$hostPart$path", "http://$hostPart$path")
    }
}
