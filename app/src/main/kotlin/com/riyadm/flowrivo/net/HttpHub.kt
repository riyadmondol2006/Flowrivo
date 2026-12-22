package com.riyadm.flowrivo.net

import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.StepFailure
import com.riyadm.flowrivo.core.newId
import com.riyadm.flowrivo.system.HttpHit
import com.riyadm.flowrivo.system.HttpReply
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.*
import java.net.*
import java.util.concurrent.ConcurrentHashMap

/** Decides who counts as being on the local network, and which names a browser may have used to get here. */
object Lan {
    /** Phones on a mobile network often have private addresses too, and there the neighbours are strangers. */
    private val MOBILE = Regex("(v4-)?(rmnet|ccmni|pdp|ppp|wwan|clat).*")
    fun allows(remote: InetAddress, iface: String, sameNetwork: Boolean): Boolean = remote.isLoopbackAddress || !MOBILE.matches(iface) && (sameNetwork || remote.isSiteLocalAddress || remote.isLinkLocalAddress || (remote is Inet6Address && (remote.address[0].toInt() and 0xfe) == 0xfc))
    fun allows(c: Socket): Boolean {
        if (c.inetAddress.isLoopbackAddress) return true
        val ni = runCatching { NetworkInterface.getByInetAddress(c.localAddress) }.getOrNull()
        return allows(c.inetAddress, ni?.name.orEmpty(), ni?.interfaceAddresses.orEmpty().any { it.address != null && samePrefix(it.address.address, c.inetAddress.address, it.networkPrefixLength.toInt()) })
    }
    fun samePrefix(a: ByteArray, b: ByteArray, bits: Int): Boolean = a.size == b.size && bits in 1..a.size * 8 && (0 until bits).all { i -> (a[i / 8].toInt() xor b[i / 8].toInt()) shr (7 - i % 8) and 1 == 0 }

    /**
     * A web page can point its own domain at this phone and then talk to it as if it were its own server. An address, or a
     * name that can't be bought, rules that out. [origin] is sent by browsers when a page makes the request.
     */
    fun trusts(host: String?, origin: String?): Boolean {
        val h = host.orEmpty().trim().lowercase()
        if (!origin.isNullOrEmpty() && origin.lowercase() != "http://$h") return false
        if (h.isEmpty() || h.startsWith("[")) return true
        val name = h.substringBefore(':').trimEnd('.')
        return '.' !in name || Regex("[0-9.]+").matches(name) || listOf(".local", ".lan", ".home", ".internal", ".localdomain", ".home.arpa").any { name.endsWith(it) }
    }
}

/**
 * A small HTTP/1.1 server, enough for webhooks and the browser editor. Anyone on the network can connect, so it gives each
 * connection little time, few neighbours and no more memory than it has actually sent.
 */
