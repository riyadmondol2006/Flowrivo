package com.riyadm.flowrivo.ui.pages

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.screens.*
import com.riyadm.flowrivo.system.Widgets
import com.riyadm.flowrivo.ui.*
import com.riyadm.flowrivo.ui.widgets.*
import kotlinx.coroutines.launch

private data class Row1(val n: UiNode, val depth: Int, val parent: String?, val index: Int)
private fun flat(n: UiNode, d: Int = 0, p: String? = null, i: Int = 0): List<Row1> = listOf(Row1(n, d, p, i)) + n.children.flatMapIndexed { k, c -> flat(c, d + 1, n.id, k) }

/** Live preview on top, element tree below; side by side when there's room. */
@Composable fun Designer(hub: Hub, id: String, back: () -> Unit) {
    val w by hub.store.flow.collectAsState(); val s = w.screens.firstOrNull { it.id == id }; val undo by hub.store.undoLabel.collectAsState(); val redo by hub.store.redoLabel.collectAsState(); val scope = rememberCoroutineScope(); val snack = remember { SnackbarHostState() }; if (s == null) { LaunchedEffect(Unit) { back() }; return }
    var add by remember { mutableStateOf<String?>(null) }; var edit by remember { mutableStateOf<String?>(null) }; var set by remember { mutableStateOf(false) }; fun put(r: UiNode, l: String) = hub.store.putScreen(s.copy(root = r), l)
    fun move(r: Row1, by: Int) { val p = s.root.walk().firstOrNull { it.id == r.parent } ?: return; val k = p.children.toMutableList(); val j = r.index + by; if (j !in k.indices) return; k.add(j, k.removeAt(r.index)); put(s.root.replace(p.id) { it.copy(children = k) }!!, "Move element") }
    val live = remember(s) { LiveScreen(hub, s, emptyMap()) }
    Page(s.name, back, { IconButton({ hub.store.undo() }, enabled = undo != null) { Icon(Icons.Rounded.Undo, "Undo") }; IconButton({ hub.store.redo() }, enabled = redo != null) { Icon(Icons.Rounded.Redo, "Redo") }; IconButton({ scope.launch { runCatching { if (s.mode == ScreenMode.WIDGET) Widgets.update(hub, s, emptyMap(), true) else hub.screens.show(s, s.mode, emptyMap(), "", "", "", "", false, true, null) { m, n -> throw StepFailure(m, n) } }.onFailure { snack.showSnackbar(it.message.orEmpty()) } } }) { Icon(Icons.Rounded.PlayArrow, "Show it") }; IconButton({ set = true }) { Icon(Icons.Rounded.Tune, "Screen settings") } }, snack = snack, subtitle = modeName(s.mode), fab = { FloatingActionButton({ add = s.root.id }) { Icon(Icons.Rounded.Add, "Add element") } }) { p ->
        val preview: @Composable (Modifier) -> Unit = { m -> Box(m.padding(16.dp, 4.dp).clip(MaterialTheme.shapes.extraLarge).background(MaterialTheme.colorScheme.surfaceContainerHigh), Alignment.Center) { Box(Modifier.verticalScroll(rememberScrollState())) { ScreenBody(live) } } }
        val tree: @Composable (Modifier) -> Unit = { m -> val rows = flat(s.root); LazyColumn(m, contentPadding = pad(16.dp, 8.dp, 16.dp, 96.dp)) { itemsIndexed(rows, { _, r -> r.n.id }) { i, r -> val k = Elements.find(r.n.type); var menu by remember { mutableStateOf(false) }; BlockRow(i, rows.size, { edit = r.n.id }, { menu = true }) { if (r.depth > 0) Spacer(Modifier.width(14.dp * (r.depth - 1).coerceIn(0, 5))); Icon(IconArt.vector(k.icon), null, tint = LocalFlow.current.afterInk); Column(Modifier.weight(1f)) { Text(r.n.name.ifBlank { if (r.depth == 0) "Whole screen" else k.label }, style = MaterialTheme.typography.titleMedium, maxLines = 1); val t = r.n.props["text"] ?: r.n.props["items"] ?: if (r.n.name.isNotBlank()) k.label else ""; if (t.isNotBlank()) Text(t, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }; if (r.n.events.isNotEmpty()) Icon(Icons.Rounded.Bolt, "Does something", Modifier.size(18.dp), LocalFlow.current.doInk); if (k.container) IconButton({ add = r.n.id }) { Icon(Icons.Rounded.Add, "Add inside ${r.n.name.ifBlank { k.label }}") }
            if (r.depth > 0) Box { IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "More for ${r.n.name.ifBlank { k.label }}") }; DropdownMenu(menu, { menu = false }) { DropdownMenuItem({ Text("Move up") }, { menu = false; move(r, -1) }); DropdownMenuItem({ Text("Move down") }, { menu = false; move(r, 1) }); DropdownMenuItem({ Text("Duplicate") }, { menu = false; fun fresh(n: UiNode): UiNode = n.copy(id = newId(), children = n.children.map(::fresh))
 put(s.root.replace(r.parent!!) { x -> x.copy(children = x.children.toMutableList().apply { add(r.index + 1, fresh(r.n)) }) }!!, "Duplicate element") }); DropdownMenuItem({ Text("Put in a row") }, { menu = false; put(s.root.replace(r.n.id) { UiNode(type = "row", children = listOf(it)) }!!, "Wrap element") }); DropdownMenuItem({ Text("Put in a card") }, { menu = false; put(s.root.replace(r.n.id) { UiNode(type = "card", props = mapOf("padding" to "16", "width" to "fill"), children = listOf(it)) }!!, "Wrap element") }); DropdownMenuItem({ Text("Delete") }, { menu = false; put(s.root.replace(r.n.id) { null } ?: s.root, "Delete element") }) } } } } } }
        val side = LocalLayoutDirection.current; BoxWithConstraints(Modifier.fillMaxSize().padding(p.calculateStartPadding(side), p.calculateTopPadding(), p.calculateEndPadding(side), 0.dp)) { CompositionLocalProvider(LocalBottom provides p.calculateBottomPadding()) { if (maxWidth >= 600.dp) Row(Modifier.fillMaxSize()) { preview(Modifier.weight(1f).fillMaxHeight().padding(bottom = 12.dp + p.calculateBottomPadding())); tree(Modifier.weight(1f).fillMaxHeight()) } else Column(Modifier.fillMaxSize()) { preview(Modifier.weight(.45f).fillMaxWidth()); tree(Modifier.weight(.55f).fillMaxWidth()) } } }
    }
    add?.let { to -> ModalBottomSheet({ add = null }, sheetState = rememberModalBottomSheetState(true)) { LazyColumn(contentPadding = pad(16.dp, 0.dp, 16.dp, 32.dp)) { Elements.all.groupBy { it.group }.forEach { (g, l) -> item(g) { Heading(g) }; item("$g items") { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { l.forEach { k -> AssistChip({ add = null; val n = UiNode(type = k.id, props = k.start); put(s.root.replace(to) { it.copy(children = it.children + n) }!!, "Add ${k.label.lowercase()}"); edit = n.id }, { Text(k.label) }, leadingIcon = { Icon(IconArt.vector(k.icon), null, Modifier.size(18.dp)) }) } } } } } } }
    edit?.let { nid -> val n = s.root.walk().firstOrNull { it.id == nid }; if (n == null) edit = null else FullDialog({ edit = null }) { ElementForm(hub, n, nid == s.root.id, { edit = null }) { x -> put(s.root.replace(nid) { x }!!, "Edit element") } } }
    if (set) FullDialog({ set = false }) { Page("Screen settings", { set = false }, { TextButton({ set = false }) { Text("Done") } }) { p -> Wide(p) { Column(Modifier.verticalScroll(rememberScrollState()).padding(pad(16.dp)), Arrangement.spacedBy(16.dp)) { NameField(s.name, "Screen name") { hub.store.putScreen(s.copy(name = it), "Rename screen") }; Column { ScreenMode.entries.forEachIndexed { i, m -> RadioRow(i, ScreenMode.entries.size, modeName(m), modeText(m), s.mode == m) { hub.store.putScreen(s.copy(mode = m), "Change screen kind") } } } } } } }
}

