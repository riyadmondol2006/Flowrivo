package com.riyadm.flowrivo.system

import android.app.*
import android.content.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.*
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.text.HtmlCompat
import com.riyadm.flowrivo.*
import com.riyadm.flowrivo.R
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.export.Exported
import com.riyadm.flowrivo.ui.IconArt
import com.riyadm.flowrivo.ui.MainActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.util.concurrent.ConcurrentHashMap

class Notices(private val ctx: Context, private val hub: Hub) {
    data class Note(
        val title: String, val text: String = "", val icon: String = "", val number: Int = 0, val id: String = "", val ongoing: Boolean = false, val importance: Int = 3, val alertAgain: Boolean = false,
        val channel: String = "General", val group: String = "", val image: String = "", val tapTask: String = "", val buttons: List<Pair<String, String>> = emptyList(), val vibrate: LongArray? = null, val sound: String? = null,
        val led: Int? = null, val ledMs: Int = 500, val progress: Int? = null, val live: Boolean = false, val short: String = "", val reply: Boolean = false, val timeoutMs: Long = 0,
    )
    private val nm = ctx.getSystemService(NotificationManager::class.java)
    var statusIcon: String? = null
    private val shown = ConcurrentHashMap<String, Int>()

    init {
        nm.createNotificationChannel(NotificationChannel(CH_MONITOR, ctx.getString(R.string.ch_monitor), NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) })
        nm.createNotificationChannel(NotificationChannel(CH_ASK, ctx.getString(R.string.ch_ask), NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_ERROR, ctx.getString(R.string.ch_error), NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_RUNNING, ctx.getString(R.string.ch_running), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        if (Updates.possible) nm.createNotificationChannel(NotificationChannel(CH_UPDATE, ctx.getString(R.string.ch_update), NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_TIMER, ctx.getString(R.string.ch_timer), NotificationManager.IMPORTANCE_LOW))
    }
    /** What someone types into a reply is added to the intent on its way back, so that one must not be locked. Android asks to be told so only since 12. */
    @android.annotation.SuppressLint("UnspecifiedImmutableFlag")
    private fun act(action: String, extras: Intent.() -> Unit = {}): PendingIntent { val i = Intent(ctx, NoticeReceiver::class.java).setAction(action).apply(extras); return PendingIntent.getBroadcast(ctx, (action + i.getStringExtra("task") + i.getStringExtra("flow") + i.getStringExtra("n")).hashCode(), i, PendingIntent.FLAG_UPDATE_CURRENT or if (action != "reply") PendingIntent.FLAG_IMMUTABLE else if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0) }
    private fun page(p: String) = PendingIntent.getActivity(ctx, p.hashCode(), MainActivity.link(ctx, p), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun monitor(): Notification {
        val on = hub.engine.status.value.filterValues { it.active }.keys.mapNotNull { hub.store.now.flow(it)?.name }; val n = hub.store.now.flows.count { it.enabled }
        return NotificationCompat.Builder(ctx, CH_MONITOR).setSmallIcon(statusIcon?.let { IconCompat.createFromIcon(ctx, IconArt.icon(ctx, it)) } ?: IconCompat.createWithResource(ctx, R.drawable.ic_status)).setOngoing(true).setShowWhen(false).setColor(BRAND).setContentIntent(page("home"))
            .setContentTitle(if (on.isEmpty() || !hub.prefs.notifyActiveFlows) ctx.resources.getQuantityString(R.plurals.watching, n, n) else on.joinToString()).apply { if (SafeMode.active(hub)) setContentText(ctx.getString(R.string.safe_mode_short)) }
            .apply { hub.prefs.notificationTasks.split(',').mapNotNull { hub.store.now.task(it) }.take(3).forEach { t -> addAction(0, t.name, act("run") { putExtra("task", t.id) }) } }.build()
    }

    fun show(n: Note) {
        val sig = "u.${n.channel}.${n.importance}.${n.vibrate?.contentHashCode() ?: 0}.${n.led ?: 0}"
        if (nm.getNotificationChannel(sig) == null) nm.createNotificationChannel(NotificationChannel(sig, n.channel, n.importance.coerceIn(1, 4)).apply {
            n.vibrate?.takeIf { it.isNotEmpty() }?.let { enableVibration(true); vibrationPattern = it }; n.led?.let { enableLights(true); lightColor = it }
            n.sound?.takeIf { it.isNotBlank() }?.let { s -> runCatching { android.net.Uri.parse(if (s.contains(":")) s else "file://${Files.resolve(s).path}") }.getOrNull()?.let { setSound(it, android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION).build()) } }
        })
        val key = n.id.ifBlank { n.title }; val id = 1000 + (key.hashCode() and 0xFFFFFF); shown[key] = id
        val b = NotificationCompat.Builder(ctx, sig).setSmallIcon(if (n.icon.isBlank()) IconCompat.createWithResource(ctx, R.drawable.ic_status) else IconCompat.createFromIcon(ctx, IconArt.icon(ctx, n.icon))).setContentTitle(n.title).setContentText(n.text).setColor(BRAND).setOngoing(n.ongoing).setOnlyAlertOnce(!n.alertAgain).setNumber(n.number)
            .setAutoCancel(!n.ongoing).setContentIntent(if (n.tapTask.isBlank()) page("home") else act("run") { putExtra("task", n.tapTask) }).setStyle(NotificationCompat.BigTextStyle().bigText(n.text))
        if (n.group.isNotBlank()) b.setGroup(n.group); if (n.timeoutMs > 0) b.setTimeoutAfter(n.timeoutMs); n.progress?.let { b.setProgress(100, it.coerceIn(0, 100), it < 0) }
        if (n.image.isNotBlank()) runCatching { IconArt.picture(ctx, n.image, 1024) }.getOrNull()?.let { b.setStyle(NotificationCompat.BigPictureStyle().bigPicture(it)).setLargeIcon(it) }
        n.buttons.take(3).forEach { (l, t) -> b.addAction(0, l, act("run") { putExtra("task", t); putExtra("n", key) }) }
        if (n.reply) b.addAction(NotificationCompat.Action.Builder(0, ctx.getString(R.string.reply), act("reply") { putExtra("n", key); putExtra("task", n.tapTask) }).addRemoteInput(RemoteInput.Builder("reply").setLabel(ctx.getString(R.string.reply)).build()).build())
        if (n.live && Build.VERSION.SDK_INT >= 36) runCatching { b.setRequestPromotedOngoing(true); if (n.short.isNotBlank()) b.setShortCriticalText(n.short) }
        nm.notify(id, b.build())
    }
    fun cancel(match: String): Int { val hit = shown.filterKeys { match.isBlank() || Matching.matches(match, it) }; hit.forEach { (k, i) -> nm.cancel(i); shown.remove(k) }; if (hit.isEmpty() && match.isNotBlank()) { val id = 1000 + (match.hashCode() and 0xFFFFFF); if (nm.activeNotifications.any { it.id == id }) { nm.cancel(id); return 1 } }; return hit.size }

    fun askFirst(f: FlowDef, vars: Map<String, String>) {
        pending[f.id] = vars
        nm.notify(f.id.hashCode(), NotificationCompat.Builder(ctx, CH_ASK).setSmallIcon(R.drawable.ic_status).setColor(BRAND).setContentTitle(ctx.getString(R.string.ask_run, f.name)).setContentText(hub.store.now.task(f.enterTaskId)?.name).setAutoCancel(true).setTimeoutAfter(3_600_000).setContentIntent(act("ask_yes") { putExtra("flow", f.id) }).addAction(0, ctx.getString(R.string.run), act("ask_yes") { putExtra("flow", f.id) }).addAction(0, ctx.getString(R.string.skip), act("ask_no") { putExtra("flow", f.id) }).build())
    }
    /** The flow has ended, so saying yes now would start it at the wrong time. */
    fun unask(id: String) { pending.remove(id); nm.cancel(id.hashCode()) }
    fun backupFailed(why: String) = nm.notify(78, NotificationCompat.Builder(ctx, CH_ERROR).setSmallIcon(R.drawable.ic_status).setColor(BRAND).setContentTitle("Your backup needs a look").setContentText(why).setStyle(NotificationCompat.BigTextStyle().bigText(why)).setAutoCancel(true).setOnlyAlertOnce(true).setContentIntent(page("backups")).build())
    fun safeModeOver() = nm.cancel(77)
    fun updateFound(v: String) = update(ctx.getString(R.string.update_found, v), ctx.getString(R.string.update_found_text), "about")
    fun updated(v: String) = update(ctx.getString(R.string.updated, v), ctx.getString(R.string.updated_text), "home")
    private fun update(title: String, text: String, to: String) = nm.notify(79, NotificationCompat.Builder(ctx, CH_UPDATE).setSmallIcon(R.drawable.ic_status).setColor(BRAND).setContentTitle(title).setContentText(text).setAutoCancel(true).setOnlyAlertOnce(true).setContentIntent(page(to)).build())
    fun taskFailed(t: RunTrace) { nm.notify(t.taskId.hashCode(), NotificationCompat.Builder(ctx, CH_ERROR).setSmallIcon(R.drawable.ic_status).setColor(BRAND).setContentTitle(ctx.getString(R.string.failed, t.taskName)).setContentText(t.message).setStyle(NotificationCompat.BigTextStyle().bigText(t.message)).setAutoCancel(true).setOnlyAlertOnce(true).setContentIntent(page("run/${t.id}")).addAction(0, ctx.getString(R.string.hush), act("hush") { putExtra("task", t.taskId) }).build()) }
    /** Shown by [RunningNotes] while a task runs. */
    fun running(t: RunTrace, icon: Bitmap): Notification = NotificationCompat.Builder(ctx, CH_RUNNING).setSmallIcon(R.drawable.ic_status).setLargeIcon(icon).setColor(BRAND).setContentTitle(ctx.getString(R.string.running, t.taskName)).setOngoing(true).setOnlyAlertOnce(true).setSilent(true).setWhen(t.startedAt).setUsesChronometer(true).setContentIntent(page("run/${t.id}")).addAction(0, ctx.getString(R.string.stop), act("stop") { putExtra("n", "${t.id}") }).build()
    fun safeMode() = nm.notify(77, NotificationCompat.Builder(ctx, CH_ERROR).setSmallIcon(R.drawable.ic_status).setColor(BRAND).setContentTitle(ctx.getString(R.string.safe_mode)).setContentText(ctx.getString(R.string.safe_mode_text)).setStyle(NotificationCompat.BigTextStyle().bigText(ctx.getString(R.string.safe_mode_text))).setContentIntent(page("health")).build())
    fun timer(name: String, endsAt: Long, paused: Long?) { val b = NotificationCompat.Builder(ctx, CH_TIMER).setSmallIcon(R.drawable.ic_status).setColor(BRAND).setContentTitle(name).setOngoing(true).setOnlyAlertOnce(true); if (paused != null) b.setContentText(ctx.getString(R.string.paused_left, Explain.span((paused / 1000).toInt()))).addAction(0, ctx.getString(R.string.resume), act("timer") { putExtra("task", name); putExtra("n", "resume") }) else b.setWhen(endsAt).setUsesChronometer(true).setChronometerCountDown(true).addAction(0, ctx.getString(R.string.pause), act("timer") { putExtra("task", name); putExtra("n", "pause") }); b.addAction(0, ctx.getString(R.string.cancel), act("timer") { putExtra("task", name); putExtra("n", "cancel") }); nm.notify("timer", name.hashCode(), b.build()) }
    fun timerGone(name: String) = nm.cancel("timer", name.hashCode())

    companion object { const val MONITOR_ID = 1; const val CH_MONITOR = "monitor"; const val CH_ASK = "ask"; const val CH_ERROR = "errors"; const val CH_TIMER = "timers"; const val CH_UPDATE = "updates"; const val CH_RUNNING = "running"; const val BRAND = 0xFF00796B.toInt(); val pending = ConcurrentHashMap<String, Map<String, String>>() }
}

class NoticeReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val hub = Hub.orNull ?: return; val nm = c.getSystemService(NotificationManager::class.java)
        when (i.action) {
            "run" -> hub.runTask(i.getStringExtra("task").orEmpty(), mapOf("notification" to i.getStringExtra("n").orEmpty()), "Notification")
            "reply" -> { val t = RemoteInput.getResultsFromIntent(i)?.getCharSequence("reply")?.toString().orEmpty(); val k = i.getStringExtra("n").orEmpty(); hub.runTask(i.getStringExtra("task").orEmpty(), mapOf("reply" to t, "notification" to k), "Notification reply"); hub.notices.cancel(k) }
            "ask_yes", "ask_no" -> { val f = hub.store.now.flow(i.getStringExtra("flow")) ?: return; nm.cancel(f.id.hashCode()); val v = Notices.pending.remove(f.id).orEmpty(); if (i.action == "ask_yes") hub.store.now.task(f.enterTaskId)?.let { hub.engine.run(f, it, v) } }
            "stop" -> i.getStringExtra("n")?.toLongOrNull()?.let { hub.runner.stop(it) }
            "hush" -> { val id = i.getStringExtra("task").orEmpty(); nm.cancel(id.hashCode()); hub.store.edit("Task settings") { w -> w.copy(tasks = w.tasks.map { if (it.id == id) it.copy(quietErrors = true) else it }) } }
            "timer" -> hub.scope.launch { Timers.act(hub, i.getStringExtra("task").orEmpty(), i.getStringExtra("n").orEmpty(), 0, null, true) }
        }
    }
}

