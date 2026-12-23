package com.riyadm.flowrivo.system

import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.*
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.SignalStrength
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.riyadm.flowrivo.Hub
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap

data class FrontApp(val pkg: String, val activity: String = "", val at: Long = System.currentTimeMillis())
data class NoteEvent(val kind: Kind, val key: String, val pkg: String, val title: String, val text: String, val sub: String, val big: String, val channel: String, val category: String, val ongoing: Boolean, val isNew: Boolean, val actions: List<String>, val at: Long, val redacted: Boolean = false) {
    enum class Kind { POSTED, REMOVED, CLICKED }
    fun vars() = mapOf("nkey" to key, "napp" to pkg, "ntitle" to title, "ntext" to text, "nsub" to sub, "nbig" to big, "nchannel" to channel, "ncategory" to category, "nongoing" to "$ongoing", "ntime" to "${at / 1000}", "nactions" to actions.joinToString(","))
}
data class WindowEvent(val pkg: String, val label: String, val cls: String, val dialog: Boolean, val fullScreen: Boolean)
data class ClickEvent(val pkg: String, val text: String, val cls: String, val id: String, val long: Boolean, val on: Boolean = false)
data class KeyPress(val code: Int, val name: String, val down: Boolean, val long: Boolean)
data class TileEvent(val slot: Int, val kind: String)
data class HttpHit(val id: String, val port: Int, val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val body: String, val file: String, val reply: CompletableDeferred<HttpReply>)
data class HttpReply(val status: Int = 200, val headers: Map<String, String> = emptyMap(), val body: String? = null, val file: String? = null, val mime: String = "text/plain")
data class ScreenEvent(val screen: String, val element: String, val event: String, val value: String)

/** In-process events from our services to the triggers that watch for them. */
class Signals {
    private fun <T> bus() = MutableSharedFlow<T>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val frontApp = MutableStateFlow<FrontApp?>(null)
    val notes = bus<NoteEvent>()
    val activeNotes = MutableStateFlow<Map<String, NoteEvent>>(emptyMap())
    val windows = bus<WindowEvent>()
    val clicks = bus<ClickEvent>()
    val keys = bus<KeyPress>()
    val volumeLong = bus<String>()
    val mediaButtons = bus<KeyPress>()
    val fingerprint = bus<String>()
    val tiles = bus<TileEvent>()
    val commands = bus<Pair<String, String>>()
    val shares = bus<Map<String, String>>()
    val assists = bus<Map<String, String>>()
    val nfc = bus<Map<String, String>>()
    val calls = bus<Map<String, String>>()
    val unlockFailed = bus<Int>()
    val controls = bus<Map<String, String>>()
    val widgetClicks = bus<String>()
    val screenEvents = bus<ScreenEvent>()
    val http = bus<HttpHit>()
    val secondary = bus<Unit>()
    val timers = bus<String>()
    val extra = bus<Map<String, String>>()
    val started = MutableSharedFlow<Unit>(replay = 1, extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** Kept for a moment, because the engine may only be getting ready when the phone says it has started. */
    val booted = MutableSharedFlow<Long>(replay = 1, extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val keyboardOpen = MutableStateFlow(false)
    val dreaming = MutableStateFlow(false)
    val pendingHttp = ConcurrentHashMap<String, CompletableDeferred<HttpReply>>()

    private var top = WeakReference<Activity>(null)
    fun resumed(a: Activity) { top = WeakReference(a) }
    /** Counts how often Flowrivo came to the front. What was missing may have been granted meanwhile, and Android asks its questions only there. */
    val visits = MutableStateFlow(0)
    val activity: Activity? get() = top.get()?.takeIf { !it.isFinishing && !it.isDestroyed }
    fun monitorStarted() { started.tryEmit(Unit) }
}

/** Broadcasts any app could fake, and the permission only the phone's own sender holds. */
private val SENDER = mapOf("android.provider.Telephony.SMS_RECEIVED" to "android.permission.BROADCAST_SMS", "android.intent.action.DATA_SMS_RECEIVED" to "android.permission.BROADCAST_SMS", "android.provider.Telephony.WAP_PUSH_RECEIVED" to "android.permission.BROADCAST_WAP_PUSH")

/** System broadcasts as a flow, for as long as someone is listening. */
fun Context.broadcasts(vararg actions: String, filter: IntentFilter.() -> Unit = {}): Flow<Intent> = callbackFlow {
    val r = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { trySend(i) } }
    ContextCompat.registerReceiver(this@broadcasts, r, IntentFilter().apply { actions.forEach(::addAction); filter() }, actions.firstNotNullOfOrNull { SENDER[it] }, null, ContextCompat.RECEIVER_EXPORTED)
    awaitClose { runCatching { unregisterReceiver(r) } }
}
/** Signal of the tower in use, 0 to 4, as Android reports it. Asking now and then would miss a short gap. */
fun Context.signalLevel(): Flow<Int> = callbackFlow {
    val tm = getSystemService(TelephonyManager::class.java); trySend(runCatching { Cells.level(this@signalLevel) }.getOrNull() ?: 0)
    if (Build.VERSION.SDK_INT >= 31) {
        val l = object : TelephonyCallback(), TelephonyCallback.SignalStrengthsListener { override fun onSignalStrengthsChanged(s: SignalStrength) { trySend(s.level) } }
        tm.registerTelephonyCallback(mainExecutor, l); awaitClose { tm.unregisterTelephonyCallback(l) }
    } else @Suppress("DEPRECATION") {
        // Older versions keep quiet about the signal once the radio is off, and only say that it is.
        var level = 0; var off = false
        val l = object : PhoneStateListener() {
            @Deprecated("") override fun onSignalStrengthsChanged(s: SignalStrength?) { level = s?.level ?: 0; trySend(if (off) 0 else level) }
            @Deprecated("") override fun onServiceStateChanged(s: android.telephony.ServiceState?) { off = s?.state == android.telephony.ServiceState.STATE_POWER_OFF; trySend(if (off) 0 else level) }
        }
        tm.listen(l, PhoneStateListener.LISTEN_SIGNAL_STRENGTHS or PhoneStateListener.LISTEN_SERVICE_STATE); awaitClose { tm.listen(l, PhoneStateListener.LISTEN_NONE) }
    }
}.flowOn(Dispatchers.Main).distinctUntilChanged().debounce(1500)

fun Context.sticky(action: String): Intent? = ContextCompat.registerReceiver(this, null, IntentFilter(action), ContextCompat.RECEIVER_EXPORTED)

/** Exact wake-ups. Survives the process being killed: a late alarm is handed to whoever asks for its key next. */
class Alarms(private val ctx: Context, private val hub: Hub) {
    private val am = ctx.getSystemService(AlarmManager::class.java)
    private val waiting = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private val missed = ConcurrentHashMap<String, Pair<Long, Long>>()

