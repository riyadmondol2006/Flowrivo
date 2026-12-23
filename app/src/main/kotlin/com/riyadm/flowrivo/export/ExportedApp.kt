package com.riyadm.flowrivo.export

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.rememberNavController
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.SafeMode
import com.riyadm.flowrivo.actions.Ai
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.system.MonitorService
import com.riyadm.flowrivo.system.Needs
import com.riyadm.flowrivo.ui.IconArt
import com.riyadm.flowrivo.ui.LocalNav
import com.riyadm.flowrivo.ui.pages.NeedList
import com.riyadm.flowrivo.ui.pages.rememberResumeTick
import com.riyadm.flowrivo.ui.widgets.*
import kotlinx.coroutines.flow.MutableStateFlow

/** Takes the editor's place in an exported app: runs what the icon stands for, or shows one page with its switches. */
@Composable fun ExportedApp(hub: Hub, link: MutableStateFlow<String?>) {
    val c = Exported.config ?: return; val to by link.collectAsState(); val direct = c.start != "page" && Exported.problem == null
    val gear = LocalActivity.current?.intent?.action == Intent.ACTION_APPLICATION_PREFERENCES
    var settings by rememberSaveable { mutableStateOf(!direct || gear || link.value != null || !Exported.welcomed(hub) && Exported.missing(hub).isNotEmpty()) }
    // Notifications, the long-press shortcut and Android's App info page all lead to the settings.
    LaunchedEffect(to) { if (to != null) { settings = true; link.value = null } }
    CompositionLocalProvider(LocalNav provides rememberNavController()) { if (settings) SettingsHome(hub, c, if (direct) ({ Exported.welcome(hub); settings = false }) else null) else Opening(hub, c) { settings = true } }
}

