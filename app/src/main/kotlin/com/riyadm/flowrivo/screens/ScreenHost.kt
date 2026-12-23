package com.riyadm.flowrivo.screens

import androidx.activity.setViewTreeOnBackPressedDispatcherOwner
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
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
import com.riyadm.flowrivo.ui.prompt.overLock
import kotlinx.coroutines.*
import java.util.concurrent.ConcurrentHashMap

/** A screen that's showing right now, with everything tasks have changed on it. */
class LiveScreen(private val hub: Hub, first: ScreenDef, vars: Map<String, String>) {
    var def by mutableStateOf(first); private set
    val overrides: SnapshotStateMap<String, Map<String, String>> = mutableStateMapOf()
    val locals: SnapshotStateMap<String, String> = mutableStateMapOf<String, String>().apply { putAll(vars) }
    val result = CompletableDeferred<String?>()
    internal var onClose: () -> Unit = {}
    internal var onMove: (String, String, String, String) -> Unit = { _, _, _, _ -> }
    private val main = CoroutineScope(Dispatchers.Main.immediate)

    /** The screen's own variables, with the global ones behind them. */
    val store: VarStore = object : VarStore {
        override fun get(name: String) = if (isGlobalName(name)) hub.globals.get(name) ?: hub.builtins.get(name) else locals[name]
        override fun set(name: String, value: String?) = setVar(name, value)
        override fun array(name: String) = if (isGlobalName(name)) hub.globals.array(name) else locals.filterKeys { it.startsWith(name) && it.drop(name.length).toIntOrNull() != null }.mapKeys { it.key.drop(name.length).toInt() }.toSortedMap()
        override fun setArray(name: String, values: List<String>?) { if (isGlobalName(name)) hub.globals.setArray(name, values) else main.launch { locals.keys.filter { it.startsWith(name) && it.drop(name.length).toIntOrNull() != null }.forEach { locals.remove(it) }; values.orEmpty().forEachIndexed { i, v -> locals["$name${i + 1}"] = v } } }
        override fun names() = locals.keys + hub.globals.names()
    }
    fun expander() = Expander(store)
    fun setVar(n: String, v: String?) { val k = cleanName(n); if (k.isEmpty()) return; if (isGlobalName(k)) hub.globals.set(k, v) else if (v == null) locals.remove(k) else locals[k] = v }
    fun vars(m: Map<String, String>) { main.launch { locals.putAll(m) } }
    fun props(n: UiNode): Map<String, String> = n.props + overrides[n.name.ifEmpty { n.id }].orEmpty() + overrides[n.id].orEmpty()
    fun set(el: String, k: String, v: String) { main.launch { def.root.walk().filter { it.id == el || Matching.matches(el, it.name) }.forEach { n -> val key = n.name.ifEmpty { n.id }; if (k == "text" || k == "value") n.props["var"]?.let { setVar(it, v) }; overrides[key] = overrides[key].orEmpty() + (k to v) } } }
    fun get(el: String, k: String): String? { val n = def.root.walk().firstOrNull { it.id == el || it.name == el } ?: throw StepFailure("\"${def.name}\" has no element called \"$el\""); val p = props(n); if (k == "value") return p["var"]?.let { expander().expand("%" + cleanName(it)).takeIf { s -> !s.startsWith("%") } } ?: p["value"] ?: p["text"]?.let { expander().expand(it) }; return p[k]?.let { expander().expand(it) } }
    fun add(n: UiNode, parent: String?) { main.launch { val p = def.root.walk().firstOrNull { it.name == parent || it.id == parent } ?: def.root; def = def.copy(root = def.root.replace(p.id) { it.copy(children = it.children + n) } ?: def.root) } }
    fun remove(el: String) { main.launch { def.root.walk().filter { it.name == el || it.id == el }.toList().forEach { n -> if (n.id != def.root.id) def = def.copy(root = def.root.replace(n.id) { null } ?: def.root) } } }
    fun fire(el: String, event: String, value: String) { def.root.walk().firstOrNull { it.name == el || it.id == el }?.let { act(it, event, value) } }
    fun move(x: String, y: String, w: String, h: String) = onMove(x, y, w, h)
    fun close(r: String?) { if (result.complete(r)) main.launch { onClose() } }

