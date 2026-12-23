package com.riyadm.flowrivo.core

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/** Runs the script library in Node when it's installed, with a stand-in for the bridge that writes down every call. */
class ScriptTest {
    private fun quote(s: String) = JsonPrimitive(s).toString()
    private val bridge = """
var calls=[],set={},lists={},logs=[],vars={AIR:'on',City:'Dhaka'};
var __f={global:n=>vars[n]??vars[n.toUpperCase()]??null,local:n=>set[n]??null,setGlobal:(n,v)=>{vars[n]=v},setLocal:(n,v)=>{set[n]=v},setList:(n,j)=>{lists[n]=JSON.parse(j)},flash:t=>calls.push(['flash',t]),log:t=>logs.push(t),exit:()=>calls.push(['exit']),
runTask:(n,a,b)=>{calls.push(['task',n,a,b]);return true},readFile:p=>p=='a.txt'?'hello':null,writeFile:(p,t,a)=>{calls.push(['write',p,t,a]);return true},shell:(c,r,t)=>c=='bad'?null:'out',pause:ms=>calls.push(['pause',ms]),active:n=>n=='Night',running:n=>false,settings:p=>true,
action:(i,a)=>{a=JSON.parse(a);calls.push([i,a]);var v=i=='var.convert'?{got:a.given.toUpperCase()}:i=='file.list'?{found1:'a',found2:'b'}:i=='scr.get'?{was:'old'}:{};return JSON.stringify({ok:i!='net.wifi',error:i=='net.wifi'?'Needs Shizuku':'',vars:v})}};
var window=globalThis;
"""
    private fun run(code: String, values: Map<String, String> = emptyMap(), lists: Map<String, List<String>> = emptyMap(), libs: String = ""): JsonObject {
        assumeTrue("Node isn't installed", runCatching { ProcessBuilder("node", "--version").start().waitFor(20, TimeUnit.SECONDS) }.getOrDefault(false))
        val f = File.createTempFile("script", ".js"); try {
            f.writeText(bridge + "var end=" + ScriptLibrary.wrap(code, libs, values, lists, ::quote) + ";\nprocess.stdout.write(JSON.stringify({end,calls,set,lists,logs,vars}));")
            val p = ProcessBuilder("node", f.path).redirectErrorStream(true).start(); val out = p.inputStream.bufferedReader().readText(); assertTrue(p.waitFor(60, TimeUnit.SECONDS))
            return runCatching { Json.parseToJsonElement(out).jsonObject }.getOrElse { throw AssertionError(out.take(1500)) }
        } finally { f.delete() }
    }
    private fun JsonObject.text(k: String, n: String) = getValue(k).jsonObject[n]?.jsonPrimitive?.contentOrNull
    private val JsonObject.end get() = getValue("end").jsonPrimitive.content

    @Test fun variablesGoInAndComeBack() {
        val r = run("""
            count = Number(count) + 1; name += '!'; same = same;
            var total = 5 * 2, extra = 'x'; let place = 'home'; const done = true; var box = {a: 1}; var nothing;
            arr.push('c,d'); var fresh = []; fresh = [1, 2]; function helper() { var inner = 1; return inner }
            for (var i = 0; i < 3; i++) helper();
        """, mapOf("count" to "4", "name" to "Ann \"A\"", "same" to "1", "gone" to "z"), mapOf("arr" to listOf("a", "b"), "keep" to listOf("1")))
        assertEquals("ok", r.end); assertEquals("5", r.text("set", "count")); assertEquals("Ann \"A\"!", r.text("set", "name")); assertNull(r.text("set", "same")); assertEquals("10", r.text("set", "total")); assertEquals("x", r.text("set", "extra")); assertEquals("home", r.text("set", "place")); assertEquals("true", r.text("set", "done")); assertEquals("""{"a":1}""", r.text("set", "box"))
        assertFalse("inner" in r.getValue("set").jsonObject || "helper" in r.getValue("set").jsonObject || "nothing" in r.getValue("set").jsonObject); assertEquals("""["a","b","c,d"]""", r.getValue("lists").jsonObject["arr"].toString()); assertEquals("""["1","2"]""", r.getValue("lists").jsonObject["fresh"].toString()); assertFalse("keep" in r.getValue("lists").jsonObject)
    }
    @Test fun functionsRunActions() {
        val r = run("""
            var ok = setBT(true); var refused = setWifi(false); var big = convert('abc', 'toUpperCase'); var files = listFiles('Download', false);
            say('hi', undefined, undefined, 'media'); elemText('S', 'E', 'end', 'new'); performTask('Backup', 5, 'one'); tk.flash('Woo'); silentMode('off'); var here = global('air'); setGlobal('City', 'Rome'); setLocal('part', 7);
            var both = [profileActive('Night'), taskRunning('x'), readFile('a.txt'), readFile('no'), shell('bad')].join('|'); console.log('a', 1); callBlock('x'); wait(5); fl.set('direct', {x: 1}); var made = fl.action('app.home').ok; exit();
        """)
        assertEquals("ok", r.end); val set = r.getValue("set").jsonObject; fun s(n: String) = set[n]?.jsonPrimitive?.content
        assertEquals("true", s("ok")); assertEquals("false", s("refused")); assertEquals("ABC", s("big")); assertEquals("a\nb", s("files")); assertEquals("on", s("here")); assertEquals("7", s("part")); assertEquals("true|false|hello||", s("both")); assertEquals("""{"x":1}""", s("direct")); assertEquals("true", s("made")); assertEquals("Rome", r.text("vars", "City"))
        val calls = r.getValue("calls").toString()
        for (want in listOf("""["net.bluetooth",{"set":"on"}]""", """["net.wifi",{"set":"off"}]""", """"value":"oldnew"""", """["task","Backup","one",null]""", """["flash","Woo"]""", """["snd.mode",{"mode":"sound"}]""", """["exit"]""", """["pause",5]""", """"stream":"media"""")) assertTrue("$want in $calls", want in calls)
        val logs = r.getValue("logs").toString(); assertTrue(logs, "Needs Shizuku" in logs && "a 1" in logs && "callBlock: Android" in logs)
    }
    @Test fun earlyEndsAndMistakes() {
        assertEquals("9", run("x1 = 9; if (true) return; x1 = 1", mapOf("x1" to "2")).text("set", "x1")); assertTrue("not defined" in run("nope()").end); assertTrue(run("var a1 = lib(2)", libs = "function lib(n){return n*2}").text("set", "a1") == "4")
    }
    @Test fun namesAreSafe() { assertFalse(ScriptLibrary.usable("class")); assertFalse(ScriptLibrary.usable("flash")); assertTrue(ScriptLibrary.usable("result")); assertEquals(ScriptLibrary.names.size, ScriptLibrary.names.toSet().size); assertTrue(ScriptLibrary.functions.size >= 100) }
}
