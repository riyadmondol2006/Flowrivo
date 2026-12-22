package com.riyadm.flowrivo.engine

import android.content.Context
import com.riyadm.flowrivo.*
import com.riyadm.flowrivo.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*

/** What a trigger reports: a lasting state, or something that just happened. */
sealed interface Signal {
    val vars: Map<String, String>
    data class State(val on: Boolean, override val vars: Map<String, String> = emptyMap()) : Signal
    data class Event(override val vars: Map<String, String> = emptyMap()) : Signal
}

class TriggerScope(val hub: Hub, val leaf: TriggerNode.Leaf, val spec: TriggerSpec) {
    val ctx: Context get() = hub.app
    private val x = Expander(ScopedVars(MemoryVarStore(), hub.globals, hub.builtins::get))
    fun str(key: String): String = x.expand(leaf.args[key] ?: spec.fields.firstOrNull { it.key == key }?.default.orEmpty())
    fun int(key: String): Int? = str(key).trim().toDoubleOrNull()?.toInt()
    fun bool(key: String) = truthy(str(key))
    fun accepts(key: String, text: String?) = Matching.accepts(str(key), text)
    fun fail(message: String, need: Need? = null): Nothing = throw StepFailure(message, need)
}

class TriggerDef(val spec: TriggerSpec, val watch: TriggerScope.() -> Flow<Signal>)

data class LeafStatus(val on: Boolean? = null, val at: Long = 0, val problem: String = "", val need: Need? = null)
data class FlowStatus(
    val active: Boolean = false, val leaves: Map<String, LeafStatus> = emptyMap(),
    val lastRunAt: Long = 0, val runs: Int = 0, val note: String = "", val noteAt: Long = 0,
) { val problems get() = leaves.values.filter { it.problem.isNotEmpty() } }

/** Watches every enabled flow and starts its tasks. */
class Engine(private val hub: Hub) {
    private val _status = MutableStateFlow<Map<String, FlowStatus>>(emptyMap())
    val status: StateFlow<Map<String, FlowStatus>> = _status
    val running = MutableStateFlow(false)
    private val watchers = HashMap<String, Pair<FlowDef, Job>>()
    private val sp = hub.app.getSharedPreferences("engine", Context.MODE_PRIVATE)
    private var main: Job? = null

    fun start() {
        if (main?.isActive == true) return
        running.value = true
        hub.signals.monitorStarted()
        main = hub.scope.launch { hub.store.flow.map { it.flows }.distinctUntilChanged().collect { sync() } }
    }
    fun stop() {
        main?.cancel(); main = null
        synchronized(watchers) { watchers.values.forEach { it.second.cancel() }; watchers.clear() }
        _status.value = emptyMap(); running.value = false
    }

    /** Starts, restarts or stops watchers so they match the workspace. Unchanged flows are left alone. */
    fun sync() {
        if (main == null) return
        val want = if (SafeMode.active(hub)) emptyMap() else hub.store.now.flows.filter { it.enabled && it.trigger.leaves().isNotEmpty() }.associateBy { it.id }
        synchronized(watchers) {
            (watchers.keys - want.keys).forEach { id ->
                watchers.remove(id)?.let { (f, j) -> j.cancel(); if (_status.value[id]?.active == true) leave(hub.store.now.flow(id) ?: f, "Flow turned off") }
                _status.update { it - id }
            }
            want.forEach { (id, f) ->
                val old = watchers[id]
                if (old == null || watchKey(old.first) != watchKey(f)) { old?.second?.cancel(); watchers[id] = f to hub.scope.launch { watch(f) } } else watchers[id] = f to old.second
            }
        }
    }
    private fun watchKey(f: FlowDef) = f.trigger

    private fun current(f: FlowDef) = synchronized(watchers) { watchers[f.id]?.first } ?: f
    private fun update(id: String, f: (FlowStatus) -> FlowStatus) = _status.update { it + (id to f(it[id] ?: FlowStatus())) }
    private fun note(id: String, text: String) = update(id) { it.copy(note = text, noteAt = System.currentTimeMillis()) }

    private class In(val leaf: TriggerNode.Leaf, val signal: Signal?, val error: Throwable?)

