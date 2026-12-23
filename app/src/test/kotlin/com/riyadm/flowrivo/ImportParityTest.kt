package com.riyadm.flowrivo

import com.riyadm.flowrivo.actions.AllActions
import com.riyadm.flowrivo.actions.KeyList
import com.riyadm.flowrivo.actions.NavKeys
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.engine.Signal
import com.riyadm.flowrivo.engine.TriggerRegistry
import com.riyadm.flowrivo.engine.extras
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Imports exports laid out like real ones and checks that each step still means the same. */
class ImportParityTest {
    private fun read(name: String) = TaskerImport(AllActions.registry, TriggerRegistry::byCode).read(javaClass.classLoader!!.getResourceAsStream("tasker/$name")!!)
    private val file by lazy { read("actions.prj.xml") }
    private val world by lazy { read("profiles.prj.xml") }
    private fun task(name: String) = file.tasks.first { it.name == name }
    /** The nth step of a type in a task. */
    private fun step(task: String, type: String, n: Int = 0): Step = task(task).steps.filter { it.type == type }.getOrNull(n) ?: throw AssertionError("$task has no $type #$n, only ${task(task).steps.map { it.type }}")
    private fun has(task: String, type: String, vararg want: Pair<String, String>, n: Int = 0) { val s = step(task, type, n); want.forEach { (k, v) -> assertEquals("$task, $type.$k", v, s.args[k]) } }
    private fun flow(name: String) = world.flows.first { it.name == name }
    private fun leaf(flow: String, type: String) = flow(flow).trigger.leaves().firstOrNull { it.type == type } ?: throw AssertionError("$flow has no $type, only ${flow(flow).trigger.leaves()}")

    @Test fun everythingLandsOnSomethingReal() {
        val r = AllActions.registry; assertEquals(mapOf("Action 433" to 1, "Action 9999" to 1), file.unsupported)
        file.tasks.forEach { t -> assertEquals("${t.name}: broken blocks", emptyMap<Int, String>(), Blocks.of(t.steps).problems); t.steps.filter { it.type != "import.unknown" }.forEach { s -> val spec = r.find(s.type)?.spec ?: error("${t.name}: ${s.type}")
            s.args.forEach { (k, v) -> val f = spec.field(k) ?: error("${t.name}: ${s.type} has no $k"); if (f.type == FieldType.CHOICE && '%' !in v) assertTrue("${t.name}: ${s.type}.$k can't be \"$v\"", f.choices.any { it.id == v }); if (f.type == FieldType.VARIABLE && v.isNotEmpty() && s.type != "var.clear") assertTrue("${s.type}.$k: $v", VAR_NAME.matches(v.removeSuffix("()"))) }
            if (s.enabled) spec.fields.filter { it.required && it.default.isEmpty() }.forEach { f -> assertFalse("${t.name}: ${s.type} needs ${f.key}", s.args[f.key].isNullOrBlank()) } } }
        val used = file.tasks.flatMap { it.steps }.map { it.type }.toSet(); assertTrue("only ${used.size} kinds of step are covered", used.size >= 60)
        world.flows.forEach { f -> f.trigger.leaves().filter { it.type != "import.unknown" }.forEach { l -> val s = TriggerRegistry.find(l.type)!!.spec; l.args.filterKeys { !it.startsWith("_") }.forEach { (k, v) -> val fd = s.fields.firstOrNull { it.key == k } ?: error("${f.name}: ${l.type} has no $k"); if (fd.type == FieldType.CHOICE && '%' !in v) assertTrue("${f.name}: ${l.type}.$k can't be \"$v\"", fd.choices.any { it.id == v }) } } }
        assertTrue(world.flows.flatMap { it.trigger.leaves() }.map { it.type }.toSet().size >= 15)
    }
    @Test fun projectAndTaskSettings() { val p = file.projects.single(); assertEquals("Everyday", p.name); assertEquals("home", p.icon); val t = task("Flow control"); assertEquals(Collision.PARALLEL, t.collision); assertEquals(7, t.priority); assertTrue(t.keepAwake); assertEquals(p.id, t.projectId) }

