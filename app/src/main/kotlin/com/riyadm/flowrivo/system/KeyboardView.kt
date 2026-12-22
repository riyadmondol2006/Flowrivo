package com.riyadm.flowrivo.system

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.TextView

/** A small, complete QWERTY so the phone stays usable while Flowrivo's keyboard is active. */
@SuppressLint("ViewConstructor", "SetTextI18n")
class KeyboardView(private val ime: Keyboard) : LinearLayout(ime) {
    private var shift = false; private var symbols = false
    private val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    init {
        orientation = VERTICAL; setBackgroundColor(if (dark) 0xFF141A18.toInt() else 0xFFE3E9E5.toInt()); setPadding(dp(4), dp(8), dp(4), dp(8))
        setOnApplyWindowInsetsListener { _, i -> @Suppress("DEPRECATION") setPadding(dp(4), dp(8), dp(4), dp(8) + if (android.os.Build.VERSION.SDK_INT >= 30) i.getInsets(WindowInsets.Type.navigationBars()).bottom else i.systemWindowInsetBottom); i }
        draw()
    }
    private fun draw() {
        removeAllViews()
        val rows = if (symbols) listOf("1234567890", "@#%&*-+()/", "\"':;!?,=_") else listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        rows.forEachIndexed { i, r -> row { if (i == 2) key("⇧", 1.5f, "Shift") { shift = !shift; draw() }; r.forEach { c -> val s = if (shift) c.uppercase() else c.toString(); key(s) { ime.type(s); if (shift) { shift = false; draw() } } }; if (i == 2) key("⌫", 1.5f, "Delete") { ime.key(KeyEvent.KEYCODE_DEL) } } }
        row { key(if (symbols) "abc" else "?123", 1.6f) { symbols = !symbols; draw() }; key("⌨", 1.2f, "Switch keyboard") { ime.getSystemService(InputMethodManager::class.java).showInputMethodPicker() }; key("space", 4.5f) { ime.type(" ") }; key(".") { ime.type(".") }; key("⏎", 1.7f, "Enter") { ime.currentInputEditorInfo?.let { e -> val a = e.imeOptions and 255; if (a > 1 && e.imeOptions and 0x40000000 == 0) ime.currentInputConnection?.performEditorAction(a) else ime.key(KeyEvent.KEYCODE_ENTER) } } }
    }
    private fun row(f: LinearLayout.() -> Unit) = addView(LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER; f() }, LayoutParams(LayoutParams.MATCH_PARENT, dp(52)))
    private fun LinearLayout.key(t: String, w: Float = 1f, desc: String = t, f: () -> Unit) = addView(TextView(context).apply {
        text = t; contentDescription = desc; gravity = Gravity.CENTER; textSize = if (t.length > 1) 14f else 21f; setTextColor(if (dark) 0xFFE7EEEA.toInt() else 0xFF17201C.toInt())
        background = RippleDrawable(ColorStateList.valueOf(0x33808080), GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(if (dark) 0xFF27302C.toInt() else Color.WHITE) }, null); setOnClickListener { f() }
    }, LayoutParams(0, LayoutParams.MATCH_PARENT, w).apply { setMargins(dp(2), dp(3), dp(2), dp(3)) })
}
