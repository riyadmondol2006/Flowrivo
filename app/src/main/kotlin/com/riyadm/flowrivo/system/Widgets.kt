package com.riyadm.flowrivo.system

import android.appwidget.AppWidgetManager
import android.content.*
import android.os.Build
import android.service.controls.*
import android.service.controls.actions.*
import android.service.controls.templates.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.*
import androidx.glance.action.*
import androidx.glance.appwidget.*
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity as startIntent
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.color.ColorProvider
import androidx.glance.layout.*
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.*
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.ui.IconArt
import com.riyadm.flowrivo.ui.MainActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.drop
import org.json.JSONObject
import java.util.concurrent.Flow

private val DEF = stringPreferencesKey("screen"); private val VARS = stringPreferencesKey("vars"); private val TICK = stringPreferencesKey("tick")
private val ELEMENT = ActionParameters.Key<String>("element"); private val SCREEN = ActionParameters.Key<String>("screen"); private val VALUE = ActionParameters.Key<String>("value"); private val EVENT = ActionParameters.Key<String>("event")

/** A home screen widget drawn from a screen the user designed, or a grid of tasks before one is chosen. */
class FlowWidget : GlanceAppWidget() {
    override val stateDefinition = PreferencesGlanceStateDefinition
    override val sizeMode = SizeMode.Exact
    override suspend fun provideGlance(context: Context, id: GlanceId) { provideContent { GlanceTheme { val p = currentState<Preferences>(); val hub = Hub.orNull; val d = hub?.store?.now?.screens?.firstOrNull { it.id == p[DEF] }; val vars = p[VARS]?.let { s -> JSONObject(s).let { o -> o.keys().asSequence().associateWith { o.getString(it) } } }.orEmpty()
        // Made out here on purpose. Compose skips a block whose own values look the same, and a changed variable isn't one of them.
        val x = hub?.let { Expander(ScopedVars(MemoryVarStore(vars), it.globals, it.builtins::get)) }; val tick = p[TICK]
        Box(GlanceModifier.fillMaxSize().background(GlanceTheme.colors.widgetBackground).cornerRadius(24.dp).padding(12.dp)) { if (hub == null || x == null) Text("Open Flowrivo once") else if (d == null) TaskGrid(hub, tick) else Node(d.root, d, x) } } } }

    @Composable private fun TaskGrid(hub: Hub, @Suppress("UNUSED_PARAMETER") tick: String?) { val t = hub.prefs.shortcutTasks.split(',').mapNotNull { hub.store.now.findTask(it) }.ifEmpty { hub.store.now.tasks.take(8) }
        if (t.isEmpty()) Column(GlanceModifier.fillMaxSize().clickable(startIntent(MainActivity.link(hub.app, "tasks"))), Alignment.CenterVertically, Alignment.CenterHorizontally) { Text("Tap to make your first task", style = TextStyle(GlanceTheme.colors.onSurface, 14.sp)) }
        else LazyColumn(GlanceModifier.fillMaxSize()) { items(t, { it.id.hashCode().toLong() }) { k -> Row(GlanceModifier.fillMaxWidth().padding(8.dp).clickable(actionRunCallback<WidgetTap>(actionParametersOf(VALUE to k.id, EVENT to "run"))), verticalAlignment = Alignment.CenterVertically) { Image(ImageProvider(IconArt.glyph(k.icon, 72, -1)), null, GlanceModifier.size(24.dp), colorFilter = ColorFilter.tint(GlanceTheme.colors.primary)); Spacer(GlanceModifier.width(12.dp)); Text(k.name, style = TextStyle(GlanceTheme.colors.onSurface, 15.sp, FontWeight.Medium), maxLines = 1) } } } }

