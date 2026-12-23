package com.riyadm.flowrivo

import com.riyadm.flowrivo.actions.AllActions
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.data.*
import com.riyadm.flowrivo.engine.DeviceSnapshot
import com.riyadm.flowrivo.system.Backups
import com.riyadm.flowrivo.system.SavedMap
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StorageTest {
    @get:Rule val tmp = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val ctx by lazy { FakeContext(tmp.root) }
    private val file get() = File(ctx.filesDir, "workspace.json")
    @After fun done() = scope.cancel()
    private fun eventually(what: String, f: () -> Boolean) { val end = System.nanoTime() + 5_000_000_000; while (!f()) { assertTrue(what, System.nanoTime() < end); Thread.sleep(20) } }

    /** Backups and made apps are offered to other apps. Everything else in the private folder must stay out of reach. */
    @Test fun onlyWhatIsMeantToBeSharedCanBe() = assertEquals(setOf("backups/", "exports/"), Regex("<files-path [^>]*path=\"([^\"]*)\"").findAll(File("src/main/res/xml/files.xml").readText()).map { it.groupValues[1] }.toSet())
    /** Android's file picker names the same file differently in Downloads, Images and the phone's storage. */
    @Test fun aPickedFileIsKnownByItsPath() {
        val f = com.riyadm.flowrivo.system.Files; val down = "com.android.providers.downloads.documents"; val media = "com.android.providers.media.documents"
        assertEquals(71L, f.indexed(down, "msf:71")); assertEquals(62L, f.indexed(down, "msd:62")); assertEquals(9L, f.indexed(media, "image:9")); assertEquals(9L, f.indexed(media, "document:9"))
        assertNull(f.indexed(down, "71")); assertNull(f.indexed("org.example.cloud", "msf:71")); assertNull(f.indexed("org.example.cloud", "image:9")); assertNull(f.indexed(media, "images_root"))
        assertEquals("/s/Download/a.txt", f.located("primary:Download/a.txt", "/s")); assertEquals("/s", f.located("primary:", "/s")); assertEquals("/s/x/a.txt", f.located("raw:/s/x/a.txt", "/s")); assertEquals("/storage/1A2B-3C4D/Music", f.located("1A2B-3C4D:Music", "/s")); assertNull(f.located("msf:71", "/s"))
    }
    @Test fun anUntouchedSettingKeepsItsType() {
        val p = Prefs(ctx); assertTrue(p.put("notifyErrors", "false")); assertFalse(p.notifyErrors); assertTrue(p.put("keepRuns", "50")); assertEquals(50, p.keepRuns); assertTrue(p.put("lastBackup", "9")); assertEquals(9L, p.lastBackup)
        assertFalse(p.put("keepRuns", "lots")); assertFalse(p.put("notifyErrors", "maybe")); assertFalse(p.put("noSuchSetting", "1")); assertFalse(p.put("webUiToken", "x")); assertEquals(50, p.keepRuns)
    }
    @Test fun aSettingStoredWithTheWrongTypeReadsAsItsDefault() { ctx.getSharedPreferences("settings", 0).edit().putString("engineOn", "false").putString("keepRuns", "5").apply(); val p = Prefs(ctx); assertTrue(p.engineOn); assertEquals(200, p.keepRuns); p.engineOn = false; assertFalse(p.engineOn) }
    @Test fun anOldPlainTokenStillWorks() { ctx.getSharedPreferences("settings", 0).edit().putString("webUiToken", "abc").apply(); assertEquals("abc", Prefs(ctx).webUiToken) }

    @Test fun constantChangesAreStillSaved() {
        val s = WorkspaceStore(ctx, scope); val end = System.nanoTime() + 1_200_000_000; var n = 0
        while (System.nanoTime() < end) { s.putTask(TaskDef(id = "t", name = "n${n++}")); Thread.sleep(30) }
        assertTrue("nothing saved while edits kept coming", file.exists())
        val g = GlobalsStore(ctx, scope); val stop = System.nanoTime() + 1_200_000_000; while (System.nanoTime() < stop) { g.set("Tick", "${n++}"); Thread.sleep(30) }; assertTrue(File(ctx.filesDir, "variables.json").exists())
    }
    @Test fun flushSavesTheLastEdit() { val s = WorkspaceStore(ctx, scope); s.putTask(TaskDef(id = "t", name = "Last")); s.flush(); assertEquals("Last", WorkspaceStore(ctx, scope).now.task("t")?.name) }
    @Test fun anUnreadableWorkspaceIsKeptAndReported() {
        file.apply { parentFile!!.mkdirs() }.writeText("{oops"); val s = WorkspaceStore(ctx, scope); assertNotNull("the problem has to reach the user", s.loadProblem); s.putTask(TaskDef(id = "t", name = "New")); s.flush()
        assertEquals("{oops", ctx.filesDir.listFiles()!!.single { "unreadable" in it.name }.readText()); assertEquals("New", WorkspaceStore(ctx, scope).now.task("t")?.name)
    }
    @Test fun unreadableVariablesAreKept() { File(ctx.filesDir, "variables.json").writeText("[1"); val g = GlobalsStore(ctx, scope); g.set("A", "1"); g.flush(); assertEquals("[1", ctx.filesDir.listFiles()!!.single { "unreadable" in it.name }.readText()); assertEquals("1", GlobalsStore(ctx, scope).get("A")) }
    @Test fun undoLeavesTaskChangesAlone() {
        val s = WorkspaceStore(ctx, scope); s.edit(null) { Workspace(flows = listOf(FlowDef(id = "f", name = "F"), FlowDef(id = "g", name = "G"))) }
        s.edit("Rename") { w -> w.copy(flows = w.flows.map { if (it.id == "f") it.copy(name = "New") else it }) }; s.edit(null) { w -> w.copy(flows = w.flows.map { it.copy(enabled = false) }) }
        s.undo(); assertEquals(listOf("F" to false, "G" to false), s.now.flows.map { it.name to it.enabled }); s.redo(); assertEquals(listOf("New" to false, "G" to false), s.now.flows.map { it.name to it.enabled })
    }
    @Test fun historyStaysInItsFolder() {
        val s = WorkspaceStore(ctx, scope); val id = "../../evil"; s.putTask(TaskDef(id = id, name = "A")); s.putTask(TaskDef(id = id, name = "B")); eventually("a version is kept") { s.versions(id).isNotEmpty() }
        assertEquals("A", s.readTask(s.versions(id).first())?.name); assertFalse(File(tmp.root, "evil").exists()); assertTrue(File(s.versions(id).first().file).canonicalPath.startsWith(File(ctx.filesDir, "history").canonicalPath))
    }
    @Test fun restoredVariablesAreAnnounced() = runBlocking {
        val g = GlobalsStore(ctx, scope); g.set("Same", "1"); g.set("Gone", "1"); val seen = ArrayList<GlobalsStore.Change>(); val j = launch(Dispatchers.Unconfined) { g.changes.collect { seen += it } }
        g.replaceAll(mapOf("Same" to "1", "New" to "2")); yield(); j.cancel(); assertEquals(setOf("Gone" to null, "New" to "2"), seen.map { it.name to it.value }.toSet())
    }
    @Test fun theRunLogKeepsNoSecretsAndNoBulk() {
        val l = RunLog(ctx, Prefs(ctx), scope); l.ended(RunTrace(7, "t", "T", "Test", startedAt = 1, status = RunStatus.DONE, inputs = mapOf("http_body" to "x".repeat(100_000), "api_token" to "hunter2"), result = "y".repeat(100_000)), true)
        eventually("the run is written") { File(ctx.filesDir, "runs/7.json").let { it.exists() && it.length() > 100 } }; val s = File(ctx.filesDir, "runs/7.json").readText(); assertTrue("${s.length}", s.length < 25_000); assertTrue(l.runs.value.single().inputs.getValue("http_body").length < 1_000); assertFalse("hunter2" in s)
        Prefs(ctx).keepRuns = -1; l.ended(RunTrace(8, "t", "T", "Test", startedAt = 1), true); assertTrue(l.runs.value.isEmpty())
    }

    @Test fun savedMapsSurviveInOrder() {
        val p = FakePrefs(); fun open() = SavedMap(p, { it: String -> it }, { it })
        open().apply { put("b", "1"); put("a", "2"); put("c", "3"); remove("a"); put("a", "4") }; assertEquals(listOf("b" to "1", "c" to "3", "a" to "4"), open().toList()); open().clear(); assertTrue(open().isEmpty())
    }
    @Test fun snapshotsRoundTrip() { val m = mapOf("ringer" to 2, "vol3" to 7, "dnd" to 1); assertEquals(m.toList(), DeviceSnapshot.read(DeviceSnapshot.write(m)).toList()); assertTrue(DeviceSnapshot.read(null).isEmpty()); assertTrue(DeviceSnapshot.read("").isEmpty()) }
    @Test fun riskyStepsAllExist() = assertEquals(emptyList<String>(), Backups.RISKY.filter { AllActions.registry.find(it) == null })
}
