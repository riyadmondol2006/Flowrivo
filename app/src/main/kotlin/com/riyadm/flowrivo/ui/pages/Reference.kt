package com.riyadm.flowrivo.ui.pages

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.actions.AllActions
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.engine.TriggerRegistry
import com.riyadm.flowrivo.screens.Elements
import com.riyadm.flowrivo.system.Needs
import com.riyadm.flowrivo.ui.*
import com.riyadm.flowrivo.ui.widgets.*

/** Everything the app can do, written down from the same lists the app works with. There is no text here that could fall behind. */
object Reference {
    enum class Kind(val letter: Char, val one: String, val many: String) { ACTION('a', "Action", "Actions"), TRIGGER('t', "Trigger", "Triggers"), ELEMENT('e', "Screen element", "Screen elements") }
    class Entry(
        val kind: Kind, val id: String, val title: String, val group: String, val icon: String, val line: String,
        val fields: List<Field> = emptyList(), val gives: List<Output> = emptyList(), val needs: Set<Need> = emptySet(), val minSdk: Int = 0, val note: String = "", private val keywords: String = "",
        /** For triggers, whether it lasts for a while or is over at once. */
        val lasts: Boolean? = null,
        /** What a screen element reports, as the names in [Elements.EVENT]. */
        val events: List<String> = emptyList(),
        /** Fields that nearly every element has. */
        val common: List<Field> = emptyList(),
        val scripts: List<String> = emptyList(),
    ) {
        val ref = "${kind.letter}-$id"
        private val near = "$line $keywords $group $id"; private val far = (fields.map { it.label } + gives.map { "%${it.name} ${it.label}" } + events.map { Elements.EVENT[it].orEmpty() } + scripts).joinToString(" ")
        /** How well it fits, or 0 when a word is nowhere to be found. */
        fun fits(words: List<String>, whole: String): Int { if (words.any { w -> !title.contains(w, true) && !near.contains(w, true) && !far.contains(w, true) }) return 0
            return 1 + (if (title.equals(whole, true)) 32 else 0) + (if (title.startsWith(whole, true)) 16 else 0) + (if (title.contains(whole, true)) 8 else 0) + words.sumOf { w -> (if (title.contains(w, true)) 4L else if (near.contains(w, true)) 2L else 0L) }.toInt() }
    }

