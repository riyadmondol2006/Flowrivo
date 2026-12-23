package com.riyadm.flowrivo.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.riyadm.flowrivo.R
import com.riyadm.flowrivo.data.Prefs

/** Three colours carry meaning everywhere: when it starts, what it does, what happens after. */
@Immutable data class FlowColors(val whenInk: Color, val whenFill: Color, val doInk: Color, val doFill: Color, val afterInk: Color, val afterFill: Color, val onAfter: Color, val good: Color, val bad: Color)
val LocalFlow = staticCompositionLocalOf<FlowColors> { error("No theme") }

private val Light = lightColorScheme(
    primary = Color(0xFF00695C), onPrimary = Color.White, primaryContainer = Color(0xFFB9ECE1), onPrimaryContainer = Color(0xFF00201B), inversePrimary = Color(0xFF6FD9C7),
    secondary = Color(0xFF4A635D), onSecondary = Color.White, secondaryContainer = Color(0xFFD5E7E1), onSecondaryContainer = Color(0xFF0B1F1B),
    tertiary = Color(0xFF8F4E00), onTertiary = Color.White, tertiaryContainer = Color(0xFFFFDDB8), onTertiaryContainer = Color(0xFF2E1500),
    background = Color(0xFFF7FAF8), onBackground = Color(0xFF17201C), surface = Color(0xFFF7FAF8), onSurface = Color(0xFF17201C), surfaceVariant = Color(0xFFDCE5E0), onSurfaceVariant = Color(0xFF45524D),
    outline = Color(0xFF74827C), outlineVariant = Color(0xFFC6D0CB), surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF1F5F2), surfaceContainer = Color(0xFFEAEFEC), surfaceContainerHigh = Color(0xFFE4EAE7), surfaceContainerHighest = Color(0xFFDEE5E1), surfaceBright = Color(0xFFF7FAF8), surfaceDim = Color(0xFFD7DEDA),
    error = Color(0xFFB3261E), errorContainer = Color(0xFFF9DEDC), onErrorContainer = Color(0xFF410E0B), inverseSurface = Color(0xFF2B3530), inverseOnSurface = Color(0xFFEDF2EF),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF6FD9C7), onPrimary = Color(0xFF00382F), primaryContainer = Color(0xFF07453C), onPrimaryContainer = Color(0xFF9BF2E2), inversePrimary = Color(0xFF00695C),
    secondary = Color(0xFFB1CCC4), onSecondary = Color(0xFF1D352F), secondaryContainer = Color(0xFF334B45), onSecondaryContainer = Color(0xFFCDE8E0),
    tertiary = Color(0xFFFFB870), onTertiary = Color(0xFF4B2700), tertiaryContainer = Color(0xFF4A2F12), onTertiaryContainer = Color(0xFFFFDDB8),
    background = Color(0xFF0E1412), onBackground = Color(0xFFDEE6E1), surface = Color(0xFF0E1412), onSurface = Color(0xFFDEE6E1), surfaceVariant = Color(0xFF3A4742), onSurfaceVariant = Color(0xFFB7C4BE),
    outline = Color(0xFF7F8C86), outlineVariant = Color(0xFF3A4742), surfaceContainerLowest = Color(0xFF090E0C), surfaceContainerLow = Color(0xFF151C19), surfaceContainer = Color(0xFF19211E), surfaceContainerHigh = Color(0xFF232C28), surfaceContainerHighest = Color(0xFF2E3733), surfaceBright = Color(0xFF343E39), surfaceDim = Color(0xFF0E1412),
    error = Color(0xFFF2B8B5), errorContainer = Color(0xFF5A1C18), onErrorContainer = Color(0xFFFFDAD6), inverseSurface = Color(0xFFDEE6E1), inverseOnSurface = Color(0xFF2B3530),
)

