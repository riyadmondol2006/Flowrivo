package com.riyadm.flowrivo.ui.pages

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.riyadm.flowrivo.*
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.engine.FlowStatus
import com.riyadm.flowrivo.system.*
import com.riyadm.flowrivo.ui.*
import com.riyadm.flowrivo.ui.widgets.*
import kotlinx.coroutines.launch

fun sentence(hub: Hub, f: FlowDef): String = if (f.trigger.leaves().isEmpty()) "No trigger yet" else Explain.sentence(f.trigger, hub.store.now.task(f.enterTaskId)?.name?.takeIf { !it.equals(f.name, true) }, { hub.triggers.find(it)?.spec }, ::displayNames)

/** Project switcher in the title bar, shared by the three list pages. */
@Composable private fun ListPage(hub: Hub, title: String, fab: @Composable () -> Unit, body: @Composable (Project?, PaddingValues, SnackbarHostState) -> Unit) {
    val w by hub.store.flow.collectAsState(); val nav = LocalNav.current; val v by hub.prefs.version.collectAsState(); val cur = remember(v, w) { w.projects.firstOrNull { it.id == hub.prefs.lastProject } }; var open by remember { mutableStateOf(false) }; var make by remember { mutableStateOf(false) }; var edit by remember { mutableStateOf<Project?>(null) }; var kill by remember { mutableStateOf<Project?>(null) }; val snack = remember { SnackbarHostState() }
    Page(title, null, {
        Box { TextButton({ open = true }) { Icon(IconArt.vector(cur?.icon ?: "folder"), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(cur?.name ?: "All projects", maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 130.dp)); Icon(Icons.Rounded.ArrowDropDown, "Switch project") }
            DropdownMenu(open, { open = false }) { DropdownMenuItem({ Text("All projects") }, { open = false; hub.prefs.lastProject = "" }, leadingIcon = { Icon(Icons.Rounded.Apps, null) }); w.projects.sortedBy { it.order }.forEach { p -> DropdownMenuItem({ Text(p.name) }, { open = false; hub.prefs.lastProject = p.id }, leadingIcon = { Icon(IconArt.vector(p.icon), null) }, trailingIcon = { IconButton({ open = false; edit = p }) { Icon(Icons.Rounded.MoreVert, "Edit ${p.name}") } }) }; HorizontalDivider(); DropdownMenuItem({ Text("New project") }, { open = false; make = true }, leadingIcon = { Icon(Icons.Rounded.Add, null) })
                DropdownMenuItem({ Text("Export as app") }, { open = false; nav.navigate("export/${cur?.id ?: "any"}") }, leadingIcon = { Icon(Icons.Rounded.Android, null) }) } } // Export hook
        IconButton({ nav.navigate("search") }) { Icon(Icons.Rounded.Search, "Search everything") }
    }, fab = fab, snack = snack) { body(cur, it, snack) }
    if (make) AskText("New project", "", "Name", "Create", { make = false }) { n -> val p = Project(name = n, order = w.projects.size); hub.store.edit("New project") { it.copy(projects = it.projects + p) }; hub.prefs.lastProject = p.id }
    edit?.let { p -> var n by remember { mutableStateOf(p.name) }; var ic by remember { mutableStateOf(false) }; AlertDialog({ edit = null }, title = { Text("Edit project") }, text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { OutlinedTextField(n, { n = it }, label = { Text("Name") }, singleLine = true); Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(4.dp)) { listOf("home", "work", "car", "bed", "phone", "music", "light", "health", "flight", "gym", "star", "folder").forEach { k -> FilledTonalIconToggleButton(p.icon == k, { hub.store.edit("Project icon") { x -> x.copy(projects = x.projects.map { if (it.id == p.id) it.copy(icon = k) else it }) }; edit = p.copy(icon = k) }) { Icon(IconArt.vector(k), "Use the $k icon") } } } } }, confirmButton = { TextButton({ hub.store.edit("Rename project") { x -> x.copy(projects = x.projects.map { if (it.id == p.id) it.copy(name = n.trim().ifBlank { p.name }) else it }) }; edit = null }) { Text("Save") } }, dismissButton = { Row { if (p.id != Project.DEFAULT_ID) TextButton({ edit = null; kill = p }) { Text("Delete", color = MaterialTheme.colorScheme.error) }; TextButton({ edit = null }) { Text("Cancel") } } }) }
    kill?.let { p -> Confirm("Delete ${p.name}?", "Its flows, tasks and screens go too. You can undo this.", "Delete", { kill = null }, true) { hub.store.edit("Delete ${p.name}") { x -> x.copy(projects = x.projects.filter { it.id != p.id }, flows = x.flows.filter { it.projectId != p.id }, tasks = x.tasks.filter { it.projectId != p.id }, screens = x.screens.filter { it.projectId != p.id }) }; hub.prefs.lastProject = Project.DEFAULT_ID } }
}

