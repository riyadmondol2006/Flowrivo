package com.riyadm.flowrivo.ui.widgets

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.riyadm.flowrivo.ui.IconArt

/** Rows that belong together share one block: big corners outside, small ones between. */
fun blockShape(i: Int, n: Int, big: Dp = 18.dp, small: Dp = 5.dp) = RoundedCornerShape(if (i == 0) big else small, if (i == 0) big else small, if (i == n - 1) big else small, if (i == n - 1) big else small)

/** A ring for people moving around with a keyboard or a TV remote. Touch never shows it. */
@Composable fun Modifier.focusRing(from: MutableInteractionSource, shape: Shape): Modifier { val on by from.collectIsFocusedAsState(); return if (on) border(2.dp, MaterialTheme.colorScheme.primary, shape) else this }

@Composable
fun BlockRow(index: Int, count: Int, onClick: (() -> Unit)? = null, onLong: (() -> Unit)? = null, color: Color = MaterialTheme.colorScheme.surfaceContainer, modifier: Modifier = Modifier, longLabel: String = "More options", content: @Composable RowScope.() -> Unit) {
    val src = remember { MutableInteractionSource() }
    BlockBox(index, count, color, if (onClick != null) Modifier.combinedClickable(src, LocalIndication.current, role = Role.Button, onLongClickLabel = if (onLong != null) longLabel else null, onLongClick = onLong, onClick = onClick) else Modifier.semantics(mergeDescendants = true) {}, src, modifier, content)
}
@Composable private fun BlockBox(index: Int, count: Int, color: Color, tap: Modifier, src: MutableInteractionSource, modifier: Modifier, content: @Composable RowScope.() -> Unit) { val s = blockShape(index, count)
    Row(modifier.fillMaxWidth().padding(bottom = if (index == count - 1) 0.dp else 2.dp).clip(s).background(color).focusRing(src, s).then(tap).heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically, content)
}

@Composable private fun RowScope.Words(title: String, sub: String) = Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { Text(title, style = MaterialTheme.typography.titleMedium); if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }

@Composable
fun ItemRow(index: Int, count: Int, title: String, sub: String = "", icon: ImageVector? = null, onClick: (() -> Unit)? = null, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, color: Color = MaterialTheme.colorScheme.surfaceContainer, end: @Composable (RowScope.() -> Unit)? = null) = BlockRow(index, count, onClick, color = color) {
    if (icon != null) Icon(icon, null, tint = tint)
    Words(title, sub); end?.invoke(this)
}

@Composable
fun SwitchRow(index: Int, count: Int, title: String, sub: String = "", icon: ImageVector? = null, on: Boolean, color: Color = MaterialTheme.colorScheme.surfaceContainer, change: (Boolean) -> Unit) { val src = remember { MutableInteractionSource() }
    BlockBox(index, count, color, Modifier.toggleable(on, src, LocalIndication.current, role = Role.Switch, onValueChange = change), src, Modifier) { if (icon != null) Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant); Words(title, sub); Switch(on, null) }
}

/** One of several answers. */
@Composable
fun RadioRow(index: Int, count: Int, title: String, sub: String = "", on: Boolean, pick: () -> Unit) { val src = remember { MutableInteractionSource() }
    BlockBox(index, count, MaterialTheme.colorScheme.surfaceContainer, Modifier.selectable(on, src, LocalIndication.current, role = Role.RadioButton, onClick = pick), src, Modifier) { RadioButton(on, null); Words(title, sub) }
}

@Composable fun Heading(t: String, modifier: Modifier = Modifier, end: @Composable () -> Unit = {}) = Row(modifier.fillMaxWidth().padding(start = 4.dp, top = 24.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) { Text(t, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary); end() }

fun many(n: Int, one: String, more: String = one + "s") = if (n == 1) "1 $one" else "$n $more"

/** Set inside the right-hand pane on wide screens, where the list stays on show and there is nothing to go back to. */
val LocalPane = staticCompositionLocalOf { false }
/** Room to leave at the end of a scrolling page, so its last row clears the gesture bar. */
val LocalBottom = compositionLocalOf { 0.dp }
@Composable fun pad(start: Dp, top: Dp, end: Dp, bottom: Dp) = PaddingValues(start, top, end, bottom + LocalBottom.current)
@Composable fun pad(h: Dp, v: Dp) = pad(h, v, h, v)
@Composable fun pad(all: Dp) = pad(all, all, all, all)

/** Keeps very large text sizes from pushing short labels out of tight places. */
@Composable fun CapText(max: Float, content: @Composable () -> Unit) { val d = LocalDensity.current; CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale.coerceAtMost(max)), content = content) }

