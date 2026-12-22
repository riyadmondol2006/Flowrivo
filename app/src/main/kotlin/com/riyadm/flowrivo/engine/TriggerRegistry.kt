package com.riyadm.flowrivo.engine

import com.riyadm.flowrivo.core.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*

class TriggerPack(private val cat: TriggerCategory) {
    val defs = ArrayList<TriggerDef>()
    private fun add(kind: TriggerKind, id: String, title: String, summary: String, codes: IntArray, needs: Set<Need>, minSdk: Int, keywords: String, note: String, form: Fields.() -> Unit, watch: TriggerScope.() -> Flow<Signal>) {
        val f = formOf(form)
        defs += TriggerDef(TriggerSpec(id, title, cat, kind, summary, f.first, f.second, needs, codes.toList(), minSdk, keywords, note), watch)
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

internal fun on(b: Boolean, vars: Map<String, String> = emptyMap()): Signal = Signal.State(b, vars)
internal fun hit(vararg v: Pair<String, Any?>): Signal = Signal.Event(v.associate { it.first to it.second?.toString().orEmpty() })
/** Emits whenever the answer changes, checking on a timer. */
internal fun poll(everyMs: Long, f: suspend () -> Signal): Flow<Signal> = flow { while (true) { emit(f()); delay(everyMs) } }.distinctUntilChanged()
internal fun Flow<Boolean>.states(): Flow<Signal> = distinctUntilChanged().map { on(it) }
