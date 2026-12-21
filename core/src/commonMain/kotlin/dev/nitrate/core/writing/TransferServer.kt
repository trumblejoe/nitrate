package dev.nitrate.core.writing

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import io.ktor.http.decodeURLPart
import io.ktor.http.decodeURLQueryComponent
import io.ktor.network.selector.SelectorManager
import io.ktor.network.sockets.InetSocketAddress
import io.ktor.network.sockets.ServerSocket
import io.ktor.network.sockets.Socket
import io.ktor.network.sockets.aSocket
import io.ktor.network.sockets.openReadChannel
import io.ktor.network.sockets.openWriteChannel
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.readByte
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.incrementAndFetch
import kotlin.time.TimeSource

/*
 * The screenplay transfer page: a small web server on the local network, the same on every app
 * (Android phone and TV, the desktop app, iPhone/iPad), over Ktor's sockets.
 */

/** What the transfer page can do with documents; [WritingStore] in the app, a fake in tests. */
interface TransferDocs {
    fun list(): List<WritingDoc>
    suspend fun read(id: String): String?
    suspend fun create(text: String): String

    /** Script [id] ([text]) as a [format] file, printed as the user's settings say. */
    suspend fun export(id: String, text: String, format: ExportFormat): ByteArray = format.bytes(text)
}

data class HttpRequest(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val body: ByteArray) {
    /** The body's length as the headers give it. */
    val length: Int get() = headers["content-length"]?.toIntOrNull() ?: 0

    companion object {
        /** Upload limit. Screenplays are a few hundred KB; this leaves room for files with images. */
        const val MAX_BODY = 25 * 1024 * 1024
        private const val MAX_HEADER_BYTES = 16 * 1024

        /** How long the sender may go quiet (headers, or between pieces of the body) before the request is dropped. */
        const val QUIET_MS = 20_000L

        /** Reads one HTTP/1.1 request. Returns null for anything malformed, too large or cut short. */
        suspend fun read(input: ByteReadChannel): HttpRequest? = readHead(input)?.let { readBody(input, it) }

        /** The request line and headers ([body] empty), within [QUIET_MS]; null when malformed or the body would be too large. */
        suspend fun readHead(input: ByteReadChannel): HttpRequest? = runCatching { withTimeoutOrNull(QUIET_MS) { readHeadOrFail(input) } }.getOrNull()

        /**
         * [head] with its body ([HttpRequest.length] bytes) read in pieces, each allowed [QUIET_MS]: a large
         * upload over a slow link takes as long as it needs while it keeps arriving.
         */
        suspend fun readBody(input: ByteReadChannel, head: HttpRequest): HttpRequest? = runCatching {
            val body = ByteArray(head.length)
            var read = 0
            while (read < body.size) {
                val n = withTimeoutOrNull(QUIET_MS) { input.readAvailable(body, read, minOf(64 * 1024, body.size - read)) } ?: return null
                if (n < 0) return null
                read += n
            }
            head.copy(body = body)
        }.getOrNull()

        private suspend fun readHeadOrFail(input: ByteReadChannel): HttpRequest? {
            // Headers end at the first blank line.
            val head = StringBuilder()
            while (!head.endsWith("\r\n\r\n") && !head.endsWith("\n\n")) {
                if (head.length >= MAX_HEADER_BYTES) return null
                if (input.isClosedForRead) return null
                head.append((input.readByte().toInt() and 0xff).toChar())
            }
            val lines = head.toString().split(Regex("\r?\n")).filter { it.isNotEmpty() }
            val (method, target) = lines.firstOrNull()?.split(' ')?.takeIf { it.size >= 2 }?.let { it[0] to it[1] } ?: return null
            val headers = lines.drop(1).mapNotNull { line ->
                line.indexOf(':').takeIf { it > 0 }?.let { line.substring(0, it).trim().lowercase() to line.substring(it + 1).trim() }
            }.toMap()
            val length = headers["content-length"]?.toIntOrNull() ?: 0
            if (length < 0 || length > MAX_BODY) return null
            val path = target.substringBefore('?')
            val query = target.substringAfter('?', "").split('&').filter { it.contains('=') }.associate {
                it.substringBefore('=').decodeURLQueryComponent(plusIsSpace = true) to it.substringAfter('=').decodeURLQueryComponent(plusIsSpace = true)
            }
            return HttpRequest(method.uppercase(), path.decodeURLPart(), query, headers, ByteArray(0))
        }
    }
}

