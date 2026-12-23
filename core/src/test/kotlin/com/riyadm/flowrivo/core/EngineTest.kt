package com.riyadm.flowrivo.core

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

class VariablesTest {
    private val v = MemoryVarStore().apply {
        set("name", "Ada"); set("City", "Dhaka"); setArray("list", listOf("red", "green", "blue")); set("i", "2"); set("ptr", "name")
        set("json", """{"user":{"name":"Lin","tags":["a","b"]},"items":[{"id":1},{"id":2}]}"""); set("file", "photo")
        set("csv", "Name,Age\nAda,36\nLin,29"); set("html", "<html><body><a href='x.html'>Go</a><a href='y.html'>Stop</a></body></html>")
    }
    private val x = Expander(v)
    private fun t(want: String, text: String) = assertEquals(want, x.expand(text))

    @Test fun plain() { t("Hi Ada, 100% in Dhaka", "Hi %name, 100% in %City"); t("%nothing stays", "%nothing stays"); t("%name", "\\%name") }
    @Test fun arrays() {
        t("red", "%list1"); t("green", "%list(2)"); t("green", "%list(%i)"); t("3", "%list(#)"); t("blue", "%list(<)"); t("red", "%list(>)")
        t("red,green,blue", "%list()"); t("green,blue", "%list(2:)"); t("2", "%list(#?gr*)"); t("red|green|blue", "%list(+|)"); t("0", "%none(#)"); t("blue", "%list(-1)"); t("blue", "%list(%i+1)")
    }
    @Test fun indirect() = t("Ada", "%%ptr")
    @Test fun structured() {
        t("Lin", "%json.user.name"); t("Lin", "%json[user.name]"); t("1", "%json.items.id"); t("1,2", "%json.items.id()"); t("2", "%json[items(2).id]"); t("photo.jpg", "%file.jpg")
        t("36", "%csv.Age"); t("36,29", "%csv.Age()"); t("Go", "%html[a]"); t("Go,Stop", "%html[a]()"); t("x.html", "%html[a]=:=href"); t("x.html,y.html", "%html[a=:=href]()")
        t("""{"id":1}.txt""", "%json[items(1)].txt")
    }
    @Test fun unsetReferencesStayAsWritten() { t("%zz(2) and %zz(#x)", "%zz(%i) and %zz(#x)"); t("%name(2)", "%name(%i)"); t("%Ada", "%%name"); t("Ada[2].x", "%name[%i].x"); t("Ada[2]", "%%ptr[%i]"); t("%%zz(2)", "%%zz(%i)") }
    @Test(timeout = 5000) fun nestingNeverTakesForever() {
        for (open in listOf("%zz(", "%name[", "%%zz(", "%%name[", "%json[")) { val close = if ('(' in open) ")" else "]"; x.expand(open.repeat(60) + "%name" + close.repeat(60)); x.expand(open.repeat(3000)) }
        x.expand("%".repeat(20_000)); v.set("Bomb", "%Bomb ".repeat(200)); assertTrue(x.expandDeep("%Bomb").length < 50_000_000)
    }
    @Test fun arrayElementsAreScalars() { v.set("list4", "x"); t("4", "%list(#)"); v.set("list4", null); t("3", "%list(#)") }
}

class MathsTest {
    private fun t(want: Double, e: String) = assertEquals(e, want, Maths.eval(e), 1e-9)
    @Test fun basics() { t(7.0, "1+2*3"); t(9.0, "(1+2)*3"); t(-4.0, "-2^2"); t(512.0, "2^3^2"); t(1.0, "10%3"); t(0.5, "1/2"); t(3.0, "max(1,3,2)"); t(1.0, "2>1 && 3!=4"); t(8.0, "2 ^ 3"); t(2.5, "round(2.46,1)") }
    @Test fun format() { assertEquals("0.1", Maths.format(0.1)); assertEquals("3", Maths.format(3.0)); assertEquals("0.333", Maths.format(1 / 3.0)); assertEquals("0", Maths.format(-0.0001)) }
    @Test(expected = Maths.MathError::class) fun divZero() { Maths.eval("1/0") }
    @Test fun deepNestingIsRefused() { for (s in listOf("(".repeat(50_000) + "1", "-".repeat(50_000) + "1", "2" + "^2".repeat(50_000))) assertThrows(Maths.MathError::class.java) { Maths.eval(s) }; t(1.0, "(".repeat(100) + "1" + ")".repeat(100)) }
    @Test(expected = Maths.MathError::class) fun junk() { Maths.eval("2 apples") }
}

