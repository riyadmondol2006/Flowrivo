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
        } catch (e: Exception) { android.util.Log.w("Flowrivo", "foreground refused", e); stopSelf(); return START_NOT_STICKY }
        if (!hub.prefs.engineOn) { hub.engine.stop(); ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY }
        hub.engine.start()
        com.riyadm.flowrivo.net.WebUi.sync(hub)
        if (job == null) job = hub.scope.launch(Dispatchers.Main) { combine(hub.engine.status.map { s -> s.filterValues { it.active }.keys }.distinctUntilChanged(), hub.store.flow.map { w -> w.flows.count { it.enabled } }.distinctUntilChanged(), hub.prefs.version) { _, _, _ -> }.debounce(700).collect { getSystemService(NotificationManager::class.java).notify(Notices.MONITOR_ID, hub.notices.monitor()) } }
        return START_STICKY
    }
    override fun onTaskRemoved(i: Intent?) { if (Hub.get.prefs.engineOn) start(this) }
    override fun onDestroy() { job?.cancel(); super.onDestroy() }
    companion object {
        fun start(c: Context) { runCatching { ContextCompat.startForegroundService(c, Intent(c, MonitorService::class.java)) }.onFailure { android.util.Log.w("Flowrivo", "engine start refused", it); Hub.orNull?.engine?.start() } }
        fun setOn(hub: Hub, on: Boolean) { hub.prefs.engineOn = on; if (!on) hub.engine.stop(); start(hub.app) }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val hub = Hub.orNull ?: return
        if (i.action == Intent.ACTION_BOOT_COMPLETED) hub.signals.booted.tryEmit(System.currentTimeMillis())
        if (hub.prefs.engineOn && (hub.prefs.startOnBoot || i.action != Intent.ACTION_BOOT_COMPLETED)) MonitorService.start(c)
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
                if (activity || e.isFullScreen && pkg != "com.android.systemui") s.frontApp.value = FrontApp(pkg, if (activity) cls else "")
                if (label.isNotBlank()) Hub.orNull?.builtins?.last?.put("WIN", label)
                s.windows.tryEmit(WindowEvent(pkg, label, cls, "Dialog" in cls || !e.isFullScreen, e.isFullScreen))
            }
            AccessibilityEvent.TYPE_VIEW_CLICKED, AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> s.clicks.tryEmit(ClickEvent(pkg, e.text.joinToString(" ").ifEmpty { e.contentDescription?.toString().orEmpty() }, cls, runCatching { e.source?.viewIdResourceName }.getOrNull().orEmpty(), e.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED))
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
    fun roots(): List<AccessibilityNodeInfo> = windows.filter { it.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD }.mapNotNull { it.root }.ifEmpty { listOfNotNull(rootInActiveWindow) }
    fun nodes(): Sequence<AccessibilityNodeInfo> = sequence { val q = ArrayDeque(roots()); while (q.isNotEmpty()) { val n = q.removeFirst(); yield(n); for (i in 0 until n.childCount) n.getChild(i)?.let { q.addLast(it) } } }

    companion object {
        @Volatile var service: Access? = null; private set
        val ready = MutableStateFlow(0)
        val keyRules = ConcurrentHashMap<String, KeyRule>()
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
        val quiet = Throttle.pass(s.packageName).not()
        val ev = read(s, NoteEvent.Kind.POSTED, s.key !in sig.activeNotes.value)
        sig.activeNotes.update { it + (s.key to ev) }
        if (s.packageName != packageName || s.notification.channelId != Notices.CH_MONITOR) sig.notes.tryEmit(ev)
        if (quiet) runCatching { snoozeNotification(s.key, 30_000) }
    }
    override fun onNotificationRemoved(s: StatusBarNotification, map: RankingMap?, reason: Int) { val sig = me ?: return; sig.activeNotes.update { it - s.key }; sig.notes.tryEmit(read(s, if (reason == REASON_CLICK) NoteEvent.Kind.CLICKED else NoteEvent.Kind.REMOVED, false)) }
    companion object { @Volatile var live: NoteListener? = null; private set; fun need() = live ?: throw StepFailure("Flowrivo can't read notifications yet", Need.NOTIFICATION_ACCESS) }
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
    override fun onScreenCall(d: Call.Details) {
        val n = d.handle?.schemeSpecificPart.orEmpty(); val hub = Hub.orNull
        val rule = rules.values.lastOrNull { People.matches(this, it.match, n) }
        val r = CallResponse.Builder()
        if (rule != null && !rule.allow) { r.setDisallowCall(true).setRejectCall(rule.reject).setSkipCallLog(rule.skipLog).setSkipNotification(rule.skipNote) } else if (rule?.silence == true && Build.VERSION.SDK_INT >= 29) r.setSilenceCall(true)
        respondToCall(d, r.build())
        hub?.builtins?.last?.put("CNUM", n)
        hub?.signals?.calls?.tryEmit(mapOf("call_number" to n, "call_name" to People.name(this, n).orEmpty(), "call_blocked" to (rule != null && !rule.allow).toString()))
    }
    companion object { val rules = java.util.Collections.synchronizedMap(LinkedHashMap<String, Rule>()) }
}