@Composable private fun ElementForm(hub: Hub, n: UiNode, root: Boolean, back: () -> Unit, set: (UiNode) -> Unit) { val k = Elements.find(n.type); val ev = if (root) k.events + listOf("open", "close", "back") else k.events
    Page(n.name.ifBlank { k.label }, back, { TextButton(back) { Text("Done") } }) { p -> Wide(p) { Column(Modifier.verticalScroll(rememberScrollState()).padding(pad(16.dp, 4.dp, 16.dp, 48.dp)), Arrangement.spacedBy(16.dp)) {
        OutlinedTextField(n.name, { set(n.copy(name = it)) }, Modifier.fillMaxWidth(), label = { Text("Name") }, placeholder = { Text("So tasks can find it") }, singleLine = true); FieldForm(k.props, n.props, emptyList()) { a, v -> set(n.copy(props = if (v.isEmpty()) n.props - a else n.props + (a to v))) }
        ev.forEach { e -> val x = n.events[e]; Column { Heading(Elements.EVENT[e] ?: e) { if (x != null) TextButton({ set(n.copy(events = n.events - e)) }) { Text("Remove") } }; if (x == null) OutlinedButton({ set(n.copy(events = n.events + (e to UiEvent()))) }, Modifier.fillMaxWidth()) { Text("Do something") } else FieldForm(formOf { task("task", "Run task", false); text("cmd", "Send command", hint = "lights=:=on"); switch("close", "Close the screen"); text("var", "Set variable", type = FieldType.VARIABLE, advanced = true); text("val", "To", hint = "%value", advanced = true) }.first, mapOf("task" to x.taskId.orEmpty(), "cmd" to x.command, "close" to "${x.close}", "var" to x.setVar, "val" to x.setValue), listOf("value" to "The new value", "element" to "This element's name")) { a, v -> set(n.copy(events = n.events + (e to when (a) { "task" -> x.copy(taskId = v.ifBlank { null }); "cmd" -> x.copy(command = v); "close" -> x.copy(close = truthy(v)); "var" -> x.copy(setVar = v); else -> x.copy(setValue = v) }))) } } }
    } } }
}