class MatchingTest {
    @Test fun globs() {
        assertTrue(Matching.matches("hello*", "Hello there")); assertFalse(Matching.matches("Hello*", "hello there")); assertTrue(Matching.matches("cat/dog", "dog")); assertTrue(Matching.matches("!cat", "dog"))
        assertTrue(Matching.matches("a+", "ab")); assertFalse(Matching.matches("a+", "a")); assertTrue(Matching.matches("/sdcard/*", "/sdcard/x.txt")); assertTrue(Matching.matches("1\\*2", "1*2")); assertTrue(Matching.matches("(x)", "(x)"))
    }
    @Test fun globEdges() {
        fun y(p: String, s: String) = assertTrue("$p should match $s", Matching.matches(p, s))
        fun n(p: String, s: String) = assertFalse("$p shouldn't match $s", Matching.matches(p, s))
        y("*", ""); y("*", "a\nb"); n("+", ""); y("+", "x"); y("a*b*c", "aXbbYc"); n("a*b*c", "abcd"); y("*ab", "aab"); y("*a+b", "xaab"); n("a+b", "ab"); y("+b", "ab"); y("a\\", "a\\"); y("a\\+", "a+"); n("a\\+", "ab"); y("**a**", "a"); y("été", "ÉTÉ"); n("!a*", "abc"); y("a.c", "a.c"); n("a.c", "abc")
    }
    @Test(timeout = 5000) fun globsStayQuickOnLongText() { assertFalse(Matching.matches("*a*a*a*a*a*b", "a".repeat(20_000))) }
    @Test fun unknownAnswersStayUnknown() {
        fun c(m: GroupMode, vararg b: Boolean?) = Conditions.combineKnown(m, b.toList())
        assertEquals(false, c(GroupMode.ALL, false, null)); assertNull(c(GroupMode.ALL, true, null)); assertEquals(true, c(GroupMode.ANY, true, null)); assertNull(c(GroupMode.ANY, false, null))
        assertNull(c(GroupMode.NONE, null)); assertEquals(false, c(GroupMode.NONE, true, null)); assertEquals(false, c(GroupMode.ONE, true, true, null)); assertNull(c(GroupMode.ONE, true, null))
        for (m in GroupMode.entries) for (l in listOf(listOf(), listOf(true), listOf(false), listOf(true, false), listOf(true, true), listOf(false, false))) assertEquals("$m $l", Conditions.combine(m, l.map { { it } }), Conditions.combineKnown(m, l))
    }
    @Test fun conditionText() {
        val x = Expander(MemoryVarStore(mapOf("a" to "5", "b" to "hi")))
        fun e(s: String) = Conditions.eval(CondText.parse(s), x::expand)
        assertTrue(e("%a > 3")); assertTrue(e("%a >= 5 and %b = hi")); assertTrue(e("%a = 9 or %b ~ h*")); assertTrue(e("%a is set")); assertTrue(e("%zz not set")); assertFalse(e("%zz is set")); assertTrue(e("%a = 5.0")); assertTrue(e("%a != 6"))
    }
}

class RunnerTest {
    private val fails = actions(Category.CODE) {
        var n = 0
        action("t.fail", "Fail", "") { fail("Nope", code = 7) }
        action("t.flaky", "Flaky", "") { if (++n < 3) fail("Not yet"); set("ok", n) }
        action("t.side", "Side effect", "", form = { text("x", "X") }) { set("touched", str("x")) }
        action("t.cancel", "Throws", "") { throw java.io.IOException("disk full") }
        action("t.foreign", "Waits for something cancelled", "") { CompletableDeferred<Unit>().apply { cancel() }.await() }
        action("t.deep", "Recurses", "") { fun f(i: Int): Int { return f(i + 1) + 1 }; set("x", f(0)) }
        action("t.secret", "Secret", "", form = { text("password", "P"); text("headers", "H"); text("url", "U") }) { listOf("password", "headers", "url").forEach { str(it) }; set("api_token", "abc"); set("out", "fine") }
        action("t.ask", "Asks", "", form = { text("type", "T"); text("var", "V") }) { choice("type"); set(str("var"), "hunter2") }
        action("t.busy", "Busy", "") { busy.incrementAndGet().let { n -> most.accumulateAndGet(n, ::maxOf) }; try { delay(20) } finally { busy.decrementAndGet() } }
    }
    private val busy = java.util.concurrent.atomic.AtomicInteger(); private val most = java.util.concurrent.atomic.AtomicInteger()
    private var ws = Workspace()
    private val globals = MemoryVarStore()
    private val ended = ArrayList<RunTrace>()
    private val host = object : TaskLookup { override fun workspace() = ws; override fun launchTask(request: RunRequest) {} }
    private fun runner() = TaskRunner(MapRegistry(CoreActions.all + fails), { ws }, globals, host, { if (it == "BATT") "80" else null }, object : RunListener { override fun onEnd(trace: RunTrace) { ended += trace } })
    private fun set(n: String, v: String, maths: Boolean = false, append: Boolean = false, cond: Cond? = null) = Step(type = "var.set", args = mapOf("name" to n, "to" to v, "maths" to "$maths", "append" to "$append"), cond = cond)
    private fun s(type: String, vararg a: Pair<String, String>, cond: Cond? = null, label: String = "", onError: OnError = OnError()) = Step(type = type, args = a.toMap(), cond = cond, label = label, onError = onError)
    private suspend fun go(vararg steps: Step) = runner().run(RunRequest(TaskDef(name = "t", steps = steps.toList())))
    private fun test(l: String, op: Op, r: String = "") = Cond.Test(l, op, r)

