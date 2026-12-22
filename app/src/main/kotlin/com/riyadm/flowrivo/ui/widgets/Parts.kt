package com.riyadm.flowrivo.ui.widgets

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.riyadm.flowrivo.ui.IconArt

/** Rows that belong together share one block: big corners outside, small ones between. */
fun blockShape(i: Int, n: Int, big: Dp = 18.dp, small: Dp = 5.dp) = RoundedCornerShape(if (i == 0) big else small, if (i == 0) big else small, if (i == n - 1) big else small, if (i == n - 1) big else small)

@Composable
fun BlockRow(index: Int, count: Int, onClick: (() -> Unit)? = null, onLong: (() -> Unit)? = null, color: Color = MaterialTheme.colorScheme.surfaceContainer, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val s = blockShape(index, count)
    Row(modifier.fillMaxWidth().padding(bottom = if (index == count - 1) 0.dp else 2.dp).clip(s).background(color).then(if (onClick != null) Modifier.combinedClickable(onLongClick = onLong, onClick = onClick) else Modifier).heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically, content)
}

@Composable
fun ItemRow(index: Int, count: Int, title: String, sub: String = "", icon: ImageVector? = null, onClick: (() -> Unit)? = null, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, end: @Composable (RowScope.() -> Unit)? = null) = BlockRow(index, count, onClick) {
    if (icon != null) Icon(icon, null, tint = tint)
    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { Text(title, style = MaterialTheme.typography.titleMedium); if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    end?.invoke(this)
}

@Composable
fun SwitchRow(index: Int, count: Int, title: String, sub: String = "", icon: ImageVector? = null, on: Boolean, change: (Boolean) -> Unit) = BlockRow(index, count, modifier = Modifier, onClick = { change(!on) }) {
    if (icon != null) Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { Text(title, style = MaterialTheme.typography.titleMedium); if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    Switch(on, change)
}

@Composable fun Heading(t: String, modifier: Modifier = Modifier, end: @Composable () -> Unit = {}) = Row(modifier.fillMaxWidth().padding(start = 4.dp, top = 24.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) { Text(t, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary); end() }

/** Every full page: title bar, readable width, insets handled once. */
@Composable
fun Page(title: String, back: (() -> Unit)?, actions: @Composable RowScope.() -> Unit = {}, bottom: @Composable () -> Unit = {}, fab: @Composable () -> Unit = {}, subtitle: String = "", snack: SnackbarHostState? = null, content: @Composable (PaddingValues) -> Unit) {
    val sb = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(Modifier.fillMaxSize().nestedScroll(sb.nestedScrollConnection), topBar = { TopAppBar({ Column { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis); if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) } }, navigationIcon = { if (back != null) IconButton(back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } }, actions = actions, scrollBehavior = sb) }, bottomBar = bottom, floatingActionButton = fab, snackbarHost = { snack?.let { SnackbarHost(it) } }, content = content)
}
/** Keeps long lines readable on tablets and unfolded phones. */
@Composable fun Wide(p: PaddingValues, max: Dp = 720.dp, content: @Composable () -> Unit) = Box(Modifier.fillMaxSize().padding(p).consumeWindowInsets(p), Alignment.TopCenter) { Box(Modifier.widthIn(max = max).fillMaxSize()) { content() } }

@Composable
fun Empty(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) = Column(modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 56.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
    Icon(icon, null, Modifier.size(36.dp), MaterialTheme.colorScheme.primary); Spacer(Modifier.height(2.dp)); Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center); Text(text, Modifier.widthIn(max = 360.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center); Spacer(Modifier.height(6.dp)); action()
}

@Composable fun Badge(text: String, color: Color = MaterialTheme.colorScheme.secondaryContainer, ink: Color = MaterialTheme.colorScheme.onSecondaryContainer, icon: ImageVector? = null) = Row(Modifier.clip(RoundedCornerShape(8.dp)).background(color).padding(horizontal = 8.dp, vertical = 3.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { if (icon != null) Icon(icon, null, Modifier.size(14.dp), ink); Text(text, style = MaterialTheme.typography.labelMedium, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis) }

@Composable fun Warn(text: String, action: String? = null, onClick: () -> Unit = {}) = Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.tertiaryContainer).then(if (action != null) Modifier.clickable(onClick = onClick) else Modifier).padding(16.dp, 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Icon(Icons.Rounded.Info, null, tint = MaterialTheme.colorScheme.onTertiaryContainer); Text(text, Modifier.weight(1f), MaterialTheme.colorScheme.onTertiaryContainer, style = MaterialTheme.typography.bodyMedium); if (action != null) Text(action, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onTertiaryContainer, fontWeight = FontWeight.Bold) }

/**
 * The flow line: a rail that joins steps, forks into a branch lane at an If, and fills with colour as a run passes.
 * [lanes] is the nesting depth of this row; [fork] and [merge] draw the bend in and out of the deepest lane.
 */
@Composable
fun FlowRail(lanes: Int, color: Color, first: Boolean, last: Boolean, fork: Boolean = false, merge: Boolean = false, lit: Boolean = false, node: @Composable () -> Unit) {
    val dim = MaterialTheme.colorScheme.outlineVariant; val c by animateColorAsState(if (lit) color else dim, label = "rail"); val lane = 18.dp
    Box(Modifier.width(40.dp + lane * lanes).fillMaxHeight().drawBehind {
        val w = 2.5.dp.toPx(); val x0 = 20.dp.toPx(); val lw = lane.toPx(); val mid = 30.dp.toPx(); val st = Stroke(w, cap = StrokeCap.Round)
        for (i in 0 until lanes) drawLine(dim, Offset(x0 + i * lw, 0f), Offset(x0 + i * lw, size.height), w)
        val x = x0 + lanes * lw
        if (!first && !merge) drawLine(c, Offset(x, 0f), Offset(x, mid), w); if (!last || fork) drawLine(if (fork) dim else c, Offset(x, mid), Offset(x, size.height), w)
        if (fork) drawPath(Path().apply { moveTo(x, mid + 10.dp.toPx()); cubicTo(x, size.height - 6.dp.toPx(), x + lw, size.height - 18.dp.toPx(), x + lw, size.height) }, c, style = st)
        if (merge) { drawLine(dim, Offset(x, 0f), Offset(x, mid), w); drawPath(Path().apply { moveTo(x + lw, 0f); cubicTo(x + lw, 16.dp.toPx(), x, 8.dp.toPx(), x, mid - 4.dp.toPx()) }, c, style = st) }
    }) { Box(Modifier.padding(start = 6.dp + lane * lanes, top = 16.dp).size(28.dp), Alignment.Center) { node() } }
}
@Composable fun RailNode(icon: ImageVector, fill: Color, ink: Color, desc: String? = null) = Box(Modifier.size(28.dp).clip(CircleShape).background(fill), Alignment.Center) { Icon(icon, desc, Modifier.size(16.dp), ink) }

@Composable fun Picture(ref: String, modifier: Modifier = Modifier) { val c = LocalContext.current; if (ref in IconArt.all) Icon(IconArt.vector(ref), null, modifier) else AsyncImage(when { ref.startsWith("app:") -> remember(ref) { IconArt.bitmap(c, ref, 192) }; ref.contains(":") -> ref; else -> com.riyadm.flowrivo.system.Files.resolve(ref) }, null, modifier) }
@Composable fun AppIcon(pkg: String, size: Dp = 40.dp) { val c = LocalContext.current; val b by produceState<ImageBitmap?>(null, pkg) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { IconArt.bitmap(c, "app:$pkg", 144)?.asImageBitmap() }.getOrNull() } }; Box(Modifier.size(size)) { b?.let { Image(it, null, Modifier.fillMaxSize()) } } }

