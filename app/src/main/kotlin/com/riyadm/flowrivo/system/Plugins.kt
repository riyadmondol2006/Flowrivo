package com.riyadm.flowrivo.system

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Parcel
import androidx.core.content.ContextCompat
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.engine.Signal
import com.riyadm.flowrivo.engine.on
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONArray
import org.json.JSONObject

/**
 * Hosts plugins that follow the open Locale plug-in convention, which hundreds of Android apps support, with the published
 * extensions for variables, finishing later, timeouts and events. A field holds "package/activity|label|json".
 */
object Plugins {
    const val EDIT_SETTING = "com.twofortyfouram.locale.intent.action.EDIT_SETTING"; const val EDIT_CONDITION = "com.twofortyfouram.locale.intent.action.EDIT_CONDITION"; const val EDIT_EVENT = "net.dinglisch.android.tasker.ACTION_EDIT_EVENT"
    private const val FIRE = "com.twofortyfouram.locale.intent.action.FIRE_SETTING"; private const val QUERY = "com.twofortyfouram.locale.intent.action.QUERY_CONDITION"; private const val REQUEST = "com.twofortyfouram.locale.intent.action.REQUEST_QUERY"
    const val BUNDLE = "com.twofortyfouram.locale.intent.extra.BUNDLE"; const val BLURB = "com.twofortyfouram.locale.intent.extra.BLURB"; private const val ACTIVITY = "com.twofortyfouram.locale.intent.extra.ACTIVITY"
    // The extensions keep the names that plugins look for.
    private const val HOST = "net.dinglisch.android.tasker"; private const val X = "$HOST.extras."
    private const val VARS = "${X}VARIABLES"; private const val ABLE = "${X}HOST_CAPABILITIES"; private const val REPLACE = "${X}VARIABLE_REPLACE_KEYS"; private const val TIMEOUT = "${X}REQUESTED_TIMEOUT"; private const val HINTS = "${X}HINTS"
    private const val DONE = "${X}COMPLETION_INTENT"; private const val CODE = "${X}RESULT_CODE"; private const val PASS = "${X}PASS_THROUGH_DATA"; private const val AS_JSON = "$HOST.JSON_ENCODED_KEYS"; private const val GIVES = "$HOST.RELEVANT_VARIABLES"
    /** Variables both ways, replacing them, naming them, waiting until an action is done, details with an event, and JSON text. */
    private const val EVERYTHING = 2 or 4 or 8 or 16 or 32 or 64 or 128
    private const val FAILED = 2; private const val PENDING = 3; private const val UNKNOWN = 4; private const val OWN_ERRORS = 10
    private const val NO_LIMIT = 3_600_000

    /** [waits] is how long the plugin asked to be given, in milliseconds, or null when it didn't say. [gives] names the variables it sets. */
    data class Config(val activity: ComponentName, val blurb: String, val bundle: Bundle, val waits: Int? = null, val gives: List<String> = emptyList())

    fun list(c: Context, action: String): List<Triple<ComponentName, String, String>> = c.packageManager.queryIntentActivities(Intent(action), 0).map { Triple(ComponentName(it.activityInfo.packageName, it.activityInfo.name), it.loadLabel(c.packageManager).toString(), Apps.label(c, it.activityInfo.packageName)) }.sortedBy { it.third.lowercase() }

    // Settings

    /** Tells a plugin's own settings page what it can count on. */
    fun introduce(i: Intent) { i.putExtra(ABLE, EVERYTHING); if (i.getStringExtra("com.twofortyfouram.locale.intent.extra.BREADCRUMB") == null) i.putExtra("com.twofortyfouram.locale.intent.extra.BREADCRUMB", "Flowrivo") }
    /** What a settings page handed back, ready to keep. */
    @Suppress("DEPRECATION") fun saved(activity: ComponentName, result: Intent, b: Bundle): String =
        encode(Config(activity, result.getStringExtra(BLURB).orEmpty(), b, (result.extras?.get(TIMEOUT) ?: b.get(TIMEOUT)) as? Int, names(result.extras) + names(b)))
    /** Lines such as "%volume\nVolume\nHow loud it is". The first is the name. */
    private fun names(b: Bundle?) = b?.getStringArray(GIVES)?.map { cleanName(it.lineSequence().first()).removeSuffix("()") }?.filter { VAR_NAME.matches(it) }.orEmpty()

