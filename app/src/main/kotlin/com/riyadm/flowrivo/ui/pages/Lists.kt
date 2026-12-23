package com.riyadm.flowrivo.ui.pages

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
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
import sh.calvin.reorderable.ReorderableItem

fun sentence(hub: Hub, f: FlowDef): String = if (f.trigger.leaves().isEmpty()) "No trigger yet" else Explain.sentence(f.trigger, hub.store.now.task(f.enterTaskId)?.name?.takeIf { !it.equals(f.name, true) }, { hub.triggers.find(it)?.spec }, ::displayNames)

/** Name, icon, order and contents of one project. */
@Composable private fun ProjectDialog(hub: Hub, id: String, close: () -> Unit, kill: () -> Unit) {
    val w by hub.store.flow.collectAsState(); val p = w.projects.firstOrNull { it.id == id } ?: return close(); var n by kept { p.name }; val l = w.projects.sortedBy { it.order }; val at = l.indexOfFirst { it.id == id }
    fun put(label: String, f: (Project) -> Project) = hub.store.edit(label) { x -> x.copy(projects = x.projects.map { if (it.id == id) f(it) else it }) }
    val save = { if (n.isNotBlank() && n.trim() != p.name) put("Rename project") { it.copy(name = n.trim()) }; close() }
    AlertDialog(save, title = { Text("Edit project") }, text = { Calm(); Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(n, { n = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) { listOf("home", "work", "car", "bed", "phone", "music", "light", "health", "flight", "gym", "star", "folder").forEach { k -> FilledTonalIconToggleButton(p.icon == k, { put("Project icon") { it.copy(icon = k) } }, Modifier.minimumInteractiveComponentSize()) { Icon(IconArt.vector(k), "Use the $k icon") } } }
        OutlinedTextField(p.note, { v -> put("Project note") { it.copy(note = v) } }, Modifier.fillMaxWidth(), label = { Text("Note") }, maxLines = 4)
        Column { val c = MaterialTheme.colorScheme.surfaceContainerHighest; val room = androidx.compose.ui.platform.LocalDensity.current.fontScale <= 1.3f /* Very large words need the space more than the pictures do. */; ItemRow(0, 3, "Share this project", "Its flows, tasks and screens in one file", Icons.Rounded.Share.takeIf { room }, { save(); shareProject(hub, p) }, color = c); ItemRow(1, 3, "Order", "${at + 1} of ${l.size}", Icons.Rounded.SwapVert.takeIf { room }, null, color = c) { fun go(by: Int) = hub.store.edit("Move project") { x -> val o = x.projects.sortedBy { it.order }.toMutableList(); o.add(at + by, o.removeAt(at)); x.copy(projects = o.mapIndexed { i, y -> y.copy(order = i) }) }
            IconButton({ go(-1) }, enabled = at > 0) { Icon(Icons.Rounded.ArrowUpward, "Move up") }; IconButton({ go(1) }, enabled = at < l.lastIndex) { Icon(Icons.Rounded.ArrowDownward, "Move down") } }
            val cx = LocalContext.current; fun lock(on: Boolean) = if (on && !ProjectLock.possible(cx)) android.widget.Toast.makeText(cx, "Set a screen lock in Android's settings first", android.widget.Toast.LENGTH_LONG).show() else { ProjectLock.open.value += id; put(if (on) "Lock project" else "Unlock project") { it.copy(locked = on) } }
            SwitchRow(2, 3, "Lock this project", "Opens with your fingerprint or the phone's PIN", IconArt.vector("lock").takeIf { room }, p.locked, c, ::lock) }
    } }, confirmButton = { TextButton(save, enabled = n.isNotBlank()) { Text("Done") } }, dismissButton = if (id != Project.DEFAULT_ID) ({ TextButton({ close(); kill() }) { Text("Delete", color = MaterialTheme.colorScheme.error) } }) else null)
}
/** The file carries the project itself too, so it arrives as a project on the other side. */
private fun shareProject(hub: Hub, p: Project) { val w = hub.store.now; val id = if (p.id == Project.DEFAULT_ID) newId() else p.id; val b = hub.backups.export(w.flows.filter { it.projectId == p.id }, w.tasks.filter { it.projectId == p.id }, w.screens.filter { it.projectId == p.id }, p.name); Sharing.send(hub, b.copy(projects = listOf(p.copy(id = id, order = 0, locked = false)), flows = b.flows.map { it.copy(projectId = id) }, tasks = b.tasks.map { it.copy(projectId = id) }, screens = b.screens.map { it.copy(projectId = id) })) }

