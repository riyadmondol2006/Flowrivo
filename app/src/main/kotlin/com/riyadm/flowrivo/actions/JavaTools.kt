package com.riyadm.flowrivo.actions

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.shell.ShellResult
import com.riyadm.flowrivo.system.Access
import com.riyadm.flowrivo.system.Files
import com.riyadm.flowrivo.system.Flash
import com.riyadm.flowrivo.system.NoteListener
import kotlinx.coroutines.*
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.function.Consumer

/** Objects a Java step leaves behind for the next one. All-lowercase names last as long as the run, others until Flowrivo restarts. */
internal object JavaObjects {
    private val shared = ConcurrentHashMap<String, Any>()
    private val own = WeakHashMap<Run, MutableMap<String, Any>>()
    private fun of(name: String, r: Run): MutableMap<String, Any> = if (isGlobalName(name)) shared else synchronized(own) { own.getOrPut(r.top) { ConcurrentHashMap() } }
    fun get(name: String, r: Run): Any? = of(name, r)[name]
    fun put(name: String, value: Any?, r: Run) { of(name, r).let { if (value == null) it.remove(name) else it[name] = value } }
    fun local(r: Run): Map<String, Any> = synchronized(own) { own[r.top]?.toMap() }.orEmpty()
    fun global(): Map<String, Any> = shared.toMap()
    fun clear() = shared.clear()
}

/** What a shell command gave back. */
class JavaShellResult(private val r: ShellResult) { fun getExitCode() = r.code; fun getOutput(): List<String> = r.out.lines(); fun getError(): List<String> = r.err.lines().filter { it.isNotEmpty() }; fun isSuccess() = r.ok; override fun toString() = r.out }

/** The object called `tasker` in Java code. It has the methods that code written for Tasker expects, as far as they make sense here. */
@Suppress("unused") class JavaTools(private val s: StepScope) {
    private val hub = s.host as Hub

    fun getVariable(name: String): String? = s.vars.get(cleanName(name))
    fun setVariable(name: String, value: Any?) = when (value) { is Array<*> -> s.setList(name, value.map { it?.toString().orEmpty() }); is Collection<*> -> s.setList(name, value.map { it?.toString().orEmpty() }); else -> s.set(name, value) }
    fun setVariable(name: String, value: Any?, structured: Boolean) = setVariable(name, value)
    fun clearVariable(name: String) = s.set(name, null)
    fun getJavaVariable(name: String): Any? = JavaObjects.get(name, s.run)
    fun setJavaVariable(name: String, value: Any?) = JavaObjects.put(name, value, s.run)
    fun getLocalJavaVariables(): Map<String, Any> = JavaObjects.local(s.run)
    fun getGlobalJavaVariables(): Map<String, Any> = JavaObjects.global()
    fun getJavaVariables(): Map<String, Any> = JavaObjects.global() + JavaObjects.local(s.run)
    fun clearGlobalJavaVariables() = JavaObjects.clear()
    fun getTaskVariables(): Bundle = Bundle().apply { s.vars.locals.snapshot().forEach { (k, v) -> putString(k, v) } }

    fun callTask(name: String, variables: Map<String, Any?>?): Boolean = hub.runTask(name, variables.orEmpty().entries.associate { cleanName(it.key) to it.value?.toString().orEmpty() }, "Started by ${s.run.task.name}")
    fun callTask(name: String, variables: Map<String, Any?>?, priority: Int): Boolean = callTask(name, variables)
    fun sendCommand(command: String) { hub.signals.commands.tryEmit(command to "Java code") }
    fun setProfileEnabled(name: String, enabled: Boolean) = switch(name) { enabled }
    fun toggleProfileEnabled(name: String) = switch(name) { !it }
    private fun switch(name: String, to: (Boolean) -> Boolean) { val f = hub.store.now.findFlow(name) ?: throw StepFailure("There's no flow called \"$name\""); hub.store.edit(null) { w -> w.copy(flows = w.flows.map { if (it.id == f.id) it.copy(enabled = to(it.enabled)) else it }) } }