@Composable fun FlowsPage(hub: Hub) {
    val w by hub.store.flow.collectAsState(); val st by hub.engine.status.collectAsState(); val on by hub.engine.running.collectAsState(); val nav = LocalNav.current; val scope = rememberCoroutineScope(); var add by remember { mutableStateOf(false) }; val (sel, open) = rememberPick("flow", w.flows.map { it.id }, w.flows.filter { hub.inProject(it.projectId) }.minByOrNull { it.order }?.id)
    Panes(sel?.let { id -> { key(id) { FlowEditor(hub, id) { open(null) } } } }) {
    val pv by hub.prefs.version.collectAsState(); val some = remember(pv, w) { w.flows.any { hub.inProject(it.projectId) } }
    ListPage(hub, "Flows", { if (some) ExtendedFloatingActionButton(onClick = { add = true }, icon = { Icon(Icons.Rounded.Add, "New flow") }, text = { Text("New flow") }) }) { p, pad, snack ->
        val l = w.flows.filter { p == null || it.projectId == p.id }.sortedBy { it.order }
        fun removed(f: FlowDef) { hub.store.edit("Delete ${f.name}") { x -> x.copy(flows = x.flows.filter { it.id != f.id }) }; scope.launch { if (snack.showSnackbar("Deleted ${f.name}", "Undo", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) hub.store.undo() } }
        Wide(pad) { LazyColumn(contentPadding = pad(16.dp, 4.dp, 16.dp, 104.dp)) {
            if (SafeMode.active(hub)) item { Warn("Flows are paused after repeated crashes", "Resume") { SafeMode.leave(hub) }; Spacer(Modifier.height(12.dp)) } else if (!on && l.isNotEmpty()) item { Warn("Flowrivo is switched off, so nothing will run", "Turn on") { MonitorService.setOn(hub, true) }; Spacer(Modifier.height(12.dp)) }
            listOfNotNull(hub.store.loadProblem, hub.globals.loadProblem).forEach { item { Warn(it); Spacer(Modifier.height(12.dp)) } }
            if (l.isEmpty()) item { Empty(IconArt.vector("flow"), if (w.flows.isEmpty()) "Make your phone do it for you" else "Nothing in this project", "A flow waits for something to happen, such as arriving home, and then runs a task.") { Button({ nav.navigate("recipes") }) { Text("Start from a recipe") }; TextButton({ add = true }) { Text("More ways to start") } } }
            itemsIndexed(l, { _, f -> f.id }) { i, f -> FlowRow(hub, f, st[f.id], i, l.size, sel == f.id, { open(f.id) }, { removed(f) }) }
        } }
    }
    }
    if (add) ModalBottomSheet({ add = false }, sheetState = rememberModalBottomSheetState(true)) { Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 32.dp)) { val go = { r: String -> add = false; nav.navigate(r) }; ItemRow(0, 4, "Build your own", "Pick a trigger, then a task", Icons.Rounded.Edit, { add = false; open(newFlow(hub, w.projects.firstOrNull { it.id == hub.prefs.lastProject })) }, LocalFlow.current.whenInk); ItemRow(1, 4, "Start from a recipe", "Ready-made flows to fill in", Icons.Rounded.MenuBook, { go("recipes") }, LocalFlow.current.whenInk); ItemRow(2, 4, "Describe it", "AI drafts it with your own key, you review it", Icons.Rounded.AutoAwesome, { go("draft") }, LocalFlow.current.whenInk); ItemRow(3, 4, "Import a file", "From Flowrivo or Tasker", Icons.Rounded.FileOpen, { go("import") }, LocalFlow.current.whenInk) } }
}
private fun Hub.inProject(id: String) = store.now.projects.none { it.id == prefs.lastProject } || id == prefs.lastProject
/** What the list has open. Side by side it's kept here and starts on [first]; on a phone opening goes to a page of its own. */
@Composable fun rememberPick(route: String, ids: List<String>, first: String?): Pair<String?, (String?) -> Unit> { val nav = LocalNav.current; val two = twoPanes(); var sel by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }; return (if (two) sel?.takeIf { it in ids } ?: first else null) to { id -> if (two) sel = id else if (id != null) nav.navigate("$route/$id") } }
private fun newFlow(hub: Hub, p: Project?): String { val f = FlowDef(name = "New flow", projectId = p?.id ?: Project.DEFAULT_ID, enabled = false, order = hub.store.now.flows.size); hub.store.putFlow(f, "New flow"); return f.id }