/** Named countdowns. */
object Timers {
    private class T(var end: Long, var left: Long?, val task: String?, val show: Boolean, var job: Job?)
    private val all = ConcurrentHashMap<String, T>()
    fun names() = all.keys.toList()
    /** Goes up whenever a timer starts, stops, pauses or runs out. */
    val changed = kotlinx.coroutines.flow.MutableStateFlow(0)
    /** Milliseconds left, and whether it's counting. Nothing when there's no such timer. */
    fun left(name: String, now: Long = System.currentTimeMillis()): Pair<Long, Boolean>? = all[name.trim()]?.let { t -> (t.left ?: (t.end - now)).coerceAtLeast(0) to (t.left == null) }
    /** Rounds up, so a timer of one minute starts at 01:00 and shows 00:00 only when it's over. */
    fun clock(ms: Long): String { val s = (ms + 999) / 1000; val m = s / 60 % 60; return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, m, s % 60) else "%02d:%02d".format(m, s % 60) }
    private fun arm(hub: Hub, name: String, t: T) { t.job = hub.scope.launch { hub.alarms.until("timer.$name", t.end); all.remove(name, t); save(hub); hub.notices.timerGone(name); hub.signals.timers.tryEmit(name); t.task?.let { hub.runTask(it, mapOf("timer" to name), "Timer $name") } }; if (t.show) hub.notices.timer(name, t.end, null) }
    private fun sp(hub: Hub) = hub.app.getSharedPreferences("timers", Context.MODE_PRIVATE)
    @Synchronized private fun save(hub: Hub) = sp(hub).edit().clear().apply { all.forEach { (n, t) -> putString(n, "${t.end}|${t.left ?: ""}|${t.show}|${t.task.orEmpty()}") } }.apply().also { changed.value++ }
    /** Timers outlive the process. One that ran out while the phone was off finishes now. */
    @Synchronized fun restore(hub: Hub) = sp(hub).all.forEach { (n, v) ->
        val p = (v as? String)?.split('|', limit = 4)?.takeIf { it.size == 4 } ?: return@forEach
        val t = T(p[0].toLongOrNull() ?: return@forEach, p[1].toLongOrNull(), p[3].ifEmpty { null }, p[2] == "true", null)
        if (all.putIfAbsent(n, t) == null) { if (t.left == null) arm(hub, n, t) else if (t.show) hub.notices.timer(n, 0, t.left) }
    }
    @Synchronized fun act(hub: Hub, name: String, what: String, sec: Long, task: String?, show: Boolean) {
        fun arm(t: T) = arm(hub, name, t)
        val o = all[name]
        when (what) {
            "start" -> { if (sec <= 0) throw StepFailure("Set how long the timer runs"); o?.job?.cancel(); T(System.currentTimeMillis() + sec * 1000, null, task, show, null).also { all[name] = it; arm(it) } }
            "pause" -> if (o != null && o.left == null) { o.job?.cancel(); o.left = (o.end - System.currentTimeMillis()).coerceAtLeast(0); if (o.show) hub.notices.timer(name, 0, o.left) }
            "resume" -> o?.left?.let { l -> o.end = System.currentTimeMillis() + l; o.left = null; arm(o) }
            else -> { o?.job?.cancel(); all.remove(name); hub.notices.timerGone(name) }
        }
        save(hub)
    }
}

