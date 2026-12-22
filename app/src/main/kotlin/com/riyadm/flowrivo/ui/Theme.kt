package com.riyadm.flowrivo.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.riyadm.flowrivo.R
import com.riyadm.flowrivo.data.Prefs

/** Three colours carry meaning everywhere: when it starts, what it does, what happens after. */
@Immutable data class FlowColors(val whenInk: Color, val whenFill: Color, val doInk: Color, val doFill: Color, val afterInk: Color, val afterFill: Color, val good: Color, val bad: Color)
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
    primary = Color(0xFF6FD9C7), onPrimary = Color(0xFF00382F), primaryContainer = Color(0xFF005146), onPrimaryContainer = Color(0xFF9BF2E2), inversePrimary = Color(0xFF00695C),
    secondary = Color(0xFFB1CCC4), onSecondary = Color(0xFF1D352F), secondaryContainer = Color(0xFF334B45), onSecondaryContainer = Color(0xFFCDE8E0),
    tertiary = Color(0xFFFFB870), onTertiary = Color(0xFF4B2700), tertiaryContainer = Color(0xFF6B3A00), onTertiaryContainer = Color(0xFFFFDDB8),
    background = Color(0xFF0E1412), onBackground = Color(0xFFDEE6E1), surface = Color(0xFF0E1412), onSurface = Color(0xFFDEE6E1), surfaceVariant = Color(0xFF3A4742), onSurfaceVariant = Color(0xFFB7C4BE),
    outline = Color(0xFF7F8C86), outlineVariant = Color(0xFF3A4742), surfaceContainerLowest = Color(0xFF090E0C), surfaceContainerLow = Color(0xFF151C19), surfaceContainer = Color(0xFF19211E), surfaceContainerHigh = Color(0xFF232C28), surfaceContainerHighest = Color(0xFF2E3733), surfaceBright = Color(0xFF343E39), surfaceDim = Color(0xFF0E1412),
    error = Color(0xFFF2B8B5), errorContainer = Color(0xFF8C1D18), onErrorContainer = Color(0xFFF9DEDC), inverseSurface = Color(0xFFDEE6E1), inverseOnSurface = Color(0xFF2B3530),
)

@OptIn(ExperimentalTextApi::class)
private val Onest = FontFamily(listOf(400, 500, 600, 700).map { Font(R.font.onest, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })
val Mono = FontFamily.Monospace

private val Type = Typography().run {
    fun TextStyle.o(w: FontWeight, size: Int, line: Int, track: Double = 0.0) = copy(fontFamily = Onest, fontWeight = w, fontSize = size.sp, lineHeight = line.sp, letterSpacing = track.sp)
    val m = FontWeight.Medium; val s = FontWeight.SemiBold; val r = FontWeight.Normal
    Typography(displayLarge.o(s, 52, 58, -1.0), displayMedium.o(s, 42, 48, -.8), displaySmall.o(s, 34, 40, -.6), headlineLarge.o(s, 30, 36, -.5), headlineMedium.o(s, 26, 32, -.4), headlineSmall.o(s, 22, 28, -.2), titleLarge.o(s, 20, 26, -.1), titleMedium.o(m, 16, 22), titleSmall.o(m, 14, 20), bodyLarge.o(r, 16, 24), bodyMedium.o(r, 14, 20), bodySmall.o(r, 13, 18), labelLarge.o(m, 14, 20), labelMedium.o(m, 12, 16, .1), labelSmall.o(m, 11, 16, .2))
}

@Composable
fun FlowrivoTheme(prefs: Prefs, forceDark: Boolean = false, content: @Composable () -> Unit) {
    val v by prefs.version.collectAsState(); val c = LocalContext.current
    val dark = forceDark || when (remember(v) { prefs.theme }) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    val base = if (remember(v) { prefs.dynamicColor } && Build.VERSION.SDK_INT >= 31) (if (dark) dynamicDarkColorScheme(c) else dynamicLightColorScheme(c)) else if (dark) Dark else Light
    val s = if (dark && remember(v) { prefs.amoled }) base.copy(background = Color.Black, surface = Color.Black, surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF0A0F0D), surfaceContainer = Color(0xFF101614)) else base
    val f = FlowColors(s.tertiary, s.tertiaryContainer, s.primary, s.primaryContainer, if (dark) Color(0xFFBCC4FF) else Color(0xFF4B57A9), if (dark) Color(0xFF333F90) else Color(0xFFDFE1FF), s.primary, s.error)
    CompositionLocalProvider(LocalFlow provides f) { MaterialTheme(s, Shapes(RoundedCornerShape(6.dp), RoundedCornerShape(10.dp), RoundedCornerShape(14.dp), RoundedCornerShape(16.dp), RoundedCornerShape(24.dp)), Type, content) }
}
