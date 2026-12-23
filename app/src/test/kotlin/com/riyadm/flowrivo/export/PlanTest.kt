package com.riyadm.flowrivo.export

import com.riyadm.flowrivo.actions.AllActions
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.system.Pack
import org.junit.Assert.*
import org.junit.Test

class PlanTest {
    private fun task(vararg s: Pair<String, Map<String, String>>) = Samples.read(Pack(tasks = listOf(TaskDef("a", "A", steps = s.map { Step(type = it.first, args = it.second) }))))
    private fun spec(u: ExportPlan.Use, c: ExportConfig = Samples.config()) = ExportPlan.spec(u, c, u.grants.keys, Samples.template)
    private val p = "android.permission."; private val c = "com.riyadm.flowrivo."

    @Test fun onlyWhatIsUsed() { val u = Samples.use; assertEquals(setOf("EXACT_ALARMS", "INTERNET", "OVERLAY", "NOTIFICATIONS", "BATTERY"), u.grants.keys); assertEquals(listOf("Lights on"), u.grants["INTERNET"]); val s = spec(u); assertFalse(p + "SEND_SMS" in s.permissions); assertFalse(p + "QUERY_ALL_PACKAGES" in s.permissions); assertEquals(mapOf(c + "system.Tile7" to "Lights"), s.tiles) }
    @Test fun aQuietTaskAsksForNothing() { val s = spec(task("var.set" to mapOf("name" to "x", "value" to "1"))); listOf("INTERNET", "SYSTEM_ALERT_WINDOW", "CAMERA", "SCHEDULE_EXACT_ALARM", "NFC").forEach { assertFalse(it, p + it in s.permissions) }; assertTrue(p + "FOREGROUND_SERVICE" in s.permissions) }
    @Test fun variablesNeedPermissionsToo() { assertTrue("LOCATION" in task("alert.flash" to mapOf("text" to "You are at %LOC")).grants); assertTrue("SMS" in task("alert.flash" to mapOf("text" to "%SMSRB")).grants); assertFalse("LOCATION" in task("alert.flash" to mapOf("text" to "%LOCKED")).grants) }
    @Test fun componentsFollowTheirPermission() { val s = spec(task("ui.tap" to emptyMap())); assertFalse(c + "system.Access" in s.without); assertTrue(c + "system.NoteListener" in s.without); assertTrue("rikka.shizuku.ShizukuProvider" in s.without && c + "ui.ShareActivity" in s.without)
        val u = task("ui.tap" to emptyMap()); assertTrue(c + "system.Access" in ExportPlan.spec(u, Samples.config(), emptySet(), Samples.template).without) }
    @Test fun offeringATileKeepsThemAll() { assertTrue(spec(task("fl.tile_ask" to mapOf("slot" to "2"))).without.none { "Tile" in it }); assertEquals(com.riyadm.flowrivo.system.SlotTile.SLOTS - 1, spec(task("fl.tile" to mapOf("slot" to "2"))).without.count { "Tile" in it }) }
    @Test fun aTimerRingsOnTimeAndShows() { assertEquals(setOf("EXACT_ALARMS", "NOTIFICATIONS"), task("wid.timer" to mapOf("name" to "Tea", "m" to "4")).grants.keys); assertEquals(setOf("EXACT_ALARMS"), task("wid.timer" to mapOf("name" to "Tea", "show" to "false")).grants.keys) }
    @Test fun holdingATileNeedsATile() { val held = c + "system.TileHeldActivity"; assertTrue(held in spec(task("alert.flash" to mapOf("text" to "Hi"))).without); assertFalse(held in spec(Samples.use).without); assertFalse(held in spec(task("fl.tile_ask" to mapOf("slot" to "2"))).without) }
    @Test fun shizukuNeverTravels() = assertTrue(spec(task("code.shell" to mapOf("cmd" to "id"))).permissions.none { "shizuku" in it })
    @Test fun newPermissionsAreKeptAndNamed() { assertEquals(setOf("x.NEW"), ExportPlan.unknown(setOf("x.NEW", p + "NFC", p + "CAMERA"))); assertTrue("x.NEW" in ExportPlan.spec(Samples.use, Samples.config(), emptySet(), setOf("x.NEW")).permissions); println("Permissions no export rule covers: ${ExportPlan.unknown(Samples.template)}") }
    @Test fun buttonsAreTasksNothingElseStarts() = assertEquals(listOf("t2", "t3"), Samples.config().buttons)
    @Test fun valuesOnlyForNamedVariables() { val v = ExportPlan.variables(Samples.pack) { AllActions.registry.find(it)?.spec }; assertTrue("Room" in v); assertTrue(v.none { !isGlobalName(it) }) }
    @Test fun updatesKeepThePersonsSwitches() { val old = Workspace(flows = listOf(FlowDef("f1", "Old name", enabled = false), FlowDef("gone", "Gone"))); val n = ExportPlan.merge(old, Samples.pack); assertEquals(listOf("Every evening"), n.flows.map { it.name }); assertFalse(n.flows[0].enabled); assertTrue(ExportPlan.merge(null, Samples.pack).flows[0].enabled); assertEquals(Samples.pack.tasks, n.tasks) }
    @Test fun warnsAboutWhatWontWork() { assertTrue(ExportPlan.warnings(task("net.wifi" to emptyMap())).any { "rooted" in it }); assertTrue(ExportPlan.warnings(task("code.js" to mapOf("code" to "1"))).any { "scripts" in it }); assertTrue(ExportPlan.warnings(task("fl.flow" to mapOf("flow" to "elsewhere"))).any { "isn't part" in it }); assertTrue(ExportPlan.warnings(Samples.use).isEmpty()) }
    @Test fun pageOfItsOwnShowsInRecents() { assertTrue(spec(Samples.use, Samples.config().copy(start = "screen:p1")).pageInRecents); assertFalse(spec(Samples.use).pageInRecents) }
}
