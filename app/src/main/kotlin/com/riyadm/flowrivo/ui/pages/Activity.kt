package com.riyadm.flowrivo.ui.pages

import android.content.Intent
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.riyadm.flowrivo.*
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.system.*
import com.riyadm.flowrivo.ui.*
import com.riyadm.flowrivo.ui.widgets.*
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.riyadm.flowrivo.system.Pack

object Sharing {
    /** Hands a bundle to the share sheet as a file. No account and no server in between. */
    fun send(hub: Hub, b: Pack) { val c = hub.app; val f = File(c.cacheDir, "share").apply { mkdirs() }.resolve(b.title.ifBlank { "flowrivo" }.replace(Regex("[^\\w -]"), "").trim().take(40).ifBlank { "flowrivo" } + ".flowrivo.json"); f.writeText(hub.backups.encode(b)); c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, Files.uri(c, f)).putExtra(Intent.EXTRA_SUBJECT, b.title).addFlags(1), "Share ${b.title}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
private fun clock(t: Long) = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm:ss"))
private fun day(t: Long): String { val d = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).toLocalDate(); val n = java.time.LocalDate.now(); return when (d) { n -> "Today"; n.minusDays(1) -> "Yesterday"; else -> d.format(DateTimeFormatter.ofPattern("EEEE d MMMM")) } }
fun took(ms: Long) = when { ms < 1000 -> "$ms ms"; ms < 60_000 -> "%.1f s".format(ms / 1000.0); else -> "${ms / 60_000} min ${ms / 1000 % 60} s" }

@Composable fun ActivityPage(hub: Hub) {
    val runs by hub.log.runs.collectAsState(); val live by hub.log.live.collectAsState(); val st by hub.engine.status.collectAsState(); val nav = LocalNav.current; var bad by remember { mutableStateOf(false) }; val c = LocalFlow.current; var clear by remember { mutableStateOf(false) }
    Page("Activity", null, { if (runs.isNotEmpty()) IconButton({ clear = true }) { Icon(Icons.Rounded.DeleteSweep, "Clear the log") }; IconButton({ nav.navigate("stats") }) { Icon(Icons.Rounded.BarChart, "Statistics") } }) { p -> Wide(p) { LazyColumn(contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp)) {
        val on = live.values.sortedByDescending { it.startedAt }; if (on.isNotEmpty()) { item { Heading("Running now") { TextButton({ hub.runner.stopAll() }) { Text("Stop all") } } }; itemsIndexed(on) { i, r -> BlockRow(i, on.size, { nav.navigate("run/${r.id}") }, color = c.doFill) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp); Column(Modifier.weight(1f)) { Text(r.taskName, style = MaterialTheme.typography.titleMedium); Text(r.steps.lastOrNull()?.title ?: "Starting", style = MaterialTheme.typography.bodyMedium) }; IconButton({ hub.runner.stop(r.id) }) { Icon(Icons.Rounded.Stop, "Stop ${r.taskName}") } } } }
        val act = st.filterValues { it.active }.keys.mapNotNull { hub.store.now.flow(it) }; if (act.isNotEmpty()) { item { Heading("Active flows") }; itemsIndexed(act) { i, f -> ItemRow(i, act.size, f.name, st[f.id]?.note.orEmpty(), IconArt.vector("flow"), { nav.navigate("flow/${f.id}") }, c.whenInk) } }
        if (runs.any { it.status == RunStatus.FAILED }) item { Row(Modifier.padding(top = 12.dp)) { FilterChip(bad, { bad = !bad }, { Text("Only problems") }) } }
        val l = runs.filter { !bad || it.status == RunStatus.FAILED }; if (l.isEmpty() && on.isEmpty()) item { Empty(Icons.Rounded.History, "Nothing has run yet", "Every run shows up here with each step it took, the values it used and what went wrong.") }
        l.groupBy { day(it.startedAt) }.forEach { (d, g) -> item(d) { Heading(d) }; itemsIndexed(g, { _, r -> r.id }) { i, r -> BlockRow(i, g.size, { nav.navigate("run/${r.id}") }) { StatusDot(r.status); Column(Modifier.weight(1f)) { Text(r.taskName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(if (r.status == RunStatus.FAILED || r.status == RunStatus.SKIPPED) r.message else r.source, style = MaterialTheme.typography.bodyMedium, color = if (r.status == RunStatus.FAILED) c.bad else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }; Column(horizontalAlignment = Alignment.End) { Text(clock(r.startedAt).take(5), style = MaterialTheme.typography.labelLarge); Text(took(r.endedAt - r.startedAt), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) } } } }
    } } }
    if (clear) Confirm("Clear the log?", "This removes every recorded run.", "Clear", { clear = false }, true) { hub.log.clear() }
}
@Composable private fun StatusDot(s: RunStatus) { val c = LocalFlow.current; when (s) { RunStatus.DONE -> Icon(Icons.Rounded.CheckCircle, "Finished", tint = c.good); RunStatus.FAILED -> Icon(Icons.Rounded.Error, "Failed", tint = c.bad); RunStatus.STOPPED -> Icon(Icons.Rounded.StopCircle, "Stopped", tint = MaterialTheme.colorScheme.outline); RunStatus.SKIPPED -> Icon(Icons.Rounded.RemoveCircleOutline, "Skipped", tint = MaterialTheme.colorScheme.outline); else -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) } }