    fun log(message: Any?) = s.log(message.toString())
    fun log(message: Any?, file: String) = Files.resolve(file).let { f -> Files.check(hub.app, f); f.parentFile?.mkdirs(); f.appendText("${java.time.LocalDateTime.now().withNano(0)} $message\n") }
    fun log(message: Any?, file: String, level: String) = log("$level $message", file)
    fun log(message: Any?, file: String, level: String, tag: String) = log("$level $tag: $message", file)
    fun showToast(text: Any?) { Flash.show(hub, Flash.Spec(text.toString())) }
    fun showToast(text: Any?, title: Any?) = showToast("$title\n$text")
    fun logAndToast(text: Any?) { log(text); showToast(text) }

    fun toJson(any: Any?): String = org.json.JSONObject.wrap(any)?.toString() ?: "null"
    fun toJson(any: Any?, pretty: Boolean): String = when (val j = if (pretty) org.json.JSONObject.wrap(any) else null) { is org.json.JSONObject -> j.toString(2); is org.json.JSONArray -> j.toString(2); else -> toJson(any) }
    fun convertToRealFilePath(u: Uri): String? = if (u.scheme == "file") u.path else runCatching { hub.app.contentResolver.query(u, arrayOf("_data"), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull()

    private fun shell(run: suspend () -> ShellResult) = JavaShellResult(runBlocking { run() })
    fun runShell(c: String) = runShell(c, 20)
    fun runShell(c: String, seconds: Int) = shell { hub.shell.run(c, seconds * 1000L) }
    fun runShellTasker(c: String) = runShellTasker(c, 20)
    fun runShellTasker(c: String, seconds: Int) = shell { hub.shell.plain(c, seconds * 1000L) }
    fun runShellShizuku(c: String) = runShell(c, 20)
    fun runShellShizuku(c: String, seconds: Int) = runShell(c, seconds)
    fun runShellAdbWifi(c: String) = runShellAdbWifi(c, 20)
    fun runShellAdbWifi(c: String, seconds: Int) = shell { hub.shell.adb(c, seconds * 1000L) }
    fun runShellRoot(c: String) = runShellRoot(c, 20)
    fun runShellRoot(c: String, seconds: Int) = shell { hub.shell.root(c, seconds * 1000L) }
    fun isRootAvailable() = hub.shell.hasSu()
    fun isShizukuAvailable() = hub.shell.shizukuGranted()

    fun getAccessibilityService(): android.accessibilityservice.AccessibilityService = Access.need()
    fun getNotificationListener(): android.service.notification.NotificationListenerService = NoteListener.need()

    /** Runs [use] with an activity that has nothing on it. The code has to finish the activity when it's done. */
    fun doWithActivity(use: Consumer<Activity>) { CodeActivity.open(hub, use) }
    fun doWithActivity(use: Consumer<Activity>, recents: Boolean) = doWithActivity(use)
    /** The same, and waits until the activity has gone. */
    fun doWithActivityUntilGone(use: Consumer<Activity>): String = doWithActivityUntilGone(use, 0)
    fun doWithActivityUntilGone(use: Consumer<Activity>, ms: Long): String { val gone = CodeActivity.open(hub, use); return runBlocking { if (ms > 0) (withTimeoutOrNull(ms) { gone.await() } ?: "timeout") else gone.await() } }
}

/** An empty, see-through screen for Java code that needs an activity. */
class CodeActivity : ComponentActivity() {
    private val job get() = jobs[intent.getStringExtra("id")]
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); val j = job ?: return finish(); if (b != null) return
        try { j.use.accept(this) } catch (e: Throwable) { android.util.Log.e("Flowrivo", "Java code", e); j.gone.complete("error: ${e.cause?.message ?: e.message}"); finish() }
    }
    override fun onDestroy() { super.onDestroy(); if (isFinishing) intent.getStringExtra("id")?.let { jobs.remove(it)?.gone?.complete("finished") } }
    private class Job(val use: Consumer<Activity>) { val gone = CompletableDeferred<String>() }
    companion object {
        private val jobs = ConcurrentHashMap<String, Job>()
        fun open(hub: Hub, use: Consumer<Activity>): Deferred<String> {
            if (!com.riyadm.flowrivo.AppState.visible && !android.provider.Settings.canDrawOverlays(hub.app)) throw StepFailure("Android blocks opening screens from the background until you allow Flowrivo to display over other apps", Need.OVERLAY)
            val id = newId(); val j = Job(use); jobs[id] = j; hub.app.startActivity(Intent(hub.app, CodeActivity::class.java).putExtra("id", id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)); return j.gone
        }
    }
}