    @Test fun ifElseChain() = runTest {
        for ((x, want) in listOf("1" to "one", "2" to "two", "9" to "many")) {
            go(set("X", x), s(Blocks.IF, cond = test("%X", Op.EQ, "1")), set("R", "one"), s(Blocks.ELSE, cond = test("%X", Op.EQ, "2")), set("R", "two"), s(Blocks.ELSE), set("R", "many"), s(Blocks.END_IF), set("Done", x)).also { assertEquals(it.message, RunStatus.DONE, it.status) }
            assertEquals(want, globals.get("R")); assertEquals(x, globals.get("Done"))
        }
    }
    @Test fun nestedLoopsWithBreakAndContinue() = runTest {
        go(set("Out", ""), s(Blocks.FOR, "var" to "i", "items" to "1:3"), s(Blocks.FOR, "var" to "j", "items" to "a,b,c"),
            s(Blocks.CONTINUE, cond = test("%j", Op.EQ, "b")), s(Blocks.BREAK, cond = test("%i", Op.EQ, "2")), set("Out", "%i%j ", append = true), s(Blocks.END_FOR), s(Blocks.END_FOR)).also { assertEquals(it.message, RunStatus.DONE, it.status) }
        assertEquals("1a 1c 3a 3c ", globals.get("Out"))
    }
    @Test fun skippedLoopSkipsItsSteps() = runTest { val t = go(set("N", "0"), s(Blocks.FOR, "var" to "i", "items" to "1:3", cond = test("1", Op.EQ, "2")), set("N", "1"), s(Blocks.END_FOR), set("After", "1")); assertEquals(t.message, RunStatus.DONE, t.status); assertEquals("0", globals.get("N")); assertEquals("1", globals.get("After")) }
    @Test fun leavingALoopEarlyForgetsIt() = runTest { val t = go(s(Blocks.FOR, "var" to "i", "items" to "1:3"), s(Blocks.END_FOR, cond = test("%i", Op.LT, "2")), s(Blocks.BREAK)); assertEquals("Leave loop only works inside For", t.message) }
    @Test fun jumpingIntoABranchDoesntRunTheOther() = runTest {
        go(s(Blocks.GOTO, "to" to "label", "label" to "in"), s(Blocks.IF, cond = test("1", Op.EQ, "2")), Step(type = "var.set", args = mapOf("name" to "A", "to" to "1"), label = "in"), s(Blocks.ELSE), set("B", "1"), s(Blocks.END_IF)); assertEquals("1", globals.get("A")); assertNull(globals.get("B"))
    }
    @Test fun gotoLeavesNestedLoops() = runTest {
        val t = go(set("N", ""), s(Blocks.FOR, "var" to "i", "items" to "1:3"), s(Blocks.FOR, "var" to "j", "items" to "1:3"), set("N", "%i%j ", append = true), s(Blocks.GOTO, "to" to "label", "label" to "out", cond = test("%i%j", Op.EQ, "12")), s(Blocks.END_FOR), s(Blocks.END_FOR), Step(type = "var.set", args = mapOf("name" to "Out", "to" to "1"), label = "out"), s(Blocks.BREAK))
        assertEquals("11 12 ", globals.get("N")); assertEquals("1", globals.get("Out")); assertEquals("Leave loop only works inside For", t.message)
    }
    @Test fun badRangesAndPatternsEndTheRun() = runTest {
        for (x in listOf("1:99999999999", "1:200000", "%L(#?~R[)")) { globals.setArray("L", listOf("a")); ended.clear(); val r = runner(); val t = r.run(RunRequest(TaskDef(name = "t", steps = listOf(s(Blocks.FOR, "var" to "i", "items" to x), s(Blocks.END_FOR))))); assertEquals(x, RunStatus.FAILED, t.status); assertEquals(1, ended.size); assertTrue(r.running().isEmpty()) }
        assertEquals(3, Items.parse("2147483645:2147483647", MemoryVarStore(), Expander(MemoryVarStore())).size)
    }
    @Test fun emptyLoopIsSkipped() = runTest { go(set("N", "0"), s(Blocks.FOR, "var" to "i", "items" to "%none()"), set("N", "1"), s(Blocks.END_FOR)); assertEquals("0", globals.get("N")) }
    @Test fun gotoLabelCountsUp() = runTest { go(set("C", "0"), Step(type = "var.add", args = mapOf("name" to "C"), label = "again"), s(Blocks.GOTO, "to" to "label", "label" to "again", cond = test("%C", Op.LT, "5"))); assertEquals("5", globals.get("C")) }
    @Test fun errorsStopAndExplain() = runTest { val t = go(s("t.fail"), set("After", "1")); assertEquals(RunStatus.FAILED, t.status); assertEquals("Step 1, Fail: Nope", t.message); assertNull(globals.get("After")) }
    @Test fun continueKeepsErrorVariables() = runTest { go(s("t.fail", onError = OnError(ErrorMode.CONTINUE)), set("Err", "%err %errmsg")); assertEquals("7 Nope", globals.get("Err")) }
    @Test fun ordinaryExceptionsAreReported() = runTest { assertEquals("Step 1, Throws: disk full", go(s("t.cancel")).message) }
    @Test fun errorCodeIsNeverStale() = runTest { go(s("t.fail", onError = OnError(ErrorMode.CONTINUE)), s("t.cancel", onError = OnError(ErrorMode.CONTINUE)), set("Err", "%err")); assertEquals("1", globals.get("Err")) }
    @Test fun someoneElsesCancellationIsAFailure() = runTest { val t = go(s("t.foreign", onError = OnError(ErrorMode.CONTINUE)), set("On", "1")); assertEquals(RunStatus.DONE, t.status); assertEquals("1", globals.get("On")) }
    @Test fun runawayActionsEndTheRun() = runTest { val t = go(s("t.deep")); assertEquals(RunStatus.FAILED, t.status); assertTrue(t.message, "nested too deeply" in t.message); assertEquals(1, ended.size) }
    @Test fun aFailingListenerDoesntStopRuns() = runTest { val r = TaskRunner(MapRegistry(CoreActions.all), { ws }, globals, host, listener = object : RunListener { override fun onStart(trace: RunTrace) = error("a"); override fun onStep(runId: Long, step: StepTrace) = error("b"); override fun onEnd(trace: RunTrace) = error("c") }); assertEquals(RunStatus.DONE, r.run(RunRequest(TaskDef(name = "t", steps = listOf(set("K", "1"))))).status) }
    @Test fun secretsStayOutOfTraces() = runTest {
        val t = go(s("t.secret", "password" to "hunter2", "headers" to "Accept: x\nAuthorization: Bearer hunter2", "url" to "http://a/?token=hunter2&x=1#" + "ab12".repeat(12)), set("HassToken", "hunter2"), s("t.ask", "type" to "password", "var" to "typed"), s("t.ask", "type" to "text", "var" to "Name"))
        val all = t.steps.joinToString("\n") { "${it.args} ${it.changed} ${it.message}" }.substringBeforeLast("\n"); assertFalse(all, "hunter2" in all || "ab12ab12" in all || "abc" in all); assertTrue(all, "Accept: x" in all && "x=1" in all && "fine" in all); assertEquals("hunter2", globals.get("HassToken")); assertEquals("hunter2", t.steps.last().changed["%Name"])
    }
    @Test fun retrySucceeds() = runTest { val t = go(s("t.flaky", onError = OnError(ErrorMode.RETRY, 3, 10)), set("Got", "%ok")); assertEquals(RunStatus.DONE, t.status); assertEquals("3", globals.get("Got")); assertEquals(2, t.steps.count { it.status == StepStatus.FAILED }) }
    @Test fun childTasksReturnValues() = runTest {
        val child = TaskDef(name = "Child", steps = listOf(s(Blocks.RETURN, "value" to "got %par1")))
        ws = ws.copy(tasks = listOf(child))
        val t = go(s("flow.run_task", "task" to "Child", "par1" to "7", "result" to "r"), set("Child", "%r")); assertEquals(t.message, RunStatus.DONE, t.status)
        assertEquals("got 7", globals.get("Child")); assertTrue(t.steps.any { it.taskName == "Child" && it.depth == 1 })
    }
    @Test fun customActionsTakeParameters() = runTest {
        val c = TaskDef(id = "greet", name = "Greet", params = listOf(ParamDef("who", default = "you")), asAction = true, steps = listOf(s(Blocks.RETURN, "value" to "Hello %who")))
        ws = ws.copy(tasks = listOf(c)); go(s("my.greet", "who" to "Sam", "result" to "Msg")); assertEquals("Hello Sam", globals.get("Msg"))
    }
    @Test fun runawayRecursionStops() = runTest { val me = TaskDef(id = "x", name = "Loop", collision = Collision.PARALLEL, steps = listOf(s("flow.run_task", "task" to "Loop"))); ws = ws.copy(tasks = listOf(me)); val t = runner().run(RunRequest(me)); assertEquals(RunStatus.FAILED, t.status); assertTrue(t.message, "40 deep" in t.message) }
    @Test fun stopEndsOnlyThisTask() = runTest { val t = go(s(Blocks.STOP), set("Never", "1")); assertEquals(RunStatus.DONE, t.status); assertNull(globals.get("Never")); assertEquals(RunStatus.FAILED, go(s(Blocks.STOP, "error" to "true", "message" to "bad")).status) }
    @Test fun dryRunTouchesNothing() = runTest { val t = runner().run(RunRequest(TaskDef(name = "d", steps = listOf(set("x", "hi"), s("t.side", "x" to "%x"))), dryRun = true)); assertEquals(StepStatus.DRY, t.steps[1].status); assertEquals("hi", t.steps[1].args["x"]) }
    @Test fun dryRunLeavesGlobalsAlone() = runTest {
        globals.set("Keep", "old"); globals.setArray("L", listOf("a", "b")); val other = TaskDef(id = "o", name = "Other", steps = listOf(s("flow.wait", "s" to "60"))); val child = TaskDef(name = "C", steps = listOf(set("Keep", "child"))); val h = TaskDef(id = "h", name = "H", steps = listOf(s("t.side", "x" to "1"), set("Handled", "1"))); ws = ws.copy(tasks = listOf(child, h, other)); val r = runner()
        val o = async { r.run(RunRequest(other)) }; runCurrent()
        val t = r.run(RunRequest(TaskDef(name = "d", errorTaskId = "h", steps = listOf(set("Keep", "new"), s("flow.run_task", "task" to "C"), set("See", "%Keep %L(#)"), s(Blocks.STOP, "task" to "Other"), s(Blocks.STOP, "error" to "true"))), dryRun = true)); assertEquals("child 2", t.steps.first { "%See" in it.changed }.changed["%See"])
        assertEquals("old", globals.get("Keep")); assertNull(globals.get("See")); assertNull(globals.get("Handled")); assertTrue(r.isRunning("o")); o.cancel()
    }
    @Test fun debuggerPausesAndSteps() = runTest {
        val d = Debugger().apply { begin() }
        val r = async { runner().run(RunRequest(TaskDef(name = "d", steps = listOf(set("x", "1"), set("x", "2")))), d) }
        runCurrent(); assertEquals(0, d.paused.value?.stepIndex); d.step(); runCurrent(); assertEquals(1, d.paused.value?.stepIndex); assertEquals("1", d.paused.value?.vars?.get("x")); d.resume(); assertEquals(RunStatus.DONE, r.await().status)
    }
    @Test fun cancelFromOutside() = runTest {
        val r = runner(); val t = TaskDef(name = "slow", steps = listOf(s("flow.wait", "s" to "60"), set("Late", "1")))
        val j = async { r.run(RunRequest(t)) }; runCurrent(); assertTrue(r.isRunning(t.id)); assertEquals(RunStatus.SKIPPED, r.run(RunRequest(t)).status); r.stopTask("slow"); assertEquals(RunStatus.STOPPED, j.await().status); assertNull(globals.get("Late")); assertFalse(r.isRunning(t.id))
    }
    @Test fun queuedRunsAllHappen() = runTest { val r = runner(); val t = TaskDef(name = "q", collision = Collision.QUEUE, steps = listOf(s("flow.wait", "s" to "1"), Step(type = "var.add", args = mapOf("name" to "Q")))); List(3) { async { r.run(RunRequest(t)) } }.awaitAll(); assertEquals("3", globals.get("Q")) }
    @Test fun twoTriggersAtOnceStillRunOnce() = runBlocking {
        val r = runner(); for ((c, want) in listOf(Collision.SKIP_NEW to 1, Collision.STOP_OLD to 1, Collision.QUEUE to 1)) { most.set(0); val t = TaskDef(id = "$c", name = "$c", collision = c, steps = listOf(s("t.busy"))); repeat(20) { List(8) { async(Dispatchers.Default) { r.run(RunRequest(t)) } }.awaitAll() }; assertEquals("$c", want, most.get()); assertFalse(r.isRunning(t.id)) }
    }
    @Test fun newestRunWins() = runTest { val r = runner(); val t = TaskDef(name = "n", collision = Collision.STOP_OLD, steps = listOf(s("flow.wait", "s" to "5"), set("Won", "%n"))); val a = async { r.run(RunRequest(t, mapOf("n" to "1"))) }; runCurrent(); val b = async { r.run(RunRequest(t, mapOf("n" to "2"))) }; assertEquals(RunStatus.STOPPED, a.await().status); assertEquals(RunStatus.DONE, b.await().status); assertEquals("2", globals.get("Won")) }
    @Test fun queuesDontGrowForever() = runTest { val r = runner(); val t = TaskDef(name = "q", collision = Collision.QUEUE, steps = listOf(s("flow.wait", "s" to "1"))); val all = List(150) { async { r.run(RunRequest(t)).status } }.awaitAll(); assertEquals(101, all.count { it == RunStatus.DONE }); assertEquals(49, all.count { it == RunStatus.SKIPPED }) }
    @Test fun stoppingAParentStopsItsChildren() = runTest { val child = TaskDef(id = "c", name = "Child", steps = listOf(s("flow.wait", "s" to "60"), set("Late", "1"))); ws = ws.copy(tasks = listOf(child)); val r = runner(); val p = TaskDef(name = "P", steps = listOf(s("flow.run_task", "task" to "Child"), set("Late", "2"))); val j = async { r.run(RunRequest(p)) }; runCurrent(); assertTrue(r.isRunning("c")); r.stopTask("P"); assertEquals(RunStatus.STOPPED, j.await().status); assertFalse(r.isRunning("c")); assertNull(globals.get("Late")) }
    @Test fun missingEndIfIsExplained() = runTest { val t = go(s(Blocks.IF, cond = test("1", Op.EQ, "2")), set("Z", "1")); assertEquals(RunStatus.FAILED, t.status); assertEquals("This If has no End If", t.message) }
    @Test fun builtInsRead() = runTest { go(set("B", "%BATT")); assertEquals("80", globals.get("B")) }
    @Test fun errorHandlerTaskRuns() = runTest {
        val h = TaskDef(id = "h", name = "Handler", steps = listOf(set("Handled", "%errtask: %errmsg"))); ws = ws.copy(tasks = listOf(h))
        runner().run(RunRequest(TaskDef(name = "Main", errorTaskId = "h", steps = listOf(s("t.fail"))))); assertEquals("Main: Step 1, Fail: Nope", globals.get("Handled"))
    }
    @Test(timeout = 10_000) fun errorHandlersDontHandleEachOther() = runTest {
        val a = TaskDef(id = "a", name = "A", errorTaskId = "b", steps = listOf(s("t.fail"))); val b = TaskDef(id = "b", name = "B", errorTaskId = "a", steps = listOf(s("t.fail"))); ws = ws.copy(tasks = listOf(a, b)); runner().run(RunRequest(a)); assertEquals(listOf("A", "B"), ended.map { it.taskName })
    }
}

