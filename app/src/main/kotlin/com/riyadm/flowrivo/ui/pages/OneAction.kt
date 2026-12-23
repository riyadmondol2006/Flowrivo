package com.riyadm.flowrivo.ui.pages

import androidx.compose.runtime.*
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.ui.LocalNav
import com.riyadm.flowrivo.ui.widgets.*
import kotlinx.coroutines.launch

private const val LONE = "one-action"

/** Runs a single action without making a task for it. The last one stays filled in, ready to run again or to keep as a task. */
@Composable fun OneActionPage(hub: Hub, back: () -> Unit) {
    var step by keptJson<Step?> { null }; val scope = rememberCoroutineScope(); val nav = LocalNav.current; var last by remember { mutableStateOf<StepTrace?>(null) }; val live by hub.log.live.collectAsState()
    val s = step ?: return ActionPicker(hub, back, "Run one action", false) { last = null; step = Step(type = it.id) }
    fun task(id: String) = TaskDef(id = id, name = stepTitle(hub, s), steps = listOf(s))
    androidx.activity.compose.BackHandler { step = null }
    StepForm(hub, task(LONE), 0, s, true, last, { step = null }, { step = it }, { step = null }, {}, {}, {
        val t = task(newId()).copy(projectId = hub.store.now.projects.firstOrNull { it.id == hub.prefs.lastProject }?.id ?: Project.DEFAULT_ID, order = (hub.store.now.tasks.maxOfOrNull { it.order } ?: -1) + 1); hub.store.putTask(t, "New task"); nav.popBackStack(); nav.navigate("task/${t.id}")
    }, live.values.any { it.taskId == LONE }) { scope.launch { last = null; last = hub.execute(RunRequest(task(LONE), source = "One action")).steps.lastOrNull { it.stepId == s.id } } }
}