    private suspend fun watch(flow: FlowDef) = coroutineScope {
        val leaves = flow.trigger.leaves()
        val inbox = Channel<In>(Channel.UNLIMITED)
        leaves.forEach { leaf -> launch { source(leaf).collect { inbox.send(it) } } }

        val on = HashMap<String, Boolean>()
        val vars = HashMap<String, Map<String, String>>()
        val stateIds = leaves.filter { hub.triggers.find(it.type)?.spec?.kind == TriggerKind.STATE }.map { it.id }.toSet()
        update(flow.id) { FlowStatus(lastRunAt = sp.getLong("last.${flow.id}", 0), runs = sp.getInt("runs.${flow.id}", 0), leaves = leaves.associate { it.id to LeafStatus() }) }
        var active = sp.getBoolean("on.${flow.id}", false)
        var settled = stateIds.isEmpty()
        val settle = if (settled) null else launch { delay(4000); inbox.send(In(leaves.first(), null, null)) }

        fun truth(node: TriggerNode, fired: String?): Boolean = when (node) {
            is TriggerNode.Leaf -> if (node.id in stateIds) (on[node.id]?.let { it != node.invert } ?: false) else node.id == fired
            is TriggerNode.Group -> node.children.isNotEmpty() && Conditions.combine(node.mode, node.children.map { { truth(it, fired) } })
        }

        for (m in inbox) {
            val f = current(flow)
            if (m.error != null) {
                val e = m.error
                update(f.id) { s -> s.copy(leaves = s.leaves + (m.leaf.id to LeafStatus(problem = e.message ?: e.javaClass.simpleName, need = (e as? StepFailure)?.fix))) }
                continue
            }
            var fired: String? = null
            when (val s = m.signal) {
                null -> settled = true
                is Signal.State -> {
                    vars[m.leaf.id] = s.vars
                    if (on.put(m.leaf.id, s.on) != s.on) update(f.id) { st -> st.copy(leaves = st.leaves + (m.leaf.id to LeafStatus(s.on != m.leaf.invert, System.currentTimeMillis()))) }
                }
                is Signal.Event -> { fired = m.leaf.id; vars[m.leaf.id] = s.vars; update(f.id) { st -> st.copy(leaves = st.leaves + (m.leaf.id to LeafStatus(null, System.currentTimeMillis()))) } }
            }
            // Wait until every state has reported once, so a restart doesn't replay flows that were already on.
            if (!settled && on.keys.containsAll(stateIds)) { settled = true; settle?.cancel() }
            if (!settled && fired == null) continue
            val nowOn = truth(f.trigger, null)
            val all = vars.values.fold(emptyMap<String, String>()) { a, b -> a + b }
            if (nowOn != active) {
                active = nowOn
                sp.edit().putBoolean("on.${f.id}", nowOn).apply()
                update(f.id) { it.copy(active = nowOn) }
                if (nowOn) enter(f, all) else leave(f, "Trigger ended", all)
            } else update(f.id) { it.copy(active = nowOn) }
            if (fired != null && truth(f.trigger, fired)) enter(f, all)
            else if (fired != null) note(f.id, "${hub.triggers.find(m.leaf.type)?.spec?.title} happened, but the other conditions weren't true")
        }
    }

    /** One trigger's signals, with inversion left to the caller and the hold time applied. */
    private fun source(leaf: TriggerNode.Leaf): Flow<In> {
        val def = hub.triggers.find(leaf.type) ?: return flowOf(In(leaf, null, StepFailure("This trigger isn't available in this version")))
        val refs = leaf.args.values.flatMap { v -> Regex("%([A-Za-z][A-Za-z0-9_]*)").findAll(v).map { it.groupValues[1] } }.filter(::isGlobalName).toSet()
        val restart = if (refs.isEmpty()) flowOf(Unit) else hub.globals.changes.filter { c -> refs.any { it == c.name } }.map { }.onStart { emit(Unit) }
        var tries = 0
        val signals = restart.flatMapLatest {
            flow { emitAll(TriggerScope(hub, leaf, def.spec).let { s -> def.watch(s) }) }.map { In(leaf, it, null) }.catch { e ->
                if (e is CancellationException) throw e
                emit(In(leaf, null, e))
                // Permissions can be granted later, so keep trying at a gentle pace.
                delay((5_000L * (1 shl tries.coerceAtMost(5))).coerceAtMost(120_000)); tries++
                emit(In(leaf, null, Retry()))
            }
        }
        return flow {
            var again = true
            while (again) { again = false; signals.collectUntilRetry(this) { again = true } }
        }.held(leaf)
    }
    private class Retry : Exception()
    private suspend fun Flow<In>.collectUntilRetry(to: FlowCollector<In>, retry: () -> Unit) {
        try { collect { if (it.error is Retry) throw it.error; to.emit(it) } } catch (e: Retry) { retry() }
    }
    private fun Flow<In>.held(leaf: TriggerNode.Leaf): Flow<In> = if (leaf.holdSec <= 0) this else {
        var counted = leaf.invert
        transformLatest { m ->
            val s = m.signal
            if (s !is Signal.State) { emit(m); return@transformLatest }
            val truth = s.on != leaf.invert
            if (truth && counted == leaf.invert) { emit(In(leaf, Signal.State(leaf.invert, s.vars), null)); delay(leaf.holdSec * 1000L) }
            counted = s.on
            emit(m)
        }
    }