@Composable fun RunPage(hub: Hub, id: Long, back: () -> Unit) {
    val live by hub.log.live.collectAsState(); val runs by hub.log.runs.collectAsState(); val r = live[id] ?: remember(id, runs) { hub.log.full(id) }; val nav = LocalNav.current; val scope = rememberCoroutineScope(); val c = LocalFlow.current; val cx = LocalContext.current
    if (r == null) return Page("Run", back) { p -> Wide(p) { Empty(Icons.Rounded.History, "This run has been cleared", "Only the latest ${hub.prefs.keepRuns} runs are kept.") } }
    val t = hub.store.now.task(r.taskId)
    Page(r.taskName, back, { if (t != null) { IconButton({ scope.launch { val n = hub.execute(RunRequest(t, r.inputs, "Replay")); nav.navigate("run/${n.id}") } }) { Icon(Icons.Rounded.Replay, "Run again with the same inputs") }; IconButton({ nav.navigate("task/${t.id}") }) { Icon(Icons.Rounded.Edit, "Edit task") } }; IconButton({ cx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, r.steps.joinToString("\n", "${r.taskName}, ${r.status}\n") { "${it.index + 1}. ${"  ".repeat(it.depth)}${it.title} ${it.status} ${it.message}" }), "Share trace")) }) { Icon(Icons.Rounded.Share, "Share this trace") } }, subtitle = "${day(r.startedAt)} at ${clock(r.startedAt)}") { p -> Wide(p) { LazyColumn(contentPadding = PaddingValues(8.dp, 4.dp, 16.dp, 40.dp)) {
        item { Column(Modifier.padding(start = 8.dp, bottom = 12.dp).fillMaxWidth().clip(MaterialTheme.shapes.large).background(if (r.status == RunStatus.FAILED) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainer).padding(16.dp), Arrangement.spacedBy(4.dp)) { Text(when (r.status) { RunStatus.DONE -> if (r.dryRun) "Dry run finished in ${took(r.endedAt - r.startedAt)}" else "Finished in ${took(r.endedAt - r.startedAt)}"; RunStatus.FAILED -> r.message; RunStatus.STOPPED -> "Stopped after ${took(r.endedAt - r.startedAt)}"; RunStatus.SKIPPED -> r.message; else -> "Running" }, style = MaterialTheme.typography.titleMedium); Text("Started by ${r.source}", style = MaterialTheme.typography.bodyMedium); r.result?.let { Text("Returned $it", style = MaterialTheme.typography.bodyMedium) }; r.steps.firstOrNull { it.need != null }?.need?.let { n -> TextButton({ nav.navigate("health") }) { Text("Fix ${n.label}") } } } }
        if (r.inputs.isNotEmpty()) item { var open by remember { mutableStateOf(false) }; Column(Modifier.padding(start = 8.dp)) { TextButton({ open = !open }) { Text(if (open) "Hide what it started with" else "What it started with (${r.inputs.size})") }; AnimatedVisibility(open) { Values(r.inputs.mapKeys { "%${it.key}" }) } } }
        itemsIndexed(r.steps) { i, s -> var open by remember { mutableStateOf(s.status == StepStatus.FAILED) }; val bad = s.status == StepStatus.FAILED; Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(MaterialTheme.shapes.large).clickable { open = !open }) {
            FlowRail(s.depth.coerceAtMost(4), if (bad) c.bad else c.doInk, i == 0, i == r.steps.lastIndex, lit = s.status != StepStatus.SKIPPED) { when (s.status) { StepStatus.FAILED -> RailNode(Icons.Rounded.Close, c.bad, MaterialTheme.colorScheme.onError, "Failed"); StepStatus.SKIPPED -> RailNode(Icons.Rounded.Remove, MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurfaceVariant, "Skipped"); StepStatus.DRY -> RailNode(Icons.Rounded.Visibility, c.afterFill, c.afterInk, "Not really run"); else -> RailNode(Icons.Rounded.Check, c.doInk, MaterialTheme.colorScheme.onPrimary, "Done") } }
            Column(Modifier.weight(1f).padding(6.dp, 16.dp, 0.dp, 12.dp), Arrangement.spacedBy(4.dp)) { Row { Text(s.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = if (s.status == StepStatus.SKIPPED) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface); if (s.ms > 0) Text(took(s.ms), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }; if (s.depth > 0) Text("in ${s.taskName}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); if (s.message.isNotBlank()) Text(s.message, style = MaterialTheme.typography.bodyMedium, color = if (bad) c.bad else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = if (open) 40 else 2, overflow = TextOverflow.Ellipsis); if (s.changed.isNotEmpty() && !open) Text(s.changed.entries.take(2).joinToString { "${it.key} = ${it.value.take(40)}" }, style = MaterialTheme.typography.bodyMedium, color = c.doInk, maxLines = 1, overflow = TextOverflow.Ellipsis); AnimatedVisibility(open) { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { if (s.args.isNotEmpty()) Values(hub.actions.find(s.type)?.spec?.let { d -> s.args.mapKeys { (k, _) -> d.field(k)?.label ?: k } } ?: s.args); if (s.changed.isNotEmpty()) { Text("Set", style = MaterialTheme.typography.labelLarge); Values(s.changed) } } } }
        } }
    } } }
}
@Composable private fun Values(m: Map<String, String>) = Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainer).padding(12.dp), Arrangement.spacedBy(6.dp)) { m.forEach { (k, v) -> Column { Text(k, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); androidx.compose.foundation.text.selection.SelectionContainer { Text(v, style = MaterialTheme.typography.bodyMedium, fontFamily = Mono, maxLines = 12, overflow = TextOverflow.Ellipsis) } } } }

