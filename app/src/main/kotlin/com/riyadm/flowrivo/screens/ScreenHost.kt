package com.riyadm.flowrivo.screens

import androidx.activity.setViewTreeOnBackPressedDispatcherOwner
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.*
import androidx.savedstate.*
import com.riyadm.flowrivo.*
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.system.ScreenEvent
import com.riyadm.flowrivo.ui.FlowrivoTheme
import com.riyadm.flowrivo.ui.lightBars
import com.riyadm.flowrivo.ui.prompt.overLock
import kotlinx.coroutines.*
import java.util.concurrent.ConcurrentHashMap

/** A screen that's showing right now, with everything tasks have changed on it. */
class LiveScreen(private val hub: Hub, first: ScreenDef, vars: Map<String, String>, /** In the designer nothing runs and nothing outside the page changes. */ val design: Boolean = false, /** The variables of the task that opened it, when both work on the same ones. */ private val shared: MemoryVarStore? = null) {
    var def by mutableStateOf(first); private set
    val overrides: SnapshotStateMap<String, Map<String, String>> = mutableStateMapOf()
    val locals: SnapshotStateMap<String, String> = mutableStateMapOf<String, String>().apply { putAll(vars) }
    val result = CompletableDeferred<String?>()
    /** Done once its window is there, or it closed before it got one. */
    internal val up = CompletableDeferred<Unit>().also { u -> result.invokeOnCompletion { u.complete(Unit) } }
    /** Up to Android 9, a window from an app in the background only comes five seconds after Home was pressed. What a task does next needs it on screen. */
    internal suspend fun shown() { withTimeoutOrNull(6_000) { up.await() } }
    internal var onClose: () -> Unit = {}
    internal var onMove: (String, String, String, String) -> Unit = { _, _, _, _ -> }
    /** Told when a text box or web page wants the keyboard, which a floating panel has to ask Android for. */
    internal var typing: (on: Boolean, lift: Boolean) -> Unit = { _, _ -> }
    /** Where each element is on the designer's preview, and the one being worked on. */
    internal val places = HashMap<String, androidx.compose.ui.geometry.Rect>(); internal var picked by mutableStateOf("")
    /** Somebody is typing into one of its text boxes, so letters belong there. */
    internal var writing = false
    private val main = CoroutineScope(Dispatchers.Main.immediate)
    init { shared?.watch { n -> main.launch { mirror(n) } }?.let { off -> result.invokeOnCompletion { off() } } }
    /** What the task changed shows up here. [locals] is what the page is drawn from. */
    private fun mirror(n: String) { val s = shared ?: return
        if (n.endsWith("()")) { val b = n.dropLast(2); locals.keys.filter { it.startsWith(b) && it.drop(b.length).toIntOrNull() != null }.forEach { locals.remove(it) }; s.array(b).forEach { (i, v) -> locals["$b$i"] = v } }
        else s.get(n).let { if (it == null) locals.remove(n) else locals[n] = it }
    }
    /** The designer shows each edit without starting maps, pages and videos over. */
    internal fun redraw(d: ScreenDef) { if (def != d) def = d }

    // Commands such as "play" or "add a pin" each count, unlike properties where only the last value matters.
    private val sent: SnapshotStateMap<String, List<String>> = mutableStateMapOf(); private val taken = HashMap<String, Int>()
    fun orders(n: UiNode, k: String): List<String> = sent["${n.name.ifEmpty { n.id }}/$k"].orEmpty()
    /** The ones nobody has carried out yet. Turning the phone must not play or load everything again. */
    fun take(n: UiNode, k: String): List<String> { val l = orders(n, k); val i = taken["${n.id}/$k"] ?: 0; taken["${n.id}/$k"] = l.size; return l.drop(i) }