    @Test fun soundAndScreen() { val t = "Sound and screen"
        has(t, "vol.media", "level" to "7", "show" to "false", "sound" to "true"); has(t, "vol.ring", "level" to "%ring"); has(t, "snd.mode", "mode" to "silent"); has(t, "snd.mode", "mode" to "vibrate", n = 1); has(t, "disp.shade", "set" to "close"); has(t, "disp.brightness", "level" to "128"); has(t, "disp.auto", "set" to "toggle"); has(t, "disp.timeout", "s" to "30", "m" to "1")
        has(t, "disp.rotate", "set" to "%rotate"); has(t, "disp.dark", "mode" to "auto"); has(t, "snd.dnd", "mode" to "priority", "calls" to "contacts", "messages" to "nobody", "repeat" to "true", "alarms" to "true", "media" to "false"); has(t, "disp.density", "size" to "85")
        assertEquals(listOf("screenshot", "back", "power"), task(t).steps.filter { it.type == "ui.button" }.map { it.args["button"] }); has(t, "ui.key", "key" to "DPAD_DOWN", "times" to "3"); has(t, "ui.key", "key" to "VOLUME_DOWN", n = 1); assertTrue("Turn off is a step", task(t).steps.any { it.type == "disp.off" })
        has(t, "alert.beep", "freq" to "8000", "ms" to "1000", "stream" to "media"); has(t, "alert.say", "text" to "Hello %CNAME", "stream" to "ringer", "pitch" to "5", "speed" to "6", "async" to "true"); has(t, "alert.vibrate", "ms" to "200"); has(t, "alert.vibrate_pattern", "pattern" to "0,100,50,100")
    }
    @Test fun notices() { val t = "Notices"
        has(t, "alert.flash", "text" to "Hi %par1", "long" to "true"); has(t, "alert.notify", "title" to "Door", "text" to "Open since %TIME", "icon" to "home", "number" to "2", "ongoing" to "true", "importance" to "high", "again" to "false", "vibrate" to "0,200", "category" to "Doors")
        has(t, "alert.notify_led", "led" to "#0000FF", "rate" to "700", "importance" to "normal"); has(t, "alert.notify_vibrate", "pattern" to "0,100", "importance" to "max", "again" to "true"); has(t, "alert.notify_sound", "sound" to "Music/a.mp3", "importance" to "min"); has(t, "alert.cancel", "title" to "Door"); has(t, "alert.torch", "set" to "toggle")
        has(t, "ask.message", "title" to "Old popup", "text" to "Some text", "timeout" to "8"); assertNull(step(t, "ask.message").args["image"]); has(t, "ask.tasks", "text" to "Pick one", "t1" to "Lights on", "t2" to "Lights off", "timeout" to "10")
    }
    @Test fun dialogs() { val t = "Dialogs"
        has(t, "ask.message", "title" to "Sure?", "text" to "Delete it?", "b1" to "Yes", "b2" to "No", "timeout" to "30"); has(t, "var.set", "name" to "Answer", "to" to "%button"); has(t, "ask.list", "mode" to "single", "title" to "Pick", "items" to "%choices", "timeout" to "45", "nofilter" to "true", "text" to "Which one"); has(t, "var.set", "name" to "Picked", "to" to "%selected1 at %selected_index1", n = 1)
        has(t, "ask.input", "title" to "Name", "default" to "Bob", "type" to "email", "select" to "true", "timeout" to "60", "var" to "input", "must" to "true"); has(t, "ask.input", "title" to "PIN", "var" to "pin", "type" to "pin", "timeout" to "40", n = 1); assertNull(step(t, "ask.input", 1).args["must"]); has(t, "ask.pick", "type" to "date", "title" to "When")
        has(t, "ask.progress", "do" to "show", "progress" to "40", "max" to "80"); has(t, "ask.progress", "do" to "hide", n = 1); has(t, "ask.confirm_identity", "type" to "biometric", "title" to "Unlock", "var" to "ok", "timeout" to "60", "also" to "true")
    }
    @Test fun web() { val t = "Web"
        has(t, "net.request", "method" to "POST", "url" to "https://example.com/api", "headers" to "Accept:application/json", "query" to "day=mon\nmax=5", "body" to "{\"a\":1}", "timeout" to "45", "follow" to "true", "cookies" to "false")
        val c = step(t, Blocks.IF).cond as Cond.Group; assertEquals(listOf(Cond.Test("%http_code", Op.EQ, "200"), Cond.Test("%http_data", Op.MATCHES, "*ok*")), c.items); has(t, "var.set", "to" to "%http_data.name"); has(t, "alert.flash", "text" to "Failed: %http_code")
        has(t, "net.get", "server" to "www.big.com", "path" to "run.pl", "data" to "colour=red\nscent=rosy"); has(t, "net.post", "data" to "name=Fred"); assertEquals("HTTPD=%http_data\nHTTPR=%http_code", step(t, "var.set_many").args["names"]); has(t, "var.set", "to" to "%HTTPD (%HTTPR)", n = 1)
        has(t, "net.wifi", "set" to "on"); has(t, "net.bluetooth", "set" to "%bt"); has(t, "net.bt_connect", "do" to "disconnect", "device" to "Car", "timeout" to "20"); has(t, "net.ping", "avg" to "avg", "count" to "4"); assertEquals("import.unknown", task(t).steps.last().type)
    }
    @Test fun variables() { val t = "Variables"
        has(t, "var.set", "name" to "total", "to" to "%total+1", "maths" to "true", "digits" to "2"); has(t, "var.clear", "name" to "tmp*", "pattern" to "true", "locals" to "true"); has(t, "var.add", "name" to "Count", "by" to "2", "wrap" to "10"); has(t, "var.subtract", "by" to "1"); has(t, "var.random", "min" to "1", "max" to "6"); has(t, "var.split", "by" to "\\n"); has(t, "var.join", "by" to ";", "delete" to "true")
        has(t, "var.convert", "how" to "dec_bin", "var" to "dec"); has(t, "var.section", "from" to "2", "length" to "3", "fit" to "true", "var" to "part"); has(t, "var.replace", "find" to "a+", "nocase" to "true", "matches" to "found", "replace" to "true", "with" to "b"); has(t, "var.set_many", "names" to "%a,%b", "values" to "1,2", "keep" to "false"); has(t, "list.set", "split" to " "); has(t, "list.push", "at" to "1", "fill" to "true"); has(t, "list.pop", "at" to "2", "to" to "gone")
        has(t, "list.process", "how" to "sort"); has(t, "list.merge", "names" to "%names\n%ages", "type" to "format", "format" to "%names is %ages", "var" to "merged"); has(t, "var.match", "type" to "simple", "pattern" to "I am \$name, #age"); has(t, "date.format", "from" to "format", "in" to "2026-01-31", "infmt" to "yyyy-MM-dd", "out" to "dd/MM/yyyy", "var" to "day", "unit" to "days", "offset" to "2"); has(t, "date.format", "from" to "seconds", "out" to "EEEE", "var" to "weekday", n = 1)
        has(t, "json.format", "format" to "pretty", "indent" to "2", "var" to "doc"); has(t, "var.map", "in" to "50", "d" to "255", "digits" to "2", "clamp" to "true", "var" to "scaled"); has(t, "var.test", "type" to "length", "var" to "len")
    }
    @Test fun flowControl() { val t = task("Flow control")
        val go = t.steps.filter { it.type == Blocks.GOTO }; assertEquals("loop_start", step("Flow control", Blocks.GOTO).args["to"]); assertEquals("number", go[1].args["to"])
        // Web actions gained a step after them, so the jump to step 9 has to land one further on.
        assertEquals("net.get", t.steps[7 + 1 - 1].let { if (it.type == "net.get") it else t.steps[8] }.type); val target = t.steps[go[1].args["number"]!!.toInt() - 1]; assertEquals("net.get", target.type)
        has("Flow control", "flow.wait", "ms" to "250", "s" to "2"); val w = step("Flow control", "flow.wait_until"); assertNull(w.cond); assertEquals("2", w.args["s"]); assertEquals(Cond.Group(GroupMode.ALL, listOf(Cond.Test("%WIFI", Op.MATCHES, "on"), Cond.Test("%BATT", Op.GT, "50"))), CondText.parse(w.args["test"]!!))
        has("Flow control", "flow.run_task", "task" to "Child", "par1" to "one %Count", "par2" to "two", "result" to "back", "overwrite" to "false"); val i = t.steps.indexOfFirst { it.type == "flow.run_task" }; assertEquals("Stop after Perform Task", Blocks.STOP, t.steps[i + 1].type); has("Flow control", Blocks.RETURN, "value" to "%back", "stop" to "true"); assertEquals("The end", step("Flow control", "flow.anchor").label); assertEquals("The original closes blocks by itself", Blocks.END_IF, t.steps.last().type)
    }
    @Test fun nestedWaitConditionsSurvive() { val c = Cond.Group(GroupMode.ANY, listOf(Cond.Test("%a", Op.EVEN), Cond.Group(GroupMode.ALL, listOf(Cond.Test("%b", Op.EQ, "x or y"), Cond.Test("%c", Op.NOT_SET))))); assertEquals(c, CondText.parse(CondText.write(c))); assertEquals(Cond.Test("%x", Op.NOT_SET), CondText.parse("%x isn't set")); assertEquals("%x is odd", CondText.write(Cond.Test("%x", Op.ODD))) }
    @Test fun files() { val t = "Files"
        has(t, "file.write", "file" to "Tasker/log.txt", "append" to "true", "line" to "true"); has(t, "file.read", "var" to "text"); has(t, "file.read_line", "n" to "3", "var" to "line"); has(t, "file.copy", "from" to "a.txt", "to" to "b/"); has(t, "file.list", "folder" to "Download", "match" to "*.jpg", "root" to "true", "sort" to "date_d", "var" to "files"); has(t, "file.zip", "delete" to "true", "level" to "9"); has(t, "file.info", "file" to "a.txt"); has(t, "var.set", "name" to "size", "to" to "%file_size")
        has(t, "file.sql", "file" to "x.db", "sql" to "SELECT name,age FROM people WHERE age > ? ORDER BY name", "args" to "18", "div" to "|", "var" to "rows", "write" to "false"); has(t, "media.photo", "camera" to "front", "file" to "DCIM/me_%TIMES.jpg", "gallery" to "true"); has(t, "img.load", "image" to "DCIM/x.jpg", "max" to "1000"); has(t, "img.resize", "w" to "%w"); has(t, "img.save", "quality" to "90", "close" to "true"); has(t, "media.record", "source" to "2", "codec" to "aac"); has(t, "media.play", "start" to "5", "stream" to "alarm", "async" to "false")
    }
    @Test fun phoneAndSystem() { val t = "Phone and system"
        has(t, "phone.sms", "to" to "%CNUM", "text" to "On my way"); has(t, "phone.sms_data", "b64" to "true", "port" to "6000"); has(t, "phone.call", "auto" to "true"); val block = step(t, "phone.screen"); assertFalse("Blocking outgoing calls must not turn into blocking incoming ones", block.enabled); has(t, "phone.screen", "who" to "%call_number", "allow" to "block", "reject" to "true", "nonote" to "true", n = 1); has(t, "app.launch", "app" to "com.spotify.music"); has(t, "app.close", "app" to "com.example.game", "force" to "false"); has(t, "media.control", "do" to "next")
        has(t, "sys.intent", "action" to "com.example.ACTION", "cat" to "BROWSABLE", "e1" to "level:5", "pkg" to "com.example", "target" to "activity"); has(t, "sys.alarm_set", "h" to "7", "m" to "30", "label" to "Work"); has(t, "sys.clip_set", "secret" to "true"); has(t, "code.shell", "cmd" to "ls /sdcard", "as" to "root", "timeout" to "120", "out" to "out", "err" to "errs"); has(t, "code.js", "code" to "flash(selected[0]); setGlobal('Done', http_code);")
        has(t, "set.custom", "type" to "system", "name" to "screen_brightness", "read" to "was"); assertEquals("Rings %alarm_clock by %alarm_app", step(t, "alert.flash").args["text"]); assertEquals("At %loc, %loc_lat", step(t, "alert.flash", 1).args["text"]); has(t, "loc.get", "timeout" to "30", "accuracy" to "50", "last" to "true")
        has(t, "date.format", "from" to "now", "offset" to "60", "unit" to "minutes", "var" to "event_start"); has(t, "date.format", "offset" to "90", "var" to "event_end", n = 1); has(t, "cal.edit", "do" to "add", "title" to "Dentist", "start" to "%event_start", "place" to "Town"); has(t, "cal.edit", "do" to "update", "id" to "42", "free" to "true", n = 1); has(t, "fl.tile", "slot" to "3", "tap" to "Lights on", "label" to "Lamp", "subtitle" to "sub", "locked" to "true", "collapse" to "true")
        assertFalse(step(t, "alert.torch").enabled); val odd = task(t).steps.last(); assertEquals("import.unknown", odd.type); assertEquals("keep me", odd.args["arg0"]); assertFalse(odd.enabled)
    }
    @Test fun oddsAndEnds() { val t = "Odds and ends"
        has(t, "net.wifi_sleep", "policy" to "2"); has(t, "fl.quick", "search" to "Flash"); assertFalse(step(t, "fl.icon").enabled); has(t, "alert.category", "category" to "Doors"); has(t, "alert.throttle", "do" to "add", "seconds" to "10", "app" to "com.google.android.apps.maps"); has(t, "drive.sign_in", "full" to "true"); has(t, "drive.upload", "file" to "DCIM/a.jpg", "folder" to "Photos/2026", "replace" to "true", "share" to "false")
        has(t, "drive.list", "by" to "query", "kind" to "folders", "query" to "name contains 'a'"); has(t, "drive.download", "by" to "id", "id" to "abc123", "to" to "Download/"); has(t, "drive.trash", "do" to "restore", "by" to "path", "folder" to "Photos", "name" to "a.jpg"); has(t, "ui.keys", "keys" to "write(Hello),Tab"); has(t, "sys.device_owner", "do" to "suspend", "app" to "com.example")
        has(t, "scr.show", "screen" to "Panel", "mode" to "overlay", "block" to "true", "x" to "50%", "y" to "25%", "wait" to "true"); has(t, "scr.show", "mode" to "overlay", "x" to "10%", "y" to "20%", "w" to "200", "h" to "50%", "close" to "5", "wait" to "false", n = 1); has(t, "scr.set", "element" to "Volume", "prop" to "value", "value" to "7"); has(t, "scr.text", "text" to "Now %MTRACK", "how" to "replace")
        has(t, "scr.place", "x" to "10", "y" to "20"); has(t, "scr.place", "w" to "300", "h" to "80", n = 1); assertNull(step(t, "scr.place", 1).args["x"]); has(t, "fl.engine", "do" to "off"); has(t, "fl.flow", "flow" to "Night mode", "set" to "toggle"); has(t, "ask.list", "title" to "What now?", "items" to "Lights\nNothing"); assertEquals("%item", step(t, "alert.flash").args["text"])
        assertTrue(task(t).note, "Lights ran Lights on" in task(t).note)
    }
    @Test fun pluginSettingsSurvive() {
        val s = step("Plugin", "fl.plugin"); assertEquals("15", s.args["timeout"]); val p = s.args["plugin"]!!.split('|', limit = 3); assertEquals("com.termux.tasker/com.termux.tasker.EditConfigurationActivity", p[0]); assertEquals("pull.sh", p[1])
        assertTrue(p[2], "\"com.termux.tasker.extra.EXECUTABLE\":\"pull.sh %http_code\"" in p[2]); assertTrue("\"com.termux.tasker.extra.VERSION_CODE\":6" in p[2]); assertTrue("\"com.termux.tasker.extra.TERMINAL\":false" in p[2]); assertFalse("<null>" in p[2]); assertTrue("[\"%stdout\\nOutput\\nThe <B>stdout</B>\",\"%result\"]" in p[2]); assertTrue("\"net.dinglisch.android.tasker.RELEVANT_VARIABLES\":\"a\"" in p[2])
    }
    @Test fun builtInNamesAndWords() {
        val c = step("State", Blocks.IF).cond as Cond.Group; assertEquals(Cond.Test("%LOCKED", Op.MATCHES, "true"), c.items[0]); assertEquals(Cond.Test(",%PACTIVE,", Op.MATCHES, "*,Home,*"), c.items[1]); val f = step("State", "alert.flash"); assertEquals("%RINGER %LOC ,%PACTIVE,", f.args["text"]); assertEquals(Cond.Test("%RINGER", Op.EQ, "sound"), f.cond)
        assertEquals("%TETHER and \\%LOCN", step("State", "alert.flash", 1).args["text"]); assertTrue(file.notes.any { it.startsWith("%TETHER isn't available") })
    }