    val all: List<Entry> by lazy {
        val scripts = ScriptLibrary.functions.groupBy({ it.action }) { "${it.name}(${it.params.replace(",", ", ")})" }
        AllActions.registry.all.map { it.spec }.map { s -> Entry(Kind.ACTION, s.id, s.title, s.category.label, ACTION_ICON[s.category].orEmpty(), s.summary, s.fields, s.outputs, s.needs, s.minSdk, s.note, s.keywords, scripts = scripts[s.id].orEmpty() + call(s)) } +
            TriggerRegistry.all.map { it.spec }.map { s -> Entry(Kind.TRIGGER, s.id, s.title, s.category.label, TRIGGER_ICON[s.category].orEmpty(), s.summary, s.fields, s.outputs, s.needs, s.minSdk, s.note, s.keywords, lasts = s.kind == TriggerKind.STATE) } +
            Entry(Kind.ELEMENT, "screen", "Whole screen", "Layout", "widgets", "What a screen reports as a whole, whatever is on it", events = Elements.PAGE) +
            Elements.all.map { k -> Entry(Kind.ELEMENT, k.id, k.label, k.group, k.icon, Elements.LINE[k.id].orEmpty(), k.props.filter { p -> Elements.common.none { it === p } }, events = k.events, common = k.props.filter { p -> Elements.common.any { it === p } }) }
    }
    private val byRef by lazy { all.associateBy { it.ref } }
    fun find(ref: String): Entry? = byRef[ref]
    fun search(q: String): List<Entry> { val w = q.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }; if (w.isEmpty()) return all; return all.map { it to it.fits(w, q.trim()) }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first } }

    /** How a script runs it, with the names its fields go by. */
    private fun call(s: ActionSpec) = "fl.action('${s.id}'" + (if (s.fields.isEmpty()) "" else s.fields.joinToString(", ", ", { ", " }") { it.key }) + ")"
    fun android(sdk: Int) = "Android " + when (sdk) { 26 -> "8"; 27 -> "8.1"; 32 -> "12L"; in 28..31 -> "${sdk - 19}"; else -> "${sdk - 20}" }

    private val UNITS = mapOf("s" to "seconds", "ms" to "milliseconds", "m" to "metres", "min" to "minutes", "h" to "hours", "d" to "days", "px" to "pixels")
    /** What goes into a field, in words. */
    fun wants(f: Field): String {
        fun range(): String { val u = f.unit.ifEmpty { null }?.let { UNITS[it] ?: it }; val r = when { f.max != Int.MAX_VALUE -> " from ${f.min} to ${f.max}"; f.min > 0 -> ", ${f.min} or more"; else -> "" }; return if (u == "%") "$r%" else r + if (u == null) "" else if (r.isEmpty()) " of $u" else " $u" }
        val what = when (f.type) {
            FieldType.TEXT -> "Text"; FieldType.LONG_TEXT -> "Text, as long as you like"; FieldType.CODE -> "Code"; FieldType.NUMBER, FieldType.SLIDER -> "A number" + range(); FieldType.SWITCH -> "On or off"
            FieldType.CHOICE -> "One of: " + f.choices.joinToString(", ") { it.label }
            FieldType.APP -> "An app"; FieldType.FILE -> "A file"; FieldType.FOLDER -> "A folder"; FieldType.TASK -> "One of your tasks"; FieldType.FLOW -> "One of your flows"; FieldType.SCREEN -> "One of your screens"
            FieldType.COLOR -> "A colour, such as #FF8800"; FieldType.ICON -> "An icon"; FieldType.CONTACT -> "A phone number, or somebody from your contacts"; FieldType.PLACE -> "A place, as latitude,longitude"; FieldType.VARIABLE -> "The name of a variable"
            FieldType.TIME -> "A time, such as 07:30"; FieldType.DATE -> "A date, such as 2026-12-31"; FieldType.SOUND -> "A sound"; FieldType.IMAGE -> "A picture"; FieldType.WIFI -> "The name of a Wi-Fi network"; FieldType.BLUETOOTH -> "The name of a Bluetooth device"
            FieldType.CALENDAR -> "One of your calendars"; FieldType.DAYS -> "Days of the week, from 1 for Monday to 7 for Sunday"; FieldType.NFC -> "An NFC tag"; FieldType.PLUGIN -> "A plugin and its settings"
        }
        val start = when { f.default.isBlank() -> ""; f.type == FieldType.SWITCH -> if (truthy(f.default)) "Starts on" else ""; f.type == FieldType.CHOICE -> f.choices.firstOrNull { it.id == f.default && it !== f.choices[0] }?.let { "Starts as ${it.label}" }.orEmpty(); else -> "Starts as ${f.default.replace("\n", ", ")}" }
        return listOf(what, start, if (f.required) "Has to be filled in" else "").filter { it.isNotEmpty() }.joinToString(". ")
    }
    /** When a field is there at all, if that depends on another one. */
    fun appears(f: Field, among: List<Field>): String = f.showIf?.let { (k, l) -> val o = among.firstOrNull { it.key == k }; "Only when ${o?.label ?: k} is " + l.map { v -> o?.choices?.firstOrNull { it.id == v }?.label ?: if (o?.type == FieldType.SWITCH) (if (truthy(v)) "on" else "off") else v }.joinToString(" or ") }.orEmpty()
}

