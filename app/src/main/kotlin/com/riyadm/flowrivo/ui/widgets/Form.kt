package com.riyadm.flowrivo.ui.widgets

import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.system.*
import com.riyadm.flowrivo.ui.*

/** Tints %variables inside a text box so they stand out from ordinary text. */
class VarTint(private val c: Color) : VisualTransformation { override fun filter(text: AnnotatedString): TransformedText { val b = AnnotatedString.Builder(text.text); Regex("%+[A-Za-z][A-Za-z0-9_]*(\\([^)]*\\))?").findAll(text.text).forEach { b.addStyle(SpanStyle(c, fontWeight = FontWeight.Medium), it.range.first, it.range.last + 1) }; return TransformedText(b.toAnnotatedString(), OffsetMapping.Identity) } }

fun displayNames(t: FieldType, raw: String): String? { val h = Hub.orNull ?: return null; return when (t) { FieldType.TASK -> h.store.now.findTask(raw)?.name; FieldType.FLOW -> h.store.now.findFlow(raw)?.name; FieldType.SCREEN -> h.store.now.screen(raw)?.name; FieldType.APP -> if ('%' in raw) null else raw.split(',').joinToString { Apps.label(h.app, it.trim()) }; FieldType.PLUGIN -> raw.split('|').getOrNull(1)?.ifBlank { null } ?: raw.substringBefore('/').let { p -> Apps.label(h.app, p) }; FieldType.SOUND -> soundName(raw) ?: raw.substringAfterLast('/').ifBlank { raw }; FieldType.FILE, FieldType.FOLDER, FieldType.IMAGE -> raw.substringAfterLast('/').ifBlank { raw }; else -> null } }

/** Sounds picked from Android come as an address that carries their name. */
private fun soundName(raw: String): String? = if (raw.startsWith("content:")) runCatching { Uri.parse(raw).getQueryParameter("title") }.getOrNull()?.ifBlank { null } else null

/** Off where a variable would make no sense, such as the app's own settings. */
private val LocalVars = compositionLocalOf { true }
/** On where a number has to fit its limits before it is kept, which is the case for the app's own settings. */
private val LocalStrict = compositionLocalOf { false }

/** The line at the top of a form, with a button that opens everything else the reference says about it. */
@Composable fun About(line: String, ref: String) { var open by kept { false }; val known = remember(ref) { com.riyadm.flowrivo.ui.pages.Reference.find(ref) != null }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Text(line, Modifier.weight(1f), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge); if (known) IconButton({ open = true }) { Icon(Icons.AutoMirrored.Rounded.HelpOutline, "Help", tint = MaterialTheme.colorScheme.primary) } }
    if (open) FullDialog({ open = false }) { com.riyadm.flowrivo.ui.pages.ReferenceEntry(ref) { open = false } }
}

/** Builds the form for an action or trigger from its fields. */
@Composable
fun FieldForm(fields: List<Field>, args: Map<String, String>, locals: List<Pair<String, String>>, plugin: String = Plugins.EDIT_SETTING, vars: Boolean = true, set: (String, String) -> Unit) = CompositionLocalProvider(LocalVars provides vars) {
    fun v(k: String) = args[k] ?: fields.firstOrNull { it.key == k }?.default.orEmpty()
 fun shown(f: Field) = f.showIf?.let { (k, l) -> v(k) in l } ?: true
    val main = fields.filter { !it.advanced && shown(it) }; val more = fields.filter { it.advanced && shown(it) }; var open by kept { more.any { args[it.key].let { a -> a != null && a != it.default } } }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        main.forEach { key(it.key) { FieldInput(it, v(it.key), args[it.key] != null, locals, plugin, if (it.key == "place" || it.type == FieldType.PLACE) v("radius").toIntOrNull()?.takeIf { fields.any { f -> f.key == "radius" } } else null) { a, b -> set(a, b) } } }
        if (more.isNotEmpty()) { TextButton({ open = !open }, contentPadding = PaddingValues(4.dp, 8.dp)) { Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null); Spacer(Modifier.width(8.dp)); Text(if (open) "Fewer options" else "More options") }; AnimatedVisibility(open) { Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { more.forEach { key(it.key) { FieldInput(it, v(it.key), args[it.key] != null, locals, plugin, null) { a, b -> set(a, b) } } } } } }
    }
}

