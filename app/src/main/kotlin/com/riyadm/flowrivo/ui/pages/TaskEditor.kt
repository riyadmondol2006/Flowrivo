package com.riyadm.flowrivo.ui.pages

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.riyadm.flowrivo.*
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.system.Plugins
import com.riyadm.flowrivo.ui.*
import com.riyadm.flowrivo.ui.widgets.*
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem

/** Steps that shape the run get their own icon; everything else uses its category. */
fun stepIcon(hub: Hub, s: Step): String = when (s.type) { Blocks.IF, Blocks.ELSE -> "branch"; Blocks.FOR -> "loop"; Blocks.BREAK, Blocks.CONTINUE, Blocks.GOTO -> "next"; Blocks.STOP, Blocks.RETURN -> "stop"; "flow.wait", "flow.wait_until" -> "wait"; "flow.anchor" -> "list"; "flow.run_task" -> "bolt"; else -> specOf(hub, s)?.let { ACTION_ICON[it.category] } ?: "help" }
fun stepTitle(hub: Hub, s: Step): String = when { s.type == "flow.anchor" -> s.label.ifBlank { "Section" }; Blocks.kind(s) != null -> Blocks.title(s); else -> hub.actions.find(s.type)?.spec?.title ?: TaskRunner.customAction(hub.store.now, s.type)?.spec?.title ?: s.label.ifBlank { "Unknown step" } }
private fun specOf(hub: Hub, s: Step) = hub.actions.find(s.type)?.spec ?: TaskRunner.customAction(hub.store.now, s.type)?.spec

/** Names a step can use: the task's inputs and whatever earlier steps produce. */
fun localsAt(hub: Hub, t: TaskDef, i: Int): List<Pair<String, String>> = (t.params.map { cleanName(it.name) to "Input: ${it.label}" } + hub.store.now.flows.filter { it.enterTaskId == t.id }.flatMap { f -> f.trigger.leaves().flatMap { l -> hub.triggers.find(l.type)?.spec?.outputs.orEmpty().map { it.name + (if (it.list) "()" else "") to it.label } } } + listOf("par1" to "First value passed in", "par2" to "Second value passed in") + t.steps.take(i.coerceAtLeast(0)).flatMap { s -> val d = specOf(hub, s); d?.outputs.orEmpty().map { it.name + (if (it.list) "()" else "") to it.label } + (if (s.type == Blocks.FOR) listOf(cleanName(s.args["var"] ?: "item") to "Current item") else emptyList()) + d?.fields.orEmpty().filter { it.type == FieldType.VARIABLE }.mapNotNull { f -> (s.args[f.key] ?: f.default).ifBlank { null }?.let { cleanName(it) to "From ${d!!.title}" } } }).distinctBy { it.first }.filter { it.first.isNotBlank() }.reversed()

