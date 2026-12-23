package com.riyadm.flowrivo.core

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class TurnsTest {
    @Test fun theEndWaitsForTheStart() = runTest {
        val t = Turns(); val log = ArrayList<String>(); val told = ArrayList<String>()
        fun go(flow: String, task: String, ms: Long, ordered: Boolean = true) { val turn = t.join(flow, task); launch { turn.take(ordered, { told += "$task waits for $it" }) { log += "$task>"; delay(ms); log += "<$task" } } }
        go("f", "in", 100); go("f", "out", 10); go("other", "x", 1); go("f", "in", 5); advanceUntilIdle()
        // The second "in" waits for "out" but not for the first copy of itself, which its own setting decides about.
        assertEquals(listOf("in>", "x>", "<x", "<in", "out>", "<out", "in>", "<in"), log); assertEquals(listOf("out waits for in", "in waits for out"), told); assertEquals(0, t.waitingFlows)
    }
    @Test fun unorderedFlowsDontWait() = runTest { val t = Turns(); val log = ArrayList<String>(); val a = t.join("f", "in"); val b = t.join("f", "out"); launch { a.take(false) { delay(50); log += "in" } }; launch { b.take(false) { log += "out" } }; advanceUntilIdle(); assertEquals(listOf("out", "in"), log) }
    @Test fun aFailedOrStoppedTaskLetsTheNextOneIn() = runTest { val t = Turns(); var ran = false; val a = t.join("f", "in"); val b = t.join("f", "out"); val j = launch { a.take(true) { delay(60_000) } }; launch { b.take(true) { ran = true } }; runCurrent(); assertFalse(ran); j.cancel(); advanceUntilIdle(); assertTrue(ran); assertEquals(0, t.waitingFlows) }
}

class FormatsTest {
    @Test fun theFormatIsAlwaysWrittenDown() { assertTrue("\"format\": 1" in FlowrivoJson.encodeToString(Workspace.serializer(), Workspace())) }
    @Test fun filesWithoutANumberAreTheFirstFormat() { val w = Formats.workspace("""{"tasks":[{"id":"a","name":"Old"}]}"""); assertEquals("Old", w.tasks.single().name); assertEquals(1, Formats.of(buildJsonObject { })) }
    @Test fun newerFilesAreRefused() { assertThrows(NewerFormat::class.java) { Formats.workspace("""{"format": 99, "tasks": []}""") } }
    @Test fun stepsRunInOrder() {
        val by = mapOf<Int, (JsonObject) -> JsonObject>(1 to { o -> JsonObject(o + ("b" to o.getValue("a")) - "a") }, 2 to { o -> JsonObject(o + ("c" to o.getValue("b")) - "b") })
        val o = Formats.upgrade(buildJsonObject { put("a", 7) }, 3, by); assertEquals("""{"c":7,"format":3}""", JsonObject(o.toSortedMap()).toString()); assertEquals(o, Formats.upgrade(o, 3, by)); assertThrows(IllegalStateException::class.java) { Formats.upgrade(buildJsonObject { put("a", 7) }, 9, by) }
    }
    /** Every step from the first format to today's has to exist, or an update would lose people's flows. */
    @Test fun nothingIsMissingUpToToday() { for (f in 1..Workspace.CURRENT_FORMAT) Formats.upgrade(buildJsonObject { put("format", f) }) }
}
