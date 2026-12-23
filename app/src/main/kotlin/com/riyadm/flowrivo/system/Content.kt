package com.riyadm.flowrivo.system

import android.content.*
import android.net.Uri
import android.os.*
import android.provider.CalendarContract
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.riyadm.flowrivo.*
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.engine.Signal
import com.riyadm.flowrivo.engine.on
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File

object Files {
    val home: File get() = Environment.getExternalStorageDirectory()
    /** Relative paths start in shared storage, `~` is Flowrivo's own folder. */
    fun resolve(path: String): File = path.trim().removePrefix("file://").let { p -> when { p.startsWith("~") -> File(Hub.get.app.getExternalFilesDir(null) ?: Hub.get.app.filesDir, p.drop(1).trimStart('/')); p.startsWith("/") -> File(p); else -> File(home, p) } }
    fun canAll(c: Context) = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager() else c.has(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
    fun own(c: Context, f: File) = listOfNotNull(c.filesDir, c.cacheDir, c.getExternalFilesDir(null), c.externalCacheDir).any { f.canonicalFile.startsWith(it.canonicalFile) }
    /** Fails with a useful reason rather than letting java.io say "Permission denied". */
    fun check(c: Context, f: File) { if (!own(c, f) && !canAll(c)) throw StepFailure("Flowrivo can only reach its own folder until you allow all files access", Need.ALL_FILES) }
    fun mime(f: File) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "application/octet-stream"
    fun uri(c: Context, f: File): Uri = try { FileProvider.getUriForFile(c, "${c.packageName}.files", f) } catch (e: IllegalArgumentException) { throw StepFailure("${f.name} is in Flowrivo's private storage. Copy it to a shared folder first") }
    /** The path behind a link from Android's file picker. Downloads, Images, Videos and Audio hand out numbers from the media index, the rest say where the file is. */
    fun path(c: Context, u: Uri): String? = runCatching {
        val id = if (DocumentsContract.isTreeUri(u) && "document" !in u.pathSegments) DocumentsContract.getTreeDocumentId(u) else DocumentsContract.getDocumentId(u)
        indexed(u.authority, id)?.let { n -> c.contentResolver.query(MediaStore.Files.getContentUri("external", n), arrayOf("_data"), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } } ?: located(id, home.path)
    }.getOrNull()
    fun indexed(authority: String?, id: String): Long? = when (authority) { "com.android.providers.downloads.documents" -> Regex("ms[fd]:(\\d+)"); "com.android.providers.media.documents" -> Regex("(?:image|video|audio|document):(\\d+)"); else -> null }?.matchEntire(id)?.groupValues?.get(1)?.toLongOrNull()
    fun located(id: String, home: String): String? = when { id.startsWith("primary:") -> "$home/${id.drop(8)}".trimEnd('/'); id.startsWith("raw:") -> id.drop(4); Regex("^[0-9A-F]{4}-[0-9A-F]{4}:.*").matches(id) -> "/storage/" + id.replaceFirst(":", "/").trimEnd('/'); else -> null }
    fun open(c: Context, ref: String): java.io.InputStream = if (ref.startsWith("content:")) c.contentResolver.openInputStream(Uri.parse(ref)) ?: throw StepFailure("Couldn't open $ref") else resolve(ref).also { check(c, it); if (!it.isFile) throw StepFailure("${it.path} doesn't exist") }.inputStream()
    /** Saves something into the shared Pictures, Movies or Music folders without needing storage permission. */
    fun publish(c: Context, f: File, kind: String): Uri? {
        val (base, dir) = when (kind) { "image" -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_PICTURES; "video" -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MOVIES; else -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MUSIC }
        val v = ContentValues().apply { put("_display_name", f.name); put("mime_type", mime(f)); if (Build.VERSION.SDK_INT >= 29) put("relative_path", "$dir/Flowrivo") }
        val u = c.contentResolver.insert(base, v) ?: return null
        c.contentResolver.openOutputStream(u)?.use { o -> f.inputStream().use { it.copyTo(o) } }
        return u
    }
}

object Calendars {
    data class Item(val id: Long, val title: String, val place: String, val text: String, val start: Long, val end: Long, val allDay: Boolean, val free: Boolean, val calendar: String, val calendarId: Long) {
        fun vars() = mapOf("cal_title" to title, "cal_location" to place, "cal_description" to text, "cal_start" to "${start / 1000}", "cal_end" to "${end / 1000}", "cal_all_day" to "$allDay", "cal_calendar" to calendar, "cal_id" to "$id")
    }
    fun instances(c: Context, from: Long, to: Long): List<Item> {
        val u = CalendarContract.Instances.CONTENT_URI.buildUpon().appendPath("$from").appendPath("$to").build()
        return c.contentResolver.query(u, arrayOf("event_id", "title", "eventLocation", "description", "begin", "end", "allDay", "availability", "calendar_displayName", "calendar_id"), null, null, "begin")?.use { q ->
            generateSequence { if (q.moveToNext()) Item(q.getLong(0), q.getString(1).orEmpty(), q.getString(2).orEmpty(), q.getString(3).orEmpty(), q.getLong(4), q.getLong(5), q.getInt(6) == 1, q.getInt(7) == 1, q.getString(8).orEmpty(), q.getLong(9)) else null }.toList()
        }.orEmpty()
    }
    fun list(c: Context): List<Pair<Long, String>> = c.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, arrayOf("_id", "calendar_displayName", "account_name"), null, null, null)?.use { q -> generateSequence { if (q.moveToNext()) q.getLong(0) to "${q.getString(1)} (${q.getString(2)})" else null }.toList() }.orEmpty()
}