    /** The screen's own variables, with the global ones behind them. */
    val store: VarStore = object : VarStore {
        override fun get(name: String) = if (design && name in locals) locals[name] else if (isGlobalName(name)) hub.globals.get(name) ?: hub.builtins.get(name) else if (shared != null) shared.get(name) else locals[name]
        override fun set(name: String, value: String?) = setVar(name, value)
        override fun array(name: String) = if (isGlobalName(name)) hub.globals.array(name) else if (shared != null) shared.array(name) else locals.filterKeys { it.startsWith(name) && it.drop(name.length).toIntOrNull() != null }.mapKeys { it.key.drop(name.length).toInt() }.toSortedMap()
        override fun setArray(name: String, values: List<String>?) { if (isGlobalName(name)) hub.globals.setArray(name, values) else if (shared != null) shared.setArray(name, values) else main.launch { locals.keys.filter { it.startsWith(name) && it.drop(name.length).toIntOrNull() != null }.forEach { locals.remove(it) }; values.orEmpty().forEachIndexed { i, v -> locals["$name${i + 1}"] = v } } }
        override fun names() = locals.keys + hub.globals.names()
    }
    /** [over] is what only one row of a list has, such as its text. */
    fun expander(over: Map<String, String> = emptyMap()) = Expander(if (over.isEmpty()) store else object : VarStore by store { override fun get(name: String) = over[name] ?: store.get(name) })
    fun setVar(n: String, v: String?) { val k = cleanName(n); if (k.isEmpty()) return; if (isGlobalName(k) && !design) hub.globals.set(k, v) else if (shared != null) shared.set(k, v) else if (v == null) locals.remove(k) else locals[k] = v }
    fun vars(m: Map<String, String>) { if (shared != null) m.forEach { (k, v) -> shared.set(k, v) } else main.launch { locals.putAll(m) } }
    fun props(n: UiNode): Map<String, String> = n.props + overrides[n.name.ifEmpty { n.id }].orEmpty() + overrides[n.id].orEmpty()
    fun set(el: String, k: String, v: String) { main.launch { def.root.walk().filter { it.id == el || Matching.matches(el, it.name) }.forEach { n -> val key = n.name.ifEmpty { n.id }; if (k in ORDERS) sent["$key/$k"] = orders(n, k) + v; if (k == "text" || k == "value") n.props["var"]?.let { setVar(it, v) }; overrides[key] = overrides[key].orEmpty() + (k to v) } } }
    fun get(el: String, k: String): String? { val n = def.root.walk().firstOrNull { it.id == el || it.name == el } ?: throw StepFailure("\"${def.name}\" has no element called \"$el\""); val p = props(n); if (k == "value") return p["var"]?.let { expander().expand("%" + cleanName(it)).takeIf { s -> !s.startsWith("%") } } ?: p["value"] ?: p["text"]?.let { expander().expand(it) }; return p[k]?.let { expander().expand(it) } }
    fun add(n: UiNode, parent: String?) { main.launch { val p = def.root.walk().firstOrNull { it.name == parent || it.id == parent } ?: def.root; def = def.copy(root = def.root.replace(p.id) { it.copy(children = it.children + n) } ?: def.root) } }
    fun remove(el: String) { main.launch { def.root.walk().filter { it.name == el || it.id == el }.toList().forEach { n -> if (n.id != def.root.id) def = def.copy(root = def.root.replace(n.id) { null } ?: def.root) } } }
    fun fire(el: String, event: String, value: String) { def.root.walk().firstOrNull { it.name == el || it.id == el }?.let { act(it, event, value) } }
    fun move(x: String, y: String, w: String, h: String) = onMove(x, y, w, h)
    fun close(r: String?) { if (result.complete(r)) main.launch { onClose() } }

    /**
     * Runs whatever the designer attached to [event] on this element. [more] are details only this kind of event has.
     * True when nothing else should come of it, as for a key the phone mustn't see or a link that isn't followed.
     */
    fun act(n: UiNode, event: String, value: String = "", more: Map<String, String> = emptyMap()): Boolean {
        if (design) return false
        hub.signals.screenEvents.tryEmit(ScreenEvent(def.name, n.name.ifEmpty { n.id }, event, value)); val e = n.events[event] ?: return false; val x = expander()
        if (e.only.isNotBlank()) { val p = x.expand(e.only.trim()); if (!Matching.matches(p, value) && more["key_code"]?.let { Matching.matches(p, it) } != true) return false }
        fun t(s: String) = x.expand(s.replace("%value", value.replace("%", "\\%")))
        if (e.setVar.isNotBlank()) setVar(e.setVar, t(e.setValue)); if (e.command.isNotBlank()) hub.signals.commands.tryEmit(t(e.command) to def.name)
        val about = mapOf("value" to value, "element" to n.name, "screen" to def.name, "event" to event) + more
        hub.store.now.task(e.taskId)?.let { hub.launch(if (shared == null) RunRequest(it, locals.toMap() + about, "Screen ${def.name}") else RunRequest(it, about, "Screen ${def.name}", shared = shared)) }; if (e.close) close(value.ifEmpty { n.name })
        return e.hold
    }