private val SORTS = listOf("order" to "My own order", "name" to "Name", "new" to "Newest first", "recent" to "Last run")

/** What the three list pages share: the project switcher, sorting, and a bar of its own while rows are ticked. */
@Composable private fun ListPage(hub: Hub, title: String, kind: String, picked: Picked, all: List<String>, snack: SnackbarHostState, canAdd: Boolean, add: () -> Unit, one: @Composable ColumnScope.(String, () -> Unit) -> Unit = { _, _ -> }, body: @Composable (Project?, PaddingValues) -> Unit) {
    val w by hub.store.flow.collectAsState(); val nav = LocalNav.current; val host = lockHost(); val opened by ProjectLock.open.collectAsState(); val v by hub.prefs.version.collectAsState(); val cur = remember(v, w) { w.projects.firstOrNull { it.id == hub.prefs.lastProject } }; val sort = remember(v) { hub.prefs.sortBy }; var open by remember { mutableStateOf(false) }; var more by remember { mutableStateOf(false) }; var make by kept { false }; var edit by kept { "" }; var kill by kept { "" }
    val scope = rememberCoroutineScope(); /* A big button would cover most of a window this low, so it goes in the title bar. */ val low = androidx.compose.ui.platform.LocalWindowInfo.current.containerDpSize.height < 360.dp; val slim = androidx.compose.ui.platform.LocalWindowInfo.current.containerDpSize.width < 380.dp; val tiny = androidx.compose.ui.platform.LocalWindowInfo.current.containerDpSize.width < 340.dp
    val shut = cur != null && cur.locked && cur.id !in opened
    androidx.activity.compose.BackHandler(picked.on) { picked.clear() }
    Page(if (picked.on) "${picked.ids.size} selected" else title, if (picked.on) picked::clear else null, {
        if (picked.on) PickActions(hub, picked, all, kind, snack, scope, one) else {
        Box { TextButton({ open = true }, contentPadding = PaddingValues(if (slim) 8.dp else 12.dp, 8.dp)) { if (!tiny) { Icon(IconArt.vector(cur?.icon ?: "folder"), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }; Text(cur?.name ?: if (slim) "All" else "All projects", maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = if (slim) 64.dp else 130.dp)); Icon(Icons.Rounded.ArrowDropDown, "Switch project") }
            DropdownMenu(open, { open = false }) { DropdownMenuItem({ Text("All projects") }, { open = false; hub.prefs.lastProject = "" }, leadingIcon = { Icon(Icons.Rounded.Apps, null) }); w.projects.sortedBy { it.order }.forEach { p -> val shut = p.locked && p.id !in opened; DropdownMenuItem({ Text(p.name) }, { open = false; if (shut) ProjectLock.ask(host, p) { hub.prefs.lastProject = p.id } else hub.prefs.lastProject = p.id }, leadingIcon = { Icon(IconArt.vector(p.icon), null) }, trailingIcon = { if (shut) Icon(IconArt.vector("lock"), "Locked", Modifier.padding(horizontal = 12.dp)) else IconButton({ open = false; edit = p.id }) { Icon(Icons.Rounded.Edit, "Edit ${p.name}") } }) }; HorizontalDivider(); DropdownMenuItem({ Text("New project") }, { open = false; make = true }, leadingIcon = { Icon(Icons.Rounded.Add, null) })
                DropdownMenuItem({ Text("Export as app") }, { open = false; nav.navigate("export/${cur?.id ?: "any"}") }, leadingIcon = { Icon(Icons.Rounded.Android, null) }) } } // Export hook
        if (low && canAdd && !shut) IconButton(add) { Icon(Icons.Rounded.Add, "New $kind") }
        IconButton({ nav.navigate("search") }) { Icon(Icons.Rounded.Search, "Search everything") }
        Box { IconButton({ more = true }) { Icon(Icons.Rounded.MoreVert, "Sort and select") }; DropdownMenu(more, { more = false }) { Text("Sort by", Modifier.padding(16.dp, 8.dp), MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall); SORTS.filter { kind != "screen" || it.first != "recent" }.forEach { (k, t) -> DropdownMenuItem({ Text(t) }, { more = false; hub.prefs.sortBy = k }, Modifier.semantics { selected = sort == k }, leadingIcon = { if (sort == k) Icon(Icons.Rounded.Check, null) }) }; if (kind == "task") { HorizontalDivider(); DropdownMenuItem({ Text("Run one action") }, { more = false; nav.navigate("one") }, leadingIcon = { Icon(Icons.Rounded.PlayCircle, null) }) }; if (all.isNotEmpty()) { HorizontalDivider(); DropdownMenuItem({ Text("Select all") }, { more = false; picked.all(all) }, leadingIcon = { Icon(Icons.Rounded.SelectAll, null) }) } } }
    } }, fab = { if (!picked.on && canAdd && !low && !shut) ExtendedFloatingActionButton(onClick = add, icon = { Icon(Icons.Rounded.Add, "New $kind") }, text = { Text("New $kind") }) }, snack = snack) { room -> if (shut && cur != null) Wide(room) { ProjectShut(cur) } else body(cur, room) }
    if (make) AskText("New project", "", "Name", "Create", { make = false }) { n -> val p = Project(name = n, order = w.projects.size); hub.store.edit("New project") { it.copy(projects = it.projects + p) }; hub.prefs.lastProject = p.id }
    if (edit.isNotEmpty()) ProjectDialog(hub, edit, { edit = "" }) { kill = edit }
    w.projects.firstOrNull { it.id == kill }?.let { p -> val n = w.flows.count { it.projectId == p.id } + w.tasks.count { it.projectId == p.id } + w.screens.count { it.projectId == p.id }
        fun gone(all: Boolean) { kill = ""; hub.store.edit("Delete ${p.name}") { x -> val ids = (x.flows.filter { it.projectId == p.id }.map { it.id } + x.tasks.filter { it.projectId == p.id }.map { it.id } + x.screens.filter { it.projectId == p.id }.map { it.id }).toSet(); (if (all) x.without(ids) else x.moved(ids, Project.DEFAULT_ID)).copy(projects = x.projects.filter { it.id != p.id }) }; hub.prefs.lastProject = if (all) Project.DEFAULT_ID else "" }
        AlertDialog({ kill = "" }, title = { Text("Delete ${p.name}?") }, text = { Text(if (n == 0) "It's empty. You can undo this." else "It holds ${many(n, "item")}. Keep them and they move to ${w.projects.firstOrNull { it.id == Project.DEFAULT_ID }?.name ?: "Home"}. You can undo either.") }, confirmButton = { TextButton({ gone(true) }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(if (n == 0) "Delete" else "Delete everything") }; if (n > 0) TextButton({ gone(false) }) { Text("Keep its items") } }, dismissButton = { TextButton({ kill = "" }) { Text("Cancel") } }) }
}
@Composable private fun rowColor(ticked: Boolean, open: Boolean = false) = if (ticked) MaterialTheme.colorScheme.secondaryContainer else if (open) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainer
/** The right-hand side of a row while choosing: a tick, and a handle when the order is the user's own. */
@Composable private fun <T> Ticks(on: Boolean, move: Moving<T>?, scope: sh.calvin.reorderable.ReorderableCollectionItemScope, id: String, name: String) { Checkbox(on, null, Modifier.semantics { contentDescription = "$name selected" }); if (move != null) move.Handle(scope, id, name) }

