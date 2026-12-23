package com.riyadm.flowrivo.engine

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.riyadm.flowrivo.*
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.system.Needs
import com.riyadm.flowrivo.system.broadcasts
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.withLock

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
    /** Guarded by this object, like every change to what a flow's state is, so a watcher that was just stopped can't still act. */
    private val watchers = HashMap<String, Pair<FlowDef, Job>>()
    /** Kept across restarts per flow: `on` while it's active, `refused` when it's active but its task was held back, `last` and `runs`, and `keep` for settings to put back. */
    private val sp = hub.app.getSharedPreferences("engine", Context.MODE_PRIVATE)
    private var main: Job? = null
    private var began = 0L
    private val turns = Turns()

    @Synchronized fun start() {
        if (main?.isActive == true) return
        running.value = true; began = SystemClock.elapsedRealtime()
        hub.signals.monitorStarted()
        main = hub.scope.launch {
            // Only what's watching right now should hear that the engine started, not a flow switched on hours later.
            launch { delay(15_000); hub.signals.started.resetReplayCache() }
            launch { if (SafeMode.active(hub)) { hub.alarms.until("safe", hub.prefs.safeModeUntil); SafeMode.leave(hub) } }
            hub.store.flow.map { it.flows }.distinctUntilChanged().collect { sync() }
        }
    }
    @Synchronized fun stop() {
        running.value = false
        main?.cancel(); main = null
        watchers.values.forEach { it.second.cancel() }; watchers.clear()
        _status.value = emptyMap()
    }

    /** Starts, restarts or stops watchers so they match the workspace. Unchanged flows are left alone. */
    @Synchronized fun sync() {
        if (!running.value) return
        val safe = SafeMode.active(hub)
        val want = if (safe) emptyMap() else hub.store.now.flows.filter { it.enabled && it.trigger.leaves().isNotEmpty() }.associateBy { it.id }
        (watchers.keys - want.keys).forEach { id ->
            watchers.remove(id)?.let { (f, j) -> j.cancel(); hub.notices.unask(id); if (isOn(id)) leave(hub.store.now.flow(id) ?: f, "Flow turned off") }
            _status.update { it - id }
        }
        // A flow can also be switched off while nothing is watching. Its ending is still owed, and it must start fresh next time.
        if (!safe) sp.all.keys.filter { it.startsWith("on.") }.map { it.drop(3) }.filter { it !in want && isOn(it) }.forEach { id ->
            hub.store.now.flow(id)?.let { leave(it, "Flow turned off") } ?: sp.edit().remove("on.$id").remove("keep.$id").apply()
        }
        want.forEach { (id, f) ->
            val old = watchers[id]
            if (old == null || !old.second.isActive || old.first.trigger != f.trigger) { old?.second?.cancel(); watchers[id] = f to hub.scope.launch { watch(f) } } else watchers[id] = f to old.second
        }
    }

    private fun isOn(id: String) = sp.getBoolean("on.$id", false)
    private fun current(f: FlowDef) = watchers[f.id]?.first ?: f
    private fun update(id: String, f: (FlowStatus) -> FlowStatus) = _status.update { s -> s[id]?.let { s + (id to f(it)) } ?: s }
    private fun note(id: String, text: String) = update(id) { it.copy(note = text, noteAt = System.currentTimeMillis()) }

    private class In(val leaf: TriggerNode.Leaf, val signal: Signal?, val error: Throwable?)

    private suspend fun watch(flow: FlowDef) = coroutineScope {
        val me = coroutineContext.job
        val leaves = flow.trigger.leaves()
        val inbox = Channel<In>(Channel.UNLIMITED)
        val was = isOn(flow.id)
        val states = HashMap<String, Boolean?>()
        leaves.filter { hub.triggers.find(it.type)?.spec?.kind == TriggerKind.STATE }.forEach { states[it.id] = null }
        val vars = HashMap<String, Map<String, String>>()
        val broken = HashSet<String>()
        val early = ArrayList<In>()
        var active = was
        var settled = false
        // "Run the exit task when Flowrivo starts" is about the start of the engine, not of a flow that's switched on later.
        var tidy = flow.exitOnStart && !was && SystemClock.elapsedRealtime() - began < 5_000
        val flips = LoopGuard(60, 10_000, 0); val runs = LoopGuard(200, 10_000, 30_000)
        synchronized(this@Engine) {
            if (!me.isActive) return@coroutineScope
            // Reaching its limit switches a flow off, so one that's on again with none left has been given a fresh start.
            if (flow.maxRuns > 0 && !was && sp.getInt("runs.${flow.id}", 0) >= flow.maxRuns) sp.edit().remove("runs.${flow.id}").apply()
            _status.update { it + (flow.id to FlowStatus(active = was, lastRunAt = sp.getLong("last.${flow.id}", 0), runs = sp.getInt("runs.${flow.id}", 0), leaves = leaves.associate { l -> l.id to LeafStatus() })) }
            if (was) putBack.load(flow.id, DeviceSnapshot.read(sp.getString("keep.${flow.id}", null)))
        }
        leaves.forEach { leaf -> launch { source(flow.id, leaf, was).collect { inbox.send(it) } } }
        // Triggers often report "off" for a moment while they connect. Nothing starts or ends before they've had time to settle.
        launch { delay(SETTLE_MS); inbox.send(In(leaves.first(), null, null)) }

        /** Runs the task for something that just happened. False when it's too early to tell whether the rest holds. */
        fun happened(f: FlowDef, id: String): Boolean {
            val t = f.trigger.truth(states, id)
            if (t == true) enter(f, vars.values.fold(emptyMap()) { a, b -> a + b }, runs, starts = false)
            else if (t == null && !settled) return false
            else note(f.id, "${hub.triggers.find(leaves.first { it.id == id }.type)?.spec?.title} happened, but the other conditions weren't true")
            return true
        }

        for (m in inbox) {
            var rest = 0L
            synchronized(this@Engine) {
                if (!me.isActive) return@coroutineScope
                val f = current(flow); val id = m.leaf.id
                if (m.error != null) {
                    broken += id
                    update(f.id) { s -> s.copy(leaves = s.leaves + (id to LeafStatus(problem = m.error.message ?: m.error.javaClass.simpleName, need = (m.error as? StepFailure)?.fix))) }
                } else when (val s = m.signal) {
                    null -> settled = true
                    is Signal.State -> {
                        vars[id] = s.vars; broken -= id
                        if (states.put(id, s.on) != s.on) update(f.id) { st -> st.copy(leaves = st.leaves + (id to LeafStatus(s.on != m.leaf.invert, System.currentTimeMillis()))) }
                    }
                    is Signal.Event -> { vars[id] = s.vars; broken -= id; update(f.id) { st -> st.copy(leaves = st.leaves + (id to LeafStatus(null, System.currentTimeMillis()))) } }
                }
                if (m.signal is Signal.Event && !happened(f, id) && early.size < 20) early += m
                if (!settled) return@synchronized
                // Still waiting for a slow trigger, such as a first location: stay as we are. A broken one won't report, so it counts as off.
                val nowOn = f.trigger.truth(states, null) ?: (active && broken.isEmpty())
                if (tidy) { tidy = false; if (!nowOn) leave(f, "Flowrivo started") }
                if (nowOn != active) {
                    active = nowOn
                    update(f.id) { it.copy(active = nowOn) }
                    val all = vars.values.fold(emptyMap<String, String>()) { a, b -> a + b }
                    if (nowOn) { sp.edit().putBoolean("on.${f.id}", true).remove("refused.${f.id}").apply(); enter(f, all, runs, starts = true) } else leave(f, "Trigger ended", all)
                    if (!flips.allows(SystemClock.elapsedRealtime())) { rest = 10_000; note(f.id, "Going on and off too fast, so it's slowing down. Two flows may be setting each other off") }
                }
                early.toList().also { early.clear() }.forEach { e -> vars[e.leaf.id] = e.signal!!.vars; happened(f, e.leaf.id) }
            }
            if (rest > 0) delay(rest)
        }
    }

    /** One trigger's signals, with inversion left to the caller and the hold time applied. [active] when the flow was already on. */
    private fun source(flowId: String, leaf: TriggerNode.Leaf, active: Boolean): Flow<In> {
        val def = hub.triggers.find(leaf.type) ?: return flowOf(In(leaf, null, StepFailure("This trigger isn't available in this version")))
        // A duplicated flow has the same trigger ids. Alarms and key rules are filed under them, so they need the flow's id as well.
        val own = leaf.copy(id = "$flowId.${leaf.id}")
        val refs = leaf.args.values.flatMap { v -> Regex("%([A-Za-z][A-Za-z0-9_]*)").findAll(v).map { it.groupValues[1] } }.filter(::isGlobalName).map(::listName).toSet()
        val restart = merge(
            if (refs.isEmpty()) emptyFlow() else hub.globals.changes.filter { listName(it.name) in refs }.map { },
            // An alarm set for eight o'clock is a moment in time, so it's wrong once the clock or the time zone moves.
            if (leaf.type !in CLOCK) emptyFlow() else hub.app.broadcasts(Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED").debounce(1500).map { },
        ).onStart { emit(Unit) }
        var tries = 0
        val signals = restart.flatMapLatest {
            val began = SystemClock.elapsedRealtime()
            flow { emitAll(TriggerScope(hub, own, def.spec).let { s -> def.watch(s) }) }.map { In(leaf, it, null) }.catch { e ->
                currentCoroutineContext().ensureActive()
                if (SystemClock.elapsedRealtime() - began > 300_000) tries = 0
                emit(In(leaf, null, e))
                // Permissions can be granted later, so keep trying at a gentle pace, and at once when somebody comes back to Flowrivo.
                val pause = (5_000L * (1 shl tries.coerceAtMost(5))).coerceAtMost(120_000); tries++
                if ((e as? StepFailure)?.fix == null) delay(pause) else withTimeoutOrNull(pause) { hub.signals.visits.drop(1).first(); tries = 0; delay(1000) }
                emit(In(leaf, null, Retry()))
            }
        }
        // A trigger isn't meant to finish. If one does, because the log reader was killed for example, start it again.
        return flow { while (true) if (!signals.collectUntilRetry(this)) delay(5_000) }.held(own.id, leaf, active)
    }
    private fun listName(n: String) = n.trimEnd { it.isDigit() }
    private class Retry : Exception()
    /** False when it ended by itself. */
    private suspend fun Flow<In>.collectUntilRetry(to: FlowCollector<In>): Boolean =
        try { collect { if (it.error is Retry) throw it.error; to.emit(it) }; false } catch (e: Retry) { true }

    private fun Flow<In>.held(key: String, leaf: TriggerNode.Leaf, active: Boolean): Flow<In> {
        if (leaf.holdSec <= 0) return this
        val hold = Hold(leaf.holdSec * 1000L, active)
        return transformLatest { m ->
            val s = m.signal as? Signal.State ?: return@transformLatest emit(m)
            val truth = s.on != leaf.invert
            var left = hold.left(truth, SystemClock.elapsedRealtime())
            if (left > 0) emit(In(leaf, Signal.State(leaf.invert, s.vars), null))
            while (left > 0) { sleep("hold.$key", left); left = hold.left(truth, SystemClock.elapsedRealtime()) }
            emit(m)
        }
    }
    /** A plain delay stops counting while the phone sleeps, so anything longer than a moment also sets an alarm. */
    private suspend fun sleep(key: String, ms: Long) { if (ms < 5_000) delay(ms) else withTimeoutOrNull(ms) { hub.alarms.until(key, System.currentTimeMillis() + ms); delay(50) } }

    /** [starts] when the flow has just become active, rather than something having happened while it was. */
    private fun enter(f: FlowDef, vars: Map<String, String>, guard: LoopGuard, starts: Boolean) {
        val now = System.currentTimeMillis(); val s = _status.value[f.id] ?: FlowStatus()
        val since = (now - s.lastRunAt) / 1000
        fun refuse(why: String) { if (starts) sp.edit().putBoolean("refused.${f.id}", true).apply(); note(f.id, why) }
        when {
            // A last run in the future means the clock was wrong then.
            f.cooldownSec > 0 && s.lastRunAt > 0 && since in 0 until f.cooldownSec -> return refuse("Triggered, but it's resting for another ${Explain.span((f.cooldownSec - since).toInt())}")
            f.maxRuns > 0 && s.runs >= f.maxRuns -> return refuse("Triggered, but it has used all ${f.maxRuns} runs")
        }
        val task = hub.store.now.task(f.enterTaskId) ?: return note(f.id, "Triggered, but there's no task to run")
        if (!guard.allows(SystemClock.elapsedRealtime())) return refuse("Triggered 200 times in 10 seconds, so it's resting for 30. Its task may be setting off its own trigger")
        if (f.askFirst) {
            refuse(if (Needs.ok(hub, Need.NOTIFICATIONS)) "Asked before running" else "Couldn't ask before running, because notifications are off for Flowrivo")
            hub.notices.askFirst(f, vars); return
        }
        run(f, task, vars)
    }

    fun run(f: FlowDef, task: TaskDef, vars: Map<String, String>) {
        val now = System.currentTimeMillis(); val n = sp.getInt("runs.${f.id}", 0) + 1
        sp.edit().putLong("last.${f.id}", now).putInt("runs.${f.id}", n).remove("refused.${f.id}").apply()
        update(f.id) { it.copy(lastRunAt = now, runs = n, note = "Ran ${task.name}", noteAt = now) }
        val on = isOn(f.id); val turn = turns.join(f.id, task.id)
        hub.scope.launch { turn.take(f.inOrder, { note(f.id, "${task.name} waits for ${hub.store.now.task(it)?.name ?: "the task before it"} to finish") }) {
            byPriority(f.priority)
            val before = if (f.restoreOnExit && on) Switches.take(hub).also { putBack.begin(f.id, it); if (!isOn(f.id)) putBack.end(f.id) } else null
            try { hub.execute(RunRequest(task, vars + mapOf("flowname" to f.name), f.name, f.id)) } finally {
                if (before != null) {
                    val back = putBack.finish(f.id, before, Switches.after(hub))
                    if (back != null) Switches.restore(hub, back)?.let { note(f.id, it) } else if (isOn(f.id)) sp.edit().putString("keep.${f.id}", DeviceSnapshot.write(putBack.kept(f.id))).apply()
                }
            }
        } }
        // While it's active its ending is still to come, so [leave] switches it off then.
        if (!on) retire(f)
    }
    /** Flows set off by the same moment start in order of priority. It costs a moment, so only once somebody has set one. */
    private suspend fun byPriority(priority: Int) {
        if (hub.store.now.flows.none { it.enabled && it.priority != priority }) return
        val mine = priority to CompletableDeferred<Unit>()
        synchronized(queue) { queue += mine }
        // Somebody else calls the names. A flow standing in this line itself couldn't start before its turn there.
        // The gap keeps tasks let go together from racing each other.
        hub.scope.launch { delay(40); gate.withLock { synchronized(queue) { queue.poll() }?.second?.complete(Unit); delay(60) } }
        mine.second.await()
    }
    private val gate = kotlinx.coroutines.sync.Mutex()
    private val queue = java.util.PriorityQueue<Pair<Int, CompletableDeferred<Unit>>>(compareByDescending<Pair<Int, CompletableDeferred<Unit>>> { it.first })
    private fun retire(f: FlowDef) { if (f.maxRuns > 0 && sp.getInt("runs.${f.id}", 0) >= f.maxRuns) hub.store.edit(null) { w -> w.copy(flows = w.flows.map { if (it.id == f.id) it.copy(enabled = false) else it }) } }
    private val putBack = PutBack()

    private fun leave(f: FlowDef, why: String, vars: Map<String, String> = emptyMap()) {
        // When the task was held back at the start, there's nothing for the exit task to undo.
        val refused = sp.getBoolean("refused.${f.id}", false)
        sp.edit().remove("on.${f.id}").remove("refused.${f.id}").remove("keep.${f.id}").apply()
        hub.notices.unask(f.id)
        val task = hub.store.now.task(f.exitTaskId)
        if (refused && task != null) note(f.id, "Ended. ${task.name} was left out, because the flow's task didn't run")
        val turn = turns.join(f.id, task?.id.orEmpty())
        hub.scope.launch { turn.take(f.inOrder && task != null && !refused, { note(f.id, "Ended. ${task?.name} waits for ${hub.store.now.task(it)?.name ?: "the task before it"} to finish") }) {
            putBack.end(f.id)?.let { Switches.restore(hub, it) }?.let { note(f.id, it) }
            if (task != null && !refused) hub.execute(RunRequest(task, vars + mapOf("flowname" to f.name), "${f.name}: ${why.lowercase()}", f.id))
        } }
        retire(f)
    }
    fun resetRuns(id: String) { sp.edit().remove("runs.$id").apply(); update(id) { it.copy(runs = 0) } }

    private companion object {
        const val SETTLE_MS = 1500L
        /** Triggers that wait for a time of day. The others either poll or watch the clock themselves. */
        val CLOCK = setOf("time.at", "time.between", "time.every", "time.day", "time.sun", "time.before_alarm")
    }
}