    /** Runs whatever the designer attached to [event] on this element. */
    fun act(n: UiNode, event: String, value: String = "") {
        hub.signals.screenEvents.tryEmit(ScreenEvent(def.name, n.name.ifEmpty { n.id }, event, value)); val e = n.events[event] ?: return; val x = expander()
        fun t(s: String) = x.expand(s.replace("%value", value.replace("%", "\\%")))
        if (e.setVar.isNotBlank()) setVar(e.setVar, t(e.setValue)); if (e.command.isNotBlank()) hub.signals.commands.tryEmit(t(e.command) to def.name)
        hub.store.now.task(e.taskId)?.let { hub.launch(RunRequest(it, locals.toMap() + mapOf("value" to value, "element" to n.name, "screen" to def.name, "event" to event), "Screen ${def.name}")) }; if (e.close) close(value.ifEmpty { n.name })
    }
}

/** Lifecycle pieces that Compose expects from an activity, for windows that don't have one. */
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
    suspend fun show(d: ScreenDef, mode: ScreenMode, vars: Map<String, String>, x: String, y: String, w: String, h: String, block: Boolean, drag: Boolean, closeMs: Long?, locked: Boolean = false, fail: (String, Need?) -> Nothing): Deferred<String?> {
        // One at a time: two tasks showing the same screen together would leave a floating copy that nothing can close.
        gate.lock(); try {
        open[d.id]?.let { it.close(null); delay(60) }
        if (!Settings.canDrawOverlays(ctx) && (mode == ScreenMode.OVERLAY || !AppState.visible)) fail("Allow Flowrivo to display over other apps to show screens", Need.OVERLAY)
        val l = LiveScreen(hub, d, vars); open[d.id] = l; l.result.invokeOnCompletion { open.remove(d.id, l) }
        if (closeMs != null) hub.scope.launch { delay(closeMs); l.close(null) }
        try { withContext(Dispatchers.Main) { if (mode == ScreenMode.OVERLAY || mode == ScreenMode.WIDGET) overlay(l, x, y, w, h, block, drag) else ctx.startActivity(Intent(ctx, ScreenActivity::class.java).putExtra("id", d.id).putExtra("mode", mode.name).putExtra("locked", locked).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)) } } catch (e: WindowManager.BadTokenException) { l.result.complete(null); fail("Android wouldn't show the screen. Allow Flowrivo to display over other apps", Need.OVERLAY) } catch (e: Throwable) { l.result.complete(null); throw e }
        l.act(d.root, "open"); return l.result
        } finally { gate.unlock() }
    }
    fun view(c: Context, d: ScreenDef): View { val l = LiveScreen(hub, d, emptyMap()); val o = WindowOwner(); return FrameLayout(c).apply { o.attach(this); addView(ComposeView(c).apply { o.attach(this); setContent { FlowrivoTheme(hub.prefs, forceDark = true) { ScreenBody(l) } } }); addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener { override fun onViewAttachedToWindow(v: View) {} override fun onViewDetachedFromWindow(v: View) = o.end() }) } }

    @SuppressLint("ClickableViewAccessibility")
    private fun overlay(l: LiveScreen, x: String, y: String, w: String, h: String, block: Boolean, drag: Boolean) {
        val wm = ctx.getSystemService(WindowManager::class.java); val m = ctx.resources.displayMetrics
        fun size(s: String, full: Int) = s.trim().let { t -> when { t.isEmpty() -> WindowManager.LayoutParams.WRAP_CONTENT; t.endsWith("%") -> (full * (t.dropLast(1).toFloatOrNull() ?: 100f) / 100).toInt(); else -> ((t.toFloatOrNull() ?: 0f) * m.density).toInt() } }
        val lp = WindowManager.LayoutParams(size(w, m.widthPixels), size(h, m.heightPixels), com.riyadm.flowrivo.system.Overlays.type, WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or if (block) 0 else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; if (block) { flags = flags and WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL.inv() } }
        val owner = WindowOwner()
        val root = object : FrameLayout(ctx) { private var sx = 0f; private var sy = 0f; private var ox = 0; private var oy = 0; private var moving = false; private val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop
            override fun onInterceptTouchEvent(e: MotionEvent): Boolean { if (!drag) return false; when (e.action) { MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y; moving = false }; MotionEvent.ACTION_MOVE -> if (kotlin.math.hypot(e.rawX - sx, e.rawY - sy) > slop * 1.5f) moving = true }; return moving }
            override fun onTouchEvent(e: MotionEvent): Boolean { if (!drag) return false; if (e.action == MotionEvent.ACTION_DOWN) { sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y } else if (e.action == MotionEvent.ACTION_MOVE) { lp.x = ox + (e.rawX - sx).toInt(); lp.y = oy + (e.rawY - sy).toInt(); wm.updateViewLayout(this, lp) }; return true } }
        owner.attach(root); root.addView(ComposeView(ctx).apply { owner.attach(this); setContent { FlowrivoTheme(hub.prefs) { ScreenBody(l) } } })
        fun place(px: String, py: String) { fun pos(s: String, full: Int, me: Int) = s.trim().let { t -> if (t.endsWith("%")) ((full - me) * (t.dropLast(1).toFloatOrNull() ?: 50f) / 100).toInt() else ((t.toFloatOrNull() ?: 0f) * m.density).toInt() }
 if (px.isNotBlank()) lp.x = pos(px, m.widthPixels, root.width); if (py.isNotBlank()) lp.y = pos(py, m.heightPixels, root.height); if (root.isAttachedToWindow) wm.updateViewLayout(root, lp) }
        l.onClose = { l.act(l.def.root, "close"); runCatching { wm.removeView(root) }; owner.end() }; l.onMove = { a, b, c, d -> if (c.isNotBlank()) lp.width = size(c, m.widthPixels); if (d.isNotBlank()) lp.height = size(d, m.heightPixels); place(a, b) }
        root.alpha = 0f; wm.addView(root, lp); root.post { place(x.ifBlank { "50%" }, y.ifBlank { "50%" }); root.animate().alpha(1f).setDuration(150).start() }
    }
}