class CoreActionsTest {
    private val g = MemoryVarStore()
    private fun run(type: String, vararg a: Pair<String, String>, before: MemoryVarStore.() -> Unit = {}): RunTrace = runBlocking { g.before(); TaskRunner(MapRegistry(CoreActions.all), { Workspace() }, g).run(RunRequest(TaskDef(name = "t", steps = listOf(Step(type = type, args = a.toMap()))))) }
    @Test fun lists() {
        run("list.set", "name" to "L", "values" to "b,a,c,a"); run("list.process", "name" to "L", "how" to "unique"); run("list.process", "name" to "L", "how" to "sort"); assertEquals(listOf("a", "b", "c"), g.array("L").values.toList())
        run("list.push", "name" to "L", "at" to "1", "value" to "z"); run("list.pop", "name" to "L", "at" to "2", "to" to "P"); assertEquals("a", g.get("P")); run("var.join", "name" to "L", "by" to "-"); assertEquals("z-b-c", g.get("L"))
    }
    @Test fun replaceAndSection() { run("var.replace", "name" to "T", "find" to "\\d+", "with" to "#", "matches" to "M") { set("T", "a1b22") }; assertEquals("a#b#", g.get("T")); assertEquals("22", g.get("M2")); run("var.section", "name" to "T", "from" to "2", "length" to "2", "var" to "S"); assertEquals("#b", g.get("S")) }
    @Test fun dates() { run("date.format", "from" to "format", "in" to "2026-01-31 10:00", "infmt" to "yyyy-MM-dd HH:mm", "unit" to "months", "offset" to "1", "out" to "yyyy-MM-dd", "var" to "D"); assertEquals("2026-02-28", g.get("D")) }
    @Test fun alarmsAcrossClockChanges() {
        val z = java.time.ZoneId.of("Europe/Berlin"); val half = java.time.LocalTime.of(2, 30); fun next(from: java.time.ZonedDateTime) = Dates.next(half, emptySet(), from)
        val spring = next(java.time.ZonedDateTime.of(2026, 3, 28, 12, 0, 0, 0, z)); assertEquals("2026-03-29T03:30+02:00[Europe/Berlin]", "$spring"); assertEquals("2026-03-30T02:30+02:00[Europe/Berlin]", "${next(spring)}")
        val autumn = next(java.time.ZonedDateTime.of(2026, 10, 24, 12, 0, 0, 0, z)); assertEquals("2026-10-25T02:30+02:00[Europe/Berlin]", "$autumn"); assertEquals("once, not twice", "2026-10-26T02:30+01:00[Europe/Berlin]", "${next(autumn)}")
    }
    @Test fun conversions() { assertEquals("ff", CoreActions.convert("255", "dec_hex")); assertEquals("a%20b", CoreActions.convert("a b", "url_encode")); assertEquals("32", CoreActions.convert("0", "c_f")); assertEquals("aGk=", CoreActions.convert("hi", "b64_encode")) }
    @Test fun simplePatternCaptures() { run("var.match", "text" to "Hello Sam, you are 30", "pattern" to "Hello \$name, you are \$age").also { assertEquals(it.message, RunStatus.DONE, it.status); assertEquals("Sam", it.steps[0].changed["%name"]); assertEquals("30", it.steps[0].changed["%age"]) } }
    @Test fun badInputIsExplained() { assertEquals("Step 1, Set variable: Variable is empty", run("var.set", "to" to "x").message); assertTrue(run("json.format", "json" to "{oops").message.contains("isn't valid JSON")) }
}

