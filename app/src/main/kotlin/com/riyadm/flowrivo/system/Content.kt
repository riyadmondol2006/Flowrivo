package com.riyadm.flowrivo.system

import android.content.*
import android.net.Uri
import android.os.*
import android.provider.CalendarContract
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

/**
 * Hosts plugins that follow the open Locale plug-in convention, which hundreds of Android apps support.
 * A field holds "package/activity|label|bundle json".
 */
object Plugins {
    const val EDIT_SETTING = "com.twofortyfouram.locale.intent.action.EDIT_SETTING"; const val EDIT_CONDITION = "com.twofortyfouram.locale.intent.action.EDIT_CONDITION"; const val EDIT_EVENT = "net.dinglisch.android.tasker.ACTION_EDIT_EVENT"
    private const val FIRE = "com.twofortyfouram.locale.intent.action.FIRE_SETTING"; private const val QUERY = "com.twofortyfouram.locale.intent.action.QUERY_CONDITION"; private const val REQUEST = "com.twofortyfouram.locale.intent.action.REQUEST_QUERY"
    const val BUNDLE = "com.twofortyfouram.locale.intent.extra.BUNDLE"; const val BLURB = "com.twofortyfouram.locale.intent.extra.BLURB"; private const val ACTIVITY = "com.twofortyfouram.locale.intent.extra.ACTIVITY"; private const val VARS = "net.dinglisch.android.tasker.extras.VARIABLES"
    data class Config(val activity: ComponentName, val blurb: String, val bundle: Bundle)

    fun list(c: Context, action: String): List<Triple<ComponentName, String, String>> = c.packageManager.queryIntentActivities(Intent(action), 0).map { Triple(ComponentName(it.activityInfo.packageName, it.activityInfo.name), it.loadLabel(c.packageManager).toString(), Apps.label(c, it.activityInfo.packageName)) }.sortedBy { it.third.lowercase() }

    fun encode(cfg: Config): String {
        val o = org.json.JSONObject(); val types = org.json.JSONObject()
        @Suppress("DEPRECATION") cfg.bundle.keySet().forEach { k -> when (val v = cfg.bundle.get(k)) { is Int -> { o.put(k, v); types.put(k, "i") }; is Long -> { o.put(k, v); types.put(k, "l") }; is Boolean -> { o.put(k, v); types.put(k, "b") }; is Double -> { o.put(k, v); types.put(k, "d") }; is Float -> { o.put(k, v.toDouble()); types.put(k, "f") }; is String -> { o.put(k, v); types.put(k, "s") }; is Array<*> -> { o.put(k, org.json.JSONArray(v.map { it.toString() })); types.put(k, "a") }; null -> Unit; else -> { val p = Parcel.obtain(); runCatching { p.writeBundle(Bundle().apply { putAll(cfg.bundle); cfg.bundle.keySet().filter { it != k }.forEach { remove(it) } }) }.onSuccess { o.put(k, android.util.Base64.encodeToString(p.marshall(), 2)); types.put(k, "p") }; p.recycle() } } }
        return "${cfg.activity.flattenToString()}|${cfg.blurb.replace('|', ' ').replace('\n', ' ')}|${org.json.JSONObject().put("v", o).put("t", types)}"
    }
    fun decode(s: String, expand: (String) -> String = { it }): Config? {
        val p = s.split('|', limit = 3); if (p.size < 3) return null
        val j = org.json.JSONObject(p[2]); val o = j.getJSONObject("v"); val t = j.getJSONObject("t"); val b = Bundle()
        o.keys().forEach { k -> when (t.optString(k)) { "i" -> b.putInt(k, o.getInt(k)); "l" -> b.putLong(k, o.getLong(k)); "b" -> b.putBoolean(k, o.getBoolean(k)); "d" -> b.putDouble(k, o.getDouble(k)); "f" -> b.putFloat(k, o.getDouble(k).toFloat()); "a" -> b.putStringArray(k, o.getJSONArray(k).let { a -> Array(a.length()) { a.getString(it) } }); "p" -> { val x = android.util.Base64.decode(o.getString(k), 2); val pc = Parcel.obtain(); runCatching { pc.unmarshall(x, 0, x.size); pc.setDataPosition(0); pc.readBundle(Plugins::class.java.classLoader)?.let { b.putAll(it) } }; pc.recycle() }; else -> b.putString(k, expand(o.getString(k))) } }
        return Config(ComponentName.unflattenFromString(p[0]) ?: return null, p[1], b)
    }
    private fun receiver(c: Context, action: String, pkg: String) = c.packageManager.queryBroadcastReceivers(Intent(action).setPackage(pkg), 0).firstOrNull()?.activityInfo?.let { ComponentName(it.packageName, it.name) } ?: throw StepFailure("${Apps.label(c, pkg)} isn't installed or no longer offers this plugin")

    private suspend fun ask(c: Context, i: Intent, timeoutMs: Long): Pair<Int, Bundle> = withTimeoutOrNull(timeoutMs) { suspendCancellableCoroutine { k -> c.sendOrderedBroadcast(i, null, object : BroadcastReceiver() { override fun onReceive(x: Context, r: Intent) { if (k.isActive) k.resumeWith(Result.success(resultCode to (getResultExtras(true) ?: Bundle()))) } }, Handler(Looper.getMainLooper()), 18, null, null) } } ?: throw StepFailure("The plugin didn't answer in time")

    /** Runs a plugin action. Returns any variables it handed back. */
    suspend fun fire(c: Context, config: String, timeoutMs: Long, expand: (String) -> String): Map<String, String> {
        val cfg = decode(config, expand) ?: throw StepFailure("Set up the plugin first")
        val (code, extras) = ask(c, Intent(FIRE).setComponent(receiver(c, FIRE, cfg.activity.packageName)).putExtra(BUNDLE, cfg.bundle).putExtra("net.dinglisch.android.tasker.extras.HINTS", Bundle()).addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES), timeoutMs)
        val v = extras.getBundle(VARS); val m = v?.keySet().orEmpty().associate { cleanName(it) to @Suppress("DEPRECATION") v?.get(it)?.toString().orEmpty() }
        if (code == 2) throw StepFailure(m["errmsg"] ?: "The plugin reported an error"); return m
    }
    private suspend fun query(c: Context, cfg: Config): Pair<Boolean?, Map<String, String>> { val (code, ex) = ask(c, Intent(QUERY).setComponent(receiver(c, QUERY, cfg.activity.packageName)).putExtra(BUNDLE, cfg.bundle).addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES), 10_000); val v = ex.getBundle(VARS); return when (code) { 16 -> true; 17 -> false; else -> null } to v?.keySet().orEmpty().associate { cleanName(it) to @Suppress("DEPRECATION") v?.get(it)?.toString().orEmpty() } }
    private fun requests(c: Context, cfg: Config) = c.broadcasts(REQUEST).filter { it.getStringExtra(ACTIVITY) == cfg.activity.className }
    fun watchState(hub: Hub, config: String): Flow<Signal> = flow { val cfg = decode(config) ?: throw StepFailure("Set up the plugin first"); var last = false; merge(flowOf(Unit), requests(hub.app, cfg).map { }, flow { while (true) { delay(300_000); emit(Unit) } }).collect { val (s, v) = query(hub.app, cfg); if (s != null) last = s; emit(on(last, v)) } }.distinctUntilChanged()
    fun watchEvent(hub: Hub, config: String): Flow<Signal> = flow { val cfg = decode(config) ?: throw StepFailure("Set up the plugin first"); requests(hub.app, cfg).collect { val (s, v) = query(hub.app, cfg); if (s == true) emit(Signal.Event(v)) } }
}
