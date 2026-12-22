package com.riyadm.flowrivo

import com.riyadm.flowrivo.actions.AllActions
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.engine.TriggerRegistry
import com.riyadm.flowrivo.ui.IconArt
import kotlinx.serialization.Serializable
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Measures what the original has against what we have, and checks every argument position we rely on. */
class ParityTest {
    @Serializable data class Item(val code: Int, val name: String, val group: String, val args: List<String> = emptyList())
    @Serializable data class Codes(val actions: List<Item>, val events: List<Item>, val states: List<Item>)
    private val codes = FlowrivoJson.decodeFromString(Codes.serializer(), javaClass.classLoader!!.getResource("import-codes.json")!!.readText())
    private val dead = setOf("3rd party", "Zoom", "Deprecated", "Third-party apps")
    private val registry = AllActions.registry

    /** A value for every argument, so rules that branch on text still run. [n] picks the option. */
    private fun item(i: Item, n: Int) = OldItem(i.code, i.args.indices.associateWith { "$n" }, listOf("One" to "Task", "Two" to ""), setOf("HTTPD", "HTTPR", "HTTPL", "FOTO", "VOICE"))
    private fun rule(kind: String, code: Int) = when (kind) { "action" -> TaskerCodes.actions[code]; "event" -> TaskerCodes.events[code]; else -> TaskerCodes.states[code] }
    private fun spec(kind: String, code: Int): Triple<String, List<Field>, String>? {
        val i = when (kind) { "action" -> codes.actions; "event" -> codes.events; else -> codes.states }.first { it.code == code }; val r = rule(kind, code)
        if (kind == "action") { val s = if (r != null) registry.find(item(i, 0).apply(r).type)?.spec else registry.byCode(code)?.spec; return s?.let { Triple(it.id, it.fields, it.title) } }
        return TriggerRegistry.byCode(if (kind == "event") TriggerKind.EVENT else TriggerKind.STATE, code)?.let { Triple(it.id, it.fields, it.title) }
    }
    private fun each(f: (String, Item) -> Unit) { codes.actions.forEach { f("action", it) }; codes.events.forEach { f("event", it) }; codes.states.forEach { f("state", it) } }

