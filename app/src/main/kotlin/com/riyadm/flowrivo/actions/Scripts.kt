package com.riyadm.flowrivo.actions

import android.annotation.SuppressLint
import android.content.Intent
import android.provider.Settings
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.system.*
import com.riyadm.flowrivo.screens.LiveScreen
import com.riyadm.flowrivo.system.Files
import com.riyadm.flowrivo.system.Flash
import com.riyadm.flowrivo.ui.prompt.Answer
import com.riyadm.flowrivo.ui.prompt.Prompt
import com.riyadm.flowrivo.ui.prompt.Prompts
import kotlinx.coroutines.*
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * Everything [ScriptLibrary] calls on the Kotlin side. Its methods run on the web view's own thread, so they may wait.
 * Overriding one loses its mark, and then scripts can't see it, so it needs `@JavascriptInterface` again.
 */
abstract class ScriptBridge(protected val hub: Hub, private val who: String) {
    protected abstract val vars: VarStore
    protected abstract suspend fun step(id: String, args: Map<String, String>): Pair<RunTrace, Map<String, String>>
    protected open val allowed: Boolean get() = true
    private inline fun <T> gate(no: T, f: () -> T): T = if (allowed) f() else no

    /** Scripts ask for `AIR` and `air` alike, and for a few built-in variables by the names they used to have. */
    @JavascriptInterface fun global(n: String): String? = gate(null) { val k = cleanName(n); vars.get(k) ?: vars.get(k.uppercase()) ?: TaskerCodes.globals[k.uppercase()]?.let { vars.get(it) } }
    @JavascriptInterface open fun local(n: String): String? = gate(null) { vars.get(cleanName(n)) }
    @JavascriptInterface open fun setGlobal(n: String, v: String?) { if (allowed && VAR_NAME.matches(cleanName(n))) vars.set(cleanName(n), v) }
    @JavascriptInterface open fun setLocal(n: String, v: String?) { setGlobal(n, v) }
    @JavascriptInterface open fun setList(n: String, json: String) { if (allowed) vars.setArray(cleanName(n), list(json)) }
    @JavascriptInterface fun flash(t: String) { if (allowed) Flash.show(hub, Flash.Spec(t)) }
    @JavascriptInterface open fun log(t: String) {}
    @JavascriptInterface open fun exit() {}
    /** Ends the task the script belongs to, once the script is through. */
    @JavascriptInterface open fun stop(error: Boolean) {}
    @JavascriptInterface fun runTask(n: String, a: String?, b: String?): Boolean = gate(false) { hub.runTask(n, buildMap { a?.let { put("par1", it) }; b?.let { put("par2", it) } }, who) }
    @JavascriptInterface fun readFile(p: String): String? = gate(null) { runCatching { Files.resolve(p).also { Files.check(hub.app, it) }.readText() }.onFailure { log(it.message.orEmpty()) }.getOrNull() }
    @JavascriptInterface fun writeFile(p: String, t: String, add: Boolean): Boolean = gate(false) { runCatching { Files.resolve(p).also { Files.check(hub.app, it); it.parentFile?.mkdirs(); if (add) it.appendText(t) else it.writeText(t) } }.onFailure { log(it.message.orEmpty()) }.isSuccess }
    @JavascriptInterface fun shell(c: String, root: Boolean, t: Int): String? = gate(null) { runCatching { runBlocking { if (root) hub.shell.root(c, t * 1000L) else hub.shell.plain(c, t * 1000L) } }.getOrNull()?.takeIf { it.ok || it.out.isNotEmpty() }?.out }
    @JavascriptInterface fun pause(ms: Int) { Thread.sleep(ms.coerceIn(0, 600_000).toLong()) }
    @JavascriptInterface fun active(n: String): Boolean = gate(false) { hub.store.now.findFlow(n)?.let { hub.engine.status.value[it.id]?.active } == true }
    @JavascriptInterface fun running(n: String): Boolean = gate(false) { hub.store.now.findTask(n)?.let { hub.runner.isRunning(it.id) } == true }
    @JavascriptInterface fun settings(p: String): Boolean = gate(false) { runCatching { hub.app.startActivity(Intent(PAGES[p] ?: Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess }
    @JavascriptInterface fun action(id: String, args: String): String = gate("{\"ok\":false,\"error\":\"This page may not run actions\",\"vars\":{}}") {
        val (ok, error, out) = try { runBlocking { step(id, JSONObject(args.ifBlank { "{}" }).let { o -> o.keys().asSequence().associateWith { k -> o.get(k).toString() } }) }.let { (t, v) -> Triple(t.status == RunStatus.DONE, t.message, v) } } catch (e: Exception) { Triple(false, e.message ?: "It was stopped", emptyMap()) }
        JSONObject().put("ok", ok).put("error", error).put("vars", JSONObject(out)).toString()
    }
    /** An action as a task of its own. What isn't one of its fields becomes a variable it can read, as `convert` needs. */
    protected fun single(id: String, args: Map<String, String>): Pair<TaskDef, Map<String, String>> {
        val spec = hub.actions.find(id)?.spec; val (known, extra) = args.entries.partition { spec == null || spec.field(it.key) != null }
        return TaskDef(name = spec?.title ?: id, steps = listOf(Step(type = id, args = known.associate { it.key to it.value }))) to extra.associate { it.key to it.value }
    }
    protected fun list(json: String) = JSONArray(json).let { a -> (0 until a.length()).map { a.optString(it) } }

    private companion object {
        val PAGES = mapOf("all" to Settings.ACTION_SETTINGS, "accessibility" to Settings.ACTION_ACCESSIBILITY_SETTINGS, "addacount" to Settings.ACTION_ADD_ACCOUNT, "airplanemode" to Settings.ACTION_AIRPLANE_MODE_SETTINGS, "apn" to Settings.ACTION_APN_SETTINGS, "app" to Settings.ACTION_APPLICATION_SETTINGS, "appmanage" to Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS, "batteryinfo" to Intent.ACTION_POWER_USAGE_SUMMARY, "powerusage" to Intent.ACTION_POWER_USAGE_SUMMARY,
            "bluetooth" to Settings.ACTION_BLUETOOTH_SETTINGS, "date" to Settings.ACTION_DATE_SETTINGS, "deviceinfo" to Settings.ACTION_DEVICE_INFO_SETTINGS, "dictionary" to Settings.ACTION_USER_DICTIONARY_SETTINGS, "display" to Settings.ACTION_DISPLAY_SETTINGS, "inputmethod" to Settings.ACTION_INPUT_METHOD_SETTINGS, "internalstorage" to Settings.ACTION_INTERNAL_STORAGE_SETTINGS, "locale" to Settings.ACTION_LOCALE_SETTINGS, "location" to Settings.ACTION_LOCATION_SOURCE_SETTINGS,
            "memorycard" to Settings.ACTION_MEMORY_CARD_SETTINGS, "networkoperator" to Settings.ACTION_NETWORK_OPERATOR_SETTINGS, "privacy" to Settings.ACTION_PRIVACY_SETTINGS, "search" to Settings.ACTION_SEARCH_SETTINGS, "security" to Settings.ACTION_SECURITY_SETTINGS, "mobiledata" to Settings.ACTION_DATA_ROAMING_SETTINGS, "sound" to Settings.ACTION_SOUND_SETTINGS, "sync" to Settings.ACTION_SYNC_SETTINGS, "wifi" to Settings.ACTION_WIFI_SETTINGS, "wifiip" to Settings.ACTION_WIFI_IP_SETTINGS, "wireless" to Settings.ACTION_WIRELESS_SETTINGS)
    }
}

/** For HTML on a screen that the user trusts to run actions. [open] turns false once a link leads somewhere else. */
class ScreenBridge(hub: Hub, private val screen: LiveScreen, private val open: () -> Boolean) : ScriptBridge(hub, "Screen ${screen.def.name}") {
    override val allowed get() = open()
    override val vars: VarStore = screen.store
    override suspend fun step(id: String, args: Map<String, String>): Pair<RunTrace, Map<String, String>> {
        val (t, extra) = single(id, args); var out = emptyMap<String, String>()
        val r = hub.runner.run(RunRequest(t.copy(collision = Collision.PARALLEL), screen.locals.toMap() + extra, "Screen ${screen.def.name}", leaves = { out = it })); return r to out
    }
}

object Scripts {
    private const val HOME = "https://script.flowrivo.local/"
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Lets a page's `alert`, `confirm` and `prompt` show our own dialogs. A web view without a window would drop them. */
    fun dialogs(hub: Hub, complain: (String) -> Unit = {}) = object : WebChromeClient() {
        override fun onConsoleMessage(m: ConsoleMessage): Boolean { if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) complain(m.message()); return true }
        private fun ask(p: Prompt, done: (Answer?) -> Unit): Boolean { main.launch { done(runCatching { Prompts.ask(hub, p, 0) { m, n -> throw StepFailure(m, n) } }.getOrNull()) }; return true }
        override fun onJsAlert(v: WebView?, u: String?, m: String?, r: JsResult) = ask(Prompt.Message("", m.orEmpty(), listOf("OK"), false, "")) { r.confirm() }
        override fun onJsConfirm(v: WebView?, u: String?, m: String?, r: JsResult) = ask(Prompt.Message("", m.orEmpty(), listOf("OK", "Cancel"), false, "")) { a -> if (a != null && !a.cancelled && a.button == "OK") r.confirm() else r.cancel() }
        override fun onJsPrompt(v: WebView?, u: String?, m: String?, d: String?, r: JsPromptResult) = ask(Prompt.Input(m.orEmpty(), "", d.orEmpty(), "text", false)) { a -> if (a != null && !a.cancelled) r.confirm(a.text) else r.cancel() }
    }

    /** Runs a script inside a task. Its variables are the task's, both ways. */
    @SuppressLint("SetJavaScriptEnabled")
    suspend fun run(s: StepScope, code: String, libs: String, autoExit: Boolean, sec: Int) {
        val hub = s.host as Hub; val done = CompletableDeferred<Unit>()
        var stop: Boolean? = null
        // Written back when the script has ended, so a script that's stopped halfway leaves nothing half done.
        val single = java.util.Collections.synchronizedMap(LinkedHashMap<String, String?>()); val many = java.util.Collections.synchronizedMap(LinkedHashMap<String, List<String>>()); val logs = java.util.Collections.synchronizedList(ArrayList<String>())
        val bridge = object : ScriptBridge(hub, "Script in ${s.run.task.name}") {
            override val vars: VarStore = s.vars
            @JavascriptInterface override fun local(n: String): String? { val k = cleanName(n); return if (single.containsKey(k)) single[k] else s.vars.get(k) }
            @JavascriptInterface override fun setGlobal(n: String, v: String?) { val k = cleanName(n); if (!VAR_NAME.matches(k)) return log("\"$n\" isn't a valid variable name"); if (isGlobalName(k)) s.set(k, v) else single[k] = v }
            @JavascriptInterface override fun setList(n: String, json: String) { many[cleanName(n)] = list(json) }
            @JavascriptInterface override fun log(t: String) { logs += t }
            @JavascriptInterface override fun exit() { done.complete(Unit) }
            @JavascriptInterface override fun stop(error: Boolean) { stop = error }
            override suspend fun step(id: String, args: Map<String, String>): Pair<RunTrace, Map<String, String>> { val (t, extra) = single(id, args); val (r, l) = s.run.runner.runChild(s.run, RunRequest(t, extra, "Script in ${s.run.task.name}"), s.vars.locals.snapshot()); return r to l.snapshot() }
        }
        val pre = StringBuilder()
        for (u in libs.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { if (it.startsWith("http://", true)) "https://" + it.drop(7) else it })
            pre.append(if (u.startsWith("http")) with(Http) { client(20, false, true, false).newCall(Request.Builder().url(u).build()).await().use { r -> if (!r.isSuccessful) s.fail("The library $u couldn't be loaded (${r.code})"); withContext(Dispatchers.IO) { r.body.string() } } } else withContext(Dispatchers.IO) { Files.open(hub.app, u).use { String(it.readBytes()) } }).append("\n;\n")
        val all = s.vars.locals; val lists = all.names().filter { it.endsWith("()") }.associate { n -> n.dropLast(2).let { it to all.array(it).values.toList() } }
        // %room2 is an item of the list %room to us, but a script may well call it room2.
        val words = Regex("[A-Za-z][A-Za-z0-9_]*\\d").findAll(code).map { it.value }.toSet()
        val values = all.names().filter { !it.endsWith("()") }.associateWith { all.get(it).orEmpty() } + words.mapNotNull { w -> all.get(w)?.let { w to it } }
        val body = ScriptLibrary.wrap(code, pre.toString(), values, lists, JSONObject::quote)
        val err = CompletableDeferred<String?>(); var complaint = ""
        withContext(Dispatchers.Main) { val w = WebView(hub.app); try {
            w.settings.javaScriptEnabled = true; w.settings.allowFileAccess = false; w.settings.allowContentAccess = false; w.addJavascriptInterface(bridge, "__f"); w.webChromeClient = dialogs(hub) { complaint = it }
            val loaded = CompletableDeferred<Unit>(); w.webViewClient = object : CalmWebClient({ err.complete("Android stopped the page that runs scripts. This one may need too much memory, or another script never ended. Try it again"); loaded.complete(Unit); done.complete(Unit) }) { override fun onPageFinished(v: WebView?, u: String?) { loaded.complete(Unit) } }; w.loadDataWithBaseURL(HOME, "<html></html>", "text/html", "utf-8", null); loaded.await()
            w.evaluateJavascript(body) { r ->
                fun text(x: String) = runCatching { JSONArray("[$x]").getString(0) }.getOrDefault(x)
                when {
                    r == "\"ok\"" -> err.complete(null)
                    r != null && r != "null" -> err.complete(text(r))
                    complaint.isNotBlank() -> err.complete(complaint)
                    // No answer at all means the page couldn't even read the script, so ask it why.
                    else -> w.evaluateJavascript("(function(){try{new Function(${JSONObject.quote("$pre$code").replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")});return ''}catch(e){return String(e)}})()") { x -> err.complete(text(x.orEmpty()).takeIf { it.isNotBlank() && it != "null" } ?: "It can't be read. Look for a missing bracket or quote") }
                }
            }
            withTimeoutOrNull(sec * 1000L) { val e = err.await(); if (e == null && !autoExit) done.await() } ?: run {
                // A script that never ends would keep the page process busy, and every later script waits in line behind it.
                if (!err.isCompleted && android.os.Build.VERSION.SDK_INT >= 29) w.webViewRenderProcess?.terminate()
                s.fail("The script ran longer than $sec seconds")
            }
        } finally { w.stopLoading(); w.destroy() } }
        single.toMap().forEach { (k, v) -> s.set(k, v) }; many.toMap().forEach { (k, v) -> s.setList(k, v) }; logs.toList().forEach { s.log(it) }; err.await()?.let { s.fail("Script error: ${it.lines().first()}") }
        if (stop == true) s.fail("The script stopped the task") else if (stop == false) { hub.runner.stop(s.run.id); currentCoroutineContext().ensureActive() }
    }
}