    private val held = HashSet<Int>()
    /** A key pressed on this page, by the name Android gives it: `volume_up`, `a`, `enter`. Back has its own way in, since newer phones send no key for it. True when the phone mustn't act on it. */
    internal fun key(e: KeyEvent, page: View?): Boolean {
        val c = e.keyCode; if (c == KeyEvent.KEYCODE_BACK) return false
        if (e.action == KeyEvent.ACTION_UP) return held.remove(c)
        if (e.action != KeyEvent.ACTION_DOWN || e.repeatCount > 0) return c in held
        if ((writing || page is android.webkit.WebView) && (e.isPrintingKey || c in EDITING)) return false
        return act(def.root, "key", KeyEvent.keyCodeToString(c).removePrefix("KEYCODE_").lowercase(), mapOf("key_code" to "$c")).also { if (it) held += c }
    }
    /** Back was pressed. */
    internal fun leave() {
        if (act(def.root, "key", "back", mapOf("key_code" to "4"))) return
        act(def.root, "back"); if (props(def.root)["lockBack"] != "true") close(null)
    }
    private companion object {
        val ORDERS = setOf("web", "map", "video", "focus")
        /** Keys that change text or move the cursor. While somebody types they're part of that. */
        val EDITING = setOf(KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END, KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT, KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT, KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT, KeyEvent.KEYCODE_CAPS_LOCK)
    }
}

/** Everything Compose expects an activity to provide, for windows that have none. */
class WindowOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner, androidx.activity.OnBackPressedDispatcherOwner {
    private val reg = LifecycleRegistry(this); private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = reg; override val savedStateRegistry get() = saved.savedStateRegistry; override val viewModelStore = ViewModelStore()
    override val onBackPressedDispatcher = androidx.activity.OnBackPressedDispatcher()
    init { saved.performRestore(null); reg.currentState = Lifecycle.State.RESUMED }
    fun attach(v: View) { v.setViewTreeLifecycleOwner(this); v.setViewTreeSavedStateRegistryOwner(this); v.setViewTreeViewModelStoreOwner(this); v.setViewTreeOnBackPressedDispatcherOwner(this) }
    fun end() { reg.currentState = Lifecycle.State.DESTROYED; viewModelStore.clear() }
}

class ScreenHost(private val ctx: Context, private val hub: Hub) {
    private val open = ConcurrentHashMap<String, LiveScreen>()
    fun live(ref: String): LiveScreen? = hub.store.now.screen(ref)?.let { open[it.id] } ?: open.values.firstOrNull { it.def.name.equals(ref, true) }
    internal fun byKey(id: String) = open[id]

    private val gate = kotlinx.coroutines.sync.Mutex()
    suspend fun show(d: ScreenDef, mode: ScreenMode, vars: Map<String, String>, x: String, y: String, w: String, h: String, block: Boolean, drag: Boolean, closeMs: Long?, locked: Boolean = false, /** The opening task's variables, to work on together. */ share: MemoryVarStore? = null, fail: (String, Need?) -> Nothing): Deferred<String?> {
        // One at a time: two tasks showing the same screen together would leave a floating copy that nothing can close.
        gate.lock(); val live = try {
        open[d.id]?.let { it.close(null); delay(60) }
        if (!Settings.canDrawOverlays(ctx) && (mode == ScreenMode.OVERLAY || !AppState.visible)) fail("Allow Flowrivo to display over other apps to show screens", Need.OVERLAY)
        val l = LiveScreen(hub, d, vars, shared = share); open[d.id] = l; l.result.invokeOnCompletion { open.remove(d.id, l) }
        if (closeMs != null) hub.scope.launch { l.shown(); delay(closeMs); l.close(null) }
        try { withContext(Dispatchers.Main) { if (mode == ScreenMode.OVERLAY || mode == ScreenMode.WIDGET) overlay(l, x, y, w, h, block, drag).also { l.up.complete(Unit) } else ctx.startActivity(Intent(ctx, if (mode == ScreenMode.FULLSCREEN || mode == ScreenMode.DREAM) PageActivity::class.java else ScreenActivity::class.java).putExtra("id", d.id).putExtra("mode", mode.name).putExtra("locked", locked).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)) } } catch (e: WindowManager.BadTokenException) { l.result.complete(null); fail("Android wouldn't show the screen. Allow Flowrivo to display over other apps", Need.OVERLAY) } catch (e: Throwable) { l.result.complete(null); throw e }
        l.act(d.root, "open"); l
        } finally { gate.unlock() }
        live.shown(); return live.result
    }
    fun view(c: Context, d: ScreenDef): View { val l = LiveScreen(hub, d, emptyMap()); val o = WindowOwner(); return FrameLayout(c).apply { o.attach(this); addView(ComposeView(c).apply { o.attach(this); setContent { FlowrivoTheme(hub.prefs, forceDark = true) { Surface(Modifier.fillMaxSize(), color = androidx.compose.ui.graphics.Color.Black, contentColor = MaterialTheme.colorScheme.onBackground) { Box(Modifier.safeDrawingPadding()) { ScreenBody(l) } } } } }); addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener { override fun onViewAttachedToWindow(v: View) {} override fun onViewDetachedFromWindow(v: View) = o.end() }) } }

    private fun overlay(l: LiveScreen, x: String, y: String, w: String, h: String, block: Boolean, drag: Boolean) = Panel(ctx, hub, l, block, drag).show(x, y, w, h)
}