@OptIn(ExperimentalTextApi::class)
private val Onest = FontFamily(listOf(400, 500, 600, 700).map { Font(R.font.onest, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })
val Mono = FontFamily.Monospace

private val Type = type(androidx.compose.ui.text.style.TextAlign.Unspecified)
/** The words are English whichever way the page runs, so in a right-to-left layout they keep their own direction but still line up on the right. */
private val TypeRtl = type(androidx.compose.ui.text.style.TextAlign.Right)
private fun type(align: androidx.compose.ui.text.style.TextAlign) = Typography().run {
    fun TextStyle.o(w: FontWeight, size: Int, line: Int, track: Double = 0.0) = copy(textAlign = align, fontFamily = Onest, fontWeight = w, fontSize = size.sp, lineHeight = line.sp, letterSpacing = track.sp, textDirection = androidx.compose.ui.text.style.TextDirection.Content)
    val m = FontWeight.Medium; val s = FontWeight.SemiBold; val r = FontWeight.Normal
    Typography(displayLarge.o(s, 52, 58, -1.0), displayMedium.o(s, 42, 48, -.8), displaySmall.o(s, 34, 40, -.6), headlineLarge.o(s, 30, 36, -.5), headlineMedium.o(s, 26, 32, -.4), headlineSmall.o(s, 22, 28, -.2), titleLarge.o(s, 20, 26, -.1), titleMedium.o(m, 16, 22), titleSmall.o(m, 14, 20), bodyLarge.o(r, 16, 24), bodyMedium.o(r, 14, 20), bodySmall.o(r, 13, 18), labelLarge.o(m, 14, 20), labelMedium.o(m, 12, 16, .1), labelSmall.o(m, 11, 16, .2))
}

/** Wallpaper schemes can bring mid-tone containers that no text reads well on, and any hue for "When". This keeps them pale or deep, and keeps When orange. */
private fun ColorScheme.calm(own: ColorScheme, dark: Boolean): ColorScheme { val f = if (dark) .26f else .2f; val p = lerp(surfaceContainer, primary, f); return copy(primaryContainer = p, onPrimaryContainer = onSurface, secondaryContainer = lerp(surfaceContainerHigh, primary, f / 2), onSecondaryContainer = onSurface, tertiary = own.tertiary, onTertiary = own.onTertiary, tertiaryContainer = own.tertiaryContainer, onTertiaryContainer = own.onTertiaryContainer) }

@Composable private fun scheme(prefs: Prefs, v: Any, dark: Boolean): ColorScheme { val c = LocalContext.current
    val base = if (remember(v) { prefs.dynamicColor } && Build.VERSION.SDK_INT >= 31) (if (dark) dynamicDarkColorScheme(c) else dynamicLightColorScheme(c)).calm(if (dark) Dark else Light, dark) else if (dark) Dark else Light
    return if (dark && remember(v) { prefs.amoled }) base.copy(background = Color.Black, surface = Color.Black, surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF0A0F0D), surfaceContainer = Color(0xFF101614)) else base
}

@Composable
fun FlowrivoTheme(prefs: Prefs, forceDark: Boolean = false, content: @Composable () -> Unit) {
    val v by prefs.version.collectAsState()
    val dark = forceDark || when (remember(v) { prefs.theme }) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    val s = scheme(prefs, v, dark)
    val own = if (dark) Dark else Light // When, Do and After look the same whatever the wallpaper, or a blue one would make Do look like After.
    val f = FlowColors(s.tertiary, s.tertiaryContainer, own.primary, own.primaryContainer, if (dark) Color(0xFFBCC4FF) else Color(0xFF4B57A9), if (dark) Color(0xFF2B3470) else Color(0xFFDFE1FF), if (dark) Color(0xFFDFE1FF) else Color(0xFF141A4D), own.primary, s.error)
    // Focus has to be easy to see from across a room on a TV, so it's stronger than the default.
    val ripple = RippleConfiguration(rippleAlpha = androidx.compose.material.ripple.RippleAlpha(.16f, .24f, .08f, .1f))
    if (!forceDark) Dress(dark, s.background)
    CompositionLocalProvider(LocalFlow provides f, LocalRippleConfiguration provides ripple) { MaterialTheme(s, Shapes(RoundedCornerShape(6.dp), RoundedCornerShape(10.dp), RoundedCornerShape(14.dp), RoundedCornerShape(16.dp), RoundedCornerShape(24.dp)), if (androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl) TypeRtl else Type, content) }
}

