package com.riyadm.flowrivo.ui.pages

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.export.*
import com.riyadm.flowrivo.system.Files
import com.riyadm.flowrivo.ui.IconArt
import com.riyadm.flowrivo.ui.ProjectLock
import com.riyadm.flowrivo.ui.widgets.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val APK = "application/vnd.android.package-archive"

/** Makes an installable app out of a project, a task or a screen. [start] is a project's id, or empty. */
@Composable fun ExportAppPage(hub: Hub, start: String, back: () -> Unit) {
    val w by hub.store.flow.collectAsState(); val c = LocalContext.current; val snack = remember { SnackbarHostState() }; val scope = rememberCoroutineScope(); val state by Exporter.state.collectAsState()
    var ref by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("project." + w.projects.filter { !ProjectLock.shut(w, it.id) }.let { l -> l.firstOrNull { it.id == start } ?: l.firstOrNull() }?.id.orEmpty()) }; val kind = ref.substringBefore('.')
    // Re-read after every export, which moves the version number on.
    var s by remember(ref, state is Exporter.State.Done) { mutableStateOf(Exporter.setup(hub, ref)) }; val pack = remember(ref, w) { Exporter.gather(hub, ref) }; val use = remember(pack) { pack?.let { Exporter.use(hub, it) } }; val busy = state as? Exporter.State.Busy
    LaunchedEffect(ref) { if (Exporter.state.value !is Exporter.State.Busy) Exporter.state.value = Exporter.State.Idle }
    // Choices are kept as they are made, so leaving the page doesn't lose them.
    fun set(x: Exporter.Setup) { s = x; Exporter.remember(hub, ref, x); if (state is Exporter.State.Done || state is Exporter.State.Failed) Exporter.state.value = Exporter.State.Idle }
    Page("Export as app", back, snack = snack) { p -> Wide(p) { Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 40.dp)) {
        Text("Turns a project into an app of its own. It installs on phones with Android 8.1 or newer, and Flowrivo doesn't have to be there.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val stop = remember { Exporter.obstacle(c) }; if (stop != null) { Spacer(Modifier.height(16.dp)); Warn(stop); return@Column }
        Heading("What to export"); FieldForm(formOf { choice("kind", "Export", "project" to "Project", "task" to "Task", "screen" to "Screen"); choice("project", "Project", *w.projects.filter { !ProjectLock.shut(w, it.id) }.map { it.id to it.name }.ifEmpty { listOf("" to "None") }.toTypedArray(), showIf = "kind" to setOf("project")); task("task", "Task", showIf = "kind" to setOf("task")); text("screen", "Screen", type = FieldType.SCREEN, showIf = "kind" to setOf("screen")) }.first, mapOf("kind" to kind, kind to ref.substringAfter('.')), emptyList()) { k, v -> ref = if (k == "kind") "$v." + when (v) { "project" -> w.projects.firstOrNull { !ProjectLock.shut(w, it.id) }?.id; "task" -> w.tasks.filter { !ProjectLock.shut(w, it.projectId) }.minByOrNull { it.name.lowercase() }?.id; else -> w.screens.filter { !ProjectLock.shut(w, it.projectId) }.minByOrNull { it.name.lowercase() }?.id }.orEmpty() else "$k.$v" }
        val x = s; if (x == null || pack == null || use == null) { Spacer(Modifier.height(16.dp)); Warn(if (kind == "project") "This project is empty" else "There is no $kind to export yet"); return@Column }
        Text(listOf(pack.flows.size to "flow", pack.tasks.size to "task", pack.screens.size to "screen").filter { it.first > 0 }.joinToString { (n, t) -> "$n $t${if (n == 1) "" else "s"}" } + " will be included", Modifier.padding(4.dp, 10.dp, 4.dp, 0.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

        Heading("The app"); Identity(hub, x, ::set) { m -> scope.launch { snack.showSnackbar(m) } }
        Heading("How it starts"); FieldForm(formOf {
            choice("start", "Tapping the icon", "page" to "Opens a simple page with its switches", *pack.tasks.sortedBy { it.order }.map { "task:${it.id}" to "Runs ${it.name}" }.toTypedArray(), *pack.screens.sortedBy { it.order }.map { "screen:${it.id}" to "Shows ${it.name}" }.toTypedArray())
            if (pack.flows.isNotEmpty()) { choice("flows", "Its flows start", "same" to "As they are now", "on" to "All on", "off" to "All off"); text("notice", "Notification while it runs", hint = "${x.name} is running") }
        }.first, mapOf("start" to x.start.takeIf { v -> v == "page" || pack.tasks.any { "task:${it.id}" == v } || pack.screens.any { "screen:${it.id}" == v } }.orEmpty().ifEmpty { "page" }, "flows" to x.flows, "notice" to x.notice), emptyList()) { k, v -> set(when (k) { "start" -> x.copy(start = v); "flows" -> x.copy(flows = v); else -> x.copy(notice = v) }) }

        Permissions(use, x, ::set); val saved = remember(pack) { Exporter.values(hub, pack) }
        Heading("Saved values"); SwitchRow(0, 1, "Copy my values into the app", if (saved.isEmpty()) "Server addresses and AI settings. Passwords and keys always stay here" else "${saved.keys.take(4).joinToString { "%$it" }}${if (saved.size > 4) " and ${saved.size - 4} more" else ""}. Anyone who has the app can read them", null, x.values) { set(x.copy(values = it)) }
        ExportPlan.warnings(use).forEach { Spacer(Modifier.height(10.dp)); Warn(it) }
        KeyRows(hub) { m -> scope.launch { snack.showSnackbar(m) } }

        Spacer(Modifier.height(24.dp)); val wrong = ManifestEdit.problem(x.id)
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(12.dp)) { when (val st = state) {
            is Exporter.State.Done -> Finished(hub, st) { m -> scope.launch { snack.showSnackbar(m) } }
            is Exporter.State.Failed -> Warn(st.text); else -> {} }
            Button({ Exporter.start(hub, ref, x) }, Modifier.fillMaxWidth().height(54.dp), enabled = busy == null && wrong == null && x.name.isNotBlank()) { Text(if (busy != null) "Making the app" else if (state is Exporter.State.Done) "Make version ${x.versionCode}" else "Make the app") }
            if (busy != null) LinearProgressIndicator({ busy.part }, Modifier.fillMaxWidth())
        }
    } } }
}

