package com.riyadm.flowrivo.screens

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.view.*
import android.view.WindowManager.LayoutParams as Lp
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuItem
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuToolbarProvider
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuSession
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuDataProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuProvider
import kotlinx.coroutines.CompletableDeferred
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.ui.FlowrivoTheme
import kotlin.math.hypot

/**
 * A screen floating over other apps. It has no activity to lean on, so it asks for the keyboard, handles Back,
 * shows its own copy and paste menu and keeps itself on the display when that changes.
 */
internal class Panel(private val ctx: Context, private val hub: Hub, private val l: LiveScreen, private val block: Boolean, private val drag: Boolean) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val m get() = ctx.resources.displayMetrics
    private val owner = WindowOwner()
    private val lp = Lp(Lp.WRAP_CONTENT, Lp.WRAP_CONTENT, com.riyadm.flowrivo.system.Overlays.type, Lp.FLAG_LAYOUT_NO_LIMITS or if (block) 0 else Lp.FLAG_NOT_TOUCH_MODAL or Lp.FLAG_NOT_FOCUSABLE or Lp.FLAG_WATCH_OUTSIDE_TOUCH, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.LEFT; softInputMode = Lp.SOFT_INPUT_ADJUST_NOTHING }
    private val root = Root(); private var typing = false; private var touched = false; private val shownAt = android.os.SystemClock.uptimeMillis(); private var backTo: Int? = null; private var loseFocus: () -> Unit = {}

    /** Dialogs and pages count on the window behind them for a background. Shown floating they have none, so they get a card. Screens designed to float, and imported ones, are left as drawn. */
    private val bare = l.def.mode != com.riyadm.flowrivo.core.ScreenMode.OVERLAY && l.def.root.type != "canvas" && l.def.root.props["background"].isNullOrBlank()

    private fun size(s: String, full: Int) = s.trim().let { t -> when { t.isEmpty() -> Lp.WRAP_CONTENT; t.endsWith("%") -> (full * (t.dropLast(1).toFloatOrNull() ?: 100f) / 100).toInt(); else -> ((t.toFloatOrNull() ?: 0f) * m.density).toInt() } }
    private fun pos(s: String, full: Int, me: Int) = s.trim().let { t -> if (t.endsWith("%")) ((full - me) * (t.dropLast(1).toFloatOrNull() ?: 50f) / 100).toInt() else ((t.toFloatOrNull() ?: 0f) * m.density).toInt() }
    private fun update() { if (root.isAttachedToWindow) wm.updateViewLayout(root, lp) }
    private fun place(x: String, y: String) { if (x.isNotBlank()) lp.x = pos(x, m.widthPixels, root.width); if (y.isNotBlank()) lp.y = pos(y, m.heightPixels, root.height); update() }
    /** Part of it always stays within reach, so a panel can't be lost past the edge. */
    private fun keepClose() { val see = (48 * m.density).toInt(); lp.x = lp.x.coerceIn(see - root.width.coerceAtLeast(see), m.widthPixels - see); lp.y = lp.y.coerceIn(0, (m.heightPixels - see).coerceAtLeast(0)) }

    fun show(x: String, y: String, w: String, h: String) {
        lp.width = size(w, m.widthPixels); lp.height = size(h, m.heightPixels); owner.attach(root)
        root.addView(ComposeView(ctx).apply { owner.attach(this); setContent { FlowrivoTheme(hub.prefs) {
            val menu = remember { TextMenu() }; val fm = LocalFocusManager.current; SideEffect { loseFocus = { fm.clearFocus(true) } }
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface, LocalTextContextMenuToolbarProvider provides menu) { menu.Around { if (bare) Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) { ScreenBody(l) } else ScreenBody(l) } }
        } } })
        l.typing = { on, lift -> root.post { type(on, lift) } }
        l.onClose = { l.act(l.def.root, "close"); root.gone(); runCatching { wm.removeView(root) }; owner.end() }
        l.onMove = { a, b, c, d -> if (c.isNotBlank()) lp.width = size(c, m.widthPixels); if (d.isNotBlank()) lp.height = size(d, m.heightPixels); place(a, b) }
        root.alpha = 0f; wm.addView(root, lp); root.post { place(x.ifBlank { "50%" }, y.ifBlank { "50%" }); root.animate().alpha(1f).setDuration(150).start() }
    }

    /** A window that never takes the keyboard lets the app behind keep it. This one borrows it while something is being typed. */
    private fun type(on: Boolean, lift: Boolean = true) {
        if (on == typing || !root.isAttachedToWindow) return
        // Before Android 9 a field can also be given the focus while the panel is still being filled, by a web page on it for example. Nobody has asked to type yet.
        if (on && Build.VERSION.SDK_INT < 28 && !touched && android.os.SystemClock.uptimeMillis() - shownAt < 1500) return stopTyping()
        typing = on
        if (on) {
            lp.flags = lp.flags and Lp.FLAG_NOT_FOCUSABLE.inv()
            // The keyboard covers about the lower half.
            val low = (m.heightPixels * .48f).toInt() - root.height; if (lift && lp.y > low) { backTo = lp.y; lp.y = low.coerceAtLeast((24 * m.density).toInt()) }
        } else { if (!block) lp.flags = lp.flags or Lp.FLAG_NOT_FOCUSABLE; backTo?.let { lp.y = it }; backTo = null }
        update()
    }
    private fun stopTyping() { loseFocus(); ctx.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(root.windowToken, 0); type(false) }
    private fun back() { if (typing) stopTyping() else { l.act(l.def.root, "back"); if (l.props(l.def.root)["lockBack"] != "true") l.close(null) } }

    @SuppressLint("ClickableViewAccessibility") private inner class Root : FrameLayout(ctx) {
        private var sx = 0f; private var sy = 0f; private var ox = 0; private var oy = 0; private var moving = false; private val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop; private var cb: Any? = null
        // Before Android 9 a window gives its first text field the focus, and with it the keyboard, before anyone has touched it. This takes it instead.
        init { if (Build.VERSION.SDK_INT < 28) { isFocusable = true; isFocusableInTouchMode = true; descendantFocusability = FOCUS_BEFORE_DESCENDANTS; defaultFocusHighlightEnabled = false } }
        private fun from(e: MotionEvent) { sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y; moving = false }
        override fun onInterceptTouchEvent(e: MotionEvent): Boolean { if (!drag) return false; if (e.action == MotionEvent.ACTION_DOWN) from(e) else if (e.action == MotionEvent.ACTION_MOVE && hypot(e.rawX - sx, e.rawY - sy) > slop * 1.5f) moving = true; return moving }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.action == MotionEvent.ACTION_OUTSIDE) { if (typing) stopTyping(); return false }
            if (!drag) return false
            if (e.action == MotionEvent.ACTION_DOWN) from(e) else if (e.action == MotionEvent.ACTION_MOVE) { lp.x = ox + (e.rawX - sx).toInt(); lp.y = oy + (e.rawY - sy).toInt(); keepClose(); backTo = null; update() }
            return true
        }
        override fun dispatchTouchEvent(e: MotionEvent): Boolean { if (e.action != MotionEvent.ACTION_OUTSIDE) touched = true; return super.dispatchTouchEvent(e) }
        override fun dispatchKeyEvent(e: KeyEvent): Boolean { if (e.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(e); if (e.action == KeyEvent.ACTION_UP && !e.isCanceled) {
            // Up to Android 12 an open keyboard takes Back for itself, so it's closed by now. Android 8 hands the first field the focus again
            // each time it's taken away, and a blocking panel that waited for that to end would never close.
            if (block && typing) stopTyping().also { typing = false }; back()
        }; return true }
        override fun onWindowFocusChanged(on: Boolean) { super.onWindowFocusChanged(on); if (on && typing) postDelayed({ findFocus()?.let { ctx.getSystemService(InputMethodManager::class.java).showSoftInput(it, 0) } }, 60) }
        override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); post { keepClose(); lp.x = lp.x.coerceIn(0, (m.widthPixels - width).coerceAtLeast(0)); lp.y = lp.y.coerceIn(0, (m.heightPixels - height).coerceAtLeast(0)); update() } }
        override fun onAttachedToWindow() { super.onAttachedToWindow(); if (Build.VERSION.SDK_INT >= 33) { val b = OnBackInvokedCallback { back() }; cb = b; findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, b) } }
        fun gone() { if (Build.VERSION.SDK_INT >= 33) (cb as? OnBackInvokedCallback)?.let { findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(it) }; cb = null }
    }
}

