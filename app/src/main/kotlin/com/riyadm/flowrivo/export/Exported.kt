package com.riyadm.flowrivo.export

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.os.Bundle
import android.util.Log
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.screens.ScreenActivity
import com.riyadm.flowrivo.system.Needs
import com.riyadm.flowrivo.system.Pack
import com.riyadm.flowrivo.system.Widgets
import com.riyadm.flowrivo.ui.IconArt
import com.riyadm.flowrivo.ui.MainActivity
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/** Running as somebody's exported app: the project comes from the APK, and there is no editor. */
object Exported {
    /** Null in Flowrivo itself. */
    @Volatile var config: ExportConfig? = null; private set
    var problem: String? = null; private set
    val on get() = config != null

    /** Called once per process, before the engine starts, so flows never run from half-loaded data. */
    fun attach(hub: Hub) {
        val c = hub.app; fun asset(n: String) = c.assets.open("app/$n").use { String(it.readBytes()) }
        val text = try { asset("config.json") } catch (e: java.io.FileNotFoundException) { return }
        val sp = c.getSharedPreferences("exported", 0)
        try {
            val cfg = FlowrivoJson.decodeFromString(ExportConfig.serializer(), text); config = cfg
            if (sp.getString("made", null) != cfg.made) { seed(hub, cfg, FlowrivoJson.decodeFromString(Pack.serializer(), asset("project.json")), first = !sp.contains("made")); sp.edit().putString("made", cfg.made).commit() }
        } catch (e: Exception) { Log.e("Flowrivo", "exported project", e); if (config == null) config = ExportConfig(name = c.applicationInfo.loadLabel(c.packageManager).toString(), id = c.packageName); problem = "The project inside this app couldn't be read. Install it again" }
        config?.start?.takeIf { it.startsWith("screen:") }?.let { reopen(hub, it.substringAfter(':')) }
        // Ways in for other people and other apps stay shut, even if old settings say otherwise.
        hub.prefs.run { if (webUi) webUi = false; if (allowExternal) allowExternal = false; if (lockApp) lockApp = false; if (autoBackup) autoBackup = false }
    }

    /** Android may end the process while the app's page waits in recents. Nothing is left of the page then, so its place is taken by a fresh one. */
    private fun reopen(hub: Hub, id: String) = hub.app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(a: Activity, b: Bundle?) { if (a is ScreenActivity && b != null && a.intent.getStringExtra("id") == id && hub.screens.live(id) == null) a.packageManager.getLaunchIntentForPackage(a.packageName)?.let(a::startActivity) }
        override fun onActivityStarted(a: Activity) {}
        override fun onActivityResumed(a: Activity) {}
        override fun onActivityPaused(a: Activity) {}
        override fun onActivityStopped(a: Activity) {}
        override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
        override fun onActivityDestroyed(a: Activity) {}
    })

    private fun seed(hub: Hub, cfg: ExportConfig, p: Pack, first: Boolean) {
        val old = hub.store.now; hub.store.edit(null) { ExportPlan.merge(it.takeIf { !first }, p) }; hub.store.flush()
        // Values the app has gathered on this phone win over the ones it shipped with.
        p.variables.forEach { (k, v) -> if (hub.globals.get(k) == null) hub.globals.set(k, v) }; hub.globals.flush()
        hub.prefs.run {
            if (first) { hub.app.getSharedPreferences("settings", 0).edit().apply { cfg.settings.forEach { (k, v) -> val x = v.drop(2); when (v.take(2)) { "b:" -> putBoolean(k, x == "true"); "i:" -> x.toIntOrNull()?.let { putInt(k, it) }; "s:" -> putString(k, x) } } }.commit(); onboarded = true; notifyActiveFlows = false; engineOn = p.flows.isNotEmpty() }
            else if (old.flows.isEmpty() && p.flows.isNotEmpty()) engineOn = true
        }
        // A long press on the icon always leads to the settings, also when a tap goes straight to a task or screen.
        runCatching { ShortcutManagerCompat.pushDynamicShortcut(hub.app, ShortcutInfoCompat.Builder(hub.app, "app.settings").setShortLabel("Settings").setIcon(IconCompat.createWithBitmap(IconArt.tile(hub.app, "settings", 192))).setIntent(MainActivity.link(hub.app, "settings")).build()) }
    }

    val needs: Set<Need> get() = config?.needs.orEmpty().mapNotNull { n -> Need.entries.firstOrNull { it.name == n } }.toSet()
    /** Permissions the person can allow from here and hasn't yet. */
    fun missing(hub: Hub) = needs.filter { it !in ExportPlan.byHand && !Needs.ok(hub, it) }
    fun welcomed(hub: Hub) = hub.app.getSharedPreferences("exported", 0).getBoolean("welcomed", false)
    fun welcome(hub: Hub) = hub.app.getSharedPreferences("exported", 0).edit().putBoolean("welcomed", true).apply()
    /** Messages come from the shared engine and name Flowrivo. Here they mean this app. */
    fun own(text: String) = config?.let { text.replace(Regex("\\bFlowrivo\\b"), Regex.escapeReplacement(it.name)) } ?: text

    // --- the app's icon was tapped ---
    @Volatile private var running: Deferred<RunTrace>? = null
    /** Turning the phone rebuilds the page, which must not start the task a second time. */
    @Synchronized fun run(hub: Hub, t: TaskDef, inputs: Map<String, String> = emptyMap()): Deferred<RunTrace> = running?.takeIf { it.isActive } ?: hub.scope.async { hub.execute(RunRequest(t, inputs, "App icon")) }.also { running = it }
    val busy get() = running?.isActive == true

    /** Shows [id], or brings it back when it is already open so its contents survive. */
    suspend fun show(hub: Hub, id: String, vars: Map<String, String> = emptyMap()) {
        val d = hub.store.now.screens.firstOrNull { it.id == id } ?: throw StepFailure("This app's screen is missing. Install it again")
        if (hub.screens.live(d.id) != null) { val t = hub.app.getSystemService(ActivityManager::class.java).appTasks.firstOrNull { it.taskInfo?.baseActivity?.className.let { n -> n == ScreenActivity::class.java.name || n == com.riyadm.flowrivo.screens.PageActivity::class.java.name } }; if (t != null) { t.moveToFront(); return } }
        if (d.mode == ScreenMode.WIDGET) Widgets.update(hub, d, vars, true) else hub.screens.show(d, if (d.mode == ScreenMode.DREAM) ScreenMode.FULLSCREEN else d.mode, vars, "", "", "", "", false, true, null) { m, n -> throw StepFailure(m, n) }
    }
}
