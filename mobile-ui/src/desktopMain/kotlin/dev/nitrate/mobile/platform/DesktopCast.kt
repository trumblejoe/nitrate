package dev.nitrate.mobile.platform

import dev.nitrate.android.words.said
import dev.nitrate.core.cast.Cast
import dev.nitrate.core.cast.CastChannel
import dev.nitrate.core.cast.CastFrame
import dev.nitrate.core.cast.CastStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import javax.jmdns.JmmDNS
import javax.jmdns.ServiceEvent
import javax.jmdns.ServiceListener

/**
 * Casting from the PC, without Google's framework (Android's and iOS's only): Chromecasts found
 * on the network (DNS-SD `_googlecast._tcp` through JmDNS, on every network the PC is on), then a
 * TLS connection to the chosen one speaking the open Cast protocol (core [CastFrame], [CastChannel]):
 * Jellyfin's receiver started, its messages carried both ways, the line kept alive, the receiver
 * stopped on Stop casting. What to play and what it says are the server client's, as on the phone.
 */
class DesktopCast(private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)) : CastControl {
    companion object {
        /** The one for the app run (the devices found stay known between lists). */
        val shared: DesktopCast by lazy { DesktopCast() }
    }

    /** Reads the receiver's messages (set by the app from its server client). */
    @Volatile var parse: (String) -> CastStatus? = { null }

    private val _state = MutableStateFlow(CastState())
    override val state: StateFlow<CastState> = _state.asStateFlow()

    /** A device as found: where to reach it. */
    private data class Found(val device: CastDevice, val host: String, val port: Int, val serviceName: String)

    private val found = ConcurrentHashMap<String, Found>()
    private var mdns: JmmDNS? = null

    private val listener = object : ServiceListener {
        override fun serviceAdded(event: ServiceEvent) {
            // Asks for its address and TXT record; serviceResolved follows.
            mdns?.requestServiceInfo(event.type, event.name, 3_000)
        }

        override fun serviceRemoved(event: ServiceEvent) {
            found.values.removeIf { it.serviceName == event.name }
            publish()
        }

        override fun serviceResolved(event: ServiceEvent) {
            val info = event.info ?: return
            val txt = info.propertyNames.toList().associateWith { info.getPropertyString(it).orEmpty() }
            val (id, name, model) = CastChannel.device(txt, info.name) ?: return
            val host = (info.inet4Addresses.firstOrNull() ?: info.inetAddresses.firstOrNull())?.hostAddress ?: return
            add(CastDevice(id, name, model), host, info.port.takeIf { it > 0 } ?: 8009, event.name)
        }
    }

    /** A device found on the network (or named by address), listed until it's gone. */
    fun add(device: CastDevice, host: String, port: Int, serviceName: String = device.id) {
        found[device.id] = Found(device, host, port, serviceName)
        publish()
    }

    private fun publish() = _state.update { it.copy(devices = found.values.map { f -> f.device }.sortedBy { d -> d.name.lowercase() }) }

    /** Starts looking the first time a list shows, then keeps listening (devices come and go) for the rest of the run. */
    @Synchronized
    override fun discover(on: Boolean) {
        if (!on || mdns != null) return
        mdns = runCatching { JmmDNS.Factory.getInstance().apply { addServiceListener(SERVICE, listener) } }
            .onFailure { println("Nitrate: couldn't look for Chromecasts: ${it.message}") }
            .getOrNull()
    }