object Overlays {
    private var rot: View? = null
    val type get() = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    /** An empty window that asks for an orientation makes the whole phone follow it. */
    fun rotation(c: Context, o: Int?) { val wm = c.getSystemService(WindowManager::class.java); rot?.let { runCatching { wm.removeView(it) } }; rot = null; if (o == null) return; val v = View(c); wm.addView(v, WindowManager.LayoutParams(0, 0, type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT).apply { screenOrientation = o }); rot = v }
}

object Flash {
    data class Spec(val text: String, val title: String = "", val icon: String = "", val color: String = "", val ink: String = "", val task: String = "", val ms: Int = 2500, val dismiss: Boolean = true, val where: String = "bottom", val html: Boolean = false)
    private val main = Handler(Looper.getMainLooper()); private var cur: View? = null
    fun show(hub: Hub, s: Spec) { main.post {
        val c = hub.app; val text: CharSequence = if (s.html) HtmlCompat.fromHtml(s.text, 0) else s.text
        if (!Settings.canDrawOverlays(c)) { Toast.makeText(c, text, if (s.ms > 3000) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show(); return@post }
        val wm = c.getSystemService(WindowManager::class.java); cur?.let { runCatching { wm.removeView(it) } }; val d = c.resources.displayMetrics.density; fun dp(v: Int) = (v * d).toInt()
        val bg = IconArt.color(s.color) ?: 0xFF17201C.toInt(); val ink = IconArt.color(s.ink) ?: if (IconArt.isLight(bg)) 0xFF17201C.toInt() else 0xFFF2F6F4.toInt()
        val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(18), dp(12), dp(18), dp(12)); background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(bg) }; elevation = dp(6).toFloat() }
        if (s.icon.isNotBlank()) runCatching { IconArt.picture(c, s.icon, dp(28), ink) }.getOrNull()?.let { b -> row.addView(ImageView(c).apply { setImageBitmap(b) }, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(12) }) }
        row.addView(LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; if (s.title.isNotBlank()) addView(TextView(c).apply { this.text = s.title; setTextColor(ink); textSize = 15f; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) }); addView(TextView(c).apply { this.text = text; setTextColor(ink); textSize = 15f; maxLines = 12 }) })
        val frame = FrameLayout(c).apply { setPadding(dp(16), dp(16), dp(16), dp(16)); clipToPadding = false; addView(row, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL)) }
        val lp = WindowManager.LayoutParams(-1, -2, Overlays.type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or if (s.dismiss || s.task.isNotBlank()) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT).apply { gravity = when (s.where) { "top" -> Gravity.TOP; "center" -> Gravity.CENTER; else -> Gravity.BOTTOM }; width = -2; y = if (s.where == "center") 0 else dp(48) }
        fun gone() { if (cur === frame) cur = null; frame.animate().alpha(0f).setDuration(150).withEndAction { runCatching { wm.removeView(frame) } }.start() }
        row.setOnClickListener { if (s.task.isNotBlank()) hub.runTask(s.task, source = "Flash"); if (s.dismiss) gone() }
        frame.alpha = 0f; frame.translationY = dp(if (s.where == "top") -12 else 12).toFloat(); runCatching { wm.addView(frame, lp) }.onFailure { Toast.makeText(c, text, Toast.LENGTH_SHORT).show(); return@post }; cur = frame; frame.animate().alpha(1f).translationY(0f).setDuration(180).setInterpolator(android.view.animation.DecelerateInterpolator(2f)).start(); main.postDelayed({ if (frame.isAttachedToWindow) gone() }, s.ms.coerceIn(500, 60_000).toLong())
    } }
}