    @Test fun times() {
        val n = flow("Night"); assertEquals(300, n.cooldownSec); assertEquals(12, n.priority); assertEquals(listOf("was off"), n.tags); assertFalse(n.enabled); assertNotNull(n.exitTaskId); assertEquals(mapOf("from" to "22:30", "to" to "06:45"), leaf("Night", "time.between").args); assertEquals("6,7", leaf("Night", "time.day").args["days"])
        assertEquals(mapOf("every" to "30", "unit" to "minutes", "from" to "08:00", "to" to "20:00"), leaf("Half hours", "time.every").args); assertEquals(mapOf("days" to "", "dates" to "1,last", "months" to "1"), leaf("Half hours", "time.day").args); assertEquals("07:00", leaf("At seven", "time.at").args["at"])
        val both = world.tasks.first { it.id == flow("Half hours").enterTaskId }; assertNull(flow("Half hours").exitTaskId); assertEquals(listOf("On", "Off"), both.steps.map { s -> world.tasks.first { it.id == s.args["task"] }.name })
    }
    @Test fun statesOnWatch() {
        val here = world.flows.first { f -> f.trigger.leaves().any { it.type == "place.near" } }; assertEquals("On", here.name); assertEquals("51.5074,-0.1278", here.trigger.leaves()[0].args["place"]); assertEquals("200", here.trigger.leaves()[0].args["radius"]); assertEquals(mapOf("ssid" to "Home/Office", "active" to "yes"), here.trigger.leaves()[1].args)
        assertEquals("com.a,com.b", leaf("Reading", "app.open").args["app"]); assertTrue(leaf("Reading", "sensor.near").invert); assertEquals("15", leaf("Low battery", "power.level").args["to"]); assertTrue(leaf("Low battery", "power.plugged").invert); assertEquals(mapOf("name" to "Mode", "value" to "home/work", "op" to "MATCHES"), leaf("Mode is home", "var.is").args); assertEquals("nomic", leaf("Headphones", "hw.headset").args["type"]); assertEquals("previous", leaf("Headphones", "hw.media_key").args["button"])
        assertEquals("Car", leaf("Car", "net.bt_connected").args["name"]); assertEquals(mapOf("type" to "in", "number" to "0193*"), leaf("Car", "call.active").args); assertEquals("down", leaf("Car", "sensor.face").args["is"]); assertEquals("on", leaf("Car", "display.state").args["is"]); assertEquals("GSM:1234.5678,LTE:99", leaf("Odd one", "place.cell").args["cells"]); assertEquals("5", leaf("Odd one", "sensor.reading").args["type"]); leaf("Odd one", "hw.pen_menu"); leaf("Odd one", "import.unknown"); assertEquals(mapOf("State 193" to 1), world.unsupported)
        assertEquals("on", leaf("Wi-Fi moves", "net.bluetooth").args["status"]); assertEquals("3", leaf("Wi-Fi moves", "net.wifi_near").args["level"])
    }
    @Test fun eventsAndTheirNumbers() {
        val a = leaf("Text from Ann", "sms.received"); assertEquals("sms", a.args["type"]); assertEquals("*code*", a.args["text"]); assertEquals(listOf("sms_from", "sms_text"), a.args["_prm"]!!.split(',').subList(1, 3)); val b = leaf("Bank note", "note.posted"); assertEquals("com.bank", b.args["app"]); assertEquals("*paid*", b.args["title"]); assertEquals("true", b.args["new"]); assertEquals("ntitle", b.args["_prm"]!!.split(',')[1])
        val h = leaf("Web hook", "net.http"); assertEquals("1821", h.args["port"]); assertEquals("POST", h.args["method"]); assertEquals("/lights", h.args["path"]); assertEquals("10", h.args["timeout"]); val r = world.tasks.first { it.id == flow("Web hook").enterTaskId }.steps.single(); assertEquals("net.reply", r.type); assertEquals("%http_id", r.args["id"]); assertEquals("got %http_path", r.args["body"])
        assertEquals("%clip ~ http*", leaf("Clip link", "sys.clipboard").args["_if"]); assertEquals("%clip", world.tasks.first { it.id == flow("Clip link").enterTaskId }.steps.single().args["url"]); assertEquals("Queen", leaf("Song", "media.track").args["artist"]); assertEquals(mapOf("axis" to "x", "force" to "1"), leaf("Shake it", "sensor.shake").args.filterKeys { it[0] != '_' }); assertEquals("android.intent.category.DEFAULT", leaf("Broadcast", "sys.intent").args["cat1"])
        assertTrue(leaf("Plugin event", "plugin.event").args["plugin"]!!.startsWith("com.termux.tasker/")); assertEquals("connected/disconnected", leaf("Wi-Fi moves", "net.wifi_changed").args["state"]); assertEquals("Home", leaf("Wi-Fi moves", "net.wifi_changed").args["ssid"])
    }
    @Test fun taskAndProfileVariables() { val p = world.tasks.first { it.name == "On" }.params.single(); assertEquals("room", p.name); assertEquals("Room", p.label); assertEquals("Kitchen", p.default) }