@Composable private fun FlowRow(hub: Hub, f: FlowDef, s: FlowStatus?, i: Int, n: Int, picked: Boolean, open: () -> Unit, remove: () -> Unit) {
    var menu by remember { mutableStateOf(false) }; val live = s?.active == true; val c = LocalFlow.current; val bg by animateColorAsState(if (live) MaterialTheme.colorScheme.primaryContainer else if (picked) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainer, label = "flow"); val nav = LocalNav.current; val problem = s?.problems?.firstOrNull()
    BlockRow(i, n, open, { menu = true }, bg, if (picked && live) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, blockShape(i, n)) else Modifier) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Text(f.name, Modifier.weight(1f, false), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); if (live) Badge("Active", c.doInk, MaterialTheme.colorScheme.onPrimary); if (f.needsReview) Badge("Review", c.whenFill, MaterialTheme.colorScheme.onTertiaryContainer) }
            Text(remember(f, hub.store.now) { sentence(hub, f) }, style = MaterialTheme.typography.bodyMedium, color = if (live) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (f.enabled && problem != null) Text(problem.problem, style = MaterialTheme.typography.labelMedium, color = c.bad, maxLines = 2) else if (f.enabled && s != null && s.lastRunAt > 0) Text("Ran ${ago(s.lastRunAt)}", style = MaterialTheme.typography.labelMedium, color = if (live) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(f.enabled, { x -> if (x && f.trigger.leaves().isEmpty()) open() else hub.store.edit(if (x) "Turn on ${f.name}" else "Turn off ${f.name}") { w -> w.copy(flows = w.flows.map { if (it.id == f.id) it.copy(enabled = x, needsReview = if (x) false else it.needsReview) else it }) } }, Modifier.semantics { contentDescription = "${f.name} on or off" })
        DropdownMenu(menu, { menu = false }) { DropdownMenuItem({ Text("Run now") }, { menu = false; hub.store.now.task(f.enterTaskId)?.let { hub.launch(RunRequest(it, source = "Manual", flowId = f.id)) } }, enabled = f.enterTaskId != null, leadingIcon = { Icon(Icons.Rounded.PlayArrow, null) }); DropdownMenuItem({ Text("Duplicate") }, { menu = false; hub.store.putFlow(f.copy(id = newId(), name = f.name + " copy", enabled = false, order = f.order + 1), "Duplicate flow") }, leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) }); DropdownMenuItem({ Text("Share") }, { menu = false; Sharing.send(hub, hub.backups.export(listOf(f), emptyList(), title = f.name)) }, leadingIcon = { Icon(Icons.Rounded.Share, null) }); DropdownMenuItem({ Text("Earlier versions") }, { menu = false; nav.navigate("history/${f.id}") }, leadingIcon = { Icon(Icons.Rounded.History, null) }); if (i > 0) DropdownMenuItem({ Text("Move up") }, { menu = false; hub.store.edit("Move flow") { w -> w.copy(flows = move(w.flows.sortedBy { it.order }, { it.id }, f.id) { x, o -> x.copy(order = o) }) } }, leadingIcon = { Icon(Icons.Rounded.ArrowUpward, null) }); DropdownMenuItem({ Text("Delete") }, { menu = false; remove() }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }) }
    }
}
private fun <T> move(l: List<T>, id: (T) -> String, me: String, set: (T, Int) -> T): List<T> { val m = l.toMutableList(); val i = m.indexOfFirst { id(it) == me }; if (i > 0) m.add(i - 1, m.removeAt(i)); return m.mapIndexed { k, x -> set(x, k) } }

