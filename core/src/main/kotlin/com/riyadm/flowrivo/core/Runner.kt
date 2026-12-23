package com.riyadm.flowrivo.core

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** A failure worth explaining to the user. [fix] names what they can do about it. */
class StepFailure(message: String, val fix: Need? = null, val code: Int = 1) : Exception(message)

@Serializable enum class StepStatus { OK, SKIPPED, FAILED, DRY, STOPPED }
@Serializable enum class RunStatus { RUNNING, DONE, FAILED, STOPPED, SKIPPED }

@Serializable
data class StepTrace(
    val index: Int, val stepId: String, val type: String, val title: String, val status: StepStatus,
    val startedAt: Long, val ms: Long = 0, val depth: Int = 0, val taskName: String = "",
    val args: Map<String, String> = emptyMap(), val changed: Map<String, String> = emptyMap(),
    val message: String = "", val need: Need? = null, val attempt: Int = 1,
)

@Serializable
data class RunTrace(
    val id: Long, val taskId: String, val taskName: String, val source: String, val flowId: String? = null,
    val startedAt: Long, val endedAt: Long = 0, val status: RunStatus = RunStatus.RUNNING,
    val inputs: Map<String, String> = emptyMap(), val steps: List<StepTrace> = emptyList(),
    val message: String = "", val dryRun: Boolean = false, val result: String? = null,
)

data class RunRequest(
    val task: TaskDef,
    val inputs: Map<String, String> = emptyMap(),
    val source: String = "Manual",
    val flowId: String? = null,
    val dryRun: Boolean = false,
    val debug: Boolean = false,
    /** Run only this step, for "try this step". */
    val onlyStep: String? = null,
    val startAt: String? = null,
    /** This run is itself an error handler, so its own failure doesn't start another one. */
    val handlesError: Boolean = false,
    /** Gets the task's own variables as they are at the end. */
    val leaves: ((Map<String, String>) -> Unit)? = null,
    /** The variables of the task that opened a screen, for a task started there that works on the same ones. */
    val shared: MemoryVarStore? = null,
) {
    /** What started this, in the words `%caller1` uses: `profile=enter:Night`, `task=Backup`, `ui`, `external`. */
    val caller: String get() {
        val f = inputs["flowname"]
        return when {
            flowId != null && f != null -> if (source == f) "profile=enter:$f" else "profile=exit:$f"
            source in setOf("Manual", "Editor", "Dry run", "One step", "Replay") -> "ui"
            source == "Another app" -> "external"
            source.startsWith("Started by ") -> "task=${source.removePrefix("Started by ")}"
            source.startsWith("Action in ") -> "task=${source.removePrefix("Action in ")}"
            source.startsWith("Error in ") -> "task=${source.removePrefix("Error in ")}"
            source.startsWith("Screen ") -> "scene=${source.removePrefix("Screen ")}"
            source.startsWith("Tile ") -> "qstile=${source.removePrefix("Tile ").substringBefore(',')}"
            source.startsWith("Notification") -> "nbutton"
            source == "Shortcut" -> "appshort"
            source == "App icon" -> "launch"
            else -> source.lowercase().replace(' ', '_')
        }
    }
}

/** Pauses a run at breakpoints and lets the UI step through it. */
class Debugger {
    data class Paused(val runId: Long, val stepIndex: Int, val stepId: String, val vars: Map<String, String>)
    val paused = MutableStateFlow<Paused?>(null)
    private val signal = MutableStateFlow(0L)
    @Volatile private var stepping = true
    @Volatile var active = false; private set

    fun begin() { stepping = true; active = true }
    fun end() { active = false; paused.value = null }
    fun step() { stepping = true; signal.value++ }
    fun resume() { stepping = false; signal.value++ }

    internal suspend fun checkpoint(runId: Long, index: Int, step: Step, vars: () -> Map<String, String>) {
        if (!active || !(stepping || step.breakpoint)) return
        val at = signal.value
        paused.value = Paused(runId, index, step.id, vars())
        signal.first { it != at }
        paused.value = null
    }
}

interface RunListener {
    fun onStart(trace: RunTrace) {}
    fun onStep(runId: Long, step: StepTrace) {}
    fun onEnd(trace: RunTrace) {}
}

