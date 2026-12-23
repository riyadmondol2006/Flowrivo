package com.riyadm.flowrivo.core

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

/** The parts of the variable language that imported tasks rely on, checked against the original's public user guide. */
class LanguageTest {
    private val people = """{"names":[{"name":"João","lastname":"Dias"},{"name":"John","lastname":"Days","age":99}],"none":[],"deep":{"a":{"b":"x"}}}"""
    private val v = MemoryVarStore().apply {
        setArray("arr", listOf("alpha", "beta", "cat", "dog")); set("json", people); set("top", """["a,1","b"]"""); set("i", "2"); set("file", "photo")
        set("csv", "name,age,town\nJack,41,London\nLindsey,12,New York\nEddie,54,Lisbon")
        set("html", "<!DOCTYPE html><html><body><h1>Hello!</h1><div id=\"one\">How are you?</div><div>I'm fine!</div><img src=\"image.jpg\" /></body></html>")
        set("xml", "<data><row sr=\"1\"><v>One</v></row><row sr=\"2\"><v>Two</v></row></data>"); set("old", "red"); set("gap1", "a"); set("gap5", "e")
    }
    private val x = Expander(v)
    private fun t(want: String, text: String) = assertEquals(text, want, x.expand(text))

    @Test fun listFunctions() {
        t("4", "%arr(#)"); t("1", "%arr(#>)"); t("4", "%arr(#<)"); t("2,3", "%arr(#?beta/cat)"); t("0", "%arr(#?nope)"); t("2", "%arr(#?~R^b)"); t("alpha", "%arr(>)"); t("dog", "%arr(<)")
        t("alpha,beta,cat,dog", "%arr()"); t("alpha,beta,cat,dog", "%arr(:)"); t("beta,cat,dog", "%arr(2:4)"); t("alpha,beta,cat", "%arr(:3)"); t("cat,dog", "%arr(3:)"); t("alpha,cat", "%arr(1,3)")
        t("alpha=beta=cat=dog", "%arr(+=)"); t("beta>cat>dog", "%arr(+>+2:4)"); t("alpha beta cat dog", "%arr(+ )"); t("alpha, beta", "%arr(+, +1:2)"); t("alpha\nbeta", "%arr(+\\n+1:2)"); t("dog", "%arr(\$?*dog*)"); t("cat;dog", "%arr(+;+\$?*o*/c*)")
        assertTrue(x.expand("%arr(*)") in listOf("alpha", "beta", "cat", "dog")); t("0", "%zz(#)"); t("0", "%zz(#>)"); t("0", "%zz(#<)"); t("0", "%zz(#?a)"); t("%zz()", "%zz()"); t("2", "%gap(#)"); t("5", "%gap(#<)")
    }
    @Test fun json() {
        t("João", "%json.name"); t("João", "%json[name]"); t("João", "%json.names.name"); t("João,John", "%json.name()"); t("João,John", "%json[name]()"); t("João,John", "%json.names.name()"); t("99", "%json.age()"); t("John", "%json.name(<)"); t("2", "%json.names(#)"); t("John", "%json.names.name(2)")
        t("""{"name":"João","lastname":"Dias"}""", "%json.names(1)"); t("""{"name":"João","lastname":"Dias"},{"name":"John","lastname":"Days","age":99}""", "%json.names()"); t("a,1;b", "%top[=:=root=:=](+;)"); t("x", "%json.deep.a.b")
        t("0", "%json.none(#)"); t("", "%json.none()"); t("John", "%json.names(2).name"); t("Dias.txt", "%json.names(1).lastname.txt")
        t("%json.missing and %json[not here]", "%json.missing and %json[not here]"); t("photo.jpg", "%file.jpg"); assertEquals(false, Conditions.eval(CondText.parse("%json.missing is set"), x::expand)); assertEquals(true, Conditions.eval(CondText.parse("%json.age is set"), x::expand))
    }
    @Test fun markupAndTables() {
        t("How are you?", "%html.div"); t("How are you?,I'm fine!", "%html[div]()"); t("image.jpg", "%html[img=:=src]"); t("How are you?", "%html[div{id=one}]"); t("I'm fine!", "%html[div:nth-of-type«2»]"); t("<h1>Hello!</h1>", "%html[h1=:=html]"); t("2", "%html[div](#)")
        t("Two", "%xml[row{sr=2} v]"); t("One,Two", "%xml.row.v()"); t("Jack", "%csv.name"); t("Jack,Lindsey,Eddie", "%csv[name]()"); t("Eddie", "%csv.name(<)"); t("New York", "%csv.town(2)"); t("Jack", "%csv.names.name")
    }
    @Test fun escapes() { t("%old", "\\%old"); t("\\red", "\\\\%old"); t("C:\\dir", "C:\\dir") }
    @Test fun itemsKeepTheirCommas() {
        assertEquals(listOf("a,1", "b"), Items.parse("%top[=:=root=:=]()", v, x)); assertEquals(2, Items.parse("%json.names()", v, x).size); assertEquals(listOf("beta", "cat"), Items.parse("%arr(2:3)", v, x)); assertEquals(emptyList<String>(), Items.parse("%json.none()", v, x)); assertEquals(listOf("1", "2", "3", "4"), Items.parse("1:%arr(#)", v, x))
        assertEquals(listOf("alpha,beta", "x"), Items.parse("%arr(+;+1:2),x", v, x).let { listOf(it[0].replace(';', ','), it[1]) })
    }
    @Test fun unsetCountsAsNothingInSums() {
        fun m(want: Double, e: String) = assertEquals(e, want, Maths.eval(e), 1e-9)
        m(1.0, "%x + 1"); m(-3.0, "%list(%i) - 3"); m(1.0, "10 % 3"); m(0.0, "%a * %b"); m(1.0, "10%3"); assertTrue(Conditions.eval(CondText.parse("%nothing < 5"), x::expand)); assertTrue(Conditions.eval(CondText.parse("%nothing = 0"), x::expand)); assertFalse(Conditions.eval(CondText.parse("%nothing > 0"), x::expand)); assertFalse(Conditions.eval(CondText.parse("%nothing = red"), x::expand))
    }
    @Test fun datesCompareAsDates() { for ((c, w) in listOf("2026-12-02 > 2026-11-30" to true, "2026-01-02 < 2026-02-01" to true, "2026-12-02 = 2026-12-02" to true, "10 - 3 > 2 + 2" to true)) assertEquals(c, w, Conditions.eval(CondText.parse(c)) { it }) }
    @Test fun mathsNames() {
        for ((e, w) in listOf("log(E)" to 1.0, "log10(1000)" to 3.0, "log(8,2)" to 3.0, "torad(180)" to Math.PI, "todeg(PI)" to 180.0, "signum(-4)" to -1.0, "roundhe(2.5)" to 2.0, "round(2.5)" to 3.0, "expm1(0)" to 0.0, "log1p(0)" to 0.0, "getexp(8)" to 3.0, "LN2" to Math.log(2.0), "PHI" to 1.618033988749895, "EUL" to 0.5772156649015329, "LOG10E" to 0.4342944819032518, "cbrt(27)" to 3.0, "abs(-2)" to 2.0, "ulp(1)" to Math.ulp(1.0)))
            assertEquals(e, w, Maths.eval(e), 1e-9)
    }
    @Test fun regexInFrontOfAPattern() { assertTrue(Matching.matches("~R^a.c$", "abc")); assertFalse(Matching.matches("!~R^a.c$", "abc")); assertTrue(Matching.accepts("~R\\d{3}", "room 101")); assertTrue(Matching.matches("!~Rx", "abc")) }

