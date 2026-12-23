package com.riyadm.flowrivo.data

import android.content.Context
import android.util.Log
import androidx.core.util.AtomicFile
import com.riyadm.flowrivo.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File

private fun AtomicFile.writeText(s: String) { val o = startWrite(); try { o.write(s.toByteArray()); finishWrite(o) } catch (e: Exception) { failWrite(o); throw e } }

/** Saves soon after a change, however often changes come, and keeps trying if the phone is full. */
private class Saver<T : Any>(private val gap: Long, private val now: () -> T, private val write: (T) -> Unit) {
    private var saved: T? = null
    fun start(scope: CoroutineScope, changes: Flow<*>) { saved = now(); scope.launch(Dispatchers.IO) { changes.conflate().collect { delay(gap); while (!save()) delay(10_000) } } }
    @Synchronized fun save(): Boolean {
        val v = now(); if (v == saved) return true
        return runCatching { write(v) }.onSuccess { saved = v }.onFailure { Log.e("Flowrivo", "save", it) }.isSuccess
    }
}
/** Puts a file we couldn't read out of harm's way. The next save would replace it. */
private fun setAside(f: File): File? = File(f.parentFile, "${f.nameWithoutExtension}-unreadable-${System.currentTimeMillis()}.${f.extension}").takeIf { k -> runCatching { f.copyTo(k) }.isSuccess || f.renameTo(k) }

/** Without the line breaks and indents, which are two thirds of a big project. Backups and shared files keep them for people to read. */
private val COMPACT = Json(FlowrivoJson) { prettyPrint = false }

/** The user's flows, tasks and screens: one JSON file, with undo and per-item history. */
class WorkspaceStore(private val ctx: Context, private val scope: CoroutineScope) {
    // Above _ws, because reading the workspace is what sets it.
    var loadProblem: String? = null; private set
    private var stuck = false
    private val file = AtomicFile(File(ctx.filesDir, "workspace.json"))
    private val historyDir = File(ctx.filesDir, "history").apply { mkdirs() }
    private val _ws = MutableStateFlow(load())
    val flow: StateFlow<Workspace> = _ws
    val now: Workspace get() = _ws.value

    private class Edit(val label: String, val before: Workspace, val after: Workspace)
    private val undo = ArrayDeque<Edit>()
    private val redo = ArrayDeque<Edit>()
    /** What Undo and Redo would do right now, or null. */
    val undoLabel = MutableStateFlow<String?>(null)
    val redoLabel = MutableStateFlow<String?>(null)

    private val saver = Saver(250, { _ws.value }) { check(!stuck) { "The saved workspace must stay as it is" }; file.writeText(COMPACT.encodeToString(Workspace.serializer(), it)) }
    init { saver.start(scope, _ws); scope.launch(Dispatchers.IO) { delay(30_000); runCatching { tidyHistory(System.currentTimeMillis()) } } }

    /** Old versions add up in a big project. Deleted items keep theirs for a month, everything else for three. */
    internal fun tidyHistory(at: Long) {
        val here = now.let { w -> (w.tasks.map { it.id } + w.flows.map { it.id } + w.screens.map { it.id }).mapTo(HashSet()) { dir(it).name } }; val day = 86_400_000L
        historyDir.listFiles().orEmpty().forEach { d ->
            val keep = if (d.name in here) 90 else 30; val l = d.listFiles().orEmpty().filter { d.name !in here || it.name != "part" }.sortedByDescending { it.name }
            // The newest one of something that still exists stays, however old it is.
            l.drop(if (d.name in here) 1 else 0).filter { at - (it.name.substringBefore('.').toLongOrNull() ?: 0) > keep * day }.forEach { it.delete() }
            if (d.list().isNullOrEmpty()) d.delete()
        }
    }

    private fun load(): Workspace {
        if (!file.baseFile.exists()) return Workspace()
        return try { Formats.workspace(String(file.readFully())) } catch (e: NewerFormat) {
            // Left exactly as it is, so updating the app brings everything back.
            stuck = true; loadProblem = "Your flows were saved by a newer version of Flowrivo. Update the app to get them back. Until then, nothing you change here is saved."
            Workspace()
        } catch (e: Exception) {
            // Never overwrite something we failed to read.
            val keep = setAside(file.baseFile)
            stuck = keep == null
            loadProblem = "Your flows couldn't be read" + (if (keep != null) " and were set aside as ${keep.name}. " else ", and there's no room to set them aside, so nothing new is saved. Free some space and restart Flowrivo. ") + (if (File(ctx.filesDir, "backups").list().isNullOrEmpty()) "" else "Your latest backup is in More, Backups. ") + e.message.orEmpty().take(120)
            Log.e("Flowrivo", "workspace load", e)
            Workspace()
        }
    }

