package com.riyadm.flowrivo.net

import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.Need
import com.riyadm.flowrivo.core.StepFailure
import com.riyadm.flowrivo.core.newId
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.*
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLSocketFactory

/** MQTT 3.1.1 at QoS 0: one shared connection that reconnects by itself. */
object Mqtt {
    private val messages = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 128)
    private val topics = ConcurrentHashMap<String, Int>()
    private var job: Job? = null
    @Volatile private var out: DataOutputStream? = null
    val connected = MutableStateFlow(false)

    fun matches(filter: String, topic: String): Boolean {
        val f = filter.split('/'); val t = topic.split('/')
        f.forEachIndexed { i, p -> if (p == "#") return true; if (i >= t.size || p != "+" && p != t[i]) return false }
        return f.size == t.size
    }
    private fun check(hub: Hub) { if (hub.prefs.mqttHost.isBlank()) throw StepFailure("Add your MQTT broker in Settings first", Need.API_KEY) }

    fun subscribe(hub: Hub, topic: String): Flow<Pair<String, String>> = flow {
        check(hub); val new = topics.merge(topic, 1, Int::plus) == 1
        // Listen before asking, or a stored message arrives while nobody is listening yet.
        try { messages.onSubscription { ensure(hub); if (new) withContext(Dispatchers.IO) { runCatching { sendSubscribe(topic) } } }.filter { matches(topic, it.first) }.collect { emit(it) } } finally { release(topic) }
    }
    suspend fun publish(hub: Hub, topic: String, payload: String, retain: Boolean) = withContext(Dispatchers.IO) {
        check(hub)
        if (connected.value) { packet(0x30 or if (retain) 1 else 0, text(topic) + payload.toByteArray()) } else open(hub).use { s -> DataOutputStream(BufferedOutputStream(s.getOutputStream())).let { o -> packet(0x30 or if (retain) 1 else 0, text(topic) + payload.toByteArray(), o); packet(0xE0, ByteArray(0), o) } }
    }
    @Synchronized private fun release(topic: String) { topics.computeIfPresent(topic) { _, n -> if (n <= 1) null else n - 1 }; if (topics.isEmpty()) job?.cancel() }
    @Synchronized private fun ensure(hub: Hub) {
        if (job?.isActive == true) return
        val before = job
        job = hub.scope.launch(Dispatchers.IO) { before?.join(); var wait = 1000L; while (isActive) { val began = android.os.SystemClock.elapsedRealtime()
            // Anything at all, not only a lost connection: one packet we can't read mustn't end this loop for good.
            try { session(hub) } catch (e: CancellationException) { throw e } catch (e: Exception) { android.util.Log.i("Flowrivo", "mqtt: ${e.message}") }
            if (android.os.SystemClock.elapsedRealtime() - began > 60_000) wait = 1000; delay(wait); wait = (wait * 2).coerceAtMost(120_000) } }
    }
    private fun open(hub: Hub): Socket {
        val p = hub.prefs; val plain = Socket()
        try {
            plain.connect(java.net.InetSocketAddress(p.mqttHost, p.mqttPort), 15_000); plain.soTimeout = 90_000
            val s = if (p.mqttTls) ((SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(plain, p.mqttHost, p.mqttPort, true) as javax.net.ssl.SSLSocket).apply { sslParameters = sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }; startHandshake() } else plain
            val pass = hub.vault.get("mqtt"); var flags = 2; var body = text("flowrivo-${newId()}")
            if (p.mqttUser.isNotBlank()) { flags = flags or 0x80; body += text(p.mqttUser); if (pass != null) { flags = flags or 0x40; body += text(pass) } }
            val o = DataOutputStream(BufferedOutputStream(s.getOutputStream())); packet(0x10, text("MQTT") + byteArrayOf(4, flags.toByte(), 0, 60) + body, o)
            val i = DataInputStream(s.getInputStream()); val (type, ack) = read(i); if (type != 0x20 || ack.getOrNull(1)?.toInt() != 0) throw IOException("The broker refused the connection (code ${ack.getOrNull(1)})")
            return s
        } catch (e: Throwable) { runCatching { plain.close() }; throw e }
    }
    private suspend fun session(hub: Hub) = coroutineScope {
        val s = open(hub); val i = DataInputStream(BufferedInputStream(s.getInputStream())); val o = DataOutputStream(BufferedOutputStream(s.getOutputStream()))
        // A blocked read doesn't notice being cancelled, so close the socket under it.
        launch(start = CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { runCatching { s.close() } } }
        launch { while (true) { delay(45_000); packet(0xC0, ByteArray(0), o) } }
        try { out = o; connected.value = true; topics.keys.forEach { sendSubscribe(it) }; while (isActive) { val (t, b) = read(i); if (t and 0xF0 == 0x30) message(t, b)?.let { messages.emit(it) } } } finally { if (out === o) { connected.value = false; out = null }; coroutineContext.cancelChildren() }
    }
    /** Topic and payload of a PUBLISH packet, or null when its lengths don't add up. */
    internal fun message(head: Int, b: ByteArray): Pair<String, String>? {
        if (b.size < 2) return null
        val n = (b[0].toInt() and 255 shl 8) or (b[1].toInt() and 255); val from = 2 + n + if (head and 6 != 0) 2 else 0
        return if (from > b.size) null else String(b, 2, n) to String(b, from, b.size - from)
    }
    private fun sendSubscribe(t: String) = packet(0x82, byteArrayOf(0, 1) + text(t) + byteArrayOf(0))
    private fun text(s: String) = s.toByteArray().let { byteArrayOf((it.size shr 8).toByte(), it.size.toByte()) + it }
    private fun packet(head: Int, body: ByteArray, o: DataOutputStream? = out) { val w = o ?: throw IOException("Not connected"); synchronized(w) { w.write(head); var n = body.size; do { var b = n % 128; n /= 128; if (n > 0) b = b or 128; w.write(b) } while (n > 0); w.write(body); w.flush() } }
    private fun read(i: DataInputStream): Pair<Int, ByteArray> { val h = i.readUnsignedByte(); var n = 0; var m = 1; while (true) { val b = i.readUnsignedByte(); n += (b and 127) * m; if (b and 128 == 0) break; m *= 128; if (m > 128 * 128 * 128) throw IOException("Bad packet") }; if (n > 5_000_000) throw IOException("Message too large"); return h to ByteArray(n).also { i.readFully(it) } }
}
