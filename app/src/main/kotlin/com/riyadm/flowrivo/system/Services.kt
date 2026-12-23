package com.riyadm.flowrivo.system

import android.accessibilityservice.*
import android.app.*
import android.app.admin.DeviceAdminReceiver
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.*
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.media.session.MediaSessionManager
import android.net.VpnService
import android.os.*
import android.provider.Settings
import android.service.dreams.DreamService
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.telecom.Call
import android.telecom.CallScreeningService
import android.view.KeyEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.EditorInfo
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.riyadm.flowrivo.*
import com.riyadm.flowrivo.R
import com.riyadm.flowrivo.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/** Keeps the engine alive. A single special-use foreground service with one quiet notification. */
class MonitorService : Service() {
    override fun onBind(i: Intent?) = null
    private var job: Job? = null
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val hub = Hub.get
        try {
            ServiceCompat.startForeground(this, Notices.MONITOR_ID, hub.notices.monitor(), if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
        } catch (e: Exception) { android.util.Log.w("Flowrivo", "foreground refused", e); if (hub.prefs.engineOn) hub.engine.start(); stopSelf(); return START_NOT_STICKY }
        if (!hub.prefs.engineOn) { hub.engine.stop(); ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY }
        hub.engine.start(); boots(hub).edit().putInt("boot", bootCount(this)).apply()
        com.riyadm.flowrivo.net.WebUi.sync(hub)
        if (job == null) job = hub.scope.launch(Dispatchers.Main) { combine(hub.engine.status.map { s -> s.filterValues { it.active }.keys }.distinctUntilChanged(), hub.store.flow.map { w -> w.flows.count { it.enabled } }.distinctUntilChanged(), hub.prefs.version) { _, _, _ -> }.debounce(700).collect { getSystemService(NotificationManager::class.java).notify(Notices.MONITOR_ID, hub.notices.monitor()) } }
        return START_STICKY
    }
    override fun onTaskRemoved(i: Intent?) { if (Hub.get.prefs.engineOn) start(this) }
    override fun onDestroy() { job?.cancel(); super.onDestroy() }
    companion object {
        /** A foreground start gives us five seconds on Android 8, and a slow phone that's still drawing our first page misses that. A plain start has no deadline. */
        private fun plain(c: Context) = (Build.VERSION.SDK_INT < 31 || AppState.visible) && runCatching { c.startService(Intent(c, MonitorService::class.java)) != null }.getOrDefault(false)
        fun start(c: Context) { if (!plain(c)) runCatching { ContextCompat.startForegroundService(c, Intent(c, MonitorService::class.java)) }.onFailure { android.util.Log.w("Flowrivo", "engine start refused", it); Hub.orNull?.let { h -> if (h.prefs.engineOn) h.engine.start() } } }
        fun setOn(hub: Hub, on: Boolean) { hub.prefs.engineOn = on; if (!on) hub.engine.stop(); start(hub.app) }

        private fun boots(hub: Hub) = hub.app.getSharedPreferences("engine", Context.MODE_PRIVATE)
        private fun bootCount(c: Context) = Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, 0)
        /** Since Android 15 an app hears "the phone has started" again whenever it's opened after a forced stop, so ask the phone how often it really did. */
        fun reallyStarted(hub: Hub): Boolean { val n = bootCount(hub.app); val new = n == 0 || boots(hub).getInt("told", -1) != n; boots(hub).edit().putInt("told", n).apply(); return new }
        /** Starts again after the process was killed. After a restart of the phone that takes "Start on boot", or someone opening the app first. */
        fun resume(hub: Hub) { if (!boots(hub).contains("told")) boots(hub).edit().putInt("told", bootCount(hub.app)).apply(); if (hub.prefs.engineOn && (hub.prefs.startOnBoot || boots(hub).getInt("boot", -1) == bootCount(hub.app))) start(hub.app) }
    }
}