    @Test fun scenes() {
        val r = read("remote.prj.xml"); val s = r.screens.single(); assertEquals("Remote control", s.name); assertEquals(r.projects.single().id, s.projectId); val e = s.root.children.associateBy { it.name }
        val go = e.getValue("Go"); assertEquals("button", go.type); assertEquals("Go to %RINGER", go.props["text"]); assertEquals("play", go.props["icon"]); assertEquals("#FFFFFFFF", go.props["color"]); assertEquals("400", go.props["w"]); assertEquals("scr.hide", r.tasks.first { it.id == go.events.getValue("tap").taskId }.steps.single().type); assertNotNull(go.events["long"])
        val vol = e.getValue("Volume"); assertEquals("15", vol.props["max"]); val t = r.tasks.first { it.id == vol.events.getValue("done").taskId }; assertEquals("%value", t.steps[0].args["level"]); assertEquals("%value", t.steps[1].args["text"]); assertEquals("Kitchen\nHall", e.getValue("Rooms").props["items"]); assertNotNull(e.getValue("Rooms").events["item"]); assertEquals("#88000000", e.getValue("Back").props["background"]); assertEquals("#FF202020", s.root.props["background"]); assertEquals(setOf("swipe_left", "swipe_right"), e.getValue("Back").events.keys)
    }
    /** An imported task has to work, not just look right. */
    @Test fun importedStepsRun() {
        val g = MemoryVarStore(); val t = task("Variables"); val start = mapOf("total" to "4", "tmpa" to "x", "line" to "p\nq", "hex" to "10", "word" to "banana", "doc" to "{\"a\":1}", "names1" to "Ann", "names2" to "Bo", "ages1" to "30", "ages2" to "40")
        val r = runBlocking { TaskRunner(MapRegistry(CoreActions.all), { Workspace() }, g).run(RunRequest(t.copy(steps = t.steps.map { if (it.type.startsWith("alert")) it.copy(enabled = false) else it }), start)) }; assertEquals(r.message, RunStatus.DONE, r.status)
        val last = { n: String -> r.steps.mapNotNull { it.changed["%$n"] }.lastOrNull() }; assertEquals("5", last("total")); assertEquals("(cleared)", last("tmpa")); assertEquals("1", g.get("Count")); assertEquals("p;q", last("line")); assertEquals("1010", last("dec")); assertEquals("ana", last("part")); assertEquals("bbnbnb", last("word")); assertEquals("1", last("a")); assertEquals("a", last("gone"))
        assertEquals("Ann is 30, Bo is 40", last("merged()")); assertEquals("Tim", last("name")); assertEquals("28", last("age")); assertEquals("02/02/2026", last("day")); assertEquals(java.time.LocalDate.of(2026, 2, 2).dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault()), last("weekday")); assertEquals("127.5", last("scaled")); assertTrue(last("doc")!!.contains("\n"))
    }
    @Test fun triggerExtras() = runBlocking {
        val see = { v: MemoryVarStore -> Expander(v)::expand }; val a = Signal.Event(mapOf("sms_from" to "123", "sms_text" to "hello")); val b = Signal.Event(mapOf("sms_from" to "456", "sms_text" to ""))
        val r = flowOf<Signal>(a, b).extras(mapOf("_prm" to "sms_type,sms_from,sms_text", "_if" to "%sms_text is set"), see).toList(); assertEquals(1, r.size); assertEquals("123", r[0].vars["evtprm2"]); assertEquals("hello", r[0].vars["evtprm3"]); assertNull(r[0].vars["evtprm1"])
        assertEquals(listOf(true, false), flowOf<Signal>(Signal.State(true, mapOf("v" to "5")), Signal.State(true, mapOf("v" to "1"))).extras(mapOf("_if" to "%v > 3"), see).toList().map { (it as Signal.State).on }); assertEquals(listOf(a, b), flowOf<Signal>(a, b).extras(emptyMap(), see).toList())
    }
    @Test fun keyLists() = assertEquals(listOf("write" to "a, (b)", "key" to "Control+C", "selectall" to "", "key" to "'29'"), KeyList.parse("write(a, (b)),Control+C, selectAll(),'29'"))
    /** Android crashes over the ones named here, and on Android 8 also over sizes in A. */
    @Test fun navigationKeys() {
        listOf("space", "", "back,home,recent", "back[.5W], home[1WC] ,recent[70]", "key(24:content://x/y)", "key(24:)", "back,,home").forEach { assertNull(it, NavKeys.wrong(it, 27)) }
        listOf("key(abc)", "key(24)", "key(abc:x)", "key(:x)", "back[x", "back[]", "back[70AC]", "back[xW]").forEach { assertEquals(it, NavKeys.wrong("home,$it", 27)) }
        assertNull(NavKeys.wrong("back[70AC]", 29))
    }
    @Test fun simplePatterns() { val m = CoreActions.simplePattern("$ name is \$name and I'm #age").find("My name is Tim and I'm 28")!!; assertEquals("Tim", m.groups["name"]!!.value); assertEquals("28", m.groups["age"]!!.value) }
}