object Shortcuts {
    private fun info(hub: Hub, t: TaskDef, label: String?, icon: String?, data: String? = null) = ShortcutInfoCompat.Builder(hub.app, "task.${t.id}" + data?.let { ".${it.hashCode()}" }.orEmpty()).setShortLabel(label ?: t.name).setIcon(IconCompat.createWithBitmap(IconArt.tile(hub.app, icon ?: t.icon, 192))).setIntent(Intent(hub.app, RunActivity::class.java).setAction("com.riyadm.flowrivo.SHORTCUT").putExtra("task", t.id).putExtra("key", key(hub, t.id)).apply { data?.let { putExtra("data", it) } }).build()
    /** A shortcut carries a key that fits its own task only. The launcher that asked for it gets to see that key, so it must not open any other. */
    fun key(hub: Hub, task: String): String = hub.app.getSharedPreferences("engine", 0).let { sp ->
        val secret = sp.getString("shortcutSecret", null) ?: ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }.hex().also { sp.edit().putString("shortcutSecret", it).apply() }
        keyFor(secret, task)
    }
    internal fun keyFor(secret: String, task: String): String = javax.crypto.Mac.getInstance("HmacSHA256").apply { init(javax.crypto.spec.SecretKeySpec(secret.toByteArray(), "HmacSHA256")) }.doFinal(task.toByteArray()).hex()
    internal fun fits(secret: String, task: String, key: String?) = java.security.MessageDigest.isEqual(keyFor(secret, task).toByteArray(), key.orEmpty().toByteArray())
    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
    fun opens(hub: Hub, task: String, key: String?) = hub.app.getSharedPreferences("engine", 0).getString("shortcutSecret", null)?.let { fits(it, task, key) } == true
    fun sync(hub: Hub) { runCatching { ShortcutManagerCompat.setDynamicShortcuts(hub.app, hub.prefs.shortcutTasks.split(',').mapNotNull { hub.store.now.findTask(it) }.take(4).map { info(hub, it, null, null) } + if (Exported.on) listOf(Exported.entry(hub)) else sharing(hub.store.now).map { share(hub, it) }) } }
    const val SHARE = "share."
    /**
     * Flows that wait for something shared. Android shows only a few, so the ones on top of your list come first.
     * They also show up behind the app icon, after your tasks, and open the flow there: an entry kept from the home screen is kept from the share menu too.
     */
    private fun sharing(w: Workspace) = if (Build.VERSION.SDK_INT < 29) emptyList() else w.flows.filter { f -> f.enabled && f.trigger.leaves().any { it.type == "sys.share" } }.sortedBy { it.order }.take(8)
    private fun share(hub: Hub, f: FlowDef) = ShortcutInfoCompat.Builder(hub.app, SHARE + f.id).setShortLabel(f.name.ifBlank { "Flowrivo" }).setIcon(IconCompat.createWithBitmap(IconArt.tile(hub.app, hub.store.now.task(f.enterTaskId)?.icon ?: "flow", 192))).setCategories(setOf("com.riyadm.flowrivo.SHARE")).setLongLived(true).setRank(9).setIntent(MainActivity.link(hub.app, "flow/${f.id}")).build()
    fun follow(hub: Hub) = hub.scope.launch { if (Exported.on) sync(hub) /* It isn't in the share menu. */ else hub.store.flow.map { w -> sharing(w).map { it.id to it.name } }.distinctUntilChanged().collect { sync(hub) } }
    /** The answer to an app that asked for a shortcut. */
    fun forLauncher(hub: Hub, t: TaskDef): Intent = ShortcutManagerCompat.createShortcutResultIntent(hub.app, info(hub, t, null, null))
    /** What an app was opened with, for `%launch_data`: a link, or text that whoever opened it handed over. */
    fun data(i: Intent?): Map<String, String> = runCatching { i?.dataString ?: i?.getStringExtra("data") }.getOrNull()?.let { mapOf("launch_data" to it) }.orEmpty()
    fun pin(hub: Hub, t: TaskDef, label: String?, icon: String?, data: String? = null) { if (!ShortcutManagerCompat.requestPinShortcut(hub.app, info(hub, t, label, icon, data), null)) throw StepFailure("Your home screen doesn't support shortcuts") }
}