/** With very large text, a long label no longer fits on the edge of its box and would lie across whatever is above it. */
@Composable internal fun longLabel(label: String) = label.length > 20 && LocalDensity.current.fontScale > 1.3f
@Composable private fun Named(label: String, above: Boolean, box: @Composable (Modifier) -> Unit) = if (!above) box(Modifier.fillMaxWidth()) else Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { Text(label, Modifier.clearAndSetSemantics { }, MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge); box(Modifier.fillMaxWidth().semantics { contentDescription = label }) }

/** Whether these labels fit next to each other as buttons. With large text or on a narrow phone they'd lose their last words, and a list shows them whole. */
@Composable private fun sideBySide(labels: List<String>, width: Dp): Boolean { val m = rememberTextMeasurer(); val style = MaterialTheme.typography.labelLarge; val room = with(LocalDensity.current) { (width / labels.size - 26.dp).toPx() }; return labels.all { m.measure(it, style, maxLines = 1).size.width <= room } }

/** Why a plain number can't be used, for places where it can't be a variable either. */
internal fun numberProblem(f: Field, text: String): String? = if (f.type != FieldType.NUMBER || text.trim().toIntOrNull()?.let { it in f.min..f.max } == true) null else if (f.max == Int.MAX_VALUE) "Use ${f.min} or more" else "Use a number from ${f.min} to ${f.max}"

/** A form over the app's own settings. What you type stays as you typed it, and counts from the moment it makes sense, so a number can be cleared and written again. */
@Composable fun PrefForm(fields: List<Field>, now: Map<String, String>, set: (String, String) -> Unit) { var typed by kept { HashMap<String, String>() }
    CompositionLocalProvider(LocalStrict provides true) { FieldForm(fields, now + typed, emptyList(), vars = false) { k, v -> val ok = fields.firstOrNull { it.key == k }?.let { numberProblem(it, v) } == null; typed = HashMap(typed).apply { if (ok) remove(k) else put(k, v) }; if (ok) set(k, v) } }
}

