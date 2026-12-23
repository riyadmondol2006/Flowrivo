package com.riyadm.flowrivo.core

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

/** What an assistant answers is only taken as far as it fits what exists here. */
class DraftTest {
    private val actions = (CoreActions.all.map { it.spec } + ActionSpec("snd.mode", "Sound mode", Category.AUDIO, "", formOf { choice("mode", "Mode", "sound" to "Sound", "silent" to "Silent"); switch("now", "At once") }.first)).associateBy { it.id }
    private val triggers = listOf(TriggerSpec("time.day", "Day", TriggerCategory.TIME, TriggerKind.STATE, "", formOf { text("days", "Days", type = FieldType.DAYS) }.first), TriggerSpec("time.at", "Time", TriggerCategory.TIME, TriggerKind.EVENT, "", formOf { text("at", "At") }.first)).associateBy { it.id }
    private fun read(s: String) = DraftText.read(s, actions::get, triggers::get)

    @Test fun anAnswerBecomesADraft() {
        val d = read("""Here you are: {"name":"Quiet","summary":"Hush on weekdays","triggers":[{"type":"time.day","args":{"days":[1,2,3]},"not":true}],"steps":[{"type":"snd.mode","args":{"mode":"Silent","now":true},"if":"%BATT < 20"}],"after":[{"type":"snd.mode","args":{"mode":"sound"}}],"restore":true} Enjoy.""")
        assertEquals("Quiet", d.task.name); assertEquals("Hush on weekdays", d.task.note); assertEquals(mapOf("mode" to "silent", "now" to "true"), d.task.steps[0].args); assertEquals(Cond.Test("%BATT", Op.LT, "20"), d.task.steps[0].cond)
        val f = d.flow!!; assertFalse(f.enabled); assertTrue(f.needsReview); assertTrue(f.restoreOnExit); assertEquals(d.task.id, f.enterTaskId); assertEquals(d.after!!.id, f.exitTaskId); val l = f.trigger.leaves().single(); assertEquals("1,2,3", l.args["days"]); assertTrue(l.invert); assertTrue(d.dropped.isEmpty())
    }
    @Test fun whatDoesNotExistIsLeftOutAndNamed() {
        val d = read("""{"name":"x","triggers":[{"type":"time.at","args":{"at":"9:00","zone":"UTC"}},{"type":"moon.full"}],"steps":[{"type":"snd.mode","args":{"mode":"louder","volume":3}},{"type":"rm.everything"}],"after":[{"type":"snd.mode"}]}""")
        assertEquals(1, d.task.steps.size); assertTrue(d.task.steps[0].args.isEmpty()); assertNull(d.after); assertNull(d.flow!!.exitTaskId); assertEquals(mapOf("at" to "9:00"), d.flow!!.trigger.leaves().single().args)
        listOf("moon.full", "rm.everything", "Time: zone", "Sound mode: volume", "\"louder\"", "one moment").forEach { w -> assertTrue("$w in ${d.dropped}", d.dropped.any { w in it }) }
    }
    @Test fun blocksAlwaysClose() {
        val t = read("""{"steps":[{"type":"flow.endif"},{"type":"flow.else"},{"type":"flow.for","args":{"items":"1:3"}},{"type":"flow.if","if":"%x = 1"},{"type":"snd.mode"},{"type":"flow.endfor"},{"type":"flow.break"}]}""").task
        assertEquals(listOf("flow.for", "flow.if", "snd.mode", "flow.break", "flow.endif", "flow.endfor"), t.steps.map { it.type }); assertTrue(Blocks.of(t.steps).problems.isEmpty()); assertEquals("New task", t.name)
    }
    @Test fun nonsenseIsRefused() { listOf("I would rather not.", "{\"steps\":", "[]", "}{").forEach { s -> assertTrue(s, assertThrows(StepFailure::class.java) { read(s) }.message!!.contains("couldn't be read")) }; assertThrows(StepFailure::class.java) { read("{\"steps\":[]}") } }

    @Test fun theConversationIsKept() {
        val a = DraftTurn("Hush on weekdays", read("""{"name":"Quiet","triggers":[{"type":"time.day","args":{"days":"1,2,3,4,5"},"not":true}],"any":true,"steps":[{"type":"snd.mode","args":{"mode":"silent"},"if":"%BATT < 20"}],"after":[{"type":"snd.mode","args":{"mode":"sound"}}]}"""))
        val b = DraftTurn("Also wait a bit", read("""{"name":"Quiet","steps":[{"type":"flow.wait","args":{"s":"5"}}]}""")); val h = DraftText.history(listOf(a, b))
        assertEquals(listOf("user", "assistant", "user", "assistant"), h.map { it.first }); assertEquals("Hush on weekdays", h[0].second); assertEquals("Also wait a bit", h[2].second)
        // Its own answer goes back in the form it came in, so reading it again gives the same draft.
        val again = read(h[1].second); assertEquals(a.draft.task.steps.map { listOf(it.type, it.args, it.cond) }, again.task.steps.map { listOf(it.type, it.args, it.cond) }); assertEquals(a.draft.after!!.steps.map { it.args }, again.after!!.steps.map { it.args }); assertEquals(a.draft.flow!!.trigger.leaves().map { listOf(it.type, it.args, it.invert) }, again.flow!!.trigger.leaves().map { listOf(it.type, it.args, it.invert) }); assertEquals(GroupMode.ANY, again.flow!!.trigger.mode)
        val s = FlowrivoJson.encodeToString(kotlinx.serialization.builtins.ListSerializer(DraftTurn.serializer()), listOf(a, b)); assertEquals(listOf(a, b), FlowrivoJson.decodeFromString(kotlinx.serialization.builtins.ListSerializer(DraftTurn.serializer()), s))
    }
    @Test fun theCatalogNamesEverything() { val c = DraftText.catalog(actions.values, triggers.values); assertTrue("snd.mode | Sound mode | mode(sound/silent), now" in c); assertTrue("time.day | Day | STATE | days" in c); assertFalse('—' in DraftText.RULES) }
}