/** Boot and updates, plus clock and exact alarm changes that would otherwise leave alarms wrong while the process is gone. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val hub = Hub.orNull ?: return
        if (i.action == Intent.ACTION_BOOT_COMPLETED && MonitorService.reallyStarted(hub) && (hub.prefs.startOnBoot || hub.engine.running.value)) { hub.signals.booted.tryEmit(System.currentTimeMillis()); hub.scope.launch { hub.engine.running.first { it }; delay(15_000); hub.signals.booted.resetReplayCache() } }
        if (i.action == Intent.ACTION_MY_PACKAGE_REPLACED) Updates.landed(hub)
        MonitorService.resume(hub)
    }
}

/** Presses, reads and watches the screen, once the user has turned it on. */
class Access : AccessibilityService() {
    override fun onServiceConnected() {
        service = this
        serviceInfo = serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS }
        if (Build.VERSION.SDK_INT >= 26 && fingerprintGestureController.isGestureDetectionAvailable) fingerprintGestureController.registerFingerprintGestureCallback(object : FingerprintGestureController.FingerprintGestureCallback() {
            override fun onGestureDetected(g: Int) { Hub.orNull?.signals?.fingerprint?.tryEmit(when (g) { FingerprintGestureController.FINGERPRINT_GESTURE_SWIPE_UP -> "up"; FingerprintGestureController.FINGERPRINT_GESTURE_SWIPE_DOWN -> "down"; FingerprintGestureController.FINGERPRINT_GESTURE_SWIPE_LEFT -> "left"; else -> "right" }) }
        }, null)
        ready.value++
    }
    override fun onUnbind(i: Intent?): Boolean { service = null; ready.value++; return super.onUnbind(i) }
    override fun onDestroy() { if (service === this) service = null; super.onDestroy() }
    override fun onInterrupt() {}
    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        val s = Hub.orNull?.signals ?: return
        val pkg = e.packageName?.toString().orEmpty(); val cls = e.className?.toString().orEmpty()
        when (e.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val label = e.text.joinToString(" ")
                val activity = cls.isNotEmpty() && !cls.startsWith("android.") && runCatching { packageManager.getActivityInfo(ComponentName(pkg, cls), 0) }.isSuccess
                if ((activity || e.isFullScreen && pkg != "com.android.systemui") && pkg != Settings.Secure.getString(contentResolver, "default_input_method").orEmpty().substringBefore('/')) s.frontApp.value = FrontApp(pkg, if (activity) cls else "").also { FrontApps.note(this, it) }
                if (label.isNotBlank()) Hub.orNull?.builtins?.last?.put("WIN", label)
                s.windows.tryEmit(WindowEvent(pkg, label, cls, "Dialog" in cls || !e.isFullScreen, e.isFullScreen))
            }
            AccessibilityEvent.TYPE_VIEW_CLICKED, AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> s.clicks.tryEmit(ClickEvent(pkg, e.text.joinToString(" ").ifEmpty { e.contentDescription?.toString().orEmpty() }, cls, runCatching { e.source?.viewIdResourceName }.getOrNull().orEmpty(), e.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED, e.isChecked))
        }
    }
    data class KeyRule(val name: String, val code: Int?, val long: Boolean, val consume: Boolean)
    private val downAt = HashMap<Int, Long>()
    override fun onKeyEvent(e: KeyEvent): Boolean {
        val name = KeyEvent.keyCodeToString(e.keyCode).removePrefix("KEYCODE_").lowercase()
        val down = e.action == KeyEvent.ACTION_DOWN
        if (down && e.repeatCount == 0) downAt[e.keyCode] = e.eventTime
        val long = !down && e.eventTime - (downAt[e.keyCode] ?: e.eventTime) >= ViewConfiguration.getLongPressTimeout()
        Hub.orNull?.signals?.keys?.tryEmit(KeyPress(e.keyCode, name, down, long))
        return keyRules.values.any { it.consume && (if (it.code != null) it.code == e.keyCode else it.name == "any" || it.name == name) }
    }

    suspend fun gesture(path: Path, ms: Long): Boolean = suspendCancellableCoroutine { c ->
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, ms.coerceIn(1, 60_000))).build()
        val ok = dispatchGesture(g, object : GestureResultCallback() { override fun onCompleted(d: GestureDescription?) { if (c.isActive) c.resume(true) } override fun onCancelled(d: GestureDescription?) { if (c.isActive) c.resume(false) } }, null)
        if (!ok && c.isActive) c.resume(false)
    }
    /** The app in use first, then other apps, then the status bar and the like. */
    fun roots(): List<AccessibilityNodeInfo> = windows.filter { it.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD }.sortedBy { w -> (if (w.type == AccessibilityWindowInfo.TYPE_APPLICATION) 0 else 2) + if (w.isActive || w.isFocused) 0 else 1 }.mapNotNull { it.root }.ifEmpty { listOfNotNull(rootInActiveWindow) }
    /**
     * Top to bottom, one window after the other, the way a person would read it.
     * Android remembers what it told us before and doesn't notice that a page has scrolled since, so each look starts from nothing.
     * Web pages only report changes to services that ask for all of them, which would cost battery all day, so they are asked again by name.
     */
    fun nodes(): Sequence<AccessibilityNodeInfo> = sequence { val clean = Build.VERSION.SDK_INT >= 33 && clearCache(); val todo = ArrayList(roots().asReversed()); while (todo.isNotEmpty()) { val n = todo.removeAt(todo.lastIndex); if (!clean) { if (!n.refresh()) continue } else if (web(n)) n.refresh(); yield(n); for (i in n.childCount - 1 downTo 0) n.getChild(i)?.let { todo += it } } }
    private fun web(n: AccessibilityNodeInfo) = n.className?.endsWith("WebView") == true
    /** Everything on screen. A web page only starts to describe itself once somebody asks, so an empty one gets a moment. */
    suspend fun settled(): List<AccessibilityNodeInfo> { for (i in 1..5) { val l = nodes().toList(); if (l.none { web(it) && it.childCount == 0 && it.isVisibleToUser }) return l; delay(200) }; return nodes().toList() }

    companion object {
        @Volatile var service: Access? = null; private set
        val ready = MutableStateFlow(0)
        /** Filed under whoever watches, so an old watcher can't take away the rule of the one that replaced it. */
        val keyRules = ConcurrentHashMap<Any, KeyRule>()
        fun enabled(c: Context) = service != null || Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty().split(':').any { ComponentName.unflattenFromString(it)?.let { n -> n.packageName == c.packageName && n.className == Access::class.java.name } == true }
        fun need(): Access = service ?: throw StepFailure("Turn on Flowrivo's accessibility service", Need.ACCESSIBILITY)
        fun notesAllowed(c: Context) = c.getSystemService(NotificationManager::class.java).let { if (Build.VERSION.SDK_INT >= 27) it.isNotificationListenerAccessGranted(ComponentName(c, NoteListener::class.java)) else true }
    }
}