/** The handful of settings a flow can put back when it ends. */
object DeviceSnapshot {
    private val SYSTEM = listOf("screen_brightness", "screen_brightness_mode", "screen_off_timeout", "accelerometer_rotation", "user_rotation", "haptic_feedback_enabled", "sound_effects_enabled", "vibrate_when_ringing", "notification_light_pulse")
    fun take(ctx: Context): Map<String, Int> {
        val am = ctx.getSystemService(android.media.AudioManager::class.java)
        return buildMap {
            put("ringer", am.ringerMode); put("dnd", ctx.getSystemService(android.app.NotificationManager::class.java).currentInterruptionFilter)
            listOf(0, 1, 2, 3, 4, 5).forEach { s -> runCatching { put("vol$s", am.getStreamVolume(s)) } }
            runCatching { put("sync", if (android.content.ContentResolver.getMasterSyncAutomatically()) 1 else 0) }
            SYSTEM.forEach { k -> runCatching { put(k, android.provider.Settings.System.getInt(ctx.contentResolver, k)) } }
        }
    }
    fun restore(ctx: Context, values: Map<String, Int>) {
        val am = ctx.getSystemService(android.media.AudioManager::class.java)
        // Ringing can only be made louder once the phone may ring, and turning it down to nothing switches the phone to vibrate.
        val order = if (values["ringer"] == android.media.AudioManager.RINGER_MODE_NORMAL) listOf("ringer", "vol") else listOf("vol", "ringer")
        values.entries.sortedBy { (k, _) -> if (k == "dnd") 9 else order.indexOfFirst { k.startsWith(it) } }.forEach { (k, v) -> runCatching { when {
            k.startsWith("vol") -> am.setStreamVolume(k.drop(3).toInt(), v, 0)
            k == "ringer" -> am.ringerMode = v
            k == "sync" -> android.content.ContentResolver.setMasterSyncAutomatically(v == 1)
            k == "dnd" -> ctx.getSystemService(android.app.NotificationManager::class.java).setInterruptionFilter(v)
            else -> android.provider.Settings.System.putInt(ctx.contentResolver, k, v)
        } } }
    }
    fun write(v: Map<String, Int>) = v.entries.joinToString(",") { "${it.key}=${it.value}" }
    fun read(s: String?): Map<String, Int> = s.orEmpty().split(',').mapNotNull { p -> p.substringAfter('=').toIntOrNull()?.let { p.substringBefore('=') to it } }.toMap()
}