/** Status bar icons and the window's own colour follow the theme chosen in Settings, which may not be the phone's. See-through windows are left alone, because another app shows behind them. */
@Composable private fun Dress(dark: Boolean, back: Color) { val v = LocalView.current; val a = remember(v) { generateSequence(v.context) { (it as? android.content.ContextWrapper)?.baseContext }.firstOrNull { it is android.app.Activity } as? android.app.Activity } ?: return
    val solid = remember(a) { a.theme.obtainStyledAttributes(intArrayOf(android.R.attr.windowIsTranslucent)).let { t -> !t.getBoolean(0, false).also { t.recycle() } } }
    if (solid) SideEffect { a.window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(back.toArgb())); pageBars(a.window, v, !dark) }
}
fun lightBars(w: android.view.Window, v: android.view.View, light: Boolean) = androidx.core.view.WindowCompat.getInsetsController(w, v).run { isAppearanceLightStatusBars = light; isAppearanceLightNavigationBars = light }
/** The same for a whole page. Before Android 10 the strip behind the navigation buttons takes its shade from the phone's theme, so white buttons could end up on a pale strip. */
@Suppress("DEPRECATION") fun pageBars(w: android.view.Window, v: android.view.View, light: Boolean) { if (Build.VERSION.SDK_INT < 29) w.navigationBarColor = (if (light) Color(0xE6FFFFFF) else Color(0x801B1B1B)).toArgb(); lightBars(w, v, light) }
/** Tells Android which theme was chosen, so the splash screen matches it too. */
fun chooseNight(c: android.content.Context, theme: String) { if (Build.VERSION.SDK_INT >= 31) c.getSystemService(android.app.UiModeManager::class.java).setApplicationNightMode(when (theme) { "dark" -> android.app.UiModeManager.MODE_NIGHT_YES; "light" -> android.app.UiModeManager.MODE_NIGHT_NO; else -> android.app.UiModeManager.MODE_NIGHT_AUTO }) }

/** [c] nudged towards [ink] until it reads well on [back]. People pick colours for their meaning, not for how they look in both themes. */
fun readable(c: Color, back: Color, ink: Color): Color { fun ok(x: Color): Boolean { return contrast(x, back) >= 4.5f }; for (i in 0..10) { val x = lerp(c.copy(alpha = 1f), ink, i / 10f); if (ok(x)) return x }; return ink }
private fun contrast(x: Color, back: Color): Float { val a = x.luminance() + .05f; val b = back.luminance() + .05f; return maxOf(a, b) / minOf(a, b) }

/** Whether words in [ink] get lost on a background somebody chose, and the other theme's would do better. */
fun lost(ink: Color, back: Color, other: Color) = contrast(ink, back) < 4.5f && contrast(other, back) > contrast(ink, back)
/** Draws [content] in the colours that read well on [fill], light ones on a dark background and the other way round. The way it's put together never changes, or what somebody typed would be gone when a task changes the background. */
@Composable fun On(prefs: Prefs, fill: Color?, content: @Composable () -> Unit) {
    val now = MaterialTheme.colorScheme; val v by prefs.version.collectAsState(); val back = fill?.takeIf { it.alpha > .5f }?.compositeOver(now.surface)
    val other = if (back == null || contrast(now.onSurface, back) >= 4.5f) null else scheme(prefs, v, now.onSurface.luminance() < .5f).takeIf { lost(now.onSurface, back, it.onSurface) }
    MaterialTheme(other ?: now) { CompositionLocalProvider(LocalContentColor provides (other?.onSurface ?: LocalContentColor.current), content = content) }
}