/** Blocks chosen apps from the network by routing only them into a VPN that goes nowhere. */
class BlockVpn : VpnService() {
    private var tun: ParcelFileDescriptor? = null
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        tun?.close(); tun = null
        val apps = i?.getStringArrayListExtra("apps").orEmpty()
        if (apps.isEmpty()) { stopSelf(); return START_NOT_STICKY }
        val b = Builder().setSession("Flowrivo firewall").addAddress("10.111.0.1", 32).addAddress("fd00:111::1", 128).addRoute("0.0.0.0", 0).addRoute("::", 0).setBlocking(false)
        apps.forEach { runCatching { b.addAllowedApplication(it) } }
        tun = runCatching { b.establish() }.getOrNull()
        return START_REDELIVER_INTENT
    }
    override fun onDestroy() { tun?.close(); super.onDestroy() }
    companion object { fun set(c: Context, apps: List<String>) { c.startService(Intent(c, BlockVpn::class.java).putStringArrayListExtra("apps", ArrayList(apps))) } }
}

/** Volume keys while the screen is off, through a hidden system hook that needs one granted permission. */
object VolumeKeys {
    fun listen(c: Context): Flow<String> = callbackFlow {
        if (!c.has("android.permission.SET_VOLUME_KEY_LONG_PRESS_LISTENER")) throw StepFailure("Grant SET_VOLUME_KEY_LONG_PRESS_LISTENER in Setup", Need.SECURE_SETTINGS)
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
    fun watch(tag: String?): Flow<Line> = callbackFlow {
        val p = ProcessBuilder(listOf("logcat", "-v", "threadtime", "-T", "1") + if (tag != null) listOf("-s", "$tag:V") else emptyList()).redirectErrorStream(true).start()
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
    fun type(s: String) = currentInputConnection?.commitText(s, 1) ?: false
    fun key(code: Int) { currentInputConnection?.let { c -> c.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code)); c.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code)) } }
    companion object { @Volatile var live: Keyboard? = null; fun id(c: Context) = ComponentName(c, Keyboard::class.java).flattenToShortString()
 fun active(c: Context) = Settings.Secure.getString(c.contentResolver, "default_input_method") == id(c) }
}

class Assistant : VoiceInteractionService()
class AssistantSessions : VoiceInteractionSessionService() { override fun onNewSession(b: Bundle?): VoiceInteractionSession = Session(this) }
class AssistantRecognizer : android.speech.RecognitionService() { override fun onStartListening(i: Intent?, c: Callback?) { c?.error(android.speech.SpeechRecognizer.ERROR_CLIENT) } override fun onCancel(c: Callback?) {} override fun onStopListening(c: Callback?) {} }
private class Session(c: Context) : VoiceInteractionSession(c) {
    private val app = c
    override fun onCreate() { super.onCreate(); setUiEnabled(false) }
    override fun onHandleAssist(s: AssistState) {
        val out = ArrayList<String>(); val st = s.assistStructure
        fun walk(n: android.app.assist.AssistStructure.ViewNode) { n.text?.let { if (it.isNotBlank()) out += it.toString() }; for (i in 0 until n.childCount) walk(n.getChildAt(i)) }
        st?.let { for (i in 0 until it.windowNodeCount) walk(it.getWindowNodeAt(i).rootViewNode) }
        val m = mapOf("assist_app" to st?.activityComponent?.packageName.orEmpty(), "assist_text" to out.joinToString("\n"), "assist_url" to s.assistContent?.webUri?.toString().orEmpty())
        waiting.getAndSet(null)?.complete(m) ?: Hub.orNull?.signals?.assists?.tryEmit(m)
        hide()
    }
    @Deprecated("") override fun onHandleAssist(d: Bundle?, st: android.app.assist.AssistStructure?, c: android.app.assist.AssistContent?) { if (Build.VERSION.SDK_INT < 29) { val m = mapOf("assist_app" to st?.activityComponent?.packageName.orEmpty(), "assist_text" to ""); waiting.getAndSet(null)?.complete(m) ?: Hub.orNull?.signals?.assists?.tryEmit(m); hide() } }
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
    private var session: android.media.session.MediaSession? = null
    fun grab(hub: Hub, on: Boolean) {
        session?.release(); session = null
        if (!on) return
        session = android.media.session.MediaSession(hub.app, "Flowrivo buttons").apply {
            setPlaybackState(android.media.session.PlaybackState.Builder().setActions(0x3FF).setState(android.media.session.PlaybackState.STATE_PLAYING, 0, 0f).build())
            setCallback(object : android.media.session.MediaSession.Callback() { override fun onMediaButtonEvent(i: Intent): Boolean { @Suppress("DEPRECATION") val e = i.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT) ?: return false
                val n = when (e.keyCode) { KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> "play"; KeyEvent.KEYCODE_MEDIA_NEXT -> "next"; KeyEvent.KEYCODE_MEDIA_PREVIOUS -> "previous"; KeyEvent.KEYCODE_MEDIA_REWIND -> "rewind"; KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "forward"; else -> "pause" }
                hub.signals.mediaButtons.tryEmit(KeyPress(e.keyCode, n, e.action == KeyEvent.ACTION_DOWN, false)); return true } }, Handler(Looper.getMainLooper())); isActive = true
        }
    }
}
