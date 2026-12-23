package com.riyadm.flowrivo.ui.pages

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.net.Drafts
import com.riyadm.flowrivo.system.Needs
import com.riyadm.flowrivo.ui.*
import com.riyadm.flowrivo.ui.widgets.*
import kotlinx.coroutines.launch

/** Say what should happen, look at the draft, say what to change. Nothing is saved until "Add it", and even then it arrives switched off. */
@Composable fun DraftPage(hub: Hub, back: () -> Unit) {
    val nav = LocalNav.current; val scope = rememberCoroutineScope(); val key = remember(rememberResumeTick()) { Needs.ok(hub, Need.API_KEY) }
    // A draft cost money and time to make, so the whole conversation outlives a turn of the phone.
    var talk by keptJson<List<DraftTurn>> { emptyList() }; var q by kept { "" }; var busy by remember { mutableStateOf(false) }; var err by remember { mutableStateOf("") }
    fun ask() { val say = q.trim(); if (busy || !key || say.length < (if (talk.isEmpty()) 6 else 2)) return; busy = true; err = ""; val before = talk
        scope.launch { runCatching { Drafts.think(hub, say, before) }.onSuccess { talk = before + DraftTurn(say, it); q = "" }.onFailure { err = it.message ?: "Something went wrong. Try again" }; busy = false } }
    fun add(d: Draft) { Drafts.keep(hub, d, hub.store.now.projects.firstOrNull { it.id == hub.prefs.lastProject }?.id ?: Project.DEFAULT_ID); talk = emptyList(); nav.popBackStack(); nav.navigate(d.flow?.let { "flow/${it.id}" } ?: "task/${d.task.id}") }

    Page("Describe it", back, { if (talk.isNotEmpty()) TextButton({ talk = emptyList(); err = "" }, enabled = !busy) { Text("Start over") } }) { p -> Wide(p) {
        if (talk.isEmpty()) Column(Modifier.verticalScroll(rememberScrollState()).padding(pad(16.dp)), Arrangement.spacedBy(16.dp)) {
            if (!key) Warn("Add a key for an AI provider first", "Settings") { nav.navigate("settings") }
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), label = { Text("What should happen, and when?") }, placeholder = { Text("When I plug in after 10 pm, turn on Do Not Disturb and dim the screen") }, minLines = 4)
            Button({ ask() }, Modifier.fillMaxWidth().height(52.dp), enabled = q.trim().length > 5 && !busy && key) { if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) else Text("Make a draft") }
            Problem(err)
        } else Column(Modifier.fillMaxSize()) {
            val scroll = rememberScrollState(); var top by remember { mutableIntStateOf(0) }; LaunchedEffect(talk.size, top) { scroll.animateScrollTo(top) }
            Column(Modifier.weight(1f).verticalScroll(scroll).padding(16.dp, 8.dp, 16.dp, 24.dp), Arrangement.spacedBy(16.dp)) {
                talk.forEachIndexed { i, t -> val last = i == talk.lastIndex
                    Said(t.said, if (last) Modifier.onGloballyPositioned { top = it.positionInParent().y.toInt() } else Modifier)
                    if (!last) Column { Text(answer(t.draft), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant); TextButton({ talk = talk.take(i + 1); err = "" }, enabled = !busy, contentPadding = PaddingValues(4.dp, 8.dp)) { Text("Go back to this one") } }
                }
                DraftCard(hub, talk.last().draft, talk.size > 1)
                Button({ add(talk.last().draft) }, Modifier.fillMaxWidth().height(52.dp), enabled = !busy) { Text("Add it, switched off") }
            }
            // The next wish stays within reach, however long the draft is, and what became of it is said right there.
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) { Column {
                if (busy || err.isNotEmpty()) Column(Modifier.fillMaxWidth().padding(16.dp, 12.dp, 16.dp, 0.dp)) {
                    if (busy) Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Text("Working on it", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Problem(err)
                }
                Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp, 8.dp, 8.dp + LocalBottom.current), Arrangement.spacedBy(4.dp), Alignment.Bottom) {
                OutlinedTextField(q, { q = it }, Modifier.weight(1f), label = { Text("What should change?") }, placeholder = { Text("Only on weekdays", maxLines = 1) }, maxLines = 4)
                IconButton({ ask() }, Modifier.padding(bottom = 4.dp).size(48.dp), enabled = q.trim().length > 1 && !busy && key) { Icon(Icons.AutoMirrored.Rounded.Send, "Send") }
            } } }
        }
    } }
}

private fun answer(d: Draft) = d.changed.ifBlank { d.summary }.ifBlank { d.task.name }

@Composable private fun Problem(t: String) { if (t.isNotBlank()) Text(t, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error) }

@Composable private fun Said(t: String, m: Modifier) = Box(m.fillMaxWidth(), Alignment.CenterEnd) {
    Text(t, Modifier.padding(start = 40.dp).clip(RoundedCornerShape(18.dp, 18.dp, 5.dp, 18.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(16.dp, 10.dp), MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.bodyLarge)
}

@Composable private fun DraftCard(hub: Hub, d: Draft, again: Boolean) = Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(12.dp)) {
    val c = LocalFlow.current; if (again && d.changed.isNotBlank()) Text(d.changed, style = MaterialTheme.typography.bodyLarge)
    Text(d.task.name, style = MaterialTheme.typography.headlineSmall); if (d.summary.isNotBlank()) Text(d.summary, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val steps = d.task.steps.map { it to false } + d.after?.steps.orEmpty().map { it to true }; val back = d.flow?.restoreOnExit == true; val n = steps.size + 1 + if (back) 1 else 0
    Column {
        ItemRow(0, n, d.flow?.let { f -> Explain.sentence(f.trigger, null, { hub.triggers.find(it)?.spec }, ::displayNames) } ?: "Runs when you start it", "", IconArt.vector(if (d.flow == null) "play" else "clock"), null, c.whenInk)
        steps.forEachIndexed { i, (s, end) -> ItemRow(i + 1, n, (if (end) "After: " else "") + stepTitle(hub, s), listOfNotNull(hub.actions.find(s.type)?.spec?.let { Explain.args(it.fields, s.args, ::displayNames) }?.ifBlank { null }, s.cond?.let { "Only if ${CondText.show(it)}" }).joinToString("\n"), IconArt.vector(stepIcon(hub, s)), null, if (end) c.afterInk else c.doInk) }
        if (back) ItemRow(n - 1, n, "After: put settings back", "The way they were before it started", IconArt.vector("history"), null, c.afterInk)
    }
    if (d.dropped.isNotEmpty()) Warn("The AI asked for things that don't exist, so they were left out: ${d.dropped.joinToString()}")
}
