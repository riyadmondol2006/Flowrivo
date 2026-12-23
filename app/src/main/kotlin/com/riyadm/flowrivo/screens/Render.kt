package com.riyadm.flowrivo.screens

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.core.net.toUri
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.system.Files
import com.riyadm.flowrivo.system.Places
import com.riyadm.flowrivo.ui.IconArt
import com.riyadm.flowrivo.ui.widgets.OsmMap

/** Element kinds the designer offers, with the properties each one understands. */
object Elements {
    data class Kind(val id: String, val label: String, val icon: String, val group: String, val props: List<Field>, val events: List<String> = emptyList(), val container: Boolean = false, val start: Map<String, String> = emptyMap()) {
        /** A new one, filled in with everything its form says from the start. */
        fun fresh() = UiNode(type = id, props = props.filter { it.default.isNotEmpty() && it.default != "false" }.associate { it.key to it.default } + start)
    }
    private fun f(b: Fields.() -> Unit) = formOf(b).first
    private val size = f { text("width", "Width", hint = "fill, 120 or 50%"); text("height", "Height", hint = "fill or 120"); text("flex", "Share of free space", hint = "1", advanced = true) }
    val style = f { color("background", "Background"); text("padding", "Inner space", hint = "16 or 16,8"); text("margin", "Outer space", hint = "8", advanced = true); text("corner", "Corner radius", hint = "16", advanced = true); text("border", "Border", hint = "1,#808080", advanced = true); text("visible", "Show when", hint = "%Mode = home", advanced = true); text("alpha", "Opacity", hint = "0 to 100", advanced = true); text("rotate", "Rotation", hint = "45", advanced = true); text("scale", "Scale", hint = "1.2", advanced = true); text("shadow", "Shadow", hint = "6", advanced = true); text("x", "From left", hint = "In a canvas", advanced = true); text("y", "From top", advanced = true); text("w", "Canvas width", advanced = true); text("h", "Canvas height", advanced = true); text("z", "Layer", advanced = true) }
    private val type = f { text("size", "Text size", hint = "16"); choice("weight", "Weight", "" to "Normal", "medium" to "Medium", "bold" to "Bold"); color("color", "Text colour"); choice("align", "Align", "" to "Start", "center" to "Centre", "end" to "End") }
    private val lay = f { text("gap", "Space between", "8"); choice("arrange", "Along", "" to "Start", "center" to "Centre", "end" to "End", "between" to "Spread out", "around" to "Even space"); choice("cross", "Across", "" to "Start", "center" to "Centre", "end" to "End"); switch("scroll", "Scroll when it doesn't fit", advanced = true) }
    private val rowLay = f { text("gap", "Space between", "8"); choice("arrange", "Along", "" to "Start", "center" to "Centre", "end" to "End", "between" to "Spread out", "around" to "Even space"); choice("cross", "Across", "top" to "Top", "" to "Middle", "end" to "Bottom", default = ""); switch("scroll", "Scroll when it doesn't fit", advanced = true) }
    private fun said() = f { text("text", "Description", hint = "What a screen reader says") }
    private fun v() = f { variable("var", "Linked variable") }
    private val tap = listOf("tap", "long")
    val all: List<Kind> = listOf(
        Kind("column", "Column", "list", "Layout", lay, tap + listOf("swipe_left", "swipe_right"), true), Kind("row", "Row", "swap", "Layout", rowLay, tap, true), Kind("wrap", "Wrapping row", "dashboard", "Layout", f { text("gap", "Space between", "8") }, tap, true), Kind("box", "Stack", "widgets", "Layout", f { choice("place", "Place children", "" to "Top left", "center" to "Centre", "bottom" to "Bottom", "end" to "Bottom right") }, tap, true), Kind("card", "Card", "card", "Layout", lay, tap, true, mapOf("padding" to "16")), Kind("canvas", "Free canvas", "map", "Layout", emptyList(), tap, true), Kind("spacer", "Space", "remove", "Layout", f { text("size", "Size", "16") }), Kind("divider", "Line", "remove", "Layout", f { color("color", "Colour") }),
        Kind("text", "Text", "text", "Show", f { long("text", "Text"); switch("html", "Text is HTML", advanced = true); switch("marquee", "Scroll long text", advanced = true); switch("strike", "Struck through", advanced = true) } + type, tap, start = mapOf("text" to "Text")), Kind("countdown", "Countdown", "timer", "Show", f { text("timer", "Timer", hint = "The name used in Set timer"); text("text", "When it isn't running", "00:00") } + type, tap, start = mapOf("timer" to "Tea", "size" to "32")), Kind("image", "Picture", "image", "Show", f { text("image", "Picture", type = FieldType.IMAGE); choice("fit", "Fit", "" to "Fit", "crop" to "Fill", "stretch" to "Stretch"); color("tint", "Tint", advanced = true) } + said(), tap), Kind("icon", "Icon", "star", "Show", f { icon(); text("size", "Size", "24"); color("color", "Colour") } + said(), tap, start = mapOf("icon" to "star")), Kind("progress", "Progress", "speed", "Show", f { text("value", "Progress", "50", hint = "Empty keeps moving"); text("max", "Out of", "100"); choice("shape", "Shape", "" to "Bar", "ring" to "Ring"); color("color", "Colour") } + said()),
        Kind("web", "Web page", "language", "Show", f { text("url", "Address"); long("html", "Or HTML"); switch("js", "Allow scripts", true); switch("commands", "Let this address send commands", hint = "Your own HTML always can, with flowrivo.command('text')"); switch("actions", "Let my HTML run actions", hint = "Scripts in it can call setWifi(true), performTask('Name') and more. Only for a page you wrote yourself") }, listOf("loaded"), start = mapOf("height" to "240", "width" to "fill")), Kind("video", "Video", "video", "Show", f { text("url", "File or address"); switch("auto", "Play straight away"); switch("loop", "Repeat") } + said(), listOf("ended"), start = mapOf("height" to "200", "width" to "fill")), Kind("map", "Map", "map", "Show", f { text("value", "Centre", type = FieldType.PLACE); text("zoom", "Zoom", "15") }, tap, start = mapOf("height" to "220", "width" to "fill")), Kind("list", "List", "list", "Show", f { long("items", "Items", "One,Two,Three", hint = "a,b,c or %list()"); text("icon", "Icon", type = FieldType.ICON, advanced = true) } + type, listOf("item", "item_long"), start = mapOf("width" to "fill")),
        Kind("button", "Button", "touch", "Touch", f { text("text", "Label"); icon(); choice("style", "Style", "" to "Filled", "tonal" to "Soft", "outlined" to "Outlined", "text" to "Plain"); switch("disabled", "Greyed out", advanced = true); text("size", "Text size", hint = "16", advanced = true); color("color", "Text colour", advanced = true) }, tap, start = mapOf("text" to "Button")), Kind("iconbutton", "Icon button", "add", "Touch", f { icon(); text("text", "Description"); choice("style", "Style", "" to "Plain", "filled" to "Filled", "tonal" to "Soft") }, tap, start = mapOf("icon" to "play")), Kind("input", "Text box", "edit", "Touch", f { text("label", "Label"); text("text", "Starting text"); text("hint", "Hint"); choice("keyboard", "Keyboard", "" to "Text", "number" to "Number", "decimal" to "Decimal", "email" to "Email", "phone" to "Phone", "password" to "Password", "multi" to "Several lines"); text("size", "Text size", hint = "16", advanced = true); color("color", "Text colour", advanced = true) } + v(), listOf("change", "submit"), start = mapOf("width" to "fill")),
        Kind("switch", "Switch", "tune", "Touch", f { text("text", "Label"); text("value", "Starts", "false") } + v(), listOf("change")), Kind("checkbox", "Checkbox", "check", "Touch", f { text("text", "Label"); text("value", "Starts", "false") } + v(), listOf("change")), Kind("slider", "Slider", "tune", "Touch", f { text("value", "Starts at", "50"); text("min", "Lowest", "0"); text("max", "Highest", "100"); text("step", "Step", "1") } + v(), listOf("change", "done"), start = mapOf("width" to "fill")), Kind("range", "Range slider", "swap", "Touch", f { text("value", "Starts at", "20,80"); text("min", "Lowest", "0"); text("max", "Highest", "100") } + v(), listOf("change"), start = mapOf("width" to "fill")), Kind("stepper", "Number stepper", "calc", "Touch", f { text("value", "Starts at", "0"); text("min", "Lowest", "0"); text("max", "Highest", "100"); text("step", "Step", "1") } + v(), listOf("change")),
        Kind("dropdown", "Drop-down", "sort", "Touch", f { text("label", "Label"); long("items", "Choices", "One,Two,Three"); text("value", "Starts as") } + v(), listOf("change"), start = mapOf("width" to "fill")), Kind("segments", "Segments", "swap", "Touch", f { long("items", "Choices", "Off,Auto,On"); text("value", "Starts as") } + v(), listOf("change"), start = mapOf("width" to "fill")), Kind("chips", "Chips", "filter", "Touch", f { long("items", "Choices", "One,Two,Three"); text("value", "Starts as"); switch("multi", "Pick several") } + v(), listOf("change")), Kind("draw", "Drawing pad", "palette", "Touch", f { color("color", "Ink", "#00796B"); text("stroke", "Thickness", "6"); switch("name", "Save when you lift your finger", advanced = true) } + v(), listOf("change"), start = mapOf("height" to "200", "width" to "fill")),
        Kind("topbar", "Title bar", "text", "App parts", f { text("text", "Title"); switch("back", "Back arrow", true) }, listOf("back"), true, mapOf("text" to "Title")), Kind("tabs", "Tab bar", "dashboard", "App parts", f { long("items", "Tabs", "Home,Settings"); long("icons", "Icons", "home,settings"); text("value", "Starts at", "Home") } + v(), listOf("change")), Kind("fab", "Floating button", "add", "App parts", f { icon(); text("text", "Label") }, tap, start = mapOf("icon" to "add")),
    ).map { k -> if (k.id in setOf("spacer", "divider")) k else k.copy(props = k.props + size + style) }
    private val map: Map<String, Kind> = all.associateBy { it.id }
    fun find(id: String): Kind = map[id] ?: map.getValue("text")
    val EVENT = mapOf("tap" to "When tapped", "long" to "When held", "change" to "When it changes", "submit" to "When Enter is pressed", "done" to "When you let go", "item" to "When a row is tapped", "item_long" to "When a row is held", "open" to "When the screen opens", "close" to "When it closes", "back" to "When Back is pressed", "loaded" to "When loaded", "ended" to "When it ends", "swipe_left" to "When swiped left", "swipe_right" to "When swiped right")
}