    @Composable private fun Node(n: UiNode, d: ScreenDef, x: Expander, outer: GlanceModifier = GlanceModifier) {
        fun p(k: String) = n.props[k]?.let { x.expand(it) }.orEmpty()
 n.props["visible"]?.takeIf { it.isNotBlank() }?.let { v -> if (v == "false" || v != "true" && !Conditions.eval(CondText.parse(v), x::expand)) return }
        fun c(k: String) = IconArt.color(p(k))?.let { ColorProvider(Color(it), Color(it)) }
        var m = outer; when { p("width") == "fill" -> m = m.fillMaxWidth(); p("width").toFloatOrNull() != null -> m = m.width(p("width").toFloat().dp) }; when { p("height") == "fill" -> m = m.fillMaxHeight(); p("height").toFloatOrNull() != null -> m = m.height(p("height").toFloat().dp) }
        c("background")?.let { m = m.background(it) }; p("corner").toFloatOrNull()?.let { m = m.cornerRadius(it.dp) }; if (n.events.containsKey("tap") || n.type == "button" || n.type == "iconbutton") m = m.clickable(tap(n, d, "tap")); p("padding").split(',').mapNotNull { it.trim().toFloatOrNull() }.let { q -> if (q.size == 1) m = m.padding(q[0].dp) else if (q.size == 2) m = m.padding(q[0].dp, q[1].dp) }
        val h = when (p("cross")) { "center" -> Alignment.CenterHorizontally; "end" -> Alignment.End; else -> Alignment.Start }; val ink = c("color") ?: GlanceTheme.colors.onSurface; val st = TextStyle(ink, (p("size").toFloatOrNull() ?: 14f).sp, when (p("weight")) { "bold" -> FontWeight.Bold; "medium" -> FontWeight.Medium; else -> null }, textAlign = when (p("align")) { "center" -> TextAlign.Center; "end" -> TextAlign.End; else -> null })
        when (n.type) {
            "row", "wrap" -> Row(m, if (p("arrange") == "center") Alignment.CenterHorizontally else Alignment.Start, Alignment.CenterVertically) { n.children.forEach { Node(it, d, x, if (it.props["flex"].isNullOrBlank()) GlanceModifier else GlanceModifier.defaultWeight()) } }
            "column", "card", "canvas" -> Column(if (n.type == "card") m.background(GlanceTheme.colors.secondaryContainer).cornerRadius(16.dp).padding(12.dp) else m, if (p("arrange") == "center") Alignment.CenterVertically else Alignment.Top, h) { n.children.forEach { Node(it, d, x, if (it.props["flex"].isNullOrBlank()) GlanceModifier else GlanceModifier.defaultWeight()) } }
            "box" -> Box(m, Alignment.Center) { n.children.forEach { Node(it, d, x) } }; "spacer" -> Spacer(m.size((p("size").toFloatOrNull() ?: 8f).dp)); "divider" -> Spacer(m.fillMaxWidth().height(1.dp).background(GlanceTheme.colors.outline))
            "icon", "iconbutton" -> Image(ImageProvider(IconArt.glyph(p("icon"), 96, -1)), p("text").ifEmpty { p("icon") }, m.size((p("size").toFloatOrNull() ?: 28f).dp), colorFilter = ColorFilter.tint(c("color") ?: GlanceTheme.colors.primary))
            "image" -> runCatching { IconArt.picture(Hub.get.app, p("image"), 600) }.getOrNull()?.let { Image(ImageProvider(it), p("text").ifEmpty { null }, m, if (p("fit") == "crop") ContentScale.Crop else ContentScale.Fit) }
            "countdown" -> { val left = Timers.left(p("timer")); if (left?.second != true) Text(left?.let { Timers.clock(it.first) } ?: p("text").ifEmpty { "00:00" }, m, st) else androidx.glance.appwidget.AndroidRemoteViews(android.widget.RemoteViews(Hub.get.app.packageName, when (p("weight")) { "bold" -> com.riyadm.flowrivo.R.layout.countdown_bold; "medium" -> com.riyadm.flowrivo.R.layout.countdown_medium; else -> com.riyadm.flowrivo.R.layout.countdown }).apply {
                setChronometer(com.riyadm.flowrivo.R.id.countdown, android.os.SystemClock.elapsedRealtime() + left.first + /* It rounds down, and everything else here rounds up. */ 999, null, true); setChronometerCountDown(com.riyadm.flowrivo.R.id.countdown, true); setTextViewTextSize(com.riyadm.flowrivo.R.id.countdown, android.util.TypedValue.COMPLEX_UNIT_SP, p("size").toFloatOrNull() ?: 14f); IconArt.color(p("color"))?.let { setTextColor(com.riyadm.flowrivo.R.id.countdown, it) }
                setInt(com.riyadm.flowrivo.R.id.countdown_row, "setGravity", when (p("align")) { "center" -> android.view.Gravity.CENTER_HORIZONTAL; "end" -> android.view.Gravity.END; else -> android.view.Gravity.START })
            }, m) }
            "button" -> Box(m.background(c("background") ?: GlanceTheme.colors.primary).cornerRadius(20.dp).padding(16.dp, 10.dp), Alignment.Center) { Text(p("text"), style = TextStyle(c("color") ?: GlanceTheme.colors.onPrimary, 14.sp, FontWeight.Medium)) }
            "progress" -> { val v = p("value").toFloatOrNull(); val mx = p("max").toFloatOrNull() ?: 100f; if (v == null) LinearProgressIndicator(m.fillMaxWidth()) else LinearProgressIndicator((v / mx).coerceIn(0f, 1f), m.fillMaxWidth()) }
            "switch", "checkbox" -> { val on = truthy(x.expand("%" + cleanName(n.props["var"].orEmpty()))); Row(m.clickable(tap(n, d, "change", "${!on}")), verticalAlignment = Alignment.CenterVertically) { Image(ImageProvider(IconArt.glyph(if (on) "check" else "close", 72, -1)), if (on) "On" else "Off", GlanceModifier.size(24.dp), colorFilter = ColorFilter.tint(if (on) GlanceTheme.colors.primary else GlanceTheme.colors.outline)); Spacer(GlanceModifier.width(8.dp)); Text(p("text"), style = st) } }
            "list" -> LazyColumn(m) { items(Items.parse(n.props["items"].orEmpty(), MemoryVarStore(), x)) { t -> Text(t, GlanceModifier.fillMaxWidth().padding(8.dp).clickable(tap(n, d, "item", t)), style = st, maxLines = 1) } }
            // There is no room for a menu on a home screen.
            "menu" -> {}
            else -> Text(p("text"), m, st)
        }
    }
    private fun tap(n: UiNode, d: ScreenDef, e: String, v: String = "") = actionRunCallback<WidgetTap>(actionParametersOf(ELEMENT to n.id, SCREEN to d.id, EVENT to e, VALUE to v))
}
class WidgetTap : ActionCallback { override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
    val hub = Hub.orNull ?: return; val v = parameters[VALUE].orEmpty(); if (parameters[EVENT] == "run") { hub.runTask(v, source = "Widget"); return }
    val d = hub.store.now.screen(parameters[SCREEN].orEmpty()) ?: return; val n = d.root.walk().firstOrNull { it.id == parameters[ELEMENT] } ?: return; val e = parameters[EVENT].orEmpty(); hub.signals.widgetClicks.tryEmit(n.name); com.riyadm.flowrivo.screens.LiveScreen(hub, d, emptyMap()).apply { n.props["var"]?.let { if (e == "change") setVar(it, v) }; act(n, e, v) }; Widgets.refresh(hub, glanceId)
} }
class FlowWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = FlowWidget() }