class NoteListener : NotificationListenerService() {
    private val me get() = Hub.orNull?.signals
    override fun onListenerConnected() { live = this; me?.activeNotes?.value = runCatching { activeNotifications.orEmpty().associate { it.key to read(it, NoteEvent.Kind.POSTED, false) } }.getOrDefault(emptyMap()) }
    override fun onListenerDisconnected() { live = null; runCatching { requestRebind(ComponentName(this, NoteListener::class.java)) } }
    private fun read(s: StatusBarNotification, k: NoteEvent.Kind, isNew: Boolean): NoteEvent {
        val x = s.notification.extras; fun t(key: String) = x.getCharSequence(key)?.toString().orEmpty()
        return NoteEvent(k, s.key, s.packageName, t(Notification.EXTRA_TITLE), t(Notification.EXTRA_TEXT), t(Notification.EXTRA_SUB_TEXT), t(Notification.EXTRA_BIG_TEXT), s.notification.channelId.orEmpty(), s.notification.category.orEmpty(), s.isOngoing, isNew, s.notification.actions.orEmpty().map { it.title?.toString().orEmpty() }, s.postTime)
    }
    override fun onNotificationPosted(s: StatusBarNotification) {
        val sig = me ?: return
        // Snoozed ones come back by themselves and count then, so they mustn't set off flows each time they're put off.
        if (!Throttle.pass(s.packageName) && runCatching { snoozeNotification(s.key, 30_000) }.isSuccess) return
        val ev = read(s, NoteEvent.Kind.POSTED, s.key !in sig.activeNotes.value)
        sig.activeNotes.update { it + (s.key to ev) }
        // A flow that answers any notification with one of its own would otherwise answer itself for ever.
        if (s.packageName != packageName) { lastTitle = ev.title; sig.notes.tryEmit(ev) }
    }
    override fun onNotificationRemoved(s: StatusBarNotification, map: RankingMap?, reason: Int) { val sig = me ?: return; val known = s.key in sig.activeNotes.value; sig.activeNotes.update { it - s.key }; if (known || reason != REASON_SNOOZED) sig.notes.tryEmit(read(s, if (reason == REASON_CLICK) NoteEvent.Kind.CLICKED else NoteEvent.Kind.REMOVED, false)) }
    companion object { @Volatile var live: NoteListener? = null; private set; @Volatile var lastTitle = ""; private set; fun need() = live?.takeIf { Access.notesAllowed(it) } ?: throw StepFailure("Flowrivo can't read notifications yet", Need.NOTIFICATION_ACCESS) }
}
/** Holds back a chatty app's repeat notifications. */
object Throttle { val rules = ConcurrentHashMap<String, Long>(); private val last = ConcurrentHashMap<String, Long>(); fun pass(pkg: String): Boolean { val gap = rules[pkg] ?: return true; val n = System.currentTimeMillis(); if (n - (last[pkg] ?: 0) < gap) return false; last[pkg] = n; return true } }