    fun encode(cfg: Config): String {
        val j = pack(cfg.bundle); cfg.waits?.let { j.put("w", it) }; if (cfg.gives.isNotEmpty()) j.put("g", JSONArray(cfg.gives.distinct()))
        return "${cfg.activity.flattenToString()}|${cfg.blurb.replace('|', ' ').replace('\n', ' ')}|$j"
    }
    @Suppress("DEPRECATION") private fun pack(b: Bundle): JSONObject {
        val v = JSONObject(); val t = JSONObject()
        b.keySet().forEach { k ->
            fun put(kind: String, x: Any) { v.put(k, x); t.put(k, kind) }
            when (val x = b.get(k)) {
                null -> Unit; is Int -> put("i", x); is Long -> put("l", x); is Boolean -> put("b", x); is String -> put("s", x); is Bundle -> put("n", pack(x))
                // JSON has no way to write these three.
                is Double -> if (x.isFinite()) put("d", x); is Float -> if (x.isFinite()) put("f", x.toDouble())
                is Array<*> -> if (x.all { it is String? }) put("a", JSONArray(x.map { it.orEmptyText() })) else parcel(k, x, b)?.let { put("p", it) }
                is ArrayList<*> -> if (x.all { it is String? }) put("L", JSONArray(x.map { it.orEmptyText() })) else parcel(k, x, b)?.let { put("p", it) }
                is IntArray -> put("I", JSONArray(x.toList()))
                else -> parcel(k, x, b)?.let { put("p", it) }
            }
        }
        return JSONObject().put("v", v).put("t", t)
    }
    private fun Any?.orEmptyText() = this as? String ?: ""
    /** Anything else goes in the way Android itself would write it down. */
    private fun parcel(k: String, x: Any, b: Bundle): String? { val p = Parcel.obtain(); return try { p.writeBundle(Bundle(b).apply { b.keySet().filter { it != k }.forEach { remove(it) } }); android.util.Base64.encodeToString(p.marshall(), 2) } catch (e: Exception) { android.util.Log.w("Flowrivo", "plugin value ${x.javaClass}", e); null } finally { p.recycle() } }

    /** [expand] gets each text and whether its variables have to be written as JSON. */
    fun decode(s: String, expand: ((String, Boolean) -> String)? = null): Config? {
        val p = s.split('|', limit = 3); if (p.size < 3) return null
        val j = JSONObject(p[2]); val b = unpack(j)
        if (expand != null) {
            // A plugin that lists the texts it wants variables in gets just those. The others would only get in the way of its own use of %.
            val only = b.getString(REPLACE)?.split(' ')?.filter { it.isNotEmpty() }?.toSet(); val json = b.getString(AS_JSON)?.split(' ')?.toSet().orEmpty()
            replace(b, only, json, expand)
        }
        val waits = if (j.has("w")) j.getInt("w") else if (b.containsKey(TIMEOUT)) b.getInt(TIMEOUT) else null
        return Config(ComponentName.unflattenFromString(p[0]) ?: return null, p[1], b, waits, j.optJSONArray("g")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: names(b))
    }
    private fun unpack(j: JSONObject): Bundle {
        val o = j.getJSONObject("v"); val t = j.getJSONObject("t"); val b = Bundle()
        fun texts(k: String) = o.getJSONArray(k).let { a -> (0 until a.length()).map { a.optString(it) } }
        o.keys().forEach { k -> when (t.optString(k)) {
            "i" -> b.putInt(k, o.getInt(k)); "l" -> b.putLong(k, o.getLong(k)); "b" -> b.putBoolean(k, o.getBoolean(k)); "d" -> b.putDouble(k, o.getDouble(k)); "f" -> b.putFloat(k, o.getDouble(k).toFloat())
            "a" -> b.putStringArray(k, texts(k).toTypedArray()); "L" -> b.putStringArrayList(k, ArrayList(texts(k))); "I" -> b.putIntArray(k, o.getJSONArray(k).let { a -> IntArray(a.length()) { a.getInt(it) } }); "n" -> b.putBundle(k, unpack(o.getJSONObject(k)))
            "p" -> { val x = android.util.Base64.decode(o.getString(k), 2); val pc = Parcel.obtain(); runCatching { pc.unmarshall(x, 0, x.size); pc.setDataPosition(0); pc.readBundle(Plugins::class.java.classLoader)?.let { b.putAll(it) } }; pc.recycle() }
            else -> b.putString(k, o.getString(k))
        } }
        return b
    }
    @Suppress("DEPRECATION") private fun replace(b: Bundle, only: Set<String>?, json: Set<String>, expand: (String, Boolean) -> String) {
        b.keySet().toList().forEach { k ->
            val x = b.get(k); if (x is Bundle) return@forEach replace(x, only, json, expand)
            if (k.startsWith("$HOST.") || k == BLURB || only != null && k !in only) return@forEach
            when (x) { is String -> b.putString(k, expand(x, k in json)); is Array<*> -> if (x.isArrayOf<String>()) b.putStringArray(k, Array(x.size) { expand(x[it].orEmptyText(), false) }); is ArrayList<*> -> if (x.all { it is String }) b.putStringArrayList(k, ArrayList(x.map { expand(it as String, false) })) }
        }
    }

