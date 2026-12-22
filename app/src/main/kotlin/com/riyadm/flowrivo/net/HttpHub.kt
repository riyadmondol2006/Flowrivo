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

/** A small HTTP/1.1 server, enough for webhooks and the browser editor. */
class MiniServer(private val port: Int, private val scope: CoroutineScope, private val localOnly: () -> Boolean, private val dir: File, private val handle: suspend (Request) -> HttpReply) {
    class Request(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val body: ByteArray, val file: String, val remote: InetAddress) { val text get() = String(body) }
    private var socket: ServerSocket? = null
    private var job: Job? = null
    fun start() {
        val s = try { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port)) } } catch (e: IOException) { throw StepFailure("Port $port is already in use") }
        socket = s
        job = scope.launch(Dispatchers.IO) { while (isActive) { val c = try { s.accept() } catch (e: IOException) { break }; launch { runCatching { c.use { serve(it) } } } } }
    }
    fun stop() { runCatching { socket?.close() }; job?.cancel() }

    private fun isLocal(a: InetAddress) = a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress || (a is Inet6Address && (a.address[0].toInt() and 0xfe) == 0xfc)

    private suspend fun serve(c: Socket) {
        c.soTimeout = 15_000
        val out = BufferedOutputStream(c.getOutputStream())
        if (localOnly() && !isLocal(c.inetAddress)) return send(out, HttpReply(403, body = "Local network only"), false)
        val inp = BufferedInputStream(c.getInputStream())
        val first = line(inp) ?: return
        val parts = first.split(' '); if (parts.size < 3) return send(out, HttpReply(400, body = "Bad request"), false)
        val headers = HashMap<String, String>()
        while (true) { val l = line(inp) ?: return; if (l.isEmpty()) break; if (headers.size > 100) return; headers[l.substringBefore(':').trim().lowercase()] = l.substringAfter(':', "").trim() }
        val len = headers["content-length"]?.toLongOrNull() ?: 0
        if (len > MAX) return send(out, HttpReply(413, body = "Too large"), false)
        if (headers["expect"].equals("100-continue", true)) { out.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray()); out.flush() }
        val body = ByteArray(len.toInt()); var n = 0; while (n < body.size) { val r = inp.read(body, n, body.size - n); if (r < 0) return; n += r }
        val uri = parts[1]; val path = URLDecoder.decode(uri.substringBefore('?'), "UTF-8")
        val q = uri.substringAfter('?', "").split('&').filter { it.isNotEmpty() }.associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }
        val type = headers["content-type"].orEmpty(); var file = ""
        if (body.isNotEmpty() && !type.startsWith("text/") && "json" !in type && "xml" !in type && "urlencoded" !in type) { dir.mkdirs(); file = File(dir, "upload-${newId()}").apply { writeBytes(body) }.path }
        val reply = try { handle(Request(parts[0], path, q, headers, body, file, c.inetAddress)) } catch (e: CancellationException) { throw e } catch (e: Exception) { HttpReply(500, body = e.message ?: "Error") }
        send(out, reply, parts[0] == "HEAD")
    }
    private fun line(i: InputStream): String? { val b = ByteArrayOutputStream(); while (true) { val c = i.read(); if (c < 0) return if (b.size() == 0) null else b.toString(); if (c == '\n'.code) return b.toString().trimEnd('\r'); b.write(c); if (b.size() > 16_384) return null } }
    private fun send(o: OutputStream, r: HttpReply, head: Boolean) {
        val f = r.file?.let(::File)?.takeIf { it.isFile }; val bytes = r.body.orEmpty().toByteArray(); val size = f?.length() ?: bytes.size.toLong()
        val h = StringBuilder("HTTP/1.1 ${r.status} ${REASON[r.status] ?: "Status"}\r\n")
        (mapOf("Content-Type" to if (r.mime.startsWith("text/") || "json" in r.mime) "${r.mime}; charset=utf-8" else r.mime, "Content-Length" to "$size", "Connection" to "close", "X-Content-Type-Options" to "nosniff") + r.headers).forEach { (k, v) -> h.append("${k.clean()}: ${v.clean()}\r\n") }
        o.write(h.append("\r\n").toString().toByteArray()); if (!head) { if (f != null) f.inputStream().use { it.copyTo(o) } else o.write(bytes) }; o.flush()
    }
    private fun String.clean() = replace("\r", "").replace("\n", " ")
    private companion object { const val MAX = 25_000_000L; val REASON = mapOf(200 to "OK", 201 to "Created", 204 to "No Content", 301 to "Moved Permanently", 302 to "Found", 400 to "Bad Request", 401 to "Unauthorized", 403 to "Forbidden", 404 to "Not Found", 413 to "Payload Too Large", 500 to "Internal Server Error", 504 to "Gateway Timeout") }
}

/** Shares one listening socket per port between all flows that use it. */
object HttpHub {
    private class Shared(val server: MiniServer, var users: Int, @Volatile var localOnly: Boolean)
    private val open = ConcurrentHashMap<Int, Shared>()
    fun listen(hub: Hub, port: Int, localOnly: Boolean, timeoutMs: Long): Flow<HttpHit> = flow {
        synchronized(open) {
            val s = open[port]
            if (s != null) { s.users++; s.localOnly = s.localOnly || localOnly } else {
                lateinit var me: Shared
                val server = MiniServer(port, hub.scope, { me.localOnly }, File(hub.app.cacheDir, "http")) { r ->
                    val id = newId(); val d = CompletableDeferred<HttpReply>(); hub.signals.pendingHttp[id] = d
                    hub.signals.http.emit(HttpHit(id, port, r.method, r.path, r.query, r.headers, if (r.file.isEmpty()) r.text else "", r.file, d))
                    try { withTimeoutOrNull(timeoutMs) { d.await() } ?: HttpReply(200, body = "OK") } finally { hub.signals.pendingHttp.remove(id) }
                }
                me = Shared(server, 1, localOnly); server.start(); open[port] = me
            }
        }
        try { hub.signals.http.filter { it.port == port }.collect { emit(it) } } finally { synchronized(open) { open[port]?.let { if (--it.users <= 0) { it.server.stop(); open.remove(port) } } } }
    }
}