class AdminReceiver : DeviceAdminReceiver() {
    override fun onPasswordFailed(c: Context, i: Intent, u: UserHandle) { val n = c.getSystemService(android.app.admin.DevicePolicyManager::class.java).currentFailedPasswordAttempts; Hub.orNull?.signals?.unlockFailed?.tryEmit(n) }
    companion object { fun name(c: Context) = ComponentName(c, AdminReceiver::class.java)
 fun on(c: Context) = c.getSystemService(android.app.admin.DevicePolicyManager::class.java).isAdminActive(name(c)) }
}

/** Decides about incoming calls using rules set by the Call screening action. */
class Screening : CallScreeningService() {
    data class Rule(val match: String, val allow: Boolean, val reject: Boolean, val silence: Boolean, val skipLog: Boolean, val skipNote: Boolean)
    /** Android lets the call through if there's no answer in five seconds, and looking up contacts can be slow. */
    override fun onScreenCall(d: Call.Details) {
        val n = d.handle?.schemeSpecificPart.orEmpty(); val hub = Hub.orNull ?: return respondToCall(d, CallResponse.Builder().build())
        val now = synchronized(rules) { rules.values.toList() }
        hub.scope.launch { val look = hub.scope.async(Dispatchers.IO) { now.lastOrNull { People.matches(this@Screening, it.match, n) } }; val rule = withTimeoutOrNull(3500) { look.await() }; answer(hub, d, n, rule) }
    }
    private fun answer(hub: Hub, d: Call.Details, n: String, rule: Rule?) {
        val r = CallResponse.Builder()
        if (rule != null && !rule.allow) { r.setDisallowCall(true).setRejectCall(rule.reject).setSkipCallLog(rule.skipLog).setSkipNotification(rule.skipNote) } else if (rule?.silence == true && Build.VERSION.SDK_INT >= 29) r.setSilenceCall(true)
        respondToCall(d, r.build())
        hub.builtins.last["CNUM"] = n
        hub.signals.calls.tryEmit(mapOf("call_number" to n, "call_name" to People.name(this, n).orEmpty(), "call_blocked" to (rule != null && !rule.allow).toString()))
    }
    companion object {
        /** Kept on disk, since Android often starts the process just for the call. */
        val rules: MutableMap<String, Rule> by lazy { java.util.Collections.synchronizedMap(SavedMap(Hub.get.app.getSharedPreferences("screening", Context.MODE_PRIVATE), { r -> listOf(r.allow, r.reject, r.silence, r.skipLog, r.skipNote).joinToString("") { if (it) "1" else "0" } + r.match }, { s -> Rule(s.drop(5), s[0] == '1', s[1] == '1', s[2] == '1', s[3] == '1', s[4] == '1') })) }
    }
}
/** A small map that remembers its entries, in order, when the process ends. */
class SavedMap<V : Any>(private val sp: SharedPreferences, private val write: (V) -> String, read: (String) -> V) : AbstractMutableMap<String, V>() {
    private val m = LinkedHashMap<String, V>().apply { (0 until sp.getInt("n", 0)).forEach { i -> runCatching { put(sp.getString("k$i", null)!!, read(sp.getString("v$i", null)!!)) } } }
    private fun save() = sp.edit().clear().putInt("n", m.size).apply { m.entries.forEachIndexed { i, e -> putString("k$i", e.key); putString("v$i", write(e.value)) } }.apply()
    override fun put(key: String, value: V): V? = m.put(key, value).also { save() }
    override fun remove(key: String): V? = m.remove(key).also { save() }
    override fun clear() { m.clear(); save() }
    override val entries: MutableSet<MutableMap.MutableEntry<String, V>> get() = m.entries
}

