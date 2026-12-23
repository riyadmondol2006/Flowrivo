package com.riyadm.flowrivo.ui.pages

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.ui.IconArt
import com.riyadm.flowrivo.ui.widgets.*
import kotlinx.coroutines.launch
import sh.calvin.reorderable.*

// Choosing several things at once and putting them in order, shared by the lists of flows, tasks and screens and by the step editor.

/** Rows that are ticked. While there are any, a tap ticks another row instead of opening it. */
class Picked(val ids: SnapshotStateList<String>) {
    val on get() = ids.isNotEmpty()
    operator fun contains(id: String) = id in ids
    fun flip(id: String) { if (!ids.remove(id)) ids.add(id) }
    fun clear() = ids.clear()
    fun all(l: List<String>) { ids.clear(); ids.addAll(l) }
}
@Composable fun rememberPicked(there: List<String>): Picked { val p = keptList(); val set = there.toSet(); LaunchedEffect(set) { p.removeAll { it !in set } }; return remember(p) { Picked(p) } }

/** A list whose rows can be dragged. The new order is saved once, when the row is dropped, so it takes a single undo to put it back. */
class Moving<T>(val shown: List<T>, val state: ReorderableLazyListState, private val ids: List<String>, private val drop: () -> Unit, private val commit: (List<String>) -> Unit) {
    /** The handle to drag by. Screen readers get "Move up" and "Move down" instead. */
    @Composable fun Handle(scope: ReorderableCollectionItemScope, id: String, name: String, modifier: Modifier = Modifier) { val i = ids.indexOf(id); fun to(j: Int): Boolean { commit(ids.toMutableList().apply { add(j, removeAt(i)) }); return true }
        with(scope) { IconButton({}, modifier.draggableHandle(onDragStopped = drop).semantics { customActions = listOfNotNull(if (i > 0) CustomAccessibilityAction("Move up") { to(i - 1) } else null, if (i in 0 until ids.lastIndex) CustomAccessibilityAction("Move down") { to(i + 1) } else null) }) { Icon(Icons.Rounded.DragHandle, "Drag to move $name", tint = MaterialTheme.colorScheme.onSurfaceVariant) } }
    }
}
@Composable fun <T> rememberMoving(l: List<T>, list: LazyListState, id: (T) -> String, commit: (List<String>) -> Unit): Moving<T> {
    val ids = l.map(id); var held by remember { mutableStateOf<List<String>?>(null) }; val feel = LocalHapticFeedback.current; val save by rememberUpdatedState(commit); LaunchedEffect(ids) { held = null }
    val state = rememberReorderableLazyListState(list) { a, b -> val h = held ?: ids; val i = h.indexOf(a.key); val j = h.indexOf(b.key); if (i >= 0 && j >= 0) { held = h.toMutableList().apply { add(j, removeAt(i)) }; feel.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) } }
    val now = held; val shown = if (now == null) l else { val m = l.associateBy(id); now.mapNotNull { m[it] } }
    return Moving(shown, state, now ?: ids, { held?.let { if (it != ids) save(it) else { held = null } } }) { save(it) }
}
/** A list holds on to the row at its top. After sorting another way that row can be the last one, and what was asked for would be out of sight. */
@Composable fun FromTheTop(list: LazyListState, sort: String) { var was by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(sort) }; SideEffect { if (was != sort) { was = sort; list.requestScrollToItem(0) } } }
/** Puts [shown] in their new order and leaves everything that isn't on show where it was. */
fun <T> List<T>.rearranged(shown: List<String>, id: (T) -> String, order: (T) -> Int, set: (T, Int) -> T): List<T> {
    val all = sortedBy(order); val mine = shown.toSet(); val byId = associateBy(id); val next = shown.mapNotNull { byId[it] }.iterator()
    // The list itself stays as it is: where something stands in it tells how old it is.
    val place = all.map { if (id(it) in mine && next.hasNext()) id(next.next()) else id(it) }.withIndex().associate { it.value to it.index }
    return map { set(it, place.getValue(id(it))) }
}

