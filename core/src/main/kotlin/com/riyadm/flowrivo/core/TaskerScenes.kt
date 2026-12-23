package com.riyadm.flowrivo.core

import org.w3c.dom.Element

/**
 * Turns old scenes into screens. Arguments are read by their position in the original's own editor, and anything that has
 * no place here ends up in the screen's note.
 */
internal class TaskerScenes(
    private val tr: (String) -> String, private val icon: (Element) -> String, private val iconNames: Collection<String>,
    /** Makes a task out of what rows and buttons did by themselves, each step with the condition it runs under, and gives its id. The last one is a task that ran as well. */
    private val small: (name: String, project: String, does: List<Pair<Cond?, Element>>, then: String?) -> String,
    /** The original's tasks by their number there. */
    private val old: Map<String, Element>,
    private val note: (String) -> Unit,
) {
    private val kinds = mapOf(
        "ButtonElement" to "button", "TextElement" to "text", "EditTextElement" to "input", "ImageElement" to "image", "CheckBoxElement" to "checkbox", "SwitchElement" to "switch", "ToggleElement" to "switch", "SliderElement" to "slider", "WebElement" to "web",
        "RectElement" to "box", "OvalElement" to "box", "ListElement" to "list", "SpinnerElement" to "dropdown", "NumberPickerElement" to "stepper", "PickerElement" to "stepper", "MapElement" to "map", "SceneElement" to "map", "DoodleElement" to "image", "VideoElement" to "video",
    )
    /** What people did to an element, by the tag that names the task it ran. */
    private val linked = mapOf(
        "clickTask" to "tap", "longclickTask" to "long", "itemclickTask" to "item", "itemlongclickTask" to "item_long", "valueselectedTask" to "change", "checkchangeTask" to "change", "itemselectedTask" to "change", "textchangedTask" to "change",
        "pageloadedTask" to "loaded", "mapclickTask" to "tap", "maplongclickTask" to "long", "videoTask" to "ended", "strokeTask" to "swipe", "linkclickTask" to "link", "focuschangeTask" to "focus", "keyTask" to "key",
    )
    private var home = ""; private var scene = ""
    private val COLOR = Regex("#?[0-9A-Fa-f]{8}|#[0-9A-Fa-f]{6}")
    /** The original's input type list, as our keyboards. */
    private val KEYBOARDS = mapOf("number" to "number", "decimal" to "decimal", "phone" to "phone", "mail" to "email", "pass" to "password", "uri" to "url", "url" to "url")

    fun read(s: Element, order: Int, project: String, tasks: Map<String, String>): ScreenDef {
        val name = s.text("nme") ?: "Imported screen ${order + 1}"; val left = LinkedHashSet<String>(); home = project; scene = name
        val kids = parts(s).map { element(it, tasks) { left += it } }
        val props = s.kids("PropertiesElement").firstOrNull(); val a = props?.let(::args).orEmpty()
        val fill = a.values.firstOrNull { COLOR.matches(it) }
        s.kids().filter { it.tagName.endsWith("Element") && it.tagName !in kinds && it.tagName != "PropertiesElement" }.map { it.tagName.removeSuffix("Element") }.distinct().forEach { left += "It had a $it element, which there's no match for" }
        if (kids.isEmpty() && s.textContent.contains("{\"")) left += "It was made in the newer scene editor, which keeps its layout in a form that can't be read. Build it again"
        val w = s.size("widthPort"); val h = s.size("heightPort")
        val bars = props?.let { bars(it, a, name, tasks) { t -> left += t } }.orEmpty()
        val canvas = UiNode(type = "canvas", children = kids, props = buildMap { w?.let { put("w", "$it") }; h?.let { put("h", "$it"); put("x", "0"); put("y", "0"); put("units", "px") } })
        // Bars belong above everything else, so the elements move into a canvas below them.
        var root = if (bars.isEmpty()) canvas else UiNode(type = "column", children = bars + canvas, props = buildMap { put("gap", "0"); if (w != null) { put("w", "$w"); put("x", "0"); put("y", "0"); put("units", "px") } })
        fill?.let { root = root.copy(props = root.props + ("background" to hex(it))) }
        props?.let { p -> val (ev, lock) = keys(p, tasks); root = root.copy(events = events(p, "canvas", tasks) { t -> left += t } + ev, props = if (lock) root.props + ("lockBack" to "true") else root.props) }
        left.forEach { note("$name: $it") }
        return ScreenDef(name = name, projectId = project, root = root, order = order, note = (listOf("Imported from Tasker. Check the layout.") + left).joinToString("\n"))
    }
    private fun Element.size(tag: String) = text(tag)?.toIntOrNull()?.takeIf { it > 0 }
    private fun number(e: Element) = e.getAttribute("sr").filter(Char::isDigit).toIntOrNull() ?: 0
    /** The elements that belong to a scene, lowest layer first. */
    private fun parts(s: Element) = s.kids().filter { it.tagName in kinds }.sortedBy(::number)
    /** One bit of an element's flags says whether it's on show. */
    private fun shown(e: Element) = e.text("visible") != "false" && e.text("flags")?.trim()?.toIntOrNull()?.let { it and 4 != 0 } != false

    /** The bar at the top with its buttons, and the tabs below it. They only ever showed on full pages. */
    private fun bars(p: Element, a: Map<Int, String>, name: String, tasks: Map<String, String>, left: (String) -> Unit): List<UiNode> {
        fun word(i: Int) = a[i]?.trim()?.takeIf { it.isNotEmpty() && !COLOR.matches(it) }
        val items = p.kids("ListElementItem").sortedBy(::number); val tabs = word(7)?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(); val pic = word(6); val house = tasks[p.text("iconclickTask")?.trim()]
        val title = word(4); if (items.isEmpty() && tabs.isEmpty() && pic == null && house == null && word(5) == null && (a[3]?.toIntOrNull() ?: 0) == 0) { if (title != null && title != name) left("Its title was \"$title\". Add a title bar to show it"); return emptyList() }
        val run = items.map { i -> i.kids().firstOrNull { it.tagName.equals("Action", true) } }
        fun task(i: Int) = run[i]?.let { small("$name: ${items[i].text("label").orEmpty().ifBlank { "button ${i + 1}" }}", home, listOf(null to it), null) }
        val pics = items.map(::pic); val (plain, drawn) = items.indices.partition { pics[it].isEmpty() }
        val buttons = drawn.map { i -> UiNode(type = "iconbutton", props = mapOf("icon" to pics[i], "text" to tr(items[i].text("label").orEmpty())).filterValues { it.isNotEmpty() }, events = task(i)?.let { mapOf("tap" to UiEvent(it)) }.orEmpty()) }
        // Entries without a picture sat behind the three dots.
        val more = if (plain.isEmpty()) null else UiNode(type = "menu", props = mapOf("items" to rows(plain.map { tr(items[it].text("label").orEmpty()) })), events = plain.withIndex().mapNotNull { (n, i) -> run[i]?.let { row(n + 1) to it } }.ifEmpty { null }?.let { mapOf("item" to UiEvent(small("$name: menu", home, it, null))) }.orEmpty())
        val bar = UiNode(type = "topbar", children = buttons + listOfNotNull(more), events = house?.let { mapOf("back" to UiEvent(it)) }.orEmpty(), props = buildMap { put("text", title ?: name); word(5)?.let { put("sub", it) }; pic?.let { put("icon", it) }; put("back", "${pic != null || house != null}") })
        if (tabs.isEmpty()) return listOf(bar)
        val tap = tasks[p.kids().firstOrNull { it.tagName.startsWith("tab") && it.tagName.endsWith("Task") }?.textContent?.trim()]
        return listOf(bar, UiNode(type = "tabs", name = "tabs", props = mapOf("items" to rows(tabs), "value" to tabs[0]), events = tap?.let { mapOf("change" to UiEvent(it)) }.orEmpty()))
    }
    private fun row(n: Int) = Cond.Test("%index", Op.EQ, "$n")
    private fun rows(l: List<String>) = l.joinToString("\n").let { if (l.size == 1 && ',' in it) kotlinx.serialization.json.JsonArray(l.map { x -> kotlinx.serialization.json.JsonPrimitive(x) }).toString() else it }
    /** The icon of a row or a button. One we have nothing like is left out. */
    private fun pic(e: Element) = e.kids("Img").firstOrNull()?.let(icon).orEmpty().takeIf { p -> p in iconNames || p.any { it in "/:%" } }.orEmpty()

    /** Which key ran the scene's task. Back is an event of its own here. True as well when Back alone mustn't close the screen. */
    private fun keys(p: Element, tasks: Map<String, String>): Pair<Map<String, UiEvent>, Boolean> {
        val old = p.text("keyTask")?.trim() ?: return emptyMap<String, UiEvent>() to false; val id = tasks[old] ?: return emptyMap<String, UiEvent>() to false; val (only, stop) = filter(p)
        // The task takes the screen away itself, and finds nothing to close if Back was quicker.
        val hold = stop || this.old[old]?.kids("Action").orEmpty().any { x -> x.text("code") in setOf("48", "49") && x.kids("Str").firstOrNull { it.getAttribute("sr") == "arg0" }?.textContent == scene }
        val which = only.split('/').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        return if (which.isNotEmpty() && which.all { it == "back" || it == "4" }) mapOf("back" to UiEvent(id)) to hold else mapOf("key" to UiEvent(id, only = which.joinToString("/"), hold = hold)) to false
    }
    /** What a key or a link had to be, and whether the event ended there. */
    private fun filter(e: Element): Pair<String, Boolean> { val f = e.kids("LinkClickFilter").firstOrNull(); return tr(f?.text("urlMatch").orEmpty().trim()) to (f?.kids().orEmpty().any { "stop" in it.tagName.lowercase() && truthy(it.textContent) }) }

    /** Texts, numbers and pictures alike, by position. */
    private fun args(e: Element): Map<Int, String> = e.kids().filter { it.getAttribute("sr").startsWith("arg") }.associate { x ->
        (x.getAttribute("sr").drop(3).toIntOrNull() ?: -1) to when (x.tagName) { "Int" -> tr(x.getAttribute("val").ifEmpty { x.text("var").orEmpty() }); "Img" -> icon(x); else -> tr(x.textContent.orEmpty()) }
    }
    private fun hex(c: String) = if (c.startsWith("#")) c else "#$c"
    private fun colour(c: String?) = c?.takeIf { COLOR.matches(it) || it.startsWith("%") }?.let { if (it.startsWith("%")) it else hex(it) }

    private fun events(e: Element, kind: String, tasks: Map<String, String>, left: (String) -> Unit): Map<String, UiEvent> = buildMap {
        e.kids().filter { it.tagName.endsWith("Task") }.forEach { t ->
            val id = tasks[t.textContent.trim()] ?: return@forEach; val what = linked[t.tagName].let { if (kind == "list" && it == "tap") "item" else it }
            if (what == "swipe") { val way = e.kids("StrokeFilter").firstOrNull()?.text("dir")?.trim()?.lowercase().orEmpty(); if (way != "right") put("swipe_left", UiEvent(id)); if (way != "left") put("swipe_right", UiEvent(id)); if (way.isNotEmpty() && way != "left" && way != "right") left("${label(e)} ran a task on a stroke going $way. Here swipes go left or right") }
            else if (what == "key") return@forEach
            else if (what == "link") filter(e).let { (only, stop) -> put("link", UiEvent(id, only = only, hold = stop)) }
            else if (what == "focus") { put("focus", UiEvent(id)); put("blur", UiEvent(id)) }
            // A slider only counted once it was let go.
            else if (what != null) put(if (kind == "slider" && what == "change") "done" else what, UiEvent(id)) else if (t.tagName != "iconclickTask" && !t.tagName.startsWith("tab")) left("${label(e)} ran a task on ${t.tagName.removeSuffix("Task")}, which screens here don't report")
        }
    }
    private fun label(e: Element) = e.kids("Str").firstOrNull { it.getAttribute("sr") == "arg0" }?.textContent?.ifBlank { null } ?: if (e.tagName == "PropertiesElement") "The screen" else e.tagName.removeSuffix("Element")

    private fun element(e: Element, tasks: Map<String, String>, left: (String) -> Unit): UiNode {
        val kind = kinds.getValue(e.tagName); val a = args(e); val me = label(e); val geom = e.text("geom")?.split(',').orEmpty(); fun n(i: Int) = a[i]?.trim()?.toDoubleOrNull()?.toInt()
        val behind = e.kids("RectElement").firstOrNull()?.let(::args)
        val items = e.kids("ListElementItem").sortedBy(::number); val look = e.kids("Scene").firstOrNull()?.let { s -> s.kids("Scene").firstOrNull() ?: s }
        val does = items.mapIndexedNotNull { i, x -> x.kids().firstOrNull { it.tagName.equals("Action", true) }?.let { row(i + 1) to it } }
        val on = events(e, kind, tasks, left).let { m -> val what = if (kind == "list") "item" else "change"; if (does.isEmpty()) m else m + (what to UiEvent(small("$scene: $me", home, does, m[what]?.taskId))) }
        return UiNode(type = kind, name = a[0].orEmpty(), events = on, children = if (kind == "list" && look != null) layout(look, tasks, left) else emptyList(), props = buildMap {
            fun words(size: Int) { a[size]?.takeIf { (it.toIntOrNull() ?: 0) in 6..160 || it.startsWith("%") }?.let { put("size", it) }; (size + 1..size + 3).firstNotNullOfOrNull { colour(a[it]) }?.let { put("color", it) } }
            fun items(source: Int) {
                // Rows typed in by hand stay in the file after switching to a variable, so what the first setting says comes first.
                val r = items.map { tr(it.text("label").orEmpty()) }; val v = a[source]?.takeIf { it.isNotBlank() && it.toIntOrNull() == null && !COLOR.matches(it) }
                if (v != null && (r.isEmpty() || n(1) == 1)) put("items", "%${cleanName(v).removeSuffix("()")}()") else if (r.isNotEmpty()) { put("items", rows(r)); val p = items.map(::pic); if (p.any { it.isNotEmpty() }) put("icons", p.joinToString("\n")) }
            }
            when (e.tagName) {
                "ButtonElement" -> { put("text", a[1].orEmpty()); words(2) }
                "TextElement" -> { put("text", a[1].orEmpty()); words(2); if (Regex("<[a-zA-Z/][^>]*>").containsMatchIn(a[1].orEmpty())) put("html", "true") }
                "EditTextElement" -> { put("text", a[1].orEmpty()); words(2); val t = a[7].orEmpty().lowercase(); KEYBOARDS.entries.firstOrNull { it.key in t }?.let { put("keyboard", it.value) } }
                "CheckBoxElement", "SwitchElement" -> put("value", a[1]?.let { if (it.startsWith("%")) it else truthy(it).toString() } ?: "false")
                "ToggleElement" -> { put("value", a[1]?.let { if (it.startsWith("%")) it else truthy(it).toString() } ?: "false"); (a[3] ?: a[2])?.takeIf { it.isNotBlank() && it.toIntOrNull() == null }?.let { put("text", it) } }
                // Newer files have the direction in front of the range.
                "SliderElement" -> { val o = if (a[3]?.let { it.startsWith("%") || it.toIntOrNull() != null } == true) 2 else 1; put("min", a[o] ?: "0"); put("max", a[o + 1] ?: "100"); a[o + 2]?.takeIf { it.isNotBlank() && it !in iconNames }?.let { put("value", it) }; if (o == 2 && n(1) == 1) left("$me stood upright. Sliders here lie flat") }
                "NumberPickerElement", "PickerElement" -> { put("min", a[1] ?: "0"); put("max", a[2] ?: "100"); a[3]?.takeIf { it.isNotBlank() }?.let { put("value", it) } }
                "ListElement" -> {
                    items(2); if (look != null || a.size > 4) { when (n(3)) { 1 -> put("select", "one"); 2 -> put("select", "many") }; rows(items.filter { truthy(it.text("sel").orEmpty()) }.map { tr(it.text("label").orEmpty()) }).let { if (it.isNotEmpty() && (n(3) ?: 0) > 0) put("value", it) } }
                    // The same picture in every row, unless a row brings its own.
                    look?.let(::parts)?.firstOrNull { shown(it) && it.tagName == "ImageElement" && args(it)[0] == "Icon" }?.let { pic(it) }?.ifEmpty { null }?.let { put("icon", it) }
                    val room = geom.getOrNull(2)?.toIntOrNull() ?: 0; look?.size("widthPort")?.let { w -> if (w * 2 <= room) put("columns", "${(room / w).coerceAtMost(12)}") }
                }
                "SpinnerElement" -> {
                    items(2); items.firstOrNull { truthy(it.text("sel").orEmpty()) }?.let { put("value", tr(it.text("label").orEmpty())) }
                    val show = look?.let(::parts).orEmpty().filter(::shown); show.firstOrNull { args(it)[0] == "Label" }?.let(::args)?.let { l -> l[2]?.takeIf { (it.toIntOrNull() ?: 0) in 6..160 }?.let { put("size", it) }; (3..5).firstNotNullOfOrNull { colour(l[it]) }?.let { put("color", it) } }
                    if (show.any { args(it)[0] !in setOf("Label", "Icon") }) left("$me had rows laid out in its own way. A drop-down here shows an icon and the text")
                }
                "WebElement" -> {
                    // The source came first in the oldest files, before there were ways to choose between.
                    val at = if (a[1]?.toIntOrNull() != null && 2 in a) 2 else 1; val src = a[at].orEmpty(); val how = if (at == 2) n(1) ?: 0 else if (src.trimStart().startsWith("<")) 2 else 0
                    when { how == 2 || src.trimStart().startsWith("<") -> { put("html", src); if (calls(src)) { put("actions", "true"); left("$me runs actions from its HTML. Look through it before you use the screen") } }
                        how == 1 -> { put("html", "%page"); left("$me showed the file $src. Read that file into %page in the task that opens the screen") }
                        src.isNotBlank() -> put("url", src) }
                }
                "ImageElement" -> { a[1]?.takeIf { it.isNotBlank() }?.let { put("image", it) }; n(2)?.takeIf { it in 0..254 }?.let { put("alpha", "${it * 100 / 255}") } }
                "DoodleElement" -> { a[1]?.takeIf { "/" in it }?.let { put("image", it) }; left("$me was a drawing, which isn't part of the export. Save it as a picture and choose it here") }
                "MapElement", "SceneElement" -> { a[1]?.let { put("value", it) }; n(2)?.takeIf { it in 1..21 }?.let { put("zoom", "$it") } }
                "VideoElement" -> { a[1]?.let { put("url", it) }; if (truthy(a[2].orEmpty())) put("auto", "true"); if (truthy(a[3].orEmpty())) put("loop", "true") }
                "RectElement", "OvalElement" -> shape(a, e.tagName == "OvalElement")
            }
            e.kids("Img").firstOrNull()?.let(icon)?.takeIf { it.isNotEmpty() && (kind != "button" || it in iconNames || it.any { c -> c in "/:%" }) }?.let { put(if (kind == "button") "icon" else "image", it) }
            if (kind == "image") e.kids("Img").firstOrNull()?.text("tint")?.trim()?.toLongOrNull()?.let { put("tint", "#%08X".format(it and 0xFFFFFFFFL)) }
            if (behind != null) shape(behind, false)
            if (geom.size >= 4) { put("x", geom[0]); put("y", geom[1]); put("w", geom[2]); put("h", geom[3]) }
            put("units", "px"); if (!shown(e)) put("visible", "false")
        }.filterValues { it.isNotEmpty() || kind == "input" })
    }
    /** How one row of a list looked: a small scene, in which three names stand for the row's icon, its text and its number. */
    private fun layout(s: Element, tasks: Map<String, String>, left: (String) -> Unit): List<UiNode> {
        val all = parts(s).filter(::shown); if (all.isEmpty()) return emptyList()
        val kids = all.map { x -> element(x, tasks, left).let { n -> when (n.name) {
            "Label" -> n.copy(props = n.props - "html" + ("text" to "%item") + ("valign" to "center")); "Index" -> n.copy(props = n.props + ("text" to "%index.") + ("valign" to "center"))
            "Icon" -> n.copy(props = n.props + ("image" to "%icon")); else -> n } } }
        val fill = s.kids("PropertiesElement").firstOrNull()?.let(::args)?.values?.firstOrNull { COLOR.matches(it) }?.let(::hex)?.takeIf { !it.startsWith("#00") || it.length != 9 }
        return listOf(UiNode(type = "canvas", children = kids, props = buildMap { put("x", "0"); put("y", "0"); s.size("widthPort")?.let { put("w", "$it") }; s.size("heightPort")?.let { put("h", "$it") }; put("units", "px"); fill?.let { put("background", it) } }))
    }
    /** Fill, second colour, border and corners. */
    private fun MutableMap<String, String>.shape(a: Map<Int, String>, oval: Boolean) {
        val c = (1..5).mapNotNull { i -> colour(a[i])?.let { i to it } }; val shaded = (a[1]?.toIntOrNull() ?: if (c.any { it.first == 1 }) 1 else 0) > 0
        c.filter { it.first < 4 }.map { it.second }.distinct().take(if (shaded) 2 else 1).ifEmpty { null }?.let { put("background", it.joinToString(",")) }
        val w = a[4]?.toIntOrNull() ?: 0; if (w > 0) c.lastOrNull { it.first == 5 }?.let { put("border", "$w,${it.second}") }
        if (oval) put("corner", "1000") else a[6]?.toIntOrNull()?.takeIf { it > 0 }?.let { put("corner", "$it") }
    }
    /** Whether a page calls any of the functions that run actions. */
    private fun calls(html: String): Boolean = Regex("\\b(?:tk\\.)?([a-zA-Z0-9]+)\\s*\\(").findAll(html).any { it.groupValues[1] in FUNCTIONS }
    private val FUNCTIONS by lazy { ScriptLibrary.names.toSet() - setOf("call", "button", "type", "wait", "exit", "zip", "lock", "settings") + "tk" }
}