/** Blocks chosen apps from the network by routing only them into a VPN that goes nowhere. */
class BlockVpn : VpnService() {
    private var tun: ParcelFileDescriptor? = null
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        tun?.close(); tun = null
        val apps = i?.getStringArrayListExtra("apps").orEmpty()
        if (apps.isEmpty()) { stopSelf(); return START_NOT_STICKY }
        val b = Builder().setSession("Flowrivo firewall").addAddress("10.111.0.1", 32).addAddress("fd00:111::1", 128).addRoute("0.0.0.0", 0).addRoute("::", 0).setBlocking(false)
        // With nothing on the list the VPN takes in every app, so if they've all been uninstalled there must be no VPN at all.
        if (apps.count { runCatching { b.addAllowedApplication(it) }.isSuccess } == 0) { stopSelf(); return START_NOT_STICKY }
        tun = runCatching { b.establish() }.getOrNull() ?: run { stopSelf(); return START_NOT_STICKY }
        return START_REDELIVER_INTENT
    }
    override fun onDestroy() { tun?.close(); super.onDestroy() }
    companion object { fun set(c: Context, apps: List<String>) { c.startService(Intent(c, BlockVpn::class.java).putStringArrayListExtra("apps", ArrayList(apps))) } }
}

/** Volume keys while the screen is off, through a hidden system hook that needs one granted permission. */
object VolumeKeys {
    fun listen(c: Context): Flow<String> = callbackFlow {
        if (!c.has("android.permission.SET_VOLUME_KEY_LONG_PRESS_LISTENER")) throw StepFailure("Grant SET_VOLUME_KEY_LONG_PRESS_LISTENER from a computer. Health check shows how", Need.SECURE_SETTINGS)
        val m = c.getSystemService(MediaSessionManager::class.java); val t = runCatching { Class.forName("android.media.session.MediaSessionManager\$OnVolumeKeyLongPressListener") }.getOrElse { throw StepFailure("This Android version doesn't offer it") }
        val p = java.lang.reflect.Proxy.newProxyInstance(t.classLoader, arrayOf(t)) { o, f, a -> when (f.name) { "onVolumeKeyLongPress" -> { val e = a!![0] as KeyEvent; if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount <= 1) trySend(if (e.keyCode == KeyEvent.KEYCODE_VOLUME_UP) "up" else "down"); null }; "hashCode" -> System.identityHashCode(o); "equals" -> o === a?.get(0); else -> "VolumeKeys" } }
        val set = runCatching { MediaSessionManager::class.java.getMethod("setOnVolumeKeyLongPressListener", t, Handler::class.java) }.getOrElse { throw StepFailure("This Android version doesn't offer it") }
        try { set.invoke(m, p, Handler(Looper.getMainLooper())) } catch (e: Exception) { throw StepFailure("Android refused the volume key listener") }
        awaitClose { runCatching { set.invoke(m, null, null) } }
    }.debounce(150)
}

