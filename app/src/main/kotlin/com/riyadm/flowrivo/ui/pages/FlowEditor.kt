package com.riyadm.flowrivo.ui.pages

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.riyadm.flowrivo.*
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.engine.LeafStatus
import com.riyadm.flowrivo.engine.TriggerDef
import com.riyadm.flowrivo.system.*
import com.riyadm.flowrivo.ui.*
import com.riyadm.flowrivo.ui.widgets.*
import kotlinx.coroutines.launch

val TRIGGER_ICON = mapOf(TriggerCategory.TIME to "clock", TriggerCategory.PLACE to "place", TriggerCategory.APP to "apps", TriggerCategory.NOTIFY to "bell", TriggerCategory.POWER to "battery", TriggerCategory.NET to "wifi", TriggerCategory.PHONE to "phone", TriggerCategory.DISPLAY to "screen", TriggerCategory.HARDWARE to "touch", TriggerCategory.SENSOR to "sensor", TriggerCategory.MEDIA to "music", TriggerCategory.CALENDAR to "calendar", TriggerCategory.FILE to "folder", TriggerCategory.SYSTEM to "settings", TriggerCategory.VARIABLE to "data", TriggerCategory.FLOWRIVO to "flow", TriggerCategory.HOME to "light", TriggerCategory.PLUGIN to "extension")
val ACTION_ICON = mapOf(Category.LOGIC to "branch", Category.VARIABLES to "data", Category.ALERT to "bell", Category.INPUT to "chat", Category.APP to "apps", Category.SCREENS to "widgets", Category.AUDIO to "volume", Category.MEDIA to "music", Category.DISPLAY to "brightness", Category.NET to "language", Category.PHONE to "phone", Category.CALENDAR to "calendar", Category.LOCATION to "place", Category.FILE to "folder", Category.IMAGE to "image", Category.CONTROL to "touch", Category.SYSTEM to "app", Category.SETTINGS to "settings", Category.CODE to "code", Category.AI to "ai", Category.CRYPTO to "lock", Category.HOME to "light", Category.FLOWRIVO to "flow", Category.PLUGIN to "extension", Category.MINE to "star")