object Widgets {
    private val NAME = Regex("%([A-Za-z][A-Za-z0-9_]*)")
    /** Draws a widget again when a variable on it changes. Looks at most once a second, and not at all without widgets. */
    fun follow(hub: Hub) = hub.scope.launch {
        val shown = HashMap<GlanceId, Map<String, String?>>(); val m = AppWidgetManager.getInstance(hub.app); val me = ComponentName(hub.app, FlowWidgetReceiver::class.java)
        hub.globals.version.collect {
            delay(1000); if (runCatching { m.getAppWidgetIds(me).isEmpty() }.getOrDefault(true)) return@collect
            runCatching { GlanceAppWidgetManager(hub.app).getGlanceIds(FlowWidget::class.java).forEach { id ->
                var screen: String? = null; updateAppWidgetState(hub.app, id) { screen = it[DEF] }
                val d = hub.store.now.screens.firstOrNull { it.id == screen } ?: return@forEach
                val now = NAME.findAll(FlowrivoJson.encodeToString(UiNode.serializer(), d.root)).map { it.groupValues[1] }.filter(::isGlobalName).toSet().associateWith { hub.globals.get(it) }
                val was = shown.put(id, now); if (was != null && was != now || was == null && now.isNotEmpty()) refresh(hub, id)
            } }
        }
    }
    /** Countdowns on widgets run by themselves, but not across a start, a pause or the end. */
    fun followTimers(hub: Hub) = hub.scope.launch {
        Timers.changed.drop(1).collect { runCatching { GlanceAppWidgetManager(hub.app).getGlanceIds(FlowWidget::class.java).forEach { id ->
            var screen: String? = null; updateAppWidgetState(hub.app, id) { screen = it[DEF] }
            if (hub.store.now.screens.firstOrNull { it.id == screen }?.root?.walk()?.any { it.type == "countdown" } == true) refresh(hub, id)
        } } }
    }
    suspend fun refresh(hub: Hub, id: GlanceId) { updateAppWidgetState(hub.app, id) { it[TICK] = "${System.nanoTime()}" }; FlowWidget().update(hub.app, id) }
    suspend fun assign(c: Context, appWidgetId: Int, screen: String?) { val id = GlanceAppWidgetManager(c).getGlanceIdBy(appWidgetId); updateAppWidgetState(c, id) { if (screen == null) it.remove(DEF) else it[DEF] = screen }; FlowWidget().update(c, id) }
    suspend fun update(hub: Hub, d: ScreenDef, vars: Map<String, String>, add: Boolean) {
        val c = hub.app; val ids = GlanceAppWidgetManager(c).getGlanceIds(FlowWidget::class.java); var n = 0
        ids.forEach { id -> var mine = false; updateAppWidgetState(c, id) { if (it[DEF] == d.id) { mine = true; it[VARS] = JSONObject(vars).toString(); it[TICK] = "${System.nanoTime()}" } }; if (mine) { FlowWidget().update(c, id); n++ } }
        if (n == 0) { if (!add) throw StepFailure("No widget on your home screen shows \"${d.name}\""); if (!AppWidgetManager.getInstance(c).isRequestPinAppWidgetSupported) throw StepFailure("Add a Flowrivo widget to your home screen first"); val p = android.app.PendingIntent.getBroadcast(c, d.id.hashCode(), Intent(c, WidgetPinned::class.java).putExtra("screen", d.id), android.app.PendingIntent.FLAG_MUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT); AppWidgetManager.getInstance(c).requestPinAppWidget(ComponentName(c, FlowWidgetReceiver::class.java), null, p) }
    }
}
class WidgetPinned : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { val id = i.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0); val s = i.getStringExtra("screen"); if (id != 0) Hub.orNull?.scope?.launch { delay(500); Widgets.assign(c, id, s) } } }

