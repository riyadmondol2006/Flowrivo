package com.riyadm.flowrivo

import android.app.Application
import android.content.Context
import android.os.Build
import android.util.Log
import com.riyadm.flowrivo.actions.AllActions
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.data.*
import com.riyadm.flowrivo.engine.*
import com.riyadm.flowrivo.shell.Shell
import com.riyadm.flowrivo.system.*
import kotlinx.coroutines.*

/** One place that owns every long-lived object. Created once per process. */
class Hub(val app: Application) : TaskLookup {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Log.e("Flowrivo", "background", e) })
    val prefs = Prefs(app)
    val vault = Vault(app)
    val store = WorkspaceStore(app, scope)
    val globals = GlobalsStore(app, scope)
    val log = RunLog(app, prefs, scope)
    val shell = Shell(app, prefs, scope)
    val signals = Signals()
    val alarms = Alarms(app, this)
    val builtins = BuiltIns(app, this)
    val notices = Notices(app, this)
    private val runningNotes = RunningNotes(app, this)
    val screens by lazy { com.riyadm.flowrivo.screens.ScreenHost(app, this) }
    val backups by lazy { Backups(app, this) }
    val debugger = Debugger()
    val actions: ActionRegistry = AllActions.registry
    val triggers = TriggerRegistry

    val runner = TaskRunner(actions, { store.now }, globals, this, builtins::get, object : RunListener {
        override fun onStart(trace: RunTrace) { log.started(trace); runningNotes.started(trace) }
        override fun onStep(runId: Long, step: StepTrace) { log.step(runId, step) }
        override fun onEnd(trace: RunTrace) {
            runningNotes.ended(trace)
            log.ended(trace, keep = trace.flowId?.let { store.now.flow(it)?.logRuns } ?: true)
            if (trace.status == RunStatus.FAILED) builtins.last["LASTERR"] = trace.message
            // A flow that never uses HTTP response shouldn't leave the caller waiting. Another flow on the same request gets a moment to answer first.
            trace.inputs["http_id"]?.let { id -> scope.launch { delay(400); signals.pendingHttp[id]?.complete(com.riyadm.flowrivo.system.HttpReply(200, body = "OK")) } }
            if (trace.status == RunStatus.FAILED && prefs.notifyErrors && store.now.task(trace.taskId)?.quietErrors != true && !trace.dryRun && !AppState.visible) notices.taskFailed(trace)
        }
    })
    val engine = Engine(this)

    override fun workspace() = store.now
    override fun launchTask(request: RunRequest) { launch(request) }
    /** Short waits keep the phone awake; longer ones let it sleep and set an alarm. Whichever clock gets there first ends the wait. */
    override suspend fun sleep(ms: Long) {
        val end = android.os.SystemClock.elapsedRealtime() + ms
        while (true) {
            val left = end - android.os.SystemClock.elapsedRealtime()
            if (left <= 0) return
            if (left <= 60_000) { val w = awake("wait", left + 5_000); try { delay(left) } finally { runCatching { if (w.isHeld) w.release() } } }
            else { withTimeoutOrNull(left) { alarms.until("wait:${newId()}", System.currentTimeMillis() + left) }; awake("task", 30_000) }
        }
    }
    fun launch(request: RunRequest): Job = scope.launch { execute(request) }

    suspend fun execute(request: RunRequest): RunTrace {
        // Android lets the phone sleep as soon as the alarm or broadcast that got us here returns, so even a short task needs a moment held open.
        val wake = awake("task", if (request.task.keepAwake) 6 * 3_600_000L else 30_000L)
        try {
            if (request.debug) debugger.begin()
            return runner.run(request, if (request.debug) debugger else null)
        } finally { if (request.debug) debugger.end(); runCatching { if (wake.isHeld) wake.release() } }
    }
    fun awake(why: String, ms: Long): android.os.PowerManager.WakeLock = app.getSystemService(android.os.PowerManager::class.java).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "flowrivo:$why").apply { setReferenceCounted(false); acquire(ms) }
    /** Writes out anything still waiting to be saved. Android may end the process at any time once nothing of ours is on screen. */
    fun flush() { scope.launch(Dispatchers.IO) { store.flush(); globals.flush() } }
    fun runTask(ref: String, inputs: Map<String, String> = emptyMap(), source: String): Boolean {
        val t = store.now.findTask(ref) ?: return false
        launch(RunRequest(t, inputs, source)); return true
    }

    companion object {
        @Volatile private var instance: Hub? = null
        val get: Hub get() = instance ?: error("Hub used before Application.onCreate")
        val orNull: Hub? get() = instance
        fun create(app: Application) = Hub(app).also { instance = it }
    }
}

/** Which of our own windows is showing; background-start rules depend on it. */
object AppState { @Volatile var visible = false }

class FlowrivoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // The Shizuku and IME helper processes don't need the engine.
        if (Build.VERSION.SDK_INT >= 28 && getProcessName() != packageName) return
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e -> runCatching { SafeMode.recordCrash(this, e) }; previous?.uncaughtException(t, e) }
        val hub = Hub.create(this)
        com.riyadm.flowrivo.export.Exported.attach(hub) // Export hook: loads the project when this is an exported app
        SafeMode.check(hub)
        Ringer.restore(hub)
        // Android 8 makes this one for whichever thread asks first, and only the main one will do.
        getSystemService(android.content.ClipboardManager::class.java)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var started = 0
            override fun onActivityStarted(a: android.app.Activity) { if (started == 0) signals.visits.value++; AppState.visible = ++started > 0 }
            override fun onActivityStopped(a: android.app.Activity) { AppState.visible = --started > 0; if (!AppState.visible) hub.flush() }
            override fun onActivityCreated(a: android.app.Activity, b: android.os.Bundle?) {}
            override fun onActivityResumed(a: android.app.Activity) { signals.resumed(a) }
            override fun onActivityPaused(a: android.app.Activity) {}
            override fun onActivitySaveInstanceState(a: android.app.Activity, b: android.os.Bundle) {}
            override fun onActivityDestroyed(a: android.app.Activity) {}
            private val signals get() = Hub.get.signals
        })
        MonitorService.resume(hub)
        Timers.restore(hub)
        hub.backups.schedule(); Updates.follow(hub)
        SlotTile.follow(hub); Widgets.follow(hub); Widgets.followTimers(hub); Shortcuts.follow(hub); TagDoor.follow(hub)
    }
}

/** Three crashes in five minutes pauses every flow, so a bad automation can't lock someone out of their phone. */
object SafeMode {
    fun recordCrash(ctx: Context, e: Throwable) {
        val sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE); val now = System.currentTimeMillis()
        val times = sp.getString("crashTimes", "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }.filter { now - it < 300_000 } + now
        sp.edit().putString("crashTimes", times.joinToString(",")).putString("lastCrash", Log.getStackTraceString(e).take(6000)).apply { if (times.size >= 3) putLong("safeModeUntil", now + 600_000) }.commit()
    }
    fun check(hub: Hub) { if (active(hub)) hub.notices.safeMode() }
    fun active(hub: Hub) = hub.prefs.safeModeUntil > System.currentTimeMillis()
    fun leave(hub: Hub) { hub.prefs.safeModeUntil = 0; hub.prefs.crashTimes = ""; hub.notices.safeModeOver(); hub.engine.sync() }
}