class MiniServer(
    private val port: Int, private val scope: CoroutineScope, private val localOnly: () -> Boolean,
    /** Where bodies that aren't text go, or null to never write any. */
    private val dir: File?,
    /** Listens to this phone only, for sign-in pages that come back here. */
    private val loopback: Boolean = false,
    /** Turns a request away by its headers, before its body is read. */
    private val refuse: suspend (Head) -> HttpReply? = { null },
    private val handle: suspend (Request) -> HttpReply,
) {
    class Head(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>)
    class Request(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val body: ByteArray, val file: String, val remote: InetAddress) { val text get() = String(body) }
    private class Refused(val status: Int, message: String) : Exception(message)
    private var socket: ServerSocket? = null
    private var job: Job? = null
    val boundPort get() = socket?.localPort ?: 0
    private val slots = java.util.concurrent.Semaphore(MAX_OPEN)
    private val loading = java.util.concurrent.atomic.AtomicLong()

    fun start() {
        val s = try { ServerSocket().apply { reuseAddress = true; bind(if (loopback) InetSocketAddress(InetAddress.getByName("127.0.0.1"), port) else InetSocketAddress(port)) } } catch (e: IOException) { throw StepFailure("Port $port is already in use") }
        socket = s
        // Its own share of threads: slow visitors must never hold up saving, the shell or anything else that uses this pool.
        job = scope.launch(Dispatchers.IO.limitedParallelism(MAX_OPEN + 1)) {
            while (isActive) {
                val c = try { s.accept() } catch (e: IOException) { if (s.isClosed) break; delay(250); continue }
                if (!slots.tryAcquire()) { runCatching { c.close() }; continue }
                launch { try { c.use { serve(it) } } catch (e: IOException) { } finally { slots.release() } }
            }
        }
    }
    fun stop() { runCatching { socket?.close() }; job?.cancel() }

    /** Gives up at a set moment, however steadily the other side keeps trickling bytes. */
    private class Timed(private val c: Socket, private val from: InputStream) : InputStream() {
        private var end = 0L
        fun within(ms: Long) { end = System.nanoTime() + ms * 1_000_000 }
        private fun arm() { val left = (end - System.nanoTime()) / 1_000_000; if (left <= 0) throw SocketTimeoutException(); c.soTimeout = left.coerceIn(1, 15_000).toInt() }
        override fun read(): Int { arm(); return from.read() }
        override fun read(b: ByteArray, off: Int, len: Int): Int { arm(); return from.read(b, off, len) }
    }

    private suspend fun serve(c: Socket) {
        val out = BufferedOutputStream(c.getOutputStream())
        if (localOnly() && !Lan.allows(c)) return send(out, HttpReply(403, body = "Local network only"), false)
        val timed = Timed(c, c.getInputStream()).apply { within(10_000) }; val inp = BufferedInputStream(timed)
        var taken = 0L
        try {
            val h = head(inp) ?: return
            refuse(h)?.let { return turnAway(c, out, timed, it) }
            val len = when { h.headers["transfer-encoding"] != null -> throw Refused(411, "Send a Content-Length"); else -> h.headers["content-length"]?.let { it.toLongOrNull()?.takeIf { n -> n >= 0 } ?: throw Refused(400, "Bad Content-Length") } ?: 0L }
            if (len > MAX_BODY) throw Refused(413, "Too large")
            taken = len; if (loading.addAndGet(len) > MAX_LOADING) throw Refused(503, "Busy. Try again in a moment")
            if (h.headers["expect"].equals("100-continue", true)) { out.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray()); out.flush() }
            timed.within(120_000)
            // Grows as data arrives. Trusting the length would let a single header claim 25 MB.
            val body = ByteArrayOutputStream(len.coerceAtMost(65_536).toInt()).also { o -> val b = ByteArray(16_384); while (o.size() < len) { val r = inp.read(b, 0, minOf(b.size.toLong(), len - o.size()).toInt()); if (r < 0) return; o.write(b, 0, r) } }.toByteArray()
            val type = h.headers["content-type"].orEmpty(); var file = ""
            if (dir != null && body.isNotEmpty() && !type.startsWith("text/") && "json" !in type && "xml" !in type && "urlencoded" !in type) file = upload(dir, body)
            val reply = try { handle(Request(h.method, h.path, h.query, h.headers, body, file, c.inetAddress)) } catch (e: CancellationException) { throw e } catch (e: Exception) { HttpReply(500, body = e.message ?: "Error") }
            send(out, reply, h.method == "HEAD")
        } catch (e: Refused) { turnAway(c, out, timed, HttpReply(e.status, body = e.message)) } finally { loading.addAndGet(-taken) }
    }
    private fun head(inp: InputStream): Head? {
        val parts = (line(inp) ?: return null).split(' '); if (parts.size < 3) throw Refused(400, "Bad request")
        val headers = HashMap<String, String>()
        while (true) { val l = line(inp) ?: return null; if (l.isEmpty()) break; if (headers.size > 100) throw Refused(431, "Too many headers"); headers[l.substringBefore(':').trim().lowercase()] = l.substringAfter(':', "").trim() }
        fun plain(s: String) = try { URLDecoder.decode(s, "UTF-8") } catch (e: IllegalArgumentException) { throw Refused(400, "Bad address") }
        return Head(parts[0], plain(parts[1].substringBefore('?')), parts[1].substringAfter('?', "").split('&').filter { it.isNotEmpty() }.associate { plain(it.substringBefore('=')) to plain(it.substringAfter('=', "")) }, headers)
    }
    private fun line(i: InputStream): String? { val b = ByteArrayOutputStream(); while (true) { val c = i.read(); if (c < 0) return null; if (c == '\n'.code) return b.toString().trimEnd('\r'); b.write(c); if (b.size() > 16_384) throw Refused(431, "Header too long") } }

    /** Answers, then reads what's still on its way for a moment. Closing on unread data would make the other side miss the answer. */
    private fun turnAway(c: Socket, out: OutputStream, inp: Timed, r: HttpReply) { send(out, r, false); c.shutdownOutput(); inp.within(1_000); val b = ByteArray(16_384); var n = 0; while (n < 2_000_000) { val k = inp.read(b); if (k < 0) break; n += k } }

    /** Uploads are for the flow that's about to run, so old ones don't pile up. */
    @Synchronized private fun upload(dir: File, body: ByteArray): String { dir.mkdirs(); dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }.filterIndexed { i, f -> i >= 40 || System.currentTimeMillis() - f.lastModified() > 86_400_000 }.forEach { it.delete() }; return File(dir, "upload-${newId()}").apply { writeBytes(body) }.path }

    private fun send(o: OutputStream, r: HttpReply, head: Boolean) {
        val f = r.file?.let(::File)?.takeIf { it.isFile }; val bytes = r.body.orEmpty().toByteArray(); val size = f?.length() ?: bytes.size.toLong()
        val h = StringBuilder("HTTP/1.1 ${r.status} ${REASON[r.status] ?: "Status"}\r\n")
        (mapOf("Content-Type" to if (r.mime.startsWith("text/") || "json" in r.mime) "${r.mime}; charset=utf-8" else r.mime, "Content-Length" to "$size", "Connection" to "close", "X-Content-Type-Options" to "nosniff") + r.headers).forEach { (k, v) -> h.append("${k.clean()}: ${v.clean()}\r\n") }
        o.write(h.append("\r\n").toString().toByteArray()); if (!head) { if (f != null) f.inputStream().use { it.copyTo(o) } else o.write(bytes) }; o.flush()
    }
    private fun String.clean() = replace("\r", "").replace("\n", " ")
    private companion object {
        const val MAX_OPEN = 32; const val MAX_BODY = 25_000_000L; const val MAX_LOADING = 60_000_000L
        val REASON = mapOf(200 to "OK", 201 to "Created", 202 to "Accepted", 204 to "No Content", 301 to "Moved Permanently", 302 to "Found", 400 to "Bad Request", 401 to "Unauthorized", 403 to "Forbidden", 404 to "Not Found", 411 to "Length Required", 413 to "Payload Too Large", 431 to "Request Header Fields Too Large", 500 to "Internal Server Error", 503 to "Service Unavailable", 504 to "Gateway Timeout")
    }
}

