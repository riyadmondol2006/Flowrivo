package com.riyadm.flowrivo

import com.riyadm.flowrivo.actions.AllActions
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.engine.TriggerRegistry
import com.riyadm.flowrivo.screens.Elements
import com.riyadm.flowrivo.ui.IconArt
import com.riyadm.flowrivo.ui.pages.Reference
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ReferenceTest {
    @Test fun nothingIsMissing() {
        val refs = Reference.all.map { it.ref }; assertEquals(refs.size, refs.toSet().size)
        val want = AllActions.registry.all.map { "a-${it.spec.id}" } + TriggerRegistry.all.map { "t-${it.spec.id}" } + Elements.all.map { "e-${it.id}" } + "e-screen"; assertEquals(want.toSet(), refs.toSet())
        Reference.all.forEach { e -> assertTrue("${e.ref} has no line", e.line.isNotBlank()); assertTrue("${e.ref} has no icon", e.icon in IconArt.all); assertSame(e, Reference.find(e.ref)) }
    }
    @Test fun everyFieldIsExplained() = Reference.all.forEach { e -> (e.fields + e.common).forEach { f ->
        val w = Reference.wants(f); assertTrue("${e.ref}.${f.key}: $w", w.length > 3 && "null" !in w && "  " !in w && !w.endsWith(".")); if (f.type == FieldType.CHOICE) f.choices.forEach { c -> assertTrue(c.label in w) }
        if (f.showIf != null) assertTrue("${e.ref}.${f.key}", Reference.appears(f, e.fields).startsWith("Only when ")) else assertEquals("", Reference.appears(f, e.fields))
    } }
    @Test fun elementsKeepTheirOwnFieldsApart() { val t = Reference.find("e-text")!!; assertTrue(t.fields.any { it.key == "text" }); assertTrue(t.fields.none { it.key == "background" }); assertTrue(t.common.any { it.key == "background" }); assertTrue(Reference.find("e-divider")!!.common.isEmpty()) }
    @Test fun everyEventHasAName() { val used = Elements.all.flatMap { it.events }.toSet() + Elements.PAGE; assertEquals(used, Elements.EVENT.keys); assertTrue(Elements.GIVES.keys.all { it in used }); assertEquals(Elements.all.map { it.id }.toSet(), Elements.LINE.keys) }
    @Test fun searching() {
        assertEquals("a-net.wifi", Reference.search("wi-fi").first { it.kind == Reference.Kind.ACTION }.ref); assertTrue(Reference.search("sms_from").any { it.ref == "t-sms.received" }); assertTrue(Reference.search("setWifi").any { it.ref == "a-net.wifi" }); assertTrue(Reference.search("key pressed").any { it.ref == "e-screen" })
        assertTrue(Reference.search("zzz qqq").isEmpty()); assertEquals(Reference.all.size, Reference.search("  ").size)
    }
    @Test fun versions() { assertEquals(listOf("8.1", "9", "12", "12L", "13", "15").map { "Android $it" }, listOf(27, 28, 31, 32, 33, 35).map(Reference::android)) }

    /** The file for a computer's editor. A copy lands in build/, where a TypeScript compiler can look it over. */
    @Test fun scriptFileDeclaresEverything() {
        val specs = AllActions.registry.all.map { it.spec }; val t = ScriptTypes.write(specs); File("build/${ScriptTypes.FILE}").apply { parentFile.mkdirs(); writeText(t) }
        val made = Regex("^declare function (\\w+)\\(", RegexOption.MULTILINE).findAll(t).map { it.groupValues[1] }.toList(); assertEquals(ScriptLibrary.names.sorted(), made.sorted())
        ScriptLibrary.functions.forEach { f -> val sign = Regex("^declare function ${f.name}\\((.*)\\): ", RegexOption.MULTILINE).find(t)!!.groupValues[1]; f.params.split(',').filter { it.isNotBlank() }.forEach { p -> assertTrue("${f.name}: $p in $sign", Regex("(^|, )${p.trim()}\\??: ").containsMatchIn(sign)) } }
        specs.forEach { assertTrue(it.id, "\n  '${it.id}': {" in t) }; assertFalse("null pointer" in t || "undefined;undefined" in t); assertEquals(t.count { it == '{' }, t.count { it == '}' })
        assertTrue("declare function setWifi(on: boolean | 'on' | 'off'): boolean;" in t); assertTrue("declare function mediaVol(level: string | number, display?: boolean, sound?: boolean): boolean;" in t)
        listOf("rotateImage" to "degrees", "elemTextSize" to "size", "elemPosition" to "x", "call" to "number", "takePhoto" to "camera").forEach { (f, p) -> assertTrue("$f takes a number", Regex("^declare function $f\\(.*\\b$p\\??: [^,)]*\\bnumber\\b", RegexOption.MULTILINE).containsMatchIn(t)) }
    }
}
