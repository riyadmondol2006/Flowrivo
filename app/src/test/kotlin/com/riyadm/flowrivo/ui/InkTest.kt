package com.riyadm.flowrivo.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.*
import org.junit.Test

/** Words on a background somebody chose: when the theme's own ink gets lost there, the other theme's takes over. */
class InkTest {
    private val dark = Color(0xFF17201C); private val light = Color(0xFFDEE6E1)
    @Test fun darkPagesGetLightInk() { listOf(0xFF202020, 0xFF000000, 0xFF00695C, 0xFFB71C1C).forEach { assertTrue(lost(dark, Color(it), light)); assertFalse(lost(light, Color(it), dark)) } }
    @Test fun palePagesGetDarkInk() { listOf(0xFFEEEEEE, 0xFFFFFFFF, 0xFFFFEB3B, 0xFFB9ECE1).forEach { assertTrue(lost(light, Color(it), dark)); assertFalse(lost(dark, Color(it), light)) } }
    /** On a middling grey one of the two wins, and never both, or colours would flip back and forth from one element to the next. */
    @Test fun oneOfThemWins() = (0..255).forEach { val back = Color(it, it, it); assertFalse("$it", lost(dark, back, light) && lost(light, back, dark)) }
}