@Composable fun FlowEditor(hub: Hub, id: String, back: () -> Unit) {
    val w by hub.store.flow.collectAsState(); val f = w.flow(id); val st by hub.engine.status.collectAsState(); val nav = LocalNav.current; val c = LocalFlow.current; val undo by hub.store.undoLabel.collectAsState(); val redo by hub.store.redoLabel.collectAsState()
    if (f == null) { LaunchedEffect(Unit) { back() }; return }
    var pick by keptOrNull<String>(); var edit by keptOrNull<String>(); var isNew by kept { false }; var choose by keptOrNull<String>(); var move by kept { false }; var tags by kept { false }; val snack = remember { SnackbarHostState() }; val scope = rememberCoroutineScope(); var more by kept(f.id) { f.cooldownSec > 0 || f.askFirst || f.maxRuns > 0 || f.restoreOnExit || !f.inOrder || f.exitOnStart || f.priority != 5 || f.note.isNotBlank() }; var kill by kept { false }; val s = st[f.id]
    fun put(x: FlowDef, l: String) = hub.store.putFlow(x, l)
    fun group(g: TriggerNode.Group, gid: String, fn: (TriggerNode.Group) -> TriggerNode.Group): TriggerNode.Group = if (g.id == gid) fn(g) else g.copy(children = g.children.map { if (it is TriggerNode.Group) group(it, gid, fn) else it })
    fun leaf(g: TriggerNode.Group, n: TriggerNode.Leaf?, lid: String): TriggerNode.Group = g.copy(children = g.children.mapNotNull { if (it is TriggerNode.Group) leaf(it, n, lid) else if (it.id == lid) n else it })
    val list = androidx.compose.foundation.lazy.rememberLazyListState(); val scrolled by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 90 } }
    Page(f.name, back, {
        IconButton({ hub.store.undo() }, enabled = undo != null) { Icon(Icons.Rounded.Undo, undo?.let { "Undo ${it.lowerFirst()}" } ?: "Undo") }; IconButton({ hub.store.redo() }, enabled = redo != null) { Icon(Icons.Rounded.Redo, "Redo") }
        var m by remember { mutableStateOf(false) }; Box { IconButton({ m = true }) { Icon(Icons.Rounded.MoreVert, "More") }; DropdownMenu(m, { m = false }) { DropdownMenuItem({ Text("Earlier versions") }, { m = false; nav.navigate("history/$id") }, leadingIcon = { Icon(Icons.Rounded.History, null) }); DropdownMenuItem({ Text("Share") }, { m = false; Sharing.send(hub, hub.backups.export(listOf(f), emptyList(), title = f.name)) }, leadingIcon = { Icon(Icons.Rounded.Share, null) }); DropdownMenuItem({ Text("Tags") }, { m = false; tags = true }, leadingIcon = { Icon(Icons.Rounded.Label, null) }); DropdownMenuItem({ Text("Move to a project") }, { m = false; move = true }, leadingIcon = { Icon(Icons.Rounded.DriveFileMove, null) }); DropdownMenuItem({ Text("Delete") }, { m = false; kill = true }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }) } }
    }, snack = snack, showTitle = scrolled) { p -> Wide(p) { LazyColumn(Modifier, list, pad(16.dp, 0.dp, 16.dp, 48.dp)) {
        item { NameField(f.name, "Flow name") { put(f.copy(name = it), "Rename flow") } }
        item { Row(Modifier.fillMaxWidth().padding(4.dp, 4.dp, 0.dp, 12.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Text(sentence(hub, f), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); Switch(f.enabled, { x -> put(f.copy(enabled = x, needsReview = false), if (x) "Turn on ${f.name}" else "Turn off ${f.name}") }, Modifier.semantics { contentDescription = "${f.name} on or off" }, enabled = f.trigger.leaves().isNotEmpty()) } }
        if (f.tags.isNotEmpty()) item { FlowRow(Modifier.padding(4.dp, 0.dp, 4.dp, 8.dp), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) { f.tags.forEach { Badge(it) } } }
        if (f.needsReview) item { Warn("This flow came from outside. Check what it does before you turn it on."); Spacer(Modifier.height(8.dp)) }
        item { Section("When", c.whenInk) }
        item { TriggerTree(hub, f.trigger, s?.leaves.orEmpty(), 0, { gid, mode -> put(f.copy(trigger = group(f.trigger, gid) { it.copy(mode = mode) }), "Change matching") }, { edit = it.id; isNew = false }, { pick = it }, { gid -> put(f.copy(trigger = group(f.trigger, gid) { it.copy(children = it.children + TriggerNode.Group(mode = GroupMode.ANY)) }), "Add group") }, { l -> put(f.copy(trigger = leaf(f.trigger, null, l)), "Remove trigger") }, f.enabled) }
        item { Section("Do", c.doInk); TaskSlot(hub, w.task(f.enterTaskId), f.enterTaskId, c.doFill, MaterialTheme.colorScheme.onPrimaryContainer, "Choose a task", { choose = "enter" }, { nav.navigate("task/$it") }) { put(f.copy(enterTaskId = null), "Remove task") } }
        item { val states = f.trigger.leaves().any { hub.triggers.find(it.type)?.spec?.kind == TriggerKind.STATE }; AnimatedVisibility(states || f.exitTaskId != null) { Column { Section("After it ends", c.afterInk); TaskSlot(hub, w.task(f.exitTaskId), f.exitTaskId, c.afterFill, c.onAfter, "Choose a task, if you want one", { choose = "exit" }, { nav.navigate("task/$it") }) { put(f.copy(exitTaskId = null), "Remove task") } } } }
        item { TextButton({ more = !more }, Modifier.padding(top = 16.dp)) { Icon(if (more) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null); Spacer(Modifier.width(8.dp)); Text("Options") }
            AnimatedVisibility(more) { Column { SwitchRow(0, 6, "Ask before running", "A notification with Run and Skip", null, f.askFirst) { put(f.copy(askFirst = it), "Ask first") }; SwitchRow(1, 6, "Put settings back afterwards", "Volume, brightness, rotation, timeout and Do Not Disturb", null, f.restoreOnExit) { put(f.copy(restoreOnExit = it), "Restore settings") }; SwitchRow(2, 6, "Run its tasks in order", "The After task waits until the first one has finished", null, f.inOrder) { put(f.copy(inOrder = it), "Task order") }; SwitchRow(3, 6, "Tidy up when Flowrivo starts", "Runs the After task if the trigger isn't true at that moment", null, f.exitOnStart) { put(f.copy(exitOnStart = it), "Tidy up at start") }; SwitchRow(4, 6, "Keep in the activity log", "", null, f.logRuns) { put(f.copy(logRuns = it), "Logging") }
                BlockRow(5, 6) { Column(Modifier.weight(1f), Arrangement.spacedBy(12.dp)) { NumberLine("Rest between runs, seconds", f.cooldownSec) { put(f.copy(cooldownSec = it), "Rest time") }; NumberLine("Stop after this many runs, 0 for no limit", f.maxRuns) { put(f.copy(maxRuns = it), "Run limit"); hub.engine.resetRuns(f.id) }; NumberLine("Priority from 0 to 50, 5 is usual", f.priority) { put(f.copy(priority = it.coerceIn(0, 50)), "Priority") }; Text("When one thing sets off several flows, the highest goes first.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); OutlinedTextField(f.note, { put(f.copy(note = it), "Edit note") }, Modifier.fillMaxWidth(), label = { Text("Note") }, minLines = 2) } } } } }
        if (s != null && f.enabled) item { Section("Lately", MaterialTheme.colorScheme.onSurfaceVariant); Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp), Arrangement.spacedBy(4.dp)) { Text(if (s.note.isBlank()) "Watching. Nothing has happened yet." else s.note, style = MaterialTheme.typography.bodyLarge); if (s.noteAt > 0) Text(ago(s.noteAt) + if (s.runs > 0) ", ${many(s.runs, "run")} in all" else "", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); s.problems.forEach { p -> Text(p.problem, color = c.bad); p.need?.let { n -> TextButton({ nav.navigate("health") }) { Text("Fix ${n.label}") } } } } }
    } } }
    pick?.let { gid -> FullDialog({ pick = null }) { TriggerPicker(hub, { pick = null }) { d -> pick = null; val l = TriggerNode.Leaf(type = d.spec.id); put(f.copy(trigger = group(f.trigger, gid) { it.copy(children = it.children + l) }, name = if (f.name == "New flow") d.spec.title else f.name), "Add trigger"); if (d.spec.fields.isNotEmpty() || d.spec.needs.isNotEmpty()) { edit = l.id; isNew = true } } } }
    edit?.let { id -> val l = f.trigger.leaves().firstOrNull { it.id == id }; if (l == null) LaunchedEffect(id) { edit = null } else FullDialog({ edit = null }) { TriggerForm(hub, l, isNew, s?.leaves?.get(l.id), { edit = null }) { n -> edit = null; put(f.copy(trigger = leaf(f.trigger, n, l.id)), if (n == null) "Remove trigger" else "Edit trigger") } } }
    choose?.let { k -> TaskChooser(hub, { choose = null }) { t -> choose = null; val made = t ?: TaskDef(name = if (k == "enter") f.name else "${f.name}, after", projectId = f.projectId).also { x -> hub.store.putTask(x, null) }; put(if (k == "enter") f.copy(enterTaskId = made.id) else f.copy(exitTaskId = made.id), "Set task"); if (t == null) nav.navigate("task/${made.id}") } }
    if (kill) Confirm("Delete ${f.name}?", "Its tasks stay. You can undo this.", "Delete", { kill = false }, true) { hub.store.edit("Delete ${f.name}") { it.without(setOf(f.id)) }; back() }
    if (tags) TagDialog(hub, setOf(f.id)) { tags = false }; if (move) MoveDialog(hub, { move = false }) { p -> move = false; hub.store.edit("Move ${f.name}") { it.moved(setOf(f.id), p.id) }; scope.launch { snack.showSnackbar("Moved to ${p.name}") } }
}

@Composable fun NameField(v: String, hint: String, set: (String) -> Unit) { var t by kept(v) { v }; val fm = androidx.compose.ui.platform.LocalFocusManager.current; val save = { if (t.isNotBlank() && t.trim() != v) set(t.trim()) }; androidx.compose.foundation.text.BasicTextField(t, { t = it }, Modifier.fillMaxWidth().padding(4.dp, 8.dp).onFocusLost { save() }, textStyle = MaterialTheme.typography.headlineMedium.copy(color = MaterialTheme.colorScheme.onBackground), cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary), keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done, capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences), keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { fm.clearFocus() }), decorationBox = { i -> if (t.isEmpty()) Text(hint, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); i() }); val last by rememberUpdatedState(save); androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { onPauseOrDispose { last() } } }
@Composable private fun Modifier.onFocusLost(f: () -> Unit): Modifier { var had by remember { mutableStateOf(false) }; return this.then(Modifier.focusWatch { if (had && !it) f(); had = it }) }
private fun Modifier.focusWatch(f: (Boolean) -> Unit) = this.onFocusChanged { f(it.isFocused) }
@Composable private fun NumberLine(l: String, v: Int, set: (Int) -> Unit) { var t by kept(v) { if (v == 0) "" else "$v" }; OutlinedTextField(t, { t = it.filter(Char::isDigit).take(7); set(t.toIntOrNull() ?: 0) }, Modifier.fillMaxWidth(), label = { Text(l) }, placeholder = { Text("0") }, singleLine = true, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)) }
@Composable private fun Section(t: String, c: Color) = Text(t, Modifier.padding(4.dp, 20.dp, 4.dp, 10.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge, color = c)

@Composable private fun TriggerTree(hub: Hub, g: TriggerNode.Group, st: Map<String, LeafStatus>, depth: Int, mode: (String, GroupMode) -> Unit, edit: (TriggerNode.Leaf) -> Unit, add: (String) -> Unit, addGroup: (String) -> Unit, remove: (String) -> Unit, on: Boolean) {
    val c = LocalFlow.current
    Column(if (depth > 0) Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerLow).padding(8.dp) else Modifier.fillMaxWidth()) {
        if (g.children.size > 1 || depth > 0) { Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { ModeChips(g.mode) { mode(g.id, it) } }; if (depth > 0) IconButton({ remove(g.id) }) { Icon(Icons.Rounded.Close, "Remove group") } }; Spacer(Modifier.height(8.dp)) }
        g.children.forEachIndexed { i, n -> when (n) {
            is TriggerNode.Group -> { if (i > 0) Spacer(Modifier.height(6.dp)); TriggerTree(hub, n, st, depth + 1, mode, edit, add, addGroup, remove, on); Spacer(Modifier.height(2.dp)) }
            is TriggerNode.Leaf -> { val d = hub.triggers.find(n.type)?.spec; val s = st[n.id]; val lit = on && s?.on == true
                val run = runOf(g.children, i); BlockRow(run.first, run.second, { edit(n) }, color = if (lit) c.whenFill else MaterialTheme.colorScheme.surfaceContainer) {
                    RailNode(IconArt.vector(d?.let { TRIGGER_ICON[it.category] } ?: "help"), if (lit) c.whenInk else c.whenFill, if (lit) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onTertiaryContainer)
                    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { Text(d?.title ?: "Unknown trigger", style = MaterialTheme.typography.titleMedium); val t = Explain.detail(n, { hub.triggers.find(it)?.spec }, ::displayNames); if (t.isNotBlank()) Text(t, style = MaterialTheme.typography.bodyMedium, color = if (lit) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis); if (on && s != null) Text(when { s.problem.isNotEmpty() -> s.problem; s.on == true -> "True now"; s.on == false -> "Not true now"; s.at > 0 -> "Last happened ${ago(s.at)}"; else -> "Waiting" }, style = MaterialTheme.typography.labelMedium, color = if (s.problem.isNotEmpty()) c.bad else if (lit) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant) }
                    IconButton({ remove(n.id) }) { Icon(Icons.Rounded.Close, "Remove ${d?.title ?: "trigger"}") }
                } }
        } }
        FlowRow { TextButton({ add(g.id) }, colors = ButtonDefaults.textButtonColors(contentColor = c.whenInk)) { Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(if (g.children.isEmpty()) "Add a trigger" else "Add another") }; if (depth < 2 && g.children.isNotEmpty()) TextButton({ addGroup(g.id) }, colors = ButtonDefaults.textButtonColors(contentColor = c.whenInk)) { Text("Add group") } }
    }
}