/** Shares one listening socket per port between all flows that use it. */
object HttpHub {
    private class Shared(val server: MiniServer, var users: Int, @Volatile var localOnly: Boolean, @Volatile var timeoutMs: Long) { val judges = java.util.concurrent.CopyOnWriteArrayList<(MiniServer.Head) -> Verdict>() }
    /** What one flow thinks of a request. The best answer among the flows on a port counts. */
    enum class Verdict { NOT_MINE, WRONG_TOKEN, YES }
    private val open = ConcurrentHashMap<Int, Shared>()
    fun listen(hub: Hub, port: Int, localOnly: Boolean, timeoutMs: Long, judge: (MiniServer.Head) -> Verdict = { Verdict.YES }): Flow<HttpHit> = flow {
        synchronized(open) {
            val s = open[port]
            if (s != null) { s.users++; s.localOnly = s.localOnly || localOnly; s.timeoutMs = maxOf(s.timeoutMs, timeoutMs) } else {
                lateinit var me: Shared
                val server = MiniServer(port, hub.scope, { me.localOnly }, File(hub.app.cacheDir, "http"), refuse = { h -> when (me.judges.maxOfOrNull { it(h) }) { Verdict.YES -> null; Verdict.WRONG_TOKEN -> { delay(400); HttpReply(401, body = "Wrong or missing token") }; else -> HttpReply(404, body = "No flow listens for this") } }) { r ->
                    val id = newId(); val d = CompletableDeferred<HttpReply>(); hub.signals.pendingHttp[id] = d
                    hub.signals.http.emit(HttpHit(id, port, r.method, r.path, r.query, r.headers, if (r.file.isEmpty()) r.text else "", r.file, d))
                    try { withTimeoutOrNull(me.timeoutMs) { d.await() } ?: HttpReply(200, body = "OK") } finally { hub.signals.pendingHttp.remove(id) }
                }
                me = Shared(server, 1, localOnly, timeoutMs); server.start(); open[port] = me
            }
            open[port]!!.judges += judge
        }
        try { hub.signals.http.filter { it.port == port && judge(MiniServer.Head(it.method, it.path, it.query, it.headers)) == Verdict.YES }.collect { emit(it) } } finally { synchronized(open) { open[port]?.let { it.judges -= judge; if (--it.users <= 0) { it.server.stop(); open.remove(port) } } } }
    }
}
