package com.riyadm.flowrivo

import com.riyadm.flowrivo.actions.AllActions
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.engine.TriggerRegistry
import com.riyadm.flowrivo.screens.Elements
import org.junit.Assert.*
import org.junit.Test

/** Scenes as Tasker 5 and 6 write them: row layouts, the bar at the top, tabs, filters, and buttons that run an action without a task. */
class ImportScenesTest {
    private val r by lazy { TaskerImport(AllActions.registry, TriggerRegistry::byCode).read(javaClass.classLoader!!.getResourceAsStream("tasker/scenes.prj.xml")!!) }
    private val files by lazy { r.screens.first { it.name == "Files" }.root }
    private fun el(n: String) = files.walk().first { it.name == n }
    private fun task(id: String?) = r.tasks.first { it.id == id }
    private fun named(n: String) = r.tasks.first { it.name == n }.id
    private fun texts(id: String?) = task(id).steps.map { it.args["text"] }

    @Test fun rowsKeepTheirLayout() {
        val l = el("Things"); assertEquals("%things()", l.props["items"]); assertEquals("folder", l.props["icon"]); assertNull(l.props["columns"]); assertEquals(named("Chosen"), l.events["item"]?.taskId)
        val row = l.children.single(); assertEquals("canvas", row.type); assertEquals(listOf("1000", "120", "#FFEEEEEE"), listOf("w", "h", "background").map { row.props[it] }); assertEquals(listOf("Icon", "Label", "Index"), row.children.map { it.name })
        val (icon, label, index) = row.children; assertEquals("%icon", icon.props["image"]); assertEquals("#FF00FFC8", icon.props["tint"]); assertEquals("%item", label.props["text"]); assertEquals("20", label.props["size"]); assertEquals("#FF112233", label.props["color"]); assertEquals("120", label.props["x"]); assertEquals("%index.", index.props["text"])
    }
    @Test fun rowsRunTheirOwnActions() {
        val l = el("Grid"); assertEquals("First, really\nSecond\nThird\nEleventh", l.props["items"]); assertEquals("home\n\n\n", l.props["icons"]); assertEquals("4", l.props["columns"]); assertEquals("one", l.props["select"]); assertEquals("Third", l.props["value"]); assertNull(el("Things").props["select"]); assertEquals("%icon", l.children.single().children.single().props["image"])
        val t = task(l.events["item"]?.taskId); assertEquals("Files: Grid", t.name); assertEquals(listOf("alert.flash", "app.home", "flow.run_task"), t.steps.map { it.type }); assertEquals("one %value", t.steps[0].args["text"])
        assertEquals(listOf(Cond.Test("%index", Op.EQ, "1"), Cond.Test("%index", Op.EQ, "3"), null), t.steps.map { it.cond }); assertEquals(named("Chosen"), t.steps[2].args["task"]); assertEquals("%index: %value", texts(named("Chosen")).single())
    }
    @Test fun theBarAndTheTabs() {
        assertEquals("column", files.type); assertEquals(listOf("topbar", "tabs", "canvas"), files.children.map { it.type }); assertEquals("#FF202020", files.props["background"]); assertEquals("1000", files.props["w"])
        val (bar, tabs) = files.children; assertEquals(listOf("My files", "On this phone", "home", "true"), listOf("text", "sub", "icon", "back").map { bar.props[it] }); assertEquals(named("Home again"), bar.events["back"]?.taskId)
        assertEquals(listOf("iconbutton", "menu"), bar.children.map { it.type }); assertEquals("search", bar.children[0].props["icon"]); assertEquals(listOf("looking"), texts(bar.children[0].events["tap"]?.taskId))
        val menu = bar.children[1]; assertEquals("Close\nHelp", menu.props["items"]); val m = task(menu.events["item"]?.taskId).steps; assertEquals(listOf("scr.hide", "scr.show"), m.map { it.type }); assertEquals(Cond.Test("%index", Op.EQ, "2"), m[1].cond)
        assertEquals("Pictures\nMusic", tabs.props["items"]); assertEquals("Pictures", tabs.props["value"]); assertEquals(named("Chosen"), tabs.events["change"]?.taskId)
    }
    @Test fun keysLinksAndFocus() {
        assertEquals(UiEvent(named("Keyed"), only = "volume_up/66"), files.events["key"]); assertEquals("%value is %key_code", texts(named("Keyed")).single())
        assertEquals(UiEvent(named("Followed"), only = "*example.com/go*", hold = true), el("Help").events["link"]); assertEquals("%value", texts(named("Followed")).single())
        assertEquals(setOf("focus", "blur", "change"), el("Find").events.keys); assertEquals("%focused %old_value to %value", texts(named("Typed")).single()); assertEquals(setOf("swipe_left"), el("Throw").events.keys)
        // Back alone is an event of its own, and the task that closes the screen needs it to be there still.
        val p = r.screens.first { it.name == "Plain" }.root; assertEquals("canvas", p.type); assertEquals(setOf("back"), p.events.keys); assertEquals("true", p.props["lockBack"])
    }
    @Test fun smallThings() {
        assertEquals("false", el("Secret").props["visible"]); assertNull(el("Things").props["visible"]); assertEquals(listOf("By age", "26", "#FF778899"), listOf("value", "size", "color").map { el("Order").props[it] })
        assertTrue(r.notes.joinToString("\n"), r.notes.any { "Order had rows laid out in its own way" in it }); assertTrue(r.notes.none { "title was" in it || "Add a tabs" in it || "key press" in it }); assertTrue(r.unsupported.isEmpty())
        val show = task(files.children[0].children[1].events["item"]?.taskId).steps[1]; assertEquals("true", show.args["share"]); assertTrue(r.tasks.map { it.id }.let { it.size == it.toSet().size })
    }
    @Test fun everythingExistsHere() = r.screens.forEach { s -> s.root.walk().forEach { n -> val k = Elements.all.first { it.id == n.type }; val known = (k.props + Elements.common).map { it.key } + listOf("units", "lockBack")
        assertEquals("${n.name}: ${n.type}", emptyList<String>(), n.props.keys.filter { it !in known }); assertTrue("${n.name}: ${n.events.keys}", n.events.keys.all { it in k.events || it.startsWith("swipe") || n === s.root && it in Elements.PAGE }) } }
}