@Composable fun ScreenBody(l: LiveScreen) { val g by Hub.get.globals.version.collectAsState(); key(l) { RenderNode(l.def.root, l, g) } }

private fun edges(s: String?): PaddingValues? { val p = s?.split(',')?.mapNotNull { it.trim().toFloatOrNull() }.orEmpty(); return when (p.size) { 0 -> null; 1 -> PaddingValues(p[0].dp); 2 -> PaddingValues(p[0].dp, p[1].dp); 4 -> PaddingValues(p[0].dp, p[1].dp, p[2].dp, p[3].dp); else -> null } }
private fun items(s: String): List<String> = if (s.trimStart().startsWith("[")) Structured.json(s, "()").orEmpty() else (if ('\n' in s) s.lines() else s.split(',')).map { it.trim() }.filter { it.isNotEmpty() }

/** Draws one element. [tick] changes with global variables, so `%Name` in any property stays live. */
@Composable
fun RenderNode(n: UiNode, l: LiveScreen, tick: Int, outer: Modifier = Modifier, scope: Any? = null) {
    val raw = l.props(n); val x = remember(tick, l.locals.toMap()) { l.expander() }
    fun p(k: String): String = raw[k]?.let { x.expand(it) }.orEmpty()
    fun num(k: String, d: Float) = p(k).toFloatOrNull() ?: d
    raw["visible"]?.takeIf { it.isNotBlank() && !l.design }?.let { v -> if (v == "false" || v != "true" && runCatching { !Conditions.eval(CondText.parse(v), x::expand) }.getOrDefault(false)) return }
    @Composable fun col(k: String, d: Color = Color.Unspecified) = themeColor(p(k)) ?: d

    val ms = p("ms").toIntOrNull() ?: 0; var m = outer; if (l.design) { m = m.onGloballyPositioned { l.places[n.id] = it.boundsInWindow() }.then(if (l.picked == n.id) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp)) else Modifier); DisposableEffect(n.id) { onDispose { l.places.remove(n.id) } } }
    if (raw["x"] != null || raw["y"] != null) { val u = if (raw["units"] == "px") LocalContext.current.resources.displayMetrics.density else 1f; val ox by animateDpAsState((num("x", 0f) / u).dp, tween(ms), label = "x"); val oy by animateDpAsState((num("y", 0f) / u).dp, tween(ms), label = "y"); m = m.offset(ox, oy); p("w").toFloatOrNull()?.let { val a by animateDpAsState((it / u).dp, tween(ms), label = "w"); m = m.width(a) }; p("h").toFloatOrNull()?.let { val a by animateDpAsState((it / u).dp, tween(ms), label = "h"); m = m.height(a) } }
    p("z").toFloatOrNull()?.let { m = m.zIndex(it) }; edges(p("margin"))?.let { m = m.padding(it) }
    p("flex").toFloatOrNull()?.takeIf { it > 0 }?.let { f -> m = when (scope) { is RowScope -> with(scope) { m.weight(f) }; is ColumnScope -> with(scope) { m.weight(f) }; else -> m } }
    p("width").let { w -> m = when { w == "fill" -> m.fillMaxWidth(); w.endsWith("%") -> m.fillMaxWidth((w.dropLast(1).toFloatOrNull() ?: 100f) / 100); w.toFloatOrNull() != null -> m.width(w.toFloat().dp); else -> m } }
    p("height").let { h -> m = when { h == "fill" -> m.fillMaxHeight(); h.toFloatOrNull() != null -> m.height(h.toFloat().dp); else -> m } }
    p("rotate").toFloatOrNull()?.let { m = m.rotate(it) }; p("scale").toFloatOrNull()?.let { m = m.scale(it) }; p("alpha").toFloatOrNull()?.let { m = m.alpha(it / 100) }
    val shape = RoundedCornerShape(num("corner", if (n.type == "card") 16f else 0f).dp); p("shadow").toFloatOrNull()?.let { m = m.shadow(it.dp, shape) }
    if (n.type != "card" && n.type != "button") p("background").split(',').mapNotNull { themeColor(it) }.let { c -> if (c.size == 1) m = m.background(c[0], shape) else if (c.size > 1) m = m.background(Brush.verticalGradient(c), shape) }
    if (p("corner").isNotEmpty()) m = m.clip(shape)
    p("border").split(',').let { b -> b[0].toFloatOrNull()?.takeIf { it > 0 }?.let { m = m.border(it.dp, themeColor(b.getOrElse(1) { "" }) ?: MaterialTheme.colorScheme.outline, shape) } }
    val taps = n.events.containsKey("tap") || n.events.containsKey("long"); if (taps && n.type !in setOf("button", "iconbutton", "fab", "map")) m = m.combinedClickable(onLongClick = { l.act(n, "long") }) { l.act(n, "tap") }
    if (n.type in setOf("button", "iconbutton", "fab") && n.events.containsKey("long")) m = m.holdable { l.act(n, "long") }
    if (n.events.containsKey("swipe_left") || n.events.containsKey("swipe_right")) m = m.pointerInput(n.id) { var d = 0f; detectDragGestures({ d = 0f }, { if (d < -120) l.act(n, "swipe_left") else if (d > 120) l.act(n, "swipe_right") }) { _, a -> d += a.x } }
    edges(p("padding"))?.let { if (n.type != "card") m = m.padding(it) }

    // Two-way link to a variable, or private state when none is set.
    val name = raw["var"]?.let(::cleanName).orEmpty(); val begin = p("value").ifEmpty { p("text") }; var own by rememberSaveableState(if (l.design) n.id + begin else n.id, begin)
    fun value(): String = if (name.isEmpty()) raw["value"]?.takeIf { l.overrides[n.name.ifEmpty { n.id }]?.containsKey("value") == true } ?: own else x.expand("%$name").let { if (it == "%$name") p("value").ifEmpty { if (n.type == "input") p("text") else "" } else it }
    fun change(v: String, ev: String = "change") { if (name.isNotEmpty()) l.setVar(name, v) else own = v; l.act(n, ev, v) }
    val weight = when (p("weight")) { "bold" -> FontWeight.Bold; "medium" -> FontWeight.Medium; else -> null }; val align = when (p("align")) { "center" -> TextAlign.Center; "end" -> TextAlign.End; else -> null }; val fs = p("size").toFloatOrNull()?.sp ?: TextUnit.Unspecified
    val gap = num("gap", if (n.type == "row" || n.type == "column" || n.type == "card" || n.type == "wrap") 8f else 0f).dp
    fun va(): Arrangement.Vertical = when (p("arrange")) { "center" -> Arrangement.spacedBy(gap, Alignment.CenterVertically); "end" -> Arrangement.spacedBy(gap, Alignment.Bottom); "between" -> Arrangement.SpaceBetween; "around" -> Arrangement.SpaceEvenly; else -> Arrangement.spacedBy(gap) }
    fun ha(): Arrangement.Horizontal = when (p("arrange")) { "center" -> Arrangement.spacedBy(gap, Alignment.CenterHorizontally); "end" -> Arrangement.spacedBy(gap, Alignment.End); "between" -> Arrangement.SpaceBetween; "around" -> Arrangement.SpaceEvenly; else -> Arrangement.spacedBy(gap) }
    val cx = when (p("cross")) { "center" -> Alignment.CenterHorizontally; "end" -> Alignment.End; else -> Alignment.Start }; val scroll = p("scroll") == "true"

    when (n.type) {
        "column" -> Column(if (scroll) m.bounded().verticalScroll(rememberScrollState()) else m, va(), cx) { n.children.forEach { key(it.id) { RenderNode(it, l, tick, Modifier, this) } } }
        "row", "scaffold" -> Row(if (scroll) m.horizontalScroll(rememberScrollState()) else m, ha(), when (p("cross")) { "end" -> Alignment.Bottom; "top" -> Alignment.Top; else -> Alignment.CenterVertically }) { n.children.forEach { key(it.id) { RenderNode(it, l, tick, Modifier, this) } } }
        "wrap" -> FlowRow(m, Arrangement.spacedBy(gap), Arrangement.spacedBy(gap)) { n.children.forEach { key(it.id) { RenderNode(it, l, tick) } } }
        "box", "canvas" -> Box(m, when (p("place")) { "center" -> Alignment.Center; "bottom" -> Alignment.BottomCenter; "end" -> Alignment.BottomEnd; else -> Alignment.TopStart }) { n.children.forEach { key(it.id) { RenderNode(it, l, tick) } } }
        "card" -> Surface(m, shape, col("background", MaterialTheme.colorScheme.surfaceContainerHigh)) { Column(Modifier.padding(edges(p("padding")) ?: PaddingValues(16.dp)), va(), cx) { n.children.forEach { key(it.id) { RenderNode(it, l, tick, Modifier, this) } } } }
        "spacer" -> Spacer(m.size(num("size", 16f).dp)); "divider" -> HorizontalDivider(m, color = col("color", MaterialTheme.colorScheme.outlineVariant))
        "image" -> { val r = p("image"); val fit = when (p("fit")) { "crop" -> ContentScale.Crop; "stretch" -> ContentScale.FillBounds; else -> ContentScale.Fit }; if (r in IconArt.all) Icon(IconArt.vector(r), null, m, col("tint", LocalContentColor.current)) else AsyncImage(when { r.startsWith("app:") -> IconArt.bitmap(LocalContext.current, r, 192); r.contains(":") -> r; r.isEmpty() -> null; else -> Files.resolve(r) }, p("text").ifEmpty { null }, m, contentScale = fit, colorFilter = themeColor(p("tint"))?.let { ColorFilter.tint(it) }) }
        "countdown" -> { val turn by com.riyadm.flowrivo.system.Timers.changed.collectAsState(); val who = p("timer"); val now by produceState(System.currentTimeMillis(), turn, who) { while (true) { value = System.currentTimeMillis(); if (com.riyadm.flowrivo.system.Timers.left(who)?.second != true) break; kotlinx.coroutines.delay(200) } }
            Text(com.riyadm.flowrivo.system.Timers.left(who, now)?.let { com.riyadm.flowrivo.system.Timers.clock(it.first) } ?: p("text").ifEmpty { "00:00" }, m, col("color"), fontSize = fs, fontWeight = weight, textAlign = align, lineHeight = if (fs.isSpecified) fs * 1.3f else TextUnit.Unspecified, maxLines = 1, style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")) }
        "icon" -> Icon(IconArt.vector(p("icon")), p("text").ifEmpty { null }, m.size(num("size", 24f).dp), col("color", LocalContentColor.current))
        "progress" -> { if (p("text").isNotEmpty()) m = m.semantics { contentDescription = p("text") }; val v = p("value").toFloatOrNull(); val f = v?.div(num("max", 100f).coerceAtLeast(1f))?.coerceIn(0f, 1f); val c = col("color", MaterialTheme.colorScheme.primary); if (p("shape") == "ring") { if (f == null) CircularProgressIndicator(m, c) else CircularProgressIndicator({ f }, m, c) } else if (f == null) LinearProgressIndicator(m.fillMaxWidth(), c) else LinearProgressIndicator({ f }, m.fillMaxWidth(), c) }
        "button" -> { val c: @Composable RowScope.() -> Unit = { if (p("icon").isNotEmpty()) { Icon(IconArt.vector(p("icon")), null, Modifier.size(18.dp)); if (p("text").isNotEmpty()) Spacer(Modifier.width(8.dp)) }; if (p("text").isNotEmpty()) Text(p("text"), fontSize = fs, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }; val room = PaddingValues(if (p("flex").isNotEmpty() || p("width").isNotEmpty()) 10.dp else 20.dp, 8.dp); val on = p("disabled") != "true"; val tap = { l.act(n, "tap") }; val bg = themeColor(p("background")); val ink = themeColor(p("color")) ?: bg?.let { if (it.luminance() > .5f) Color(0xFF17201C) else Color.White }; when (p("style")) { "tonal" -> FilledTonalButton(tap, m, on, contentPadding = room, content = c); "outlined" -> OutlinedButton(tap, m, on, contentPadding = room, content = c); "text" -> TextButton(tap, m, on, contentPadding = room, content = c); else -> Button(tap, m, on, colors = if (bg != null) ButtonDefaults.buttonColors(bg, ink ?: Color.White) else ButtonDefaults.buttonColors(), contentPadding = room, content = c) } }
        "iconbutton" -> { val i: @Composable () -> Unit = { Icon(IconArt.vector(p("icon")), p("text").ifEmpty { p("icon") }, tint = col("color", LocalContentColor.current)) }; when (p("style")) { "filled" -> FilledIconButton({ l.act(n, "tap") }, m, content = i); "tonal" -> FilledTonalIconButton({ l.act(n, "tap") }, m, content = i); else -> IconButton({ l.act(n, "tap") }, m, content = i) } }
        "fab" -> if (p("text").isEmpty()) FloatingActionButton({ l.act(n, "tap") }, m) { Icon(IconArt.vector(p("icon")), p("icon")) } else ExtendedFloatingActionButton({ l.act(n, "tap") }, m) { Icon(IconArt.vector(p("icon")), null); Spacer(Modifier.width(8.dp)); Text(p("text")) }
        "input" -> { val k = p("keyboard"); val fr = remember { FocusRequester() }; val fm = LocalFocusManager.current; LaunchedEffect(l.orders(n, "focus").size) { l.take(n, "focus").lastOrNull()?.let { if (it.startsWith("true")) runCatching { fr.requestFocus() } else fm.clearFocus() } }; OutlinedTextField(value(), { change(it) }, m.focusRequester(fr).onFocusChanged { l.typing(it.isFocused, true) }, textStyle = LocalTextStyle.current.copy(color = col("color"), fontSize = fs), label = p("label").takeIf { it.isNotEmpty() }?.let { { Text(it) } }, placeholder = p("hint").takeIf { it.isNotEmpty() }?.let { { Text(it) } }, singleLine = k != "multi", minLines = if (k == "multi") 3 else 1, visualTransformation = if (k == "password") PasswordVisualTransformation() else VisualTransformation.None, keyboardOptions = KeyboardOptions(keyboardType = when (k) { "number" -> KeyboardType.Number; "decimal" -> KeyboardType.Decimal; "email" -> KeyboardType.Email; "phone" -> KeyboardType.Phone; "password" -> KeyboardType.Password; else -> KeyboardType.Text }, imeAction = if (k == "multi") ImeAction.Default else ImeAction.Done), keyboardActions = KeyboardActions(onDone = { l.act(n, "submit", value()); defaultKeyboardAction(ImeAction.Done) })) }
        "switch", "checkbox" -> { val v = truthy(value()); Row(m.heightIn(min = 48.dp).toggleable(v, role = if (n.type == "switch") Role.Switch else Role.Checkbox) { change("$it") }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { if (n.type == "checkbox") Checkbox(v, null); if (p("text").isNotEmpty()) Text(p("text"), Modifier.weight(1f, p("width") == "fill")); if (n.type == "switch") Switch(v, null) } }
        "slider" -> { val a = num("min", 0f); val b = num("max", 100f).coerceAtLeast(a + .001f); val s = num("step", 1f).coerceAtLeast(.001f); var v by remember(value()) { mutableFloatStateOf((value().toFloatOrNull() ?: a).coerceIn(a, b)) }; Slider(v, { v = (a + Math.round((it - a) / s) * s).coerceIn(a, b); change(Maths.format(v.toDouble(), 3)) }, m, valueRange = a..b, onValueChangeFinished = { l.act(n, "done", Maths.format(v.toDouble(), 3)) }) }
        "range" -> { val a = num("min", 0f); val b = num("max", 100f).coerceAtLeast(a + .001f); val q = value().split(',').mapNotNull { it.trim().toFloatOrNull() }; val s = (q.getOrElse(0) { a }).coerceIn(a, b); val e = (q.getOrElse(1) { b }).coerceIn(s, b); RangeSlider(s..e, { change("${Math.round(it.start)},${Math.round(it.endInclusive)}") }, m, valueRange = a..b) }
        "stepper" -> { val a = num("min", 0f); val b = num("max", 100f); val s = num("step", 1f); val v = value().toFloatOrNull() ?: a; Row(m, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { FilledTonalIconButton({ change(Maths.format((v - s).coerceAtLeast(a).toDouble())) }, enabled = v > a) { Icon(Icons.Rounded.Remove, "Less") }; Text(Maths.format(v.toDouble()), Modifier.widthIn(min = 48.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge); FilledTonalIconButton({ change(Maths.format((v + s).coerceAtMost(b).toDouble())) }, enabled = v < b) { Icon(Icons.Rounded.Add, "More") } } }
        "dropdown" -> { var open by remember { mutableStateOf(false) }; ExposedDropdownMenuBox(open, { open = it }, m) { OutlinedTextField(value(), {}, Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(), readOnly = true, label = p("label").takeIf { it.isNotEmpty() }?.let { { Text(it) } }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) }); ExposedDropdownMenu(open, { open = false }) { items(p("items")).forEach { DropdownMenuItem({ Text(it) }, { open = false; change(it) }) } } } }
        "segments" -> { val o = items(p("items")); SingleChoiceSegmentedButtonRow(m) { o.forEachIndexed { i, t -> SegmentedButton(value() == t, { change(t) }, SegmentedButtonDefaults.itemShape(i, o.size)) { Text(t, maxLines = 1, overflow = TextOverflow.Ellipsis) } } } }
        "chips" -> { val multi = p("multi") == "true"; val cur = value().split(',').filter { it.isNotEmpty() }; FlowRow(m, Arrangement.spacedBy(8.dp)) { items(p("items")).forEach { t -> FilterChip(t in cur, { change(if (!multi) t else (if (t in cur) cur - t else cur + t).joinToString(",")) }, { Text(t) }) } } }
        "list" -> { val o = items(p("items")); val body: @Composable (Int, String) -> Unit = { i, t -> Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).combinedClickable(onLongClick = { l.act(n, "item_long", t) }) { l.setVar("index", "${i + 1}"); l.act(n, "item", t) }.padding(horizontal = 12.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { if (p("icon").isNotEmpty()) Icon(IconArt.vector(p("icon")), null); Text(t, fontSize = fs, fontWeight = weight, color = col("color")) } }; if (p("height").isNotEmpty()) LazyColumn(m) { itemsIndexed(o) { i, t -> body(i, t) } } else Column(m) { o.take(200).forEachIndexed { i, t -> body(i, t) } } }
        "topbar" -> Row(m.fillMaxWidth().heightIn(min = 56.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { if (p("back") != "false") IconButton({ l.act(n, "back"); if (!n.events.containsKey("back")) l.close(null) }) { Icon(IconArt.vector("back"), "Back") } else Spacer(Modifier.width(12.dp)); Text(p("text"), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge); n.children.forEach { key(it.id) { RenderNode(it, l, tick, Modifier, this) } } }
        "tabs" -> { val o = items(p("items")); val ic = items(p("icons")); NavigationBar(m, windowInsets = WindowInsets(0)) { o.forEachIndexed { i, t -> NavigationBarItem(value() == t, { change(t) }, { Icon(IconArt.vector(ic.getOrNull(i)), null) }, label = { Text(t) }) } } }
        "draw" -> { val paths = remember { mutableStateListOf<List<Offset>>() }; var cur by remember { mutableStateOf<List<Offset>>(emptyList()) }; val ink = col("color", MaterialTheme.colorScheme.primary); val w = num("stroke", 6f); val c = LocalContext.current; Canvas(m.background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(12.dp)).clipToBounds().pointerInput(Unit) { detectDragGestures({ cur = listOf(it) }, { paths.add(cur); cur = emptyList(); val f = java.io.File(c.cacheDir, "drawing-${n.id}.png"); savePaths(paths, size.width, size.height, ink, w * density, f); change(f.path) }) { ch, _ -> cur = cur + ch.position } }) { (paths + listOf(cur)).forEach { q -> if (q.size > 1) drawPath(Path().apply { moveTo(q[0].x, q[0].y); q.drop(1).forEach { lineTo(it.x, it.y) } }, ink, style = Stroke(w * density, cap = StrokeCap.Round, join = StrokeJoin.Round)) } } }
        "web" -> WebElement(m, p("url"), p("html"), p("js") != "false", p("commands") == "true" && !l.design, l.orders(n, "web"), { l.take(n, "web") }, { l.typing(true, false) }, if (p("actions") == "true" && !l.design) l else null) { l.act(n, "loaded", it) }
        "video" -> VideoElement(m, p("url"), raw["auto"] == "true" && !l.design, raw["loop"] == "true", p("text"), l.orders(n, "video"), { l.take(n, "video") }) { l.act(n, "ended") }
        "map" -> OsmMap(m, Places.parse(p("value")), num("zoom", 15f).toDouble(), l.orders(n, "map"), { l.act(n, "long", "${it.first},${it.second}") }) { l.act(n, "tap", "${it.first},${it.second}") }
        else -> { val t = p("text"); Text(if (p("html") == "true") AnnotatedString.fromHtml(t) else AnnotatedString(t), if (p("marquee") == "true") m.basicMarquee() else m, color = col("color"), fontSize = fs, fontWeight = weight, textAlign = align, lineHeight = if (fs.isSpecified) fs * 1.3f else TextUnit.Unspecified, textDecoration = if (p("strike") == "true") TextDecoration.LineThrough else null) }
    }
}
/** A scrolling element needs an end. Inside something that already scrolls, it simply grows instead. */
private fun Modifier.bounded() = layout { m, c -> val p = m.measure(if (c.hasBoundedHeight) c else c.copy(maxHeight = 100_000)); layout(p.width, p.height) { p.place(0, 0) } }
@Composable private fun rememberSaveableState(id: String, v: String) = androidx.compose.runtime.saveable.rememberSaveable(id) { mutableStateOf(v) }

/** Accepts #hex, names such as "primary", or a colour word. */
@Composable fun themeColor(s: String): Color? = when (s.trim().lowercase()) { "" -> null; "primary" -> MaterialTheme.colorScheme.primary; "secondary" -> MaterialTheme.colorScheme.secondary; "tertiary" -> MaterialTheme.colorScheme.tertiary; "surface" -> MaterialTheme.colorScheme.surfaceContainer; "background" -> MaterialTheme.colorScheme.background; "error" -> MaterialTheme.colorScheme.error; "text" -> MaterialTheme.colorScheme.onSurface; "muted" -> MaterialTheme.colorScheme.onSurfaceVariant; "none", "transparent" -> Color.Transparent; else -> IconArt.color(s)?.let { Color(it) } }

private fun savePaths(l: List<List<Offset>>, w: Int, h: Int, ink: Color, stroke: Float, f: java.io.File) { runCatching { val b = android.graphics.Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(b); val p = android.graphics.Paint(1).apply { color = ink.toArgb(); style = android.graphics.Paint.Style.STROKE; strokeWidth = stroke; strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND }; l.forEach { q -> if (q.size > 1) c.drawPath(android.graphics.Path().apply { moveTo(q[0].x, q[0].y); q.drop(1).forEach { lineTo(it.x, it.y) } }, p) }; f.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } } }

private const val OWN_PAGE = "https://screen.flowrivo.local/"
/**
 * Lets only the page the user chose talk to Flowrivo. It asks the browser what is really loaded at the moment of the call:
 * a page's script can run before callbacks such as onPageStarted get here, so remembering what they said isn't enough.
 */
private class WebGate {
    var shown = ""; var home: Pair<String?, String?>? = null; var view: WebView? = null
    /** Between two pages: nobody can say yet which one is speaking, so whoever does has to wait. */
    @Volatile private var moving = false
    @Volatile private var arrived = 0L
    fun go() { moving = true }
    fun here() { arrived = android.os.SystemClock.uptimeMillis(); moving = false }
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    fun isHome(u: String?) = home != null && u != null && u.toUri().let { it.scheme to it.authority } == home
    /** The history says what is loaded, the address what is about to be. Our own text shows up in the history as "data:", which no website can load there. */
    private fun now() = runCatching { view?.let { v -> val at = v.copyBackForwardList().currentItem?.url; isHome(v.url) && (isHome(at) || isHome(OWN_PAGE) && at?.startsWith("data:text/html") == true) } == true }.getOrDefault(false)
    /** Scripts ask on a thread of their own, which can wait. A page that settled long ago gets its answer at once. */
    val open: Boolean get() {
        if (home == null) return false
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) return !moving && now()
        val start = android.os.SystemClock.uptimeMillis()
        while (true) {
            if (!moving) {
                val answer = java.util.concurrent.CompletableFuture<Boolean>(); main.post { answer.complete(!moving && now()) }
                if (runCatching { answer.get(3, java.util.concurrent.TimeUnit.SECONDS) }.getOrDefault(false)) return true
                if (!moving && android.os.SystemClock.uptimeMillis() - arrived > 600) return false
            }
            if (android.os.SystemClock.uptimeMillis() - start > 4000) return false
            Thread.sleep(40)
        }
    }
}
/** Pages that may run tasks hold no frames and send no forms elsewhere, since every page inside them would get the same rights. */
private const val ALONE = "<meta http-equiv=\"Content-Security-Policy\" content=\"frame-src 'none'; object-src 'none'; form-action 'none'\">"
@SuppressLint("SetJavaScriptEnabled")
@Composable private fun WebElement(m: Modifier, url: String, html: String, js: Boolean, open: Boolean, orders: List<String>, take: () -> List<String>, touched: () -> Unit, runs: LiveScreen?, loaded: (String) -> Unit) {
    val hub = Hub.get; val gate = remember { WebGate() }; val home = if (html.isNotBlank()) OWN_PAGE else if ("://" in url) url else "https://$url"; gate.home = if (html.isNotBlank() || open) home.toUri().let { it.scheme to it.authority } else null
    AndroidView({ c -> WebView(c).apply { gate.view = this; setDownloadListener { _, _, _, _, _ -> gate.here() }; settings.javaScriptEnabled = js; settings.domStorageEnabled = true; settings.allowFileAccess = false; setOnTouchListener { _, e -> if (e.action == android.view.MotionEvent.ACTION_DOWN) touched(); false }; webViewClient = object : com.riyadm.flowrivo.system.CalmWebClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                if (!r.isForMainFrame || gate.isHome(r.url.toString())) return false
                if (runs != null && html.isNotBlank()) { runCatching { c.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, r.url).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }; return true }
                gate.go(); return false
            }
            override fun onPageStarted(v: WebView?, u: String?, i: android.graphics.Bitmap?) { gate.here() }
            /** Steps inside one page, such as back over a "#part", never start a page. */
            override fun doUpdateVisitedHistory(v: WebView?, u: String?, again: Boolean) { gate.here() }
            override fun onPageFinished(v: WebView?, u: String?) = loaded(u.orEmpty()) }
        addJavascriptInterface(object { @Suppress("unused") @android.webkit.JavascriptInterface fun command(s: String) { if (gate.open) hub.signals.commands.tryEmit(s to "Web element") } }, "flowrivo"); webChromeClient = com.riyadm.flowrivo.actions.Scripts.dialogs(hub); if (runs != null && html.isNotBlank()) addJavascriptInterface(com.riyadm.flowrivo.actions.ScreenBridge(hub, runs) { gate.open }, "__f") } }, m, onRelease = { gate.view = null; it.destroy() }) { v ->
        val k = url + html; if (gate.shown != k) { gate.shown = k; if (html.isNotBlank() || url.isNotBlank()) gate.go(); if (html.isNotBlank()) v.loadDataWithBaseURL(OWN_PAGE, if (runs != null) "$ALONE<script>${ScriptLibrary.js}var tk=window;function exit(){}</script>$html" else html, "text/html", "utf-8", OWN_PAGE) else if (url.isNotBlank()) v.loadUrl(home) }
        if (orders.isNotEmpty()) take().forEach { cmd -> val a = cmd.substringBefore('|'); val q = cmd.substringAfter('|').substringBeforeLast('|'); if (a == "back" && v.canGoBack() || a == "forward" && v.canGoForward() || a !in setOf("back", "forward", "reload", "stop", "find", "js")) gate.go(); when (a) { "back" -> v.goBack(); "forward" -> v.goForward(); "reload" -> v.reload(); "stop" -> { v.stopLoading(); gate.here() }; "find" -> v.findAllAsync(q); "js" -> v.evaluateJavascript(q, null); else -> v.loadUrl(q) } }
    }
}
