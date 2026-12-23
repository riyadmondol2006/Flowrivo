package com.riyadm.flowrivo

import com.riyadm.flowrivo.net.*
import com.riyadm.flowrivo.shell.runProcess
import com.riyadm.flowrivo.system.HttpReply
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetAddress
import java.net.Socket

class LanTest {
    private fun ip(s: String) = InetAddress.getByName(s)
    @Test fun neighbours() {
        assertTrue(Lan.allows(ip("192.168.1.9"), "wlan0", true)); assertTrue(Lan.allows(ip("10.0.0.9"), "wlan0", false)); assertTrue(Lan.allows(ip("127.0.0.1"), "lo", false)); assertTrue(Lan.allows(ip("fd00::9"), "wlan0", false)); assertTrue("a home's own public IPv6", Lan.allows(ip("2001:db8::9"), "wlan0", true))
        assertFalse(Lan.allows(ip("8.8.8.8"), "wlan0", false)); assertFalse(Lan.allows(ip("2001:db8::9"), "wlan0", false)); for (i in listOf("rmnet_data0", "rmnet0", "ccmni1", "v4-rmnet_data2")) assertFalse(i, Lan.allows(ip("10.0.0.9"), i, true))
    }
    @Test fun prefixes() { fun p(a: String, b: String, n: Int) = Lan.samePrefix(ip(a).address, ip(b).address, n)
        assertTrue(p("192.168.1.2", "192.168.1.200", 24)); assertFalse(p("192.168.1.2", "192.168.2.2", 24)); assertTrue(p("192.168.0.2", "192.168.1.2", 23)); assertTrue(p("2001:db8::1", "2001:db8::2", 64)); assertFalse(p("2001:db8:0:1::1", "2001:db8::2", 64)); assertFalse(p("192.168.1.2", "2001:db8::2", 24)); assertFalse(p("1.2.3.4", "5.6.7.8", 0)) }
    @Test fun rebindingIsRefused() {
        for (h in listOf("192.168.1.5:8765", "[fe80::1]:8765", "localhost:8765", "pixel:8765", "pixel.local:8765", "phone.home.arpa", null)) assertTrue("$h", Lan.trusts(h, null))
        for (h in listOf("evil.com:8765", "192.168.1.5.nip.io", "a.b:8765", "local.evil.com")) assertFalse(h, Lan.trusts(h, null))
        assertTrue(Lan.trusts("192.168.1.5:8765", "http://192.168.1.5:8765")); assertFalse(Lan.trusts("192.168.1.5:8765", "https://evil.com")); assertFalse(Lan.trusts("192.168.1.5:8765", "null"))
    }
}

class MiniServerTest {
    @get:Rule val tmp = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var last: MiniServer.Request? = null
    private var server: MiniServer? = null
    private fun start(files: Boolean = true, refuse: suspend (MiniServer.Head) -> HttpReply? = { null }): Int { val s = MiniServer(0, scope, { true }, if (files) tmp.root else null, loopback = true, refuse = refuse) { last = it; HttpReply(body = "got ${it.body.size}") }; s.start(); server = s; return s.boundPort }
    @After fun done() { server?.stop(); scope.cancel() }
    private fun ask(port: Int, raw: String, body: ByteArray = ByteArray(0)): String = Socket("127.0.0.1", port).use { c -> c.soTimeout = 8000; c.getOutputStream().apply { write(raw.replace("\n", "\r\n").toByteArray()); write(body); flush() }; String(c.getInputStream().readBytes()) }

