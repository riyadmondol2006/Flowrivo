package com.riyadm.flowrivo.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.unit.dp
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.ui.FlowrivoTheme
import com.riyadm.flowrivo.ui.IconArt
import com.riyadm.flowrivo.ui.widgets.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Lets launchers, gesture apps and button mappers offer Flowrivo's tasks: they ask for a shortcut, the user picks a task,
 * and the app keeps an icon that runs it. Only the user can choose, so this needs no switch in Settings.
 */
class PickTaskActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); setResult(RESULT_CANCELED); enableEdgeToEdge(); val hub = Hub.get; val l = hub.store.now.tasks.filter { it.name.isNotBlank() }.sortedBy { it.name.lowercase() }
        setContent { FlowrivoTheme(hub.prefs) { Page("Choose a task", { finish() }) { p -> Wide(p) {
            if (l.isEmpty()) Empty(IconArt.vector("bolt"), "No tasks yet", "Make a task in Flowrivo first, then come back.")
            else LazyColumn(contentPadding = pad(16.dp)) { items(l.size) { i -> ItemRow(i, l.size, l[i].name, "", IconArt.vector(l[i].icon), { setResult(RESULT_OK, Shortcuts.forLauncher(hub, l[i])); finish() }) } }
        } } } }
    }
}

/**
 * Other apps, and `adb shell am broadcast` from a computer. Everything here waits for "Allow other apps" in Settings.
 *
 * `-a com.riyadm.flowrivo.RUN_TASK --es task "Name" --es par1 hello` runs a task. A sender that listens for the answer, as
 * `am broadcast` does, gets 1 and the returned value when it's done, 2 and the reason when it failed, or 3 when it's still going.
 */
class ExternalReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val hub = Hub.orNull ?: return; if (!hub.prefs.allowExternal) { if (isOrderedBroadcast) setResult(2, "Turn on \"Allow other apps\" in Flowrivo's settings first", null); return }
        when (i.action) {
            "com.riyadm.flowrivo.RUN_TASK" -> {
                val (task, inputs) = read(i) ?: return; val t = hub.store.now.findTask(task)
                if (t == null) { if (isOrderedBroadcast) setResult(2, "There's no task called \"$task\"", null); return }
                val r = RunRequest(t, inputs, "Another app"); if (!isOrderedBroadcast) { hub.launch(r); return }
                val answer = goAsync(); val run = hub.scope.launch { hub.execute(r.copy()).also { done -> runCatching { answer.setResult(if (done.status == RunStatus.DONE) 1 else 2, done.result ?: done.message, null) } } }
                // Android gives a receiver ten seconds. A longer task carries on by itself.
                hub.scope.launch { if (withTimeoutOrNull(8_000) { run.join() } == null) runCatching { answer.setResult(3, "Still running", null) }; runCatching { answer.finish() } }
            }
            "com.riyadm.flowrivo.COMMAND" -> text(i, "command")?.let { hub.signals.commands.tryEmit(it to "Another app") }
            "com.riyadm.flowrivo.TRIGGER" -> hub.signals.extra.tryEmit(mapOf("type" to "trigger", "extra_id" to text(i, "id").orEmpty()))
        }
    }
    /** Reading extras can throw when they hold a class we don't have, and that would bring the whole app down. */
    private fun text(i: Intent, key: String) = runCatching { i.getStringExtra(key) }.getOrNull()
    @Suppress("DEPRECATION") private fun read(i: Intent): Pair<String, Map<String, String>>? = runCatching {
        val m = LinkedHashMap<String, String>()
        i.extras?.keySet().orEmpty().filter { it != "task" && VAR_NAME.matches(it) && !isGlobalName(it) }.forEach { k -> when (val v = i.extras?.get(k)) { null -> Unit; is Array<*> -> v.forEachIndexed { n, x -> m["$k${n + 1}"] = x?.toString().orEmpty() }; is List<*> -> v.forEachIndexed { n, x -> m["$k${n + 1}"] = x?.toString().orEmpty() }; is String, is Number, is Boolean -> m[k] = v.toString() } }
        i.getStringExtra("task").orEmpty() to m
    }.getOrNull()
}