/** Where row [i] sits among the triggers next to it, so blocks stay rounded on both sides of a nested group. */
private fun runOf(l: List<TriggerNode>, i: Int): Pair<Int, Int> { var a = i; while (a > 0 && l[a - 1] is TriggerNode.Leaf) a--; var b = i; while (b < l.lastIndex && l[b + 1] is TriggerNode.Leaf) b++; return i - a to b - a + 1 }

@Composable private fun TaskSlot(hub: Hub, t: TaskDef?, id: String?, fill: Color, ink: Color, hint: String, choose: () -> Unit, open: (String) -> Unit, clear: () -> Unit) {
    if (t == null) return Column { if (id != null) Text("The task it used has been deleted.", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(4.dp)); OutlinedButton(choose, Modifier.fillMaxWidth().height(56.dp), shape = MaterialTheme.shapes.large) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(8.dp)); Text(hint) } }
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainer).clickable { open(t.id) }) {
        Row(Modifier.fillMaxWidth().background(fill).padding(16.dp, 4.dp, 4.dp, 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Icon(IconArt.vector(t.icon), null, tint = ink); Text(t.name, Modifier.weight(1f), ink, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); IconButton({ hub.launch(RunRequest(t)) }) { Icon(Icons.Rounded.PlayArrow, "Run ${t.name}", tint = ink) }; IconButton(choose) { Icon(Icons.Rounded.SwapHoriz, "Use another task", tint = ink) }; IconButton(clear) { Icon(Icons.Rounded.Close, "Remove task", tint = ink) } }
        Column(Modifier.padding(16.dp, 12.dp), Arrangement.spacedBy(6.dp)) { if (t.steps.isEmpty()) Text("Tap to add steps", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall); t.steps.filter { it.enabled }.take(4).forEach { s -> val d = hub.actions.find(s.type)?.spec; Text(stepTitle(hub, s) + (d?.let { Explain.args(it.fields, s.args, ::displayNames, 1) }?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }; if (t.steps.size > 4) Text("and ${t.steps.size - 4} more", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable fun TaskChooser(hub: Hub, close: () -> Unit, pick: (TaskDef?) -> Unit) { val l = remember { hub.store.now.tasks.sortedBy { it.name.lowercase() } }; var q by kept { "" }; ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(true)) { Column(Modifier.padding(horizontal = 16.dp)) { FilledTonalButton({ pick(null) }, Modifier.fillMaxWidth().height(52.dp)) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(8.dp)); Text("Make a new task") }; if (l.size > 6) SearchField(q, { q = it }, "Search tasks", Modifier.padding(top = 12.dp)); val s = l.filter { it.name.contains(q, true) }; LazyColumn(contentPadding = pad(0.dp, 12.dp, 0.dp, 32.dp)) { itemsIndexed(s) { i, t -> ItemRow(i, s.size, t.name, many(t.steps.size, "step"), IconArt.vector(t.icon), { pick(t) }, MaterialTheme.colorScheme.primary) } } } } }

@Composable fun NeedBadges(hub: Hub, needs: Set<Need>, sdk: Int = 0) { val miss = needs.filter { !Needs.ok(hub, it) }; if (sdk > android.os.Build.VERSION.SDK_INT) Badge("Needs a newer Android", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer) else if (miss.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { miss.forEach { Badge(it.label, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer, Icons.Rounded.Key) } } }

@Composable fun TriggerPicker(hub: Hub, back: () -> Unit, pick: (TriggerDef) -> Unit) { var q by kept { "" }; var cat by keptOrNull<TriggerCategory>(); val c = LocalFlow.current
    val all = hub.triggers.all; val r = all.filter { d -> (cat == null || d.spec.category == cat) && (q.isBlank() || q.trim().lowercase().split(' ').all { w -> listOf(d.spec.title, d.spec.summary, d.spec.keywords, d.spec.category.label).any { it.contains(w, true) } }) }.let { l -> if (q.isBlank()) l else l.sortedByDescending { it.spec.title.startsWith(q.trim(), true) } }
    androidx.activity.compose.BackHandler(cat != null) { cat = null }
    Page(cat?.label ?: "What starts it?", { if (cat != null) cat = null else back() }) { p -> Wide(p) { Column { SearchField(q, { q = it }, "Search ${all.size} triggers", Modifier.padding(16.dp, 4.dp)); LazyColumn(contentPadding = pad(16.dp, 8.dp, 16.dp, 32.dp)) {
        if (q.isBlank() && cat == null) { val cs = TriggerCategory.entries.filter { k -> all.any { it.spec.category == k } }; itemsIndexed(cs) { i, k -> ItemRow(i, cs.size, k.label, all.filter { it.spec.category == k }.take(4).joinToString(", ") { it.spec.title }, IconArt.vector(TRIGGER_ICON[k]), { cat = k }, c.whenInk) } }
        else { if (r.isEmpty()) item { Empty(Icons.Rounded.SearchOff, "No trigger matches", "Try a simpler word, such as wifi, time or battery.") }; itemsIndexed(r, { _, d -> d.spec.id }) { i, d -> BlockRow(i, r.size, { pick(d) }) { Icon(IconArt.vector(TRIGGER_ICON[d.spec.category]), null, tint = c.whenInk); Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) { Text(d.spec.title, style = MaterialTheme.typography.titleMedium); Text(d.spec.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); NeedBadges(hub, d.spec.needs, d.spec.minSdk) } } } }
    } } } }
}

@Composable private fun TriggerForm(hub: Hub, l: TriggerNode.Leaf, isNew: Boolean, st: LeafStatus?, back: () -> Unit, save: (TriggerNode.Leaf?) -> Unit) {
    val d = hub.triggers.find(l.type)?.spec; var a by keptJson<Map<String, String>> { l.args }; var inv by kept { l.invert }; var hold by kept { l.holdSec }; if (d == null) return Page("Unknown trigger", back) { p -> Wide(p) { Column(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp)) { Text("This came from Tasker and has no match in Flowrivo (${l.args["kind"]?.lowercase()} ${l.args["code"]}). Remove it, or pick another trigger."); Button({ save(null) }) { Text("Remove") } } } }
    val miss = d.fields.any { it.required && (a[it.key] ?: it.default).isBlank() }; val done = { save(l.copy(args = a, invert = inv, holdSec = hold)) }; androidx.activity.compose.BackHandler { if (isNew && miss) back() else done() }
    Page(d.title, { if (isNew && miss) back() else done() }, { TextButton(done, enabled = !miss) { Text("Done") } }) { p -> Wide(p) { Column(Modifier.verticalScroll(rememberScrollState()).padding(pad(16.dp, 4.dp, 16.dp, 40.dp)), Arrangement.spacedBy(16.dp)) {
        Text(d.summary, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant); NeedList(hub, d.needs); if (d.note.isNotBlank()) Warn(d.note); if (st?.problem?.isNotEmpty() == true) Text(st.problem, color = MaterialTheme.colorScheme.error)
        FieldForm(d.fields, a, emptyList(), if (d.kind == TriggerKind.STATE) Plugins.EDIT_CONDITION else Plugins.EDIT_EVENT) { k, v -> a = a + (k to v) }
        if (d.kind == TriggerKind.STATE) Column { SwitchRow(0, 2, "Opposite", "True when this is not the case", null, inv) { inv = it }; BlockRow(1, 2) { Column(Modifier.weight(1f)) { Text(if (hold == 0) "Counts straight away" else "Must last ${Explain.span(hold)} to count", style = MaterialTheme.typography.titleMedium); Text("Stops a brief flicker from setting it off", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); val o = listOf(0, 3, 5, 10, 20, 30, 60, 120, 300, 600, 900, 1800, 3600); Slider(o.indexOfLast { it <= hold }.coerceAtLeast(0).toFloat(), { hold = o[Math.round(it)] }, valueRange = 0f..(o.size - 1f), steps = o.size - 2) } } }
        if (d.outputs.isNotEmpty()) { var typed by kept { a["_if"].orEmpty() }
            OutlinedTextField(typed, { typed = it; a = if (it.isBlank()) a - "_if" else a + ("_if" to it) }, Modifier.fillMaxWidth(), label = { Text("Only if") }, placeholder = { Text("%${d.outputs[0].name} ~ *word*") }, singleLine = true, supportingText = { Text("Optional. Checks what the trigger gives before anything runs") }); OutputList(d.outputs) }
    } } }
}

@Composable fun OutputList(o: List<Output>) { Column { Heading("Gives your task"); o.forEachIndexed { i, x -> BlockRow(i, o.size) { Text("%${x.name}" + if (x.list) "()" else "", style = MaterialTheme.typography.titleSmall, color = LocalFlow.current.doInk); Text(x.label, Modifier.weight(1f), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) } } } }

/** Missing permissions with a button that goes straight to the fix. */
@Composable fun NeedList(hub: Hub, needs: Set<Need>) { val tick = rememberResumeTick(); val miss = remember(tick, needs) { needs.filter { !Needs.ok(hub, it) } }; val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}; val c = androidx.compose.ui.platform.LocalContext.current; val nav = LocalNav.current
    if (miss.isNotEmpty()) Column { miss.forEachIndexed { i, n -> BlockRow(i, miss.size, { if (n == Need.SHELL || n == Need.SECURE_SETTINGS || n == Need.LOGCAT || n == Need.API_KEY || n == Need.ROOT || n == Need.DEVICE_OWNER) nav.navigate(if (n == Need.API_KEY) "settings" else "health") else Needs.fix(hub, c, n) { ask.launch(it) } }, color = MaterialTheme.colorScheme.tertiaryContainer) { Icon(Icons.Rounded.Key, null, tint = MaterialTheme.colorScheme.onTertiaryContainer); Column(Modifier.weight(1f)) { Text(n.label, color = MaterialTheme.colorScheme.onTertiaryContainer, style = MaterialTheme.typography.titleMedium); Text(n.why, color = MaterialTheme.colorScheme.onTertiaryContainer, style = MaterialTheme.typography.bodyMedium) }; Text("Allow", color = MaterialTheme.colorScheme.onTertiaryContainer, style = MaterialTheme.typography.labelLarge) } } }
}
@Composable fun rememberResumeTick(): Int { var t by remember { mutableIntStateOf(0) }; androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { t++; onPauseOrDispose { } }; return t }