@Composable fun TasksPage(hub: Hub) {
    val w by hub.store.flow.collectAsState(); val live by hub.log.live.collectAsState(); val scope = rememberCoroutineScope(); val (sel, open) = rememberPick("task", w.tasks.map { it.id }, w.tasks.filter { hub.inProject(it.projectId) }.minByOrNull { it.order }?.id)
    Panes(sel?.let { id -> { key(id) { TaskEditor(hub, id) { open(null) } } } }) {
    ListPage(hub, "Tasks", { ExtendedFloatingActionButton(onClick = { val t = TaskDef(name = "New task", projectId = w.projects.firstOrNull { it.id == hub.prefs.lastProject }?.id ?: Project.DEFAULT_ID, order = w.tasks.size); hub.store.putTask(t, "New task"); open(t.id) }, icon = { Icon(Icons.Rounded.Add, "New task") }, text = { Text("New task") }) }) { p, pad, snack ->
        val l = w.tasks.filter { p == null || it.projectId == p.id }.sortedBy { it.order }
        Wide(pad) { LazyColumn(contentPadding = pad(16.dp, 4.dp, 16.dp, 104.dp)) {
            if (l.isEmpty()) item { Empty(IconArt.vector("bolt"), "No tasks yet", "A task is a list of steps. Run it by hand, from a widget or tile, or let a flow start it.") }
            itemsIndexed(l, { _, t -> t.id }) { i, t -> val run = live.values.firstOrNull { it.taskId == t.id }; val users = w.flows.count { it.enterTaskId == t.id || it.exitTaskId == t.id }; var menu by remember { mutableStateOf(false) }; var kill by remember { mutableStateOf(false) }
                BlockRow(i, l.size, { open(t.id) }, { menu = true }, if (sel == t.id) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainer) {
                    Icon(IconArt.vector(t.icon), null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { Text(t.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(if (run != null) "Running" else listOfNotNull(if (t.steps.isEmpty()) "Empty" else many(t.steps.size, "step"), if (users > 0) "used by ${many(users, "flow")}" else null, if (t.asAction) "in your action list" else null).joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (run != null) IconButton({ hub.runner.stop(run.id) }) { Icon(Icons.Rounded.Stop, "Stop ${t.name}", tint = MaterialTheme.colorScheme.error) } else FilledTonalIconButton({ hub.launch(RunRequest(t)) }, enabled = t.steps.isNotEmpty()) { Icon(Icons.Rounded.PlayArrow, "Run ${t.name}") }
                    DropdownMenu(menu, { menu = false }) { DropdownMenuItem({ Text("Duplicate") }, { menu = false; hub.store.putTask(t.copy(id = newId(), name = t.name + " copy", order = t.order + 1), "Duplicate task") }, leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) }); DropdownMenuItem({ Text("Add to home screen") }, { menu = false; runCatching { Shortcuts.pin(hub, t, null, null) }.onFailure { e -> scope.launch { snack.showSnackbar(e.message.orEmpty()) } } }, leadingIcon = { Icon(Icons.Rounded.AddToHomeScreen, null) }); DropdownMenuItem({ Text("Share") }, { menu = false; Sharing.send(hub, hub.backups.export(emptyList(), listOf(t), title = t.name)) }, leadingIcon = { Icon(Icons.Rounded.Share, null) }); if (i > 0) DropdownMenuItem({ Text("Move up") }, { menu = false; hub.store.edit("Move task") { x -> x.copy(tasks = move(x.tasks.sortedBy { it.order }, { it.id }, t.id) { a, o -> a.copy(order = o) }) } }, leadingIcon = { Icon(Icons.Rounded.ArrowUpward, null) }); DropdownMenuItem({ Text("Delete") }, { menu = false; kill = true }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }) }
                }
                val del = { hub.store.edit("Delete ${t.name}") { x -> x.copy(tasks = x.tasks.filter { it.id != t.id }, flows = x.flows.map { f -> f.copy(enterTaskId = f.enterTaskId.takeIf { it != t.id }, exitTaskId = f.exitTaskId.takeIf { it != t.id }) }) }; scope.launch { if (snack.showSnackbar("Deleted ${t.name}", "Undo", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) hub.store.undo() }; Unit }
                if (kill) { if (users > 0) Confirm("Delete ${t.name}?", "$users ${if (users == 1) "flow uses" else "flows use"} it and will have nothing to run.", "Delete", { kill = false }, true, del) else LaunchedEffect(Unit) { kill = false; del() } }
            }
        } }
    } }
}

@Composable fun ScreensPage(hub: Hub) {
    val nav = LocalNav.current; val w by hub.store.flow.collectAsState(); val scope = rememberCoroutineScope(); var add by remember { mutableStateOf(false) }; val (sel, open) = rememberPick("screen", w.screens.map { it.id }, w.screens.filter { hub.inProject(it.projectId) }.minByOrNull { it.order }?.id)
    Panes(sel?.let { id -> { key(id) { Designer(hub, id) { open(null) } } } }) {
    ListPage(hub, "Screens", { ExtendedFloatingActionButton(onClick = { add = true }, icon = { Icon(Icons.Rounded.Add, "New screen") }, text = { Text("New screen") }) }) { p, pad, snack ->
        val l = w.screens.filter { p == null || it.projectId == p.id }.sortedBy { it.order }
        Wide(pad) { LazyColumn(contentPadding = pad(16.dp, 4.dp, 16.dp, 104.dp)) {
            if (l.isEmpty()) item { Empty(IconArt.vector("widgets"), "Design your own screens", "Dialogs, floating panels, full pages, widgets and screen savers, with buttons that run your tasks.") }
            itemsIndexed(l, { _, s -> s.id }) { i, s -> BlockRow(i, l.size, { open(s.id) }, color = if (sel == s.id) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainer) { Icon(IconArt.vector(modeIcon(s.mode)), null, tint = LocalFlow.current.afterInk); Column(Modifier.weight(1f)) { Text(s.name, style = MaterialTheme.typography.titleMedium); Text("${modeName(s.mode)}, ${many(s.root.walk().count() - 1, "element")}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                FilledTonalIconButton({ scope.launch { runCatching { if (s.mode == ScreenMode.WIDGET) Widgets.update(hub, s, emptyMap(), true) else hub.screens.show(s, s.mode, emptyMap(), "", "", "", "", false, true, null) { m, n -> throw StepFailure(m, n) } }.onFailure { snack.showSnackbar(it.message.orEmpty()) } } }) { Icon(if (s.mode == ScreenMode.WIDGET) Icons.Rounded.AddToHomeScreen else Icons.Rounded.PlayArrow, if (s.mode == ScreenMode.WIDGET) "Add ${s.name} to home screen" else "Show ${s.name}") }
                var m by remember { mutableStateOf(false) }; Box { IconButton({ m = true }) { Icon(Icons.Rounded.MoreVert, "More for ${s.name}") }; DropdownMenu(m, { m = false }) { DropdownMenuItem({ Text("Duplicate") }, { m = false; hub.store.putScreen(s.copy(id = newId(), name = s.name + " copy"), "Duplicate screen") }); DropdownMenuItem({ Text("Share") }, { m = false; Sharing.send(hub, hub.backups.export(emptyList(), emptyList(), listOf(s), s.name)) }); DropdownMenuItem({ Text("Earlier versions") }, { m = false; nav.navigate("history/${s.id}") }); DropdownMenuItem({ Text("Delete") }, { m = false; hub.store.edit("Delete ${s.name}") { x -> x.copy(screens = x.screens.filter { it.id != s.id }) }; scope.launch { if (snack.showSnackbar("Deleted ${s.name}", "Undo", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) hub.store.undo() } }) } } } }
        } }
    } }
    if (add) ModalBottomSheet({ add = false }, sheetState = rememberModalBottomSheetState(true)) { Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 32.dp)) { ScreenMode.entries.forEachIndexed { i, m -> ItemRow(i, ScreenMode.entries.size, modeName(m), modeText(m), IconArt.vector(modeIcon(m)), { add = false; val s = ScreenDef(name = "New ${modeName(m).lowercase()}", mode = m, projectId = w.projects.firstOrNull { it.id == hub.prefs.lastProject }?.id ?: Project.DEFAULT_ID, order = w.screens.size, root = UiNode(type = "column", props = mapOf("padding" to if (m == ScreenMode.WIDGET) "4" else "20", "gap" to "12", "width" to "fill"), children = listOf(UiNode(type = "text", name = "Title", props = mapOf("text" to "Hello", "size" to "22", "weight" to "bold"))))); hub.store.putScreen(s, "New screen"); open(s.id) }, LocalFlow.current.afterInk) } } }
}
fun modeName(m: ScreenMode) = when (m) { ScreenMode.FULLSCREEN -> "Full page"; ScreenMode.DIALOG -> "Dialog"; ScreenMode.OVERLAY -> "Floating panel"; ScreenMode.SHEET -> "Bottom sheet"; ScreenMode.WIDGET -> "Widget"; ScreenMode.DREAM -> "Screen saver" }
fun modeText(m: ScreenMode) = when (m) { ScreenMode.FULLSCREEN -> "Covers everything"; ScreenMode.DIALOG -> "A box in the middle"; ScreenMode.OVERLAY -> "Stays on top of other apps"; ScreenMode.SHEET -> "Slides up from below"; ScreenMode.WIDGET -> "Lives on your home screen"; ScreenMode.DREAM -> "Shows while charging" }
fun modeIcon(m: ScreenMode) = when (m) { ScreenMode.FULLSCREEN -> "screen"; ScreenMode.DIALOG -> "chat"; ScreenMode.OVERLAY -> "swap"; ScreenMode.SHEET -> "upload"; ScreenMode.WIDGET -> "widgets"; ScreenMode.DREAM -> "moon" }

@Composable fun SearchPage(hub: Hub, back: () -> Unit) { val w by hub.store.flow.collectAsState(); val nav = LocalNav.current; var q by remember { mutableStateOf("") }
    Page("Search", back) { p -> Wide(p) { Column { SearchField(q, { q = it }, "Names, steps, notes, values", Modifier.padding(16.dp, 4.dp)); if (q.length < 2) { Empty(Icons.Rounded.Search, "Find anything you made", "Type two letters or more to look through flows, tasks, screens and the values inside them."); return@Column }; fun h(vararg s: String) = s.any { it.contains(q, true) }
        val r = w.flows.filter { h(it.name, it.note, *it.tags.toTypedArray(), sentence(hub, it)) }.map { Triple("flow/${it.id}", it.name, "flow" to sentence(hub, it)) } + w.tasks.mapNotNull { t -> if (h(t.name, t.note, *t.tags.toTypedArray())) Triple("task/${t.id}", t.name, "bolt" to "Task") else t.steps.withIndex().firstOrNull { (_, s) -> h(s.label, hub.actions.find(s.type)?.spec?.title.orEmpty(), *s.args.values.toTypedArray()) }?.let { (i, s) -> Triple("task/${t.id}", t.name, "bolt" to "Step ${i + 1}: ${s.label.ifBlank { hub.actions.find(s.type)?.spec?.title ?: Blocks.title(s) }}") } } + w.screens.filter { h(it.name) || it.root.walk().any { n -> h(n.name, *n.props.values.toTypedArray()) } }.map { Triple("screen/${it.id}", it.name, "widgets" to modeName(it.mode)) }
        LazyColumn(contentPadding = pad(16.dp)) { if (r.isEmpty()) item { Empty(Icons.Rounded.SearchOff, "Nothing matches", "Search looks at names, steps, labels and the values inside them.") }; itemsIndexed(r) { i, (to, n, s) -> ItemRow(i, r.size, n, s.second, IconArt.vector(s.first), { nav.navigate(to) }) } } } } } }