/** Runs a task from a home screen icon without showing anything. */
class RunActivity : Activity() { override fun onCreate(b: Bundle?) { super.onCreate(b); val hub = Hub.get; val t = runCatching { intent.getStringExtra("task")?.let { hub.store.now.task(it) } }.getOrNull(); if (t != null && Shortcuts.opens(hub, t.id, intent.getStringExtra("key"))) hub.runTask(t.id, Shortcuts.data(intent), "Shortcut"); finish(); if (Build.VERSION.SDK_INT < 34) @Suppress("DEPRECATION") overridePendingTransition(0, 0) } }

class RecordService : Service() {
    override fun onBind(i: Intent?) = null
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        val file = i?.getStringExtra("file"); if (file == null) { Recorder_stop(); stopSelf(); return START_NOT_STICKY }
        try { androidx.core.app.ServiceCompat.startForeground(this, 3, NotificationCompat.Builder(this, Notices.CH_TIMER).setSmallIcon(R.drawable.ic_status).setContentTitle(getString(R.string.recording)).setOngoing(true).setUsesChronometer(true).addAction(0, getString(R.string.stop), PendingIntent.getService(this, 0, Intent(this, RecordService::class.java), PendingIntent.FLAG_IMMUTABLE)).build(), if (Build.VERSION.SDK_INT >= 30) android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
            com.riyadm.flowrivo.actions.Recorder.start(this, java.io.File(file), i.getIntExtra("source", 0), i.getBooleanExtra("aac", true), i.getIntExtra("mb", 0)); started?.complete(null) } catch (e: Exception) { started?.complete(e.message ?: "Recording didn't start"); stopSelf() }
        return START_NOT_STICKY
    }
    private fun Recorder_stop() { com.riyadm.flowrivo.actions.Recorder.stop() }
    companion object {
        private var started: CompletableDeferred<String?>? = null
        suspend fun start(s: StepScope, f: java.io.File, source: Int, aac: Boolean, mb: Int) { val c = (s.host as Hub).app; val d = CompletableDeferred<String?>(); started = d; try { c.startForegroundService(Intent(c, RecordService::class.java).putExtra("file", f.path).putExtra("source", source).putExtra("aac", aac).putExtra("mb", mb)) } catch (e: Exception) { s.fail("Android won't let a background app start recording. Open Flowrivo, or allow display over other apps", Need.OVERLAY) }; withTimeoutOrNull(5000) { d.await() }?.let { s.fail(it) } }
        fun stop(c: Context) { com.riyadm.flowrivo.actions.Recorder.stop(); c.stopService(Intent(c, RecordService::class.java)) }
    }
}
