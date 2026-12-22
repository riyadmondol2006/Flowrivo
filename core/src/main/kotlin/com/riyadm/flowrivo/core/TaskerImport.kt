package com.riyadm.flowrivo.core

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
) {
    data class Result(
        val projects: List<Project>, val flows: List<FlowDef>, val tasks: List<TaskDef>, val screens: List<ScreenDef>,
        val variables: Map<String, String>, val unsupported: Map<String, Int>,
    ) {
        val needs: Int get() = unsupported.values.sum()
    }

    private val missing = LinkedHashMap<String, Int>()

    fun read(input: InputStream): Result {
        val f = DocumentBuilderFactory.newInstance().apply {
            // Shared files are untrusted: no external entities, no DTDs.
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            isExpandEntityReferences = false
        }
        val root = f.newDocumentBuilder().parse(input).documentElement
        if (root.tagName != "TaskerData") throw StepFailure("This isn't a Tasker export")
        val projects = root.kids("Project").mapIndexed { i, p -> Triple(Project(name = p.text("name") ?: "Imported", order = i + 1), p.ids("pids"), p.ids("tids")) }
        val taskIds = root.kids("Task").associate { (it.text("id") ?: "") to newId() }
        val sceneNames = root.kids("Scene").mapNotNull { it.text("nme") }
        val fallback = Project(name = "Imported", order = 99)
        val names = HashMap<String, String>()
        root.kids("Task").forEach { t -> names[t.text("id").orEmpty()] = t.text("nme").orEmpty() }
        var needFallback = false
        fun owner(id: String, pick: (Triple<Project, List<String>, List<String>>) -> List<String>) =
            projects.firstOrNull { id in pick(it) }?.first?.id ?: fallback.id.also { needFallback = true }

        val flows = root.kids("Profile").mapIndexed { i, p ->
            val id = p.text("id").orEmpty()
            val leaves = p.kids().mapNotNull(::context)
            val enter = p.text("mid0"); val exit = p.text("mid1")
            FlowDef(
                name = p.text("nme") ?: names[enter]?.ifBlank { null } ?: "Imported flow ${i + 1}",
                projectId = owner(id) { it.second }, enabled = false, needsReview = true,
                trigger = TriggerNode.Group(children = leaves), enterTaskId = taskIds[enter], exitTaskId = taskIds[exit],
                cooldownSec = p.text("cldm")?.toIntOrNull() ?: 0, order = i,
            )
        }
        val tasks = root.kids("Task").mapIndexed { i, t ->
            val id = t.text("id").orEmpty()
            val name = t.text("nme") ?: flows.firstOrNull { it.enterTaskId == taskIds[id] }?.let { it.name } ?: flows.firstOrNull { it.exitTaskId == taskIds[id] }?.let { "${it.name}, after" } ?: "Imported task ${i + 1}"
            TaskDef(
                id = taskIds[id] ?: newId(), name = name, projectId = owner(id) { it.third }, order = i,
                collision = when (t.text("rty")) { "1" -> Collision.STOP_OLD; "2" -> Collision.PARALLEL; else -> Collision.SKIP_NEW },
                priority = ((t.text("pri")?.toIntOrNull() ?: 5)).coerceIn(0, 50), keepAwake = t.text("stayawake") == "true",
                steps = t.kids("Action").sortedBy { it.getAttribute("sr").removePrefix("act").toIntOrNull() ?: 0 }.map(::step),
            )
        }
        val screens = root.kids("Scene").mapIndexed { i, s -> scene(s, i, projects.firstOrNull()?.first?.id ?: fallback.id.also { needFallback = true }) }
        val vars = root.kids("Variable").mapNotNull { v -> val n = v.text("n") ?: return@mapNotNull null; cleanName(n) to (v.text("v") ?: "") }.toMap()
        return Result(projects.map { it.first } + if (needFallback || projects.isEmpty()) listOf(fallback) else emptyList(), flows, tasks, screens.filter { it.name in sceneNames || it.name.isNotBlank() }, vars, missing.toMap())
    }

    private fun step(a: Element): Step {
        val code = a.text("code")?.toIntOrNull() ?: -1
        val cond = a.kids("ConditionList").firstOrNull()?.let(::condition)
        val def = actions.byCode(code)
        val label = a.text("label").orEmpty()
        val enabled = a.text("on") != "false"
        val keepGoing = a.text("se") == "false"
        if (def == null) {
            missing.merge("Action $code", 1, Int::plus)
            val raw = a.kids().filter { it.getAttribute("sr").startsWith("arg") }.associate { it.getAttribute("sr") to value(it) }
            return Step(type = "import.unknown", args = raw + ("code" to "$code"), cond = cond, label = label.ifBlank { "Tasker action $code" }, enabled = false)
        }
        val args = args(a, def.spec.fields)
        return Step(type = def.spec.id, args = args, cond = cond, label = label, enabled = enabled, onError = OnError(if (keepGoing) ErrorMode.CONTINUE else ErrorMode.STOP))
    }

    private fun args(el: Element, fields: List<Field>): Map<String, String> {
        val raw = el.kids().filter { it.getAttribute("sr").startsWith("arg") }.associate { (it.getAttribute("sr").drop(3).toIntOrNull() ?: -1) to value(it) }
        return fields.filter { it.legacy >= 0 }.mapNotNull { f ->
            val v = raw[f.legacy] ?: return@mapNotNull null
            val out = when (f.type) {
                FieldType.CHOICE -> v.toIntOrNull()?.let { f.choices.getOrNull(it)?.id } ?: f.choices.firstOrNull { c -> c.id.equals(v, true) || c.label.equals(v, true) }?.id ?: v
                FieldType.SWITCH -> truthy(v).toString()
                FieldType.VARIABLE -> cleanName(v)
                else -> v
            }
            if (out.isEmpty() && f.default.isEmpty()) null else f.key to out
        }.toMap()
    }

    private fun value(e: Element): String = when (e.tagName) {
        "Int" -> e.getAttribute("val").ifEmpty { e.text("var").orEmpty() }
        "App" -> e.text("appPkg") ?: e.text("label").orEmpty()
        "Img" -> e.text("nme") ?: e.text("var").orEmpty()
        else -> e.textContent.orEmpty()
    }

    private fun condition(c: Element): Cond? {
        val tests = c.kids("Condition").sortedBy { it.getAttribute("sr").drop(1).toIntOrNull() ?: 0 }.map { t ->
            Cond.Test(t.text("lhs").orEmpty(), when (t.text("op")) {
                "0" -> Op.EQ; "1" -> Op.NEQ; "2" -> Op.MATCHES; "3" -> Op.NOT_MATCHES; "4" -> Op.REGEX; "5" -> Op.NOT_REGEX
                "6" -> Op.LT; "7" -> Op.GT; "8" -> Op.EQ; "9" -> Op.NEQ; "10" -> Op.EVEN; "11" -> Op.ODD; "12" -> Op.SET; "13" -> Op.NOT_SET; else -> Op.EQ
            }, t.text("rhs").orEmpty())
        }
        if (tests.size <= 1) return tests.firstOrNull()
        val joins = (0 until tests.size - 1).map { c.text("bool$it") ?: "And" }
        return Joins.tree(tests, joins)
    }

    private fun context(e: Element): TriggerNode? {
        val invert = e.text("pin") == "true"
        return when (e.tagName) {
            "Time" -> {
                val from = clock(e.text("fh"), e.text("fm")); val to = clock(e.text("th"), e.text("tm"))
                val every = e.text("repval")?.toIntOrNull(); val unit = e.text("rep")
                when {
                    every != null && unit != null -> TriggerNode.Leaf(type = "time.every", args = buildMap { put("every", "$every"); put("unit", if (unit == "1") "hours" else "minutes"); from?.let { put("from", it) }; to?.let { put("to", it) } })
                    from != null && from == to -> TriggerNode.Leaf(type = "time.at", args = mapOf("at" to from))
                    else -> TriggerNode.Leaf(type = "time.between", args = mapOf("from" to (from ?: "00:00"), "to" to (to ?: "23:59")), invert = invert)
                }
            }
            "Day" -> {
                fun set(prefix: String) = e.kids().filter { it.tagName.matches(Regex("$prefix\\d+")) }.mapNotNull { it.textContent.toIntOrNull() }
                val args = buildMap {
                    set("wday").ifEmpty { null }?.let { l -> put("days", l.map { if (it == 1) 7 else it - 1 }.sorted().joinToString(",")) }
                    set("mday").ifEmpty { null }?.let { put("dates", it.joinToString(",")) }
                    set("mnth").ifEmpty { null }?.let { l -> put("months", l.map { it + 1 }.joinToString(",")) }
                }
                TriggerNode.Leaf(type = "time.day", args = args, invert = invert)
            }
            "Loc" -> TriggerNode.Leaf(type = "place.near", args = mapOf("place" to "${e.text("lat")},${e.text("long")}", "radius" to (e.text("rad")?.toDoubleOrNull()?.toInt() ?: 100).toString()), invert = invert)
            "App" -> TriggerNode.Leaf(type = "app.open", args = mapOf("app" to e.kids().filter { it.tagName.matches(Regex("pkg\\d+")) }.joinToString(",") { it.textContent }), invert = invert)
            "State", "Event" -> {
                val kind = if (e.tagName == "State") TriggerKind.STATE else TriggerKind.EVENT
                val code = e.text("code")?.toIntOrNull() ?: -1
                val spec = triggers(kind, code)
                if (spec == null) { missing.merge("${e.tagName} $code", 1, Int::plus); TriggerNode.Leaf(type = "import.unknown", args = mapOf("code" to "$code", "kind" to kind.name)) }
                else TriggerNode.Leaf(type = spec.id, args = args(e, spec.fields), invert = invert && kind == TriggerKind.STATE)
            }
            else -> null
        }
    }

    private fun clock(h: String?, m: String?): String? {
        if (h == null && m == null) return null
        val hh = h?.toIntOrNull() ?: 0; val mm = m?.toIntOrNull() ?: 0
        return if (hh < 0 || mm < 0) null else "%02d:%02d".format(hh, mm)
    }

    private val elements = mapOf("ButtonElement" to "button", "TextElement" to "text", "EditTextElement" to "input", "ImageElement" to "image", "CheckBoxElement" to "checkbox", "SwitchElement" to "switch", "SliderElement" to "slider",
        "ToggleElement" to "switch", "WebElement" to "web", "RectElement" to "box", "OvalElement" to "box", "ListElement" to "list", "SpinnerElement" to "dropdown", "NumberPickerElement" to "stepper", "MapElement" to "map", "DoodleElement" to "image", "VideoElement" to "video")

    private fun scene(s: Element, i: Int, project: String): ScreenDef {
        val kids = s.kids().filter { it.tagName in elements }.map { e ->
            val strs = e.kids("Str").associate { it.getAttribute("sr") to it.textContent }
            val geom = e.text("geom")?.split(',').orEmpty()
            UiNode(type = elements.getValue(e.tagName), name = strs["arg0"].orEmpty(), props = buildMap {
                strs["arg1"]?.takeIf { it.isNotEmpty() }?.let { put("text", it) }
                if (geom.size >= 4) { put("x", geom[0]); put("y", geom[1]); put("w", geom[2]); put("h", geom[3]) }
                put("units", "px")
            })
        }
        return ScreenDef(name = s.text("nme") ?: "Imported screen ${i + 1}", projectId = project, root = UiNode(type = "canvas", children = kids), note = "Imported from Tasker. Check the layout.", order = i)
    }

    private fun Element.kids(tag: String? = null): List<Element> {
        val out = ArrayList<Element>(); var n: Node? = firstChild
        while (n != null) { if (n is Element && (tag == null || n.tagName == tag)) out += n; n = n.nextSibling }
        return out
    }
    private fun Element.text(tag: String): String? = kids(tag).firstOrNull()?.textContent
    private fun Element.ids(tag: String) = text(tag)?.split(',')?.map { it.trim() }.orEmpty()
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