class ChoiceTest {
    private var got = ""
    private val pick = actions(Category.LOGIC) {
        action("t.toggle", "T", "", form = { toggle() }) { got = choice("set") }
        action("t.pick", "T", "", form = { choice("k", "Kind", "warm" to "Warm white", "cold" to "Cold", default = "cold") }) { got = choice("k") }
    }
    private fun run(type: String, v: String): RunTrace = runBlocking { got = ""; TaskRunner(MapRegistry(pick), { Workspace() }, MemoryVarStore().apply { set("V", v) }).run(RunRequest(TaskDef(name = "t", steps = listOf(Step(type = type, args = mapOf("set" to "%V", "k" to "%V")))))) }
    @Test fun aVariableCanHoldAnyWayOfSayingIt() {
        for ((v, want) in listOf("on" to "on", "On" to "on", "true" to "on", "1" to "on", "no" to "off", "0" to "off", "2" to "toggle")) { run("t.toggle", v); assertEquals(v, want, got) }
        for ((v, want) in listOf("cold" to "cold", "warm WHITE" to "warm", "0" to "warm", "1" to "cold")) { run("t.pick", v); assertEquals(v, want, got) }
    }
    @Test fun nonsenseFailsInsteadOfPickingSomething() { val r = run("t.pick", "purple"); assertEquals(RunStatus.FAILED, r.status); assertEquals("", got); assertTrue(r.message, "purple" in r.message && "Warm white" in r.message) }
}