    fun flush() = saver.save()

    /** Applies a change. [label] names it for the undo button; null skips undo, for changes a task makes. */
    fun edit(label: String?, f: (Workspace) -> Workspace) {
        synchronized(this) {
            val old = _ws.value; val new = f(old)
            if (new == old) return
            if (label != null) { undo.addLast(Edit(label, old, new)); if (undo.size > 100) undo.removeFirst(); redo.clear(); labels() }
            _ws.value = new
            if (label != null) scope.launch(Dispatchers.IO) { snapshot(old, new) }
        }
    }
    fun undo() { synchronized(this) { val e = undo.removeLastOrNull() ?: return; redo.addLast(e); _ws.value = now.replay(e.after, e.before); labels() } }
    fun redo() { synchronized(this) { val e = redo.removeLastOrNull() ?: return; undo.addLast(e); _ws.value = now.replay(e.before, e.after); labels() } }
    private fun labels() { undoLabel.value = undo.lastOrNull()?.label; redoLabel.value = redo.lastOrNull()?.label }

    fun putTask(t: TaskDef, label: String? = "Edit ${t.name}") = edit(label) { w -> if (w.task(t.id) == null) w.copy(tasks = w.tasks + t) else w.copy(tasks = w.tasks.map { if (it.id == t.id) t else it }) }
    fun putFlow(f: FlowDef, label: String? = "Edit ${f.name}") = edit(label) { w -> if (w.flow(f.id) == null) w.copy(flows = w.flows + f) else w.copy(flows = w.flows.map { if (it.id == f.id) f else it }) }
    fun putScreen(s: ScreenDef, label: String? = "Edit ${s.name}") = edit(label) { w -> if (w.screens.none { it.id == s.id }) w.copy(screens = w.screens + s) else w.copy(screens = w.screens.map { if (it.id == s.id) s else it }) }

    // --- history: the previous version of each changed item, newest first ---
    @Serializable data class Version(val at: Long, val kind: String, val name: String, val file: String)

    private fun snapshot(old: Workspace, new: Workspace) {
        fun <T> diff(a: List<T>, b: List<T>, id: (T) -> String, write: (T) -> Unit) { val now = b.associateBy(id); a.forEach { if (now[id(it)] != it) write(it) } }
        diff(old.tasks, new.tasks, { it.id }) { put(it.id, "task", FlowrivoJson.encodeToString(TaskDef.serializer(), it)) }
        diff(old.flows, new.flows, { it.id }) { put(it.id, "flow", FlowrivoJson.encodeToString(FlowDef.serializer(), it)) }
        diff(old.screens, new.screens, { it.id }) { put(it.id, "screen", FlowrivoJson.encodeToString(ScreenDef.serializer(), it)) }
    }
    /** Ids in a shared file are whatever its author typed, so they can't be trusted as folder names. */
    private fun dir(id: String) = File(historyDir, if (isPlainId(id)) id else "x" + id.hashCode().toUInt())
    @Synchronized private fun put(id: String, kind: String, json: String) {
        val dir = dir(id).apply { mkdirs() }
        val files = dir.listFiles().orEmpty().filter { it.name != "part" }.sortedBy { it.name }
        // Typing makes many tiny edits; keep one version per half minute.
        if (files.lastOrNull()?.let { System.currentTimeMillis() - (it.name.substringBefore('.').toLongOrNull() ?: 0) in 0 until 30_000 } == true) return
        // Put in place whole, so nobody ever finds half a version.
        val part = File(dir, "part"); part.writeText(json); part.renameTo(File(dir, "${System.currentTimeMillis()}.$kind.json"))
        files.dropLast(39).forEach { it.delete() }
    }
    fun versions(id: String): List<Version> = dir(id).listFiles().orEmpty().sortedByDescending { it.name }.mapNotNull { f ->
        val p = f.name.split('.'); Version(p[0].toLongOrNull() ?: return@mapNotNull null, p.getOrElse(1) { "" }, f.name, f.path)
    }
    fun readTask(v: Version) = runCatching { FlowrivoJson.decodeFromString(TaskDef.serializer(), File(v.file).readText()) }.getOrNull()
    fun readScreen(v: Version) = runCatching { FlowrivoJson.decodeFromString(ScreenDef.serializer(), File(v.file).readText()) }.getOrNull()
    fun readFlow(v: Version) = runCatching { FlowrivoJson.decodeFromString(FlowDef.serializer(), File(v.file).readText()) }.getOrNull()
}

