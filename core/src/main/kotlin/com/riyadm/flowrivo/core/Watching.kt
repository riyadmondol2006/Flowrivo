package com.riyadm.flowrivo.core

/** The decisions behind watching a flow, kept apart from Android so they can be tested. */

/**
 * Whether this tree holds. [states] has the last report of each state trigger, null for one that hasn't reported yet,
 * and leaves missing from it are events, true only while they are [fired]. Null means it can't be told yet.
 */
fun TriggerNode.truth(states: Map<String, Boolean?>, fired: String?): Boolean? = when (this) {
    is TriggerNode.Leaf -> if (id in states) states[id]?.let { it != invert } else id == fired
    is TriggerNode.Group -> if (children.isEmpty()) false else Conditions.combineKnown(mode, children.map { it.truth(states, fired) })
}

/** Works out how long a state still has to last before it counts. [counted] is true for one that already did before a restart. */
class Hold(private val ms: Long, private var counted: Boolean = false) {
    private var since = -1L

    /** Milliseconds left at [now], or 0 when [truth] should be passed on. New details about a state that's still true don't start it over. */
    fun left(truth: Boolean, now: Long): Long {
        if (!truth) { since = -1; counted = false; return 0 }
        if (counted) return 0
        if (since < 0) since = now
        val left = (since + ms - now).coerceIn(0, ms)
        if (left == 0L) counted = true
        return left
    }
}

/** Notices something that keeps setting itself off: more than [limit] times in [windowMs] earns a rest of [restMs]. */
class LoopGuard(private val limit: Int, private val windowMs: Long, private val restMs: Long) {
    private val seen = ArrayDeque<Long>()
    private var until = Long.MIN_VALUE

    fun allows(now: Long): Boolean {
        if (now < until) return false
        while (seen.isNotEmpty() && now - seen.first() > windowMs) seen.removeFirst()
        if (seen.size >= limit) { until = now + restMs; seen.clear(); return false }
        seen.addLast(now)
        return true
    }
}

/**
 * Remembers the settings a flow's task changed, so they can go back when the flow ends. A flow can end while its task is
 * still running, and its task can run several times before it ends, so the first values win and the last run puts them back.
 */
class PutBack {
    private class Kept(val base: Map<String, Int>) { val touched = HashSet<String>(); var busy = 0; var ended = false; fun values() = base.filterKeys { it in touched } }
    private val all = HashMap<String, Kept>()

    @Synchronized fun begin(id: String, before: Map<String, Int>) { all.getOrPut(id) { Kept(before) }.apply { busy++; ended = false } }

    /** Returns what to put back now, or null when the flow is still going. */
    @Synchronized fun finish(id: String, before: Map<String, Int>, after: Map<String, Int>): Map<String, Int>? {
        val k = all[id] ?: return null
        k.touched += before.keys.filter { before[it] != after[it] }; k.busy--
        return if (k.ended && k.busy <= 0) { all.remove(id); k.values() } else null
    }
    /** The flow ended. Returns what to put back, or null when a run still has to finish first. */
    @Synchronized fun end(id: String): Map<String, Int>? {
        val k = all[id] ?: return null
        if (k.busy > 0) { k.ended = true; return null }
        all.remove(id); return k.values()
    }
    @Synchronized fun kept(id: String): Map<String, Int> = all[id]?.values().orEmpty()
    /** Picks up where a killed process left off. */
    @Synchronized fun load(id: String, values: Map<String, Int>) { if (values.isNotEmpty() && id !in all) all[id] = Kept(values).apply { touched += values.keys } }
}