@Composable fun TaskEditor(hub: Hub, id: String, back: () -> Unit) {
    val w by hub.store.flow.collectAsState(); val t = w.task(id); val live by hub.log.live.collectAsState(); val paused by hub.debugger.paused.collectAsState(); val undo by hub.store.undoLabel.collectAsState(); val redo by hub.store.redoLabel.collectAsState(); val nav = LocalNav.current; val scope = rememberCoroutineScope(); val snack = remember { SnackbarHostState() }
    if (t == null) { LaunchedEffect(Unit) { back() }; return }
    var addAt by keptOrNull<Int>(); var edit by keptOrNull<String>(); var isNew by kept { false }; var set by kept { false }; var kill by kept { false }; var tags by kept { false }; var move by kept { false }; var last by remember { mutableStateOf<RunTrace?>(null) }; val sel = keptList(); var clip by remember { mutableStateOf<List<Step>>(Clipboard.steps) }
    val run = live.values.firstOrNull { it.taskId == id }; val seen = run ?: last; val marks = seen?.steps.orEmpty().filter { it.depth == 0 }.associateBy { it.stepId }; val blocks = remember(t.steps) { Blocks.of(t.steps) }; val rails = remember(t.steps, blocks, marks, seen?.status) { railsOf(t.steps, blocks, { t.steps[it].id in marks }, seen?.status == RunStatus.DONE) }; val c = LocalFlow.current
    fun put(s: List<Step>, l: String) { if (l != "Move step") last = null; hub.store.putTask(t.copy(steps = s), l) }
    fun gone(s: List<Step>, l: String) { put(s, l); scope.launch { if (snack.showSnackbar(l.replaceFirst("Delete", "Deleted"), "Undo", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) hub.store.undo() } }
    fun start(dry: Boolean = false, debug: Boolean = false, only: String? = null, from: String? = null) { scope.launch { last = null; val r = hub.execute(RunRequest(t, t.params.associate { cleanName(it.name) to it.default }, if (dry) "Dry run" else if (only != null) "One step" else "Editor", dryRun = dry, debug = debug, onlyStep = only, startAt = from)); last = r; val m = when (r.status) { RunStatus.DONE -> if (dry) "Dry run finished. Nothing was changed" else "Finished"; RunStatus.FAILED -> r.message; RunStatus.STOPPED -> "Stopped"; else -> r.message }; if (snack.showSnackbar(m, "Details", withDismissAction = true, duration = if (r.status == RunStatus.FAILED) SnackbarDuration.Long else SnackbarDuration.Short) == SnackbarResult.ActionPerformed) nav.navigate("run/${r.id}") } }
    val tight = androidx.compose.ui.platform.LocalWindowInfo.current.containerDpSize.width < 360.dp || (blocks.depth.maxOrNull() ?: 0) > 3
    BackHandler(sel.isNotEmpty()) { sel.clear() }
    /** Closing rows go with the row that opens them, so deleting an If doesn't leave half of it behind. */
    fun withEnds(ids: Collection<String>): Set<String> = ids.toSet() + t.steps.indices.filter { t.steps[it].id in ids }.flatMap { i -> listOfNotNull(blocks.end[i]?.let { t.steps[it].id }) + blocks.head.filter { it.value == i }.keys.map { t.steps[it].id } }
    fun gone(ids: Collection<String>) { val all = withEnds(ids); gone(t.steps.filter { it.id !in all }, if (all.size == 1) "Delete step" else "Delete ${all.size} steps"); sel.clear() }
    fun whole() = withEnds(sel).let { k -> t.steps.filter { it.id in k } }
    fun fresh(l: List<Step>) = l.map { it.copy(id = newId()) }
    fun copy(l: List<Step>, say: String) { Clipboard.steps = l; clip = l; scope.launch { snack.showSnackbar("$say ${many(l.size, "step")}") } }
    fun wrap(open: Step, close: Step, l: String) { val a = t.steps.indexOfFirst { it.id in sel }; val b = t.steps.indexOfLast { it.id in sel }; if (a < 0) return; put(t.steps.take(a) + open + t.steps.subList(a, b + 1) + close + t.steps.drop(b + 1), l); sel.clear(); edit = open.id; isNew = false }
    val list = rememberLazyListState(); val scrolled by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 90 } }; val mover = rememberMoving(t.steps, list, { it.id }) { ids -> val by = t.steps.associateBy { it.id }; put(ids.mapNotNull { by[it] }, "Move step") }

    LaunchedEffect(paused?.stepId) { val i = t.steps.indexOfFirst { it.id == paused?.stepId }; if (i >= 0) list.animateScrollToItem(i + 1, -160) }
    Page(if (sel.isEmpty()) t.name else "${sel.size} selected", { if (sel.isEmpty()) back() else sel.clear() }, {
        if (sel.isEmpty()) { IconButton({ hub.store.undo() }, enabled = undo != null) { Icon(Icons.Rounded.Undo, undo?.let { "Undo ${it.lowerFirst()}" } ?: "Undo") }; IconButton({ hub.store.redo() }, enabled = redo != null) { Icon(Icons.Rounded.Redo, "Redo") }
            var m by remember { mutableStateOf(false) }; Box { IconButton({ m = true }) { Icon(Icons.Rounded.MoreVert, "More") }; DropdownMenu(m, { m = false }) { DropdownMenuItem({ Text("Task settings") }, { m = false; set = true }, leadingIcon = { Icon(Icons.Rounded.Tune, null) }); if (clip.isNotEmpty()) DropdownMenuItem({ Text("Paste ${many(clip.size, "step")}") }, { m = false; put(t.steps + clip.map { it.copy(id = newId()) }, "Paste steps") }, leadingIcon = { Icon(Icons.Rounded.ContentPaste, null) }); DropdownMenuItem({ Text("Earlier versions") }, { m = false; nav.navigate("history/$id") }, leadingIcon = { Icon(Icons.Rounded.History, null) }); DropdownMenuItem({ Text("Share") }, { m = false; Sharing.send(hub, hub.backups.export(emptyList(), listOf(t), title = t.name)) }, leadingIcon = { Icon(Icons.Rounded.Share, null) }); DropdownMenuItem({ Text("Copy as text") }, { m = false; copyText(hub, describe(hub, t)); scope.launch { snack.showSnackbar("Copied") } }, leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) }); if (t.steps.isNotEmpty()) DropdownMenuItem({ Text("Select all steps") }, { m = false; sel.clear(); sel.addAll(t.steps.map { it.id }) }, leadingIcon = { Icon(Icons.Rounded.SelectAll, null) }); DropdownMenuItem({ Text("Tags") }, { m = false; tags = true }, leadingIcon = { Icon(Icons.Rounded.Label, null) }); DropdownMenuItem({ Text("Move to a project") }, { m = false; move = true }, leadingIcon = { Icon(Icons.Rounded.DriveFileMove, null) }); DropdownMenuItem({ Text("Delete") }, { m = false; kill = true }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }) } }
        } else { val on = t.steps.filter { it.id in sel }; IconButton({ copy(whole(), "Cut"); gone(sel.toList()) }) { Icon(Icons.Rounded.ContentCut, "Cut") }; IconButton({ copy(whole(), "Copied"); sel.clear() }) { Icon(Icons.Rounded.ContentCopy, "Copy") }; IconButton({ gone(sel.toList()) }) { Icon(Icons.Rounded.Delete, "Delete") }
            var m by remember { mutableStateOf(false) }; Box { IconButton({ m = true }) { Icon(Icons.Rounded.MoreVert, "More") }; DropdownMenu(m, { m = false }) { @Composable fun item(l: String, icon: androidx.compose.ui.graphics.vector.ImageVector, f: () -> Unit) = DropdownMenuItem({ Text(l) }, { m = false; f() }, leadingIcon = { Icon(icon, null) })
                val end = t.steps.indexOfLast { it.id in sel }; val off = on.any { it.enabled }
                if (on.size == 1 && on[0].enabled) item("Run from here", Icons.Rounded.PlayArrow) { val id = on[0].id; sel.clear(); start(from = id) }
                if (clip.isNotEmpty()) item("Paste ${many(clip.size, "step")} below", Icons.Rounded.ContentPaste) { put(t.steps.take(end + 1) + fresh(clip) + t.steps.drop(end + 1), "Paste steps"); sel.clear() }
                item("Duplicate", Icons.Rounded.ControlPointDuplicate) { put(t.steps.take(end + 1) + fresh(whole()) + t.steps.drop(end + 1), "Duplicate steps"); sel.clear() }
                item(if (off) "Turn off" else "Turn on", if (off) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility) { put(t.steps.map { if (it.id in sel) it.copy(enabled = !off) else it }, if (off) "Turn steps off" else "Turn steps on"); sel.clear() }
                item("Put inside an If", Icons.Rounded.CallSplit) { wrap(Step(type = Blocks.IF, cond = Cond.Test()), Step(type = Blocks.END_IF), "Put steps in an If") }; item("Repeat them", Icons.Rounded.Loop) { wrap(Step(type = Blocks.FOR), Step(type = Blocks.END_FOR), "Repeat steps") }
                item("Move into its own task", Icons.Rounded.DriveFileMove) { val n = TaskDef(name = "Part of ${t.name}", projectId = t.projectId, steps = on); val at = t.steps.indexOfFirst { it.id in sel }; hub.store.edit("Move steps to a task") { x -> x.copy(tasks = x.tasks.map { if (it.id == t.id) it.copy(steps = t.steps.filter { s -> s.id !in sel }.toMutableList().apply { add(at.coerceAtMost(size), Step(type = "flow.run_task", args = mapOf("task" to n.id, "pass" to "true", "overwrite" to "true"))) }) else it } + n) }; sel.clear() }
                if (on.size < t.steps.size) item("Select all", Icons.Rounded.SelectAll) { sel.clear(); sel.addAll(t.steps.map { it.id }) }
            } } }
    }, snack = snack, showTitle = sel.isNotEmpty() || scrolled, bottom = {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) { Box(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)), Alignment.Center) { CapText(1.5f) { Column(Modifier.widthIn(max = 720.dp)) {
            paused?.let { p -> DebugBar(p, { hub.debugger.step() }) { hub.debugger.resume() } }
            Row(Modifier.fillMaxWidth().padding(16.dp, 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                if (run != null) Button({ hub.runner.stop(run.id) }, Modifier.weight(1f).heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError)) { Icon(Icons.Rounded.Stop, null); Spacer(Modifier.width(8.dp)); Text("Stop") }
                else { var m by remember { mutableStateOf(false) }; FilledTonalButton({ start() }, Modifier.heightIn(min = 48.dp), enabled = t.steps.isNotEmpty()) { Icon(Icons.Rounded.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Run") }; Box { FilledTonalIconButton({ m = true }, Modifier.size(48.dp), enabled = t.steps.isNotEmpty()) { Icon(Icons.Rounded.BugReport, "Ways to test") }; DropdownMenu(m, { m = false }) { DropdownMenuItem({ Column { Text("Dry run"); Text("Fills in values, changes nothing", style = MaterialTheme.typography.bodySmall) } }, { m = false; start(dry = true) }, leadingIcon = { Icon(Icons.Rounded.Visibility, null) }); DropdownMenuItem({ Column { Text("Step through"); Text("Pauses before every step", style = MaterialTheme.typography.bodySmall) } }, { m = false; start(debug = true) }, leadingIcon = { Icon(Icons.Rounded.SkipNext, null) }) } } }
                Button({ addAt = t.steps.size }, Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(12.dp, 8.dp)) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(6.dp)); Text("Add step", maxLines = 1, softWrap = false) }
            }
        } } } }
    }) { pad -> Wide(pad) { LazyColumn(Modifier.fillMaxSize(), list, pad(8.dp, 0.dp, 8.dp, 24.dp)) {
        item("head") { Column(Modifier.padding(horizontal = 8.dp)) { NameField(t.name, "Task name") { hub.store.putTask(t.copy(name = it), "Rename task") }; if (t.note.isNotBlank()) Text(t.note, Modifier.padding(4.dp, 0.dp, 4.dp, 8.dp), MaterialTheme.colorScheme.onSurfaceVariant); blocks.problems.values.firstOrNull()?.let { Warn(it) } } }
        if (t.steps.isEmpty()) item("empty") { Empty(IconArt.vector("flow"), "What should it do?", "Add steps and they run from top to bottom. Each one can use what the steps above it found.") { Button({ addAt = 0 }) { Text("Add the first step") } } }
        itemsIndexed(mover.shown, { _, s -> s.id }) { i, s -> ReorderableItem(mover.state, s.id) { drag ->
            StepRow(hub, s, i, rails.getOrElse(i) { Rail(0, null, null) }, drag, sel.isNotEmpty(), s.id in sel, paused?.stepId == s.id, marks[s.id], tight, { if (s.id in sel) sel.remove(s.id) else sel.add(s.id) }, { if (sel.isNotEmpty()) { if (s.id in sel) sel.remove(s.id) else sel.add(s.id) } else { edit = s.id; isNew = false } }) {
                if (sel.isEmpty()) mover.Handle(this@ReorderableItem, s.id, stepTitle(hub, s), Modifier.align(Alignment.CenterVertically)) else Checkbox(s.id in sel, null, Modifier.align(Alignment.CenterVertically).padding(start = 8.dp, end = 12.dp))
            } } }
    } } }
    addAt?.let { at -> FullDialog({ addAt = null }) { ActionPicker(hub, { addAt = null }) { d -> addAt = null; val s = Step(type = d.id, cond = if (d.id == Blocks.IF) Cond.Test() else null); val extra = when (d.id) { Blocks.IF -> listOf(Step(type = Blocks.END_IF)); Blocks.FOR -> listOf(Step(type = Blocks.END_FOR)); else -> emptyList() }; put(t.steps.toMutableList().apply { add(at, s); addAll(at + 1, extra) }, "Add ${d.title}"); if (d.fields.isNotEmpty() || d.needs.isNotEmpty() || d.id == Blocks.IF || d.id == "flow.anchor") { edit = s.id; isNew = true } } } }
    edit?.let { id -> val i = t.steps.indexOfFirst { it.id == id }; val cur = t.steps.getOrNull(i); if (cur == null) LaunchedEffect(id) { edit = null } else FullDialog({ edit = null }) { StepForm(hub, t, i, cur, isNew, seen?.steps?.lastOrNull { it.stepId == id }, { edit = null }, { x -> put(t.steps.map { if (it.id == x.id) x else it }, "Edit ${stepTitle(hub, x)}") }, { edit = null; gone(listOf(id)) }, { edit = null; put(t.steps.toMutableList().apply { add(i + 1, cur.copy(id = newId())) }, "Duplicate step") }, { edit = null; addAt = i + 1 }) { x -> start(only = x) } } }
    if (set) TaskSettings(hub, t) { set = false }; if (tags) TagDialog(hub, setOf(t.id)) { tags = false }; if (move) MoveDialog(hub, { move = false }) { p -> move = false; hub.store.edit("Move ${t.name}") { it.moved(setOf(t.id), p.id) }; scope.launch { snack.showSnackbar("Moved to ${p.name}") } }
    if (kill) Confirm("Delete ${t.name}?", w.flows.count { it.enterTaskId == t.id || it.exitTaskId == t.id }.let { n -> if (n == 0) "You can undo this." else "${if (n == 1) "1 flow uses" else "$n flows use"} it and will have nothing to run. You can undo this." }, "Delete", { kill = false }, true) { hub.store.edit("Delete ${t.name}") { it.without(setOf(t.id)) }; back() }
}
fun String.lowerFirst() = replaceFirstChar { it.lowercaseChar() }