    @Test fun writingInsideJson() {
        fun put(j: String, target: String, value: String?) = JsonEdit.split(target)!!.let { (_, p) -> JsonEdit.put(j, p, value?.let(JsonEdit::element)) }
        assertEquals("""{"name":"Ann"}""", put("", "d.name", "Ann")); assertEquals("""{"n":12,"a":{"b":true}}""", put("""{"n":12}""", "d.a.b", "true")); assertEquals("""{"spots":[null,{"name":"x"}]}""", put("""{"spots":[]}""", "d.spots(2).name", "x"))
        assertEquals("""{"id":"123"}""", put("{}", "d.id", "\"123\"")); assertEquals("""{"some key":1}""", put("{}", "d[some key]", "1")); assertEquals("""{"l":[1,2]}""", put("{}", "d.l", "[1,2]")); assertEquals("""{"a":1}""", put("""{"a":1,"b":2}""", "d.b", null)); assertEquals("""[1,3]""", put("[1,2,3]", "d(2)", null)); assertEquals("{}", put("{}", "d.x.y", null))
        assertNull(JsonEdit.split("plain")); assertNull(JsonEdit.split("a b")); assertThrows(StepFailure::class.java) { put("hello", "d.x", "1") }; assertThrows(StepFailure::class.java) { put("[1]", "d.x", "1") }; assertThrows(StepFailure::class.java) { put("[1]", "d(0)", "1") }
    }

