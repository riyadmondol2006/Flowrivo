package com.riyadm.flowrivo

import com.riyadm.flowrivo.actions.AllActions
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.engine.Sun
import com.riyadm.flowrivo.engine.TriggerRegistry
import com.riyadm.flowrivo.ui.IconArt
import com.riyadm.flowrivo.ui.pages.ACTION_ICON
import com.riyadm.flowrivo.ui.pages.Recipes
import com.riyadm.flowrivo.ui.pages.TRIGGER_ICON
import kotlinx.serialization.Serializable
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

class RegistryTest {
    @Serializable data class Item(val code: Int, val name: String, val group: String)
    @Serializable data class Codes(val actions: List<Item>, val events: List<Item>, val states: List<Item>)
    private val codes = FlowrivoJson.decodeFromString(Codes.serializer(), javaClass.classLoader!!.getResource("import-codes.json")!!.readText())
    private val actions = AllActions.registry.all.map { it.spec }
    private val triggers = TriggerRegistry.all.map { it.spec }

    @Test fun specsAreWellFormed() {
        fun check(id: String, f: List<Field>) { assertEquals("$id has two fields with one key", f.size, f.map { it.key }.toSet().size); f.forEach { x -> if (x.type == FieldType.CHOICE) { assertTrue("$id.${x.key} has no choices", x.choices.isNotEmpty()); assertTrue("$id.${x.key} default isn't a choice", x.choices.any { it.id == x.default }) }; x.showIf?.let { (k, _) -> assertTrue("$id.${x.key} depends on missing $k", f.any { it.key == k }) }; assertTrue(x.label.isNotBlank()) } }
        actions.forEach { check(it.id, it.fields); assertTrue(it.id, it.title.isNotBlank() && it.summary.isNotBlank()) }; triggers.forEach { check(it.id, it.fields); assertTrue(it.id, it.summary.isNotBlank()) }
        assertEquals(Category.entries.toSet(), ACTION_ICON.keys); assertEquals(TriggerCategory.entries.toSet(), TRIGGER_ICON.keys)
        (ACTION_ICON.values + TRIGGER_ICON.values + Recipes.all.map { it.icon }).forEach { assertTrue("no icon $it", it in IconArt.all) }
    }
    @Test fun recipesUseRealStepsAndArguments() = Recipes.all.forEach { r ->
        val (f, t) = r.make(r.fields.associate { it.key to it.default.ifEmpty { "x" } })
        f!!.trigger.leaves().forEach { l -> val s = triggers.firstOrNull { it.id == l.type } ?: error("${r.id}: no trigger ${l.type}"); l.args.keys.forEach { k -> assertTrue("${r.id}: ${l.type} has no $k", s.fields.any { it.key == k }) } }
        t.forEach { x -> assertTrue("${r.id}: ${Blocks.of(x.steps).problems}", Blocks.of(x.steps).problems.isEmpty()); x.steps.forEach { p -> val s = actions.firstOrNull { it.id == p.type } ?: error("${r.id}: no action ${p.type}"); p.args.forEach { (k, v) -> val fd = s.field(k) ?: error("${r.id}: ${p.type} has no $k"); if (fd.type == FieldType.CHOICE) assertTrue("${r.id}: ${p.type}.$k can't be $v", fd.choices.any { it.id == v }) } } }
    }
    @Test fun sunriseIsRight() { val z = ZoneId.of("Europe/London"); val r = Sun.at(51.5074, -0.1278, LocalDate.of(2026, 6, 21), "sunrise", z)!!; val s = Sun.at(51.5074, -0.1278, LocalDate.of(2026, 6, 21), "sunset", z)!!; assertEquals(4, r.hour); assertTrue("$r", r.minute in 40..46); assertEquals(21, s.hour); assertTrue("$s", s.minute in 19..24); assertNull(Sun.at(78.0, 15.0, LocalDate.of(2026, 6, 21), "sunset", z)) }

    /** Writes the measured coverage so the parity document can't drift from the code. */
    @Test fun coverageReport() {
        val dead = setOf("3rd party", "Zoom", "Deprecated", "Third-party apps"); val special = mapOf(TriggerKind.EVENT to codes.events, TriggerKind.STATE to codes.states); val o = StringBuilder()
        val known = AllActions.registry; fun line(k: String, l: List<Item>, has: (Int) -> String?) { val live = l.filter { it.group !in dead }; val miss = live.filter { has(it.code) == null }; o.append("$k: ${live.size - miss.size} of ${live.size} current, ${l.size - live.size} obsolete left out\n"); miss.groupBy { it.group }.forEach { (g, x) -> o.append("  missing $g: ${x.joinToString { "${it.name} (${it.code})" }}\n") } }
        line("Actions", codes.actions) { known.byCode(it)?.spec?.id }; special.forEach { (k, l) -> line(k.name, l) { TriggerRegistry.byCode(k, it)?.id } }; o.append("Flowrivo actions: ${actions.size}, triggers: ${triggers.size}\n"); File("build/coverage.txt").apply { parentFile.mkdirs(); writeText(o.toString()) }
    }
}

class ScriptLibraryTest {
    /** Each function names one of our actions and its fields. A renamed field would otherwise break scripts without a word. */
    @Test fun everyFunctionFitsItsAction() {
        val bad = ArrayList<String>()
        ScriptLibrary.functions.forEach { f ->
            val spec = com.riyadm.flowrivo.actions.AllActions.registry.find(f.action)?.spec
            if (spec == null) { bad += "${f.name}: no action ${f.action}"; return@forEach }
            f.args.forEach { (k, v) ->
                val field = spec.field(k); if (field == null) { bad += "${f.name}: ${f.action} has no field $k"; return@forEach }
                // Choices written out in the expression have to be real ones.
                if (field.type == FieldType.CHOICE) Regex("(?<=[:?]|^|\\|\\|)'([^']*)'").findAll(v).map { it.groupValues[1] }.filter { o -> field.choices.none { it.id == o } }.forEach { bad += "${f.name}: $k has no option \"$it\"" }
            }
        }
        assertEquals(emptyList<String>(), bad)
    }
    /** Android shows a page only the methods marked for it, and one that is overridden without the mark is gone. */
    @Test fun scriptsCanReachTheWholeBridge() {
        val mark = android.webkit.JavascriptInterface::class.java; val base = com.riyadm.flowrivo.actions.ScriptBridge::class.java
        val asked = Regex("__f\\.(\\w+)\\(").findAll(ScriptLibrary.wrap("", "", emptyMap(), emptyMap()) { "''" }).map { it.groupValues[1] }.toSet()
        listOf("Scripts\$run\$bridge\$1", "ScreenBridge").forEach { n ->
            val c = Class.forName("com.riyadm.flowrivo.actions.$n", false, base.classLoader); assertTrue(n, base.isAssignableFrom(c))
            val open = c.methods.filter { it.isAnnotationPresent(mark) }.map { it.name }.toSet(); assertEquals(n, emptySet<String>(), asked - open)
        }
    }
}