    // Talking to them

    private fun receiver(c: Context, action: String, pkg: String) = c.packageManager.queryBroadcastReceivers(Intent(action).setPackage(pkg), 0).firstOrNull { it.activityInfo.exported }?.activityInfo?.let { ComponentName(it.packageName, it.name) } ?: throw StepFailure("${Apps.label(c, pkg)} isn't installed or no longer offers this plugin")
    /** Newer plugins do their work in a service. Starting it ourselves works even when Android won't let the plugin do so from the background. */
    private fun service(c: Context, pkg: String) = c.packageManager.queryIntentServices(Intent(FIRE).setPackage(pkg), 0).firstOrNull { it.serviceInfo.exported && it.serviceInfo.permission == null }?.serviceInfo

    private suspend fun ask(c: Context, i: Intent, timeoutMs: Long): Pair<Int, Bundle> = withTimeoutOrNull(timeoutMs) { suspendCancellableCoroutine { k -> c.sendOrderedBroadcast(i, null, object : BroadcastReceiver() { override fun onReceive(x: Context, r: Intent) { if (k.isActive) k.resumeWith(Result.success(resultCode to (getResultExtras(true) ?: Bundle()))) } }, Handler(Looper.getMainLooper()), 18, null, null) } } ?: throw StepFailure("The plugin didn't answer in time")
    private fun intent(action: String, to: ComponentName, cfg: Config) = Intent(action).setComponent(to).putExtra(BUNDLE, cfg.bundle).putExtra(BLURB, cfg.blurb).putExtra(ABLE, EVERYTHING).addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)

    /** Runs a plugin action, waits for the ones that finish later, and sets any variables it handed back. */
    suspend fun fire(s: StepScope, config: String, timeoutMs: Long) {
        val c = (s.host as Hub).app
        val cfg = decode(config) { t, json -> if (json) s.expandWith(t) { JSONObject.quote(it).run { substring(1, length - 1) } } else s.expand(t) } ?: throw StepFailure("Set up the plugin first")
        val pkg = cfg.activity.packageName; val asked = cfg.waits ?: 0; val limit = if (asked >= NO_LIMIT) Long.MAX_VALUE else maxOf(timeoutMs, asked.toLong())
        // Registered for this one call under a name nobody can guess, so another app can't answer in its place.
        val name = "com.riyadm.flowrivo.PLUGIN.${newId()}${newId()}"; val end = CompletableDeferred<Pair<Int, Bundle?>>()
        val r = object : BroadcastReceiver() { override fun onReceive(x: Context, i: Intent) { runCatching { i.getIntExtra(CODE, -1) to i.getBundleExtra(VARS) }.onSuccess { end.complete(it) } } }
        ContextCompat.registerReceiver(c, r, IntentFilter(name), ContextCompat.RECEIVER_EXPORTED)
        try {
            fun fill(i: Intent) = i.putExtra(DONE, Intent(name).setPackage(c.packageName).toUri(Intent.URI_INTENT_SCHEME)).putExtra(HINTS, Bundle().apply { putInt(".hints.TIMEOUT", limit.coerceAtMost(NO_LIMIT.toLong()).toInt()) })
            val sv = service(c, pkg); val started = sv != null && runCatching { val i = fill(intent(FIRE, ComponentName(sv.packageName, sv.name), cfg)); if (sv.applicationInfo.targetSdkVersion >= 26) c.startForegroundService(i) else c.startService(i) }.getOrNull() != null
            var (code, extras) = if (started) PENDING to null else ask(c, fill(intent(FIRE, receiver(c, FIRE, pkg), cfg)), limit.coerceAtMost(120_000)).let { it.first to it.second.getBundle(VARS) }
            // One that asks for no time at all isn't waited for.
            if (code == PENDING && cfg.waits != 0) withTimeoutOrNull(limit) { end.await() }.let { x -> if (x == null) throw StepFailure("${Apps.label(c, pkg)} didn't finish in ${limit / 1000} seconds. Allow it more time in this step"); code = x.first; extras = x.second }
            val v = values(extras)
            v.forEach { (k, x) -> if (x is List<*>) s.setList(k, x.map { it.toString() }) else s.set(k, x) }
            if (code == FAILED || code >= OWN_ERRORS && code != 18) throw StepFailure(v["errmsg"]?.toString()?.ifBlank { null } ?: "${Apps.label(c, pkg)} reported an error", code = code)
            if (code == UNKNOWN) s.log("${Apps.label(c, pkg)} didn't say whether it worked")
        } finally { runCatching { c.unregisterReceiver(r) } }
    }
    /** Names and values, with lists kept as lists. */
    @Suppress("DEPRECATION") private fun values(b: Bundle?): Map<String, Any> = runCatching { b?.keySet().orEmpty().associate { k -> cleanName(k).removeSuffix("()") to when (val x = b!!.get(k)) { is Array<*> -> x.map { it?.toString().orEmpty() }; is List<*> -> x.map { it?.toString().orEmpty() }; else -> x?.toString().orEmpty() } }.filterKeys { VAR_NAME.matches(it) } }.getOrDefault(emptyMap())

    private suspend fun query(c: Context, cfg: Config, details: Bundle? = null): Pair<Boolean?, Map<String, String>> {
        val i = intent(QUERY, receiver(c, QUERY, cfg.activity.packageName), cfg); if (details != null) i.putExtra(PASS, details)
        val (code, ex) = ask(c, i, 10_000)
        val flat = LinkedHashMap<String, String>(); values(ex.getBundle(VARS)).forEach { (k, x) -> if (x is List<*>) x.forEachIndexed { n, y -> flat["$k${n + 1}"] = y.toString() } else flat[k] = x.toString() }
        return when (code) { 16 -> true; 17 -> false; else -> null } to flat
    }
    private fun requests(c: Context, cfg: Config) = c.broadcasts(REQUEST).filter { i -> runCatching { i.getStringExtra(ACTIVITY) == cfg.activity.className }.getOrDefault(false) }
    /** Variables in a trigger's settings are read when it starts, and it starts again when one of them changes. */
    private fun setUp(hub: Hub, config: String): Config { val x = Expander(ScopedVars(MemoryVarStore(), hub.globals, hub.builtins::get)); return decode(config) { t, _ -> x.expand(t) } ?: throw StepFailure("Set up the plugin first") }

    fun watchState(hub: Hub, config: String): Flow<Signal> = flow {
        val cfg = setUp(hub, config); var last = false; receiver(hub.app, QUERY, cfg.activity.packageName)
        merge<Intent?>(flowOf(null), requests(hub.app, cfg), flow { while (true) { delay(300_000); emit(null) } }).collect { i -> val (s, v) = query(hub.app, cfg, i?.let(::passed)); if (s != null) last = s; emit(on(last, v)) }
    }.distinctUntilChanged()
    /** The plugin says something happened and hands over the details. They go back with the question whether it's the right event. */
    fun watchEvent(hub: Hub, config: String): Flow<Signal> = flow { val cfg = setUp(hub, config); receiver(hub.app, QUERY, cfg.activity.packageName); requests(hub.app, cfg).buffer(64).collect { i -> val (s, v) = query(hub.app, cfg, passed(i)); if (s == true) emit(Signal.Event(v)) } }
    private fun passed(i: Intent): Bundle? = runCatching { i.getBundleExtra(PASS) }.getOrNull()
}