/** One step on the flow line. Rows that only close a block stay small and quiet, so the work stands out. */
@Composable private fun StepRow(hub: Hub, s: Step, i: Int, rail: Rail, drag: Boolean, choosing: Boolean, picked: Boolean, here: Boolean, mk: StepTrace?, tight: Boolean, long: () -> Unit, tap: () -> Unit, end: @Composable RowScope.() -> Unit) {
    val c = LocalFlow.current; val m = MaterialTheme.colorScheme; val k = Blocks.kind(s); val spec = specOf(hub, s); val closes = k == Blocks.END_IF || k == Blocks.END_FOR; val top = if (closes) 13.dp else 18.dp; val src = remember { MutableInteractionSource() }; val failed = mk?.status == StepStatus.FAILED; val size = if (tight) 22.dp else 28.dp
    val bg by animateColorAsState(when { drag -> m.surfaceContainerHighest; picked -> m.primaryContainer; here -> c.whenFill; else -> Color.Transparent }, label = "step"); val fade = if (s.enabled) 1f else .5f
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(MaterialTheme.shapes.large).background(bg).focusRing(src, MaterialTheme.shapes.large).semantics { if (choosing) selected = picked }.combinedClickable(src, LocalIndication.current, onClickLabel = if (choosing) "Select" else "Edit", onLongClickLabel = "Select", onLongClick = long, onClick = tap)) {
        FlowRail(rail, c.doInk, railMid(top), tight) { when {
            failed -> RailNode(Icons.Rounded.Close, c.bad, m.onError, "Failed", size)
            closes -> RailDot(if (rail.up || rail.upTrunk) c.doInk else m.outline)
            mk?.status == StepStatus.OK || mk?.status == StepStatus.DRY -> RailNode(Icons.Rounded.Check, c.doInk, m.onPrimary, "Done", size)
            s.breakpoint -> RailNode(IconArt.vector("flag"), c.bad, m.onError, "Pauses here", size)
            !s.enabled -> RailNode(IconArt.vector(stepIcon(hub, s)), m.surfaceContainerHigh, m.onSurfaceVariant, null, size)
            k != null || s.type == "flow.anchor" -> RailNode(IconArt.vector(stepIcon(hub, s)), m.surfaceContainerHighest, m.onSurface, null, size)
            else -> RailNode(IconArt.vector(stepIcon(hub, s)), c.doFill, m.onPrimaryContainer, null, size)
        } }
        Column(Modifier.weight(1f).padding(6.dp, top, 0.dp, if (closes) 13.dp else 16.dp).alpha(fade), Arrangement.spacedBy(3.dp)) {
            val sum = when (k) { Blocks.IF, Blocks.ELSE -> CondText.show(s.cond); Blocks.FOR -> "%${cleanName(s.args["var"] ?: "item")} in ${(s.args["items"] ?: "1:10").replace(Regex(",(?=\\S)"), ", ")}"; Blocks.GOTO -> s.args["label"] ?: s.args["number"].orEmpty(); Blocks.RETURN -> s.args["value"].orEmpty(); else -> spec?.let { Explain.args(it.fields, s.args, ::displayNames) }.orEmpty() }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Text(stepTitle(hub, s), Modifier.weight(1f), style = when { s.type == "flow.anchor" -> MaterialTheme.typography.titleLarge.copy(lineHeight = MaterialTheme.typography.titleMedium.lineHeight); closes -> MaterialTheme.typography.bodyMedium.copy(lineHeight = MaterialTheme.typography.titleMedium.lineHeight); else -> MaterialTheme.typography.titleMedium }, color = if (closes) m.onSurfaceVariant else m.onSurface); if (!closes) Text("${i + 1}", Modifier.semantics { contentDescription = "Step ${i + 1}" }, color = m.onSurfaceVariant, style = MaterialTheme.typography.labelMedium) }
            if (s.label.isNotBlank() && s.type != "flow.anchor") Text(s.label, style = MaterialTheme.typography.bodyMedium, color = c.doInk); if (sum.isNotBlank()) Text(sum, style = MaterialTheme.typography.bodyMedium, color = m.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (spec == null && k == null) Text("Not available in Flowrivo", color = c.bad, style = MaterialTheme.typography.labelMedium); if (mk?.message?.isNotBlank() == true) Text(mk.message, color = if (failed) c.bad else m.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            val tags = listOfNotNull(if (s.cond != null && k != Blocks.IF && k != Blocks.ELSE) "Only if " + CondText.show(s.cond) else null, when (s.onError.mode) { ErrorMode.CONTINUE -> "Carries on if it fails"; ErrorMode.RETRY -> "Tries again ${many(s.onError.retries, "time")}"; ErrorMode.RUN_TASK -> "Has a backup task"; else -> null }, if (!s.enabled) "Off" else null); if (tags.isNotEmpty()) FlowRow(Modifier.padding(top = 3.dp), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) { tags.forEach { Badge(it) } }
        }
        end()
    }
}
/** Steps and elements that were copied. They keep until the app closes, so they can go from one task or screen to another. */
object Clipboard { var steps: List<Step> = emptyList(); var element: UiNode? = null }
fun copyText(hub: Hub, t: String) = hub.app.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Flowrivo", t))
/** A task in words, for a message, a forum post or a note to yourself. */
fun describe(hub: Hub, t: TaskDef): String { val b = Blocks.of(t.steps); return "${t.name}\n" + t.steps.mapIndexed { i, s -> val k = Blocks.kind(s); val a = when (k) { Blocks.IF, Blocks.ELSE -> CondText.show(s.cond); Blocks.FOR -> "%${cleanName(s.args["var"] ?: "item")} in ${s.args["items"] ?: "1:10"}"; else -> specOf(hub, s)?.let { Explain.args(it.fields, s.args, ::displayNames, 12) }.orEmpty() }; "${i + 1}. ${"    ".repeat(b.depth[i])}${stepTitle(hub, s)}" + (if (a.isBlank()) "" else ": $a") + (if (s.cond != null && k != Blocks.IF && k != Blocks.ELSE) ", only if ${CondText.show(s.cond)}" else "") + (if (s.label.isNotBlank() && s.type != "flow.anchor") " (${s.label})" else "") + if (s.enabled) "" else ", off" }.joinToString("\n") }