/** Every item of a workspace has its own id, so one set of changes fits flows, tasks and screens alike. */
fun Workspace.moved(ids: Set<String>, project: String) = copy(flows = flows.map { if (it.id in ids) it.copy(projectId = project) else it }, tasks = tasks.map { if (it.id in ids) it.copy(projectId = project) else it }, screens = screens.map { if (it.id in ids) it.copy(projectId = project) else it })
fun Workspace.without(ids: Set<String>) = copy(flows = flows.filter { it.id !in ids }.map { f -> f.copy(enterTaskId = f.enterTaskId.takeIf { it !in ids }, exitTaskId = f.exitTaskId.takeIf { it !in ids }) }, tasks = tasks.filter { it.id !in ids }, screens = screens.filter { it.id !in ids })
fun Workspace.tagged(ids: Set<String>, tag: String, on: Boolean): Workspace { fun t(l: List<String>) = if (on) (l + tag).distinct() else l - tag
    return copy(flows = flows.map { if (it.id in ids) it.copy(tags = t(it.tags)) else it }, tasks = tasks.map { if (it.id in ids) it.copy(tags = t(it.tags)) else it }) }
fun Workspace.switched(ids: Set<String>, on: Boolean) = copy(flows = flows.map { if (it.id in ids && (!on || it.trigger.leaves().isNotEmpty())) it.copy(enabled = on, needsReview = it.needsReview && !on) else it })
/** Copies land right below what they were made from, switched off so they don't both answer the same trigger. */
fun Workspace.doubled(ids: Set<String>): Workspace {
    fun <T> twice(l: List<T>, id: (T) -> String, order: (T) -> Int, set: (T, Int) -> T, copy: (T) -> T) = if (l.none { id(it) in ids }) l else l.sortedBy(order).flatMap { if (id(it) in ids) listOf(it, copy(it)) else listOf(it) }.let { all -> val place = all.withIndex().associate { (i, x) -> id(x) to i }; val old = l.map(id).toSet(); (l + all.filter { id(it) !in old }).map { set(it, place.getValue(id(it))) } }
    return copy(flows = twice(flows, { it.id }, { it.order }, { x, o -> x.copy(order = o) }) { it.copy(id = newId(), name = it.name + " copy", enabled = false) }, tasks = twice(tasks, { it.id }, { it.order }, { x, o -> x.copy(order = o) }) { it.copy(id = newId(), name = it.name + " copy", asAction = false) }, screens = twice(screens, { it.id }, { it.order }, { x, o -> x.copy(order = o) }) { it.copy(id = newId(), name = it.name + " copy") })
}
fun Workspace.tagsOf(ids: Collection<String>): List<String> { val s = ids.toSet(); return (flows.filter { it.id in s }.flatMap { it.tags } + tasks.filter { it.id in s }.flatMap { it.tags }).distinct().sortedBy { it.lowercase() } }

fun shareAll(hub: Hub, ids: Set<String>, title: String) { val w = hub.store.now; Sharing.send(hub, hub.backups.export(w.flows.filter { it.id in ids }, w.tasks.filter { it.id in ids }, w.screens.filter { it.id in ids }, title)) }

/** What can be done with the ticked rows. [one] adds entries that only make sense for a single row. */
@Composable fun PickActions(hub: Hub, picked: Picked, all: List<String>, kind: String, snack: SnackbarHostState, scope: kotlinx.coroutines.CoroutineScope, one: @Composable ColumnScope.(id: String, done: () -> Unit) -> Unit = { _, _ -> }) {
    val w by hub.store.flow.collectAsState(); var menu by remember { mutableStateOf(false) }; var ask by kept { "" }; val ids = picked.ids.toSet()
    val name = if (ids.size == 1) w.flow(ids.first())?.name ?: w.task(ids.first())?.name ?: w.screen(ids.first())?.name.orEmpty() else many(ids.size, kind); fun edit(l: String, f: (Workspace) -> Workspace) { hub.store.edit(l, f); picked.clear() }
    fun drop() { edit("Delete $name") { it.without(ids) }; scope.launch { if (snack.showSnackbar("Deleted $name", "Undo", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) hub.store.undo() } }
    val users = w.flows.count { it.enterTaskId in ids || it.exitTaskId in ids }
    IconButton({ shareAll(hub, ids, name); picked.clear() }) { Icon(Icons.Rounded.Share, "Share") }; IconButton({ if (kind == "task" && users > 0) ask = "delete" else drop() }) { Icon(Icons.Rounded.Delete, "Delete") }
    Box { IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }; DropdownMenu(menu, { menu = false }) { @Composable fun item(t: String, icon: androidx.compose.ui.graphics.vector.ImageVector, f: () -> Unit) = DropdownMenuItem({ Text(t) }, { menu = false; f() }, leadingIcon = { Icon(icon, null) })
        if (ids.size == 1) one(ids.first()) { menu = false; picked.clear() }
        if (kind == "flow") { item("Turn on", Icons.Rounded.ToggleOn) { edit("Turn on $name") { it.switched(ids, true) } }; item("Turn off", Icons.Rounded.ToggleOff) { edit("Turn off $name") { it.switched(ids, false) } } }
        item("Duplicate", Icons.Rounded.ContentCopy) { edit("Duplicate $name") { it.doubled(ids) } }; item("Move to a project", Icons.Rounded.DriveFileMove) { ask = "move" }
        if (kind != "screen") item("Tags", Icons.Rounded.Label) { ask = "tags" }; if (ids.size < all.size) item("Select all", Icons.Rounded.SelectAll) { picked.all(all) }
    } }
    when (ask) {
        "delete" -> Confirm("Delete $name?", "${if (users == 1) "1 flow uses" else "$users flows use"} ${if (ids.size == 1) "it" else "them"} and will have nothing to run.", "Delete", { ask = "" }, true) { drop() }
        "move" -> MoveDialog(hub, { ask = "" }) { p -> ask = ""; edit("Move $name") { it.moved(ids, p.id) }; scope.launch { snack.showSnackbar("Moved to ${p.name}") } }
        "tags" -> TagDialog(hub, ids) { ask = "" }
    }
}

