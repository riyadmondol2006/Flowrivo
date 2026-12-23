package com.riyadm.flowrivo.ui.pages

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.Alignment
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.screens.*
import com.riyadm.flowrivo.ui.*
import com.riyadm.flowrivo.ui.widgets.*
import kotlinx.coroutines.launch

private data class Row1(val n: UiNode, val depth: Int, val parent: String?, val index: Int)
private fun flat(n: UiNode, d: Int = 0, p: String? = null, i: Int = 0): List<Row1> = listOf(Row1(n, d, p, i)) + n.children.flatMapIndexed { k, c -> flat(c, d + 1, n.id, k) }

/** Live preview on top, element tree below; side by side when there's room. Touching something on the preview opens it. */
@Composable fun Designer(hub: Hub, id: String, back: () -> Unit) {
    val w by hub.store.flow.collectAsState(); val s = w.screens.firstOrNull { it.id == id }; val undo by hub.store.undoLabel.collectAsState(); val redo by hub.store.redoLabel.collectAsState(); val scope = rememberCoroutineScope(); val snack = remember { SnackbarHostState() }; val nav = LocalNav.current; if (s == null) { LaunchedEffect(Unit) { back() }; return }
    var add by keptOrNull<String>(); var edit by keptOrNull<String>(); var set by kept { false }; var move by kept { false }; var kill by kept { false }; var clip by remember { mutableStateOf(Clipboard.element) }; var last by kept { "" }; fun put(r: UiNode, l: String) = hub.store.putScreen(s.copy(root = r), l)
    fun kids(p: String, l: String, f: MutableList<UiNode>.() -> Unit) { s.root.replace(p) { it.copy(children = it.children.toMutableList().apply(f)) }?.let { put(it, l) } }
    fun fresh(n: UiNode): UiNode = n.copy(id = newId(), children = n.children.map(::fresh))
    fun drop(n: UiNode) { put(s.root.replace(n.id) { null } ?: s.root, "Delete element"); scope.launch { if (snack.showSnackbar("Deleted ${label(n)}", "Undo", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) hub.store.undo() } }
    val live = remember(id) { LiveScreen(hub, s, emptyMap(), design = true) }; SideEffect { live.redraw(s); live.picked = edit ?: last }
    Page(s.name, back, { IconButton({ hub.store.undo() }, enabled = undo != null) { Icon(Icons.Rounded.Undo, undo?.let { "Undo ${it.lowerFirst()}" } ?: "Undo") }; if (redo != null || androidx.compose.ui.platform.LocalWindowInfo.current.containerDpSize.width >= 360.dp) IconButton({ hub.store.redo() }, enabled = redo != null) { Icon(Icons.Rounded.Redo, "Redo") }; IconButton({ scope.launch { showScreen(hub, s, snack) } }) { Icon(if (s.mode == ScreenMode.WIDGET) Icons.Rounded.AddToHomeScreen else Icons.Rounded.PlayArrow, if (s.mode == ScreenMode.WIDGET) "Add it to the home screen" else "Show it") }
        var m by remember { mutableStateOf(false) }; Box { IconButton({ m = true }) { Icon(Icons.Rounded.MoreVert, "More") }; DropdownMenu(m, { m = false }) { @Composable fun item(l: String, icon: androidx.compose.ui.graphics.vector.ImageVector, f: () -> Unit) = DropdownMenuItem({ Text(l) }, { m = false; f() }, leadingIcon = { Icon(icon, null) })
            item("Screen settings", Icons.Rounded.Tune) { set = true }; clip?.let { c -> item("Paste ${label(c)}", Icons.Rounded.ContentPaste) { kids(s.root.id, "Paste element") { add(fresh(c)) } } }; item("Earlier versions", Icons.Rounded.History) { nav.navigate("history/$id") }; item("Share", Icons.Rounded.Share) { shareAll(hub, setOf(id), s.name) }; item("Move to a project", Icons.Rounded.DriveFileMove) { move = true }; item("Delete", Icons.Rounded.Delete) { kill = true } } }
    }, snack = snack, subtitle = modeName(s.mode), fab = { FloatingActionButton({ add = s.root.id }) { Icon(Icons.Rounded.Add, "Add element") } }) { p ->
        val preview: @Composable (Modifier) -> Unit = { m -> Box(m.padding(16.dp, 4.dp).clip(MaterialTheme.shapes.extraLarge).background(MaterialTheme.colorScheme.surfaceContainerHigh), Alignment.Center) { if (s.root.children.isEmpty()) Text("Nothing here yet. Add an element to start.", Modifier.padding(24.dp), MaterialTheme.colorScheme.onSurfaceVariant); Box(Modifier.touches(live) { edit = it; last = it }.verticalScroll(rememberScrollState())) { ScreenBody(live) } } }
        val tree: @Composable (Modifier) -> Unit = { m -> val rows = flat(s.root); LazyColumn(m, contentPadding = pad(16.dp, 8.dp, 16.dp, 96.dp)) { itemsIndexed(rows, { _, r -> r.n.id }) { i, r -> val k = Elements.find(r.n.type); var menu by remember { mutableStateOf(false) }; BlockRow(i, rows.size, { edit = r.n.id; last = r.n.id }, if (r.depth > 0) ({ menu = true }) else null, if (last == r.n.id && r.depth > 0) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainer) { if (r.depth > 0) Spacer(Modifier.width(14.dp * (r.depth - 1).coerceIn(0, 5))); Icon(IconArt.vector(k.icon), null, tint = LocalFlow.current.afterInk); Column(Modifier.weight(1f)) { Text(r.n.name.ifBlank { if (r.depth == 0) "Whole screen" else k.label }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); val t = r.n.props["text"] ?: r.n.props["items"] ?: if (r.n.name.isNotBlank()) k.label else ""; if (t.isNotBlank()) Text(t, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }; if (r.n.events.isNotEmpty()) Icon(Icons.Rounded.Bolt, "Does something", Modifier.size(18.dp), LocalFlow.current.doInk); if (k.container) IconButton({ add = r.n.id }) { Icon(Icons.Rounded.Add, "Add inside ${label(r.n)}") }
            if (r.depth > 0) Box { IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "More for ${label(r.n)}") }; DropdownMenu(menu, { menu = false }) { val parent = r.parent!!; val sibs = s.root.walk().first { it.id == parent }.children; val above = sibs.getOrNull(r.index - 1)?.takeIf { Elements.find(it.type).container }; val outer = rows.firstOrNull { it.n.id == parent }
                @Composable fun item(l: String, icon: androidx.compose.ui.graphics.vector.ImageVector, f: () -> Unit) = DropdownMenuItem({ Text(l) }, { menu = false; f() }, leadingIcon = { Icon(icon, null) })
                if (r.index > 0) item("Move up", Icons.Rounded.ArrowUpward) { kids(parent, "Move element") { add(r.index - 1, removeAt(r.index)) } }; if (r.index < sibs.lastIndex) item("Move down", Icons.Rounded.ArrowDownward) { kids(parent, "Move element") { add(r.index + 1, removeAt(r.index)) } }
                if (above != null) item("Move into ${label(above)}", Icons.Rounded.SubdirectoryArrowRight) { put(s.root.replace(r.n.id) { null }!!.replace(above.id) { it.copy(children = it.children + r.n) }!!, "Move element") }
                if (outer?.parent != null) item("Move out of ${label(outer.n)}", Icons.Rounded.SubdirectoryArrowLeft) { put(s.root.replace(r.n.id) { null }!!.replace(outer.parent) { x -> x.copy(children = x.children.toMutableList().apply { add(outer.index + 1, r.n) }) }!!, "Move element") }
                HorizontalDivider(); item("Cut", Icons.Rounded.ContentCut) { Clipboard.element = r.n; clip = r.n; put(s.root.replace(r.n.id) { null } ?: s.root, "Cut element") }; item("Copy", Icons.Rounded.ContentCopy) { Clipboard.element = r.n; clip = r.n; scope.launch { snack.showSnackbar("Copied ${label(r.n)}") } }
                clip?.let { c -> item("Paste ${label(c)} below", Icons.Rounded.ContentPaste) { kids(parent, "Paste element") { add(r.index + 1, fresh(c)) } }; if (k.container) item("Paste ${label(c)} inside", Icons.Rounded.ContentPaste) { kids(r.n.id, "Paste element") { add(fresh(c)) } } }
                item("Duplicate", Icons.Rounded.ControlPointDuplicate) { kids(parent, "Duplicate element") { add(r.index + 1, fresh(r.n)) } }
                HorizontalDivider(); listOf("row" to "row", "column" to "column", "card" to "card").forEach { (t, l) -> item("Put in a $l", IconArt.vector(Elements.find(t).icon)) { put(s.root.replace(r.n.id) { UiNode(type = t, props = Elements.find(t).start + if (t == "card") mapOf("width" to "fill") else emptyMap(), children = listOf(it)) }!!, "Wrap element") } }; item("Delete", Icons.Rounded.Delete) { drop(r.n) } } } } } } }
        val side = LocalLayoutDirection.current; BoxWithConstraints(Modifier.fillMaxSize().padding(p.calculateStartPadding(side), p.calculateTopPadding(), p.calculateEndPadding(side), 0.dp)) { CompositionLocalProvider(LocalBottom provides p.calculateBottomPadding()) { if (maxWidth >= 600.dp || maxWidth > maxHeight) Row(Modifier.fillMaxSize()) { preview(Modifier.weight(1f).fillMaxHeight().padding(bottom = 12.dp + p.calculateBottomPadding())); tree(Modifier.weight(1f).fillMaxHeight()) } else Column(Modifier.fillMaxSize()) { preview(Modifier.weight(.45f).fillMaxWidth()); tree(Modifier.weight(.55f).fillMaxWidth()) } } }
    }
    add?.let { to -> ModalBottomSheet({ add = null }, sheetState = rememberModalBottomSheetState(true)) { LazyColumn(contentPadding = pad(16.dp, 0.dp, 16.dp, 32.dp)) { Elements.all.groupBy { it.group }.forEach { (g, l) -> item(g) { Heading(g) }; item("$g items") { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { l.forEach { k -> AssistChip({ add = null; val n = k.fresh(); kids(to, "Add ${k.label.lowercase()}") { add(n) }; edit = n.id; last = n.id }, { Text(k.label) }, leadingIcon = { Icon(IconArt.vector(k.icon), null, Modifier.size(18.dp)) }) } } } } } } }
    edit?.let { nid -> val n = s.root.walk().firstOrNull { it.id == nid }; if (n == null) LaunchedEffect(nid) { edit = null } else FullDialog({ edit = null }) { ElementForm(hub, n, nid == s.root.id, { edit = null }, if (nid == s.root.id) null else ({ edit = null; drop(n) })) { x -> put(s.root.replace(nid) { x }!!, "Edit element") } } }
    if (set) FullDialog({ set = false }) { Page("Screen settings", { set = false }, { TextButton({ set = false }) { Text("Done") } }) { p -> Wide(p) { Column(Modifier.verticalScroll(rememberScrollState()).padding(pad(16.dp)), Arrangement.spacedBy(16.dp)) { NameField(s.name, "Screen name") { hub.store.putScreen(s.copy(name = it), "Rename screen") }; Column { ScreenMode.entries.forEachIndexed { i, m -> RadioRow(i, ScreenMode.entries.size, modeName(m), modeText(m), s.mode == m) { hub.store.putScreen(s.copy(mode = m), "Change screen kind") } } }
        if (s.mode != ScreenMode.WIDGET && s.mode != ScreenMode.DREAM) SwitchRow(0, 1, "Back doesn't close it", "Close it with a button or a task instead", null, s.root.props["lockBack"] == "true") { put(s.root.copy(props = if (it) s.root.props + ("lockBack" to "true") else s.root.props - "lockBack"), "Back button") }; OutlinedTextField(s.note, { hub.store.putScreen(s.copy(note = it), "Edit note") }, Modifier.fillMaxWidth(), label = { Text("Note") }, minLines = 2) } } } }
    if (move) MoveDialog(hub, { move = false }) { p -> move = false; hub.store.edit("Move ${s.name}") { it.moved(setOf(id), p.id) }; scope.launch { snack.showSnackbar("Moved to ${p.name}") } }
    if (kill) Confirm("Delete ${s.name}?", "You can undo this.", "Delete", { kill = false }, true) { hub.store.edit("Delete ${s.name}") { it.without(setOf(id)) }; back() }
}
/** Events that come without a value to check. */
private val PLAIN = setOf("tap", "long", "open", "close", "back", "ended", "swipe_left", "swipe_right")
private fun label(n: UiNode) = n.name.ifBlank { Elements.find(n.type).label.lowercase() }

