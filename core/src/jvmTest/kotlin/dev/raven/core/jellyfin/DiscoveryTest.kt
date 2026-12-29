package dev.raven.core.jellyfin

import dev.raven.core.model.DiscoveredServer
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Finding servers on the network, against stand-ins on this machine's own loopback address. */
class DiscoveryTest {
    private val loopback = InetAddress.getByName("127.0.0.1")
    private val home = DiscoveredServer("srv", "Home server", "http://127.0.0.1:8096")

    /** A server that says its address is [address], ignoring the first [deafTo] questions. */
    private fun answering(address: String, deafTo: Int = 0, block: (port: Int) -> Unit) = DatagramSocket(0, loopback).use { socket ->
        thread(isDaemon = true) {
            runCatching {
                var asked = 0
                while (true) {
                    val question = DatagramPacket(ByteArray(200), 200).also(socket::receive)
                    if (String(question.data, 0, question.length) != "Who is JellyfinServer?" || asked++ < deafTo) continue
                    val answer = """{"Address":"$address","Id":"srv","Name":"Home server","EndpointAddress":null}""".toByteArray()
                    socket.send(DatagramPacket(answer, answer.size, question.socketAddress))
                }
            }
        }
        block(socket.localPort)
    }

    private fun search(askPort: Int, reachable: DiscoveredServer?, webPort: Int = 8096, hosts: List<String> = emptyList()) = runBlocking {
        ServerSearch(askPort, webPort, HomeNetwork(listOf("127.0.0.1"), hosts)) { address -> reachable?.takeIf { it.address == address } }.servers().toList()
    }

    @Test fun aServerThatAnswersIsFoundOnce() = answering(home.address + "/") { port ->
        assertEquals(listOf(home), search(port, home))
    }

    @Test fun aLostQuestionIsAskedAgain() = answering(home.address, deafTo = 2) { port ->
        assertEquals(listOf(home), search(port, home))
    }

    @Test fun anAddressOnlyTheServerKnowsGivesWayToWhereItAnsweredFrom() = answering("http://172.17.0.2:8096") { port ->
        assertEquals(listOf(home), search(port, home))
    }

    @Test fun aServerThatCannotBeReachedIsStillNamed() = answering("http://172.17.0.2:8096") { port ->
        assertEquals(listOf(DiscoveredServer("srv", "Home server", "http://172.17.0.2:8096")), search(port, null))
    }

    @Test fun aSilentServerIsFoundAtItsPort() = ServerSocket(0, 10, loopback).use { web ->
        val silent = DatagramSocket(0, loopback)
        val server = home.copy(address = "http://127.0.0.1:${web.localPort}")
        silent.use { assertEquals(listOf(server), search(it.localPort, server, web.localPort, listOf("127.0.0.1"))) }
    }

    @Test fun onlyHomeNetworksAreTriedHostByHost() {
        val net = HomeNetwork.of(listOf(192, 168, 1, 20))
        assertEquals(listOf("255.255.255.255", "192.168.1.255"), net.broadcasts)
        assertEquals(253, net.hosts.size)
        assertTrue("192.168.1.20" !in net.hosts)
        for (other in listOf(null, listOf(100, 64, 0, 7), listOf(8, 8, 8, 8), listOf(172, 32, 0, 1))) {
            assertEquals(emptyList<String>(), HomeNetwork.of(other).hosts)
        }
    }

    @Test fun theReplysOwnAddressKeepsThePortAndPath() {
        assertEquals(
            listOf("http://172.17.0.2:8100/jellyfin", "http://192.168.1.5:8100/jellyfin", "http://192.168.1.5:8096"),
            answerAddresses("http://172.17.0.2:8100/jellyfin", "192.168.1.5"),
        )
    }
}