/** Every full page: title bar, readable width, insets handled once. [showTitle] hides a title that the page itself still shows. */
@Composable
fun Page(title: String, back: (() -> Unit)?, actions: @Composable RowScope.() -> Unit = {}, bottom: @Composable () -> Unit = {}, fab: @Composable () -> Unit = {}, subtitle: String = "", snack: SnackbarHostState? = null, showTitle: Boolean = true, content: @Composable (PaddingValues) -> Unit) {
    val sb = TopAppBarDefaults.pinnedScrollBehavior(); val pane = LocalPane.current; val top = back == null && !pane; val safe = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val bar by animateColorAsState(if (sb.state.overlappedFraction > .01f) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.background, label = "bar")
    Scaffold(Modifier.fillMaxSize().nestedScroll(sb.nestedScrollConnection), topBar = { Box(Modifier.semantics { isTraversalGroup = true; traversalIndex = -1f }.fillMaxWidth().background(bar), Alignment.TopCenter) { TopAppBar({ if (showTitle) Column { Text(title, Modifier.semantics { heading() }, style = if (top) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge, maxLines = if (top || subtitle.isNotBlank() || LocalDensity.current.fontScale > 1.15f) 1 else 2, overflow = TextOverflow.Ellipsis, autoSize = if (LocalDensity.current.fontScale > 1.15f) androidx.compose.foundation.text.TextAutoSize.StepBased(12.sp, if (top) 26.sp else 20.sp) else null); if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) } }, Modifier.widthIn(max = if (top) Dp.Unspecified else 760.dp), navigationIcon = { if (back != null && !pane) IconButton(back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } }, actions = actions, windowInsets = safe.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal), colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent), scrollBehavior = sb) } }, bottomBar = bottom, floatingActionButton = fab, snackbarHost = { snack?.let { SnackbarHost(it) } }, contentWindowInsets = safe, content = content)
}
/** For names of variables, whose % stands in front in every language. */
@Composable fun LeftToRight(content: @Composable () -> Unit) = CompositionLocalProvider(LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr, LocalTextStyle provides LocalTextStyle.current.copy(textAlign = androidx.compose.ui.text.style.TextAlign.Left), content = content)
/** Keeps long lines readable on tablets and unfolded phones, and everything clear of the keyboard. */
@Composable fun Wide(p: PaddingValues, max: Dp = 720.dp, content: @Composable () -> Unit) { val d = LocalLayoutDirection.current; val sides = PaddingValues(p.calculateStartPadding(d), p.calculateTopPadding(), p.calculateEndPadding(d), 0.dp)
    Box(Modifier.fillMaxSize().padding(sides).consumeWindowInsets(sides).imePadding(), Alignment.TopCenter) { Box(Modifier.widthIn(max = max).fillMaxSize()) { CompositionLocalProvider(LocalBottom provides p.calculateBottomPadding(), content = content) } }
}

/** For the top of a dialog or sheet. Before Android 9 a new window gives its first text box the focus, and the keyboard covers half of it. */
@Composable fun Calm() { if (android.os.Build.VERSION.SDK_INT < 28) { val v = androidx.compose.ui.platform.LocalView.current; remember(v) { (v.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { com.riyadm.flowrivo.screens.calm(it) }; v } } }

/** A full-screen form on phones, a large centred sheet where there's room to keep the page behind in view. */
@Composable fun FullDialog(close: () -> Unit, body: @Composable () -> Unit) = Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    Calm(); val w = LocalWindowInfo.current.containerDpSize; val roomy = w.width >= 600.dp && w.height >= 600.dp
    val v = androidx.compose.ui.platform.LocalView.current; val light = MaterialTheme.colorScheme.background.luminance() > .5f && !roomy; SideEffect { (v.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { com.riyadm.flowrivo.ui.lightBars(it, v, light) } }
    CompositionLocalProvider(LocalPane provides false, LocalBottom provides 0.dp) {
        if (roomy) Box(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), Alignment.Center) { Surface(Modifier.widthIn(max = 640.dp).heightIn(max = 880.dp).fillMaxSize(), MaterialTheme.shapes.extraLarge, MaterialTheme.colorScheme.background, content = body) }
        else Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, content = body)
    }
}

/** Darkens whatever is behind a dialog that has no page of its own under it. Android only does that by itself inside the app. */
@Composable fun Shade() { var on by remember { mutableStateOf(false) }; LaunchedEffect(Unit) { on = true }; val a by androidx.compose.animation.core.animateFloatAsState(if (on) .4f else 0f, label = "shade"); Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = a))) }

