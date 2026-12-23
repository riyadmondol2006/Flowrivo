package com.riyadm.flowrivo.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.formOf
import com.riyadm.flowrivo.system.Shortcuts
import com.riyadm.flowrivo.ui.widgets.*

/** Tasks on the running notification and behind Flowrivo's own icon. */
@Composable fun QuickAccessPage(hub: Hub, back: () -> Unit) {
    // Kept by position while the page is open, so choosing the second one first doesn't move it.
    val notice = remember { mutableStateListOf<String>().apply { addAll(slots(hub.prefs.notificationTasks, 3)) } }
    val icon = remember { mutableStateListOf<String>().apply { addAll(slots(hub.prefs.shortcutTasks, 4).map { hub.store.now.findTask(it)?.id.orEmpty() }) } }
    Page("Quick access", back) { p -> Wide(p) { Column(Modifier.verticalScroll(rememberScrollState()).padding(pad(16.dp, 0.dp, 16.dp, 40.dp))) {
        Heading("In the notification"); Slots("Up to three buttons under Flowrivo's own notification.", notice, listOf("First button", "Second button", "Third button")) { hub.prefs.notificationTasks = notice.filter { it.isNotBlank() }.joinToString(",") }
        Heading("Behind the app icon"); Slots("Hold Flowrivo's icon on the home screen to see these. The My tasks widget shows them too.", icon, listOf("First", "Second", "Third", "Fourth")) { hub.prefs.shortcutTasks = icon.filter { it.isNotBlank() }.joinToString(","); Shortcuts.sync(hub) }
    } } }
}
private fun slots(saved: String, n: Int) = saved.split(',').filter { it.isNotBlank() }.let { l -> List(n) { l.getOrElse(it) { "" } } }
@Composable private fun Slots(what: String, l: MutableList<String>, labels: List<String>, save: () -> Unit) = Column(Modifier.clip(blockShape(0, 1)).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp), Arrangement.spacedBy(16.dp)) {
    Text(what, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FieldForm(formOf { labels.forEachIndexed { i, t -> task("$i", t, false) } }.first, l.withIndex().associate { "${it.index}" to it.value }, emptyList(), vars = false) { k, v -> l[k.toInt()] = v; save() }
}
