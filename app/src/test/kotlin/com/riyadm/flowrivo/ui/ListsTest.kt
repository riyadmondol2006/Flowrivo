package com.riyadm.flowrivo.ui

import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.system.Timers
import com.riyadm.flowrivo.ui.pages.doubled
import com.riyadm.flowrivo.ui.pages.rearranged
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
    @Test fun `a copy stands below its original, counts as new and has triggers of its own`() {
        val w = Workspace(flows = listOf(flow("a", 0), flow("b", 1))).doubled(setOf("a")).flows
        assertEquals(listOf("a", "a copy", "b"), w.sortedBy { it.order }.map { it.name }); assertEquals("a copy", w.last().name); assertFalse(w.last().enabled)
        assertEquals(3, w.flatMap { it.trigger.leaves() }.map { it.id }.toSet().size)
    }
    @Test fun `a locked project stays shut until it's opened`() {
        val w = Workspace(projects = listOf(Project(id = "home", name = "Home"), Project(id = "p", name = "Private", locked = true)))
        assertTrue(ProjectLock.shut(w, "p")); assertFalse(ProjectLock.shut(w, "home")); assertFalse(ProjectLock.shut(w, null))
        ProjectLock.open.value += "p"; assertFalse(ProjectLock.shut(w, "p")); ProjectLock.close(); assertTrue(ProjectLock.shut(w, "p"))
    }
    @Test fun `time left reads like a clock`() { assertEquals("05:00", Timers.clock(300_000)); assertEquals("00:01", Timers.clock(1)); assertEquals("00:00", Timers.clock(0)); assertEquals("1:01:05", Timers.clock(3_664_200)) }
}
