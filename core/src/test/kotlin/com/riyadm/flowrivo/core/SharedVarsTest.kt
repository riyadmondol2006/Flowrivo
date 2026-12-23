package com.riyadm.flowrivo.core

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

/** A screen and the task that opened it, working on the same variables. */
class SharedVarsTest {
    private val globals = MemoryVarStore()
    private val host = object : TaskLookup { override fun workspace() = Workspace(); override fun launchTask(request: RunRequest) {} }
    private val runner = TaskRunner(MapRegistry(CoreActions.all), { Workspace() }, globals, host)
    private fun set(n: String, v: String) = Step(type = "var.set", args = mapOf("name" to n, "to" to v, "maths" to "false"))

    @Test fun aTaskFromAScreenChangesTheOpenersVariables() = runTest {
        val opener = MemoryVarStore(mapOf("city" to "Dhaka", "value" to "mine", "rooms1" to "Hall")); val seen = ArrayList<String>(); val stop = opener.watch { seen += it }
        val t = runner.run(RunRequest(TaskDef(name = "Tapped", params = listOf(ParamDef("city", default = "Oslo"), ParamDef("unit", default = "C")), steps = listOf(set("city", "%city and %value"), set("answer", "%unit"), set("value", "changed"), set("Out", "%value %rooms1"))), mapOf("value" to "tapped", "element" to "Go"), "Screen Main", shared = opener))
        assertEquals(t.message, RunStatus.DONE, t.status); assertEquals("Dhaka and tapped", opener.get("city")); assertEquals("C", opener.get("answer")); assertEquals("changed Hall", globals.get("Out"))
        // What was touched belongs to this run alone.
        assertEquals("mine", opener.get("value")); assertNull(opener.get("element")); assertEquals(listOf("unit", "city", "answer"), seen); assertEquals("Dhaka", t.inputs["city"])
        stop(); opener.set("city", "x"); assertEquals(3, seen.size)
    }
    @Test fun withoutSharingNothingComesBack() = runTest {
        val opener = MemoryVarStore(mapOf("city" to "Dhaka")); runner.run(RunRequest(TaskDef(name = "Tapped", steps = listOf(set("city", "Oslo"))), opener.snapshot())); assertEquals("Dhaka", opener.get("city"))
    }
    @Test fun listsAndLayers() {
        val opener = MemoryVarStore(); val names = ArrayList<String>(); val one = SharedVars(opener, mapOf("value" to "1")); val two = SharedVars(one, mapOf("index" to "2")); two.watch { names += it }
        opener.setArray("l", listOf("a", "b")); assertEquals("b", two.get("l2")); two.set("l3", "c"); assertEquals(listOf("a", "b", "c"), opener.array("l").values.toList()); assertEquals("1", two.get("value")); assertEquals(listOf("l()", "l3"), names)
        assertEquals(mapOf("l1" to "a", "l2" to "b", "l3" to "c", "value" to "1", "index" to "2"), two.snapshot()); assertTrue("l()" in two.names() && "index" in two.names())
    }
}