    private fun enter(f: FlowDef, vars: Map<String, String>) {
        val now = System.currentTimeMillis(); val s = _status.value[f.id] ?: FlowStatus()
        val since = (now - s.lastRunAt) / 1000
        when {
            f.cooldownSec > 0 && s.lastRunAt > 0 && since < f.cooldownSec -> return note(f.id, "Triggered, but it's resting for another ${Explain.span((f.cooldownSec - since).toInt())}")
            f.maxRuns > 0 && s.runs >= f.maxRuns -> return note(f.id, "Triggered, but it has used all ${f.maxRuns} runs")
        }
        val task = hub.store.now.task(f.enterTaskId) ?: return note(f.id, "Triggered, but there's no task to run")
        if (f.askFirst) { note(f.id, "Asked before running"); hub.notices.askFirst(f, vars); return }
        run(f, task, vars)
    }

    fun run(f: FlowDef, task: TaskDef, vars: Map<String, String>) {
        val now = System.currentTimeMillis()
        update(f.id) { it.copy(lastRunAt = now, runs = it.runs + 1, note = "Ran ${task.name}", noteAt = now) }
        sp.edit().putLong("last.${f.id}", now).putInt("runs.${f.id}", (_status.value[f.id]?.runs ?: 1)).apply()
        hub.scope.launch {
            val before = if (f.restoreOnExit) DeviceSnapshot.take(hub.app) else null
            hub.execute(RunRequest(task, vars + mapOf("flowname" to f.name), f.name, f.id))
            if (before != null) saved[f.id] = before.changedSince(DeviceSnapshot.take(hub.app))
        }
        if (f.maxRuns > 0 && (_status.value[f.id]?.runs ?: 0) >= f.maxRuns) hub.store.edit(null) { w -> w.copy(flows = w.flows.map { if (it.id == f.id) it.copy(enabled = false) else it }) }
    }
    private val saved = java.util.concurrent.ConcurrentHashMap<String, DeviceSnapshot>()

    private fun leave(f: FlowDef, why: String, vars: Map<String, String> = emptyMap()) {
        sp.edit().putBoolean("on.${f.id}", false).apply()
        saved.remove(f.id)?.restore(hub.app)
        hub.store.now.task(f.exitTaskId)?.let { hub.launch(RunRequest(it, vars + mapOf("flowname" to f.name), "${f.name}: ${why.lowercase()}", f.id)) }
    }
    fun resetRuns(id: String) { sp.edit().remove("runs.$id").apply(); update(id) { it.copy(runs = 0) } }
}

/** The handful of settings a flow can put back when it ends. */
class DeviceSnapshot private constructor(private val values: Map<String, Int>) {
    fun changedSince(later: DeviceSnapshot) = DeviceSnapshot(values.filter { (k, v) -> later.values[k] != v })
    fun restore(ctx: Context) {
        val am = ctx.getSystemService(android.media.AudioManager::class.java)
        values.forEach { (k, v) -> runCatching { when {
            k.startsWith("vol") -> am.setStreamVolume(k.drop(3).toInt(), v, 0)
            k == "ringer" -> am.ringerMode = v
            k == "dnd" -> ctx.getSystemService(android.app.NotificationManager::class.java).setInterruptionFilter(v)
            else -> android.provider.Settings.System.putInt(ctx.contentResolver, k, v)
        } } }
    }
    companion object {
        private val SYSTEM = listOf("screen_brightness", "screen_brightness_mode", "screen_off_timeout", "accelerometer_rotation", "user_rotation")
        fun take(ctx: Context): DeviceSnapshot {
            val am = ctx.getSystemService(android.media.AudioManager::class.java)
            return DeviceSnapshot(buildMap {
                put("ringer", am.ringerMode); put("dnd", ctx.getSystemService(android.app.NotificationManager::class.java).currentInterruptionFilter)
                listOf(0, 1, 2, 3, 4, 5).forEach { s -> runCatching { put("vol$s", am.getStreamVolume(s)) } }
                SYSTEM.forEach { k -> runCatching { put(k, android.provider.Settings.System.getInt(ctx.contentResolver, k)) } }
            })
        }
    }
}