@Composable
private fun FieldInput(f: Field, value: String, touched: Boolean, locals: List<Pair<String, String>>, plugin: String, radius: Int?, set: (String, String) -> Unit) {
    val c = LocalContext.current; var pick by kept { false }; var vars by kept { false }; val put = { s: String -> set(f.key, s) }; val label = f.label; val canVar = LocalVars.current; val above = longLabel(label)
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { runCatching { c.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) }; put(realPath(it) ?: it.toString()) } }
    val openDir = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u -> u?.let { put(realPath(it) ?: it.toString()) } }
    val ringtone = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> @Suppress("DEPRECATION") r.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)?.let { put(it.toString()) } }
    val contact = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> r.data?.data?.let { u -> c.contentResolver.query(u, arrayOf("data1"), null, null, null)?.use { q -> if (q.moveToFirst()) put(q.getString(0)) } } }
    val strict = LocalStrict.current; val wrong = if (strict) numberProblem(f, value) else null
    @Composable fun box(icon: ImageVector? = null, onIcon: () -> Unit = {}, desc: String = "", kb: KeyboardType = KeyboardType.Text, lines: Int = 1, mono: Boolean = false, shown: String = value, ro: Boolean = false, insert: Boolean = true) {
        var tf by remember { mutableStateOf(TextFieldValue(shown, TextRange(shown.length))) }; if (tf.text != shown) tf = TextFieldValue(shown, TextRange(shown.length))
        Named(label, above) { m -> OutlinedTextField(tf, { tf = it; if (!ro && it.text != value) put(it.text) }, m, readOnly = ro, label = if (above) null else ({ Text(label) }), placeholder = f.hint.takeIf { it.isNotBlank() }?.let { { Text(it, maxLines = if (lines > 1) 3 else 1) } }, singleLine = lines == 1, minLines = lines, maxLines = if (lines > 1) 16 else 1, textStyle = if (mono) MaterialTheme.typography.bodyMedium.copy(fontFamily = Mono) else LocalTextStyle.current, visualTransformation = VarTint(LocalFlow.current.doInk), suffix = f.unit.takeIf { it.isNotEmpty() }?.let { { Text(it) } }, isError = wrong != null, supportingText = wrong?.let { { Text(it) } }, keyboardOptions = KeyboardOptions(keyboardType = kb, autoCorrectEnabled = !mono),
            trailingIcon = if (!(insert && canVar) && icon == null) null else ({ Row { if (insert && canVar) IconButton({ vars = true }) { Icon(Icons.Rounded.DataObject, "Insert variable") }; if (icon != null) IconButton(onIcon) { Icon(icon, desc) } } })) }
        if (vars) VariableSheet(locals, { vars = false }) { x -> val s = tf.selection.max.coerceIn(0, tf.text.length); val n = if (f.type == FieldType.VARIABLE) cleanName(x) else tf.text.substring(0, s) + x + tf.text.substring(s); tf = TextFieldValue(n, TextRange((s + x.length).coerceAtMost(n.length))); put(n) }
    }
    @Composable fun full(body: @Composable () -> Unit) = FullDialog({ pick = false }, body)
    @Composable fun choose(items: List<Pair<String, String>>, empty: String) { var open by remember { mutableStateOf(false) }; ExposedDropdownMenuBox(open, { open = it }) { Named(label, above) { m -> OutlinedTextField(items.firstOrNull { it.first == value }?.second ?: value, {}, m.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable), readOnly = true, label = if (above) null else ({ Text(label) }), trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) }) }; ExposedDropdownMenu(open, { open = false }) { if (!f.required && f.type != FieldType.CHOICE) DropdownMenuItem({ Text("None") }, { open = false; put("") }); items.forEach { (k, l) -> DropdownMenuItem({ Text(l) }, { open = false; put(k) }) }; if (items.isEmpty()) DropdownMenuItem({ Text(empty) }, { open = false }, enabled = false) } } }

    when (f.type) {
        FieldType.SWITCH -> Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).toggleable(truthy(value), role = Role.Switch) { put("$it") }.heightIn(min = 48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(f.label, style = MaterialTheme.typography.bodyLarge); if (f.hint.isNotBlank()) Text(f.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }; if ('%' in value) Text(value, color = LocalFlow.current.doInk) else Switch(truthy(value), null) }
        FieldType.CHOICE -> if (f.choices.size > 3 || f.choices.sumOf { it.label.length } >= 30) choose(f.choices.map { it.id to it.label }, "") else BoxWithConstraints(Modifier.fillMaxWidth()) { if (!sideBySide(f.choices.map { it.label }, maxWidth)) choose(f.choices.map { it.id to it.label }, "") else Column { Text(f.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.height(6.dp)); SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) { f.choices.forEachIndexed { i, o -> SegmentedButton(value == o.id, { put(o.id) }, SegmentedButtonDefaults.itemShape(i, f.choices.size), icon = {}) { Text(o.label, maxLines = 1) } } } } }
        FieldType.SLIDER -> { val n = value.toFloatOrNull(); if (n == null) box() else Column { Row { Text(f.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge); Text("${n.toInt()}${if (f.unit.length > 1) " " else ""}${f.unit}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary) }; Slider(n.coerceIn(f.min.toFloat(), f.max.toFloat()), { put("${Math.round(it)}") }, Modifier.semantics { contentDescription = f.label }, valueRange = f.min.toFloat()..f.max.toFloat()) } }
        FieldType.NUMBER -> box(kb = if (strict && f.min >= 0) KeyboardType.Number else if (!canVar) KeyboardType.Decimal else KeyboardType.Text); FieldType.LONG_TEXT -> box(lines = 3); FieldType.CODE -> box(lines = 6, mono = true)
        FieldType.VARIABLE -> box(shown = if (value.isBlank()) "" else "%" + cleanName(value))
        FieldType.TIME -> { box(Icons.Rounded.Schedule, { pick = true }, "Pick a time"); if (pick) TimeDialog(f.label, value.substringAfterLast(','), { pick = false }) { pick = false; put(if (',' in value) value.substringBeforeLast(',') + ", $it" else it) } }
        FieldType.COLOR -> { box(Icons.Rounded.Palette, { pick = true }, "Pick a colour"); if (pick) ColorDialog(value, { pick = false }) { pick = false; put(it) } }
        FieldType.ICON -> PickRow(f.label, value.ifBlank { "Default" }, { Icon(IconArt.vector(value), null, tint = MaterialTheme.colorScheme.primary) }, { pick = true }).also { if (pick) full { IconPicker(value, { pick = false }) { pick = false; put(it) } } }
        FieldType.APP -> { val multi = f.key == "apps" || f.label == "Apps"; if ('%' in value) box(Icons.Rounded.Apps, { pick = true }, "Pick an app") else PickRow(f.label, value.split(',').filter { it.isNotBlank() }.joinToString { Apps.label(c, it) }.ifBlank { if (f.required) "Choose" else f.hint.ifBlank { "Any" } }, { if (value.isNotBlank()) AppIcon(value.substringBefore(',').substringBefore('/'), 28.dp) else Icon(Icons.Rounded.Apps, null) }, { pick = true }, if (canVar) ({ put("%") }) else null, if (value.isNotBlank() && !f.required) ({ put("") }) else null); if (pick) full { AppPicker(value, multi || !f.required && f.key == "app", { pick = false }) { pick = false; put(it) } } }
        FieldType.PLACE -> { box(Icons.Rounded.Place, { pick = true }, "Pick on a map"); if (pick) full { PlacePicker(value, radius, { pick = false }) { a, r -> pick = false; put(a); if (radius != null) set("radius", "$r") } } }
        FieldType.FILE -> box(Icons.Rounded.Description, { openFile.launch(arrayOf("*/*")) }, "Browse"); FieldType.FOLDER -> box(Icons.Rounded.Folder, { openDir.launch(null) }, "Browse"); FieldType.IMAGE -> box(Icons.Rounded.Image, { openFile.launch(arrayOf("image/*")) }, "Browse")
        FieldType.SOUND -> Column { box(Icons.Rounded.MusicNote, { ringtone.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER).putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)) }, "Choose a sound"); soundName(value)?.let { Text(it, Modifier.padding(horizontal = 16.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) } }; FieldType.CONTACT -> box(Icons.Rounded.Person, { runCatching { contact.launch(Intent(Intent.ACTION_PICK, android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI)) } }, "Choose a contact", KeyboardType.Text)
        FieldType.TASK -> choose(Hub.get.store.now.tasks.sortedBy { it.name.lowercase() }.map { it.id to it.name }, "Make a task first"); FieldType.FLOW -> choose(Hub.get.store.now.flows.sortedBy { it.name.lowercase() }.map { it.id to it.name }, "No flows yet"); FieldType.SCREEN -> choose(Hub.get.store.now.screens.sortedBy { it.name.lowercase() }.map { it.id to it.name }, "Design a screen first")
        FieldType.DAYS -> DaysInput(f.label, value, put)
        FieldType.WIFI -> { val cur = remember { Hub.get.builtins.get("SSID").orEmpty() }; box(); if (cur.isNotBlank() && value != cur) AssistChip({ put(cur) }, { Text("Use \"$cur\"") }, leadingIcon = { Icon(Icons.Rounded.Wifi, null, Modifier.size(18.dp)) }) }
        FieldType.BLUETOOTH -> { val l = remember { runCatching { @Suppress("MissingPermission") c.getSystemService(android.bluetooth.BluetoothManager::class.java).adapter.bondedDevices.mapNotNull { it.name }.distinct() }.getOrDefault(emptyList()) }; box(); if (l.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { l.take(8).forEach { n -> FilterChip(value == n, { put(n) }, { Text(n) }) } } }
        FieldType.CALENDAR -> { val l = remember { runCatching { Calendars.list(c) }.getOrDefault(emptyList()) }; if (l.isEmpty()) box() else choose(l.map { "${it.first}" to it.second }, "No calendars") }
        FieldType.PLUGIN -> PluginInput(f, value, plugin, put)
        FieldType.NFC, FieldType.DATE, FieldType.TEXT -> box()
    }
}

@Composable private fun PickRow(label: String, value: String, icon: @Composable () -> Unit, open: () -> Unit, variable: (() -> Unit)? = null, clear: (() -> Unit)? = null) = Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = open).heightIn(min = 60.dp).padding(start = 16.dp, end = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { icon(); Column(Modifier.weight(1f).padding(vertical = 8.dp)) { Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(value, style = MaterialTheme.typography.bodyLarge, maxLines = 2) }; if (clear != null) IconButton(clear) { Icon(Icons.Rounded.Close, "Clear") }; if (variable != null) IconButton(variable) { Icon(Icons.Rounded.DataObject, "Use a variable") } }

@Composable private fun DaysInput(label: String, value: String, put: (String) -> Unit) { val on = value.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet(); Column { Row { Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(Explain.days(value).replaceFirstChar { it.uppercaseChar() }, style = MaterialTheme.typography.labelLarge) }; Spacer(Modifier.height(8.dp)); BoxWithConstraints { val two = maxWidth < 336.dp
        @Composable fun RowScope.day(n: Int, short: String, name: String) { val x = n in on; val src = remember { MutableInteractionSource() }; val shape = CircleShape; val mark = if (two) Modifier.fillMaxWidth().padding(2.dp).fillMaxHeight() else Modifier.widthIn(max = 44.dp).fillMaxWidth().aspectRatio(1f).padding(1.dp)
            Box(Modifier.weight(1f).height(48.dp).toggleable(x, src, null, role = Role.Checkbox) { put((if (x) on - n else on + n).sorted().joinToString(",")) }.semantics { contentDescription = name }, Alignment.Center) { Box(mark.clip(shape).background(if (x) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh).focusRing(src, shape).indication(src, LocalIndication.current), Alignment.Center) { CapText(1.3f) { Text(short, Modifier.clearAndSetSemantics { }, color = if (x) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleSmall, maxLines = 1) } } } }
        val names = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
        if (two) Column { Row { (1..4).forEach { day(it, names[it - 1].take(3), names[it - 1]) } }; Row { (5..7).forEach { day(it, names[it - 1].take(3), names[it - 1]) } } } else Row(Modifier.widthIn(max = 420.dp).fillMaxWidth()) { (1..7).forEach { day(it, names[it - 1].take(1), names[it - 1]) } }
    } } }

@Composable private fun PluginInput(f: Field, value: String, action: String, put: (String) -> Unit) {
    val c = LocalContext.current; val l = remember(action) { Plugins.list(c, action) }; var open by remember { mutableStateOf(false) }; var want by keptOrNull<android.content.ComponentName>(); val cur = remember(value) { runCatching { Plugins.decode(value) }.getOrNull() }
    val go = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> val w = want; val d = r.data; val b = d?.getBundleExtra(Plugins.BUNDLE); if (r.resultCode == android.app.Activity.RESULT_OK && w != null && b != null) put(Plugins.saved(w, d, b)) }
    fun edit(n: android.content.ComponentName) { want = n; val i = Intent(action).setComponent(n); if (cur?.activity == n) { i.putExtra(Plugins.BUNDLE, cur.bundle); i.putExtra(Plugins.BLURB, cur.blurb) }; Plugins.introduce(i); runCatching { go.launch(i) } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { if (cur != null) PickRow(Apps.label(c, cur.activity.packageName), cur.blurb.ifBlank { "Set up" }, { AppIcon(cur.activity.packageName, 32.dp) }, { edit(cur.activity) }); if (l.isEmpty()) Text("No installed app offers plugins of this kind. Apps made for Tasker or Locale show up here.", color = MaterialTheme.colorScheme.onSurfaceVariant) else { FilledTonalButton({ open = true }) { Text(if (cur == null) "Choose a plugin" else "Use another") }; DropdownMenu(open, { open = false }) { l.forEach { (n, a, b) -> DropdownMenuItem({ Text(if (a == b) a else "$b: $a") }, { open = false; edit(n) }, leadingIcon = { AppIcon(n.packageName, 24.dp) }) } } } }
}

fun realPath(u: Uri): String? = Hub.get.app.let { c -> if (Files.canAll(c)) Files.path(c, u) else null }

/** Edits a condition as a small tree of tests. */
@Composable fun CondEditor(c: Cond, locals: List<Pair<String, String>>, depth: Int = 0, remove: (() -> Unit)? = null, set: (Cond) -> Unit) { when (c) {
    is Cond.Test -> Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainer).padding(12.dp), Arrangement.spacedBy(8.dp)) {
        var open by remember { mutableStateOf(false) }; FieldInput(Field("l", "Check this", FieldType.TEXT, hint = "%BATT"), c.left, true, locals, "", null) { _, v -> set(c.copy(left = v)) }
        Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { FilledTonalButton({ open = true }) { Text(c.op.label); Icon(Icons.Rounded.ArrowDropDown, null) }; DropdownMenu(open, { open = false }) { Op.entries.forEach { o -> DropdownMenuItem({ Text(o.label.replaceFirstChar { it.uppercase() }) }, { open = false; set(c.copy(op = o)) }) } } }; if (remove != null) IconButton(remove) { Icon(Icons.Rounded.Delete, "Remove this check") } }
        if (!c.op.unary) FieldInput(Field("r", "Against", FieldType.TEXT, hint = "20"), c.right, true, locals, "", null) { _, v -> set(c.copy(right = v)) }
    }
    is Cond.Group -> Column(Modifier.fillMaxWidth().padding(start = if (depth > 0) 12.dp else 0.dp), Arrangement.spacedBy(8.dp)) { ModeChips(c.mode) { set(c.copy(mode = it)) }; c.items.forEachIndexed { i, x -> CondEditor(x, locals, depth + 1, { set(c.copy(items = c.items.filterIndexed { j, _ -> j != i })) }) { n -> set(c.copy(items = c.items.mapIndexed { j, o -> if (j == i) n else o })) } }; Row { TextButton({ set(c.copy(items = c.items + Cond.Test())) }) { Text("Add check") }; if (depth < 2) TextButton({ set(c.copy(items = c.items + Cond.Group(GroupMode.ANY, listOf(Cond.Test())))) }) { Text("Add group") }; if (remove != null) TextButton(remove) { Text("Remove group") } } }
} }
/** How the checks below combine. One button rather than four chips, so it fits any width. */
@Composable fun ModeChips(m: GroupMode, set: (GroupMode) -> Unit) { val o = listOf(GroupMode.ALL to ("All of these" to "Every one has to be true"), GroupMode.ANY to ("Any of these" to "One is enough"), GroupMode.ONE to ("Exactly one" to "One, and no more than one"), GroupMode.NONE to ("None of these" to "They all have to be false")); var open by remember { mutableStateOf(false) }
    Box { FilledTonalButton({ open = true }, contentPadding = PaddingValues(16.dp, 8.dp, 10.dp, 8.dp)) { Text(o.first { it.first == m }.second.first); Spacer(Modifier.width(4.dp)); Icon(Icons.Rounded.ArrowDropDown, "Change") }
        DropdownMenu(open, { open = false }) { o.forEach { (k, t) -> DropdownMenuItem({ Column { Text(t.first); Text(t.second, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }, { open = false; set(k) }, trailingIcon = if (k == m) ({ Icon(Icons.Rounded.Check, "Chosen") }) else null) } } }
}