/** A list with the chosen item beside it, when the window is wide enough for both. */
@Composable fun Panes(detail: (@Composable () -> Unit)?, list: @Composable () -> Unit) {
    if (detail == null) return list()
    Row(Modifier.fillMaxSize()) {
        Box(Modifier.width(380.dp).consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.End))) { list() }
        VerticalDivider()
        Box(Modifier.weight(1f).consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))) { CompositionLocalProvider(LocalPane provides true) { detail() } }
    }
}
@Composable fun twoPanes() = LocalWindowInfo.current.containerDpSize.width >= 840.dp

@Composable
fun Empty(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) = Column(modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = /* Little height, such as a phone on its side, leaves none to spare. */ if (LocalWindowInfo.current.containerDpSize.height < 480.dp) 20.dp else 56.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
    Icon(icon, null, Modifier.size(36.dp), MaterialTheme.colorScheme.primary); Spacer(Modifier.height(2.dp)); Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center); Text(text, Modifier.widthIn(max = 360.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center); Spacer(Modifier.height(6.dp)); action()
}

@Composable fun Badge(text: String, color: Color = MaterialTheme.colorScheme.secondaryContainer, ink: Color = MaterialTheme.colorScheme.onSecondaryContainer, icon: ImageVector? = null) = Row(Modifier.clip(RoundedCornerShape(8.dp)).background(color).padding(horizontal = 8.dp, vertical = 3.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { if (icon != null) Icon(icon, null, Modifier.size(14.dp), ink); Text(text, style = MaterialTheme.typography.labelMedium, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis) }

@Composable fun Warn(text: String, action: String? = null, onClick: () -> Unit = {}) = Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.tertiaryContainer).then(if (action != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).padding(16.dp, 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Icon(Icons.Rounded.Info, null, tint = MaterialTheme.colorScheme.onTertiaryContainer); Text(text, Modifier.weight(1f), MaterialTheme.colorScheme.onTertiaryContainer, style = MaterialTheme.typography.bodyMedium); if (action != null) Text(action, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onTertiaryContainer, fontWeight = FontWeight.Bold) }

@Composable fun Picture(ref: String, modifier: Modifier = Modifier) { val c = LocalContext.current; if (ref in IconArt.all) Icon(IconArt.vector(ref), null, modifier) else AsyncImage(when { ref.startsWith("app:") -> remember(ref) { IconArt.bitmap(c, ref, 192) }; ref.contains(":") -> ref; else -> com.riyadm.flowrivo.system.Files.resolve(ref) }, null, modifier) }
@Composable fun AppIcon(pkg: String, size: Dp = 40.dp) { val c = LocalContext.current; val b by produceState<ImageBitmap?>(null, pkg) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { IconArt.bitmap(c, "app:$pkg", 144)?.asImageBitmap() }.getOrNull() } }; Box(Modifier.size(size)) { b?.let { Image(it, null, Modifier.fillMaxSize()) } } }

@Composable fun SearchField(q: String, set: (String) -> Unit, hint: String, modifier: Modifier = Modifier) = TextField(q, set, modifier.fillMaxWidth(), placeholder = { Text(hint) }, leadingIcon = { Icon(Icons.Rounded.Search, null) }, trailingIcon = if (q.isNotEmpty()) ({ IconButton({ set("") }) { Icon(Icons.Rounded.Close, "Clear search") } }) else null, singleLine = true, shape = RoundedCornerShape(16.dp), colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh))

@Composable fun Confirm(title: String, text: String, yes: String, no: () -> Unit, danger: Boolean = false, ok: () -> Unit) = AlertDialog(no, title = { Text(title) }, text = { Text(text) }, confirmButton = { TextButton({ no(); ok() }, colors = if (danger) ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error) else ButtonDefaults.textButtonColors()) { Text(yes) } }, dismissButton = { TextButton(no) { Text("Cancel") } })
@Composable fun AskText(title: String, start: String, label: String, yes: String, no: () -> Unit, ok: (String) -> Unit) { var v by kept { start }; AlertDialog(no, title = { Text(title) }, text = { OutlinedTextField(v, { v = it }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true) }, confirmButton = { TextButton({ no(); ok(v.trim()) }, enabled = v.isNotBlank()) { Text(yes) } }, dismissButton = { TextButton(no) { Text("Cancel") } }) }

fun ago(t: Long): String { val s = (System.currentTimeMillis() - t) / 1000; return when { t <= 0 -> "never"; s < 10 -> "just now"; s < 60 -> "$s s ago"; s < 3600 -> "${s / 60} min ago"; s < 86400 -> "${s / 3600} h ago"; s < 172800 -> "yesterday"; else -> java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("d MMM")) } }
