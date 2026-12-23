package com.riyadm.flowrivo.core

import org.w3c.dom.Element

/**
 * Turns old scenes into screens. Arguments are read by their position in the original's own editor, and anything that has
 * no place here ends up in the screen's note.
 */
internal class TaskerScenes(private val tr: (String) -> String, private val icon: (Element) -> String, private val iconNames: Collection<String>, private val note: (String) -> Unit) {
    private val kinds = mapOf(
        "ButtonElement" to "button", "TextElement" to "text", "EditTextElement" to "input", "ImageElement" to "image", "CheckBoxElement" to "checkbox", "SwitchElement" to "switch", "ToggleElement" to "switch", "SliderElement" to "slider", "WebElement" to "web",
        "RectElement" to "box", "OvalElement" to "box", "ListElement" to "list", "SpinnerElement" to "dropdown", "NumberPickerElement" to "stepper", "PickerElement" to "stepper", "MapElement" to "map", "SceneElement" to "map", "DoodleElement" to "image", "VideoElement" to "video",
    )
    /** What people did to an element, by the tag that names the task it ran. */
    private val linked = mapOf(
        "clickTask" to "tap", "longclickTask" to "long", "itemclickTask" to "item", "itemlongclickTask" to "item_long", "valueselectedTask" to "change", "checkchangeTask" to "change", "itemselectedTask" to "change", "textchangedTask" to "change",
        "pageloadedTask" to "loaded", "mapclickTask" to "tap", "maplongclickTask" to "long", "videoTask" to "ended", "strokeTask" to "swipe",
    )
    private val COLOR = Regex("#?[0-9A-Fa-f]{8}|#[0-9A-Fa-f]{6}")
    /** The original's input type list, as our keyboards. */
    private val KEYBOARDS = mapOf("number" to "number", "decimal" to "decimal", "phone" to "phone", "mail" to "email", "pass" to "password", "uri" to "url", "url" to "url")

    fun read(s: Element, order: Int, project: String, tasks: Map<String, String>): ScreenDef {
        val name = s.text("nme") ?: "Imported screen ${order + 1}"; val left = LinkedHashSet<String>()
        val parts = s.kids().filter { it.tagName in kinds }.sortedBy { it.getAttribute("sr").filter(Char::isDigit).toIntOrNull() ?: 0 }
        val kids = parts.map { element(it, tasks) { left += it } }
        val props = s.kids("PropertiesElement").firstOrNull(); val a = props?.let(::args).orEmpty()
        val fill = a.values.firstOrNull { COLOR.matches(it) }
        if (props != null) {
            listOf(4 to "title", 5 to "subtitle").forEach { (i, w) -> a[i]?.takeIf { it.isNotBlank() && !COLOR.matches(it) }?.let { left += "Its $w was \"$it\". Add a top bar to show it" } }
            a[7]?.takeIf { it.isNotBlank() }?.let { left += "It had tabs: $it. Add a tabs element" }
            props.kids().filter { it.tagName == "ListElementItem" }.mapNotNull { it.text("label") }.ifEmpty { null }?.let { left += "Its bar had these buttons: ${it.joinToString()}" }
            props.kids("iconclickTask").firstOrNull()?.let { left += "A tap on its home icon ran a task" }
        }
        s.kids().filter { it.tagName.endsWith("Element") && it.tagName !in kinds && it.tagName != "PropertiesElement" }.map { it.tagName.removeSuffix("Element") }.distinct().forEach { left += "It had a $it element, which there's no match for" }
        if (parts.isEmpty() && s.textContent.contains("{\"")) left += "It was made in the newer scene editor, which keeps its layout in a form that can't be read. Build it again"
        fun size(tag: String) = s.text(tag)?.toIntOrNull()?.takeIf { it > 0 }
        val root = UiNode(type = "canvas", children = kids, events = props?.let { events(it, "canvas", tasks) { t -> left += t } }.orEmpty(), props = buildMap { fill?.let { put("background", hex(it)) }; size("widthPort")?.let { put("w", "$it") }; size("heightPort")?.let { put("h", "$it"); put("x", "0"); put("y", "0"); put("units", "px") } })
        left.forEach { note("$name: $it") }
        return ScreenDef(name = name, projectId = project, root = root, order = order, note = (listOf("Imported from Tasker. Check the layout.") + left).joinToString("\n"))
    }

    /** Texts, numbers and pictures alike, by position. */
    private fun args(e: Element): Map<Int, String> = e.kids().filter { it.getAttribute("sr").startsWith("arg") }.associate { x ->
        (x.getAttribute("sr").drop(3).toIntOrNull() ?: -1) to when (x.tagName) { "Int" -> tr(x.getAttribute("val").ifEmpty { x.text("var").orEmpty() }); "Img" -> icon(x); else -> tr(x.textContent.orEmpty()) }
    }
    private fun hex(c: String) = if (c.startsWith("#")) c else "#$c"
    private fun colour(c: String?) = c?.takeIf { COLOR.matches(it) || it.startsWith("%") }?.let { if (it.startsWith("%")) it else hex(it) }