@Composable private fun DebugBar(p: Debugger.Paused, step: () -> Unit, go: () -> Unit) { var show by remember { mutableStateOf(true) }; Column(Modifier.background(MaterialTheme.colorScheme.tertiaryContainer).padding(16.dp, 8.dp)) { Row(verticalAlignment = Alignment.CenterVertically) { Text("Paused before step ${p.stepIndex + 1}", Modifier.weight(1f), MaterialTheme.colorScheme.onTertiaryContainer, style = MaterialTheme.typography.titleSmall); IconButton({ show = !show }) { Icon(Icons.Rounded.DataObject, if (show) "Hide variables" else "Show variables", tint = MaterialTheme.colorScheme.onTertiaryContainer) }; IconButton(go) { Icon(Icons.Rounded.FastForward, "Run to the next flag", tint = MaterialTheme.colorScheme.onTertiaryContainer) }; FilledIconButton(step) { Icon(Icons.Rounded.SkipNext, "Next step") } }; AnimatedVisibility(show && p.vars.isNotEmpty()) { Column(Modifier.heightIn(max = 140.dp).verticalScroll(rememberScrollState())) { p.vars.forEach { (k, v) -> Row(Modifier.padding(vertical = 2.dp), Arrangement.spacedBy(10.dp)) { Text("%$k", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onTertiaryContainer, fontWeight = FontWeight.Bold); Text(v.take(120), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onTertiaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis) } } } } } }