/** What an action sees while it runs. */
class StepScope internal constructor(
    val spec: ActionSpec, private val raw: Map<String, String>, val vars: ScopedVars, val run: Run, val host: Any?,
) {
    private val expander = Expander(vars)
    internal val resolved = LinkedHashMap<String, String>()
    internal val changed = LinkedHashMap<String, String>()
    internal var message = ""

    fun raw(key: String): String = raw[key] ?: spec.field(key)?.default.orEmpty()
    fun str(key: String): String = resolved.getOrPut(key) { expander.expand(raw(key)) }
    fun opt(key: String): String? = str(key).ifBlank { null }
    fun req(key: String): String = str(key).ifBlank { fail("${spec.field(key)?.label ?: key} is empty") }
    fun num(key: String): Double = numOpt(key) ?: fail("${spec.field(key)?.label ?: key} is empty")
    fun numOpt(key: String): Double? = str(key).trim().ifEmpty { null }?.let { it.toDoubleOrNull() ?: if (Maths.isUnset(it)) null else Maths.evalOrNull(it) ?: fail("${spec.field(key)?.label ?: key} needs a number, got \"$it\"") }
    fun int(key: String): Int = num(key).toInt()
    fun intOpt(key: String): Int? = numOpt(key)?.toInt()
    fun int(key: String, fallback: Int): Int = intOpt(key) ?: fallback
    fun bool(key: String): Boolean = truthy(str(key))
    /** The id of the chosen option. A variable may also hold its label, on or off in other words, or its position from 0, as imported tasks do. */
    fun choice(key: String): String {
        val f = spec.field(key); val v = str(key).trim(); val l = f?.choices.orEmpty()
        if (l.isEmpty()) return v
        l.firstOrNull { it.id == v }?.let { return it.id }
        if (v.isEmpty()) return f!!.default
        l.firstOrNull { it.id.equals(v, true) || it.label.equals(v, true) }?.let { return it.id }
        if (l.any { it.id == "on" } && l.any { it.id == "off" }) when (v.lowercase()) { "true", "yes", "1" -> return "on"; "false", "no", "0" -> return "off" }
        v.toIntOrNull()?.let { l.getOrNull(it) }?.let { return it.id }
        fail("\"$v\" isn't one of the options for ${f!!.label}. Use ${l.joinToString(", ") { it.label }}")
    }
    fun expand(text: String) = expander.expand(text)
    fun expandDeep(text: String) = expander.expandDeep(text)
    /** Expands [text] with every value passed through [write] first, for values that go inside JSON or another format. */
    fun expandWith(text: String, write: (String) -> String): String = Expander(vars, write).expand(text)
    /** Resolves an off/on/toggle field against the current value. */
    inline fun target(key: String = "set", current: () -> Boolean): Boolean = when (choice(key)) {
        "toggle" -> !current(); "off" -> false; else -> true
    }

    fun set(name: String, value: Any?) {
        val n = cleanName(name); val v = value?.toString()
        if (VAR_NAME.matchEntire(n) == null) return inside(n, name, v?.let(JsonEdit::element), v)
        vars.set(n, v)
        changed["%$n"] = v ?: "(cleared)"
    }
    /** `data.name` or `data.spots(2)` puts the value inside the JSON that %data holds. `list(2)` is an item of a list. */
    private fun inside(n: String, name: String, v: kotlinx.serialization.json.JsonElement?, shown: String?) {
        val (base, path) = JsonEdit.split(n) ?: fail("\"$name\" isn't a valid variable name")
        val now = vars.get(base); val at = path.singleOrNull() as? JsonEdit.Part.Index
        if (now == null && at != null) { if (at.n < 1) fail("Lists count from 1, so %$n isn't an item in one"); vars.set("$base${at.n}", shown); changed["%$base${at.n}"] = shown ?: "(cleared)"; return }
        if (now == null && v == null) return
        vars.set(base, if (path.isEmpty() && (v == null || v is kotlinx.serialization.json.JsonPrimitive)) shown else JsonEdit.put(now.orEmpty(), path, v)); changed["%$n"] = shown ?: "(cleared)"
    }
    fun setList(name: String, values: List<String>?) {
        val n = cleanName(name)
        if (VAR_NAME.matchEntire(n) == null) return inside(n.removeSuffix("()"), name, values?.let { l -> kotlinx.serialization.json.JsonArray(l.map(JsonEdit::element)) }, values?.joinToString())
        vars.setArray(n, values)
        changed["%$n()"] = values?.let { if (it.size > 6) it.take(6).joinToString() + "… (${it.size})" else it.joinToString() } ?: "(cleared)"
    }
    /** What a name in a field holds now. It can also be an item, as in `list(2)`, or a place inside JSON, as in `data.name`. */
    fun valueOf(name: String): String? {
        val n = cleanName(name); val (base, path) = JsonEdit.split(n) ?: return vars.get(n)
        return vars.get(base)?.let { JsonEdit.read(it, path) } ?: (path.singleOrNull() as? JsonEdit.Part.Index)?.let { vars.get("$base${it.n}") }
    }
    /** Replaces what [valueOf] found, or takes it out when [value] is null. */
    fun change(name: String, value: Any?) {
        val n = cleanName(name); val (base, path) = JsonEdit.split(n) ?: return set(n, value)
        val now = vars.get(base); if (now == null && value == null && path.singleOrNull() !is JsonEdit.Part.Index) return
        if (now == null || path.isEmpty()) return if (path.isEmpty()) set(base, value) else set(n, value)
        vars.set(base, JsonEdit.change(now, path, value?.toString()?.let(JsonEdit::element))); changed["%$n"] = value?.toString() ?: "(cleared)"
    }
    /** The items of a list, or of one inside JSON such as `data.list` or `data.spots(2).tags`. */
    fun itemsOf(name: String): List<String> { val n = cleanName(name).removeSuffix("()"); val (base, path) = JsonEdit.split(n) ?: return vars.array(n).values.toList(); return if (path.isEmpty()) expander.items("%$base[${Structured.ROOT}]()").orEmpty() else expander.items("%$n()").orEmpty() }
    /** Changes the same list [itemsOf] reads. */
    fun editList(name: String, f: (MutableList<Item>) -> Unit) {
        val n = cleanName(name).removeSuffix("()"); val (base, path) = JsonEdit.split(n) ?: return setList(n, vars.array(n).values.mapTo(ArrayList()) { Item(it) }.also(f).map { it.text })
        val now = vars.get(base); if (now == null && vars.array(base).isNotEmpty()) fail("%$base is a list, and one of its items can't be changed as a list of its own")
        var after = ""; vars.set(base, JsonEdit.list(now.orEmpty(), path) { l -> f(l); after = l.joinToString(limit = 6) { it.text } }); changed["%$n()"] = after
    }
    /** Stores into the variable the user picked in [key], if any. */
    fun result(key: String, value: Any?) { opt(key)?.let { set(it, value) } }
    fun resultList(key: String, values: List<String>) { opt(key)?.let { setList(it, values) } }
    fun log(text: String) { message = if (message.isEmpty()) text else "$message\n$text" }
    fun fail(text: String, fix: Need? = null, code: Int = 1): Nothing = throw StepFailure(text, fix, code)
}