/** Switches and sliders in Android's Device controls. */
object DeviceControls {
    data class Def(val id: String, val type: String, val title: String, val subtitle: String, val icon: String, val command: String, val on: Boolean, val min: Float, val max: Float, val value: Float, val step: Float, val locked: Boolean, val format: String = "%.0f")
    val feeds = java.util.concurrent.CopyOnWriteArrayList<ControlFeed>()
    private fun sp(h: Hub) = h.app.getSharedPreferences("controls", 0)
    fun set(h: Hub, d: Def?, id: String) { val e = sp(h).edit(); if (d == null) e.remove(id) else e.putString(id, JSONObject().put("t", d.type).put("n", d.title).put("s", d.subtitle).put("i", d.icon).put("c", d.command).put("o", d.on).put("a", d.min.toDouble()).put("b", d.max.toDouble()).put("v", d.value.toDouble()).put("p", d.step.toDouble()).put("l", d.locked).put("f", d.format).toString()); e.apply(); if (d != null && Build.VERSION.SDK_INT >= 30) feeds.forEach { f -> if (id in f.ids) f.send(ControlsHost.build(h.app, d)) } }
    fun all(h: Hub): List<Def> = sp(h).all.mapNotNull { (k, v) -> runCatching { JSONObject(v as String).let { Def(k, it.getString("t"), it.getString("n"), it.getString("s"), it.getString("i"), it.getString("c"), it.getBoolean("o"), it.getDouble("a").toFloat(), it.getDouble("b").toFloat(), it.getDouble("v").toFloat(), it.getDouble("p").toFloat(), it.getBoolean("l"), it.optString("f", "%.0f")) } }.getOrNull() }
}
/** Hands controls to the system one at a time, as it asks for them. Java's own class for this only came with Android 13. */
@androidx.annotation.RequiresApi(30)
class ControlFeed(val ids: List<String>, private val begin: (ControlFeed) -> Unit, private val end: (ControlFeed) -> Unit = {}) : Flow.Publisher<Control>, Flow.Subscription {
    private val todo = ArrayDeque<Control>(); private var to: Flow.Subscriber<in Control>? = null; private var asked = 0L; private var closed = false; private var busy = false
    override fun subscribe(s: Flow.Subscriber<in Control>) { synchronized(this) { to = s }; s.onSubscribe(this); begin(this) }
    override fun request(n: Long) { synchronized(this) { asked = if (asked + n < 0) Long.MAX_VALUE else asked + n }; pump() }
    override fun cancel() { synchronized(this) { to = null; todo.clear() }; end(this) }
    fun send(c: Control) { synchronized(this) { if (to == null || closed) return; todo.addLast(c) }; pump() }
    fun close() { synchronized(this) { closed = true }; pump() }
    private fun pump() {
        while (true) {
            val (s, c) = synchronized(this) {
                val s = to; if (busy || s == null) return
                if (todo.isNotEmpty() && asked > 0) { asked--; busy = true; s to todo.removeFirst() } else if (closed && todo.isEmpty()) { to = null; s to null } else return
            }
            if (c == null) { s.onComplete(); end(this); return }
            try { s.onNext(c) } finally { synchronized(this) { busy = false } }
        }
    }
}
@androidx.annotation.RequiresApi(30)
class ControlsHost : ControlsProviderService() {
    override fun createPublisherForAllAvailable(): Flow.Publisher<Control> = ControlFeed(emptyList(), { p -> Hub.orNull?.let { h -> DeviceControls.all(h).forEach { d -> p.send(Control.StatelessBuilder(d.id, open(this)).setTitle(d.title).setSubtitle(d.subtitle).setCustomIcon(IconArt.icon(this, d.icon)).build()) } }; p.close() })
    override fun createPublisherFor(ids: MutableList<String>): Flow.Publisher<Control> = ControlFeed(ids.toList(), { p -> DeviceControls.feeds += p; Hub.orNull?.let { h -> DeviceControls.all(h).filter { it.id in ids }.forEach { p.send(build(this, it)) } } }, { p -> DeviceControls.feeds -= p })
    override fun performControlAction(id: String, a: ControlAction, done: java.util.function.Consumer<Int>) {
        val h = Hub.orNull ?: return done.accept(ControlAction.RESPONSE_FAIL); val d = DeviceControls.all(h).firstOrNull { it.id == id } ?: return done.accept(ControlAction.RESPONSE_FAIL); done.accept(ControlAction.RESPONSE_OK)
        val (n, v) = when (a) { is BooleanAction -> d.copy(on = a.newState) to "${a.newState}"; is FloatAction -> d.copy(value = a.newValue) to Maths.format(a.newValue.toDouble()); else -> d to "tap" }; DeviceControls.set(h, n, id); h.signals.controls.tryEmit(mapOf("control_id" to id, "control_value" to v)); if (d.command.isNotBlank()) h.signals.commands.tryEmit("${d.command}=:=$v" to "Device control")
    }
    companion object {
        fun open(c: Context) = android.app.PendingIntent.getActivity(c, 0, MainActivity.link(c, "home"), android.app.PendingIntent.FLAG_IMMUTABLE)
        fun build(c: Context, d: DeviceControls.Def): Control { val r = RangeTemplate("r", d.min, d.max.coerceAtLeast(d.min + 1), d.value.coerceIn(d.min, d.max.coerceAtLeast(d.min + 1)), d.step.coerceAtLeast(.01f), d.format); val b = ControlButton(d.on, d.title); return Control.StatefulBuilder(d.id, open(c)).setTitle(d.title).setSubtitle(d.subtitle).setCustomIcon(IconArt.icon(c, d.icon)).setStatus(Control.STATUS_OK).setControlTemplate(when (d.type) { "toggle" -> ToggleTemplate("t", b); "range" -> r; "toggle_range" -> ToggleRangeTemplate("tr", b, r); else -> StatelessTemplate("s") }).apply { if (Build.VERSION.SDK_INT >= 33) setAuthRequired(!d.locked) }.build() }
    }
}