@Composable fun ActionPicker(hub: Hub, back: () -> Unit, pick: (ActionSpec) -> Unit) { var q by kept { "" }; var cat by keptOrNull<Category>(); val w = hub.store.now; val c = LocalFlow.current
    val all = remember(w) { hub.actions.all.map { it.spec }.filter { it.id !in setOf(Blocks.END_IF, Blocks.END_FOR) || q.isNotBlank() } + w.tasks.filter { it.asAction }.mapNotNull { TaskRunner.customAction(w, "my.${it.id}")?.spec } }; val used = remember(w) { w.tasks.flatMap { t -> t.steps.map { it.type } }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }
    val r = remember(q, cat, all) { val ws = q.trim().lowercase().split(' ').filter { it.isNotEmpty() }; all.filter { d -> (cat == null || d.category == cat) && ws.all { x -> d.title.contains(x, true) || d.summary.contains(x, true) || d.keywords.contains(x, true) || d.category.label.contains(x, true) } }.let { l -> if (ws.isEmpty()) l else l.sortedByDescending { d -> (if (d.title.startsWith(q.trim(), true)) 8 else 0) + (if (d.title.contains(q.trim(), true)) 4 else 0) + if (d.keywords.contains(q.trim(), true)) 2 else 0 } } }
    BackHandler(cat != null) { cat = null }
    @Composable fun row(i: Int, n: Int, d: ActionSpec) = BlockRow(i, n, { pick(d) }) { Icon(IconArt.vector(stepIcon(hub, Step(type = d.id))), null, tint = c.doInk); Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) { Text(d.title, style = MaterialTheme.typography.titleMedium); Text(d.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); NeedBadges(hub, d.needs, d.minSdk) } }
    Page(cat?.label ?: "Add a step", { if (cat != null) cat = null else back() }) { p -> Wide(p) { Column { SearchField(q, { q = it }, "Search ${all.size} actions", Modifier.padding(16.dp, 4.dp)); LazyColumn(contentPadding = pad(16.dp, 4.dp, 16.dp, 32.dp)) {
        if (q.isBlank() && cat == null) { val top = used.mapNotNull { u -> all.firstOrNull { it.id == u } }.filter { Blocks.kind(Step(type = it.id)) == null }.take(4); if (top.isNotEmpty()) { item { Heading("You use these most") }; itemsIndexed(top) { i, d -> row(i, top.size, d) }; item { Heading("Everything") } } else item { Spacer(Modifier.height(8.dp)) }
            val cs = Category.entries.filter { k -> all.any { it.category == k } }; itemsIndexed(cs) { i, k -> ItemRow(i, cs.size, k.label, all.filter { it.category == k }.take(4).joinToString(", ") { it.title }, IconArt.vector(ACTION_ICON[k]), { cat = k }, c.doInk) } }
        else { if (r.isEmpty()) item { Empty(Icons.Rounded.SearchOff, "No action matches", "Try a simpler word, such as volume, text or file.") }; itemsIndexed(r, { _, d -> d.id }) { i, d -> row(i, r.size, d) } }
    } } } }
}