@Composable fun SearchField(q: String, set: (String) -> Unit, hint: String, modifier: Modifier = Modifier) = TextField(q, set, modifier.fillMaxWidth(), placeholder = { Text(hint) }, leadingIcon = { Icon(Icons.Rounded.Search, null) }, trailingIcon = if (q.isNotEmpty()) ({ IconButton({ set("") }) { Icon(Icons.Rounded.Close, "Clear search") } }) else null, singleLine = true, shape = RoundedCornerShape(16.dp), colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh))

@Composable fun Confirm(title: String, text: String, yes: String, no: () -> Unit, danger: Boolean = false, ok: () -> Unit) = AlertDialog(no, title = { Text(title) }, text = { Text(text) }, confirmButton = { TextButton({ no(); ok() }, colors = if (danger) ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error) else ButtonDefaults.textButtonColors()) { Text(yes) } }, dismissButton = { TextButton(no) { Text("Cancel") } })
@Composable fun AskText(title: String, start: String, label: String, yes: String, no: () -> Unit, ok: (String) -> Unit) { var v by remember { mutableStateOf(start) }; AlertDialog(no, title = { Text(title) }, text = { OutlinedTextField(v, { v = it }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true) }, confirmButton = { TextButton({ no(); ok(v.trim()) }, enabled = v.isNotBlank()) { Text(yes) } }, dismissButton = { TextButton(no) { Text("Cancel") } }) }

fun ago(t: Long): String { val s = (System.currentTimeMillis() - t) / 1000; return when { t <= 0 -> "never"; s < 10 -> "just now"; s < 60 -> "$s s ago"; s < 3600 -> "${s / 60} min ago"; s < 86400 -> "${s / 3600} h ago"; s < 172800 -> "yesterday"; else -> java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("d MMM")) } }