/** QR and barcodes, read and made on the phone. */
object Codes {
    fun read(b: android.graphics.Bitmap): Pair<String, String>? { val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height); return decode(com.google.zxing.RGBLuminanceSource(b.width, b.height, px)) }
    fun decode(s: com.google.zxing.LuminanceSource): Pair<String, String>? { val r = com.google.zxing.MultiFormatReader().apply { setHints(mapOf(com.google.zxing.DecodeHintType.TRY_HARDER to true)) }; for (t in listOf(s, s.invert())) runCatching { r.decodeWithState(com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(t))) }.getOrNull()?.let { return it.text to it.barcodeFormat.name.lowercase() }; return null }
    fun make(t: String, px: Int): android.graphics.Bitmap { val m = try { com.google.zxing.qrcode.QRCodeWriter().encode(t, com.google.zxing.BarcodeFormat.QR_CODE, px, px, mapOf(com.google.zxing.EncodeHintType.CHARACTER_SET to "UTF-8", com.google.zxing.EncodeHintType.MARGIN to 2)) } catch (e: com.google.zxing.WriterException) { throw StepFailure("That's too much text for one QR code") }; val a = IntArray(m.width * m.height) { if (m.get(it % m.width, it / m.width)) 0xFF000000.toInt() else -1 }; return android.graphics.Bitmap.createBitmap(a, m.width, m.height, android.graphics.Bitmap.Config.ARGB_8888) }
}