@Composable private fun StepForm(hub: Hub, t: TaskDef, i: Int, s: Step, new: Boolean, live: StepTrace?, back: () -> Unit, save: (Step) -> Unit, del: () -> Unit, dup: () -> Unit, below: () -> Unit, test: (String) -> Unit) {
    val d = specOf(hub, s); val loc = remember(t.steps, i) { localsAt(hub, t, i) }; val k = Blocks.kind(s); var more by kept(s.id) { s.cond != null && k != Blocks.IF && k != Blocks.ELSE || s.onError.mode != ErrorMode.STOP || s.label.isNotBlank() && s.type != "flow.anchor" }; val runs by hub.log.runs.collectAsState(); val last = live ?: remember(runs) { runs.firstOrNull { it.taskId == t.id }?.let { hub.log.full(it.id) }?.steps?.lastOrNull { it.stepId == s.id } }
    Page(stepTitle(hub, s), back, { if (k == null && s.type != "flow.anchor") IconButton({ test(s.id) }) { Icon(Icons.Rounded.PlayArrow, "Try this step") }; var m by remember { mutableStateOf(false) }; Box { IconButton({ m = true }) { Icon(Icons.Rounded.MoreVert, "More") }; DropdownMenu(m, { m = false }) { DropdownMenuItem({ Text("Add step below") }, { m = false; below() }); DropdownMenuItem({ Text("Duplicate") }, { m = false; dup() }); DropdownMenuItem({ Text(if (s.enabled) "Turn off" else "Turn on") }, { m = false; save(s.copy(enabled = !s.enabled)) }); DropdownMenuItem({ Text(if (s.breakpoint) "Remove pause flag" else "Pause here when testing") }, { m = false; save(s.copy(breakpoint = !s.breakpoint)) }); DropdownMenuItem({ Text("Delete") }, { m = false; del() }) } }; TextButton(back) { Text("Done") } }) { p -> Wide(p) { Column(Modifier.verticalScroll(rememberScrollState()).padding(pad(16.dp, 4.dp, 16.dp, 48.dp)), Arrangement.spacedBy(16.dp)) {
        if (d == null) { Text("Flowrivo has no match for this step. It stays here, switched off, so you can see what the original did."); s.args.forEach { (a, v) -> Text("$a: $v", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }; OutlinedButton(del) { Text("Delete step") }; return@Column }
        Text(d.summary, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant); NeedList(hub, d.needs); if (d.note.isNotBlank()) Warn(d.note); last?.let { Outcome(it) }
        if (s.type == "flow.anchor") OutlinedTextField(s.label, { save(s.copy(label = it)) }, Modifier.fillMaxWidth(), label = { Text("Heading") }, singleLine = true)
        if (k == Blocks.IF || k == Blocks.ELSE) { if (k == Blocks.ELSE) SwitchRow(0, 1, "Only if something else is true", "", null, s.cond != null) { save(s.copy(cond = if (it) Cond.Test() else null)) }; s.cond?.let { x -> CondEditor(x, loc) { save(s.copy(cond = it)) }; if (x is Cond.Test) TextButton({ save(s.copy(cond = Cond.Group(GroupMode.ALL, listOf(x, Cond.Test())))) }) { Text("Add another check") } } }
        FieldForm(d.fields, s.args, loc) { a, v -> save(s.copy(args = s.args + (a to v))) }
        if (d.outputs.isNotEmpty()) OutputList(d.outputs)
        if (k != Blocks.IF && k != Blocks.ELSE && k != Blocks.END_IF && k != Blocks.END_FOR && s.type != "flow.anchor") { TextButton({ more = !more }) { Icon(if (more) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null); Spacer(Modifier.width(8.dp)); Text("Condition, errors and label") }
            AnimatedVisibility(more) { Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(s.label, { save(s.copy(label = it)) }, Modifier.fillMaxWidth(), label = { Text("Label") }, singleLine = true); SwitchRow(0, 1, "Only run if", if (s.cond == null) "Always runs" else CondText.show(s.cond), null, s.cond != null) { save(s.copy(cond = if (it) Cond.Test() else null)) }; s.cond?.let { x -> CondEditor(x, loc) { save(s.copy(cond = it)) }; if (x is Cond.Test) TextButton({ save(s.copy(cond = Cond.Group(GroupMode.ALL, listOf(x, Cond.Test())))) }) { Text("Add another check") } }
                Text("If it fails", style = MaterialTheme.typography.titleMedium); Column { listOf(ErrorMode.STOP to "Stop the task", ErrorMode.CONTINUE to "Carry on", ErrorMode.RETRY to "Try again", ErrorMode.RUN_TASK to "Run another task, then carry on").forEachIndexed { j, (m, l) -> RadioRow(j, 4, l, "", s.onError.mode == m) { save(s.copy(onError = s.onError.copy(mode = m))) } } }
                if (s.onError.mode == ErrorMode.RETRY) FieldForm(formOf { slider("n", "Extra tries", 2, 1, 10); number("ms", "Wait between tries", 1000, 0, unit = "ms") }.first, mapOf("n" to "${s.onError.retries}", "ms" to "${s.onError.delayMs}"), loc) { a, v -> save(s.copy(onError = if (a == "n") s.onError.copy(retries = v.toIntOrNull() ?: 2) else s.onError.copy(delayMs = v.toLongOrNull() ?: 0))) }
                if (s.onError.mode == ErrorMode.RUN_TASK) FieldForm(formOf { task("t", "Task") }.first, mapOf("t" to s.onError.taskId.orEmpty()), loc) { _, v -> save(s.copy(onError = s.onError.copy(taskId = v))) }
            } } }
    } } }
}

