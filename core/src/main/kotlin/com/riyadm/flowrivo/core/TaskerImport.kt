package com.riyadm.flowrivo.core

import kotlinx.serialization.json.*
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Reads Tasker's exported XML (.prj, .prf, .tsk, .scn and full backups) into Flowrivo's own model.
 * Anything without an equivalent is kept as a marked step, never dropped quietly.
 */
class TaskerImport(
    private val actions: ActionRegistry,
    private val triggers: (kind: TriggerKind, code: Int) -> TriggerSpec?,
    /** Whether this phone lets us put back the switch that an old action code changed. Without a shell most of them stay as they are. */
    private val switches: (code: Int) -> Boolean = { false },
) {
    data class Result(
        val projects: List<Project>, val flows: List<FlowDef>, val tasks: List<TaskDef>, val screens: List<ScreenDef>,
        val variables: Map<String, String>, val unsupported: Map<String, Int>,
        /** Things that came over but deserve a look, in plain words. */
        val notes: List<String> = emptyList(),
    ) {
        val needs: Int get() = unsupported.values.sum()
    }

    private val missing = LinkedHashMap<String, Int>()
    private val notes = LinkedHashSet<String>()
    private val lacking = LinkedHashSet<String>()
    private var used = emptySet<String>()
    private var eventNumbers = false
    /** Renames that hold everywhere, and per task where two sources disagree. */
    private var renames = emptyMap<String, String>()
    private var here = emptyMap<String, String>()

    fun read(input: InputStream): Result {
        val f = DocumentBuilderFactory.newInstance().apply {
            // Shared files are untrusted: no external entities, no DTDs.
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            isExpandEntityReferences = false
        }
        val root = try { f.newDocumentBuilder().parse(input).documentElement } catch (e: org.xml.sax.SAXException) { throw StepFailure("This file is damaged or isn't a Tasker export") }
        if (root.tagName != "TaskerData") throw StepFailure("This isn't a Tasker export")
        survey(root)
        class Home(val project: Project, val flows: List<String>, val tasks: List<String>, val screens: List<String>)
        val homes = root.kids("Project").mapIndexed { i, p -> Home(Project(name = p.text("name") ?: "Imported", icon = p.kids("Img").firstOrNull()?.let(::icon)?.takeIf { it in ICONS.values } ?: "folder", order = i + 1, note = p.text("pc").orEmpty().trim()), p.ids("pids"), p.ids("tids"), p.ids("scenes")) }
        val resting = root.kids("Project").filter { it.text("enbl") == "false" }.flatMap { it.ids("pids") }.toSet()
        // Variables a project shares with everything in it. Here each task gets them as inputs of its own.
        val shared = root.kids("Project").flatMap { p -> val v = p.kids("ProfileVariable").mapNotNull(::param); if (v.isEmpty()) emptyList() else p.ids("tids").map { it to v } }.toMap()
        val taskIds = root.kids("Task").associate { (it.text("id") ?: "") to newId() }
        val names = root.kids("Task").associate { it.text("id").orEmpty() to it.text("nme").orEmpty() }
        val fallback = Project(name = "Imported", order = 99); var needFallback = false
        fun owner(id: String, pick: (Home) -> List<String>) = homes.firstOrNull { id in pick(it) }?.project?.id ?: fallback.id.also { needFallback = true }

        val extraTasks = ArrayList<TaskDef>(); val params = HashMap<String, List<ParamDef>>()
        val flows = root.kids("Profile").mapIndexed { i, p ->
            val id = p.text("id").orEmpty(); val home = owner(id) { it.flows }; here = emptyMap()
            val leaves = p.kids().mapNotNull(::context); val enter = p.text("mid0"); val exit = p.text("mid1")
            val name = p.text("nme") ?: names[enter]?.ifBlank { null } ?: names[exit]?.ifBlank { null } ?: "Imported flow ${i + 1}"
            val vars = p.kids("ProfileVariable").mapNotNull(::param); listOfNotNull(enter, exit).forEach { params[it] = params[it].orEmpty() + vars }
            val moment = leaves.any { isEvent(it) }; var enterId = taskIds[enter]; var exitId = taskIds[exit]
            // A flow that starts on a moment has no ending, so the second task simply follows the first.
            if (moment && enterId != null && exitId != null) {
                val both = TaskDef(name = "$name, both tasks", projectId = home, note = "Runs the first task, then the one that ran when the profile ended.", steps = listOf(enterId, exitId).map { Step(type = "flow.run_task", args = mapOf("task" to it, "pass" to "true")) }); extraTasks += both; enterId = both.id; exitId = null
            } else if (moment && enterId == null) { enterId = exitId; exitId = null }
            val offBefore = listOf("enable", "enabled", "on").any { p.text(it) == "false" } || id in resting
            // Bits: 4 delete when used up, 8 leave settings as they are, 16 don't wait for each other, 32 run the exit task at the start.
            val bits = p.text("flags")?.toIntOrNull() ?: 0; val lasts = !moment && enter != null
            val limit = if (p.text("limit") == "true") p.text("repeats")?.toIntOrNull()?.coerceAtLeast(1) ?: 1 else 0; if (limit > 0 && bits and 4 != 0) notes += "$name was deleted once it had run $limit times. Here it's switched off instead"
            val does = if (lasts && bits and 8 == 0) root.kids("Task").firstOrNull { it.text("id") == enter }?.kids("Action").orEmpty().mapNotNull { it.text("code")?.toIntOrNull() } else emptyList()
            val back = does.any { it in TaskerCodes.putBack || it in TaskerCodes.switches && switches(it) }; val lost = does.filterNot { it in TaskerCodes.switches && switches(it) }.mapNotNull { TaskerCodes.notPutBack[it] }.distinct(); if (lost.isNotEmpty()) notes += "$name put ${lost.joinToString(" and ")} back when it ended. Add that to the task that runs after it"
            val remarks = listOfNotNull(if (offBefore) "This was switched off in Tasker." else null, p.text("pc")?.trim()?.ifEmpty { null })
            FlowDef(
                name = name, projectId = home, enabled = false, needsReview = true, trigger = TriggerNode.Group(children = leaves), enterTaskId = enterId, exitTaskId = exitId,
                cooldownSec = p.text("cldm")?.toIntOrNull() ?: p.text("cld")?.toIntOrNull()?.times(60) ?: 0, maxRuns = limit, restoreOnExit = back, inOrder = bits and 16 == 0, exitOnStart = lasts && exitId != null && bits and 32 != 0, priority = p.text("pri")?.toIntOrNull()?.coerceIn(0, 50) ?: 5, order = i, tags = if (offBefore) listOf("was off") else emptyList(), note = remarks.joinToString("\n"),
            )
        }
        val sceneTasks = root.kids("Scene").flatMap { s -> s.all().filter { it.tagName.endsWith("Task") }.map { it.textContent.trim() } }.toSet()
        val tasks = root.kids("Task").mapIndexed { i, t ->
            val id = t.text("id").orEmpty(); val own = taskIds[id]
            val name = t.text("nme")?.ifBlank { null } ?: flows.firstOrNull { it.enterTaskId == own }?.name ?: flows.firstOrNull { it.exitTaskId == own }?.let { "${it.name}, after" } ?: "Imported task ${i + 1}"
            here = local(t.kids("Action").mapNotNull { it.text("code")?.toIntOrNull() }, id in sceneTasks); val before = ArrayList(notes); notes.clear()
            val steps = steps(t, name); val mine = notes.toList(); notes.clear(); notes += before; notes += mine
            TaskDef(
                id = own ?: newId(), name = name, projectId = owner(id) { it.tasks }, order = i, steps = steps, icon = t.kids("Img").firstOrNull()?.let(::icon)?.takeIf { it in ICONS.values } ?: "bolt",
                params = (t.kids("ProfileVariable").mapNotNull(::param) + params[id].orEmpty() + shared[id].orEmpty()).distinctBy { it.name }, note = (listOfNotNull(t.text("pc")?.trim()?.ifEmpty { null }) + mine.map { it.removePrefix("$name, ").replaceFirstChar { c -> c.titlecase() } }).joinToString("\n"),
                collision = when (t.text("rty")) { "1" -> Collision.STOP_OLD; "2" -> Collision.PARALLEL; else -> Collision.SKIP_NEW },
                priority = (t.text("pri")?.toIntOrNull() ?: 5).coerceIn(0, 50), keepAwake = t.text("stayawake") == "true",
                // The original lists every task that runs in a notification, and writes this down only for one that's left out.
                showRunning = t.text("showinnot") != "false",
            )
        }
        here = emptyMap()
        /** Rows of a list and buttons in a bar could run one action each without a task. Here that takes a small one. */
        fun small(name: String, project: String, does: List<Pair<Cond?, Element>>, then: String?): String {
            here = local(does.mapNotNull { it.second.text("code")?.toIntOrNull() }, true)
            val steps = does.flatMap { (c, a) -> step(a) { n, title -> notes += "$name, $title: $n" }.map { s -> if (c == null) s else s.copy(cond = s.cond?.let { Cond.Group(GroupMode.ALL, listOf(c, it)) } ?: c) } } + listOfNotNull(then?.let { Step(type = "flow.run_task", args = mapOf("task" to it, "pass" to "true")) }); here = emptyMap()
            return TaskDef(name = name, projectId = project, order = tasks.size + extraTasks.size, steps = steps, icon = "touch", collision = Collision.PARALLEL).also { extraTasks += it }.id
        }
        val scenes = TaskerScenes(::tr, ::icon, ICONS.values, ::small, root.kids("Task").associateBy { it.text("id").orEmpty() }) { notes += it }
        val screens = root.kids("Scene").mapIndexed { i, s -> scenes.read(s, i, owner(s.text("nme").orEmpty()) { it.screens }, taskIds) }
        extras(root)
        val vars = root.kids("Variable").mapNotNull { v -> val n = v.text("n") ?: return@mapNotNull null; cleanName(n) to (v.text("v") ?: "") }.toMap()
        val checked = tasks.map { unset(it, tasks, flows) }
        lacking.forEach { n -> notes += "%$n isn't available. ${TaskerCodes.lacking[n]}" }
        return Result(homes.map { it.project } + if (needFallback || homes.isEmpty()) listOf(fallback) else emptyList(), flows, checked + extraTasks, screens, vars, missing.toMap(), notes.toList())
    }

    /** What else a file or a full backup can hold. */
    private fun extras(root: Element) {
        if (root.kids("Setting").isNotEmpty()) notes += "Tasker's own preferences are in this backup. They don't apply here, so set Flowrivo up in Settings"
        if (root.all().any { it.tagName == "Kid" }) notes += "Settings for exporting it as an app aren't carried over. Choose them again in Export as app"
        root.kids("Project").flatMap { it.kids("Share") }.forEach { s -> s.text("d")?.trim()?.ifEmpty { null }?.let { notes += "Its author wrote: ${it.take(600)}" } }
        root.all().filter { it.tagName == "ProfileVariable" && it.text("immutable") == "true" }.mapNotNull { it.text("pvn") }.distinct().ifEmpty { null }?.let { notes += "${it.joinToString()} couldn't be changed by tasks. Here they can" }
        root.kids().map { it.tagName }.filter { it !in KNOWN && it.first().isUpperCase() }.distinct().forEach { notes += "The file also has $it entries, which can't be read" }
    }

    /** Looks over the whole file first: which names clash decides how they are translated. */
    private fun survey(root: Element) {
        val text = root.textContent; eventNumbers = "evtprm" in text; used = TaskerCodes.madeByUs.filter { Regex("\\b$it\\b").containsMatchIn(text) }.toSet()
        val all = root.kids("Task").flatMap { t -> t.kids("Action").mapNotNull { TaskerCodes.outputs[it.text("code")?.toIntOrNull()] } } + root.kids("Profile").flatMap { p -> p.kids("Event").mapNotNull { TaskerCodes.eventOutputs[it.text("code")?.toIntOrNull()] } } + if (root.kids("Scene").isEmpty()) emptyList() else listOf(TaskerCodes.sceneOutputs)
        val seen = HashMap<String, MutableSet<String>>(); all.forEach { m -> m.forEach { (a, b) -> seen.getOrPut(a) { LinkedHashSet() } += b } }
        renames = seen.filterValues { it.size == 1 }.mapValues { it.value.first() }
    }
    private fun local(codes: List<Int>, scene: Boolean): Map<String, String> = (if (scene) TaskerCodes.sceneOutputs else emptyMap()) + codes.mapNotNull { TaskerCodes.outputs[it] }.fold(emptyMap()) { a, b -> a + b }

    private fun name(n: String): String {
        TaskerCodes.globals[n]?.let { return it }; if (n in TaskerCodes.lacking) lacking += n
        here[n]?.let { return it }; renames[n]?.let { return it }
        val base = n.trimEnd { it.isDigit() }; if (base.length < n.length) (here[base] ?: renames[base])?.let { return it + n.substring(base.length) }
        return n
    }
    /** Swaps variable names in any text. An escaped `\%name` is left alone. */
    internal fun tr(t: String): String = if ('%' !in t) t else REF.replace(t) { m ->
        val n = m.groupValues[2]; if (m.groupValues[1].isNotEmpty()) m.value else if (n in TaskerCodes.commaLists && m.value.length < t.trim().length) ",%$n," else "%" + name(n)
    }

    // Steps

    private fun steps(t: Element, task: String): List<Step> {
        val raw = t.kids("Action").sortedBy { it.getAttribute("sr").removePrefix("act").toIntOrNull() ?: 0 }; val out = ArrayList<Step>(); val at = IntArray(raw.size)
        raw.forEachIndexed { i, a -> at[i] = out.size; out += step(a) { n, title -> notes += "$task, step ${at[i] + 1} ($title): $n" } }
        val moved = out.map { s -> if (s.type != Blocks.GOTO || s.args["to"] != "number") s else s.args["number"]?.toIntOrNull()?.let { n -> at.getOrNull(n - 1)?.let { s.copy(args = s.args + ("number" to "${it + 1}")) } } ?: s }
        // The original closes open blocks at the end of the task by itself.
        val open = ArrayDeque<String>(); moved.filter { it.enabled }.forEach { s -> when (s.type) { Blocks.IF, Blocks.FOR -> open.addLast(s.type); Blocks.END_IF -> if (open.lastOrNull() == Blocks.IF) open.removeLast(); Blocks.END_FOR -> if (open.lastOrNull() == Blocks.FOR) open.removeLast() } }
        return moved + open.reversed().map { Step(type = if (it == Blocks.IF) Blocks.END_IF else Blocks.END_FOR) }
    }

    private fun step(a: Element, note: (String, String) -> Unit): List<Step> {
        val code = a.text("code")?.toIntOrNull() ?: -1; val cond = a.kids("ConditionList").firstOrNull()?.let(::condition)
        val label = tr(a.text("label").orEmpty()); val enabled = a.text("on") != "false"; val onError = OnError(if (a.text("se") == "false") ErrorMode.CONTINUE else ErrorMode.STOP); val raw = raw(a)
        val rule = TaskerCodes.actions[code]; val item = OldItem(code, raw, rows(a), used)
        if (rule != null) item.rule()
        val def = if (rule != null) actions.find(item.type) else actions.byCode(code)
        if (def == null) {
            if (rule == null) plugin(a, raw)?.let { p -> val d = actions.byCode(1000); if (d != null) return listOf(Step(type = d.spec.id, args = buildMap { put("plugin", p); raw[3]?.toIntOrNull()?.takeIf { it > 0 }?.let { put("timeout", "$it") } }, cond = cond, label = label, enabled = enabled, onError = onError)) }
            missing.merge("Action $code", 1, Int::plus)
            return listOf(Step(type = "import.unknown", args = raw.mapKeys { "arg${it.key}" } + ("code" to "$code"), cond = cond, label = label.ifBlank { "Tasker action $code" }, enabled = false))
        }
        val spec = def.spec; var args = if (rule != null) filled(item, spec.fields) else spec.fields.filter { it.legacy >= 0 }.mapNotNull { f -> convert(f, raw[f.legacy])?.let { f.key to it } }.toMap()
        if (code == 35) { args = args + ("test" to CondText.write(cond ?: Cond.Test("1", Op.EQ, "1"))); return listOf(Step(type = spec.id, args = args, label = label, enabled = enabled, onError = onError)) }
        if (spec.id == "code.js") args = args.mapValues { (k, v) -> if (k == "code") (renames + here).entries.fold(v) { s, (x, y) -> s.replace(Regex("(?<![\\w%])$x(?!\\w)"), y) } else v }
        item.notes.forEach { note(it, spec.title) }; spec.fields.filter { it.type == FieldType.CHOICE && it.key in args && '%' in args.getValue(it.key) }.forEach { note("${it.label} comes from a variable. It should hold one of: ${it.choices.joinToString { c -> c.label }}", spec.title) }
        fun more(l: List<Pair<String, Map<String, String>>>) = l.map { (t, m) -> Step(type = t, args = m.mapValues { tr(it.value) }, cond = cond, enabled = enabled && item.enabled) }
        return more(item.before) + Step(type = spec.id, args = args, cond = cond, label = label, enabled = enabled && item.enabled, onError = onError) + more(item.after)
    }

    private fun raw(e: Element): Map<Int, String> = e.kids().filter { it.getAttribute("sr").startsWith("arg") }.associate { (it.getAttribute("sr").drop(3).toIntOrNull() ?: -1) to tr(value(it)) }
    private fun filled(item: OldItem, fields: List<Field>): Map<String, String> {
        val copied = item.copies.mapNotNull { (k, i) -> val f = fields.firstOrNull { it.key == k } ?: return@mapNotNull null; convert(f, item.s(i))?.let { k to it } }.toMap()
        return copied + item.args.filterKeys { k -> fields.any { it.key == k } }
    }
    internal fun convert(f: Field, v: String?): String? = when {
        v == null -> null
        f.type == FieldType.CHOICE -> if ('%' in v) v else v.trim().toIntOrNull()?.let { f.choices.getOrNull(it)?.id } ?: f.choices.firstOrNull { c -> v.isNotBlank() && (c.id.equals(v.trim(), true) || c.label.equals(v.trim(), true)) }?.id
        // An on or off that comes from a variable is worked out when the step runs.
        f.type == FieldType.SWITCH -> if (v.isBlank()) null else if ('%' in v) v else truthy(v).toString()
        // An old icon we have nothing like. The form's own default is better than a name nobody knows.
        f.type == FieldType.ICON && v !in ICONS.values && v.none { it in "%/:" } -> null
        f.type == FieldType.VARIABLE -> cleanName(v.trim(',')).ifEmpty { if (f.default.isEmpty()) null else "" }
        f.type == FieldType.NUMBER || f.type == FieldType.SLIDER -> v.trim().ifEmpty { null }
        v.isEmpty() && f.default.isEmpty() -> null
        else -> v
    }

    private fun value(e: Element): String = when (e.tagName) {
        "Int" -> e.getAttribute("val").ifEmpty { e.text("var").orEmpty() }
        "App" -> e.kids().filter { it.tagName.matches(Regex("appPkg\\d*")) }.joinToString(",") { it.textContent }.ifEmpty { e.text("label").orEmpty() }
        "Img" -> icon(e)
        "Bundle" -> ""
        else -> e.textContent.orEmpty()
    }
    private fun icon(e: Element): String {
        e.text("pkg")?.let { return "app:$it" }; e.text("var")?.let { return it }
        val n = e.text("nme") ?: return e.kids().firstOrNull()?.textContent.orEmpty()
        val words = n.lowercase().split('_', '-', ' '); return ICONS.entries.firstOrNull { it.key in words }?.value ?: n
    }
    /** Buttons and menu rows: a label, and the task it ran if that was all it did. */
    private fun rows(a: Element): List<Pair<String, String>> = a.all().filter { it.tagName == "ListElementItem" }.mapNotNull { r ->
        val l = r.text("label") ?: return@mapNotNull null; val act = r.kids().firstOrNull { it.tagName.equals("Action", true) && it.text("code") != null }
        tr(l) to (if (act?.text("code") == "130") tr(raw(act)[0].orEmpty()) else "")
    }

    /** Rebuilds a plugin's saved settings in the form Plugins reads: "package/activity|label|json". */
    private fun plugin(e: Element, raw: Map<Int, String>): String? {
        val b = e.kids("Bundle").firstOrNull() ?: return null; val pkg = raw[1].orEmpty(); val cls = raw[2].orEmpty(); if ('.' !in pkg || '.' !in cls) return null
        val vals = b.kids("Vals").firstOrNull() ?: return null; val o = LinkedHashMap<String, JsonElement>(); val t = LinkedHashMap<String, JsonElement>()
        val kids = vals.kids(); val types = kids.filter { it.tagName.endsWith("-type") }.associate { it.tagName.removeSuffix("-type") to it.textContent.trim() }
        kids.filter { it.tagName in types }.forEach { k ->
            val v = k.textContent; if (v == "<null>") return@forEach
            val (kind, x) = when (types[k.tagName]) {
                "java.lang.Integer" -> "i" to JsonPrimitive(v.trim().toIntOrNull() ?: 0); "java.lang.Long" -> "l" to JsonPrimitive(v.trim().toLongOrNull() ?: 0L); "java.lang.Boolean" -> "b" to JsonPrimitive(v.trim().toBoolean())
                "java.lang.Double" -> "d" to JsonPrimitive(v.trim().toDoubleOrNull() ?: 0.0); "java.lang.Float" -> "f" to JsonPrimitive(v.trim().toDoubleOrNull() ?: 0.0)
                "[Ljava.lang.String;" -> "a" to JsonArray(strings(v).map { JsonPrimitive(tr(it)) }); "java.util.ArrayList" -> "L" to JsonArray(strings(v).map { JsonPrimitive(tr(it)) }); "java.lang.String", null -> "s" to JsonPrimitive(tr(v))
                else -> { notes += "The ${pkg.substringAfterLast('.')} plugin has a setting that Tasker never wrote out in full (${k.tagName}). Open the plugin and save it again"; return@forEach }
            }
            o[k.tagName] = x; t[k.tagName] = JsonPrimitive(kind)
        }
        val blurb = (o["com.twofortyfouram.locale.intent.extra.BLURB"] as? JsonPrimitive)?.content.orEmpty().lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().replace('|', ' ').take(80)
        return "$pkg/$cls|$blurb|${JsonObject(mapOf("v" to JsonObject(o), "t" to JsonObject(t)))}"
    }
    private fun strings(xml: String): List<String> = Regex("<(_array_[^>\\s]*?)(\\d+)>(.*?)</\\1\\2>", RegexOption.DOT_MATCHES_ALL).findAll(xml).sortedBy { it.groupValues[2].toInt() }.map { it.groupValues[3].replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&") }.toList()

    private fun param(e: Element): ParamDef? {
        val n = cleanName(e.text("pvn") ?: return null); val kind = when (e.text("pvt")) { "n" -> "number"; "b", "onoff", "yn" -> "switch"; "f", "fs", "fss" -> "file"; "d", "ds" -> "folder"; "i", "is" -> "image"; "cl" -> "color"; "ti" -> "time"; "da" -> "date"; "a", "as", "la" -> "app"; "ta" -> "task"; "scn" -> "screen"; "c", "cn", "cg" -> "contact"; "ws" -> "wifi"; "bn" -> "bluetooth"; "can" -> "calendar"; else -> "text" }
        return if (VAR_NAME.matches(n)) ParamDef(n, e.text("pvdn")?.ifBlank { null } ?: e.text("pvd")?.ifBlank { null }?.takeIf { it.length <= 40 } ?: n, kind, tr(e.text("pvv") ?: e.text("exportval") ?: ""), ask = e.text("pvci") == "true") else null
    }

    // Conditions

    private fun condition(c: Element): Cond? {
        val tests = c.kids("Condition").sortedBy { it.getAttribute("sr").drop(1).toIntOrNull() ?: 0 }.map { t ->
            val l = t.text("lhs").orEmpty(); val old = cleanName(l); val words = TaskerCodes.globalValues[old]; val r = t.text("rhs").orEmpty()
            Cond.Test(tr(l).let { if (old in TaskerCodes.commaLists && it == l.trim()) ",$it," else it }, when (t.text("op")) {
                "0" -> Op.EQ; "1" -> Op.NEQ; "2" -> Op.MATCHES; "3" -> Op.NOT_MATCHES; "4" -> Op.REGEX; "5" -> Op.NOT_REGEX
                "6" -> Op.LT; "7" -> Op.GT; "8" -> Op.EQ; "9" -> Op.NEQ; "10" -> Op.EVEN; "11" -> Op.ODD; "12" -> Op.SET; "13" -> Op.NOT_SET; else -> Op.EQ
            }, if (words == null) tr(r) else r.split('/').joinToString("/") { words[it.trim().lowercase()] ?: it })
        }
        if (tests.size <= 1) return tests.firstOrNull()
        val joins = (0 until tests.size - 1).map { c.text("bool$it") ?: "And" }
        return Joins.tree(tests, joins)
    }

    // Triggers

    private fun isEvent(n: TriggerNode) = n is TriggerNode.Leaf && (n.args["kind"] == TriggerKind.EVENT.name || n.type in setOf("time.at", "time.every") || n.id in moments)
    private val moments = HashSet<String>()
    private val given = HashMap<String, List<Output>>()

    private fun context(e: Element): TriggerNode? {
        val invert = e.text("pin") == "true"
        return when (e.tagName) {
            "Time" -> {
                fun side(p: String) = e.text("${p[0]}var")?.ifBlank { null } ?: e.text("${p}var")?.ifBlank { null } ?: e.kids().firstOrNull { it.tagName.startsWith(p) && '%' in it.textContent }?.textContent
                val from = side("from")?.let(::tr) ?: clock(e.text("fh"), e.text("fm")); val to = side("to")?.let(::tr) ?: clock(e.text("th"), e.text("tm"))
                val every = e.text("repval")?.toIntOrNull()?.takeIf { it > 0 }; val unit = e.text("rep")
                when {
                    every != null && unit != null -> TriggerNode.Leaf(type = "time.every", args = buildMap { put("every", "$every"); put("unit", if (unit == "1") "hours" else "minutes"); if (from != null || to != null) { put("from", from ?: "00:00"); put("to", to ?: "23:59") } })
                    from != null && from == to -> TriggerNode.Leaf(type = "time.at", args = mapOf("at" to from, "days" to ""))
                    else -> TriggerNode.Leaf(type = "time.between", args = mapOf("from" to (from ?: "00:00"), "to" to (to ?: "00:00")), invert = invert)
                }
            }
            "Day" -> {
                fun set(prefix: String) = e.kids().filter { it.tagName.matches(Regex("$prefix\\d+")) }.mapNotNull { it.textContent.trim().toIntOrNull() }
                val args = mapOf("days" to set("wday").map { if (it == 1) 7 else it - 1 }.sorted().joinToString(","), "dates" to set("mday").joinToString(",") { if (it > 31) "last" else "$it" }, "months" to set("mnth").map { it + 1 }.joinToString(","))
                // An empty weekday list has to be written down, because the form starts with Monday to Friday.
                TriggerNode.Leaf(type = "time.day", args = args.filter { (k, v) -> k == "days" || v.isNotEmpty() }, invert = invert)
            }
            "Loc" -> TriggerNode.Leaf(type = "place.near", args = mapOf("place" to "${e.text("lat")},${e.text("long")}", "radius" to (e.text("rad")?.toDoubleOrNull()?.toInt() ?: 100).coerceAtLeast(30).toString()) + source(e)?.let { mapOf("source" to it) }.orEmpty(), invert = invert)
            "App" -> TriggerNode.Leaf(type = "app.open", args = mapOf("app" to e.kids().filter { it.tagName.matches(Regex("pkg\\d+")) }.joinToString(",") { it.textContent }), invert = invert)
            "State", "Event" -> {
                val kind = if (e.tagName == "State") TriggerKind.STATE else TriggerKind.EVENT; val code = e.text("code")?.toIntOrNull() ?: -1; val raw = raw(e)
                val rule = (if (kind == TriggerKind.STATE) TaskerCodes.states else TaskerCodes.events)[code]
                val spec = triggers(kind, code) ?: plugin(e, raw)?.let { triggers(kind, if (kind == TriggerKind.STATE) 1000 else 10000) }
                if (spec == null) { missing.merge("${e.tagName} $code", 1, Int::plus); return TriggerNode.Leaf(type = "import.unknown", args = raw.mapKeys { "arg${it.key}" } + mapOf("code" to "$code", "kind" to kind.name)) }
                here = TaskerCodes.eventOutputs[code].orEmpty().takeIf { kind == TriggerKind.EVENT }.orEmpty(); val item = OldItem(code, raw, used = used); if (rule != null) item.rule()
                val args = LinkedHashMap(when { "plugin" in spec.fields.map { it.key } -> plugin(e, raw)?.let { mapOf("plugin" to it) }.orEmpty(); rule != null -> filled(item, spec.fields); else -> spec.fields.filter { it.legacy >= 0 }.mapNotNull { f -> convert(f, raw[f.legacy])?.let { f.key to it } }.toMap() })
                e.kids("ConditionList").firstOrNull()?.let(::condition)?.let { args["_if"] = CondText.write(it) }; here = emptyMap()
                if (eventNumbers && kind == TriggerKind.EVENT) args["_prm"] = (TaskerCodes.eventParams[code] ?: spec.outputs.map { it.name }).joinToString(",")
                item.notes.forEach { notes += "${spec.title}: $it" }
                TriggerNode.Leaf(type = spec.id, args = args, invert = invert && kind == TriggerKind.STATE).also { given[it.id] = spec.outputs; if (kind == TriggerKind.EVENT) moments += it.id }
            }
            else -> null
        }
    }

    /** A place could be found by satellite, by network or, unless somebody switched one off, by both. */
    private fun source(e: Element): String? {
        fun off(word: String) = e.kids().any { it.tagName.contains(word, true) && it.textContent.trim().lowercase() in setOf("false", "0") }
        val gps = off("gps"); val net = off("net"); return if (gps == net) null else if (net) "gps" else "network"
    }

    private fun clock(h: String?, m: String?): String? {
        if (h == null && m == null) return null
        val hh = h?.toIntOrNull() ?: 0; val mm = m?.toIntOrNull() ?: 0
        return if (hh < 0 || mm < 0) null else "%02d:%02d".format(hh, mm)
    }

    // A last look

    /** Names a task reads that nothing sets, which usually means a result is called something else here. */
    private fun unset(t: TaskDef, all: List<TaskDef>, flows: List<FlowDef>): TaskDef {
        if (all.any { x -> x.steps.any { it.args["pass"] == "true" } } || t.steps.any { it.type in setOf("code.js", "code.js_file", "code.java", "fl.plugin", "import.unknown", "flow.anchor") }) return t
        val set = hashSetOf("par1", "par2", "evtprm", "value", "element", "screen", "event", "index", "selected", "selected_index", "old_value", "focused", "key_code", "timer", "err", "errmsg", "flowname", "item", "caller", "priority", "qtime", "tasker_current_action_number", "launch_data"); set += t.params.map { it.name }
        fun add(fields: List<Field>, outs: List<Output>, args: Map<String, String>) { set += outs.map { it.name }; fields.filter { it.type == FieldType.VARIABLE }.forEach { f -> set += cleanName(args[f.key] ?: f.default).substringBefore('(') } }
        t.steps.forEach { s -> actions.find(s.type)?.spec?.let { add(it.fields, it.outputs, s.args) }; if (s.type == "var.set_many") Regex("[A-Za-z][A-Za-z0-9_]*").findAll(s.args["names"].orEmpty()).forEach { set += it.value }; if (s.type == "var.match") Regex("(?:[$#]|\\?<)([A-Za-z]+)").findAll(s.args.values.joinToString(" ")).forEach { set += it.groupValues[1] } }
        flows.filter { it.enterTaskId == t.id || it.exitTaskId == t.id }.forEach { f -> f.trigger.leaves().forEach { l -> given[l.id].orEmpty().forEach { set += it.name }; if (l.type in setOf("net.http", "sys.intent", "fl.command", "plugin.state", "plugin.event", "import.unknown")) return t } }
        val lost = t.steps.flatMap { s -> (s.args.values + CondText.show(s.cond)).flatMap { v -> REF.findAll(v).filter { it.groupValues[1].isEmpty() }.map { it.groupValues[2] } } }.filter { !isGlobalName(it) && it !in set && it.trimEnd { c -> c.isDigit() } !in set }.distinct()
        if (lost.isEmpty()) return t
        val n = "Nothing here sets ${lost.take(6).joinToString { "%$it" }}. Results may have other names in Flowrivo"; notes += "${t.name}: $n"; return t.copy(note = (t.note + "\n" + n).trim())
    }

    private fun Element.ids(tag: String) = text(tag)?.split(',')?.map { it.trim() }.orEmpty()

    companion object {
        private val KNOWN = setOf("Project", "Profile", "Task", "Scene", "Variable", "Setting")
        private val REF = Regex("(\\\\?)%([A-Za-z][A-Za-z0-9_]*)")
        /** A word in an old icon's file name, and our icon for it. */
        val ICONS = linkedMapOf("home" to "home", "work" to "work", "school" to "school", "car" to "car", "directions" to "car", "bike" to "bike", "walk" to "walk", "run" to "run", "train" to "train", "airplane" to "flight", "flight" to "flight", "bed" to "bed", "hotel" to "bed", "cafe" to "coffee", "restaurant" to "food", "cart" to "shop", "alarm" to "alarm", "timer" to "timer", "clock" to "clock", "schedule" to "clock", "event" to "calendar", "calendar" to "calendar", "map" to "map", "place" to "place", "location" to "place", "gps" to "place", "wifi" to "wifi", "bluetooth" to "bluetooth", "nfc" to "nfc", "vpn" to "vpn", "battery" to "battery", "power" to "power", "notifications" to "bell", "notification" to "bell", "bell" to "bell", "volume" to "volume", "vibration" to "vibrate", "mic" to "mic", "music" to "music", "play" to "play", "pause" to "pause", "stop" to "stop", "headset" to "headphones", "headphones" to "headphones", "speaker" to "speaker", "radio" to "radio", "movie" to "movie", "camera" to "camera", "photo" to "image", "image" to "image", "video" to "video", "flash" to "torch", "flashlight" to "torch", "game" to "game", "games" to "game", "phone" to "phone", "call" to "phone", "sms" to "sms", "message" to "sms", "email" to "mail", "mail" to "mail", "chat" to "chat", "send" to "send", "person" to "person", "people" to "group", "group" to "group", "contacts" to "contact", "brightness" to "brightness", "rotation" to "rotate", "lock" to "lock", "fingerprint" to "fingerprint", "key" to "key", "security" to "shield", "keyboard" to "keyboard", "wallpaper" to "wallpaper", "palette" to "palette", "apps" to "apps", "android" to "app", "folder" to "folder", "file" to "file", "save" to "save", "delete" to "delete", "copy" to "copy", "share" to "share", "print" to "print", "storage" to "storage", "code" to "code", "list" to "list", "star" to "star", "favorite" to "heart", "check" to "check", "close" to "close", "cancel" to "close", "add" to "add", "edit" to "edit", "search" to "search", "settings" to "settings", "info" to "info", "warning" to "warning", "help" to "help", "bug" to "bug", "lightbulb" to "light", "light" to "light", "tv" to "tv", "computer" to "computer", "laptop" to "computer", "watch" to "watch", "translate" to "translate", "cast" to "cast", "usb" to "usb", "memory" to "memory", "speed" to "speed", "history" to "history", "refresh" to "repeat", "sync" to "repeat", "cloud" to "cloud", "sunny" to "sun", "sun" to "sun", "night" to "moon", "moon" to "moon", "language" to "language", "web" to "language", "link" to "link", "download" to "download", "upload" to "upload", "screen" to "screen", "smartphone" to "screen", "visibility" to "visibility", "flag" to "flag", "extension" to "extension")
    }
}

/** Turns a flat "a And b Or+ c" list into groups. Joins marked + bind first; then And, Xor, Or. */
internal object Joins {
    fun tree(items: List<Cond>, joins: List<String>): Cond {
        var xs = items.toList(); var js = joins.map { it.trim() }
        fun fold(name: String, mode: GroupMode) {
            val nx = ArrayList<Cond>(); val nj = ArrayList<String>(); var cur = arrayListOf(xs[0])
            js.forEachIndexed { i, j -> if (j.equals(name, true)) cur.add(xs[i + 1]) else { nx += one(cur, mode); nj += j; cur = arrayListOf(xs[i + 1]) } }
            nx += one(cur, mode); xs = nx; js = nj
        }
        listOf("And+", "Xor+", "Or+", "And", "Xor", "Or").forEach { n -> fold(n, when { n.startsWith("And") -> GroupMode.ALL; n.startsWith("Xor") -> GroupMode.ONE; else -> GroupMode.ANY }) }
        return xs.singleOrNull() ?: Cond.Group(GroupMode.ALL, xs)
    }
    private fun one(l: List<Cond>, m: GroupMode) = l.singleOrNull() ?: Cond.Group(m, l.toList())
}

internal fun Element.kids(tag: String? = null): List<Element> {
    val out = ArrayList<Element>(); var n: Node? = firstChild
    while (n != null) { if (n is Element && (tag == null || n.tagName == tag)) out += n; n = n.nextSibling }
    return out
}
internal fun Element.all(): List<Element> = kids().flatMap { listOf(it) + it.all() }
internal fun Element.text(tag: String): String? = kids(tag).firstOrNull()?.textContent