/** Global variables. They survive restarts, and every change is announced for variable triggers. */
class GlobalsStore(ctx: Context, scope: CoroutineScope) : VarStore {
    data class Change(val name: String, val value: String?, val old: String?)
    private val file = AtomicFile(File(ctx.filesDir, "variables.json"))
    private val ser = MapSerializer(String.serializer(), String.serializer())
    var loadProblem: String? = null; private set
    private val mem = MemoryVarStore(if (!file.baseFile.exists()) emptyMap() else runCatching { FlowrivoJson.decodeFromString(ser, String(file.readFully())) }.getOrElse { val k = setAside(file.baseFile); loadProblem = "Your variables couldn't be read" + (if (k != null) " and were set aside as ${k.name}" else "") + ". Backups in More have earlier values."; Log.e("Flowrivo", "variables load", it); emptyMap() })
    private val _changes = MutableSharedFlow<Change>(extraBufferCapacity = 256, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
    val changes: SharedFlow<Change> = _changes
    val version = MutableStateFlow(0)

    private val saver = Saver(400, { mem.snapshot() }) { file.writeText(FlowrivoJson.encodeToString(ser, it)) }
    init { saver.start(scope, version) }
    fun flush() = saver.save()
    private fun changed(c: Change) { version.update { it + 1 }; _changes.tryEmit(c) }

    override fun get(name: String) = mem.get(name)
    @Synchronized override fun set(name: String, value: String?) { val old = mem.get(name); mem.set(name, value); if (old != value) changed(Change(name, value, old)) }
    override fun array(name: String) = mem.array(name)
    @Synchronized override fun setArray(name: String, values: List<String>?) { val old = mem.array(name); mem.setArray(name, values); if (old.values.toList() != values.orEmpty()) changed(Change(name, values?.joinToString(","), old.values.joinToString(","))) }
    override fun names() = mem.names()
    fun snapshot() = mem.snapshot()
    @Synchronized fun replaceAll(m: Map<String, String>) { val old = mem.snapshot(); mem.clearAll(); m.forEach { (k, v) -> mem.set(k, v) }; (old.keys + m.keys).filter { old[it] != m[it] }.forEach { changed(Change(it, m[it], old[it])) } }
}

/** Finished and running task runs, newest first. Traces live in files; the list stays light. */
class RunLog(ctx: Context, private val prefs: Prefs, private val scope: CoroutineScope) {
    private val dir = File(ctx.filesDir, "runs").apply { mkdirs() }
    private val index = AtomicFile(File(dir, "index.json"))
    private val ser = ListSerializer(RunTrace.serializer())
    private val _runs = MutableStateFlow(runCatching { FlowrivoJson.decodeFromString(ser, String(index.readFully())) }.getOrDefault(emptyList()))
    val runs: StateFlow<List<RunTrace>> = _runs
    private val _live = MutableStateFlow<Map<Long, RunTrace>>(emptyMap())
    val live: StateFlow<Map<Long, RunTrace>> = _live
    init { scope.launch(Dispatchers.IO) { _runs.drop(1).conflate().collect { persist(); delay(1000) } } }

    /** Inputs can be whole web pages or messages. The log needs a glimpse, not a second copy of each in every save. */
    private fun RunTrace.brief(input: Int = 400) = copy(inputs = inputs.mapValues { (k, v) -> if (input > 400 && v.length > 400 && !Redact.isSecret(k)) Redact.text(v.take(input)) else Redact.value(k, v) }, result = result?.let { Redact.text(it.take(2000)) }, message = Redact.text(message.take(2000)))
    fun started(t: RunTrace) { _live.update { it + (t.id to t.brief()) } }
    fun step(runId: Long, s: StepTrace) { _live.update { m -> val t = m[runId] ?: return@update m; m + (runId to t.copy(steps = (t.steps + s).takeLast(300))) } }
    fun ended(t: RunTrace, keep: Boolean) {
        _live.update { it - t.id }
        if (!keep || !prefs.logRuns) return
        // The run's own file keeps far more of what it started with, so that Replay really replays it.
        val b = t.brief(20_000)
        _runs.update { (listOf(t.brief().copy(steps = emptyList())) + it).take(prefs.keepRuns.coerceAtLeast(0)) }
        scope.launch(Dispatchers.IO) { runCatching { File(dir, "${t.id}.json").writeText(FlowrivoJson.encodeToString(RunTrace.serializer(), b)) } }
    }
    @Synchronized private fun persist() = runCatching {
        val keep = _runs.value.map { "${it.id}.json" }.toSet()
        index.writeText(FlowrivoJson.encodeToString(ser, _runs.value))
        dir.listFiles()?.forEach { if (it.name != "index.json" && !it.name.startsWith("index") && it.name !in keep) it.delete() }
    }
    fun full(id: Long): RunTrace? = _live.value[id] ?: runCatching { FlowrivoJson.decodeFromString(RunTrace.serializer(), File(dir, "$id.json").readText()) }.getOrNull() ?: _runs.value.firstOrNull { it.id == id }
    fun clear() { _runs.value = emptyList() }
}