/** On screen only while the app's task runs or its screen opens. */
@Composable private fun Opening(hub: Hub, c: ExportConfig, settings: () -> Unit) {
    val act = LocalActivity.current; var note by rememberSaveable { mutableStateOf("") }; var begun by rememberSaveable { mutableStateOf(false) }; val id = c.start.substringAfter(':')
    LaunchedEffect(Unit) {
        if (begun && !Exported.busy) { if (note.isEmpty()) act?.finish(); return@LaunchedEffect }; begun = true
        try {
            val data = com.riyadm.flowrivo.system.Shortcuts.data(act?.intent); if (c.start.startsWith("screen:")) Exported.show(hub, id, data) else { val t = hub.store.now.task(id) ?: throw StepFailure("This app's task is missing. Install it again"); val r = Exported.run(hub, t, data).await(); if (r.status == RunStatus.FAILED) throw StepFailure(r.message.ifBlank { "Something went wrong" }) }
            act?.finish()
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { note = Exported.own(e.message ?: "Something went wrong") }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        AppIcon(hub.app.packageName, 72.dp); Text(c.name, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        if (note.isEmpty()) { CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp); if (c.start.startsWith("task:")) TextButton({ hub.runner.stopTask(id); act?.finish() }) { Text("Stop") } }
        else { Text(note, Modifier.widthIn(max = 420.dp), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center); Button(settings) { Text("Settings") } }
    }
}

@Composable private fun SettingsHome(hub: Hub, c: ExportConfig, open: (() -> Unit)?) {
    val w by hub.store.flow.collectAsState(); val v by hub.prefs.version.collectAsState(); val on by hub.engine.running.collectAsState(); val st by hub.engine.status.collectAsState(); val live by hub.log.live.collectAsState(); val tick = rememberResumeTick(); val ctx = LocalContext.current
    var terms by rememberSaveable { mutableStateOf(false) }; if (terms) { androidx.activity.compose.BackHandler { terms = false }; return com.riyadm.flowrivo.ui.pages.LicencesPage { terms = false } }
    val ask = remember { Exported.needs.filter { it !in ExportPlan.byHand }.toSet() }; val missing = remember(tick) { Exported.missing(hub) }; val hand = remember(tick) { Exported.needs.filter { it in ExportPlan.byHand && it != Need.API_KEY && !Needs.ok(hub, it) } }; val types = remember(w) { w.tasks.flatMap { t -> t.steps.map { it.type } } + w.flows.flatMap { f -> f.trigger.leaves().map { it.type } } }
    Page(c.name, null) { p -> Wide(p) { Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 40.dp)) {
        Exported.problem?.let { Warn(it); Spacer(Modifier.height(12.dp)) }; if (SafeMode.active(hub)) { Warn("${c.name} crashed several times, so it is paused", "Resume") { SafeMode.leave(hub) }; Spacer(Modifier.height(12.dp)) }
        if (missing.isNotEmpty()) { Text("Allow these so ${c.name} can do its work", Modifier.padding(4.dp, 4.dp, 4.dp, 10.dp), style = MaterialTheme.typography.bodyLarge); NeedList(hub, ask)
            if (Build.VERSION.SDK_INT >= 33 && missing.any { it in Needs.restricted }) { Spacer(Modifier.height(8.dp)); Warn("If Android says a setting is restricted, open App info, tap the three dots and choose Allow restricted settings", "App info") { ctx.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }; Spacer(Modifier.height(16.dp)) }
        if (open != null) { Button(open, Modifier.fillMaxWidth().height(54.dp)) { Text("Open ${c.name}", maxLines = 1) }; Spacer(Modifier.height(16.dp)) }
        if (w.flows.isNotEmpty()) SwitchRow(0, 1, if (on) "On" else "Off", if (on) c.notice.ifBlank { "Running in the background" } else "Nothing runs by itself", Icons.Rounded.PowerSettingsNew, remember(v, on) { hub.prefs.engineOn }) { MonitorService.setOn(hub, it) }

        val tasks = c.buttons.mapNotNull { w.task(it) }; if (tasks.isNotEmpty()) { Heading("Run"); tasks.forEachIndexed { i, t -> val r = live.values.firstOrNull { it.taskId == t.id }; ItemRow(i, tasks.size, t.name, t.note.lineSequence().firstOrNull().orEmpty(), IconArt.vector(t.icon), { if (r == null) hub.launch(RunRequest(t)) }) { if (r != null) IconButton({ hub.runner.stop(r.id) }) { Icon(Icons.Rounded.Stop, "Stop ${t.name}") } else Icon(Icons.Rounded.PlayArrow, null, tint = MaterialTheme.colorScheme.primary) } } }
        if (w.flows.isNotEmpty()) { Heading("What it does"); val l = w.flows.sortedBy { it.order }; l.forEachIndexed { i, f -> BlockRow(i, l.size, { hub.store.edit(null) { x -> x.copy(flows = x.flows.map { if (it.id == f.id) it.copy(enabled = !f.enabled) else it }) } }) {
            Column(Modifier.weight(1f)) { Text(f.name, style = MaterialTheme.typography.titleMedium); val bad = st[f.id]?.problems?.firstOrNull()?.problem; Text(if (f.enabled && bad != null) Exported.own(bad) else f.note.ifBlank { st[f.id]?.lastRunAt?.takeIf { it > 0 }?.let { "Ran ${ago(it)}" } ?: "Hasn't run yet" }, style = MaterialTheme.typography.bodyMedium, color = if (f.enabled && bad != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) }
            Switch(f.enabled, { x -> hub.store.edit(null) { y -> y.copy(flows = y.flows.map { if (it.id == f.id) it.copy(enabled = x) else it }) } }, Modifier.semantics { contentDescription = "${f.name} on or off" }) } } }

        if (Need.API_KEY in Exported.needs) { Heading("AI"); Text("Parts of this app use an AI service with your own key. It is encrypted on this phone.", Modifier.padding(4.dp, 0.dp, 4.dp, 10.dp), MaterialTheme.colorScheme.onSurfaceVariant); val pr = Ai.providers.firstOrNull { it.id == hub.prefs.aiProvider } ?: Ai.providers[0]
            val now = remember(v) { mapOf("p" to pr.id, "m" to hub.prefs.aiModel, "u" to hub.prefs.aiBaseUrl) }; Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { FieldForm(formOf { choice("p", "Provider", *Ai.providers.map { it.id to it.label }.toTypedArray()); text("m", "Model", hint = pr.model.ifBlank { "Name of the model" }); if (pr.id == "custom") text("u", "Address", hint = "http://192.168.1.5:11434") }.first, now, emptyList()) { k, x -> when (k) { "p" -> { hub.prefs.aiProvider = x; hub.prefs.aiModel = "" }; "m" -> hub.prefs.aiModel = x; else -> hub.prefs.aiBaseUrl = x } }; KeyField(hub, "ai.${pr.id}", "${pr.label} key") } }
        if (types.any { it == "net.mqtt" || it == "home.mqtt" }) { Heading("MQTT broker"); val now = remember(v) { mapOf("h" to hub.prefs.mqttHost, "p" to "${hub.prefs.mqttPort}", "u" to hub.prefs.mqttUser, "t" to "${hub.prefs.mqttTls}") }; Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { FieldForm(formOf { text("h", "Server", hint = "192.168.1.5"); number("p", "Port", 1883, 1, 65535); text("u", "User name"); switch("t", "Use TLS") }.first, now, emptyList()) { k, x -> when (k) { "h" -> hub.prefs.mqttHost = x.trim(); "p" -> x.toIntOrNull()?.let { hub.prefs.mqttPort = it }; "u" -> hub.prefs.mqttUser = x; else -> hub.prefs.mqttTls = truthy(x) } }; KeyField(hub, "mqtt", "Password") } }
        if (hand.isNotEmpty()) { Heading("Needs a computer or root"); hand.forEachIndexed { i, n -> val grant = when (n) { Need.SECURE_SETTINGS -> "WRITE_SECURE_SETTINGS"; Need.LOGCAT -> "READ_LOGS"; else -> null }; val cmd = "adb shell pm grant ${ctx.packageName} android.permission.$grant"
            ItemRow(i, hand.size, n.label, if (grant != null) "Tap to copy the command that allows it from a computer" else "Only works on a rooted phone", IconArt.vector("terminal"), if (grant != null) ({ ctx.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("adb", cmd)) }) else null) } }
        Text("Version ${c.versionName}. Made with Flowrivo.", Modifier.padding(4.dp, 28.dp, 4.dp, 0.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); TextButton({ terms = true }) { Text("Open source licences") }
    } } }
}
@Composable private fun KeyField(hub: Hub, name: String, label: String) { var t by remember(name) { mutableStateOf("") }; var has by remember(name) { mutableStateOf(hub.vault.has(name)) }; Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedTextField(t, { t = it }, Modifier.weight(1f), label = { Text(label) }, placeholder = { Text(if (has) "Saved" else "Not set") }, singleLine = true, visualTransformation = PasswordVisualTransformation()); if (t.isNotBlank()) TextButton({ hub.vault.put(name, t.trim()); t = ""; has = true }) { Text("Save") } else if (has) IconButton({ hub.vault.put(name, null); has = false }) { Icon(Icons.Rounded.Delete, "Forget $label") } } }