    @Test fun ordinaryRequests() {
        val p = start(); assertTrue(ask(p, "GET /a%20b?x=1&y=%26 HTTP/1.1\nHost: x\n\n").startsWith("HTTP/1.1 200 OK")); assertEquals("/a b", last!!.path); assertEquals(mapOf("x" to "1", "y" to "&"), last!!.query)
        assertTrue(ask(p, "POST / HTTP/1.1\nContent-Type: text/plain\nContent-Length: 5\n\n", "hello".toByteArray()).endsWith("got 5")); assertEquals("hello", last!!.text); assertEquals("", last!!.file)
        assertTrue(ask(p, "POST / HTTP/1.1\nContent-Type: image/png\nContent-Length: 3\n\n", ByteArray(3)).endsWith("got 3")); assertEquals(3L, java.io.File(last!!.file).length()); assertFalse("got" in ask(p, "HEAD / HTTP/1.1\n\n"))
    }
    @Test fun malformedRequestsGetAnAnswer() {
        val p = start(); fun code(raw: String) = ask(p, raw).substringAfter(' ').take(3)
        assertEquals("400", code("nonsense\n\n")); assertEquals("400", code("GET /%zz HTTP/1.1\n\n")); assertEquals("400", code("POST / HTTP/1.1\nContent-Length: -5\n\n")); assertEquals("400", code("POST / HTTP/1.1\nContent-Length: ten\n\n")); assertEquals("413", code("POST / HTTP/1.1\nContent-Length: 99000000\n\n"))
        assertEquals("411", code("POST / HTTP/1.1\nTransfer-Encoding: chunked\n\n5\nhello\n0\n\n")); assertEquals("431", code("GET / HTTP/1.1\nX: ${"a".repeat(20_000)}\n\n")); assertNull(last)
    }
    @Test fun strangersAreTurnedAwayBeforeTheirBody() { val p = start(files = false, refuse = { if (it.headers["authorization"] == "ok") null else HttpReply(401, body = "no") }); assertTrue(ask(p, "POST / HTTP/1.1\nContent-Length: 300000\n\n", ByteArray(300_000)).endsWith("no")); assertNull(last); ask(p, "POST / HTTP/1.1\nAuthorization: ok\nContent-Type: image/png\nContent-Length: 3\n\n", ByteArray(3)); assertEquals("", last!!.file); assertEquals(0, tmp.root.list()!!.size) }
    @Test fun idleVisitorsDontBlockTheServerOrTheApp() {
        val p = start(); val idle = List(30) { Socket("127.0.0.1", p).apply { getOutputStream().write("GET / HT".toByteArray()) } }
        try { assertTrue(ask(p, "GET / HTTP/1.1\n\n").startsWith("HTTP/1.1 200")); runBlocking { withTimeout(3000) { List(64) { async(Dispatchers.IO) { Thread.sleep(20) } }.awaitAll() } } } finally { idle.forEach { it.close() } }
    }
    @Test fun tooManyVisitorsAreDropped() { val p = start(); val idle = List(32) { Socket("127.0.0.1", p).apply { getOutputStream().write("GET".toByteArray()) } }; try { Thread.sleep(300); assertEquals("", runCatching { ask(p, "GET / HTTP/1.1\n\n") }.getOrDefault("")) } finally { idle.forEach { it.close() } }; Thread.sleep(300); assertTrue(ask(p, "GET / HTTP/1.1\n\n").startsWith("HTTP/1.1 200")) }
    @Test fun oldUploadsAreCleared() { repeat(60) { tmp.newFile("upload-old$it").setLastModified(System.currentTimeMillis() - 200_000_000) }; val p = start(); ask(p, "POST / HTTP/1.1\nContent-Type: image/png\nContent-Length: 1\n\n", ByteArray(1)); assertEquals(1, tmp.root.list()!!.size) }
}

class MqttTest {
    private fun b(vararg i: Int) = ByteArray(i.size) { i[it].toByte() }
    @Test fun packets() {
        assertEquals("a/b" to "hi", Mqtt.message(0x30, b(0, 3) + "a/bhi".toByteArray())); assertEquals("t" to "x", Mqtt.message(0x32, b(0, 1) + "t".toByteArray() + b(0, 9) + "x".toByteArray())); assertEquals("t" to "", Mqtt.message(0x30, b(0, 1, 't'.code)))
        for (bad in listOf(b(), b(0), b(0, 9, 1), b(255, 255), b(0, 1, 't'.code))) assertNull(Mqtt.message(if (bad.size == 3 && bad[1] == 1.toByte()) 0x32 else 0x30, bad))
    }
    @Test fun filters() { assertTrue(Mqtt.matches("home/+/state", "home/lamp/state")); assertTrue(Mqtt.matches("home/#", "home/a/b")); assertFalse(Mqtt.matches("home/+", "home/a/b")); assertFalse(Mqtt.matches("home/a/b", "home/a")) }
}

class ProcessTest {
    private fun sh(c: String, ms: Long = 5000, limit: Int = 4_000_000) = runProcess(arrayOf("sh", "-c", c), ms, limit)
    @Test fun output() { val r = sh("echo hi; echo no >&2; exit 3"); assertEquals("hi", r.out); assertEquals("no", r.err); assertEquals(3, r.code) }
    @Test(timeout = 8000) fun outputIsKeptWhenSomethingStaysRunning() { assertEquals("started", sh("sleep 20 & echo started").out) }
    @Test(timeout = 8000) fun timeouts() { val r = sh("echo first; exec sleep 20", 500); assertEquals(124, r.code); assertEquals("first", r.out); assertEquals("Timed out", r.err) }
    @Test(timeout = 8000) fun hugeOutputIsCut() { val r = sh("yes | head -c 3000000", limit = 1000); assertEquals(0, r.code); assertTrue(r.out.length < 20_000); assertTrue("cut" in r.out) }
    @Test(timeout = 8000) fun stoppingATaskStopsTheCommand() = runBlocking {
        val f = java.io.File.createTempFile("flowrivo", "pid"); val j = launch { runInterruptible(Dispatchers.IO) { sh("echo $$ > ${f.path}; exec sleep 60", 0) } }
        while (f.length() == 0L) delay(20)
        val pid = f.readText().trim().toLong(); val alive = { ProcessHandle.of(pid).map { it.isAlive }.orElse(false) }
        j.cancelAndJoin(); withTimeoutOrNull(4000) { while (alive()) delay(20) }; assertFalse(alive()); f.delete(); Unit
    }
}

class ShortcutKeyTest {
    @Test fun aKeyFitsOneTaskOnly() {
        val k = com.riyadm.flowrivo.system.Shortcuts.keyFor("secret", "lights"); val fits = com.riyadm.flowrivo.system.Shortcuts::fits
        assertTrue(fits("secret", "lights", k)); assertFalse(fits("secret", "door", k)); assertFalse(fits("other", "lights", k)); assertFalse(fits("secret", "lights", null)); assertFalse(fits("secret", "lights", ""))
    }
}