    fun canBeExact() = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
    private fun intent(key: String, at: Long = 0) = PendingIntent.getBroadcast(ctx, key.hashCode(), Intent(ctx, AlarmReceiver::class.java).setAction("alarm:$key").putExtra("key", key).putExtra("at", at), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Returns the moment it was set for. That isn't always [at]: after a kill it can be the alarm that woke us up again. */
    suspend fun until(key: String, at: Long): Long {
        missed.remove(key)?.let { (due, heard) -> if (System.currentTimeMillis() - heard < 180_000) return if (due > 0) due else at }
        if (at <= System.currentTimeMillis()) return at
        // Android moves any alarm to at least five seconds from now, so a short wait stays awake and counts by itself.
        val left = at - System.currentTimeMillis(); if (left <= 10_000) { val w = hub.awake("timer", left + 5_000); try { delay(left) } finally { runCatching { if (w.isHeld) w.release() } }; return at }
        val d = CompletableDeferred<Unit>()
        waiting.put(key, d)?.cancel()
        try {
            set(key, at)
            d.await()
        } finally { if (waiting.remove(key, d)) am.cancel(intent(key)) }
        return at
    }
    private fun set(key: String, at: Long) {
        val pi = intent(key, at)
        when {
            hub.prefs.reliableAlarms && canBeExact() -> am.setAlarmClock(AlarmManager.AlarmClockInfo(at, PendingIntent.getActivity(ctx, 0, ctx.packageManager.getLaunchIntentForPackage(ctx.packageName), PendingIntent.FLAG_IMMUTABLE)), pi)
            canBeExact() -> am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else -> am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }
    fun fire(key: String, at: Long) { hub.awake("alarm", 10_000); waiting[key]?.complete(Unit) ?: run { missed[key] = at to System.currentTimeMillis() } }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { val hub = Hub.orNull ?: return; i.getStringExtra("key")?.let { hub.alarms.fire(it, i.getLongExtra("at", 0)) }; MonitorService.resume(hub) }
}