class HostTest {
    private val waits = ArrayList<Long>(); private val started = ArrayList<RunRequest>(); private val child = TaskDef("c", "Child")
    private val host = object : TaskLookup { override fun workspace() = Workspace(tasks = listOf(child)); override fun launchTask(request: RunRequest) { started += request }; override suspend fun sleep(ms: Long) { waits += ms } }
    private fun run(dry: Boolean, vararg s: Step) = runBlocking { TaskRunner(MapRegistry(CoreActions.all), { host.workspace() }, MemoryVarStore(), host).run(RunRequest(TaskDef(name = "t", steps = s.toList()), dryRun = dry)) }
    @Test fun waitsGoThroughTheHost() { run(false, Step(type = "flow.wait", args = mapOf("s" to "90"))); assertEquals(listOf(90_000L), waits) }
    @Test fun aDryRunStartsOnlyDryRuns() { val s = Step(type = "flow.run_task", args = mapOf("task" to "Child", "background" to "true")); run(true, s); run(false, s); assertEquals(listOf(true, false), started.map { it.dryRun }) }
    @Test fun sectionsAreCalledWhatTheUserCalledThem() { val r = run(false, Step(type = "flow.anchor", label = "Lights"), Step(type = "flow.anchor")); assertEquals(listOf("Lights", "Section"), r.steps.map { it.title }) }
}