/** Cut, copy and paste for selected text. Android's own menu only appears inside an activity. */
private class TextMenu : TextContextMenuProvider {
    private class Now(val words: TextContextMenuDataProvider, val done: CompletableDeferred<Unit>) : TextContextMenuSession { override fun close() { done.complete(Unit) } }
    private var now by mutableStateOf<Now?>(null); private var box by mutableStateOf<LayoutCoordinates?>(null)
    override suspend fun showTextContextMenu(dataProvider: TextContextMenuDataProvider) { now?.close(); val me = Now(dataProvider, CompletableDeferred()); now = me; try { me.done.await() } finally { if (now === me) now = null } }
    @Composable fun Around(content: @Composable () -> Unit) = Box(Modifier.onGloballyPositioned { box = it }) {
        content(); val n = now; val b = box?.takeIf { it.isAttached }; if (n == null || b == null) return@Box
        val at = n.words.contentBounds(b); val gap = with(LocalDensity.current) { 8.dp.roundToPx() }; val mine = listOf(TextContextMenuKeys.CutKey, TextContextMenuKeys.CopyKey, TextContextMenuKeys.PasteKey, TextContextMenuKeys.SelectAllKey)
        Popup(remember(at) { object : PopupPositionProvider { override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset { val top = anchorBounds.top + at.top.toInt() - popupContentSize.height - gap; return IntOffset((anchorBounds.left + at.center.x.toInt() - popupContentSize.width / 2).coerceAtLeast(0), if (top >= 0) top else anchorBounds.top + at.bottom.toInt() + gap) } } }, { n.close() }, PopupProperties(focusable = false, clippingEnabled = false)) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHighest, shadowElevation = 4.dp) { Row { n.words.data().components.filterIsInstance<TextContextMenuItem>().filter { it.key in mine }.forEach { t -> TextButton({ t.onClick(n) }) { Text(t.label, maxLines = 1, softWrap = false) } } } }
        }
    }
}