    /** One connection to a device, while casting. */
    private inner class Line(val target: Found) {
        private val socket = trustingTls().createSocket() as javax.net.ssl.SSLSocket
        private lateinit var out: OutputStream
        private var requestId = 1
        @Volatile var running: CastChannel.Running? = null
        private var jobs = mutableListOf<Job>()

        fun open() {
            socket.connect(InetSocketAddress(target.host, target.port), CONNECT_TIMEOUT_MS)
            socket.startHandshake()
            out = socket.outputStream
            write(CastChannel.connect(CastChannel.RECEIVER))
            write(CastChannel.launch(Cast.RECEIVER_APP_ID, requestId++))
            jobs += scope.launch { read() }
            jobs += scope.launch {
                while (isActive) {
                    delay(CastChannel.PING_MS)
                    runCatching { write(CastChannel.ping()) }.onFailure { ended(this@Line) }
                }
            }
        }

        @Synchronized
        fun write(frame: CastFrame) {
            out.write(frame.encode())
            out.flush()
        }

        private fun read() {
            val input = DataInputStream(socket.inputStream)
            val header = ByteArray(4)
            runCatching {
                while (true) {
                    input.readFully(header)
                    val body = ByteArray(CastFrame.length(header).also { require(it in 0..MAX_FRAME) })
                    input.readFully(body)
                    heard(CastFrame.decode(body) ?: continue)
                }
            }
            ended(this)
        }

        private fun heard(frame: CastFrame) {
            val type = CastChannel.type(frame)
            when {
                frame.namespace == CastChannel.HEARTBEAT && type == "PING" -> write(CastChannel.pong(frame.source))
                frame.namespace == CastChannel.RECEIVER_NS -> {
                    val app = CastChannel.running(frame, Cast.RECEIVER_APP_ID)
                    val was = running
                    when {
                        app != null && was == null -> {
                            // Jellyfin's receiver is up: talk to it.
                            running = app
                            write(CastChannel.connect(app.transportId))
                            _state.update { it.copy(connected = target.device, connecting = null) }
                        }
                        app == null && was != null && CastChannel.idle(frame) -> ended(this)
                    }
                }
                // The receiver closed (someone else cast to the device, or it stopped by itself).
                frame.namespace == CastChannel.CONNECTION && type == "CLOSE" -> ended(this)
                frame.namespace == Cast.NAMESPACE ->
                    parse(frame.payload)?.let { status -> _state.update { it.copy(status = status, statusAtMs = System.currentTimeMillis()) } }
            }
        }

        fun send(payload: String) {
            val app = running ?: return
            write(CastChannel.app(app.transportId, Cast.NAMESPACE, payload))
        }

        /** Stop casting: the receiver closes and the line is let go. */
        fun stop() {
            running?.let { app -> runCatching { write(CastChannel.stop(app.sessionId, requestId++)) } }
            close()
        }

        fun close() {
            jobs.forEach { it.cancel() }
            runCatching { socket.close() }
        }
    }

    @Volatile private var line: Line? = null

    override fun connect(deviceId: String) {
        val target = found[deviceId] ?: return
        line?.close()
        _state.update { it.copy(connecting = target.device, connected = null, status = null) }
        scope.launch {
            val next = Line(target)
            line = next
            runCatching { next.open() }.onFailure {
                println("Nitrate: couldn't cast to ${target.device.name}: ${it.said()}")
                ended(next)
            }
        }
    }

    /** A line ended (closed, lost, or the receiver went): casting stops, if it was this one's. */
    private fun ended(which: Line) {
        which.close()
        if (line !== which) return
        line = null
        _state.update { it.copy(connected = null, connecting = null, status = null) }
    }

    override fun disconnect() {
        val current = line ?: return
        line = null
        scope.launch { current.stop() }
        _state.update { it.copy(connected = null, connecting = null, status = null) }
    }

    override fun send(message: String) {
        val current = line ?: return
        scope.launch { runCatching { current.send(message) }.onFailure { ended(current) } }
    }

    /**
     * TLS that takes the device's own certificate: a Chromecast's is signed for the device by
     * Google, not by an authority the PC knows, and senders without Google's framework connect
     * this way (only to the device on the local network the user picked).
     */
    private fun trustingTls(): javax.net.ssl.SSLSocketFactory {
        val trustAll = object : javax.net.ssl.X509TrustManager {
            override fun checkClientTrusted(chain: Array<out java.security.cert.X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out java.security.cert.X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = emptyArray()
        }
        return javax.net.ssl.SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustAll), java.security.SecureRandom()) }.socketFactory
    }
}

private const val SERVICE = "_googlecast._tcp.local."
private const val CONNECT_TIMEOUT_MS = 5_000
private const val MAX_FRAME = 64 * 1024