object Logs {
    data class Line(val tag: String, val text: String, val pid: String, val level: String)
    private val rx = Regex("^\\S+ \\S+\\s+(\\d+)\\s+\\d+ ([VDIWEF]) (.*?)\\s*: (.*)$")
    /** Since Android 13 having the permission isn't enough: until someone says yes on screen, all we get is our own lines. */
    private suspend fun shut(hub: Hub): Boolean = asking.withLock {
        if (Build.VERSION.SDK_INT < 33) return false
        // Behind other apps the answer is always no, and Android remembers that no for a minute. Asking there would keep the question from ever showing up.
        // After somebody said no it waits until Flowrivo is opened again.
        val visit = hub.signals.visits.value; if (visit == refused || !front()) return true
        closed().also { if (it) refused = visit }
    }
    private fun front() = ActivityManager.RunningAppProcessInfo().also { ActivityManager.getMyMemoryState(it) }.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    private val asking = kotlinx.coroutines.sync.Mutex()
    private var refused = -1
    private fun closed(): Boolean {
        val uid = Process.myUid(); val mine = setOf("$uid", "u${uid / 100_000}_a${uid % 100_000 - 10_000}"); val line = Regex("^\\d\\S* \\S+\\s+(\\S+)\\s+\\d+\\s+\\d+ [VDIWEF] .*")
        return runCatching { ProcessBuilder("logcat", "-d", "-v", "threadtime", "-v", "uid", "-t", "300").redirectErrorStream(true).start().inputStream.bufferedReader().useLines { l -> l.mapNotNull { line.matchEntire(it)?.groupValues?.get(1) }.none { it !in mine } } }.getOrDefault(true)
    }
    fun watch(hub: Hub, tag: String?): Flow<Line> = flow {
        val root = shut(hub); if (root && hub.shell.route() != com.riyadm.flowrivo.shell.Shell.Route.ROOT) throw StepFailure("Android wants you to allow this on screen each time. Open Flowrivo, wait a moment and tap Allow. On a rooted phone it works by itself", Need.LOGCAT)
        emitAll(read(tag, root))
    }.flowOn(Dispatchers.IO)
    private fun read(tag: String?, root: Boolean): Flow<Line> = callbackFlow {
        val cmd = listOf("logcat", "-v", "threadtime", "-T", java.text.SimpleDateFormat("MM-dd HH:mm:ss.SSS", java.util.Locale.ROOT).format(java.util.Date())) + if (tag != null) listOf("-s", "$tag:V") else emptyList()
        val p = ProcessBuilder(if (root) listOf("su", "-c", cmd.joinToString(" ") { "'$it'" }) else cmd).redirectErrorStream(true).start()
        val t = Thread { runCatching { p.inputStream.bufferedReader().forEachLine { l -> rx.matchEntire(l)?.destructured?.let { (pid, lv, tg, tx) -> trySend(Line(tg.trim(), tx, pid, lv)) } } }; channel.close() }.apply { isDaemon = true; start() }
        awaitClose { p.destroy(); t.interrupt() }
    }.buffer(1024, kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
}

/** Types on behalf of tasks. Also a plain fallback keyboard, so nobody gets stuck without keys. */
class Keyboard : InputMethodService() {
    override fun onCreateInputView(): View = KeyboardView(this)
    override fun onStartInputView(i: EditorInfo?, r: Boolean) { live = this; Hub.orNull?.signals?.keyboardOpen?.value = true }
    override fun onStartInput(i: EditorInfo?, r: Boolean) { live = this }
    override fun onFinishInputView(f: Boolean) { Hub.orNull?.signals?.keyboardOpen?.value = false }
    override fun onDestroy() { if (live === this) live = null; super.onDestroy() }
    /** Whether a text box is waiting for text. Android keeps us connected to windows that have none, and what is typed there is lost. */
    val ready get() = currentInputConnection != null && currentInputEditorInfo.let { it != null && it.inputType != android.text.InputType.TYPE_NULL }
    fun type(s: String) = currentInputConnection?.commitText(s, 1) ?: false
    fun key(code: Int) { currentInputConnection?.let { c ->
        // Many text boxes ignore a plain Backspace key from a keyboard and wait to be told what to delete.
        if (code == KeyEvent.KEYCODE_DEL) { if (c.getSelectedText(0).isNullOrEmpty()) c.deleteSurroundingText(1, 0) else c.commitText("", 1); return }
        c.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code)); c.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code)) } }
    companion object { @Volatile var live: Keyboard? = null; fun id(c: Context) = ComponentName(c, Keyboard::class.java).flattenToShortString()
 fun active(c: Context) = Settings.Secure.getString(c.contentResolver, "default_input_method") == id(c) }
}