class ImportTest {
    private val xml = """<TaskerData sr="" dvi="1" tv="6.3">
      <Project sr="proj0"><name>Work</name><pids>2</pids><tids>3</tids></Project>
      <Profile sr="prof2"><id>2</id><mid0>3</mid0><nme>Morning</nme><Time sr="con0"><fh>8</fh><fm>5</fm><th>9</th><tm>0</tm></Time><Day sr="con1"><wday0>2</wday0><wday1>1</wday1></Day></Profile>
      <Task sr="task3"><id>3</id><nme>Greet</nme><rty>1</rty>
        <Action sr="act1"><code>37</code><ConditionList sr="if"><bool0>And</bool0><bool1>Or</bool1><Condition sr="c0"><lhs>%x</lhs><op>7</op><rhs>1</rhs></Condition><Condition sr="c1"><lhs>%y</lhs><op>12</op><rhs/></Condition><Condition sr="c2"><lhs>%z</lhs><op>2</op><rhs>a*</rhs></Condition></ConditionList></Action>
        <Action sr="act0"><code>547</code><se>false</se><Str sr="arg0">%x</Str><Str sr="arg1">1 + 1</Str><Int sr="arg3" val="1"/></Action>
        <Action sr="act2"><code>38</code></Action><Action sr="act3"><code>99999</code><Str sr="arg0">keep me</Str></Action></Task>
      <Variable sr="v1"><n>%Home</n><v>here</v></Variable></TaskerData>"""
    @Test fun reads() {
        val r = TaskerImport(MapRegistry(CoreActions.all), { _, _ -> null }).read(xml.byteInputStream())
        val t = r.tasks.single(); assertEquals("Greet", t.name); assertEquals(Collision.STOP_OLD, t.collision); assertEquals("var.set", t.steps[0].type); assertEquals("x", t.steps[0].args["name"]); assertEquals("true", t.steps[0].args["maths"]); assertEquals(ErrorMode.CONTINUE, t.steps[0].onError.mode)
        val c = t.steps[1].cond as Cond.Group; assertEquals(GroupMode.ANY, c.mode); assertEquals(GroupMode.ALL, (c.items[0] as Cond.Group).mode)
        val f = r.flows.single(); assertFalse(f.enabled); assertTrue(f.needsReview); assertEquals(t.id, f.enterTaskId); val l = f.trigger.leaves(); assertEquals("08:05", l[0].args["from"]); assertEquals("1,7", l[1].args["days"])
        assertEquals(mapOf("Action 99999" to 1), r.unsupported); assertEquals("keep me", t.steps[3].args["arg0"]); assertEquals("here", r.variables["Home"]); assertEquals("Work", r.projects.single().name)
    }
    /** What a file says about places, about showing a task while it runs, and about putting switches back, which depends on this phone. */
    @Test fun readsChoicesMadeElsewhere() {
        fun loc(extra: String) = """<Loc sr="con0"><lat>51.5</lat><long>-0.12</long><rad>150</rad>$extra</Loc>"""
        fun file(extra: String, code: Int, task: String = "") = """<TaskerData sr=""><Profile sr="prof2"><id>2</id><mid0>3</mid0><nme>Near</nme>${loc(extra)}</Profile><Task sr="task3"><id>3</id><nme>Go</nme>$task<Action sr="act0"><code>$code</code><Int sr="arg0" val="0"/></Action></Task></TaskerData>"""
        fun read(x: String, can: Boolean = false) = TaskerImport(MapRegistry(CoreActions.all), { _, _ -> null }, { can }).read(x.byteInputStream())
        fun source(extra: String) = read(file(extra, 37)).flows.single().trigger.leaves().single().args["source"]
        assertNull(source("")); assertEquals("network", source("<gps>false</gps>")); assertEquals("gps", source("<net>false</net><gps>true</gps>")); assertNull(source("<net>false</net><gps>false</gps>"))
        assertTrue(read(file("", 37)).tasks.single().showRunning); assertFalse(read(file("", 37, "<showinnot>false</showinnot>")).tasks.single().showRunning); assertFalse(TaskDef(name = "New").showRunning)
        val without = read(file("", 425)); assertFalse(without.flows.single().restoreOnExit); assertTrue(without.notes.any { "put Wi-Fi back" in it })
        val with = read(file("", 425), true); assertTrue(with.flows.single().restoreOnExit); assertTrue(with.notes.none { "back when it ended" in it })
        val car = read(file("", 988)); assertTrue("car mode needs no shell", car.flows.single().restoreOnExit); assertTrue(car.notes.none { "back when it ended" in it })
        // No shell can put a hotspot back the way it was, so that one still gets its note.
        val spot = read(file("", 113), true); assertFalse(spot.flows.single().restoreOnExit); assertTrue(spot.notes.any { "the hotspot" in it })
    }
    @Test fun workspaceRoundTrips() { val w = Workspace(flows = listOf(FlowDef(name = "a", trigger = TriggerNode.Group(children = listOf(TriggerNode.Leaf(type = "x", args = mapOf("k" to "v")))))), tasks = listOf(TaskDef(name = "t", steps = listOf(Step(type = "var.set", cond = Cond.Test("%a", Op.SET)))))); val s = FlowrivoJson.encodeToString(Workspace.serializer(), w); assertEquals(w, FlowrivoJson.decodeFromString(Workspace.serializer(), s)) }
    @Test fun renameLeavesLongerNamesAlone() = assertEquals("%b %abc %b(1) %b2", Refactor.rename("%a %abc %a(1) %a2", "a", "b"))
}

