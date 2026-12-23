package com.riyadm.flowrivo.core

import kotlinx.coroutines.CompletableDeferred

/**
 * Keeps a flow's tasks in the order they were set off, so the task for the end can't overtake the one for the start.
 * Copies of the same task don't wait for each other here. What happens to those is the task's own setting.
 */
class Turns {
    internal class Entry(val task: String) { val done = CompletableDeferred<Unit>() }
    private val going = HashMap<String, ArrayList<Entry>>()

    inner class Turn internal constructor(private val flow: String, private val me: Entry, private val before: List<Entry>) {
        /** Waits until earlier tasks of the flow are through, tells [waiting] about the first one if there's any, and runs [body]. */
        suspend fun <T> take(ordered: Boolean, waiting: (task: String) -> Unit = {}, body: suspend () -> T): T {
            try {
                if (ordered) before.filter { !it.done.isCompleted }.also { l -> l.firstOrNull()?.let { waiting(it.task) } }.forEach { it.done.await() }
                return body()
            } finally { me.done.complete(Unit); synchronized(going) { going[flow]?.let { it.remove(me); if (it.isEmpty()) going.remove(flow) } } }
        }
    }

    /** Has to be called at the moment the task is set off, before anything is launched. */
    fun join(flow: String, task: String): Turn = synchronized(going) {
        val l = going.getOrPut(flow) { ArrayList() }; val me = Entry(task)
        Turn(flow, me, l.filter { it.task != task && it.task.isNotEmpty() }).also { l += me }
    }
    internal val waitingFlows get() = synchronized(going) { going.size }
}
