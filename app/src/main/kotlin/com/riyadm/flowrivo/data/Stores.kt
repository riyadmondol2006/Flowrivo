package com.riyadm.flowrivo.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.riyadm.flowrivo.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.io.File
import java.util.concurrent.ConcurrentHashMap

private fun AtomicFile.writeText(s: String) { val o = startWrite(); try { o.write(s.toByteArray()); finishWrite(o) } catch (e: Exception) { failWrite(o); throw e } }

/** The user's flows, tasks and screens: one readable JSON file, with undo and per-item history. */
class WorkspaceStore(ctx: Context, private val scope: CoroutineScope) {
    private val file = AtomicFile(File(ctx.filesDir, "workspace.json"))
    private val historyDir = File(ctx.filesDir, "history").apply { mkdirs() }
    private val _ws = MutableStateFlow(load())
    val flow: StateFlow<Workspace> = _ws
    val now: Workspace get() = _ws.value

    private val undo = ArrayDeque<Pair<String, Workspace>>()
    private val redo = ArrayDeque<Pair<String, Workspace>>()
    /** What Undo and Redo would do right now, or null. */
    val undoLabel = MutableStateFlow<String?>(null)
    val redoLabel = MutableStateFlow<String?>(null)

    var loadProblem: String? = null; private set

    init {
        scope.launch(Dispatchers.IO) { _ws.drop(1).debounce(250).collect { save(it) } }
    }

    private fun load(): Workspace {
        if (!file.baseFile.exists()) return Workspace()
        return try { FlowrivoJson.decodeFromString(Workspace.serializer(), String(file.readFully())) } catch (e: Exception) {
            // Never overwrite something we failed to read.
            val keep = File(file.baseFile.parentFile, "workspace-unreadable-${System.currentTimeMillis()}.json")
            runCatching { file.baseFile.copyTo(keep) }
            loadProblem = "Your flows couldn't be read and were set aside as ${keep.name}. ${e.message.orEmpty().take(120)}"
            Log.e("Flowrivo", "workspace load", e)
            Workspace()
        }
    }

    fun save(w: Workspace = now) = runCatching { synchronized(file) { file.writeText(FlowrivoJson.encodeToString(Workspace.serializer(), w)) } }.onFailure { Log.e("Flowrivo", "workspace save", it) }

    /** Applies a change. [label] names it for the undo button; null skips undo, for changes a task makes. */
    fun edit(label: String?, f: (Workspace) -> Workspace) {
        synchronized(this) {
            val old = _ws.value; val new = f(old)
            if (new == old) return
            if (label != null) { undo.addLast(label to old); if (undo.size > 100) undo.removeFirst(); redo.clear(); labels() }
            _ws.value = new
            if (label != null) scope.launch(Dispatchers.IO) { snapshot(old, new) }
        }
    }
    fun undo() { synchronized(this) { val (l, w) = undo.removeLastOrNull() ?: return; redo.addLast(l to _ws.value); _ws.value = w; labels() } }
    fun redo() { synchronized(this) { val (l, w) = redo.removeLastOrNull() ?: return; undo.addLast(l to _ws.value); _ws.value = w; labels() } }
    private fun labels() { undoLabel.value = undo.lastOrNull()?.first; redoLabel.value = redo.lastOrNull()?.first }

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
    private fun put(id: String, kind: String, json: String) {
        val dir = File(historyDir, id).apply { mkdirs() }
        val files = dir.listFiles().orEmpty().sortedBy { it.name }
        // Typing makes many tiny edits; keep one version per half minute.
        if (files.lastOrNull()?.let { System.currentTimeMillis() - it.name.substringBefore('.').toLong() < 30_000 } == true) return
        File(dir, "${System.currentTimeMillis()}.$kind.json").writeText(json)
        files.dropLast(39).forEach { it.delete() }
    }
    fun versions(id: String): List<Version> = File(historyDir, id).listFiles().orEmpty().sortedByDescending { it.name }.mapNotNull { f ->
        val p = f.name.split('.'); Version(p[0].toLongOrNull() ?: return@mapNotNull null, p.getOrElse(1) { "" }, f.name, f.path)
    }
    fun readTask(v: Version) = runCatching { FlowrivoJson.decodeFromString(TaskDef.serializer(), File(v.file).readText()) }.getOrNull()
    fun readFlow(v: Version) = runCatching { FlowrivoJson.decodeFromString(FlowDef.serializer(), File(v.file).readText()) }.getOrNull()
}

/** Global variables. They survive restarts, and every change is announced for variable triggers. */
class GlobalsStore(ctx: Context, scope: CoroutineScope) : VarStore {
    data class Change(val name: String, val value: String?, val old: String?)
    private val file = AtomicFile(File(ctx.filesDir, "variables.json"))
    private val ser = MapSerializer(String.serializer(), String.serializer())
    private val mem = MemoryVarStore(runCatching { FlowrivoJson.decodeFromString(ser, String(file.readFully())) }.getOrDefault(emptyMap()))
    private val _changes = MutableSharedFlow<Change>(extraBufferCapacity = 256, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
    val changes: SharedFlow<Change> = _changes
    val version = MutableStateFlow(0)

    init { scope.launch(Dispatchers.IO) { version.drop(1).debounce(400).collect { save() } } }
    fun save() { runCatching { synchronized(file) { file.writeText(FlowrivoJson.encodeToString(ser, mem.snapshot())) } } }

    override fun get(name: String) = mem.get(name)
    override fun set(name: String, value: String?) { val old = mem.get(name); mem.set(name, value); if (old != value) { version.value++; _changes.tryEmit(Change(name, value, old)) } }
    override fun array(name: String) = mem.array(name)
    override fun setArray(name: String, values: List<String>?) { val old = mem.array(name); mem.setArray(name, values); if (old.values.toList() != values.orEmpty()) { version.value++; _changes.tryEmit(Change(name, values?.joinToString(","), old.values.joinToString(","))) } }
    override fun names() = mem.names()
    fun snapshot() = mem.snapshot()
    fun replaceAll(m: Map<String, String>) { mem.clearAll(); m.forEach { (k, v) -> mem.set(k, v) }; version.value++ }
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
    private val stats = ConcurrentHashMap<String, Int>()

    fun started(t: RunTrace) { _live.update { it + (t.id to t) } }
    fun step(runId: Long, s: StepTrace) { _live.update { m -> val t = m[runId] ?: return@update m; m + (runId to t.copy(steps = (t.steps + s).takeLast(300))) } }
    fun ended(t: RunTrace, keep: Boolean) {
        _live.update { it - t.id }
        if (!keep || !prefs.logRuns) return
        _runs.update { (listOf(t.copy(steps = emptyList())) + it).take(prefs.keepRuns) }
        scope.launch(Dispatchers.IO) {
            runCatching { File(dir, "${t.id}.json").writeText(FlowrivoJson.encodeToString(RunTrace.serializer(), t)) }
            persist()
        }
    }
    @Synchronized private fun persist() = runCatching {
        val keep = _runs.value.map { "${it.id}.json" }.toSet()
        index.writeText(FlowrivoJson.encodeToString(ser, _runs.value))
        dir.listFiles()?.forEach { if (it.name != "index.json" && !it.name.startsWith("index") && it.name !in keep) it.delete() }
    }
    fun full(id: Long): RunTrace? = _live.value[id] ?: runCatching { FlowrivoJson.decodeFromString(RunTrace.serializer(), File(dir, "$id.json").readText()) }.getOrNull() ?: _runs.value.firstOrNull { it.id == id }
    fun clear() { _runs.value = emptyList(); scope.launch(Dispatchers.IO) { persist() } }
}
