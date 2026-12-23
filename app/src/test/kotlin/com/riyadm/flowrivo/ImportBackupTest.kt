package com.riyadm.flowrivo

import com.riyadm.flowrivo.actions.AllActions
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.engine.TriggerRegistry
import com.riyadm.flowrivo.screens.Elements
import com.riyadm.flowrivo.system.Backups
import org.junit.Assert.*
import org.junit.Test

/** A whole backup: project and profile settings, every scene element, a plugin, stored variables and the app's own preferences. */
class ImportBackupTest {
    private val r by lazy { TaskerImport(AllActions.registry, TriggerRegistry::byCode).read(javaClass.classLoader!!.getResourceAsStream("tasker/backup.xml")!!) }
    private fun task(n: String) = r.tasks.first { it.name == n }
    private fun flow(n: String) = r.flows.first { it.name == n }
    private fun noted(vararg words: String) = assertTrue("No note with ${words.toList()} in\n${r.notes.joinToString("\n")}", r.notes.any { n -> words.all { it in n } })

    @Test fun profileSettings() {
        val q = flow("Quiet at work"); assertEquals(90, q.cooldownSec); assertEquals(3, q.maxRuns); assertEquals(8, q.priority); assertTrue(q.restoreOnExit); assertTrue(q.inOrder); assertTrue(q.exitOnStart); assertEquals("Only on weekdays.", q.note); noted("Quiet at work", "switched off instead"); noted("Quiet at work", "Wi-Fi")
        val l = flow("Leave as is"); assertEquals(300, l.cooldownSec); assertFalse(l.restoreOnExit); assertFalse(l.inOrder); assertFalse(l.exitOnStart); assertTrue("was off" in l.tags)
        val o = flow("Old one"); assertTrue(o.restoreOnExit); assertEquals(0, o.maxRuns); assertTrue(r.flows.none { it.enabled })
    }
    @Test fun projectsAndTheirVariables() {
        assertEquals(listOf("Base", "Resting"), r.projects.map { it.name }); assertEquals("My setup. Ask Ann before changing it.", r.projects[0].note)
        val p = task("Hush").params; assertEquals(listOf("loudness" to "3", "city" to "Dhaka"), p.map { it.name to it.default }); assertEquals("Loudness", p[0].label); assertEquals("number", p[0].type); assertEquals(listOf(true, false), p.map { it.ask }); assertTrue(task("Louder").params.isEmpty())
        assertEquals(Collision.STOP_OLD, task("Hush").collision); assertTrue(task("Hush").note.startsWith("Keeps calls loud."))
        noted("Turns the phone down at work"); noted("Export as app"); noted("own preferences"); noted("loudness", "couldn't be changed")
        assertEquals("Dhaka", r.variables["Home"]); assertEquals("a", r.variables["List1"]); assertTrue(r.unsupported.isEmpty())
    }
    @Test fun everyElementComesOver() {
        val s = r.screens.single(); val body = s.root.children.last(); val byName = body.children.associateBy { it.name }
        fun p(n: String) = byName.getValue(n).props
        fun e(n: String) = byName.getValue(n).events.keys
        assertEquals(19, body.children.size); assertEquals(listOf("Back", "Title", "Scribble", "Name", "Pic"), body.children.take(5).map { it.name }); assertEquals(listOf("topbar", "tabs", "canvas"), s.root.children.map { it.type }); assertEquals("#FF202020", s.root.props["background"])
        body.children.forEach { n -> val k = Elements.all.first { it.id == n.type }; val known = (k.props + Elements.style).map { it.key } + "units"; assertEquals("${n.name}: ${n.type}", emptyList<String>(), n.props.keys.filter { it !in known }); assertTrue("${n.name}: ${n.events.keys}", n.events.keys.all { it in k.events || it.startsWith("swipe") }) }
        assertEquals("Press %city", p("Go")["text"]); assertEquals("18", p("Go")["size"]); assertEquals("#FFFF0000", p("Go")["color"]); assertEquals("true", p("Tick")["value"]); assertEquals("%hint", p("Name")["text"]); assertEquals("#FF00FF00", p("Name")["color"])
        assertEquals("50", p("Pic")["alpha"]); assertEquals("home", p("Pic")["image"]); assertEquals("%rooms()", p("Rooms")["items"]); assertEquals("23.8,90.4", p("World")["value"]); assertEquals("12", p("World")["zoom"]); assertEquals("#FF0000FF", p("Dot")["background"]); assertEquals("1000", p("Dot")["corner"])
        assertEquals(listOf("2", "9", "4"), listOf("min", "max", "value").map { p("Count")[it] }); assertEquals("#FF111111,#FF222222", p("Back")["background"]); assertEquals("3,#FF333333", p("Back")["border"]); assertEquals("20", p("Back")["corner"]); assertEquals(listOf("5", "15", "7"), listOf("min", "max", "value").map { p("Volume")[it] })
        assertEquals("One\nTwo", p("Pick")["items"]); assertEquals("%light", p("Light")["value"]); assertEquals("<b>Hi</b> %RINGER", p("Title")["text"]); assertEquals("true", p("Title")["html"]); assertEquals("24", p("Title")["size"]); assertEquals("#77010203", p("Title")["background"]); assertEquals("Fan on", p("Fan")["text"]); assertEquals("false", p("Fan")["value"])
        assertEquals("Movies/a.mp4", p("Clip")["url"]); assertEquals("true", p("Clip")["auto"]); assertNull(p("Clip")["loop"]); assertTrue("setWifi" in p("Panel")["html"]!!); assertEquals("true", p("Panel")["actions"]); assertEquals("https://example.com", p("Site")["url"]); assertNull(p("Site")["actions"]); assertEquals("%page", p("Local")["html"])
        assertEquals(setOf("tap"), e("Go")); assertEquals(setOf("change"), e("Tick")); assertEquals(setOf("change", "focus", "blur"), e("Name")); assertEquals(setOf("link"), e("Panel")); assertEquals(setOf("key"), s.root.events.keys); assertEquals(setOf("swipe_left", "swipe_right"), e("Pic")); assertEquals(setOf("item"), e("Rooms")); assertEquals(setOf("long"), e("World") ); assertEquals(setOf("done"), e("Volume")); assertEquals(setOf("change"), e("Pick")); assertEquals(setOf("ended"), e("Clip"))
        noted("Scribble", "drawing"); noted("Local", "Web/a.html"); assertTrue("Scribble" in s.note); assertEquals("Control", s.root.children[0].props["text"]); assertEquals("One\nTwo", s.root.children[1].props["items"])
        assertEquals(listOf(Cond.Test("%index", Op.EQ, "2"), null), r.tasks.first { it.name == "All elements: Pick" }.steps.map { it.cond })
        assertEquals("%element on %screen", task("Tapped").steps[0].args["text"]); assertEquals("%value", task("Changed").steps[0].args["text"]); assertEquals("%value at %index", task("Picked").steps[0].args["text"])
    }
    @Test fun pluginSettings() {
        val s = task("Morning").steps.first { it.type == "fl.plugin" }; assertEquals("20", s.args["timeout"]); val (who, label, json) = s.args.getValue("plugin").split('|', limit = 3); assertEquals("com.example.plugin/com.example.plugin.EditActivity", who); assertEquals("Say hi", label); assertEquals(ErrorMode.CONTINUE, s.copy(onError = OnError(ErrorMode.CONTINUE)).onError.mode)
        assertTrue(json, "\"many\":[\"a & b\",\"c\"]" in json && "\"many\":\"L\"" in json && "\"text\":\"Hello %city\"" in json && "REQUESTED_TIMEOUT\":9000" in json); noted("plugin", "box")
    }
    @Test fun language() {
        val t = task("Read data").steps; assertEquals("data.name", t[0].args["name"]); assertEquals("%pointer", t[1].args["name"]); assertEquals("%data.rows()", t[2].args["items"]); assertFalse(r.notes.any { "%caller" in it || "%err" in it })
    }
    @Test fun sharedAsALink() {
        val xml = "<TaskerData sr=\"\" dvi=\"1\" tv=\"6\"><Task sr=\"task1\"><id>1</id><nme>Linked</nme></Task></TaskerData>"; val packed = java.io.ByteArrayOutputStream().also { o -> java.util.zip.GZIPOutputStream(o).use { it.write(xml.toByteArray()) } }.toByteArray()
        assertTrue(Backups.isLink("taskertask://" + java.util.Base64.getEncoder().encodeToString(packed))); assertFalse(Backups.isLink("https://example.com")); assertEquals(xml, String(Backups.unpack(" taskertask://" + java.util.Base64.getUrlEncoder().encodeToString(packed)))); assertEquals(xml, String(Backups.unpack("taskerproject://" + java.net.URLEncoder.encode(java.util.Base64.getEncoder().encodeToString(packed), "UTF-8"))))
        assertThrows(StepFailure::class.java) { Backups.unpack("taskertask://" + java.util.Base64.getEncoder().encodeToString(packed).take(40)) }
    }
}