/** Google's assistant opens this for "search for good night in Flowrivo", with what was said. */
class PhraseActivity : Activity() { override fun onCreate(b: Bundle?) { super.onCreate(b); val said = runCatching { intent.getStringExtra(SearchManager.QUERY) }.getOrNull().orEmpty().take(1000); if (said.isNotBlank()) Hub.orNull?.signals?.extra?.tryEmit(mapOf("type" to "assistant", "phrase" to said)); finish() } }

class Assistant : VoiceInteractionService() {
    override fun onReady() { super.onReady(); live = this }
    override fun onShutdown() { super.onShutdown(); if (live === this) live = null }
    companion object {
        @Volatile private var live: Assistant? = null
        /** Looks at the screen the way the assistant gesture does. False when Android hasn't started us as the assistant. */
        fun look(): Boolean { val a = live ?: return false; a.showSession(Bundle(), VoiceInteractionSession.SHOW_WITH_ASSIST); return true }
    }
}
class AssistantSessions : VoiceInteractionSessionService() { override fun onNewSession(b: Bundle?): VoiceInteractionSession = Session(this) }
class AssistantRecognizer : android.speech.RecognitionService() { override fun onStartListening(i: Intent?, c: Callback?) { c?.error(android.speech.SpeechRecognizer.ERROR_CLIENT) } override fun onCancel(c: Callback?) {} override fun onStopListening(c: Callback?) {} }
private class Session(c: Context) : VoiceInteractionSession(c) {
    private val app = c
    override fun onCreate() { super.onCreate(); setUiEnabled(false) }
    @androidx.annotation.RequiresApi(29) override fun onHandleAssist(s: AssistState) = tell(s.assistStructure, s.assistContent)
    @Deprecated("") override fun onHandleAssist(d: Bundle?, st: android.app.assist.AssistStructure?, c: android.app.assist.AssistContent?) { if (Build.VERSION.SDK_INT < 29) tell(st, c) }
    private fun tell(st: android.app.assist.AssistStructure?, c: android.app.assist.AssistContent?) {
        val out = ArrayList<String>()
        fun walk(n: android.app.assist.AssistStructure.ViewNode) { n.text?.let { if (it.isNotBlank()) out += it.toString() }; for (i in 0 until n.childCount) walk(n.getChildAt(i)) }
        st?.let { for (i in 0 until it.windowNodeCount) walk(it.getWindowNodeAt(i).rootViewNode) }
        val m = mapOf("assist_app" to st?.activityComponent?.packageName.orEmpty(), "assist_text" to out.joinToString("\n"), "assist_url" to c?.webUri?.toString().orEmpty())
        waiting.getAndSet(null)?.complete(m) ?: Hub.orNull?.signals?.assists?.tryEmit(m)
        hide()
    }
    companion object { val waiting get() = AssistWait.next }
}
object AssistWait { val next = java.util.concurrent.atomic.AtomicReference<CompletableDeferred<Map<String, String>>?>(null) }

class ScreenDream : DreamService() {
    override fun onAttachedToWindow() { super.onAttachedToWindow(); isInteractive = true; isFullscreen = true
        val hub = Hub.get; val s = hub.store.now.screens.firstOrNull { it.mode == ScreenMode.DREAM }
        setContentView(if (s == null) android.widget.TextView(this).apply { text = getString(R.string.dream_empty); setTextColor(Color.WHITE); gravity = android.view.Gravity.CENTER } else hub.screens.view(this, s)) }
}

