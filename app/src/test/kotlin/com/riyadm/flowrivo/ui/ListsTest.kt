package com.riyadm.flowrivo.ui

import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.system.Pack
import com.riyadm.flowrivo.system.Backups
import com.riyadm.flowrivo.system.Timers
import com.riyadm.flowrivo.ui.pages.doubled
import com.riyadm.flowrivo.ui.pages.rearranged
import com.riyadm.flowrivo.ui.widgets.numberProblem
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class ListsTest {
    @After fun done() = ProjectLock.close()
    private fun flow(id: String, o: Int, project: String = "home") = FlowDef(id = id, name = id, order = o, projectId = project, trigger = TriggerNode.Group(children = listOf(TriggerNode.Leaf(id = "leaf-$id", type = "sys.share"))))
    private fun List<FlowDef>.shown() = sortedBy { it.order }.map { it.id }

    @Test fun `dragging changes the order and not the age`() {
        val l = listOf(flow("a", 0), flow("b", 1), flow("c", 2), flow("d", 3)); val r = l.rearranged(listOf("d", "a", "c", "b"), { it.id }, { it.order }) { f, o -> f.copy(order = o) }
        assertEquals(listOf("d", "a", "c", "b"), r.shown()); assertEquals(listOf("a", "b", "c", "d"), r.map { it.id })
    }
    @Test fun `rows that aren't shown keep their place`() {
        val l = listOf(flow("a", 0), flow("b", 1), flow("c", 2), flow("d", 3)); assertEquals(listOf("d", "b", "c", "a"), l.rearranged(listOf("d", "a"), { it.id }, { it.order }) { f, o -> f.copy(order = o) }.shown())
    }
    @Test fun `a copy stands below its original and counts as new`() {
        val w = Workspace(flows = listOf(flow("a", 0), flow("b", 1))).doubled(setOf("a")).flows
        assertEquals(listOf("a", "a copy", "b"), w.sortedBy { it.order }.map { it.name }); assertEquals("a copy", w.last().name); assertFalse(w.last().enabled)
    }
    @Test fun `a locked project stays shut until it's opened`() {
        val w = Workspace(projects = listOf(Project(id = "home", name = "Home"), Project(id = "p", name = "Private", locked = true)))
        assertTrue(ProjectLock.shut(w, "p")); assertFalse(ProjectLock.shut(w, "home")); assertFalse(ProjectLock.shut(w, null))
        ProjectLock.open.value += "p"; assertFalse(ProjectLock.shut(w, "p")); ProjectLock.close(); assertTrue(ProjectLock.shut(w, "p"))
    }
    @Test fun `answers given while importing land in every task that asks`() {
        val room = ParamDef("room", "Your room", default = "Hall", ask = true); val x = Backups.Incoming(Pack(tasks = listOf(TaskDef(name = "a", params = listOf(room, ParamDef("level", default = "3"))), TaskDef(name = "b", params = listOf(room.copy(label = "Room"))))), emptyMap(), false)
        assertEquals(listOf("room"), x.asks.map { it.name }); assertEquals(listOf("Attic", "3", "Attic"), x.answered(mapOf("room" to "Attic")).bundle.tasks.flatMap { it.params }.map { it.default }); assertEquals("Hall", x.answered(emptyMap()).bundle.tasks[1].params[0].default)
    }
    @Test fun `a setting takes only numbers it can use`() {
        val keep = Field("keep", "Runs to keep", FieldType.NUMBER, min = 10, max = Int.MAX_VALUE); val port = Field("p", "Port", FieldType.NUMBER, min = 1, max = 65535)
        assertNull(numberProblem(keep, "10")); assertNull(numberProblem(keep, " 250 ")); listOf("", "2", "x", "1.5").forEach { assertEquals(it, "Use 10 or more", numberProblem(keep, it)) }
        assertNull(numberProblem(port, "1883")); assertEquals("Use a number from 1 to 65535", numberProblem(port, "70000")); assertNull(numberProblem(Field("h", "Server"), ""))
    }
    @Test fun `a new element shows what its form says`() {
        fun new(k: String) = com.riyadm.flowrivo.screens.Elements.find(k).fresh().props
        assertEquals("50", new("slider")["value"]); assertEquals("Off,Auto,On", new("segments")["items"]); assertEquals("Home,Settings", new("tabs")["items"]); assertEquals("32", new("countdown")["size"]); assertEquals("fill", new("list")["width"]); assertFalse("color" in new("text")); assertFalse("cross" in new("row"))
    }
    @Test fun `a popup dresses plain text and leaves real pages alone`() {
        val p = com.riyadm.flowrivo.ui.prompt.PopupPage; val d = p.dress("<h2>Hi</h2>", 0xFF17201C.toInt(), 0xFF00796B.toInt()); assertTrue(d, "color:#17201c" in d && d.endsWith("<h2>Hi</h2>"))
        for (own in listOf("<html><body>x</body></html>", "<p style='color:#333'>x</p>", "<style>p{}</style><p>x</p>")) assertEquals(own, p.dress(own, 0, 0))
    }
    @Test fun `time left reads like a clock`() { assertEquals("05:00", Timers.clock(300_000)); assertEquals("00:01", Timers.clock(1)); assertEquals("00:00", Timers.clock(0)); assertEquals("1:01:05", Timers.clock(3_664_200)) }
}