/** Categories first, then what's in one. A search goes through everything at once. */
@Composable fun ReferencePage(back: () -> Unit) {
    var q by kept { "" }; var group by keptOrNull<String>(); var open by keptOrNull<String>(); val pane = LocalPane.current; val two = twoPanes() && !pane; val e = open?.let(Reference::find)
    val start = rememberLazyListState(); val inside = rememberSaveable(group, q, saver = LazyListState.Saver) { LazyListState() }
    BackHandler(group != null && q.isBlank()) { group = null }; BackHandler(q.isNotEmpty()) { q = "" }; BackHandler(e != null && !two) { open = null }
    val list: @Composable () -> Unit = { CompositionLocalProvider(LocalPane provides (pane && group == null)) { Page(if (q.isBlank()) group?.drop(2) ?: "Reference" else "Reference", { if (q.isNotBlank()) q = "" else if (group != null) group = null else back() }) { p -> Wide(p) { Column {
        SearchField(q, { q = it }, "Search ${Reference.all.size} entries", Modifier.padding(16.dp, 4.dp))
        val hits = remember(q, group) { if (q.isNotBlank()) Reference.search(q) else group?.let { g -> Reference.all.filter { it.kind.letter == g[0] && it.group == g.drop(2) } } }
        LazyColumn(state = if (hits == null) start else inside, contentPadding = pad(16.dp, 4.dp, 16.dp, 32.dp)) {
            if (hits == null) Reference.Kind.entries.forEach { k -> val of = Reference.all.filter { it.kind == k }; val groups = of.groupBy { it.group }.toList(); item(k.name) { Heading("${of.size} ${k.many.lowercase()}") }
                itemsIndexed(groups, { _, g -> "${k.letter}-${g.first}" }) { i, (g, l) -> ItemRow(i, groups.size, g, l.take(4).joinToString(", ") { it.title }, IconArt.vector(if (k == Reference.Kind.ELEMENT) l.last().icon else l[0].icon), { group = "${k.letter} $g" }, ink(k)) } }
            else if (hits.isEmpty()) item { Empty(Icons.Rounded.SearchOff, "Nothing matches", "Try a simpler word, such as volume, wifi or list.") }
            else { item { Spacer(Modifier.height(8.dp)) }; itemsIndexed(hits, { _, x -> x.ref }) { i, x -> ItemRow(i, hits.size, x.title, if (q.isBlank()) x.line else "${x.kind.one}. ${x.line}", IconArt.vector(x.icon), { open = x.ref }, ink(x.kind), if (two && x.ref == open) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer) } }
        }
    } } } } }
    if (two) Panes({ if (e != null) key(e.ref) { EntryPage(e) { open = null } } else Page("", {}) { p -> Wide(p) { Empty(IconArt.vector("help"), "Pick an entry", "Its fields, what it needs and what it gives show up here.") } } }, list)
    else if (e != null) CompositionLocalProvider(LocalPane provides false) { key(e.ref) { EntryPage(e) { open = null } } } else list()
}
/** The same colours as in a flow: orange starts it, green does it, indigo shows it. */
@Composable private fun ink(k: Reference.Kind): Color = LocalFlow.current.let { when (k) { Reference.Kind.TRIGGER -> it.whenInk; Reference.Kind.ACTION -> it.doInk; Reference.Kind.ELEMENT -> it.afterInk } }

/** One entry by its reference, for links and the help button in forms. */
@Composable fun ReferenceEntry(ref: String, back: () -> Unit) { val e = Reference.find(ref); if (e == null) ReferencePage(back) else EntryPage(e, back) }