class HttpResponse(val status: Int, val contentType: String, val body: ByteArray, val headers: Map<String, String> = emptyMap()) {
    suspend fun write(out: ByteWriteChannel) {
        val reason = when (status) { 200 -> "OK"; 400 -> "Bad Request"; 403 -> "Forbidden"; 404 -> "Not Found"; 413 -> "Payload Too Large"; 500 -> "Internal Server Error"; 503 -> "Service Unavailable"; else -> "Error" }
        val head = buildString {
            append("HTTP/1.1 $status $reason\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("Connection: close\r\n")
            headers.forEach { (k, v) -> append("$k: $v\r\n") }
            append("\r\n")
        }
        out.writeFully(head.encodeToByteArray())
        out.writeFully(body)
        out.flush()
    }

    companion object {
        fun text(status: Int, message: String) = HttpResponse(status, "text/plain; charset=utf-8", message.encodeToByteArray())
        fun json(body: String) = HttpResponse(200, "application/json; charset=utf-8", body.encodeToByteArray())
    }
}

/**
 * The transfer page's routes. Every API call needs the PIN shown on the TV, as an
 * `X-Nitrate-Pin` header or a `pin` query parameter (for plain download links).
 */
@OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)
class TransferHandler(
    private val docs: TransferDocs,
    private val pin: String,
    /** The app's words in its language (the page and every message are worded through it). */
    private val say: suspend (Words) -> String,
    /** Wrong PINs allowed before every API call is refused. */
    private val maxBadPins: Int = Int.MAX_VALUE,
    /** Told the count after each wrong PIN (the server turns itself off at [maxBadPins]). */
    private val onBadPin: (count: Int) -> Unit = {},
) {
    private val badPins = kotlin.concurrent.atomics.AtomicInt(0)

    /**
     * Whether [head] (no body yet) may go on to have its body read: the page and API calls with the
     * right PIN. Anything else is answered by [handle] without reading what it sends.
     */
    fun admits(head: HttpRequest): Boolean =
        !head.path.startsWith("/api/") || (badPins.load() < maxBadPins && pinMatches(head))

    private fun pinMatches(req: HttpRequest): Boolean {
        val given = req.headers["x-nitrate-pin"] ?: req.query["pin"].orEmpty()
        return sameInConstantTime(given.encodeToByteArray(), pin.encodeToByteArray())
    }

    /** Answers [req]; never throws (a failing store answers 500). */
    suspend fun handle(req: HttpRequest): HttpResponse =
        try { route(req) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { HttpResponse.text(500, say(words("transfer_http_failed", e.message.orEmpty()))) }

    private suspend fun route(req: HttpRequest): HttpResponse {
        if (req.method == "GET" && (req.path == "/" || req.path == "/index.html")) {
            return HttpResponse(200, "text/html; charset=utf-8", page(say).encodeToByteArray())
        }
        if (!req.path.startsWith("/api/")) return HttpResponse.text(404, say(words("transfer_http_not_found")))
        if (badPins.load() >= maxBadPins) return HttpResponse.text(403, say(words("transfer_http_turned_off")))
        if (!pinMatches(req)) {
            onBadPin(badPins.incrementAndFetch())
            return HttpResponse.text(403, say(words("transfer_http_bad_pin")))
        }

        val download = Regex("^/api/docs/([A-Za-z0-9-]+)\\.(fountain|fadein|pdf|fdx)$").find(req.path)
        return when {
            req.method == "GET" && req.path == "/api/docs" -> {
                val untitled = say(Scripts.shown(null))
                HttpResponse.json(
                    docs.list().joinToString(",", "[", "]") { """{"id":"${it.id}","title":${jsonString(it.title.ifBlank { untitled })},"modified":${it.modifiedMs}}""" },
                )
            }
            req.method == "GET" && download != null -> {
                val (id, ext) = download.destructured
                val text = docs.read(id) ?: return HttpResponse.text(404, say(words("transfer_http_no_script")))
                val format = ExportFormat.entries.first { it.extension == ext }
                HttpResponse(
                    200, format.mime, docs.export(id, text, format),
                    mapOf("Content-Disposition" to "attachment; filename=\"${Scripts.fileName(text, format)}\""),
                )
            }
            req.method == "POST" && req.path == "/api/upload" -> {
                if (req.body.isEmpty()) return HttpResponse.text(400, say(words("transfer_http_empty")))
                val text = runCatching { Scripts.importText(req.body) }.getOrElse { return HttpResponse.text(400, say(words("transfer_http_unreadable", it.message.orEmpty()))) }
                val id = docs.create(text)
                HttpResponse.json("""{"id":"$id","title":${jsonString(say(Scripts.shownTitle(text)))}}""")
            }
            else -> HttpResponse.text(404, say(words("transfer_http_not_found")))
        }
    }

    private fun jsonString(s: String) = buildString {
        append('"')
        for (c in s) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c < ' ' -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> append(c)
        }
        append('"')
    }

    /** Compares without stopping at the first difference, so timing says nothing about the PIN. */
    private fun sameInConstantTime(a: ByteArray, b: ByteArray): Boolean {
        var diff = a.size xor b.size
        for (i in 0 until maxOf(a.size, b.size)) diff = diff or (a.getOrElse(i) { 0 }.toInt() xor b.getOrElse(i) { 0 }.toInt())
        return diff == 0
    }

    companion object {
        /**
         * The page in the app's language: [PAGE]'s `{{name}}` marks replaced (HTML-escaped) and its
         * `{{js:name}}` marks as JavaScript strings.
         */
        suspend fun page(say: suspend (Words) -> String): String {
            val title = html(say(words("transfer_page_title")))
            val choose = """<label class="button">${html(say(words("transfer_page_choose")))}<input id="file" type="file" multiple accept=".fdx,.fadein,.fountain,.txt" hidden></label>"""
            val marks = mapOf(
                "{{lang}}" to html(say(words("transfer_page_lang"))),
                "{{title}}" to title,
                "{{intro}}" to html(say(words("transfer_page_intro"))),
                "{{pin}}" to html(say(words("transfer_page_pin"))),
                "{{open}}" to html(say(words("transfer_page_open"))),
                "{{drop}}" to html(say(words("transfer_page_drop", CHOOSE_MARK))).replace(CHOOSE_MARK, choose),
                "{{js:empty}}" to jsString(html(say(words("transfer_page_empty")))),
                "{{js:sent}}" to jsString(say(words("transfer_page_sent", "{title}"))),
                "{{js:bad_pin}}" to jsString(say(words("transfer_http_bad_pin"))),
            )
            return marks.entries.fold(PAGE) { page, (mark, text) -> page.replace(mark, text) }
        }

        /** Where the "choose files" button goes inside the drop line's sentence. */
        private const val CHOOSE_MARK = "\u0001"

        private fun html(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

        /** [s] as a single-quoted JavaScript string, safe inside a script element. */
        private fun jsString(s: String) = buildString {
            append('\'')
            for (c in s) when {
                c == '\'' -> append("\\'")
                c == '\\' -> append("\\\\")
                c == '<' -> append("\\u003c")
                c < ' ' -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
                else -> append(c)
            }
            append('\'')
        }

        /** Self-contained page: lists scripts with download links, and uploads dropped or chosen files. */
        private val PAGE = """
<!doctype html><html lang="{{lang}}"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>{{title}}</title>
<style>
:root{color-scheme:light dark;--bg:#0b0d12;--fg:#ece6dc;--muted:#b9b2a6;--accent:#e8a33d;--on-accent:#1e1404;--card:#161a22}
@media (prefers-color-scheme:light){:root{--bg:#faf8f4;--fg:#1b1a17;--muted:#5d574d;--card:#fff;--accent:#9a5d08;--on-accent:#fff}}
body{margin:0;font:16px/1.5 system-ui,sans-serif;background:var(--bg);color:var(--fg)}
main{max-width:720px;margin:0 auto;padding:32px 16px}
h1{margin:0 0 4px;font-size:28px}p{color:var(--muted);margin:0 0 20px}
input[type=password]{font:inherit;padding:10px 12px;border-radius:8px;border:1px solid var(--muted);background:var(--card);color:var(--fg);width:10em;letter-spacing:.2em}
button,label.button{font:inherit;padding:10px 16px;border-radius:8px;border:0;background:var(--accent);color:var(--on-accent);font-weight:600;cursor:pointer}
ul{list-style:none;padding:0;margin:20px 0}li{background:var(--card);border-radius:10px;padding:14px 16px;margin-bottom:10px;display:flex;gap:12px;align-items:center;flex-wrap:wrap}
li span{flex:1;min-width:12em}li a{color:var(--accent);font-weight:600}
#drop{border:2px dashed var(--muted);border-radius:12px;padding:24px;text-align:center;margin-top:16px}
#drop.over{border-color:var(--accent)}#msg{min-height:1.5em;color:var(--accent)}
</style></head><body><main>
<h1>{{title}}</h1><p>{{intro}}</p>
<form id="login"><input id="pin" type="password" inputmode="numeric" autocomplete="off" placeholder="{{pin}}"> <button>{{open}}</button></form>
<div id="app" hidden>
<ul id="list"></ul>
<div id="drop">{{drop}}</div>
<p id="msg"></p></div>
<script>
let pin=sessionStorage.getItem('pin')||'';
const byId=id=>document.getElementById(id);
async function api(path,opts={}){const r=await fetch(path,{...opts,headers:{'X-Nitrate-Pin':pin,...(opts.headers||{})}});if(r.status===403){sessionStorage.removeItem('pin');byId('app').hidden=true;byId('login').hidden=false;throw new Error({{js:bad_pin}});}if(!r.ok)throw new Error(await r.text());return r;}
async function load(){const docs=await (await api('/api/docs')).json();byId('login').hidden=true;byId('app').hidden=false;
const list=byId('list');list.textContent='';if(!docs.length){list.innerHTML='<li><span>'+{{js:empty}}+'</span></li>';}
for(const d of docs){const li=document.createElement('li');const s=document.createElement('span');s.textContent=d.title+' — '+new Date(d.modified).toLocaleString();li.append(s);
for(const ext of ['pdf','fdx','fadein','fountain']){const a=document.createElement('a');a.href='/api/docs/'+d.id+'.'+ext+'?pin='+encodeURIComponent(pin);a.textContent='.'+ext;li.append(a);}list.append(li);}}
async function upload(files){for(const f of files){try{const r=await api('/api/upload',{method:'POST',body:f});const j=await r.json();byId('msg').textContent={{js:sent}}.replace('{title}',j.title);}catch(e){byId('msg').textContent=f.name+': '+e.message;}}load();}
byId('login').onsubmit=e=>{e.preventDefault();pin=byId('pin').value.trim();sessionStorage.setItem('pin',pin);load().catch(e=>byId('msg').textContent=e.message);};
byId('file').onchange=e=>upload(e.target.files);
const drop=byId('drop');drop.ondragover=e=>{e.preventDefault();drop.classList.add('over');};drop.ondragleave=()=>drop.classList.remove('over');
drop.ondrop=e=>{e.preventDefault();drop.classList.remove('over');upload(e.dataTransfer.files);};
if(pin)load().catch(()=>{});
</script></main></body></html>
""".trimIndent()
    }
}

/**
 * A small web server on the local network, on only while the user has it switched on.
 * Turns itself off after [IDLE_MS] without requests or [MAX_BAD_PINS] wrong PINs.
 */
class TransferServer(private val docs: TransferDocs, private val say: suspend (Words) -> String) {
    data class State(val running: Boolean = false, val address: String? = null, val pin: String? = null, val note: Words? = null)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    @Volatile private var scope: CoroutineScope? = null
    private var selector: SelectorManager? = null
    private var socket: ServerSocket? = null
    @Volatile private var lastRequest = TimeSource.Monotonic.markNow()
    /** At most this many requests at once; more are turned away (a 25 MB body each is the most memory one can take). */
    private val connections = kotlinx.coroutines.sync.Semaphore(MAX_CONNECTIONS)

    /** Starts listening; [state] says running (with the address and PIN) once it is. */
    fun start(hostAddress: String?) {
        if (_state.value.running || scope != null) return
        // A failure in one request never takes the app down with it.
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Default + kotlinx.coroutines.CoroutineExceptionHandler { _, _ -> }).also { scope = it }
        s.launch {
            val sel = SelectorManager(Dispatchers.Default).also { selector = it }
            val server = PORTS.firstNotNullOfOrNull { port -> runCatching { aSocket(sel).tcp().bind("0.0.0.0", port) }.getOrNull() }
            if (server == null) {
                stop(words("transfer_ports_busy", PORTS.first, PORTS.last))
                return@launch
            }
            socket = server
            lastRequest = TimeSource.Monotonic.markNow()
            val pin = newPin()
            val handler = TransferHandler(docs, pin, say, MAX_BAD_PINS) { count ->
                if (count >= MAX_BAD_PINS) stop(words("transfer_bad_pins", MAX_BAD_PINS))
            }
            val port = (server.localAddress as? InetSocketAddress)?.port
            _state.value = State(true, hostAddress?.let { h -> port?.let { "http://$h:$it" } }, pin)
            launch {
                while (isActive) {
                    delay(30_000)
                    if (lastRequest.elapsedNow().inWholeMilliseconds > IDLE_MS) stop(words("transfer_idle"))
                }
            }
            while (isActive) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                if (!connections.tryAcquire()) { runCatching { client.close() }; continue }
                launch { try { serve(client, handler) } finally { connections.release() } }
            }
            // Stopped listening for some other reason than being turned off: say so.
            if (scope === s) stop(words("transfer_stopped"))
        }
    }

    private suspend fun serve(client: Socket, handler: TransferHandler) {
        try {
            lastRequest = TimeSource.Monotonic.markNow()
            val input = client.openReadChannel()
            val head = HttpRequest.readHead(input)
            val response = when {
                head == null -> HttpResponse.text(413, say(words("transfer_http_too_large")))
                // Refused before its body is read (no PIN, wrong PIN, turned off): nothing it sends is kept.
                !handler.admits(head) -> handler.handle(head)
                else -> HttpRequest.readBody(input, head)?.let { handler.handle(it) } ?: HttpResponse.text(400, say(words("transfer_http_upload_stopped")))
            }
            lastRequest = TimeSource.Monotonic.markNow()
            val out = client.openWriteChannel(autoFlush = false)
            withTimeoutOrNull(60_000) { runCatching { response.write(out); out.flushAndClose() } }
        } finally {
            runCatching { client.close() }
        }
    }

    fun stop(note: Words? = null) {
        // Turned off before the socket closes, so the listening loop waking from it doesn't say "stopped" over [note].
        val s = scope
        scope = null
        runCatching { socket?.close() }
        socket = null
        runCatching { selector?.close() }
        selector = null
        s?.cancel()
        _state.value = State(note = note)
    }

    companion object {
        val PORTS = 8765..8775
        const val IDLE_MS = 15 * 60 * 1000L
        const val MAX_BAD_PINS = 5
        const val MAX_CONNECTIONS = 8

        /** Six digits from the platform's secure random source (a random UUID's bits). */
        @OptIn(kotlin.uuid.ExperimentalUuidApi::class)
        private fun newPin(): String {
            val bits = kotlin.uuid.Uuid.random().toLongs { high, _ -> high }
            return ((bits ushr 1) % 900_000 + 100_000).toString()
        }
    }
}
