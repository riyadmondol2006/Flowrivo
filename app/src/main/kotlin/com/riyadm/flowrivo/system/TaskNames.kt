package com.riyadm.flowrivo.system

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.Workspace

/**
 * The names of your tasks, for apps that let you pick one. It answers the same two questions, in the same columns, as the
 * original's public documentation describes, but at an address of its own: two apps can't share one, and Android would refuse to
 * install the second.
 *
 * `content://<our package>.tasks/tasks` lists `name` and `project_name`, only while "Allow other apps" is on.
 * `content://<our package>.tasks/prefs` says whether flows are running (`enabled`) and whether that switch is on (`ext_access`).
 */
class TaskNames : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor? {
        // Android puts providers up before the rest of the app, so the first question can come a moment early.
        var hub = Hub.orNull; var n = 0; while (hub == null && n++ < 50) { Thread.sleep(100); hub = Hub.orNull }
        val h = hub ?: return null; val open = h.prefs.allowExternal
        return when (uri.lastPathSegment) {
            "tasks" -> table(listOf("name", "project_name"), if (open) names(h.store.now) else emptyList(), projection)
            "prefs" -> table(listOf("enabled", "ext_access"), listOf(listOf("${h.prefs.engineOn}", "$open")), projection)
            else -> null
        }
    }
    override fun getType(uri: Uri) = "vnd.android.cursor.dir/vnd.com.riyadm.flowrivo.${uri.lastPathSegment ?: "tasks"}"
    override fun insert(uri: Uri, v: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0

    companion object {
        /** Sorted by name. Tasks in a locked project stay private. */
        fun names(w: Workspace): List<List<String>> { val by = w.projects.associateBy { it.id }; return w.tasks.filter { it.name.isNotBlank() && by[it.projectId]?.locked != true }.sortedBy { it.name.lowercase() }.map { listOf(it.name, by[it.projectId]?.name.orEmpty()) } }
        private fun table(columns: List<String>, rows: List<List<String>>, wanted: Array<String>?): Cursor {
            val show = wanted?.toList()?.filter { it in columns } ?: columns; val c = MatrixCursor(show.toTypedArray(), rows.size)
            rows.forEach { r -> c.addRow(show.map { r[columns.indexOf(it)] }) }; return c
        }
    }
}