/** Name, icon, package and version, with the icon drawn the way a launcher will show it. */
@Composable private fun Identity(hub: Hub, x: Exporter.Setup, set: (Exporter.Setup) -> Unit, say: (String) -> Unit) {
    val c = LocalContext.current; val scope = rememberCoroutineScope(); val bad = ManifestEdit.problem(x.id)
    val picture = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) scope.launch { runCatching { withContext(Dispatchers.IO) { File(c.filesDir, "exports/icon-${newId()}.img").also { f -> f.parentFile?.mkdirs(); c.contentResolver.openInputStream(u)!!.use { i -> f.outputStream().use(i::copyTo) } }.path } }.onSuccess { set(x.copy(icon = it)) }.onFailure { say("That picture couldn't be opened") } } }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(72.dp).clip(RoundedCornerShape(22.dp)).background(Color(Exporter.back(x))), Alignment.Center) { if (x.icon in IconArt.all) Icon(IconArt.vector(x.icon), "Icon", Modifier.size(44.dp), Color(Exporter.ink(x))) else AsyncImage(File(x.icon), "Icon", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            Column(Modifier.weight(1f)) { Text(x.name.ifBlank { "No name yet" }, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis); Text("Version ${x.versionName}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); TextButton({ picture.launch(arrayOf("image/*")) }, contentPadding = PaddingValues(0.dp, 4.dp)) { Text("Use a picture") } }
        }
        OutlinedTextField(x.name, { set(x.copy(name = it.replace("\n", " ").take(60))) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true, isError = x.name.isBlank())
        FieldForm(formOf { icon(); color("color", "Background") }.first, mapOf("icon" to if (x.icon in IconArt.all) x.icon else "", "color" to x.color), emptyList()) { k, v -> set(if (k == "icon") x.copy(icon = v.ifBlank { "bolt" }) else x.copy(color = v)) }
        OutlinedTextField(x.id, { set(x.copy(id = it.trim().take(100))) }, Modifier.fillMaxWidth(), label = { Text("Package name") }, singleLine = true, isError = bad != null, supportingText = { Text(bad ?: if (x.madeAt > 0) "Keep this as it is to update the app you already made" else "Android tells apps apart by this. Pick it once and keep it") }, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(x.versionName, { set(x.copy(versionName = it.take(30))) }, Modifier.weight(1f), label = { Text("Version") }, singleLine = true)
            var n by remember(x.versionCode) { mutableStateOf("${x.versionCode}") }; OutlinedTextField(n, { v -> n = v.filter(Char::isDigit).take(9); n.toIntOrNull()?.takeIf { it > 0 }?.let { set(x.copy(versionCode = it)) } }, Modifier.weight(1f), label = { Text("Number") }, singleLine = true, isError = (n.toIntOrNull() ?: 0) < 1, supportingText = { Text("Goes up by itself") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
    }
}

/** What the project was found to use is on. The rest waits behind a button, for scripts and other things nobody can work out. */
@Composable private fun Permissions(use: ExportPlan.Use, x: Exporter.Setup, set: (Exporter.Setup) -> Unit) {
    val c = LocalContext.current; val on = Exporter.allowed(use, x); val mine = ExportPlan.grants.filter { it.id in use.grants }; val rest = ExportPlan.grants.filter { it.id !in use.grants }; var more by remember { mutableStateOf(rest.any { it.id in x.add }) }; val other = remember { ExportPlan.unknown(Exporter.permissions(c)).filter { !it.startsWith(c.packageName) } }
    fun flip(g: Grant, yes: Boolean) = set(if (g.id in use.grants) x.copy(leave = if (yes) x.leave - g.id else x.leave + g.id) else x.copy(add = if (yes) x.add + g.id else x.add - g.id))
    Heading("Permissions"); Text(if (mine.isEmpty()) "This doesn't need any." else "The app can only ever ask for the ones that are on.", Modifier.padding(4.dp, 0.dp, 4.dp, 10.dp), MaterialTheme.colorScheme.onSurfaceVariant)
    mine.forEachIndexed { i, g -> SwitchRow(i, mine.size, g.label, use.grants.getValue(g.id).let { l -> if (l == listOf("Running in the background")) l[0] else "Used by ${l.take(3).joinToString()}${if (l.size > 3) " and ${l.size - 3} more" else ""}" }, null, g.id in on) { flip(g, it) } }
    TextButton({ more = !more }, contentPadding = PaddingValues(4.dp, 8.dp)) { Icon(if (more) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null); Spacer(Modifier.width(8.dp)); Text(if (more) "Hide the others" else "Add others") }
    if (more) Column { rest.forEachIndexed { i, g -> SwitchRow(i, rest.size, g.label, g.why, null, g.id in on) { flip(g, it) } } }
    if (other.isNotEmpty()) Text("Also included: ${other.joinToString { it.substringAfterLast('.').lowercase().replace('_', ' ') }}", Modifier.padding(4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable private fun Finished(hub: Hub, d: Exporter.State.Done, say: (String) -> Unit) {
    val c = LocalContext.current; val scope = rememberCoroutineScope(); fun uri(): Uri = Files.uri(c, d.file)
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(APK)) { u -> if (u != null) scope.launch { runCatching { withContext(Dispatchers.IO) { c.contentResolver.openOutputStream(u)!!.use { o -> d.file.inputStream().use { it.copyTo(o) } } } }.onSuccess { say("Saved") }.onFailure { say("The file couldn't be saved. ${it.message.orEmpty()}") } } }
    fun go(i: () -> Intent) { runCatching { c.startActivity(i().addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { say(if (it is StepFailure) it.message.orEmpty() else "No app on this phone can do that") } }
    val here = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }; var size by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }; val more = with(androidx.compose.ui.platform.LocalDensity.current) { 140.dp.toPx() }
    // Past the card itself, so its buttons clear Android's own bar at the bottom.
    LaunchedEffect(d) { kotlinx.coroutines.delay(150); here.bringIntoView(androidx.compose.ui.geometry.Rect(0f, 0f, size.width.toFloat(), size.height + more)) }
    Column(Modifier.bringIntoViewRequester(here).onSizeChanged { size = it }.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.primaryContainer).padding(16.dp), Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.onPrimaryContainer); Column { Text("${d.setup.name} ${d.setup.versionName} is ready", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer); Text("%.1f MB".format(d.file.length() / 1e6), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer) } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Button({ go { Intent(Intent.ACTION_VIEW).setDataAndType(uri(), APK) } }) { Text("Install") }; FilledTonalButton({ go { Intent.createChooser(Intent(Intent.ACTION_SEND).setType(APK).putExtra(Intent.EXTRA_STREAM, uri()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), d.setup.name) } }) { Text("Share") }; FilledTonalButton({ save.launch(d.file.name) }) { Text("Save") } }
    }
}

/** The signing key can leave the phone, because losing it means no exported app can ever be updated again. */
@Composable private fun KeyRows(hub: Hub, say: (String) -> Unit) {
    val c = LocalContext.current; val scope = rememberCoroutineScope(); var tick by remember { mutableIntStateOf(0) }; val has = remember(tick, Exporter.state.collectAsState().value) { Exporter.hasKey(hub) }
    // Android may build this page anew while its own file window is open. What is on its way in or out has to outlast that.
    var ask by kept { false }; var out by rememberSaveable { mutableStateOf<ByteArray?>(null) }; var got by rememberSaveable { mutableStateOf<ByteArray?>(null) }; var fresh by remember { mutableStateOf<SigningKey?>(null) }; var working by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-pkcs12")) { u -> val b = out; out = null; if (u != null) scope.launch { runCatching { withContext(Dispatchers.IO) { c.contentResolver.openOutputStream(u)!!.use { it.write(b!!) } } }.onSuccess { say("Key saved. Keep the password somewhere safe too") }.onFailure { say("The key couldn't be saved") } } }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) runCatching { c.contentResolver.openInputStream(u)!!.use { i -> i.readBytes().also { require(it.size < 1_000_000) } } }.onSuccess { got = it }.onFailure { say("That file couldn't be opened") } }
    fun take(k: SigningKey) { Exporter.keep(hub, k); fresh = null; tick++; say("Exports now use this key") }
    Heading("Signing key"); Text("Android only installs an update that is signed with the same key as before. Yours is made on this phone and stays here until you save a copy.", Modifier.padding(4.dp, 0.dp, 4.dp, 10.dp), MaterialTheme.colorScheme.onSurfaceVariant)
    ItemRow(0, 2, "Save a copy", if (working) "Working" else if (has) "Protected with a password you choose" else "Makes your key now", Icons.Rounded.Key, { if (!working) ask = true }); ItemRow(1, 2, "Use another key", "Open a .p12 or .pfx file", Icons.Rounded.FileOpen, { open.launch(arrayOf("*/*")) })
    if (ask) Password("Save your signing key", "Choose a password of at least 6 characters. Nobody can recover it for you.", "Save", 6, { ask = false }) { pw -> ask = false; working = true; scope.launch { runCatching { withContext(Dispatchers.Default) { Exporter.keyOrNew(hub).save(pw.toCharArray()) } }.onSuccess { out = it; tick++; save.launch("flowrivo-signing-key.p12") }.onFailure { say(it.message ?: "The key couldn't be read") }; working = false } }
    got?.let { b -> Password("Open the key", "Enter the password it was saved with.", "Open", 1, { got = null }) { pw -> got = null; scope.launch { runCatching { withContext(Dispatchers.Default) { SigningKey.open(b, pw.toCharArray()) } }.onSuccess { k -> val old = withContext(Dispatchers.Default) { Exporter.key(hub) }; if (has && old?.cert != k.cert) fresh = k else take(k) }.onFailure { say(it.message ?: "That didn't open") } } } }
    fresh?.let { k -> Confirm("Replace your signing key?", "Apps you exported with the old key can't be updated with this one. Save a copy of the old key first if you still need it.", "Replace", { fresh = null }, true) { take(k) } }
}

@Composable private fun Password(title: String, text: String, yes: String, min: Int, no: () -> Unit, ok: (String) -> Unit) { var v by remember { mutableStateOf("") }; AlertDialog(no, title = { Text(title) }, text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Text(text); OutlinedTextField(v, { v = it }, Modifier.fillMaxWidth(), label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)) } }, confirmButton = { TextButton({ ok(v) }, enabled = v.length >= min) { Text(yes) } }, dismissButton = { TextButton(no) { Text("Cancel") } }) }