class WatchingTest {
    private fun leaf(id: String, invert: Boolean = false) = TriggerNode.Leaf(id, "t", invert = invert)
    private fun group(m: GroupMode, vararg c: TriggerNode) = TriggerNode.Group(mode = m, children = c.toList())

    @Test fun truthMixesStatesAndEvents() {
        val t = group(GroupMode.ALL, leaf("e"), group(GroupMode.ANY, leaf("s"), leaf("n", invert = true)))
        assertEquals(false, t.truth(mapOf("s" to true, "n" to true), null)); assertEquals(true, t.truth(mapOf("s" to true, "n" to true), "e")); assertEquals(true, t.truth(mapOf("s" to false, "n" to false), "e")); assertEquals(false, t.truth(mapOf("s" to false, "n" to true), "e"))
    }
    @Test fun aSilentTriggerIsUnknownNotOff() {
        assertNull(group(GroupMode.NONE, leaf("s")).truth(mapOf("s" to null), null)); assertNull(leaf("s", invert = true).truth(mapOf("s" to null), null))
        assertEquals(false, group(GroupMode.ALL, leaf("s"), leaf("x")).truth(mapOf("s" to null, "x" to false), null)); assertEquals(false, group(GroupMode.ALL).truth(emptyMap(), null))
    }
    @Test fun holdCountsFromTheStart() {
        val h = Hold(1000); assertEquals(1000L, h.left(true, 0)); assertEquals("new details don't start it over", 400L, h.left(true, 600)); assertEquals(0L, h.left(true, 1000)); assertEquals(0L, h.left(true, 1100))
        assertEquals(0L, h.left(false, 1200)); assertEquals(1000L, h.left(true, 1300)); assertEquals(0L, h.left(false, 1400)); assertEquals(1000L, h.left(true, 1500))
        assertEquals("already counted before a restart", 0L, Hold(1000, counted = true).left(true, 0))
    }
    @Test fun loopsAreNoticed() { val g = LoopGuard(5, 1000, 5000); assertTrue((0L..4L).all { g.allows(it) }); assertFalse(g.allows(5)); assertFalse(g.allows(5004)); assertTrue(g.allows(5005)); val slow = LoopGuard(5, 1000, 5000); assertTrue((0L..100L).all { slow.allows(it * 250) }) }

    @Test fun settingsGoBackToTheFirstValue() {
        val p = PutBack(); val day = mapOf("vol" to 7, "light" to 100); val night = mapOf("vol" to 0, "light" to 100)
        p.begin("f", day); assertNull(p.finish("f", day, night)); p.begin("f", night); assertNull(p.finish("f", night, night)); assertEquals(mapOf("vol" to 7), p.kept("f")); assertEquals(mapOf("vol" to 7), p.end("f")); assertNull(p.end("f"))
    }
    @Test fun settingsWaitForTheTaskToFinish() {
        val p = PutBack(); val a = mapOf("vol" to 7); val b = mapOf("vol" to 0)
        p.begin("f", a); assertNull(p.end("f")); assertEquals(mapOf("vol" to 7), p.finish("f", a, b))
        p.begin("f", a); assertNull(p.end("f")); p.begin("f", b); assertNull("it came back on", p.finish("f", a, b)); assertNull(p.finish("f", b, b)); assertEquals(mapOf("vol" to 7), p.end("f"))
        p.load("g", a); assertEquals(a, p.end("g"))
    }
}

class ReplayTest {
    private val f = FlowDef(id = "f", name = "F"); private val g = FlowDef(id = "g", name = "G"); private val h = FlowDef(id = "h", name = "H")
    private fun ws(vararg x: FlowDef) = Workspace(flows = x.toList())

    @Test fun undoKeepsWhatTasksChangedSince() {
        val before = ws(f, g); val after = ws(f.copy(name = "New"), g); val now = after.copy(flows = after.flows.map { if (it.id == "g") it.copy(enabled = false) else it }, tiles = listOf(TileDef(1, active = true)))
        val u = now.replay(after, before); assertEquals(listOf(f, g.copy(enabled = false)), u.flows); assertEquals(1, u.tiles.size); assertEquals(now, u.replay(before, after)); assertSame(before, after.replay(after, before))
    }
    @Test fun undoDoesntSwitchAFlowBackOn() { val now = ws(f.copy(name = "New", enabled = false)); assertEquals(listOf(f.copy(enabled = false)), now.replay(ws(f.copy(name = "New")), ws(f)).flows); assertEquals(listOf(f), ws(f.copy(enabled = false), g).replay(ws(f.copy(enabled = false)), ws(f)).flows.filter { it.id == "f" }) }
    @Test fun undoPutsDeletedItemsBackInPlace() { val now = ws(f, h.copy(enabled = false)); assertEquals(listOf("f", "g", "h"), now.replay(ws(f, h), ws(f, g, h)).flows.map { it.id }); assertEquals(listOf("f", "h"), ws(f, g, h.copy(enabled = false)).replay(ws(f, g, h), ws(f, h)).flows.map { it.id }) }
    @Test fun undoRestoresOrder() = assertEquals(listOf("h", "f", "g"), ws(f, g, h.copy(enabled = false)).replay(ws(f, g, h), ws(h, f, g)).flows.map { it.id })
}