@Composable fun MoveDialog(hub: Hub, no: () -> Unit, ok: (Project) -> Unit) { val w by hub.store.flow.collectAsState(); var new by kept { false }
    if (new) AskText("New project", "", "Name", "Create", no) { n -> val p = Project(name = n, order = w.projects.size); hub.store.edit("New project") { it.copy(projects = it.projects + p) }; ok(p) }
    else AlertDialog(no, title = { Text("Move to") }, text = { Column(Modifier.verticalScroll(rememberScrollState())) { val l = w.projects.sortedBy { it.order }; l.forEachIndexed { i, p -> ItemRow(i, l.size + 1, p.name, "", IconArt.vector(p.icon), { ok(p) }, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.surfaceContainerHighest) }; ItemRow(l.size, l.size + 1, "New project", "", Icons.Rounded.Add, { new = true }, color = MaterialTheme.colorScheme.surfaceContainerHighest) } }, confirmButton = { TextButton(no) { Text("Cancel") } })
}

/** Tags in use, ready to tick, with room for a new one. A tag shared by only some of the chosen rows shows as off, so ticking it gives it to all of them. */
@Composable fun TagDialog(hub: Hub, ids: Set<String>, close: () -> Unit) { val w by hub.store.flow.collectAsState(); var new by kept { "" }
    fun has(t: String) = ids.all { id -> t in (w.flow(id)?.tags ?: w.task(id)?.tags).orEmpty() }
    fun put(t: String, on: Boolean) = hub.store.edit("Change tags") { it.tagged(ids, t, on) }
    val add = { val t = new.trim().trim(',', '#').trim(); if (t.isNotEmpty()) put(t, true); new = "" }
    AlertDialog({ add(); close() }, title = { Text("Tags") }, text = { Calm(); Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) { val l = w.tagsOf(w.flows.map { it.id } + w.tasks.map { it.id }); if (l.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { l.forEach { t -> val on = has(t); FilterChip(on, { put(t, !on) }, { Text(t) }, leadingIcon = if (on) ({ Icon(Icons.Rounded.Check, null, Modifier.size(18.dp)) }) else null) } }
        OutlinedTextField(new, { new = it.replace("\n", "") }, Modifier.fillMaxWidth(), label = { Text("New tag") }, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }), trailingIcon = if (new.isNotBlank()) ({ IconButton(add) { Icon(Icons.Rounded.Add, "Add tag") } }) else null) } }, confirmButton = { TextButton({ add(); close() }) { Text("Done") } })
}

/** A tag filter above a list. Only there once something has a tag. */
@Composable fun TagChips(tags: List<String>, on: String, pick: (String) -> Unit) { if (tags.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { tags.forEach { t -> FilterChip(t == on, { pick(if (t == on) "" else t) }, { Text(t) }, leadingIcon = if (t == on) ({ Icon(Icons.Rounded.Check, null, Modifier.size(18.dp)) }) else null) } } }