/** A tap finds the smallest element under the finger. Buttons on the preview stay quiet, while dragging still scrolls it. */
private fun Modifier.touches(l: LiveScreen, open: (String) -> Unit) = composed { val now by rememberUpdatedState(open); var at by remember { mutableStateOf(Offset.Zero) }
    onGloballyPositioned { at = it.positionInWindow() }.pointerInput(l) { awaitEachGesture { val d = awaitFirstDown(false, PointerEventPass.Initial); d.consume(); val up = waitForUpOrCancellation(PointerEventPass.Initial); if (up != null) { up.consume(); val p = up.position + at; l.places.filter { it.value.contains(p) }.minByOrNull { it.value.width * it.value.height }?.let { now(it.key) } } } }
}

@Composable private fun ElementForm(hub: Hub, n: UiNode, root: Boolean, back: () -> Unit, del: (() -> Unit)?, set: (UiNode) -> Unit) { val k = Elements.find(n.type); val ev = if (root) (k.events + Elements.PAGE).distinct() else k.events
    Page(n.name.ifBlank { if (root) "Whole screen" else k.label }, back, { if (del != null) IconButton(del) { Icon(Icons.Rounded.Delete, "Delete") }; TextButton(back) { Text("Done") } }) { p -> Wide(p) { Column(Modifier.verticalScroll(rememberScrollState()).padding(pad(16.dp, 4.dp, 16.dp, 48.dp)), Arrangement.spacedBy(16.dp)) {
        About(Elements.LINE[n.type].orEmpty(), "e-${n.type}"); if (!root) OutlinedTextField(n.name, { set(n.copy(name = it)) }, Modifier.fillMaxWidth(), label = { Text("Name") }, placeholder = { Text("So tasks can find it") }, singleLine = true); FieldForm(k.props, n.props, emptyList()) { a, v -> set(n.copy(props = if (v.isEmpty() && k.props.none { it.key == a && it.default.isNotEmpty() }) n.props - a else n.props + (a to v) /* An empty box stays empty, or what it started with would come straight back. */)) }
        ev.forEach { e -> val x = n.events[e]; Column { Heading(Elements.EVENT[e] ?: e) { if (x != null) TextButton({ set(n.copy(events = n.events - e)) }) { Text("Remove") } }; if (x == null) OutlinedButton({ set(n.copy(events = n.events + (e to UiEvent()))) }, Modifier.fillMaxWidth()) { Text("Do something") } else FieldForm(formOf { task("task", "Run task", false); text("cmd", "Send command", hint = "lights=:=on"); switch("close", "Close the screen"); text("var", "Set variable", type = FieldType.VARIABLE, advanced = true); text("val", "To", hint = "%value", advanced = true); if (e !in PLAIN) text("only", if (e == "key") "Only these keys" else if (e == "link") "Only this address" else "Only when the value is", hint = if (e == "key") "back/volume_up" else if (e == "link") "*example.com*" else "Yes", advanced = e != "key" && e != "link"); if (e == "key" || e == "link") switch("hold", if (e == "key") "The key does nothing else" else "Don't open the link") }.first, mapOf("task" to x.taskId.orEmpty(), "cmd" to x.command, "close" to "${x.close}", "var" to x.setVar, "val" to x.setValue, "only" to x.only, "hold" to "${x.hold}"), listOf("value" to "The new value", "element" to "This element's name")) { a, v -> set(n.copy(events = n.events + (e to when (a) { "task" -> x.copy(taskId = v.ifBlank { null }); "cmd" -> x.copy(command = v); "close" -> x.copy(close = truthy(v)); "var" -> x.copy(setVar = v); "only" -> x.copy(only = v); "hold" -> x.copy(hold = truthy(v)); else -> x.copy(setValue = v) }))) } } }
    } } }
}
