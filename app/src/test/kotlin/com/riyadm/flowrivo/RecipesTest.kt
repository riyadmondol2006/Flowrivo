package com.riyadm.flowrivo

import com.riyadm.flowrivo.actions.AllActions
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.engine.TriggerRegistry
import com.riyadm.flowrivo.ui.pages.Recipes
import org.junit.Assert.*
import org.junit.Test

/** Every recipe has to make a flow that would run: real steps, real settings, nothing required left empty. */
class RecipesTest {
    private val sample = mapOf("place" to "23.8,90.4", "device" to "My car", "app" to "com.example.music", "apps" to "com.example.video", "url" to "https://example.com/topic", "text" to "*invoice*", "ssid" to "Office")

    private fun check(where: String, fields: List<Field>, args: Map<String, String>): List<String> {
        val bad = ArrayList<String>(); val byKey = fields.associateBy { it.key }
        args.forEach { (k, v) -> val f = byKey[k]; if (f == null) bad += "$where has no setting called $k" else if (f.type == FieldType.CHOICE && '%' !in v && f.choices.none { it.id == v }) bad += "$where: $k can't be $v, only ${f.choices.map { it.id }}" }
        fun value(k: String) = args[k] ?: byKey[k]?.default.orEmpty()
        fields.filter { f -> f.required && f.showIf?.let { (k, l) -> value(k) in l } ?: true && value(f.key).isBlank() }.forEach { bad += "$where needs ${it.key}" }
        return bad
    }

    @Test fun everyRecipeMakesSomethingThatRuns() {
        val bad = ArrayList<String>()
        Recipes.all.forEach { r -> listOf(r.fields.associate { it.key to (sample[it.key] ?: it.default) }, r.fields.associate { it.key to if (it.required) sample[it.key] ?: it.default else it.default }).forEach { a ->
            val (flow, tasks) = r.make(a); assertNotNull(r.id, flow); assertTrue(r.id, tasks.isNotEmpty() && tasks.all { it.steps.isNotEmpty() })
            flow!!.trigger.leaves().forEach { l -> val s = TriggerRegistry.find(l.type)?.spec; if (s == null) bad += "${r.id}: no trigger ${l.type}" else bad += check("${r.id} ${l.type}", s.fields, l.args) }
            tasks.forEach { t -> assertTrue("${r.id}: ${Blocks.of(t.steps).problems}", Blocks.of(t.steps).problems.isEmpty()); t.steps.forEach { s -> val d = AllActions.registry.find(s.type)?.spec; if (d == null) bad += "${r.id}: no action ${s.type}" else bad += check("${r.id} ${s.type}", d.fields, s.args) } }
            assertTrue(r.id, tasks.any { it.id == flow.enterTaskId } && (flow.exitTaskId == null || tasks.any { it.id == flow.exitTaskId }))
        } }
        assertEquals("", bad.distinct().joinToString("\n"))
    }
}