    @Test fun legacyPositionsExist() {
        val bad = ArrayList<String>()
        each { kind, i -> if (rule(kind, i.code) == null && i.group !in dead) spec(kind, i.code)?.let { (id, fields, _) -> fields.filter { it.legacy >= i.args.size }.forEach { bad += "$kind ${i.code} ${i.name}: $id.${it.key} reads argument ${it.legacy}, but there are ${i.args.size}" } } }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun noOldArgumentIsUsedTwice() {
        val bad = ArrayList<String>()
        each { kind, i -> if (rule(kind, i.code) == null) spec(kind, i.code)?.let { (id, fields, _) -> fields.filter { it.legacy >= 0 }.groupBy { it.legacy }.filterValues { it.size > 1 }.forEach { (n, l) -> bad += "$kind ${i.code}: $id reads argument $n into ${l.map { it.key }}" } } }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun rulesFillRealFields() {
        val bad = ArrayList<String>()
        fun check(kind: String, map: Map<Int, OldItem.() -> Unit>) = map.forEach { (code, rule) -> for (n in 0..14) {
            val i = when (kind) { "action" -> codes.actions; "event" -> codes.events; else -> codes.states }.firstOrNull { it.code == code } ?: run { bad += "$kind $code isn't a known code"; return@forEach }
            val o = item(i, n).apply(rule); val where = "$kind $code ${i.name}, option $n"
            val fields = if (kind == "action") registry.find(o.type)?.spec?.fields else { val s = TriggerRegistry.find(o.type)?.spec; if (s != null && code !in s.codes) bad += "$where: ${o.type} doesn't claim the code"; s?.fields }
            if (fields == null) { bad += "$where: there's no ${o.type}"; continue }
            o.read.filter { it >= i.args.size }.forEach { bad += "$where: argument $it doesn't exist" }
            (o.args.keys + o.copies.keys).forEach { k -> if (fields.none { it.key == k }) bad += "$where: ${o.type} has no $k" }
            o.args.forEach { (k, v) -> fields.firstOrNull { it.key == k }?.takeIf { it.type == FieldType.CHOICE && '%' !in v }?.let { f -> if (f.choices.none { it.id == v }) bad += "$where: ${o.type}.$k can't be \"$v\"" } }
            (o.before + o.after).forEach { (t, a) -> val s = registry.find(t)?.spec; if (s == null) bad += "$where: extra step $t doesn't exist" else a.keys.forEach { k -> if (s.field(k) == null) bad += "$where: extra step $t has no $k" } }
        } }
        check("action", TaskerCodes.actions); check("event", TaskerCodes.events); check("state", TaskerCodes.states)
        assertTrue(bad.distinct().take(60).joinToString("\n"), bad.isEmpty())
    }

    /** Renamed results have to be things our steps and triggers really set. */
    @Test fun renamedResultsExist() {
        val bad = ArrayList<String>()
        TaskerCodes.outputs.forEach { (c, m) -> val s = registry.find(spec("action", c)!!.first)!!.spec; m.values.forEach { n -> val b = n.trimEnd { it.isDigit() }; if (s.outputs.none { it.name == n || it.name == b } && s.fields.none { it.default == n }) bad += "action $c: ${s.id} never sets %$n" } }
        TaskerCodes.eventOutputs.forEach { (c, m) -> val s = TriggerRegistry.byCode(TriggerKind.EVENT, c)!!; m.values.forEach { n -> if (s.outputs.none { it.name == n }) bad += "event $c: ${s.id} never sets %$n" } }
        TaskerCodes.eventParams.keys.forEach { c -> if (TriggerRegistry.byCode(TriggerKind.EVENT, c) == null) bad += "event $c has no trigger" }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    /** Every built-in the original documents is one of ours, renamed, or on the list of missing ones. */
    @Test fun builtInsAreAccountedFor() {
        val src = File("src/main/kotlin/com/riyadm/flowrivo/system/BuiltIns.kt").readText(); val ours = (Regex("add\\(g, \"([A-Z]+)\"").findAll(src) + Regex("\"([A-Z]+)\" to \"").findAll(src)).map { it.groupValues[1] }.toSet()
        val old = "AIR AIRR BATT BLUE CALS CALTITLE CALDESCR CALLOC CNAME CNUM CDATE CTIME CONAME CONUM CODATE COTIME CODUR CELLID CELLSIG CELLSRV CLIP CPUFREQ CPUGOV DATE DAYM DAYW DEVID DEVMAN DEVMOD DEVPROD DEVTID BRIGHT DTOUT EFROM ECC ESUBJ EDATE ETIME MEMF GPS HEART HTTPR HTTPD HTTPL HUMIDITY IMETHOD INTERRUPT KEYG LAPP FOTO LIGHT LOC LOCACC LOCALT LOCSPD LOCTMS LOCN LOCNACC LOCNTMS MFIELD MTRACK MUTED NIGHT NTITLE PNUM PRESSURE PACTIVE PENABLED ROAM ROOT SCREEN SDK SILENT SIMNUM SIMSTATE SPHONE SPEECH TRUN TNET TEMP SMSRF SMSRN SMSRB MMSRS SMSRD SMSRT TIME TETHER TIMEMS TIMES UIMODE UPS VOICE VOLA VOLC VOLD VOLM VOLN VOLR VOLS WIFII WIFI WIMAX WIN".split(' ')
        assertEquals("not covered", emptyList<String>(), old.filter { it !in ours && it !in TaskerCodes.globals && it !in TaskerCodes.lacking && it !in TaskerCodes.madeByUs })
        assertEquals("renamed to something we don't have", emptyList<String>(), TaskerCodes.globals.values.filter { it !in ours }); assertEquals("listed as missing, but we have it", emptyList<String>(), TaskerCodes.lacking.keys.filter { it in ours })
    }
    @Test fun iconsExist() = TaskerImport.ICONS.values.forEach { assertTrue("no icon $it", it in IconArt.all) }

    /** Arguments of the original that nothing here reads. Its output list and structure switch have no counterpart by design. */
    private fun unread(kind: String, i: Item): List<String> {
        val s = spec(kind, i.code) ?: return emptyList(); val r = rule(kind, i.code); val read = if (r != null) (0..14).flatMap { item(i, it).apply(r).read }.toSet() else s.second.map { it.legacy }.toSet()
        return i.args.withIndex().filter { (n, l) -> n !in read && l != "?" && l != "Output Variables" && !l.startsWith("Structure Output") && l != "Configuration" }.map { it.value }.filter { "$kind ${i.code}" !in setOf("action 1000", "event 10000", "state 1000") }
    }

    // The document

    private val left = mapOf("action 439" to "WiMAX networks no longer exist", "action 438" to "Matter needs Google's home service and a commissioned fabric. Use Home Assistant service or Publish MQTT message", "state 193" to "Matter needs Google's home service. Use the MQTT message trigger, or Home Assistant through HTTP request")
    private val limited = mapOf(
        "action 95" to "Android no longer lets apps block calls you make. Blocks incoming calls instead", "action 97" to "Android no longer lets apps divert calls", "action 427" to "Android 11 and later ignore the setting", "action 140" to "There are no icon sets. Changes the status icon only", "action 157" to "Uses Flowrivo's own numbered tiles", "action 158" to "Uses Flowrivo's own numbered tiles",
        "action 124" to "Android 10 and later can't remount system partitions", "action 906" to "Newer Android versions may ignore it", "action 329" to "Stock-like phones with button navigation", "action 398" to "Android asks for the network's password", "action 664" to "Becomes a line of Java code to check", "action 665" to "Objects aren't kept between steps", "action 112" to "SL4A is gone. Runs scripts in Termux",
        "action 338" to "Flowrivo's own categories, as in the original", "action 365" to "Notification throttling and a few others. The rest have their own actions", "action 334" to "Your own Google Cloud key", "action 321" to "Your own Google client id", "action 324" to "Your own Google client id", "action 325" to "Your own Google client id", "action 326" to "Your own Google client id", "action 327" to "Your own Google client id",
        "action 386" to "Rules start with the caller's next call", "action 402" to "Android 10 and later need Flowrivo in front for a moment", "action 485" to "Common element actions. Others arrive as screen events", "action 461" to "Widgets are drawn in the designer instead of picked from fixed layouts", 
        "event 2087" to "Only phones with a rear fingerprint reader", "event 2097" to "Android 10 and later allow it only for the active keyboard", "event 2102" to "Android doesn't say what changed", "event 3000" to "Typed movements. Recorded gestures can't be imported", "event 2096" to "Flowrivo's own estimate, not Google's", "event 2105" to "Network names need the location permission", "event 7" to "MMS arrives without its text",
        "state 149" to "Samsung phones only, through the accessibility service", "state 148" to "Samsung phones only", "state 170" to "Android limits background scans", "state 192" to "Flowrivo's own estimate, not Google's", "state 103" to "Measured in lux, not percent",
    )
    private val better = mapOf(
        "action 810" to "Also takes 50%, +10 and -10", "action 303" to "Also takes 50%, +1 and -1, and checks the result", "action 304" to "Also takes 50%, +1 and -1, and checks the result", "action 307" to "Also takes 50%, +1 and -1, and checks the result", "action 523" to "Buttons, reply box, picture and progress in one step", "action 378" to "Search box and JSON lists", "action 394" to "Weeks, months and years too", "action 129" to "Can run any Flowrivo action", "action 374" to "No screen capture prompt once a shell is connected",
        "event 2089" to "Token and local-network checks", "state 4" to "iBeacon ids and signal limits",
    )
    private data class Row(val old: String, val code: Int, val ours: String, val status: String, val why: String, val group: String, val lost: List<String>)
    private fun rows(kind: String, l: List<Item>) = l.filter { it.group !in dead }.map { i ->
        val lost = unread(kind, i); val k = "$kind ${i.code}"; val s = spec(kind, i.code); val out = left[k]
        when { out != null -> Row(i.name, i.code, "", "Left out", out, i.group, lost); s == null -> Row(i.name, i.code, "", "Missing", "", i.group, lost); k in limited -> Row(i.name, i.code, s.third, "Limited", limited.getValue(k), i.group, lost); k in better -> Row(i.name, i.code, s.third, "Better", better.getValue(k), i.group, lost); else -> Row(i.name, i.code, s.third, "Same", "", i.group, lost) }
    }
    private fun document(): String = buildString {
        val all = linkedMapOf("Actions" to rows("action", codes.actions), "Events" to rows("event", codes.events), "States" to rows("state", codes.states)); val gone = listOf(codes.actions, codes.events, codes.states).map { l -> l.count { it.group in dead } }
        append("# How Flowrivo compares with Tasker 6.8.2 beta\n\nThis file is made from the code by `tools/parity.sh`, and a test fails when it's out of date. Don't edit it by hand.\n\n| | In the original | In Flowrivo | Same | Better | Limited | Left out | Missing | Obsolete, not counted |\n|---|---|---|---|---|---|---|---|---|\n")
        all.entries.forEachIndexed { i, (n, r) -> val c = { s: String -> r.count { it.status == s } }; append("| $n | ${r.size} | ${r.size - c("Left out") - c("Missing")} | ${c("Same")} | ${c("Better")} | ${c("Limited")} | ${c("Left out")} | ${c("Missing")} | ${gone[i]} |\n") }
        append("\nFlowrivo has ${registry.all.size} actions and ${TriggerRegistry.all.size} triggers in all. ${registry.all.count { it.spec.codes.isEmpty() }} actions and ${TriggerRegistry.all.count { it.spec.codes.isEmpty() }} triggers have no counterpart in the original.\n\n\"Limited\" means Android, or a deliberate choice, makes it work differently. \"Same\" means the same job is covered, not that every option was tried on a phone. \"Not carried over\" lists the original's options that an import can't use. ${all.values.sumOf { r -> r.sumOf { it.lost.size } }} of ${(codes.actions + codes.events + codes.states).filter { it.group !in dead }.sumOf { i -> i.args.count { it != "?" && it != "Output Variables" && !it.startsWith("Structure Output") && it != "Configuration" } }} options are on that list. Obsolete items are deprecated actions, Zoom, and plugins for apps that are gone.\n")
        all.forEach { (n, r) -> append("\n## $n\n"); r.groupBy { it.group }.toSortedMap().forEach { (g, l) -> append("\n### $g\n\n| Original | Code | Flowrivo | Status | Not carried over |\n|---|---|---|---|---|\n"); l.sortedBy { it.old }.forEach { append("| ${it.old} | ${it.code} | ${it.ours} | ${it.status}${if (it.why.isEmpty()) "" else ". ${it.why}"} | ${it.lost.joinToString()} |\n") } } }
        append("\n## Importing\n\n${TaskerCodes.actions.size} action codes, ${TaskerCodes.events.size} events and ${TaskerCodes.states.size} states have their own translation. The rest line up by argument position, which a test checks. Steps that would do something else than before arrive switched off, with the reason in the task's note.\n\n### Built-in variables\n\n| Original | Flowrivo |\n|---|---|\n")
        TaskerCodes.globals.toSortedMap().forEach { (a, b) -> append("| %$a | %$b${TaskerCodes.globalValues[a]?.entries?.joinToString(", ", ". In conditions, ") { "${it.key} becomes ${it.value}" }.orEmpty()} |\n") }; TaskerCodes.madeByUs.sorted().forEach { append("| %$it | Set by an extra step after the action that made it |\n") }; TaskerCodes.lacking.toSortedMap().forEach { (a, b) -> append("| %$a | Not available. $b |\n") }
    }
    @Test fun parityDocumentIsCurrent() {
        val want = document(); File("build/PARITY.md").apply { parentFile.mkdirs(); writeText(want) }; val have = File("../docs/PARITY.md")
        val known = (codes.actions.map { "action ${it.code}" } + codes.events.map { "event ${it.code}" } + codes.states.map { "state ${it.code}" }).toSet(); assertEquals(emptyList<String>(), (left.keys + limited.keys + better.keys).filter { it !in known })
        assertFalse("Something is missing without a reason", "| Missing |" in want.replace("| Limited | Left out | Missing |", "")); assertTrue("docs/PARITY.md is out of date. Run tools/parity.sh", have.isFile && have.readText() == want)
    }
}
