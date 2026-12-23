package com.riyadm.flowrivo.system

import android.app.NotificationManager
import android.content.Context
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.R
import com.riyadm.flowrivo.core.RunTrace
import com.riyadm.flowrivo.ui.IconArt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A quiet notification for as long as a task runs, for tasks that ask for one. One that's done within a second never shows. */
class RunningNotes(ctx: Context, private val hub: Hub) {
    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private val live = HashMap<Long, Job>()

    // Whatever was running when the process ended isn't running any more.
    init { runCatching { nm.activeNotifications.filter { it.tag == TAG }.forEach { nm.cancel(it.tag, it.id) } } }

    @Synchronized fun started(t: RunTrace) {
        val task = hub.store.now.task(t.taskId) ?: return; if (!task.showRunning || t.dryRun) return
        live[t.id] = hub.scope.launch {
            delay(1_000); val note = hub.notices.running(t, IconArt.tile(hub.app, task.icon, 96))
            synchronized(this@RunningNotes) { if (t.id in live) nm.notify(TAG, t.id.hashCode(), note) }
        }
    }
    @Synchronized fun ended(t: RunTrace) { live.remove(t.id)?.let { it.cancel(); nm.cancel(TAG, t.id.hashCode()) } }

    private companion object { const val TAG = "run" }
}