@Composable fun StatsPage(hub: Hub, back: () -> Unit) { val runs by hub.log.runs.collectAsState(); val g = remember(runs) { runs.filter { !it.dryRun }.groupBy { it.taskName }.map { (n, l) -> Triple(n, l, l.sumOf { it.endedAt - it.startedAt }) }.sortedByDescending { it.second.size } }; val most = g.maxOfOrNull { it.second.size } ?: 1
    Page("Statistics", back, subtitle = if (runs.isEmpty()) "" else "From the last ${runs.size} runs") { p -> Wide(p) { LazyColumn(contentPadding = PaddingValues(16.dp)) { if (g.isEmpty()) item { Empty(Icons.Rounded.BarChart, "Nothing to count yet", "Once tasks have run, this shows which ones run most and how long they take.") }; itemsIndexed(g) { i, (n, l, ms) -> val f = l.count { it.status == RunStatus.FAILED }; BlockRow(i, g.size) { Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) { Row { Text(n, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("${l.size} runs", style = MaterialTheme.typography.titleSmall) }; Box(Modifier.fillMaxWidth(l.size / most.toFloat()).height(6.dp).clip(MaterialTheme.shapes.extraSmall).background(MaterialTheme.colorScheme.primary)); Text("${took(ms / l.size)} on average, last ${ago(l.first().startedAt)}" + if (f > 0) ", $f failed" else "", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) } } } } } }
}

@Composable fun HistoryPage(hub: Hub, id: String, back: () -> Unit) { val l = remember { hub.store.versions(id) }; val w by hub.store.flow.collectAsState(); val nowT = w.task(id); val nowF = w.flow(id); val snack = remember { SnackbarHostState() }; val scope = rememberCoroutineScope()
    Page("Earlier versions", back, snack = snack, subtitle = nowT?.name ?: nowF?.name.orEmpty()) { p -> Wide(p) { LazyColumn(contentPadding = PaddingValues(16.dp)) { if (l.isEmpty()) item { Empty(Icons.Rounded.History, "No earlier versions", "Flowrivo saves one whenever you change something.") }; itemsIndexed(l) { i, v -> val t = remember(v) { if (v.kind == "task") hub.store.readTask(v) else null }; val f = remember(v) { if (v.kind == "flow") hub.store.readFlow(v) else null }; val d = if (t != null && nowT != null) diff(t, nowT) else if (f != null) sentence(hub, f) else ""; ItemRow(i, l.size, "${day(v.at)}, ${clock(v.at).take(5)}", d, null, null) { TextButton({ if (t != null) hub.store.putTask(t, "Restore ${t.name}") else if (f != null) hub.store.putFlow(f, "Restore ${f.name}"); scope.launch { if (snack.showSnackbar("Restored", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) hub.store.undo() } }) { Text("Restore") } } } } } }
}
private fun diff(a: TaskDef, b: TaskDef): String { val x = a.steps.associateBy { it.id }; val y = b.steps.associateBy { it.id }; val gone = (x.keys - y.keys).size; val new = (y.keys - x.keys).size; val ch = x.keys.intersect(y.keys).count { x[it] != y[it] }; return listOfNotNull("${a.steps.size} steps", if (new > 0) "$new added since" else null, if (gone > 0) "$gone removed since" else null, if (ch > 0) "$ch changed since" else null).joinToString(", ") }