/** Keeps passwords, tokens and keys out of traces, and so out of the log, the browser and notifications. */
object Redact {
    const val MASK = "••••"
    private val NAME = Regex("password|passphrase|secret|token|api_?key|auth_headers", RegexOption.IGNORE_CASE)
    private val HEADER = Regex("^([ \\t]*(?:proxy-)?(?:authorization|cookie|x-api-key|x-goog-api-key)[ \\t]*:[ \\t]*)\\S.*$", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    private val QUERY = Regex("([?&](?:access_|api_?)?(?:token|key|password|secret)=)[^&#\\s]+", RegexOption.IGNORE_CASE)
    /** The browser address carries its token after the #. */
    private val FRAGMENT = Regex("#[0-9a-f]{32,}")

    fun isSecret(name: String) = name == "key" || NAME.containsMatchIn(name)
    fun text(s: String): String = FRAGMENT.replace(QUERY.replace(HEADER.replace(s, "$1$MASK"), "$1$MASK"), "#$MASK")
    fun value(name: String, v: String) = if (v.isNotEmpty() && isSecret(name)) MASK else text(v.take(400))
}

fun truthy(s: String) = when (s.trim().lowercase()) { "true", "on", "yes", "1" -> true; else -> (s.trim().toDoubleOrNull() ?: 0.0) != 0.0 }

class Run internal constructor(
    val id: Long, val request: RunRequest, val runner: TaskRunner, val depth: Int, val locals: MemoryVarStore,
    internal val debugger: Debugger?, val root: Run?, internal val globals: VarStore, private val parent: Run? = null, private val now: () -> Long = System::currentTimeMillis,
) {
    val task get() = request.task
    private val began = now()
    @Volatile internal var step = 0
    @Volatile internal var failed = false
    /** Who started this task, then who started that one, newest first. */
    private val callers: List<String> by lazy { listOf(request.caller) + parent?.callers.orEmpty() }
    /** The variables every task has about itself. */
    internal val own = object : VarStore {
        override fun get(name: String): String? = when (name) {
            "qtime" -> ((now() - began) / 1000).toString(); "priority" -> task.priority.toString(); "tasker_current_action_number", "step_number" -> step.toString()
            else -> if (name.startsWith("caller")) name.drop(6).toIntOrNull()?.let { callers.getOrNull(it - 1) } else null
        }
        override fun array(name: String) = if (name == "caller") Lists.numbered(callers) else emptyMap()
        override fun set(name: String, value: String?) {}
        override fun setArray(name: String, values: List<String>?) {}
        override fun names() = emptySet<String>()
    }
    var result: String? = null
    internal val steps = java.util.Collections.synchronizedList(ArrayList<StepTrace>())
    val top: Run get() = root ?: this
}

/** Executes a task's steps. Control flow lives here; everything else comes from the [registry]. */
class TaskRunner(
    private val registry: ActionRegistry,
    private val workspace: () -> Workspace,
    private val globals: VarStore,
    private val host: Any? = null,
    private val builtin: (String) -> String? = { null },
    private val listener: RunListener = object : RunListener {},
    private val now: () -> Long = System::currentTimeMillis,
    private val maxTraceSteps: Int = 2000,
) {
    private val ids = AtomicLong(System.currentTimeMillis())
    private val live = ConcurrentHashMap<Long, Pair<Run, Job>>()
    private class Queue { val lock = kotlinx.coroutines.sync.Mutex(); val waiting = java.util.concurrent.atomic.AtomicInteger() }
    private val queues = ConcurrentHashMap<String, Queue>()
    /** Tasks let in by [Collision.SKIP_NEW] but perhaps not in [live] yet, so two triggers at once can't both get through. */
    private val claimed = HashSet<String>()
    /** The latest run of each [Collision.STOP_OLD] task. */
    private val newest = ConcurrentHashMap<String, Long>()

    fun running(): List<Run> = live.values.map { it.first }.filter { it.depth == 0 }
    fun isRunning(taskId: String) = live.values.any { it.first.task.id == taskId }
    fun stop(runId: Long) { live[runId]?.second?.cancel(CancellationException("Stopped")) }
    fun stopTask(ref: String) = live.values.filter { it.first.task.id == ref || it.first.task.name.equals(ref, true) }.onEach { it.second.cancel(CancellationException("Stopped")) }.size
    fun stopAll(except: Long? = null) = live.values.filter { it.first.depth == 0 && it.first.id != except }.forEach { it.second.cancel(CancellationException("Stopped")) }

    suspend fun run(request: RunRequest, debugger: Debugger? = null): RunTrace {
        val task = request.task
        if (request.onlyStep != null || request.dryRun) return execute(request, debugger, null).first
        return when (task.collision) {
            Collision.PARALLEL -> execute(request, debugger, null).first
            Collision.SKIP_NEW -> {
                if (!synchronized(claimed) { task.id !in claimed && !isRunning(task.id) && claimed.add(task.id) }) return skipped(request, "Already running")
                fun release() = synchronized(claimed) { claimed.remove(task.id) }
                try { execute(request, debugger, null) { release(); true }.first } finally { release() }
            }
            Collision.STOP_OLD -> {
                val me = ids.incrementAndGet(); newest[task.id] = me
                val old = live.values.filter { it.first.task.id == task.id }
                old.forEach { it.second.cancel(CancellationException("Replaced by a newer run")) }; old.forEach { it.second.join() }
                execute(request, debugger, null) { newest[task.id] == me }.first
            }
            Collision.QUEUE -> {
                val q = queues.getOrPut(task.id) { Queue() }
                if (q.waiting.incrementAndGet() > MAX_QUEUE) { q.waiting.decrementAndGet(); return skipped(request, "$MAX_QUEUE runs are already waiting") }
                try { q.lock.lock() } finally { q.waiting.decrementAndGet() }
                try { execute(request, debugger, null).first } finally { q.lock.unlock() }
            }
        }
    }
    private fun skipped(r: RunRequest, why: String): RunTrace {
        val t = now()
        return RunTrace(ids.incrementAndGet(), r.task.id, r.task.name, r.source, r.flowId, t, t, RunStatus.SKIPPED, r.inputs, message = why).also { tell { onEnd(it) } }
    }
    /** A listener that fails, say because the disk is full, mustn't take the run down with it. */
    private inline fun tell(f: RunListener.() -> Unit) { runCatching { listener.f() } }

    /** Runs a child task inside [parent]; its steps show up in the parent's trace. */
    suspend fun runChild(parent: Run, request: RunRequest, passLocals: Map<String, String> = emptyMap()): Pair<RunTrace, MemoryVarStore> {
        if (parent.depth >= 40) throw StepFailure("Tasks are nested more than 40 deep. Check for a task that runs itself")
        val (t, run) = execute(request.copy(inputs = passLocals + request.inputs, dryRun = parent.request.dryRun), parent.debugger, parent)
        return t to run.locals
    }

    private class Outcome(val status: RunStatus, val message: String)

    private suspend fun execute(request: RunRequest, debugger: Debugger?, parent: Run?, wanted: () -> Boolean = { true }): Pair<RunTrace, Run> = supervisorScope {
        val start = request.task.params.filter { it.default.isNotEmpty() }.associate { cleanName(it.name) to it.default }; val given = request.inputs.mapKeys { cleanName(it.key) }
        val locals = request.shared?.let { s -> start.forEach { (k, v) -> if (s.get(k) == null) s.set(k, v) }; SharedVars(s, given) } ?: MemoryVarStore(start + given)
        val run = Run(ids.incrementAndGet(), request, this@TaskRunner, (parent?.depth ?: -1) + 1, locals, debugger, parent?.top, parent?.globals ?: if (request.dryRun) privateCopy(globals) else globals, parent, now)
        val started = now()
        var trace = RunTrace(run.id, request.task.id, request.task.name, request.source, request.flowId, started, inputs = request.shared?.let { it.snapshot() + request.inputs } ?: request.inputs, dryRun = request.dryRun)
        // Every ordinary ending is a value; only real cancellation crosses the coroutine boundary as an exception.
        val job = async(start = CoroutineStart.LAZY) {
            try {
                loop(run)
                Outcome(RunStatus.DONE, "")
            } catch (e: StopTask) {
                if (e.error != null) Outcome(RunStatus.FAILED, e.error) else Outcome(RunStatus.DONE, "")
            } catch (e: StepFailure) {
                Outcome(RunStatus.FAILED, e.message.orEmpty())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Anything that got past here would leave the run listed as running for good.
                Outcome(RunStatus.FAILED, explain(e))
            }
        }
        live[run.id] = run to job
        if (!wanted()) job.cancel(CancellationException("Replaced by a newer run"))
        if (parent == null) tell { onStart(trace) }
        var status: RunStatus
        var msg: String
        try {
            val o = job.await()
            status = o.status; msg = o.message
        } catch (e: CancellationException) {
            status = RunStatus.STOPPED; msg = e.message ?: "Stopped"
            if (!currentCoroutineContext().isActive) { finish(run, trace, status, msg, parent); throw e }
        } finally {
            live.remove(run.id)
        }
        trace = finish(run, trace, status, msg, parent); request.leaves?.invoke(locals.snapshot())
        if (status == RunStatus.FAILED && parent == null && !request.handlesError && request.task.errorTaskId != null) {
            workspace().task(request.task.errorTaskId)?.let { handler ->
                if (handler.id != request.task.id) execute(RunRequest(handler, mapOf("errtask" to request.task.name, "errmsg" to msg, "errstep" to (trace.steps.lastOrNull { it.status == StepStatus.FAILED }?.title ?: "")), "Error in ${request.task.name}", dryRun = request.dryRun, handlesError = true), null, null)
            }
        }
        trace to run
    }

    private fun finish(run: Run, trace: RunTrace, status: RunStatus, msg: String, parent: Run?): RunTrace {
        val done = trace.copy(endedAt = now(), status = status, message = msg, steps = synchronized(run.steps) { run.steps.toList() }, result = run.result)
        if (parent == null) tell { onEnd(done) }
        return done
    }

    private class StopTask(val error: String?) : Exception(error ?: "Finished")

    private class Loop(val start: Int, val name: String, val items: List<String>, var next: Int)

    private suspend fun loop(run: Run) {
        val steps = run.task.steps
        val blocks = Blocks.of(steps)
        val vars = ScopedVars(run.locals, run.globals, builtin, run.own)
        val expander = Expander(vars)
        val loops = ArrayDeque<Loop>()
        // An Otherwise counts only when something jumped to it. Reaching one from above means the branch before it ran.
        var jumped = -1
        var pc = run.request.startAt?.let { id -> steps.indexOfFirst { it.id == id }.coerceAtLeast(0) } ?: 0
        run.request.onlyStep?.let { id ->
            val i = steps.indexOfFirst { it.id == id }; run.step = i + 1
            if (i >= 0 && Blocks.kind(steps[i]) == null) perform(run, steps[i], i, vars)
            return
        }
        var executed = 0L
        while (pc < steps.size) {
            currentCoroutineContext().ensureActive()
            if (++executed % 256 == 0L) yield()
            val s = steps[pc]; run.step = pc + 1
            if (!s.enabled) { pc++; continue }
            run.debugger?.checkpoint(run.id, pc, s) { run.locals.snapshot() }
            val kind = Blocks.kind(s)
            val pass = if (kind == Blocks.IF || kind == Blocks.ELSE) true else condition(s, expander)
            if (!pass) {
                record(run, s, pc, StepStatus.SKIPPED, now(), 0, message = "Condition wasn't met")
                if (kind == Blocks.END_FOR) loops.lastOrNull { it.start == blocks.head[pc] }?.let { l -> while (loops.removeLast() !== l) Unit }
                pc = (if (kind == Blocks.FOR) blocks.end[pc] ?: pc else pc) + 1
                continue
            }
            when (kind) {
                Blocks.IF -> {
                    val ok = condition(s, expander)
                    record(run, s, pc, StepStatus.OK, now(), 0, message = if (ok) "True" else "False")
                    pc = if (ok) pc + 1 else blocks.nextBranch[pc] ?: throw StepFailure("This If has no End If")
                    if (!ok) jumped = pc
                }
                Blocks.ELSE -> {
                    val head = blocks.head[pc] ?: throw StepFailure("This Else has no If above it")
                    val end = blocks.end[head] ?: throw StepFailure("This If has no End If")
                    if (jumped != pc) pc = end
                    else {
                        val ok = condition(s, expander)
                        record(run, s, pc, StepStatus.OK, now(), 0, message = if (ok) "True" else "False")
                        pc = if (ok) pc + 1 else blocks.nextBranch[pc] ?: end
                        if (!ok) jumped = pc
                    }
                }
                Blocks.END_IF -> pc++
                Blocks.FOR -> {
                    val end = blocks.end[pc] ?: throw StepFailure("This For has no End For")
                    val name = cleanName(s.args["var"].orEmpty().ifBlank { "item" })
                    val items = Items.parse(s.args["items"].orEmpty(), vars, expander)
                    record(run, s, pc, StepStatus.OK, now(), 0, args = mapOf("items" to "${items.size}"), message = "${items.size} items")
                    if (items.isEmpty()) pc = end + 1
                    else { loops.addLast(Loop(pc, name, items, 1)); vars.set(name, items[0]); pc++ }
                }
                Blocks.END_FOR -> {
                    val l = loops.lastOrNull { it.start == blocks.head[pc] }
                    if (l == null) pc++
                    else {
                        while (loops.last() !== l) loops.removeLast()
                        if (l.next < l.items.size) { vars.set(l.name, l.items[l.next++]); pc = l.start + 1 } else { loops.removeLast(); pc++ }
                    }
                }
                Blocks.BREAK, Blocks.CONTINUE -> {
                    val l = loops.lastOrNull() ?: throw StepFailure("${if (kind == Blocks.BREAK) "Leave loop" else "Next item"} only works inside For")
                    val end = blocks.end[l.start] ?: throw StepFailure("This For has no End For")
                    if (kind == Blocks.BREAK) { loops.removeLast(); pc = end + 1 } else pc = end
                }
                Blocks.GOTO -> {
                    record(run, s, pc, StepStatus.OK, now(), 0)
                    pc = Blocks.target(steps, pc, s, expander, loops.lastOrNull()?.start, blocks); jumped = pc
                    while (loops.isNotEmpty() && (pc <= loops.last().start || pc > blocks.end[loops.last().start]!!)) loops.removeLast()
                }
                Blocks.STOP -> {
                    val other = expander.expand(s.args["task"].orEmpty())
                    if (other.isNotBlank() && run.request.dryRun) { record(run, s, pc, StepStatus.DRY, now(), 0, args = mapOf("task" to other)); pc++ }
                    else if (other.isNotBlank()) { val n = stopTask(other); record(run, s, pc, StepStatus.OK, now(), 0, message = "Stopped $n"); pc++ }
                    else {
                        val err = truthy(expander.expand(s.args["error"].orEmpty()))
                        record(run, s, pc, StepStatus.STOPPED, now(), 0)
                        throw StopTask(if (err) expander.expand(s.args["message"].orEmpty()).ifBlank { "Stopped with an error" } else null)
                    }
                }
                Blocks.RETURN -> {
                    run.result = expander.expand(s.args["value"].orEmpty())
                    record(run, s, pc, StepStatus.OK, now(), 0, message = run.result.orEmpty())
                    if (s.args["stop"]?.let(::truthy) != false) return
                    pc++
                }
                else -> { perform(run, s, pc, vars); pc++ }
            }
        }
    }

    private fun condition(s: Step, x: Expander) = try { Conditions.eval(s.cond, x::expand) } catch (e: Exception) { throw StepFailure("Couldn't check the condition: ${e.message}") }

    private suspend fun perform(run: Run, step: Step, index: Int, vars: ScopedVars) {
        val def = registry.find(step.type) ?: customAction(step.type)
        if (def == null) {
            record(run, step, index, StepStatus.FAILED, now(), 0, message = "This action isn't available in this version")
            throw StepFailure("Step ${index + 1}: \"${step.type}\" isn't available")
        }
        var attempt = 1
        while (true) {
            val scope = StepScope(def.spec, step.args, vars, run, host)
            val t0 = now()
            var pending: StepTrace? = null
            var code = 1
            try {
                if (run.request.dryRun && !def.spec.pure) {
                    def.spec.fields.forEach { scope.str(it.key) }
                    record(run, step, index, StepStatus.DRY, t0, 0, scope, title = def.spec.title)
                    return
                }
                def.spec.fields.filter { it.required }.forEach { scope.req(it.key) }
                def.run(scope)
                // %err is about the step before. Once one has worked, an old error mustn't look like a new one.
                if (run.failed && "%err" !in scope.changed) { vars.set("err", null); run.failed = false }
                record(run, step, index, StepStatus.OK, t0, now() - t0, scope, attempt = attempt, title = if (step.type == Blocks.SECTION) step.label.ifBlank { def.spec.title } else def.spec.title)
                return
            } catch (e: CancellationException) {
                // Only this run's own cancellation ends it. Something the action was waiting for may be cancelled too.
                currentCoroutineContext().ensureActive()
                pending = failure(run, step, index, t0, scope, if (e is TimeoutCancellationException) "Timed out" else "It was interrupted before it finished", null, attempt, def.spec.title)
            } catch (e: StepFailure) {
                pending = failure(run, step, index, t0, scope, e.message.orEmpty(), e.fix, attempt, def.spec.title); code = e.code
            } catch (e: Throwable) {
                pending = failure(run, step, index, t0, scope, explain(e), null, attempt, def.spec.title)
            }
            vars.set("err", code.toString()); run.failed = true
            vars.set("errmsg", pending.message)
            val policy = step.onError
            when (policy.mode) {
                ErrorMode.STOP -> throw StepFailure("Step ${index + 1}, ${def.spec.title}: ${pending.message}", pending.need)
                ErrorMode.CONTINUE -> return
                ErrorMode.RETRY -> if (attempt > policy.retries) throw StepFailure("Step ${index + 1}, ${def.spec.title}: ${pending.message} (tried $attempt times)", pending.need) else { attempt++; delay(policy.delayMs) }
                ErrorMode.RUN_TASK -> {
                    workspace().task(policy.taskId)?.let { runChild(run, RunRequest(it, mapOf("errmsg" to pending.message, "errstep" to def.spec.title), "Error handler")) }
                    return
                }
            }
        }
    }

    /** A task marked "use as action" behaves like a built-in one. */
    private fun customAction(type: String): ActionDef? = customAction(workspace(), type)

    private fun failure(run: Run, step: Step, i: Int, t0: Long, scope: StepScope, msg: String, need: Need?, attempt: Int, title: String): StepTrace =
        record(run, step, i, StepStatus.FAILED, t0, now() - t0, scope, message = msg, need = need, attempt = attempt, title = title)

    private fun record(run: Run, s: Step, index: Int, status: StepStatus, at: Long, ms: Long, scope: StepScope? = null, args: Map<String, String> = emptyMap(), message: String = scope?.message.orEmpty(), need: Need? = null, attempt: Int = 1, title: String = Blocks.title(s)): StepTrace {
        // A step that asks for a password, or that fills a variable such as %HassToken, holds the secret in fields with ordinary names.
        val asks = scope?.resolved?.get("type").let { it == "password" || it == "pin" }
        val fills = scope?.spec?.fields.orEmpty().any { it.type == FieldType.VARIABLE && Redact.isSecret(cleanName(scope?.resolved?.get(it.key).orEmpty())) }
        val typed = if (fills) scope?.spec?.fields.orEmpty().filter { it.type == FieldType.TEXT || it.type == FieldType.LONG_TEXT }.map { it.key }.toSet() else emptySet()
        val a = scope?.resolved?.filterValues { it.isNotEmpty() }?.mapValues { (k, v) -> if (k in typed) Redact.MASK else Redact.value(k, v) } ?: args
        val c = scope?.changed?.mapValues { (k, v) -> if (asks) Redact.MASK else Redact.value(cleanName(k), v) }.orEmpty()
        val t = StepTrace(index, s.id, s.type, title, status, at, ms, run.depth, run.task.name, a, c, Redact.text(message.take(2000)), need, attempt)
        val sink = run.top.steps
        synchronized(sink) { if (sink.size >= maxTraceSteps) sink.removeAt(0); sink.add(t) }
        tell { onStep(run.top.id, t) }
        return t
    }

    private fun explain(e: Throwable): String = when (e) {
        is SecurityException -> "Android refused: ${e.message ?: "permission missing"}"
        is LinkageError -> "Not supported on this Android version"
        is OutOfMemoryError -> "There wasn't enough memory for this"
        is StackOverflowError -> "This is nested too deeply to work out"
        else -> e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
    }

    companion object {
        const val CUSTOM_PREFIX = "my."
        private const val MAX_QUEUE = 100
        /** What a dry run writes to, so that trying a task out never changes a real variable or sets off a flow. */
        private fun privateCopy(from: VarStore) = MemoryVarStore().also { to ->
            from.names().forEach { n -> if (n.endsWith("()")) n.dropLast(2).let { l -> from.array(l).forEach { (i, v) -> to.set("$l$i", v) } } else to.set(n, from.get(n)) }
        }
        /** How a form asks for an input. */
        fun inputField(p: ParamDef) = Field(cleanName(p.name), p.label.ifBlank { p.name }, runCatching { FieldType.valueOf(p.type.uppercase()) }.getOrDefault(FieldType.TEXT), p.default, p.required)
        fun customAction(ws: Workspace, type: String): ActionDef? {
            if (!type.startsWith(CUSTOM_PREFIX)) return null
            val t = ws.task(type.removePrefix(CUSTOM_PREFIX)) ?: return null
            val spec = ActionSpec(type, t.name, Category.MINE, t.note.ifBlank { "Runs your task ${t.name}" },
                t.params.map(::inputField) + Field("result", "Save result in", FieldType.VARIABLE), pure = true)
            return ActionDef(spec) {
                val (trace, _) = run.runner.runChild(run, RunRequest(t, t.params.associate { cleanName(it.name) to str(cleanName(it.name)) }, "Action in ${run.task.name}"))
                if (trace.status == RunStatus.FAILED) fail(trace.message)
                result("result", trace.result.orEmpty())
            }
        }
    }
}

/** Pairs If/Else/End If and For/End For. */
class Blocks private constructor(val head: Map<Int, Int>, val end: Map<Int, Int>, val nextBranch: Map<Int, Int>, val depth: IntArray, val problems: Map<Int, String>) {
    companion object {
        const val IF = "flow.if"; const val ELSE = "flow.else"; const val END_IF = "flow.endif"
        const val FOR = "flow.for"; const val END_FOR = "flow.endfor"; const val BREAK = "flow.break"; const val CONTINUE = "flow.continue"
        const val GOTO = "flow.goto"; const val STOP = "flow.stop"; const val RETURN = "flow.return"; const val SECTION = "flow.anchor"
        private val KINDS = setOf(IF, ELSE, END_IF, FOR, END_FOR, BREAK, CONTINUE, GOTO, STOP, RETURN)
        fun kind(s: Step) = s.type.takeIf { it in KINDS }
        fun title(s: Step) = when (s.type) {
            IF -> "If"; ELSE -> if (s.cond == null) "Otherwise" else "Otherwise if"; END_IF -> "End if"; FOR -> "For each"; END_FOR -> "End for"
            BREAK -> "Leave loop"; CONTINUE -> "Next item"; GOTO -> "Go to"; STOP -> "Stop"; RETURN -> "Return"; else -> s.type
        }

        fun of(steps: List<Step>): Blocks {
            val head = HashMap<Int, Int>(); val end = HashMap<Int, Int>(); val next = HashMap<Int, Int>(); val bad = HashMap<Int, String>()
            val depth = IntArray(steps.size)
            val open = ArrayDeque<Int>()
            val lastBranch = HashMap<Int, Int>()
            steps.forEachIndexed { i, s ->
                if (!s.enabled) { depth[i] = open.size; return@forEachIndexed }
                when (s.type) {
                    IF, FOR -> { depth[i] = open.size; open.addLast(i); lastBranch[i] = i }
                    ELSE -> {
                        val h = open.lastOrNull()?.takeIf { steps[it].type == IF }
                        if (h == null) { bad[i] = "Otherwise without an If above it"; depth[i] = open.size }
                        else { depth[i] = open.size - 1; head[i] = h; next[lastBranch[h]!!] = i; lastBranch[h] = i }
                    }
                    END_IF, END_FOR -> {
                        val want = if (s.type == END_IF) IF else FOR
                        val h = open.lastOrNull()?.takeIf { steps[it].type == want }
                        if (h == null) { bad[i] = "${title(s)} without a matching start"; depth[i] = open.size }
                        else { open.removeLast(); depth[i] = open.size; head[i] = h; end[h] = i; if (want == IF) next[lastBranch[h]!!] = i }
                    }
                    else -> depth[i] = open.size
                }
            }
            open.forEach { bad[it] = if (steps[it].type == IF) "This If has no End if" else "This loop has no End for" }
            return Blocks(head, end, next, depth, bad)
        }

        internal fun target(steps: List<Step>, pc: Int, s: Step, x: Expander, loop: Int?, b: Blocks): Int = when (s.args["to"] ?: "label") {
            "number" -> ((x.expand(s.args["number"].orEmpty()).toDoubleOrNull()?.toInt() ?: throw StepFailure("Go to needs a step number")) - 1).also { if (it !in steps.indices) throw StepFailure("There's no step ${it + 1}") }
            "loop_start" -> b.end[loop ?: throw StepFailure("There's no loop to go to")]!!
            "loop_end" -> b.end[loop ?: throw StepFailure("There's no loop to go to")]!! + 1
            "if_end" -> (pc downTo 0).firstOrNull { steps[it].type == IF && (b.end[it] ?: -1) > pc }?.let { b.end[it]!! + 1 } ?: throw StepFailure("There's no If to leave")
            else -> {
                val label = x.expand(s.args["label"].orEmpty())
                steps.indexOfFirst { it.label.equals(label, ignoreCase = true) && it.id != s.id }.takeIf { it >= 0 } ?: throw StepFailure("No step is labelled \"$label\"")
            }
        }
    }
}

/** `a,b,c`, `1:10`, `10:1:-2`, `%list()` or JSON arrays, for For-each. */
object Items {
    private const val MAX = 100_000
    private val RANGE = Regex("(-?\\d+):(-?\\d+)(?::(-?\\d+))?")
    fun parse(raw: String, vars: VarStore, x: Expander): List<String> {
        x.items(raw)?.let { return it }
        Regex("%([A-Za-z][A-Za-z0-9_]*)\\(:?\\)").matchEntire(raw.trim())?.let { m -> if (vars.array(m.groupValues[1]).isEmpty() && vars.get(m.groupValues[1]) == null) return emptyList() }
        val text = x.expand(raw)
        if (text.trimStart().startsWith("[")) Structured.json(text, "()")?.let { return it }
        val parts = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        return parts.flatMap { p ->
            val m = RANGE.matchEntire(p) ?: return@flatMap listOf(p)
            val a = m.groupValues[1].toIntOrNull()?.toLong(); val b = m.groupValues[2].toIntOrNull()?.toLong()
            if (a == null || b == null) throw StepFailure("The range $p is too large")
            val step = m.groupValues[3].ifEmpty { null }?.let { it.toIntOrNull()?.toLong() ?: throw StepFailure("The range $p is too large") } ?: if (a <= b) 1L else -1L
            if (step == 0L) throw StepFailure("A range can't step by 0")
            if ((b - a) / step >= MAX) throw StepFailure("The range $p has more than $MAX steps")
            generateSequence(a) { it + step }.takeWhile { if (step > 0) it <= b else it >= b }.map { it.toString() }.toList()
        }
    }
}