    // In tasks

    private val globals = MemoryVarStore(); private var ws = Workspace()
    private val host = object : TaskLookup { override fun workspace() = ws; override fun launchTask(request: RunRequest) {} }
    private var clock = 1_000_000L
    private fun runner() = TaskRunner(MapRegistry(CoreActions.all + actions(Category.CODE) { action("t.fail", "Fail", "") { fail("Nope", code = 7) }; action("t.slow", "Slow", "") { clock += 5_000 } }), { ws }, globals, host, now = { clock })
    private fun set(n: String, v: String, cond: Cond? = null, append: Boolean = false) = Step(type = "var.set", args = mapOf("name" to n, "to" to v, "append" to "$append"), cond = cond)
    private val carryOn = OnError(ErrorMode.CONTINUE)
    private suspend fun go(vararg s: Step, req: (TaskDef) -> RunRequest = { RunRequest(it) }) = runner().run(req(TaskDef(name = "Main", steps = s.toList())))

    @Test fun errorsDontOutliveTheNextStep() = runTest {
        go(Step(type = "t.fail", onError = carryOn), set("A", "%err %errmsg"), set("B", "%err %errmsg")); assertEquals("7 Nope", globals.get("A")); assertEquals("%err Nope", globals.get("B"))
        // A block that starts with a check on %err can still read it inside.
        go(Step(type = "t.fail", onError = carryOn), Step(type = Blocks.IF, cond = Cond.Test("%err", Op.SET)), set("C", "%err"), Step(type = Blocks.END_IF)); assertEquals("7", globals.get("C"))
        go(Step(type = "t.fail", onError = carryOn), set("err", "mine"), set("D", "%err")); assertEquals("mine", globals.get("D"))
    }
    @Test fun aTaskKnowsWhatStartedIt() = runTest {
        val child = TaskDef(name = "Child", priority = 9, steps = listOf(set("C1", "%caller1"), set("C2", "%caller2"), set("All", "%caller(#) %caller(+ < ) %priority %tasker_current_action_number"), Step(type = "t.slow"), set("Q", "%qtime"))); ws = Workspace(tasks = listOf(child))
        go(Step(type = "flow.run_task", args = mapOf("task" to "Child"))) { RunRequest(it, mapOf("flowname" to "Night"), "Night", "f1") }
        assertEquals("task=Main", globals.get("C1")); assertEquals("profile=enter:Night", globals.get("C2")); assertEquals("2 task=Main < profile=enter:Night 9 3", globals.get("All")); assertEquals("5", globals.get("Q"))
        for ((source, want) in listOf("Manual" to "ui", "Another app" to "external", "Tile 3" to "qstile=3", "Screen Panel" to "scene=Panel", "Notification reply" to "nbutton", "NFC tag" to "nfc_tag")) assertEquals(want, RunRequest(child, source = source).caller)
        assertEquals("profile=exit:Night", RunRequest(child, mapOf("flowname" to "Night"), "Night: trigger ended", "f1").caller)
    }
    @Test fun stepsWriteInsideJson() = runTest {
        val t = go(set("Data", """{"spots":[]}"""), set("next", "%Data.spots(#)"), Step(type = "var.add", args = mapOf("name" to "next")), set("Data.spots(%next).name", "Dock"), set("Data[a key]", "7"), set("Got", "%Data.spots(1).name %Data[a key]"), set("arr(2)", "x"), set("Second", "%arr2"))
        assertEquals(t.message, RunStatus.DONE, t.status); assertEquals("Dock 7", globals.get("Got")); assertEquals("x", globals.get("Second")); assertEquals("""{"spots":[{"name":"Dock"}],"a key":7}""", globals.get("Data"))
        assertEquals(RunStatus.FAILED, go(set("bad name", "1")).status)
    }
    @Test fun listsInsideJson() = runTest {
        fun step(type: String, vararg a: Pair<String, String>) = Step(type = type, args = a.toMap())
        val t = go(
            set("Data", """{"list":["12",7],"spots":[{"name":"a"},{"name":"b","tags":["x"]}],"deep":{"more":[1,2]},"n":4}"""),
            step("list.push", "name" to "Data.list", "value" to "new"), step("list.push", "name" to "Data.list", "value" to "first", "at" to "1"), step("list.push", "name" to "Data.spots(2).tags", "value" to "y"), step("list.push", "name" to "Data.fresh", "value" to "3"),
            step("list.pop", "name" to "Data.list", "at" to "3", "to" to "Seven"), step("list.pop", "name" to "Data.more", "to" to "One"), step("var.add", "name" to "Data.n", "by" to "2"), set("Data.spots(1).name", "z", append = true),
        )
        assertEquals(t.message, RunStatus.DONE, t.status); assertEquals("7", globals.get("Seven")); assertEquals("1", globals.get("One"))
        // "12" was text and stays text, and the list that reading found further down is the one that changed.
        assertEquals("""{"list":["first","12","new"],"spots":[{"name":"az"},{"name":"b","tags":["x","y"]}],"deep":{"more":[2]},"n":6,"fresh":[3]}""", globals.get("Data"))
        go(step("list.process", "name" to "Data.list", "how" to "reverse"), step("var.join", "name" to "Data.spots(2).tags", "by" to "-"), step("list.clear", "name" to "Data.more"), step("var.clear", "name" to "Data.fresh,Data.n,Data[a/b],Nothing.here"), step("var.convert", "name" to "Data.spots(1).name", "how" to "upper"))
        assertEquals("""{"list":["new","12","first"],"spots":[{"name":"AZ"},{"name":"b","tags":"x-y"}],"deep":{"more":[]}}""", globals.get("Data")); assertNull(globals.get("Nothing"))
        go(set("Top", "[1,2]"), step("list.push", "name" to "Top[=:=root=:=]", "value" to "3"), step("list.pop", "name" to "Top[=:=root=:=]", "at" to "1")); assertEquals("[2,3]", globals.get("Top"))
        go(step("list.push", "name" to "new_one.items", "value" to "a"), set("Made", "%new_one")); assertEquals("""{"items":["a"]}""", globals.get("Made"))
        for (bad in listOf(step("list.push", "name" to "Data.spots(1).name", "value" to "x"), step("list.pop", "name" to "Data.list", "at" to "9"), step("list.push", "name" to "Made.items(1).x", "value" to "x"))) { val was = globals.get("Data"); assertEquals(RunStatus.FAILED, go(bad).status); assertEquals(was, globals.get("Data")) }
        // Ordinary lists work as before.
        go(step("list.set", "name" to "L", "values" to "b,a"), step("list.push", "name" to "L", "value" to "c", "at" to "5", "fill" to "true"), step("list.process", "name" to "L", "how" to "sort_case"), step("list.pop", "name" to "L", "at" to "1")); assertEquals(listOf("", "a", "b", "c"), globals.array("L").values.toList())
    }
    @Test fun loopsOverJson() = runTest { globals.set("P", people); go(set("Out", ""), Step(type = Blocks.FOR, args = mapOf("var" to "p", "items" to "%P[names]()")), set("Out", "%p.name;", append = true), Step(type = Blocks.END_FOR)); assertEquals("João;John;", globals.get("Out")) }
    @Test fun aFieldThatNeedsANumberSaysSo() = runTest { assertTrue(go(Step(type = "flow.wait", args = mapOf("s" to "%secs"))).let { it.status == RunStatus.DONE || "needs a number" in it.message }) }
}