class ScreenActivity : ComponentActivity() {
    /** Held on to, because by the time this window is gone the same screen may already be showing again in a new one. */
    private var mine: LiveScreen? = null
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); if (intent.getBooleanExtra("locked", false)) overLock(); enableEdgeToEdge(); val hub = Hub.get; val l = hub.screens.byKey(intent.getStringExtra("id").orEmpty()) ?: return finish(); mine = l; val mode = ScreenMode.valueOf(intent.getStringExtra("mode") ?: "DIALOG"); l.onClose = { l.act(l.def.root, "close"); finish() }
        setContent { FlowrivoTheme(hub.prefs) {
            BackHandler { l.act(l.def.root, "back"); if (l.props(l.def.root)["lockBack"] != "true") l.close(null) }
            when (mode) {
                ScreenMode.FULLSCREEN -> Surface(Modifier.fillMaxSize()) { Box(Modifier.safeDrawingPadding()) { ScreenBody(l) } }
                ScreenMode.SHEET -> ModalBottomSheet({ l.close(null) }) { Box(Modifier.padding(bottom = 16.dp)) { ScreenBody(l) } }
                else -> Dialog({ l.close(null) }, DialogProperties(usePlatformDefaultWidth = false)) { Surface(Modifier.padding(24.dp).widthIn(max = 480.dp), shape = MaterialTheme.shapes.extraLarge) { Box(Modifier.verticalScroll(rememberScrollState())) { ScreenBody(l) } } }
            }
        } }
    }
    override fun onDestroy() { super.onDestroy(); if (isFinishing) mine?.close(null) }
}
