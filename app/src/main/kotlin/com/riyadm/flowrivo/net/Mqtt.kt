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
        ensure(hub); if (new) withContext(Dispatchers.IO) { runCatching { sendSubscribe(topic) } }
        try { messages.filter { matches(topic, it.first) }.collect { emit(it) } } finally { topics.computeIfPresent(topic) { _, n -> if (n <= 1) null else n - 1 }; if (topics.isEmpty()) { job?.cancel(); job = null } }
    }
    suspend fun publish(hub: Hub, topic: String, payload: String, retain: Boolean) = withContext(Dispatchers.IO) {
        check(hub)
        if (connected.value) { packet(0x30 or if (retain) 1 else 0, text(topic) + payload.toByteArray()) } else open(hub).use { s -> DataOutputStream(BufferedOutputStream(s.getOutputStream())).let { o -> packet(0x30 or if (retain) 1 else 0, text(topic) + payload.toByteArray(), o); packet(0xE0, ByteArray(0), o) } }
    }
    @Synchronized private fun ensure(hub: Hub) {
        if (job?.isActive == true) return
        job = hub.scope.launch(Dispatchers.IO) { var wait = 1000L; while (isActive) { try { session(hub); wait = 1000 } catch (e: IOException) { android.util.Log.i("Flowrivo", "mqtt: ${e.message}") } finally { connected.value = false; out = null }; delay(wait); wait = (wait * 2).coerceAtMost(120_000) } }
    }
    private fun open(hub: Hub): Socket {
        val p = hub.prefs; val s = if (p.mqttTls) (SSLSocketFactory.getDefault().createSocket(p.mqttHost, p.mqttPort) as javax.net.ssl.SSLSocket).apply { sslParameters = sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }; startHandshake() } else Socket(p.mqttHost, p.mqttPort)
        s.soTimeout = 90_000
        val pass = hub.vault.get("mqtt"); var flags = 2; var body = text("flowrivo-${newId()}")
        if (p.mqttUser.isNotBlank()) { flags = flags or 0x80; body += text(p.mqttUser); if (pass != null) { flags = flags or 0x40; body += text(pass) } }
        val o = DataOutputStream(BufferedOutputStream(s.getOutputStream())); packet(0x10, text("MQTT") + byteArrayOf(4, flags.toByte(), 0, 60) + body, o)
        val i = DataInputStream(s.getInputStream()); val (type, ack) = read(i); if (type != 0x20 || ack.getOrNull(1)?.toInt() != 0) { s.close(); throw IOException("The broker refused the connection (code ${ack.getOrNull(1)})") }
        return s
    }
    private suspend fun session(hub: Hub) = coroutineScope {
        val s = open(hub); val i = DataInputStream(BufferedInputStream(s.getInputStream())); out = DataOutputStream(BufferedOutputStream(s.getOutputStream())); connected.value = true
        coroutineContext.job.invokeOnCompletion { runCatching { s.close() } }
        topics.keys.forEach { sendSubscribe(it) }
        val ping = launch { while (true) { delay(45_000); packet(0xC0, ByteArray(0)) } }
        try { while (isActive) { val (t, b) = read(i); if (t and 0xF0 == 0x30) { val n = (b[0].toInt() and 255 shl 8) or (b[1].toInt() and 255); val skip = if (t and 6 != 0) 2 else 0; messages.emit(String(b, 2, n) to String(b, 2 + n + skip, b.size - 2 - n - skip)) } } } finally { ping.cancel(); s.close() }
    }
    private fun sendSubscribe(t: String) = packet(0x82, byteArrayOf(0, 1) + text(t) + byteArrayOf(0))
    private fun text(s: String) = s.toByteArray().let { byteArrayOf((it.size shr 8).toByte(), it.size.toByte()) + it }
    private fun packet(head: Int, body: ByteArray, o: DataOutputStream? = out) { val w = o ?: throw IOException("Not connected"); synchronized(w) { w.write(head); var n = body.size; do { var b = n % 128; n /= 128; if (n > 0) b = b or 128; w.write(b) } while (n > 0); w.write(body); w.flush() } }
    private fun read(i: DataInputStream): Pair<Int, ByteArray> { val h = i.readUnsignedByte(); var n = 0; var m = 1; while (true) { val b = i.readUnsignedByte(); n += (b and 127) * m; if (b and 128 == 0) break; m *= 128; if (m > 128 * 128 * 128) throw IOException("Bad packet") }; if (n > 5_000_000) throw IOException("Message too large"); return h to ByteArray(n).also { i.readFully(it) } }
}
