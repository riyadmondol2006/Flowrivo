package com.riyadm.flowrivo.engine

import com.riyadm.flowrivo.core.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*

class TriggerPack(private val cat: TriggerCategory) {
    val defs = ArrayList<TriggerDef>()
    private fun add(kind: TriggerKind, id: String, title: String, summary: String, codes: IntArray, needs: Set<Need>, minSdk: Int, keywords: String, note: String, form: Fields.() -> Unit, watch: TriggerScope.() -> Flow<Signal>) {
        val f = formOf(form)
        defs += TriggerDef(TriggerSpec(id, title, cat, kind, summary, f.first, f.second, needs, codes.toList(), minSdk, keywords, note), { if (minSdk > android.os.Build.VERSION.SDK_INT) fail(com.riyadm.flowrivo.actions.tooOld(minSdk)); finish(watch()) })
    }
    fun state(id: String, title: String, summary: String, vararg codes: Int, needs: Set<Need> = emptySet(), minSdk: Int = 0, keywords: String = "", note: String = "", form: Fields.() -> Unit = {}, watch: TriggerScope.() -> Flow<Signal>) = add(TriggerKind.STATE, id, title, summary, codes, needs, minSdk, keywords, note, form, watch)
    fun event(id: String, title: String, summary: String, vararg codes: Int, needs: Set<Need> = emptySet(), minSdk: Int = 0, keywords: String = "", note: String = "", form: Fields.() -> Unit = {}, watch: TriggerScope.() -> Flow<Signal>) = add(TriggerKind.EVENT, id, title, summary, codes, needs, minSdk, keywords, note, form, watch)
}
fun triggers(cat: TriggerCategory, build: TriggerPack.() -> Unit) = TriggerPack(cat).apply(build).defs

object TriggerRegistry {
    val all: List<TriggerDef> by lazy { TimeTriggers.all + PlaceTriggers.all + AppTriggers.all + PowerTriggers.all + NetTriggers.all + PhoneTriggers.all + DeviceTriggers.all + SensorTriggers.all + SystemTriggers.all }
    private val map by lazy { LinkedHashMap<String, TriggerDef>().apply { all.forEach { d -> require(put(d.spec.id, d) == null) { "Duplicate trigger ${d.spec.id}" } } } }
    private val codes by lazy { HashMap<Pair<TriggerKind, Int>, TriggerDef>().apply { all.forEach { d -> d.spec.codes.forEach { c -> require(put(d.spec.kind to c, d) == null) { "Trigger code $c is claimed twice" } } } } }
    fun find(id: String): TriggerDef? = map[id]
    fun byCode(kind: TriggerKind, code: Int): TriggerSpec? = codes[kind to code]?.spec
}

/**
 * Two extras that imports bring along, kept beside a trigger's own fields. `_if` is a condition over the values the trigger
 * reports. `_prm` lists our output names in the order the original numbered them, so `%evtprm2` keeps working.
 */
internal fun TriggerScope.finish(source: Flow<Signal>): Flow<Signal> = source.extras(leaf.args) { Expander(ScopedVars(it, hub.globals, hub.builtins::get))::expand }
internal fun Flow<Signal>.extras(args: Map<String, String>, expander: (MemoryVarStore) -> (String) -> String): Flow<Signal> {
    val test = args["_if"]?.takeIf { it.isNotBlank() }?.let { CondText.parse(it) }; val names = args["_prm"]?.split(',').orEmpty()
    if (test == null && names.isEmpty()) return this
    return mapNotNull { s ->
        val ok = test == null || Conditions.eval(test, expander(MemoryVarStore(s.vars.filterValues { it.isNotEmpty() }))); val vars = s.vars + names.mapIndexedNotNull { i, n -> s.vars[n]?.let { "evtprm${i + 1}" to it } }
        when (s) { is Signal.State -> Signal.State(s.on && ok, vars); is Signal.Event -> if (ok) Signal.Event(vars) else null }
    }
}

/** Stops with [message] while something this trigger can't do without is missing. Otherwise it would sit there and never fire. */
internal fun TriggerScope.must(n: Need, message: String) { if (!com.riyadm.flowrivo.system.Needs.ok(hub, n)) fail(message, n) }
internal fun on(b: Boolean, vars: Map<String, String> = emptyMap()): Signal = Signal.State(b, vars)
internal fun hit(vararg v: Pair<String, Any?>): Signal = Signal.Event(v.associate { it.first to it.second?.toString().orEmpty() })
/** Emits whenever the answer changes, checking on a timer. */
internal fun poll(everyMs: Long, f: suspend () -> Signal): Flow<Signal> = flow { while (true) { emit(f()); delay(everyMs) } }.distinctUntilChanged()
internal fun Flow<Boolean>.states(): Flow<Signal> = distinctUntilChanged().map { on(it) }