/** Full pages get a window of their own that isn't see-through, so nothing behind it has to be drawn and videos and web pages show on every Android version. */
class PageActivity : ScreenActivity()
open class ScreenActivity : ComponentActivity() {
    /** Held on to, because by the time this window is gone the same screen may already be showing again in a new one. */
    private var mine: LiveScreen? = null
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); if (intent.getBooleanExtra("locked", false)) overLock(); enableEdgeToEdge(); val hub = Hub.get; val l = hub.screens.byKey(intent.getStringExtra("id").orEmpty()) ?: return finish(); mine = l; l.up.complete(Unit); val mode = ScreenMode.valueOf(intent.getStringExtra("mode") ?: "DIALOG"); l.onClose = { l.act(l.def.root, "close"); finish() }
        // Before Android 9 a new window gives its first text field the focus, and the keyboard comes up over half the page. This takes it instead.
        calm(window)
        setContent { FlowrivoTheme(hub.prefs) {
            BackHandler { l.leave() }
            when (mode) {
                ScreenMode.FULLSCREEN, ScreenMode.DREAM -> { val back = pageColor(l); val v = androidx.compose.ui.platform.LocalView.current
                    if (back != null) SideEffect { lightBars(window, v, back.luminance() > .5f) }
                    Surface(Modifier.fillMaxSize(), color = back ?: MaterialTheme.colorScheme.background) { Box(Modifier.safeDrawingPadding()) { ScreenBody(l) } } }
                ScreenMode.SHEET -> ModalBottomSheet({ l.leave() }, sheetState = rememberModalBottomSheetState(true) { it != SheetValue.Hidden || l.props(l.def.root)["lockBack"] != "true" }) { com.riyadm.flowrivo.ui.widgets.Calm(); Keys(l); Box(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) { ScreenBody(l) } }
                else -> { com.riyadm.flowrivo.ui.widgets.Shade(); Dialog({ l.leave() }, DialogProperties(usePlatformDefaultWidth = false)) { val v = androidx.compose.ui.platform.LocalView.current; remember(v) { (v.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let(::calm); v }; Keys(l); Surface(Modifier.padding(24.dp).widthIn(max = 480.dp), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) { Box(Modifier.verticalScroll(rememberScrollState())) { ScreenBody(l) } } } }
            }
        } }
    }
    @android.annotation.SuppressLint("RestrictedApi") override fun dispatchKeyEvent(e: KeyEvent) = mine?.key(e, currentFocus) == true || super.dispatchKeyEvent(e)
    override fun onDestroy() { super.onDestroy(); if (isFinishing) mine?.close(null) }
}

/** A page's own background goes all the way to the edges, also when the page was drawn for a smaller phone. */
@Composable private fun pageColor(l: LiveScreen): Color? { val g by Hub.get.globals.version.collectAsState(); return themeColor(remember(g, l.locals.toMap(), l.props(l.def.root)["background"]) { l.expander().expand(l.props(l.def.root)["background"].orEmpty()) })?.takeIf { it.alpha == 1f } }

/** Dialogs and sheets have a window of their own, and keys go there instead of to the page behind. */
@Composable private fun Keys(l: LiveScreen) { val v = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(v) {
        val w = (v.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window; val was = w?.callback
        if (was != null) w.callback = object : android.view.Window.Callback by was {
            override fun dispatchKeyEvent(e: KeyEvent) = l.key(e, w.currentFocus) || was.dispatchKeyEvent(e)
            // Methods with a body of their own in the interface aren't handed on by themselves.
            override fun onProvideKeyboardShortcuts(d: MutableList<android.view.KeyboardShortcutGroup>?, m: android.view.Menu?, id: Int) = was.onProvideKeyboardShortcuts(d, m, id)
            override fun onPointerCaptureChanged(on: Boolean) = was.onPointerCaptureChanged(on)
        }
        onDispose { if (was != null) w.callback = was }
    }
}

/** Before Android 9 a new window gives its first text field the focus, and the keyboard comes up with it. This lets the window itself take it. */
internal fun calm(w: android.view.Window) { if (Build.VERSION.SDK_INT < 28) (w.decorView as? android.view.ViewGroup)?.apply { isFocusable = true; isFocusableInTouchMode = true; descendantFocusability = android.view.ViewGroup.FOCUS_BEFORE_DESCENDANTS; defaultFocusHighlightEnabled = false } }