@Composable fun FlowsPage(hub: Hub) {
    val scope = rememberCoroutineScope(); val w by hub.store.flow.collectAsState(); val st by hub.engine.status.collectAsState(); val on by hub.engine.running.collectAsState(); val nav = LocalNav.current; var add by kept { false }; val (sel, open) = rememberPick("flow", w.flows.filter { !ProjectLock.shut(w, it.projectId) }.map { it.id }, w.flows.filter { hub.inProject(it.projectId) }.minByOrNull { it.order }?.id); val picked = rememberPicked(w.flows.map { it.id }); val snack = remember { SnackbarHostState() }; var tag by kept { "" }
    Panes(sel?.let { id -> { key(id) { FlowEditor(hub, id) { open(null) } } } }) {
    val pv by hub.prefs.version.collectAsState(); val lock by ProjectLock.open.collectAsState(); val here = remember(pv, w, lock) { w.flows.filter { hub.inProject(it.projectId) } }; val tags = remember(here) { here.flatMap { it.tags }.distinct().sortedBy { it.lowercase() } }; val only = tag.takeIf { it in tags }.orEmpty(); val sort = remember(pv) { hub.prefs.sortBy }
    val ran = if (sort == "recent") st.mapValues { it.value.lastRunAt } else emptyMap(); val l = remember(here, only, sort, ran) { here.filter { only.isEmpty() || only in it.tags }.let { a -> when (sort) { "name" -> a.sortedBy { it.name.lowercase() }; "new" -> a.asReversed(); "recent" -> a.sortedWith(compareByDescending<FlowDef> { ran[it.id] ?: 0L }.thenBy { it.order }); else -> a.sortedBy { it.order } } } }
    ListPage(hub, "Flows", "flow", picked, l.map { it.id }, snack, here.isNotEmpty(), { add = true }, { id, done -> val f = w.flow(id); if (f?.enterTaskId != null) DropdownMenuItem({ Text("Run now") }, { done(); hub.store.now.task(f.enterTaskId)?.let { hub.launch(RunRequest(it, source = "Manual", flowId = f.id)) } }, leadingIcon = { Icon(Icons.Rounded.PlayArrow, null) }); if (f != null) DropdownMenuItem({ Text("Copy as text") }, { done(); copyText(hub, describe(hub, f)); scope.launch { snack.showSnackbar("Copied") } }, leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) }); DropdownMenuItem({ Text("Earlier versions") }, { done(); nav.navigate("history/$id") }, leadingIcon = { Icon(Icons.Rounded.History, null) }) }) { _, pad ->
        val list = androidx.compose.foundation.lazy.rememberLazyListState(); val move = rememberMoving(l, list, { it.id }) { ids -> hub.store.edit("Move flow") { x -> x.copy(flows = x.flows.rearranged(ids, { it.id }, { it.order }) { f, o -> f.copy(order = o) }) } }
        FromTheTop(list, sort)
        Wide(pad) { LazyColumn(Modifier.fillMaxSize(), list, pad(16.dp, 4.dp, 16.dp, 104.dp)) {
            if (SafeMode.active(hub)) item { Warn("Flows are paused after repeated crashes", "Resume") { SafeMode.leave(hub) }; Spacer(Modifier.height(12.dp)) } else if (!on && l.isNotEmpty()) item { Warn("Flowrivo is switched off, so nothing will run", "Turn on") { MonitorService.setOn(hub, true) }; Spacer(Modifier.height(12.dp)) }
            listOfNotNull(hub.store.loadProblem, hub.globals.loadProblem).forEach { item { Warn(it); Spacer(Modifier.height(12.dp)) } }
            if (tags.isNotEmpty()) item("tags") { TagChips(tags, only) { tag = it } }
            if (here.isEmpty()) { item { Empty(IconArt.vector("flow"), if (w.flows.isEmpty()) "Make your phone do it for you" else "Nothing in this project", "A flow waits for something to happen, such as arriving home, and then runs a task.") { Button({ nav.navigate("recipes") }) { Text("Browse all recipes") }; TextButton({ add = true }) { Text("More ways to start") } } }
                if (w.flows.isEmpty()) { item { Heading("Quick to set up") }; val first = listOf("face", "night", "charged").mapNotNull { k -> Recipes.all.firstOrNull { it.id == k } }; itemsIndexed(first) { i, r -> ItemRow(i, first.size, r.title, r.text, IconArt.vector(r.icon), { nav.navigate("recipe/${r.id}") }, MaterialTheme.colorScheme.primary) } } }
            itemsIndexed(move.shown, { _, f -> f.id }) { i, f -> ReorderableItem(move.state, f.id) { FlowRow(hub, f, st[f.id], i, l.size, sel == f.id, picked, { if (picked.on) picked.flip(f.id) else open(f.id) }) { Ticks(f.id in picked, move.takeIf { sort == "order" }, this, f.id, f.name) } } }
        } }
    }
    }
    if (add) ModalBottomSheet({ add = false }, sheetState = rememberModalBottomSheetState(true)) { Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 32.dp)) { val go = { r: String -> add = false; nav.navigate(r) }; ItemRow(0, 4, "Build your own", "Pick a trigger, then a task", Icons.Rounded.Edit, { add = false; open(newFlow(hub, w.projects.firstOrNull { it.id == hub.prefs.lastProject })) }, LocalFlow.current.whenInk); ItemRow(1, 4, "Start from a recipe", "Ready-made flows to fill in", Icons.Rounded.MenuBook, { go("recipes") }, LocalFlow.current.whenInk); ItemRow(2, 4, "Describe it", "AI drafts it with your own key, you review it", Icons.Rounded.AutoAwesome, { go("draft") }, LocalFlow.current.whenInk); ItemRow(3, 4, "Import a file", "From Flowrivo or Tasker", Icons.Rounded.FileOpen, { go("import") }, LocalFlow.current.whenInk) } }
}
private fun Hub.inProject(id: String) = !ProjectLock.shut(store.now, id) && (store.now.projects.none { it.id == prefs.lastProject } || id == prefs.lastProject)
/** What the list has open. Side by side it's kept here and starts on [first]; on a phone opening goes to a page of its own. */
@Composable fun rememberPick(route: String, ids: List<String>, first: String?): Pair<String?, (String?) -> Unit> { val nav = LocalNav.current; val two = twoPanes(); var sel by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }; return (if (two) sel?.takeIf { it in ids } ?: first else null) to { id -> if (two) sel = id else if (id != null) nav.navigate("$route/$id") } }
private fun newFlow(hub: Hub, p: Project?): String { val f = FlowDef(name = "New flow", projectId = p?.id ?: Project.DEFAULT_ID, enabled = false, order = hub.store.now.flows.nextOrder { it.order }); hub.store.putFlow(f, "New flow"); return f.id }
private fun <T> List<T>.nextOrder(f: (T) -> Int) = (maxOfOrNull(f) ?: -1) + 1