    private fun events(e: Element, kind: String, tasks: Map<String, String>, left: (String) -> Unit): Map<String, UiEvent> = buildMap {
        e.kids().filter { it.tagName.endsWith("Task") }.forEach { t ->
            val id = tasks[t.textContent.trim()] ?: return@forEach; val what = linked[t.tagName].let { if (kind == "list" && it == "tap") "item" else it }
            if (what == "swipe") { put("swipe_left", UiEvent(id)); put("swipe_right", UiEvent(id)) }
            // A slider only counted once it was let go.
            else if (what != null) put(if (kind == "slider" && what == "change") "done" else what, UiEvent(id)) else if (t.tagName != "iconclickTask") left("${label(e)} ran a task on ${WORDS[t.tagName] ?: t.tagName.removeSuffix("Task")}, which screens here don't report")
        }
    }
    private val WORDS = mapOf("linkclickTask" to "a tapped link", "focuschangeTask" to "focus", "keyTask" to "a key press")
    private fun label(e: Element) = e.kids("Str").firstOrNull { it.getAttribute("sr") == "arg0" }?.textContent?.ifBlank { null } ?: if (e.tagName == "PropertiesElement") "The screen" else e.tagName.removeSuffix("Element")

    private fun element(e: Element, tasks: Map<String, String>, left: (String) -> Unit): UiNode {
        val kind = kinds.getValue(e.tagName); val a = args(e); val me = label(e); val geom = e.text("geom")?.split(',').orEmpty(); fun n(i: Int) = a[i]?.trim()?.toDoubleOrNull()?.toInt()
        val behind = e.kids("RectElement").firstOrNull()?.let(::args)
        return UiNode(type = kind, name = a[0].orEmpty(), events = events(e, kind, tasks, left), props = buildMap {
            fun words(size: Int) { a[size]?.takeIf { (it.toIntOrNull() ?: 0) in 6..160 || it.startsWith("%") }?.let { put("size", it) }; (size + 1..size + 3).firstNotNullOfOrNull { colour(a[it]) }?.let { put("color", it) } }
            fun items(source: Int) { val r = e.all().filter { it.tagName == "ListElementItem" }.mapNotNull { it.text("label") }.map(tr); if (r.isNotEmpty()) put("items", r.joinToString("\n")) else a[source]?.takeIf { it.isNotBlank() && it.toIntOrNull() == null }?.let { put("items", "%${cleanName(it).removeSuffix("()")}()") }
                if (e.all().any { it.tagName == "ListElementItem" && it.kids().any { x -> x.tagName.equals("action", true) } }) left("Items of $me ran actions of their own. Use the task for a tapped item, which gets its text as %value") }
            when (e.tagName) {
                "ButtonElement" -> { put("text", a[1].orEmpty()); words(2) }
                "TextElement" -> { put("text", a[1].orEmpty()); words(2); if (Regex("<[a-zA-Z/][^>]*>").containsMatchIn(a[1].orEmpty())) put("html", "true") }
                "EditTextElement" -> { put("text", a[1].orEmpty()); words(2); val t = a[7].orEmpty().lowercase(); KEYBOARDS.entries.firstOrNull { it.key in t }?.let { put("keyboard", it.value) } }
                "CheckBoxElement", "SwitchElement" -> put("value", a[1]?.let { if (it.startsWith("%")) it else truthy(it).toString() } ?: "false")
                "ToggleElement" -> { put("value", a[1]?.let { if (it.startsWith("%")) it else truthy(it).toString() } ?: "false"); (a[3] ?: a[2])?.takeIf { it.isNotBlank() && it.toIntOrNull() == null }?.let { put("text", it) } }
                // Newer files have the direction in front of the range.
                "SliderElement" -> { val o = if (a[3]?.let { it.startsWith("%") || it.toIntOrNull() != null } == true) 2 else 1; put("min", a[o] ?: "0"); put("max", a[o + 1] ?: "100"); a[o + 2]?.takeIf { it.isNotBlank() && it !in iconNames }?.let { put("value", it) }; if (o == 2 && n(1) == 1) left("$me stood upright. Sliders here lie flat") }
                "NumberPickerElement", "PickerElement" -> { put("min", a[1] ?: "0"); put("max", a[2] ?: "100"); a[3]?.takeIf { it.isNotBlank() }?.let { put("value", it) } }
                "ListElement" -> { items(2); if (n(3).let { it != null && it > 0 } && a.size > 4) left("$me could keep items selected. Lists here report taps instead") }
                "SpinnerElement" -> items(2)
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
            if (behind != null) shape(behind, false)
            if (geom.size >= 4) { put("x", geom[0]); put("y", geom[1]); put("w", geom[2]); put("h", geom[3]) }
            put("units", "px"); if (e.text("visible") == "false") put("visible", "false")
        }.filterValues { it.isNotEmpty() || kind == "input" })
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
