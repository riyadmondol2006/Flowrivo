package com.riyadm.flowrivo

import com.riyadm.flowrivo.actions.AllActions
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.engine.Pace
import com.riyadm.flowrivo.engine.TriggerRegistry
import com.riyadm.flowrivo.system.TagDoor
import com.riyadm.flowrivo.system.TaskNames
import org.junit.Assert.*
import org.junit.Test

class GapsTest {
    private fun flow(type: String, on: Boolean = true) = FlowDef(name = type, enabled = on, trigger = TriggerNode.Group(children = listOf(TriggerNode.Leaf(type = type))))

    @Test fun looksLessOftenWithTheScreenOff() {
        val min = 60_000L
        assertEquals(30_000, Pace.left(true, 90_000, 2 * min, 5 * min, 0)); assertEquals("overdue once the screen is back", 0, Pace.left(true, 4 * min, 2 * min, 5 * min, 0))
        // Whatever the last look was, the next one falls on the same round moment for everything that waits.
        for (since in listOf(0L, 20_000, 200_000)) assertEquals(2 * min, Pace.left(false, since, 2 * min, 5 * min, 13 * min))
        assertEquals(5 * min, Pace.left(false, 0, 2 * min, 5 * min, 10 * min)); assertEquals("never more often than with the screen on", 10 * min, Pace.left(false, 0, 10 * min, 5 * min, 0))
        // The original looks every ten minutes with the screen off. Out of the box this is never later than that.
        for (clock in 0..700_000L step 7_777) assertTrue(Pace.left(false, 0, 2 * min, 5 * min, clock) in 1..10 * min)
    }

    @Test fun tagsAreOnlyAskedForWhileAFlowWaits() {
        val w = Workspace(flows = listOf(flow("power.plugged"), flow("net.nfc_tag", false)))
        assertFalse(TagDoor.open(Workspace(), true)); assertFalse("the flow is off", TagDoor.open(w, true)); val on = w.copy(flows = w.flows + flow("net.nfc_tag")); assertTrue(TagDoor.open(on, true)); assertFalse("Flowrivo is off", TagDoor.open(on, false))
        assertNotNull(TriggerRegistry.find("net.nfc_tag"))
    }
    @Test fun readsWhatATagSays() {
        val well: Short = 1; val external: Short = 4; val t = "T".toByteArray()
        assertEquals("Hi", TagDoor.text(well, t, byteArrayOf(2) + "enHi".toByteArray())); assertEquals("Grüße", TagDoor.text(well, t, byteArrayOf(5) + "de-DEGrüße".toByteArray())); assertEquals("Hi", TagDoor.text(well, t, byteArrayOf((128 + 2).toByte()) + "en".toByteArray() + "Hi".toByteArray(Charsets.UTF_16)))
        assertEquals("", TagDoor.text(well, t, byteArrayOf())); assertEquals("cut short", "", TagDoor.text(well, t, byteArrayOf(9, 'e'.code.toByte()))); assertEquals("plain", TagDoor.text(2, "text/plain".toByteArray(), "plain".toByteArray()))
        assertEquals("com.example.app", TagDoor.app(external, "android.com:pkg".toByteArray(), "com.example.app".toByteArray())); assertNull(TagDoor.app(well, t, "x".toByteArray()))
    }

    @Test fun namesForOtherAppsAreSortedAndLeaveLockedProjectsOut() {
        val w = Workspace(projects = listOf(Project("home", "Home"), Project("p", "Private", locked = true)), tasks = listOf(TaskDef(name = "water plants"), TaskDef(name = "Lights"), TaskDef(name = ""), TaskDef(name = "Diary", projectId = "p")))
        assertEquals(listOf(listOf("Lights", "Home"), listOf("water plants", "Home")), TaskNames.names(w))
    }

    @Test fun anImportKeepsHowAPlaceIsFound() {
        val xml = """<TaskerData sr=""><Profile sr="prof2"><id>2</id><mid0>3</mid0><Loc sr="con0"><lat>1.5</lat><long>2.5</long><rad>50</rad><net>false</net></Loc></Profile><Task sr="task3"><id>3</id><nme>Go</nme><Action sr="act0"><code>902</code><Int sr="arg0" val="1"/><Int sr="arg1" val="60"/></Action></Task></TaskerData>"""
        val r = TaskerImport(AllActions.registry, TriggerRegistry::byCode).read(xml.byteInputStream()); val l = r.flows.single().trigger.leaves().single(); assertEquals("gps", l.args["source"]); assertEquals("network", r.tasks.single().steps.single().args["source"])
        // Every choice an import can make is one the form offers.
        val offered = TriggerRegistry.find("place.near")!!.spec.fields.single { it.key == "source" }.choices.map { it.id }; assertEquals(listOf("any", "gps", "network"), offered); assertEquals("any", TriggerRegistry.find("place.near")!!.spec.fields.single { it.key == "source" }.default)
    }
}