@Composable private fun FlowRow(hub: Hub, f: FlowDef, s: FlowStatus?, i: Int, n: Int, open: Boolean, picked: Picked, tap: () -> Unit, ticks: @Composable () -> Unit) {
    val live = s?.active == true; val on = f.id in picked; val c = LocalFlow.current; val bg by animateColorAsState(if (on) rowColor(true) else if (live) MaterialTheme.colorScheme.primaryContainer else rowColor(false, open), label = "flow"); val problem = s?.problems?.firstOrNull(); val dim = if (live && !on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    BlockRow(i, n, tap, { picked.flip(f.id) }, bg, (if (open && live) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, blockShape(i, n)) else Modifier).semantics { if (picked.on) selected = on }, "Select") {
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Text(f.name, Modifier.weight(1f, false), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); if (live) Badge("Active", c.doInk, MaterialTheme.colorScheme.onPrimary); if (f.needsReview) Badge("Review", c.whenFill, MaterialTheme.colorScheme.onTertiaryContainer) }
            Text(remember(f, hub.store.now) { sentence(hub, f) }, style = MaterialTheme.typography.bodyMedium, color = dim, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (f.enabled && problem != null) Text(problem.problem, style = MaterialTheme.typography.labelMedium, color = c.bad, maxLines = 2) else if (f.enabled && s != null && s.lastRunAt > 0) Text("Ran ${ago(s.lastRunAt)}", style = MaterialTheme.typography.labelMedium, color = dim)
            if (f.tags.isNotEmpty()) Text(f.tags.joinToString("  ") { "#$it" }, style = MaterialTheme.typography.labelMedium, color = dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (picked.on) ticks() else Switch(f.enabled, { x -> if (x && f.trigger.leaves().isEmpty()) tap() else hub.store.edit(if (x) "Turn on ${f.name}" else "Turn off ${f.name}") { it.switched(setOf(f.id), x) } }, Modifier.semantics { contentDescription = "${f.name} on or off" })
    }
}

@Composable fun TasksPage(hub: Hub) {
    val w by hub.store.flow.collectAsState(); val live by hub.log.live.collectAsState(); val runs by hub.log.runs.collectAsState(); val nav = LocalNav.current; val scope = rememberCoroutineScope(); val (sel, open) = rememberPick("task", w.tasks.filter { !ProjectLock.shut(w, it.projectId) }.map { it.id }, w.tasks.filter { hub.inProject(it.projectId) }.minByOrNull { it.order }?.id); val picked = rememberPicked(w.tasks.map { it.id }); val snack = remember { SnackbarHostState() }; var tag by kept { "" }
    Panes(sel?.let { id -> { key(id) { TaskEditor(hub, id) { open(null) } } } }) {
    val pv by hub.prefs.version.collectAsState(); val lock by ProjectLock.open.collectAsState(); val here = remember(pv, w, lock) { w.tasks.filter { hub.inProject(it.projectId) } }; val tags = remember(here) { here.flatMap { it.tags }.distinct().sortedBy { it.lowercase() } }; val only = tag.takeIf { it in tags }.orEmpty(); val sort = remember(pv) { hub.prefs.sortBy }
    val ran = remember(sort, runs) { if (sort == "recent") runs.groupBy { it.taskId }.mapValues { r -> r.value.maxOf { it.startedAt } } else emptyMap() }; val l = remember(here, only, sort, ran) { here.filter { only.isEmpty() || only in it.tags }.let { a -> when (sort) { "name" -> a.sortedBy { it.name.lowercase() }; "new" -> a.asReversed(); "recent" -> a.sortedWith(compareByDescending<TaskDef> { ran[it.id] ?: 0L }.thenBy { it.order }); else -> a.sortedBy { it.order } } } }; val used = remember(w.flows) { w.flows.flatMap { setOfNotNull(it.enterTaskId, it.exitTaskId) }.groupingBy { it }.eachCount() }
    ListPage(hub, "Tasks", "task", picked, l.map { it.id }, snack, true, { val t = TaskDef(name = "New task", projectId = w.projects.firstOrNull { it.id == hub.prefs.lastProject }?.id ?: Project.DEFAULT_ID, order = w.tasks.nextOrder { it.order }); hub.store.putTask(t, "New task"); open(t.id) }, { id, done -> DropdownMenuItem({ Text("Add to home screen") }, { done(); w.task(id)?.let { t -> runCatching { Shortcuts.pin(hub, t, null, null) }.onFailure { e -> scope.launch { snack.showSnackbar(e.message.orEmpty()) } } } }, leadingIcon = { Icon(Icons.Rounded.AddToHomeScreen, null) }); DropdownMenuItem({ Text("Earlier versions") }, { done(); nav.navigate("history/$id") }, leadingIcon = { Icon(Icons.Rounded.History, null) }) }) { _, pad ->
        val list = androidx.compose.foundation.lazy.rememberLazyListState(); val move = rememberMoving(l, list, { it.id }) { ids -> hub.store.edit("Move task") { x -> x.copy(tasks = x.tasks.rearranged(ids, { it.id }, { it.order }) { t, o -> t.copy(order = o) }) } }
        FromTheTop(list, sort)
        Wide(pad) { LazyColumn(Modifier.fillMaxSize(), list, pad(16.dp, 4.dp, 16.dp, 104.dp)) {
            if (tags.isNotEmpty()) item("tags") { TagChips(tags, only) { tag = it } }
            if (l.isEmpty()) item { Empty(IconArt.vector("bolt"), if (w.tasks.isEmpty()) "No tasks yet" else "Nothing in this project", "A task is a list of steps. Run it by hand, from a widget or tile, or let a flow start it.") }
            itemsIndexed(move.shown, { _, t -> t.id }) { i, t -> val run = live.values.firstOrNull { it.taskId == t.id }; val users = used[t.id] ?: 0; val on = t.id in picked
                ReorderableItem(move.state, t.id) { BlockRow(i, l.size, { if (picked.on) picked.flip(t.id) else open(t.id) }, { picked.flip(t.id) }, rowColor(on, sel == t.id), Modifier.semantics { if (picked.on) selected = on }, "Select") {
                    Icon(IconArt.vector(t.icon), null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { Text(t.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(if (run != null) "Running" else (listOfNotNull(if (t.steps.isEmpty()) "Empty" else many(t.steps.size, "step"), if (users > 0) "used by ${many(users, "flow")}" else null, if (t.asAction) "in your action list" else null) + t.tags.map { "#$it" }).joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (picked.on) Ticks(on, move.takeIf { sort == "order" }, this@ReorderableItem, t.id, t.name) else if (run != null) IconButton({ hub.runner.stop(run.id) }) { Icon(Icons.Rounded.Stop, "Stop ${t.name}", tint = MaterialTheme.colorScheme.error) } else FilledTonalIconButton({ hub.launch(RunRequest(t)) }, enabled = t.steps.isNotEmpty()) { Icon(Icons.Rounded.PlayArrow, "Run ${t.name}") }
                } }
            }
        } }
    } }
}

/** Shows a screen the way it was designed, or puts it on the home screen if it's a widget. */
suspend fun showScreen(hub: Hub, s: ScreenDef, snack: SnackbarHostState) { runCatching { if (s.mode == ScreenMode.WIDGET) Widgets.update(hub, s, emptyMap(), true) else hub.screens.show(s, if (s.mode == ScreenMode.DREAM) ScreenMode.FULLSCREEN else s.mode, emptyMap(), "", "", "", "", false, true, null) { m, n -> throw StepFailure(m, n) } }.onFailure { snack.showSnackbar(it.message.orEmpty()) } }

@Composable fun ScreensPage(hub: Hub) {
    val w by hub.store.flow.collectAsState(); val nav = LocalNav.current; val scope = rememberCoroutineScope(); var add by kept { false }; val (sel, open) = rememberPick("screen", w.screens.filter { !ProjectLock.shut(w, it.projectId) }.map { it.id }, w.screens.filter { hub.inProject(it.projectId) }.minByOrNull { it.order }?.id); val picked = rememberPicked(w.screens.map { it.id }); val snack = remember { SnackbarHostState() }
    Panes(sel?.let { id -> { key(id) { Designer(hub, id) { open(null) } } } }) {
    val pv by hub.prefs.version.collectAsState(); val sort = remember(pv) { hub.prefs.sortBy }; val lock by ProjectLock.open.collectAsState(); val l = remember(pv, w, lock) { w.screens.filter { hub.inProject(it.projectId) }.let { a -> when (sort) { "name" -> a.sortedBy { it.name.lowercase() }; "new" -> a.asReversed(); else -> a.sortedBy { it.order } } } }
    ListPage(hub, "Screens", "screen", picked, l.map { it.id }, snack, true, { add = true }, { id, done -> DropdownMenuItem({ Text("Earlier versions") }, { done(); nav.navigate("history/$id") }, leadingIcon = { Icon(Icons.Rounded.History, null) }) }) { _, pad ->
        val list = androidx.compose.foundation.lazy.rememberLazyListState(); val move = rememberMoving(l, list, { it.id }) { ids -> hub.store.edit("Move screen") { x -> x.copy(screens = x.screens.rearranged(ids, { it.id }, { it.order }) { t, o -> t.copy(order = o) }) } }
        FromTheTop(list, sort)
        Wide(pad) { LazyColumn(Modifier.fillMaxSize(), list, pad(16.dp, 4.dp, 16.dp, 104.dp)) {
            if (l.isEmpty()) item { Empty(IconArt.vector("widgets"), if (w.screens.isEmpty()) "Design your own screens" else "Nothing in this project", "Dialogs, floating panels, full pages, widgets and screen savers, with buttons that run your tasks.") }
            itemsIndexed(move.shown, { _, s -> s.id }) { i, s -> val on = s.id in picked; ReorderableItem(move.state, s.id) { BlockRow(i, l.size, { if (picked.on) picked.flip(s.id) else open(s.id) }, { picked.flip(s.id) }, rowColor(on, sel == s.id), Modifier.semantics { if (picked.on) selected = on }, "Select") { Icon(IconArt.vector(modeIcon(s.mode)), null, tint = LocalFlow.current.afterInk); Column(Modifier.weight(1f)) { Text(s.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis); Text("${modeName(s.mode)}, ${many(s.root.walk().count() - 1, "element")}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (picked.on) Ticks(on, move.takeIf { sort != "name" && sort != "new" }, this@ReorderableItem, s.id, s.name) else FilledTonalIconButton({ scope.launch { showScreen(hub, s, snack) } }) { Icon(if (s.mode == ScreenMode.WIDGET) Icons.Rounded.AddToHomeScreen else Icons.Rounded.PlayArrow, if (s.mode == ScreenMode.WIDGET) "Add ${s.name} to home screen" else "Show ${s.name}") } } } }
        } }
    } }
    if (add) ModalBottomSheet({ add = false }, sheetState = rememberModalBottomSheetState(true)) { Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 32.dp)) { ScreenMode.entries.forEachIndexed { i, m -> ItemRow(i, ScreenMode.entries.size, modeName(m), modeText(m), IconArt.vector(modeIcon(m)), { add = false; val s = ScreenDef(name = "New ${modeName(m).lowercase()}", mode = m, projectId = w.projects.firstOrNull { it.id == hub.prefs.lastProject }?.id ?: Project.DEFAULT_ID, order = w.screens.nextOrder { it.order }, root = UiNode(type = "column", props = mapOf("padding" to if (m == ScreenMode.WIDGET) "4" else "20", "gap" to "12") + (if (m == ScreenMode.OVERLAY) mapOf("background" to "surface", "corner" to "24", "shadow" to "6", "margin" to "8") else mapOf("width" to "fill")), children = listOf(UiNode(type = "text", name = "Title", props = mapOf("text" to "Hello", "size" to "22", "weight" to "bold"))))); hub.store.putScreen(s, "New screen"); open(s.id) }, LocalFlow.current.afterInk) } } }
}
fun modeName(m: ScreenMode) = when (m) { ScreenMode.FULLSCREEN -> "Full page"; ScreenMode.DIALOG -> "Dialog"; ScreenMode.OVERLAY -> "Floating panel"; ScreenMode.SHEET -> "Bottom sheet"; ScreenMode.WIDGET -> "Widget"; ScreenMode.DREAM -> "Screen saver" }
fun modeText(m: ScreenMode) = when (m) { ScreenMode.FULLSCREEN -> "Covers everything"; ScreenMode.DIALOG -> "A box in the middle"; ScreenMode.OVERLAY -> "Stays on top of other apps"; ScreenMode.SHEET -> "Slides up from below"; ScreenMode.WIDGET -> "Lives on your home screen"; ScreenMode.DREAM -> "Shows while charging" }
fun modeIcon(m: ScreenMode) = when (m) { ScreenMode.FULLSCREEN -> "screen"; ScreenMode.DIALOG -> "chat"; ScreenMode.OVERLAY -> "swap"; ScreenMode.SHEET -> "upload"; ScreenMode.WIDGET -> "widgets"; ScreenMode.DREAM -> "moon" }

@Composable fun SearchPage(hub: Hub, back: () -> Unit) { val w by hub.store.flow.collectAsState(); val nav = LocalNav.current; var q by kept { "" }
    Page("Search", back) { p -> Wide(p) { Column { SearchField(q, { q = it }, "Names, steps, notes, values", Modifier.padding(16.dp, 4.dp)); if (q.length < 2) { Empty(Icons.Rounded.Search, "Find anything you made", "Type two letters or more to look through flows, tasks, screens and the values inside them."); return@Column }; fun seen(p: String) = !ProjectLock.shut(w, p)
        fun h(vararg s: String) = s.any { it.contains(q, true) }
        val r = w.flows.filter { seen(it.projectId) && h(it.name, it.note, *it.tags.toTypedArray(), sentence(hub, it)) }.map { Triple("flow/${it.id}", it.name, "flow" to sentence(hub, it)) } + w.tasks.filter { seen(it.projectId) }.mapNotNull { t -> if (h(t.name, t.note, *t.tags.toTypedArray())) Triple("task/${t.id}", t.name, "bolt" to "Task") else t.steps.withIndex().firstOrNull { (_, s) -> h(s.label, hub.actions.find(s.type)?.spec?.title.orEmpty(), *s.args.values.toTypedArray()) }?.let { (i, s) -> Triple("task/${t.id}", t.name, "bolt" to "Step ${i + 1}: ${s.label.ifBlank { hub.actions.find(s.type)?.spec?.title ?: Blocks.title(s) }}") } } + w.screens.filter { seen(it.projectId) && (h(it.name) || it.root.walk().any { n -> h(n.name, *n.props.values.toTypedArray()) }) }.map { Triple("screen/${it.id}", it.name, "widgets" to modeName(it.mode)) }
        LazyColumn(contentPadding = pad(16.dp)) { if (r.isEmpty()) item { Empty(Icons.Rounded.SearchOff, "Nothing matches", "Search looks at names, steps, labels and the values inside them.") }; itemsIndexed(r) { i, (to, n, s) -> ItemRow(i, r.size, n, s.second, IconArt.vector(s.first), { nav.navigate(to) }) } } } } } }