/** Physical headset buttons, held while a task asks for them. */
object MediaKeys {
    @Volatile private var session: android.media.session.MediaSession? = null
    val on get() = session != null
    fun name(code: Int) = when (code) { KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> "play"; KeyEvent.KEYCODE_MEDIA_NEXT -> "next"; KeyEvent.KEYCODE_MEDIA_PREVIOUS -> "previous"; KeyEvent.KEYCODE_MEDIA_REWIND -> "rewind"; KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "forward"; KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> "pause"; else -> null }
    fun grab(hub: Hub, on: Boolean) {
        byTask = on; settle(hub)
    }
    /** Flows that want the buttons for as long as they're switched on, whatever a task does meanwhile. */
    private val holders = HashSet<Any>()
    private var byTask = false
    fun hold(hub: Hub, id: Any) = Handler(Looper.getMainLooper()).post { holders += id; settle(hub) }
    fun letGo(id: Any) = Handler(Looper.getMainLooper()).post { if (holders.remove(id)) Hub.orNull?.let { settle(it) } }
    private fun settle(hub: Hub) {
        val want = byTask || holders.isNotEmpty(); if (want == on) return
        val am = hub.app.getSystemService(AudioManager::class.java); am.unregisterAudioPlaybackCallback(watch)
        session?.release(); session = null
        if (!want) { hub.scope.launch(Dispatchers.IO) { hush() }; return }
        players = playing(am.activePlaybackConfigurations); am.registerAudioPlaybackCallback(watch, Handler(Looper.getMainLooper()))
        session = android.media.session.MediaSession(hub.app, "Flowrivo buttons").apply {
            setPlaybackState(android.media.session.PlaybackState.Builder().setActions(0x3FF).setState(android.media.session.PlaybackState.STATE_PLAYING, 0, 0f).build())
            setCallback(object : android.media.session.MediaSession.Callback() { override fun onMediaButtonEvent(i: Intent): Boolean { @Suppress("DEPRECATION") val e = i.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT) ?: return false
                val n = name(e.keyCode) ?: return false
                hub.signals.mediaButtons.tryEmit(KeyPress(e.keyCode, n, e.action == KeyEvent.ACTION_DOWN, false)); return true } }, Handler(Looper.getMainLooper())); isActive = true
        }
        claim(hub)
    }

    /** Android hands the buttons to whoever plays something, and to the last one who did when it's quiet. So play something nobody can hear, for as long as a player is going. */
    private fun claim(hub: Hub) { hub.scope.launch(Dispatchers.IO) { runCatching {
        val t = silence(); val old = one.withLock { voice.also { voice = t } }; t.play(); old?.release()
        delay(400); if (players.isEmpty() || !on) hush(t)
    } } }
    private suspend fun hush(only: android.media.AudioTrack? = null) = one.withLock { if (only == null || voice === only) { voice?.release(); voice = null } }
    private fun silence(): android.media.AudioTrack {
        val n = 44_100
        return android.media.AudioTrack.Builder().setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).setContentType(OURS).build())
            .setAudioFormat(android.media.AudioFormat.Builder().setSampleRate(n).setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT).setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).build()).setBufferSizeInBytes(n * 2).setTransferMode(android.media.AudioTrack.MODE_STATIC).build()
            .apply { write(ShortArray(n), 0, n); setLoopPoints(0, n, -1) }
    }
    private val one = kotlinx.coroutines.sync.Mutex()
    private var voice: android.media.AudioTrack? = null
    /** The players going right now, without ourselves. Android doesn't say who they are, so our own silence carries a mark no music has. */
    @Volatile private var players = emptyList<android.media.AudioPlaybackConfiguration>()
    private const val OURS = android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION
    private fun playing(l: List<android.media.AudioPlaybackConfiguration>) = l.filter { it.audioAttributes.let { a -> a.contentType != OURS && a.usage in setOf(android.media.AudioAttributes.USAGE_MEDIA, android.media.AudioAttributes.USAGE_GAME, android.media.AudioAttributes.USAGE_UNKNOWN) } }
    /** Two apps that both want the buttons would otherwise take them from each other without end. */
    private val calm = LoopGuard(8, 60_000, 60_000)
    private val watch = object : AudioManager.AudioPlaybackCallback() { override fun onPlaybackConfigChanged(l: MutableList<android.media.AudioPlaybackConfiguration>) {
        val hub = Hub.orNull ?: return; val was = players; players = playing(l)
        if (players.isEmpty()) { if (was.isNotEmpty()) hub.scope.launch(Dispatchers.IO) { hush() } } else if (players.any { it !in was } && calm.allows(SystemClock.elapsedRealtime())) claim(hub)
    } }
}