/** What happened the last time this step ran, or just now when it was tried from here. */
@Composable private fun Outcome(s: StepTrace) { val bad = s.status == StepStatus.FAILED; if (s.status == StepStatus.SKIPPED) return; val m = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(if (bad) m.errorContainer else m.surfaceContainer).semantics { liveRegion = LiveRegionMode.Polite }.padding(16.dp, 12.dp), Arrangement.spacedBy(12.dp)) { val ink = if (bad) m.onErrorContainer else m.onSurface; Icon(if (bad) Icons.Rounded.Error else Icons.Rounded.CheckCircle, null, tint = if (bad) m.onErrorContainer else m.primary)
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { Text(if (bad) "Failed the last time" else if (s.status == StepStatus.DRY) "Dry run, nothing was changed" else "Worked the last time, in ${took(s.ms)}", color = ink, style = MaterialTheme.typography.titleSmall); if (s.message.isNotBlank()) Text(s.message, color = ink, style = MaterialTheme.typography.bodyMedium, maxLines = 6, overflow = TextOverflow.Ellipsis); s.changed.entries.take(6).forEach { (k, v) -> Text("$k = ${v.take(120)}", color = if (bad) ink else LocalFlow.current.doInk, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) } } }
}

@Composable private fun TaskSettings(hub: Hub, t: TaskDef, close: () -> Unit) { val w by hub.store.flow.collectAsState(); val x = w.task(t.id) ?: t; fun put(n: TaskDef) = hub.store.putTask(n, "Task settings")
 var icon by kept { false }
    FullDialog(close) { Page("Task settings", close, { TextButton(close) { Text("Done") } }) { p -> Wide(p) { Column(Modifier.verticalScroll(rememberScrollState()).padding(pad(16.dp, 0.dp, 16.dp, 40.dp))) {
        ItemRow(0, 2, "Icon", "Shown on tiles, widgets and shortcuts", IconArt.vector(x.icon), { icon = true }, MaterialTheme.colorScheme.primary); BlockRow(1, 2) { OutlinedTextField(x.note, { put(x.copy(note = it)) }, Modifier.fillMaxWidth(), label = { Text("Note") }, minLines = 2) }
        Heading("If it's already running"); val o = listOf(Collision.SKIP_NEW to ("Leave it be" to "Ignore the new start"), Collision.STOP_OLD to ("Start over" to "Stop the old run first"), Collision.QUEUE to ("Wait in line" to "Run again when it's done"), Collision.PARALLEL to ("Run both" to "Side by side")); o.forEachIndexed { i, (k, l) -> RadioRow(i, o.size, l.first, l.second, x.collision == k) { put(x.copy(collision = k)) } }
        Heading("Behaviour"); SwitchRow(0, 2, "Keep the phone awake", "For long tasks with the screen off", null, x.keepAwake) { put(x.copy(keepAwake = it)) }; SwitchRow(1, 2, "Use as an action", "Lists it in the action picker, and for AI assistants over MCP", null, x.asAction) { put(x.copy(asAction = it)) }
        Heading("Inputs") { TextButton({ put(x.copy(params = x.params + ParamDef("value${x.params.size + 1}", ""))) }) { Text("Add") } }; if (x.params.isEmpty()) Text("Inputs turn a task into a reusable action with its own form.", Modifier.padding(4.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        x.params.forEachIndexed { i, a -> fun up(n: ParamDef) = put(x.copy(params = x.params.mapIndexed { j, y -> if (i == j) n else y }))
 BlockRow(i, x.params.size) { Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) { Row(verticalAlignment = Alignment.CenterVertically) { OutlinedTextField(a.name, { v -> up(a.copy(name = v.filter { it.isLetterOrDigit() || it == '_' })) }, Modifier.weight(1f), label = { Text("Variable") }, singleLine = true, prefix = { Text("%") }); IconButton({ put(x.copy(params = x.params.filterIndexed { j, _ -> j != i })) }) { Icon(Icons.Rounded.Delete, "Remove input") } }; OutlinedTextField(a.label, { up(a.copy(label = it)) }, Modifier.fillMaxWidth(), label = { Text("Label") }, singleLine = true); OutlinedTextField(a.default, { up(a.copy(default = it)) }, Modifier.fillMaxWidth(), label = { Text("Default, also used when testing") }, singleLine = true); FieldForm(formOf { choice("t", "Kind", "text" to "Text", "number" to "Number", "switch" to "On or off", "app" to "App", "file" to "File", "color" to "Colour", "time" to "Time", "contact" to "Contact") }.first, mapOf("t" to a.type), emptyList()) { _, v -> up(a.copy(type = v)) } } } }
        Heading("If the task fails"); FieldForm(formOf { task("t", "Run this task", false) }.first, mapOf("t" to x.errorTaskId.orEmpty()), emptyList()) { _, v -> put(x.copy(errorTaskId = v.ifBlank { null })) }
    } } } }
    if (icon) FullDialog({ icon = false }) { IconPicker(x.icon, { icon = false }) { icon = false; put(x.copy(icon = it)) } }
}