@Composable private fun EntryPage(e: Reference.Entry, back: () -> Unit) { val hub = Hub.get; val soft = MaterialTheme.colorScheme.onSurfaceVariant; val body = MaterialTheme.typography.bodyMedium
    Page(e.title, back, subtitle = "${e.kind.one}, ${e.group}") { p -> Wide(p) { Column(Modifier.verticalScroll(rememberScrollState()).padding(pad(16.dp, 4.dp, 16.dp, 40.dp))) {
        Text(e.line, style = MaterialTheme.typography.bodyLarge); if (e.note.isNotBlank()) { Spacer(Modifier.height(12.dp)); Warn(e.note) }
        e.lasts?.let { Spacer(Modifier.height(8.dp)); Text(if (it) "It lasts for a while, so a flow can do something else when it ends." else "It's over in a moment, so nothing can follow when it ends.", style = body, color = soft) }
        if (e.needs.isNotEmpty() || e.minSdk > Build.VERSION_CODES.O_MR1) { Heading("What it needs"); val tick = rememberResumeTick(); val fine = remember(tick, e) { e.needs.filter { Needs.ok(hub, it) } }; NeedList(hub, e.needs); if (fine.size < e.needs.size && (fine.isNotEmpty() || e.minSdk > 0)) Spacer(Modifier.height(8.dp))
            val n = fine.size + if (e.minSdk > 0) 1 else 0; Column { fine.forEachIndexed { i, x -> ItemRow(i, n, x.label, x.why, Icons.Rounded.Key) { Icon(Icons.Rounded.Check, "Allowed", tint = LocalFlow.current.good) } }
                if (e.minSdk > 0) { val has = Build.VERSION.SDK_INT >= e.minSdk; ItemRow(n - 1, n, "${Reference.android(e.minSdk)} or newer", if (has) "This phone has it" else "This phone has ${Reference.android(Build.VERSION.SDK_INT)}", Icons.Rounded.PhoneAndroid) { Icon(if (has) Icons.Rounded.Check else Icons.Rounded.Close, if (has) "Works here" else "Doesn't work here", tint = if (has) LocalFlow.current.good else LocalFlow.current.bad) } } } }
        val (more, main) = e.fields.partition { it.advanced }; if (main.isNotEmpty()) { Heading("Fields"); FieldRows(main, e.fields) }; if (more.isNotEmpty()) { Heading("Under More options"); FieldRows(more, e.fields) }
        if (e.events.isNotEmpty()) { Heading("Can run a task"); Column { e.events.forEachIndexed { i, x -> BlockRow(i, e.events.size) { Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { Text(Elements.EVENT[x] ?: x, style = MaterialTheme.typography.titleMedium); Elements.GIVES[x]?.let { Text("%value: $it", style = body, color = soft) } } } } } }
        if (e.common.isNotEmpty()) { var all by kept { false }; Heading("Size, place and look"); if (all) FieldRows(e.common, e.common) else Text(e.common.joinToString { it.label }, style = body, color = soft); TextButton({ all = !all }, contentPadding = PaddingValues(4.dp, 8.dp)) { Text(if (all) "Show less" else "Explain these") } }
        if (e.gives.isNotEmpty()) OutputList(e.gives)
        if (e.scripts.isNotEmpty()) { Heading("In JavaScript"); SelectionContainer { Column(Modifier.fillMaxWidth().clip(blockShape(0, 1)).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp), Arrangement.spacedBy(8.dp)) { e.scripts.forEach { Text(it, style = body.copy(fontFamily = Mono)) } } } }
    } } }
}
@Composable private fun FieldRows(l: List<Field>, among: List<Field>) = Column { l.forEachIndexed { i, f -> BlockRow(i, l.size) { Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) { val soft = MaterialTheme.colorScheme.onSurfaceVariant; val body = MaterialTheme.typography.bodyMedium
    Text(f.label, style = MaterialTheme.typography.titleMedium); Text(Reference.wants(f), style = body, color = soft); if (f.hint.isNotBlank()) Text(f.hint, style = body, color = soft, fontWeight = FontWeight.Medium); Reference.appears(f, among).takeIf { it.isNotEmpty() }?.let { Text(it, style = body, color = LocalFlow.current.afterInk) } } } } }
